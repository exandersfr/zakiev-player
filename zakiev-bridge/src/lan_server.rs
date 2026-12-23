use crate::models::{
    default_compiled_tmdb_key, find_sibling_subtitles, opaque_folder_id, CatalogFile, MediaItem,
    ProgressFile, ProgressRecord, PublicMediaItem, PublicSubtitleEntry, ServerConfig,
    SubtitleDirIndex, BRIDGE_API_VERSION, BRIDGE_VERSION, DISCOVERY_UDP_PORT,
    MIN_CLIENT_API_VERSION,
};
use crate::security::{
    is_private_lan_ip, is_reparse_point_from_meta, is_safe_video_file_cached, is_valid_host_header,
    is_valid_item_id, unix_now_secs, validate_safe_local_path, verify_pin_argon2,
    write_bytes_atomic, write_bytes_atomic_ex, AuthRateLimiter, TokenManager,
};
use axum::{
    body::Body,
    extract::{ConnectInfo, DefaultBodyLimit, Path as AxumPath, Query, Request, State},
    http::{header, HeaderMap, HeaderValue, StatusCode},
    middleware::{self, Next},
    response::{IntoResponse, Response},
    routing::{get, post},
    Json, Router,
};
use bytes::{Bytes, BytesMut};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::fs::File;
use tokio::io::{AsyncReadExt, AsyncSeekExt, SeekFrom};
use tokio::net::UdpSocket;
use tokio::sync::{Mutex, Notify, OwnedSemaphorePermit, RwLock, Semaphore};
use tower::limit::ConcurrencyLimitLayer;

const MAX_SUBTITLE_READ_BYTES: u64 = 5 * 1024 * 1024;
const STREAM_CHUNK_SIZE: usize = 64 * 1024;
const MAX_CONCURRENT_STREAMS: usize = 24;
const MAX_CONCURRENT_ARGON2: usize = 4;

pub struct AppState {
    pub data_dir: PathBuf,
    pub port: u16,
    pub config: RwLock<ServerConfig>,
    pub cached_display_pin: RwLock<String>,
    pub cached_custom_tmdb_key: RwLock<String>,
    pub catalog: RwLock<Vec<MediaItem>>,
    pub progress: RwLock<HashMap<String, ProgressRecord>>,
    pub cached_stats: RwLock<(usize, usize)>,
    pub ts_magic_cache: Arc<std::sync::Mutex<HashMap<String, (u64, u64, bool)>>>,
    pub http_client: Client,
    pub tokens: TokenManager,
    pub rate_limiter: AuthRateLimiter,
    pub stream_semaphore: Arc<Semaphore>,
    pub auth_semaphore: Arc<Semaphore>,
    pub tmdb_refresh_running: AtomicBool,
    pub update_install_running: AtomicBool,
    pub lan_server_online: AtomicBool,
    pub config_write_lock: Mutex<()>,
    pub catalog_write_lock: Mutex<()>,
    pub progress_write_lock: Mutex<()>,
    pub progress_pending_ui: std::sync::Mutex<HashMap<String, ProgressRecord>>,
    pub progress_ui_notify: Arc<Notify>,
    pub progress_dirty: AtomicBool,
    pub progress_flush_notify: Arc<Notify>,
}

