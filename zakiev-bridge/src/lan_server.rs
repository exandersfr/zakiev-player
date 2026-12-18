use crate::models::{
    find_sibling_subtitles, opaque_folder_id, CatalogFile, MediaItem, ProgressFile,
    ProgressRecord, PublicMediaItem, PublicSubtitleEntry, ServerConfig, BRIDGE_VERSION,
    DISCOVERY_UDP_PORT,
};
use crate::security::{
    is_private_lan_ip, is_reparse_point_or_symlink, is_safe_video_file, is_valid_host_header,
    is_valid_item_id, unix_now_secs, validate_safe_local_path, verify_pin_argon2,
    write_bytes_atomic, AuthRateLimiter, TokenManager,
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
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::AtomicBool;
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::fs::File;
use tokio::io::{AsyncReadExt, AsyncSeekExt, SeekFrom};
use tokio::net::UdpSocket;
use tokio::sync::{Mutex, RwLock};
use tower::limit::ConcurrencyLimitLayer;

const MAX_SUBTITLE_READ_BYTES: u64 = 5 * 1024 * 1024;
const STREAM_CHUNK_SIZE: usize = 256 * 1024;

pub struct AppState {
    pub data_dir: PathBuf,
    pub config: RwLock<ServerConfig>,
    pub catalog: RwLock<Vec<MediaItem>>,
    pub progress: RwLock<HashMap<String, ProgressRecord>>,
    pub http_client: Client,
    pub tokens: TokenManager,
    pub rate_limiter: AuthRateLimiter,
    pub tmdb_refresh_running: AtomicBool,
    pub config_write_lock: Mutex<()>,
    pub catalog_write_lock: Mutex<()>,
    pub progress_write_lock: Mutex<()>,
}

impl AppState {
    pub fn load_or_init(data_dir: PathBuf) -> Self {
        let mut config: ServerConfig = load_json_or_default(&data_dir.join("config.json"));
        let pin_was_created = config.ensure_pin_initialized();
        let catalog_file: CatalogFile = load_json_or_default(&data_dir.join("catalog.json"));
        let progress_file: ProgressFile = load_json_or_default(&data_dir.join("progress.json"));

        if pin_was_created || !data_dir.join("config.json").exists() {
            if let Ok(bytes) = serde_json::to_vec_pretty(&config) {
                let _ = write_bytes_atomic(&data_dir.join("config.json"), &bytes);
            }
        }

        let http_client = Client::builder()
            .timeout(Duration::from_secs(10))
            .user_agent(format!("ZakievBridge/{BRIDGE_VERSION}"))
            .build()
            .expect("Failed to initialize reqwest HTTP client");

        Self {
            data_dir,
            config: RwLock::new(config),
            catalog: RwLock::new(catalog_file.items),
            progress: RwLock::new(progress_file.records),
            http_client,
            tokens: TokenManager::new(),
            rate_limiter: AuthRateLimiter::new(),
            tmdb_refresh_running: AtomicBool::new(false),
            config_write_lock: Mutex::new(()),
            catalog_write_lock: Mutex::new(()),
            progress_write_lock: Mutex::new(()),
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

    pub async fn save_progress(&self) {
        let _guard = self.progress_write_lock.lock().await;
        let records = self.progress.read().await.clone();
        let path = self.data_dir.join("progress.json");
        let _ = tokio::task::spawn_blocking(move || {
            let wrapper = ProgressFile { records };
            if let Ok(bytes) = serde_json::to_vec_pretty(&wrapper) {
                let _ = write_bytes_atomic(&path, &bytes);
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
    let expected_port = state.config.read().await.port;
    if let Some(host_val) = req.headers().get(header::HOST).and_then(|v| v.to_str().ok()) {
        if !is_valid_host_header(host_val, expected_port) {
            return (StatusCode::FORBIDDEN, "Host non autorisé").into_response();
        }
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
        return Err((StatusCode::UNAUTHORIZED, "Authentification requise").into_response());
    };
    if state.tokens.verify_session_token(token) {
        Ok(())
    } else {
        Err((StatusCode::UNAUTHORIZED, "Session expirée ou invalide").into_response())
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PingResponse {
    app: &'static str,
    version: &'static str,
    server_name: String,
    requires_pin: bool,
    total_items: usize,
    online_items: usize,
    offline_items: usize,
}

async fn ping_handler(State(state): State<Arc<AppState>>) -> Json<PingResponse> {
    let cfg = state.config.read().await.clone();
    let items = state.catalog.read().await.clone();
    let (total, online) = tokio::task::spawn_blocking(move || {
        let total = items.len();
        let online = items
            .iter()
            .filter(|i| is_safe_video_file(Path::new(&i.file_path), &i.extension))
            .count();
        (total, online)
    })
    .await
    .unwrap_or((0, 0));

    Json(PingResponse {
        app: "ZakievBridge",
        version: BRIDGE_VERSION,
        server_name: cfg.server_name,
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
            "Trop de tentatives PIN. Réessaie dans quelques instants.",
        )
            .into_response();
    }

    let pin_hash = state.config.read().await.pin_hash.clone();
    let candidate = req.pin.trim().to_string();

    let verified = tokio::task::spawn_blocking(move || {
        !pin_hash.is_empty() && verify_pin_argon2(&candidate, &pin_hash)
    })
    .await
    .unwrap_or(false);

    if !verified {
        state.rate_limiter.record_failure(ip);
        return (StatusCode::UNAUTHORIZED, "Code PIN incorrect").into_response();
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
    items: Vec<PublicMediaItem>,
}

async fn library_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }

    let cfg = state.config.read().await.clone();
    let items = state.catalog.read().await.clone();
    let progress = state.progress.read().await.clone();

    let public_items = tokio::task::spawn_blocking(move || {
        items
            .into_iter()
            .map(|item| {
                let p = Path::new(&item.file_path);
                let is_available = is_safe_video_file(p, &item.extension);
                let subtitles = if is_available {
                    find_sibling_subtitles(p)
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
                PublicMediaItem {
                    id: item.id,
                    file_name: item.file_name,
                    title: item.title,
                    folder_name: item.folder_name,
                    folder_id: opaque_folder_id(&item.folder_path),
                    size_bytes: item.size_bytes,
                    extension: item.extension,
                    is_available,
                    drive_label: item.drive_label,
                    subtitles,
                    tmdb: item.tmdb,
                    progress: prog,
                }
            })
            .collect::<Vec<_>>()
    })
    .await
    .unwrap_or_default();

    Json(LibraryResponse {
        server_name: cfg.server_name,
        version: BRIDGE_VERSION,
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
        return (StatusCode::UNAUTHORIZED, "Jeton de lecture requis ou expiré").into_response();
    }

    let item_opt = state.catalog.read().await.iter().find(|i| i.id == id).cloned();
    let Some(item) = item_opt else {
        return (StatusCode::NOT_FOUND, "Média introuvable").into_response();
    };

    let path_buf = PathBuf::from(&item.file_path);
    let ext_clone = item.extension.clone();
    let safe_check = tokio::task::spawn_blocking(move || is_safe_video_file(&path_buf, &ext_clone))
        .await
        .unwrap_or(false);
    if !safe_check {
        let drive = item.drive_label.unwrap_or_else(|| "Disque externe".to_string());
        return (
            StatusCode::SERVICE_UNAVAILABLE,
            format!("Fichier hors ligne ({drive} débranché sur le PC)"),
        )
            .into_response();
    }

    let mut file = match File::open(&item.file_path).await {
        Ok(f) => f,
        Err(_) => {
            return (StatusCode::SERVICE_UNAVAILABLE, "Fichier inaccessible sur le PC")
                .into_response();
        }
    };
    let Ok(meta) = file.metadata().await else {
        return (StatusCode::INTERNAL_SERVER_ERROR, "Erreur métadonnées fichier").into_response();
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
        let stream = async_reader_stream(limited);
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

    let stream = async_reader_stream(file);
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
) -> impl futures_util::Stream<Item = Result<Vec<u8>, std::io::Error>> + Send + 'static {
    futures_util::stream::unfold(reader, |mut r| async move {
        let mut buf = vec![0u8; STREAM_CHUNK_SIZE];
        match r.read(&mut buf).await {
            Ok(0) => None,
            Ok(n) => {
                buf.truncate(n);
                Some((Ok(buf), r))
            }
            Err(e) => Some((Err(e), r)),
        }
    })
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
    let sub_path_opt = tokio::task::spawn_blocking(move || {
        find_sibling_subtitles(&video_path)
            .into_iter()
            .nth(sub_index)
            .map(|s| PathBuf::from(s.path))
    })
    .await
    .ok()
    .flatten();

    let Some(sub_path) = sub_path_opt else {
        return (StatusCode::NOT_FOUND, "Sous-titre introuvable").into_response();
    };

    let check_path = sub_path.clone();
    let valid_sub = tokio::task::spawn_blocking(move || {
        validate_safe_local_path(&check_path).is_ok() && !is_reparse_point_or_symlink(&check_path)
    })
    .await
    .unwrap_or(false);
    if !valid_sub {
        return (StatusCode::FORBIDDEN, "Sous-titre refusé").into_response();
    }

    let Ok(meta) = tokio::fs::metadata(&sub_path).await else {
        return (StatusCode::NOT_FOUND, "Sous-titre inaccessible").into_response();
    };
    if meta.len() > MAX_SUBTITLE_READ_BYTES {
        return (StatusCode::PAYLOAD_TOO_LARGE, "Sous-titre trop volumineux").into_response();
    }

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

    {
        let mut prog = state.progress.write().await;
        prog.insert(
            id,
            ProgressRecord {
                position_ms: req.position_ms,
                duration_ms: req.duration_ms,
                updated_at: unix_now_secs(),
            },
        );
    }
    state.save_progress().await;
    StatusCode::NO_CONTENT.into_response()
}

/// Hardened UDP LAN Discovery responder (`0.0.0.0:8766`):
/// - Responds ONLY to `ZAKIEV_BRIDGE_DISCOVER`
/// - Rejects non-private source IPs
/// - Global rate limit (max 20 responses/sec) to prevent UDP amplification
pub async fn run_udp_discovery_responder(state: Arc<AppState>) {
    let Ok(socket) = UdpSocket::bind(("0.0.0.0", DISCOVERY_UDP_PORT)).await else {
        return;
    };
    let mut buf = [0u8; 256];
    let mut window_start = Instant::now();
    let mut responses_in_window: u32 = 0;

    loop {
        let Ok((n, peer)) = socket.recv_from(&mut buf).await else {
            continue;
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

        let cfg = state.config.read().await.clone();
        let safe_name: String = cfg.server_name.chars().take(48).collect();
        let payload = serde_json::json!({
            "app": "ZakievBridge",
            "version": BRIDGE_VERSION,
            "serverName": safe_name,
            "port": cfg.port,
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