impl AppState {
    pub fn load_or_init(data_dir: PathBuf) -> Self {
        let mut config: ServerConfig = load_json_or_default(&data_dir.join("config.json"));
        let pin_was_created = config.ensure_pin_initialized();
        let catalog_file: CatalogFile = load_json_or_default(&data_dir.join("catalog.json"));
        let mut progress_file: ProgressFile = load_json_or_default(&data_dir.join("progress.json"));

        // Prune orphaned progress records for items no longer in the catalog
        let valid_ids: HashSet<&str> = catalog_file.items.iter().map(|i| i.id.as_str()).collect();
        let before_prog = progress_file.records.len();
        progress_file.records.retain(|k, _| valid_ids.contains(k.as_str()));
        let pruned_progress = progress_file.records.len() < before_prog;

        if pin_was_created || !data_dir.join("config.json").exists() {
            if let Ok(bytes) = serde_json::to_vec_pretty(&config) {
                let _ = write_bytes_atomic(&data_dir.join("config.json"), &bytes);
            }
        }
        if pruned_progress {
            if let Ok(bytes) = serde_json::to_vec(&progress_file) {
                let _ = write_bytes_atomic_ex(&data_dir.join("progress.json"), &bytes, false);
            }
        }

        let display_pin = config.display_pin_for_local_ui();
        let custom_tmdb = config.custom_tmdb_key();
        let port = config.port;
        let initial_total = catalog_file.items.len();

        let http_client = Client::builder()
            .timeout(Duration::from_secs(10))
            .user_agent(format!("ZakievBridge/{BRIDGE_VERSION}"))
            .build()
            .expect("Failed to initialize reqwest HTTP client");

        Self {
            data_dir,
            port,
            config: RwLock::new(config),
            cached_display_pin: RwLock::new(display_pin),
            cached_custom_tmdb_key: RwLock::new(custom_tmdb),
            catalog: RwLock::new(catalog_file.items),
            progress: RwLock::new(progress_file.records),
            cached_stats: RwLock::new((initial_total, initial_total)),
            ts_magic_cache: Arc::new(std::sync::Mutex::new(HashMap::new())),
            http_client,
            tokens: TokenManager::new(),
            rate_limiter: AuthRateLimiter::new(),
            stream_semaphore: Arc::new(Semaphore::new(MAX_CONCURRENT_STREAMS)),
            auth_semaphore: Arc::new(Semaphore::new(MAX_CONCURRENT_ARGON2)),
            tmdb_refresh_running: AtomicBool::new(false),
            update_install_running: AtomicBool::new(false),
            lan_server_online: AtomicBool::new(false),
            config_write_lock: Mutex::new(()),
            catalog_write_lock: Mutex::new(()),
            progress_write_lock: Mutex::new(()),
            progress_pending_ui: std::sync::Mutex::new(HashMap::new()),
            progress_ui_notify: Arc::new(Notify::new()),
            progress_dirty: AtomicBool::new(false),
            progress_flush_notify: Arc::new(Notify::new()),
        }
    }

    pub async fn effective_tmdb_key(&self) -> String {
        let custom = self.cached_custom_tmdb_key.read().await;
        if !custom.is_empty() {
            custom.clone()
        } else {
            default_compiled_tmdb_key().to_string()
        }
    }

    pub async fn save_config(&self) {
        let _guard = self.config_write_lock.lock().await;
        let cfg = self.config.read().await.clone();
        let path = self.data_dir.join("config.json");
        let _ = tokio::task::spawn_blocking(move || {
            if let Ok(bytes) = serde_json::to_vec_pretty(&cfg) {
                let _ = write_bytes_atomic(&path, &bytes);
            }
        })
        .await;
    }

    pub async fn save_catalog(&self) {
        let _guard = self.catalog_write_lock.lock().await;
        let items = self.catalog.read().await.clone();
        let path = self.data_dir.join("catalog.json");
        let _ = tokio::task::spawn_blocking(move || {
            let wrapper = CatalogFile { items };
            if let Ok(bytes) = serde_json::to_vec_pretty(&wrapper) {
                let _ = write_bytes_atomic(&path, &bytes);
            }
        })
        .await;
    }

    pub async fn save_progress(&self, write_through: bool) {
        let _guard = self.progress_write_lock.lock().await;
        let records = self.progress.read().await.clone();
        let path = self.data_dir.join("progress.json");
        let _ = tokio::task::spawn_blocking(move || {
            let wrapper = ProgressFile { records };
            if let Ok(bytes) = serde_json::to_vec(&wrapper) {
                let _ = write_bytes_atomic_ex(&path, &bytes, write_through);
            }
        })
        .await;
    }
}

fn load_json_or_default<T: serde::de::DeserializeOwned + Default>(path: &Path) -> T {
    std::fs::read_to_string(path)
        .ok()
        .and_then(|s| serde_json::from_str(s.trim_start_matches('\u{feff}')).ok())
        .unwrap_or_default()
}

/// Strictly Data-Plane LAN Router:
/// - ZERO admin routes (`/`, `/api/config`, `/api/import`, `/api/items`, `/api/tmdb`, `/api/update` do not exist on TCP)
/// - ZERO permissive CORS
/// - Host header validation middleware (anti-DNS rebinding) + security response headers
/// - Concurrency & body size limits
pub fn build_lan_router(state: Arc<AppState>) -> Router {
    Router::new()
        .route("/api/ping", get(ping_handler))
        .route("/api/auth", post(auth_handler))
        .route("/api/library", get(library_handler))
        .route("/api/stream-token/:id", post(stream_token_handler))
        .route("/api/stream/:id", get(stream_handler))
        .route("/api/subtitles/:id/:sub_index", get(subtitle_handler))
        .route("/api/progress/:id", post(save_progress_handler))
        .layer(middleware::from_fn_with_state(state.clone(), security_headers_and_host_guard))
        .layer(DefaultBodyLimit::max(64 * 1024))
        .layer(ConcurrencyLimitLayer::new(64))
        .with_state(state)
}

async fn security_headers_and_host_guard(
    State(state): State<Arc<AppState>>,
    req: Request,
    next: Next,
) -> Response {
    let expected_port = state.port;
    let Some(host_val) = req.headers().get(header::HOST).and_then(|v| v.to_str().ok()) else {
        return (StatusCode::BAD_REQUEST, crate::i18n::pick("En-tête Host requis", "Host header required")).into_response();
    };
    if !is_valid_host_header(host_val, expected_port) {
        return (StatusCode::FORBIDDEN, crate::i18n::pick("Host non autorisé", "Host not allowed")).into_response();
    }

    let mut resp = next.run(req).await;
    let headers = resp.headers_mut();
    headers.insert(
        header::X_CONTENT_TYPE_OPTIONS,
        HeaderValue::from_static("nosniff"),
    );
    headers.insert(header::X_FRAME_OPTIONS, HeaderValue::from_static("DENY"));
    headers.insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    headers.insert(
        header::REFERRER_POLICY,
        HeaderValue::from_static("no-referrer"),
    );
    resp
}

fn extract_bearer_token(headers: &HeaderMap) -> Option<&str> {
    let raw = headers.get(header::AUTHORIZATION)?.to_str().ok()?;
    let token = raw.strip_prefix("Bearer ")?.trim();
    if token.is_empty() {
        None
    } else {
        Some(token)
    }
}

fn require_session(state: &AppState, headers: &HeaderMap) -> Result<(), Response> {
    let Some(token) = extract_bearer_token(headers) else {
        return Err((StatusCode::UNAUTHORIZED, crate::i18n::pick("Authentification requise", "Authentication required")).into_response());
    };
    if state.tokens.verify_session_token(token) {
        Ok(())
    } else {
        Err((StatusCode::UNAUTHORIZED, crate::i18n::pick("Session expirée ou invalide", "Session expired or invalid")).into_response())
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PingResponse {
    app: &'static str,
    version: &'static str,
    api_version: u32,
    min_client_api_version: u32,
    server_name: String,
    requires_pin: bool,
    total_items: usize,
    online_items: usize,
    offline_items: usize,
}

async fn ping_handler(State(state): State<Arc<AppState>>) -> Json<PingResponse> {
    let server_name = state.config.read().await.server_name.clone();
    let (total, online) = *state.cached_stats.read().await;

    Json(PingResponse {
        app: "ZakievBridge",
        version: BRIDGE_VERSION,
        api_version: BRIDGE_API_VERSION,
        min_client_api_version: MIN_CLIENT_API_VERSION,
        server_name,
        requires_pin: true,
        total_items: total,
        online_items: online,
        offline_items: total.saturating_sub(online),
    })
}

#[derive(Deserialize)]
struct AuthRequest {
    pin: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct AuthResponse {
    token: String,
    expires_in_secs: u64,
}

async fn auth_handler(
    State(state): State<Arc<AppState>>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Json(req): Json<AuthRequest>,
) -> Response {
    let ip = addr.ip();
    if state.rate_limiter.is_locked(ip) {
        return (
            StatusCode::TOO_MANY_REQUESTS,
            crate::i18n::pick(
                "Trop de tentatives PIN. Réessaie dans quelques instants.",
                "Too many PIN attempts. Please try again shortly.",
            ),
        )
            .into_response();
    }

    let _argon_permit = match state.auth_semaphore.clone().acquire_owned().await {
        Ok(p) => p,
        Err(_) => {
            return (
                StatusCode::SERVICE_UNAVAILABLE,
                crate::i18n::pick("Serveur occupé", "Server busy"),
            )
                .into_response()
        }
    };
    let pin_hash = state.config.read().await.pin_hash.clone();
    let candidate = req.pin.trim().to_string();

    let verified = tokio::task::spawn_blocking(move || {
        !pin_hash.is_empty() && verify_pin_argon2(&candidate, &pin_hash)
    })
    .await
    .unwrap_or(false);
    drop(_argon_permit);

    if !verified {
        state.rate_limiter.record_failure(ip);
        return (
            StatusCode::UNAUTHORIZED,
            crate::i18n::pick("Code PIN incorrect", "Incorrect PIN"),
        )
            .into_response();
    }

    state.rate_limiter.record_success(ip);
    let token = state.tokens.issue_session_token();
    Json(AuthResponse {
        token,
        expires_in_secs: 12 * 3600,
    })
    .into_response()
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct LibraryResponse {
    server_name: String,
    version: &'static str,
    api_version: u32,
    min_client_api_version: u32,
    items: Vec<PublicMediaItem>,
}

async fn library_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }

    let server_name = state.config.read().await.server_name.clone();
    let items = state.catalog.read().await.clone();
    let progress = state.progress.read().await.clone();
    let ts_cache = state.ts_magic_cache.clone();

    let (public_items, total_count, online_count) = tokio::task::spawn_blocking(move || {
        let mut sub_index = SubtitleDirIndex::default();
        let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();
        let total_count = items.len();
        let mut online_count = 0usize;
        let out = items
            .into_iter()
            .map(|item| {
                let p = Path::new(&item.file_path);
                let is_available = is_safe_video_file_cached(
                    p,
                    &item.extension,
                    Some(&mut ancestor_cache),
                    Some((&item.id, &ts_cache)),
                );
                if is_available {
                    online_count += 1;
                }
                let subtitles = if is_available {
                    sub_index
                        .find_for_video(p)
                        .into_iter()
                        .map(|s| PublicSubtitleEntry {
                            index: s.index,
                            name: s.name,
                            extension: s.extension,
                        })
                        .collect()
                } else {
                    Vec::new()
                };
                let prog = progress.get(&item.id).cloned();
                let display_folder = {
                    let (parent, grandparent) = crate::tmdb::extract_ancestor_folders(p);
                    if let (Some(par), Some(gp)) = (parent, grandparent) {
                        if crate::tmdb::find_folder_season(&par).is_some()
                            && !gp.eq_ignore_ascii_case("series")
                            && !gp.eq_ignore_ascii_case("séries")
                            && !gp.eq_ignore_ascii_case("films")
                            && !gp.eq_ignore_ascii_case("movies")
                            && !gp.eq_ignore_ascii_case("videos")
                            && !gp.eq_ignore_ascii_case("vidéos")
                        {
                            format!("{gp} • {par}")
                        } else {
                            item.folder_name
                        }
                    } else {
                        item.folder_name
                    }
                };
                PublicMediaItem {
                    id: item.id,
                    file_name: item.file_name,
                    title: item.title,
                    folder_name: display_folder,
                    folder_id: opaque_folder_id(&item.folder_path),
                    size_bytes: item.size_bytes,
                    extension: item.extension,
                    added_at: item.added_at,
                    is_available,
                    drive_label: item.drive_label,
                    subtitles,
                    tmdb: item.tmdb,
                    progress: prog,
                }
            })
            .collect::<Vec<_>>();
        (out, total_count, online_count)
    })
    .await
    .unwrap_or_else(|_| (Vec::new(), 0, 0));

    *state.cached_stats.write().await = (total_count, online_count);

    Json(LibraryResponse {
        server_name,
        version: BRIDGE_VERSION,
        api_version: BRIDGE_API_VERSION,
        min_client_api_version: MIN_CLIENT_API_VERSION,
        items: public_items,
    })
    .into_response()
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct StreamTokenResponse {
    token: String,
    expires_in_secs: u64,
}

async fn stream_token_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if !is_valid_item_id(&id) {
        return (StatusCode::BAD_REQUEST, "Identifiant invalide").into_response();
    }
    let exists = state.catalog.read().await.iter().any(|i| i.id == id);
    if !exists {
        return (StatusCode::NOT_FOUND, "Média introuvable").into_response();
    }
    let token = state.tokens.issue_stream_token(&id);
    Json(StreamTokenResponse {
        token,
        expires_in_secs: 4 * 3600,
    })
    .into_response()
}

#[derive(Deserialize)]
struct StreamQuery {
    token: Option<String>,
}

/// RFC 9110 byte range parser with strict validation (rejects `bytes=-0` cleanly -> 416).
pub fn parse_byte_range(range_header: &str, file_size: u64) -> Option<(u64, u64)> {
    if file_size == 0 {
        return None;
    }
    let spec = range_header.trim().strip_prefix("bytes=")?;
    let first_range = spec.split(',').next()?.trim();
    let (start_str, end_str) = first_range.split_once('-')?;

    if start_str.is_empty() {
        let suffix_len = end_str.trim().parse::<u64>().ok()?;
        if suffix_len == 0 {
            return None;
        }
        let start = file_size.saturating_sub(suffix_len);
        return Some((start, file_size - 1));
    }

    let start = start_str.trim().parse::<u64>().ok()?;
    if start >= file_size {
        return None;
    }
    let end = if end_str.trim().is_empty() {
        file_size - 1
    } else {
        end_str.trim().parse::<u64>().ok()?.min(file_size - 1)
    };
    if end < start {
        return None;
    }
    Some((start, end))
}

fn mime_for_video_ext(ext: &str) -> &'static str {
    match ext.to_ascii_lowercase().as_str() {
        "mp4" | "m4v" => "video/mp4",
        "mkv" => "video/x-matroska",
        "webm" => "video/webm",
        "avi" => "video/x-msvideo",
        "mov" => "video/quicktime",
        "ts" | "m2ts" => "video/mp2t",
        _ => "application/octet-stream",
    }
}

async fn stream_handler(
    State(state): State<Arc<AppState>>,
    AxumPath(id): AxumPath<String>,
    Query(query): Query<StreamQuery>,
    headers: HeaderMap,
) -> Response {
    if !is_valid_item_id(&id) {
        return (StatusCode::BAD_REQUEST, "Identifiant invalide").into_response();
    }

    let authed_header = extract_bearer_token(&headers)
        .map(|t| state.tokens.verify_session_token(t))
        .unwrap_or(false);
    let authed_stream_token = query
        .token
        .as_deref()
        .map(|t| state.tokens.verify_stream_token(t, &id))
        .unwrap_or(false);

    if !authed_header && !authed_stream_token {
        return (
            StatusCode::UNAUTHORIZED,
            crate::i18n::pick("Jeton de lecture requis ou expiré", "Stream token required or expired"),
        )
            .into_response();
    }

    let item_opt = state.catalog.read().await.iter().find(|i| i.id == id).cloned();
    let Some(item) = item_opt else {
        return (StatusCode::NOT_FOUND, crate::i18n::pick("Média introuvable", "Media not found")).into_response();
    };

    let stream_permit = match state.stream_semaphore.clone().try_acquire_owned() {
        Ok(p) => p,
        Err(_) => {
            return (
                StatusCode::TOO_MANY_REQUESTS,
                crate::i18n::pick(
                    "Trop de flux vidéo simultanés sur Zakiev Bridge",
                    "Too many concurrent video streams on Zakiev Bridge",
                ),
            )
                .into_response();
        }
    };

    let path_buf = PathBuf::from(&item.file_path);
    let ext_clone = item.extension.clone();
    let item_id_clone = item.id.clone();
    let ts_cache = state.ts_magic_cache.clone();
    let safe_check = tokio::task::spawn_blocking(move || {
        is_safe_video_file_cached(&path_buf, &ext_clone, None, Some((&item_id_clone, &ts_cache)))
    })
    .await
    .unwrap_or(false);
    if !safe_check {
        let drive = item
            .drive_label
            .unwrap_or_else(|| crate::i18n::pick("Disque externe", "External drive").to_string());
        return (
            StatusCode::SERVICE_UNAVAILABLE,
            if crate::i18n::is_fr() {
                format!("Fichier hors ligne ({drive} débranché sur le PC)")
            } else {
                format!("File offline ({drive} disconnected on PC)")
            },
        )
            .into_response();
    }

    let mut file = match File::open(&item.file_path).await {
        Ok(f) => f,
        Err(_) => {
            return (
                StatusCode::SERVICE_UNAVAILABLE,
                crate::i18n::pick("Fichier inaccessible sur le PC", "File inaccessible on PC"),
            )
                .into_response();
        }
    };
    let Ok(meta) = file.metadata().await else {
        return (
            StatusCode::INTERNAL_SERVER_ERROR,
            crate::i18n::pick("Erreur métadonnées fichier", "File metadata error"),
        )
            .into_response();
    };
    let file_size = meta.len();
    let content_type = mime_for_video_ext(&item.extension);

    if let Some(range_val) = headers.get(header::RANGE).and_then(|v| v.to_str().ok()) {
        let Some((start, end)) = parse_byte_range(range_val, file_size) else {
            let mut resp = (StatusCode::RANGE_NOT_SATISFIABLE, "Plage invalide").into_response();
            if let Ok(cr) = HeaderValue::from_str(&format!("bytes */{file_size}")) {
                resp.headers_mut().insert(header::CONTENT_RANGE, cr);
            }
            return resp;
        };

        let Some(chunk_len) = end.checked_sub(start).and_then(|d| d.checked_add(1)) else {
            return (StatusCode::RANGE_NOT_SATISFIABLE, "Plage invalide").into_response();
        };

        if file.seek(SeekFrom::Start(start)).await.is_err() {
            return (StatusCode::INTERNAL_SERVER_ERROR, "Seek impossible").into_response();
        }

        let limited = file.take(chunk_len);
        let stream = async_reader_stream(limited, stream_permit);
        return Response::builder()
            .status(StatusCode::PARTIAL_CONTENT)
            .header(header::CONTENT_TYPE, content_type)
            .header(header::ACCEPT_RANGES, "bytes")
            .header(header::CONTENT_LENGTH, chunk_len.to_string())
            .header(
                header::CONTENT_RANGE,
                format!("bytes {start}-{end}/{file_size}"),
            )
            .body(Body::from_stream(stream))
            .unwrap_or_else(|_| StatusCode::INTERNAL_SERVER_ERROR.into_response());
    }

    let stream = async_reader_stream(file, stream_permit);
    Response::builder()
        .status(StatusCode::OK)
        .header(header::CONTENT_TYPE, content_type)
        .header(header::ACCEPT_RANGES, "bytes")
        .header(header::CONTENT_LENGTH, file_size.to_string())
        .body(Body::from_stream(stream))
        .unwrap_or_else(|_| StatusCode::INTERNAL_SERVER_ERROR.into_response())
}

fn async_reader_stream<R: tokio::io::AsyncRead + Unpin + Send + 'static>(
    reader: R,
    permit: OwnedSemaphorePermit,
) -> impl futures_util::Stream<Item = Result<Bytes, std::io::Error>> + Send + 'static {
    let initial_buf = BytesMut::with_capacity(STREAM_CHUNK_SIZE);
    futures_util::stream::unfold(
        (Some(reader), initial_buf, permit),
        |(mut reader_opt, mut buf, permit)| async move {
            let r = reader_opt.as_mut()?;
            buf.clear();
            if buf.capacity() < STREAM_CHUNK_SIZE {
                buf.reserve(STREAM_CHUNK_SIZE);
            }
            match r.read_buf(&mut buf).await {
                Ok(0) => None,
                Ok(_) => {
                    let chunk = buf.split().freeze();
                    Some((Ok(chunk), (reader_opt, buf, permit)))
                }
                Err(e) => {
                    // Drop the reader so the stream terminates cleanly on the next poll
                    Some((Err(e), (None, buf, permit)))
                }
            }
        },
    )
}

async fn subtitle_handler(
    State(state): State<Arc<AppState>>,
    AxumPath((id, sub_index)): AxumPath<(String, usize)>,
    headers: HeaderMap,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if !is_valid_item_id(&id) || sub_index > 32 {
        return (StatusCode::BAD_REQUEST, "Paramètre invalide").into_response();
    }

    let item_opt = state.catalog.read().await.iter().find(|i| i.id == id).cloned();
    let Some(item) = item_opt else {
        return (StatusCode::NOT_FOUND, "Média introuvable").into_response();
    };

    let video_path = PathBuf::from(&item.file_path);
    enum SubCheck {
        NotFound,
        Forbidden,
        TooLarge,
        Ok(PathBuf),
    }

    let check_res = tokio::task::spawn_blocking(move || {
        let Some(sub) = find_sibling_subtitles(&video_path).into_iter().nth(sub_index) else {
            return SubCheck::NotFound;
        };
        let p = PathBuf::from(sub.path);
        if validate_safe_local_path(&p).is_err() {
            return SubCheck::Forbidden;
        }
        let Ok(meta) = std::fs::symlink_metadata(&p) else {
            return SubCheck::NotFound;
        };
        if is_reparse_point_from_meta(&meta) || !meta.is_file() {
            return SubCheck::Forbidden;
        }
        if meta.len() > MAX_SUBTITLE_READ_BYTES {
            return SubCheck::TooLarge;
        }
        SubCheck::Ok(p)
    })
    .await
    .unwrap_or(SubCheck::NotFound);

    let sub_path = match check_res {
        SubCheck::NotFound => return (StatusCode::NOT_FOUND, "Sous-titre introuvable").into_response(),
        SubCheck::Forbidden => return (StatusCode::FORBIDDEN, "Sous-titre refusé").into_response(),
        SubCheck::TooLarge => {
            return (StatusCode::PAYLOAD_TOO_LARGE, "Sous-titre trop volumineux").into_response()
        }
        SubCheck::Ok(p) => p,
    };

    match tokio::fs::read(&sub_path).await {
        Ok(bytes) => (
            StatusCode::OK,
            [(header::CONTENT_TYPE, "text/plain; charset=utf-8")],
            bytes,
        )
            .into_response(),
        Err(_) => (StatusCode::SERVICE_UNAVAILABLE, "Sous-titre inaccessible").into_response(),
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct SaveProgressRequest {
    position_ms: u64,
    duration_ms: u64,
}

async fn save_progress_handler(
    State(state): State<Arc<AppState>>,
    AxumPath(id): AxumPath<String>,
    headers: HeaderMap,
    Json(req): Json<SaveProgressRequest>,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if !is_valid_item_id(&id) {
        return (StatusCode::BAD_REQUEST, "Identifiant invalide").into_response();
    }

    // Security: reject unknown media IDs so progress.json cannot grow unboundedly
    let exists = state.catalog.read().await.iter().any(|i| i.id == id);
    if !exists {
        return (StatusCode::NOT_FOUND, "Média inconnu").into_response();
    }

    let is_reset = req.position_ms == 0;
    let is_completed =
        !is_reset && req.duration_ms > 0 && req.position_ms.saturating_mul(100) >= req.duration_ms.saturating_mul(95);

    let record = ProgressRecord {
        position_ms: if is_reset { 0 } else { req.position_ms },
        duration_ms: if is_reset { 0 } else { req.duration_ms },
        updated_at: unix_now_secs(),
    };

    {
        let mut prog = state.progress.write().await;
        if is_reset {
            prog.remove(&id);
        } else {
            prog.insert(id.clone(), record.clone());
        }
    }

    // Queue lightweight delta UI update (never triggers a full disk scan or DOM rebuild!)
    if let Ok(mut pending) = state.progress_pending_ui.lock() {
        pending.insert(id, record);
    }
    state.progress_ui_notify.notify_one();

    // Debounced disk persistence (flush promptly on reset or >= 95% completion)
    state.progress_dirty.store(true, Ordering::Release);
    if is_reset || is_completed {
        state.progress_flush_notify.notify_one();
    }

    StatusCode::NO_CONTENT.into_response()
}

/// Hardened UDP LAN Discovery responder (`0.0.0.0:8766`):
/// - Responds ONLY to `ZAKIEV_BRIDGE_DISCOVER`
/// - Rejects non-private source IPs
/// - Global rate limit (max 20 responses/sec) to prevent UDP amplification
/// - Backoff on persistent socket errors (e.g., sleep/Wi-Fi reset) so it never busy-spins CPU
pub async fn run_udp_discovery_responder(state: Arc<AppState>) {
    // Retry binding for up to ~15s so a self-update restart cleanly acquires port 8766
    // as soon as the previous Bridge process finishes exiting.
    let mut socket_opt = None;
    for attempt in 0..60u32 {
        match UdpSocket::bind(("0.0.0.0", DISCOVERY_UDP_PORT)).await {
            Ok(sock) => {
                socket_opt = Some(sock);
                break;
            }
            Err(_) if attempt + 1 < 60 => {
                tokio::time::sleep(Duration::from_millis(250)).await;
            }
            Err(_) => break,
        }
    }
    let Some(socket) = socket_opt else {
        return;
    };
    let mut buf = [0u8; 256];
    let mut window_start = Instant::now();
    let mut responses_in_window: u32 = 0;
    let mut consecutive_errors: u32 = 0;

    loop {
        let (n, peer) = match socket.recv_from(&mut buf).await {
            Ok(v) => {
                consecutive_errors = 0;
                v
            }
            Err(e) => {
                // Ignore harmless Windows ICMP port-unreachable (10054) / oversized datagram (10040)
                let raw_code = e.raw_os_error();
                if matches!(raw_code, Some(10054) | Some(10040)) {
                    continue;
                }
                consecutive_errors = consecutive_errors.saturating_add(1);
                let backoff_ms = (250u64 << consecutive_errors.min(3)).min(2000);
                tokio::time::sleep(Duration::from_millis(backoff_ms)).await;
                continue;
            }
        };
        if !is_private_lan_ip(peer.ip()) {
            continue;
        }
        let msg = std::str::from_utf8(&buf[..n]).unwrap_or("").trim();
        if msg != "ZAKIEV_BRIDGE_DISCOVER" {
            continue;
        }

        let now = Instant::now();
        if now.duration_since(window_start) >= Duration::from_secs(1) {
            window_start = now;
            responses_in_window = 0;
        }
        if responses_in_window >= 20 {
            continue;
        }
        responses_in_window += 1;

        let safe_name: String = state
            .config
            .read()
            .await
            .server_name
            .chars()
            .take(48)
            .collect();
        let payload = serde_json::json!({
            "app": "ZakievBridge",
            "version": BRIDGE_VERSION,
            "apiVersion": BRIDGE_API_VERSION,
            "minClientApiVersion": MIN_CLIENT_API_VERSION,
            "serverName": safe_name,
            "port": state.port,
            "requiresPin": true,
        });
        if let Ok(bytes) = serde_json::to_vec(&payload) {
            let _ = socket.send_to(&bytes, peer).await;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn byte_range_rejects_suffix_zero_and_parses_valid_ranges() {
        assert_eq!(parse_byte_range("bytes=-0", 1000), None);
        assert_eq!(parse_byte_range("bytes=0-99", 1000), Some((0, 99)));
        assert_eq!(parse_byte_range("bytes=500-", 1000), Some((500, 999)));
        assert_eq!(parse_byte_range("bytes=-100", 1000), Some((900, 999)));
        assert_eq!(parse_byte_range("bytes=1000-", 1000), None);
        assert_eq!(parse_byte_range("bytes=500-400", 1000), None);
    }
}
