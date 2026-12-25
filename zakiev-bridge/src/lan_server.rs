use crate::models::{
    default_compiled_tmdb_key, find_sibling_subtitles, opaque_folder_id, CatalogFile, MediaItem,
    ProgressFile, ProgressRecord, PublicMediaItem, PublicSubtitleEntry, ServerConfig,
    SubtitleDirIndex, BRIDGE_API_VERSION, BRIDGE_VERSION, DISCOVERY_UDP_PORT,
    MIN_CLIENT_API_VERSION,
};
use crate::security::{
    is_dangerous_reparse_point, is_private_lan_ip, is_safe_video_file_cached, is_valid_host_header,
    is_valid_item_id, unix_now_secs, validate_safe_local_path, verify_pin_argon2,
    write_bytes_atomic, write_bytes_atomic_ex, AuthRateLimiter, TokenManager,
};
use axum::{
    body::Body,
    extract::{ConnectInfo, DefaultBodyLimit, Extension, Path as AxumPath, Query, Request, State},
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
use std::net::{IpAddr, SocketAddr};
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
const CLIENT_ACTIVITY_TTL_SECS: u64 = 240;
const MAX_PROGRESS_MS: u64 = 48 * 3600 * 1000;

pub struct AppState {
    pub data_dir: PathBuf,
    pub port: u16,
    pub server_id: String,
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
    pub tmdb_work_lock: Mutex<()>,
    pub update_install_running: AtomicBool,
    pub lan_server_online: AtomicBool,
    pub connected_clients: std::sync::Mutex<HashMap<IpAddr, Instant>>,
    pub active_streams: std::sync::Mutex<HashMap<IpAddr, usize>>,
    pub clients_ui_notify: Arc<Notify>,
    pub first_client_authed: AtomicBool,
    pub first_client_notify: Arc<Notify>,
    pub config_write_lock: Mutex<()>,
    pub catalog_write_lock: Mutex<()>,
    pub progress_write_lock: Mutex<()>,
    pub progress_pending_ui: std::sync::Mutex<HashMap<String, ProgressRecord>>,
    pub progress_ui_notify: Arc<Notify>,
    pub progress_dirty: AtomicBool,
    pub progress_flush_notify: Arc<Notify>,
}

pub struct StreamClientGuard {
    state: Arc<AppState>,
    ip: IpAddr,
}

impl Drop for StreamClientGuard {
    fn drop(&mut self) {
        if let Ok(mut streams) = self.state.active_streams.lock() {
            if let Some(count) = streams.get_mut(&self.ip) {
                if *count <= 1 {
                    streams.remove(&self.ip);
                } else {
                    *count -= 1;
                }
            }
        }
        self.state.clients_ui_notify.notify_one();
    }
}

impl AppState {
    pub fn load_or_init(data_dir: PathBuf) -> Self {
        let config_path = data_dir.join("config.json");
        let (mut config, config_ok) = load_json_resilient::<ServerConfig>(&config_path);
        let pin_was_created = config.ensure_pin_initialized();
        let (identity_changed, hmac_secret) = config.ensure_identity_and_secret();
        let (catalog_file, catalog_ok) =
            load_json_resilient::<CatalogFile>(&data_dir.join("catalog.json"));
        let (mut progress_file, progress_ok) =
            load_json_resilient::<ProgressFile>(&data_dir.join("progress.json"));

        // Prune orphaned progress records ONLY if both catalog.json and progress.json loaded cleanly
        let mut pruned_progress = false;
        if catalog_ok && progress_ok {
            let valid_ids: HashSet<&str> = catalog_file.items.iter().map(|i| i.id.as_str()).collect();
            let before_prog = progress_file.records.len();
            progress_file.records.retain(|k, _| valid_ids.contains(k.as_str()));
            pruned_progress = progress_file.records.len() < before_prog;
        }

        // Never overwrite an existing unreadable config.json with a freshly generated PIN
        if config_ok && (pin_was_created || identity_changed || !config_path.exists()) {
            if let Ok(bytes) = serde_json::to_vec_pretty(&config) {
                let _ = write_bytes_atomic(&config_path, &bytes);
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
        let server_id = config.server_id.clone();
        let initial_total = catalog_file.items.len();

        let http_client = Client::builder()
            .timeout(Duration::from_secs(10))
            .connect_timeout(Duration::from_secs(5))
            .redirect(reqwest::redirect::Policy::none())
            .user_agent(format!("ZakievBridge/{BRIDGE_VERSION}"))
            .build()
            .expect("Failed to initialize reqwest HTTP client");

        Self {
            data_dir,
            port,
            server_id,
            config: RwLock::new(config),
            cached_display_pin: RwLock::new(display_pin),
            cached_custom_tmdb_key: RwLock::new(custom_tmdb),
            catalog: RwLock::new(catalog_file.items),
            progress: RwLock::new(progress_file.records),
            cached_stats: RwLock::new((initial_total, initial_total)),
            ts_magic_cache: Arc::new(std::sync::Mutex::new(HashMap::new())),
            http_client,
            tokens: TokenManager::from_secret(hmac_secret),
            rate_limiter: AuthRateLimiter::new(),
            stream_semaphore: Arc::new(Semaphore::new(MAX_CONCURRENT_STREAMS)),
            auth_semaphore: Arc::new(Semaphore::new(MAX_CONCURRENT_ARGON2)),
            tmdb_refresh_running: AtomicBool::new(false),
            tmdb_work_lock: Mutex::new(()),
            update_install_running: AtomicBool::new(false),
            lan_server_online: AtomicBool::new(false),
            connected_clients: std::sync::Mutex::new(HashMap::new()),
            active_streams: std::sync::Mutex::new(HashMap::new()),
            clients_ui_notify: Arc::new(Notify::new()),
            first_client_authed: AtomicBool::new(false),
            first_client_notify: Arc::new(Notify::new()),
            config_write_lock: Mutex::new(()),
            catalog_write_lock: Mutex::new(()),
            progress_write_lock: Mutex::new(()),
            progress_pending_ui: std::sync::Mutex::new(HashMap::new()),
            progress_ui_notify: Arc::new(Notify::new()),
            progress_dirty: AtomicBool::new(false),
            progress_flush_notify: Arc::new(Notify::new()),
        }
    }

    pub fn connected_client_count(&self) -> usize {
        let now = Instant::now();
        let cutoff = now.checked_sub(Duration::from_secs(CLIENT_ACTIVITY_TTL_SECS));
        let mut unique: HashSet<IpAddr> = HashSet::new();
        if let Ok(mut clients) = self.connected_clients.lock() {
            if let Some(c) = cutoff {
                clients.retain(|_, last| *last >= c);
            }
            for &ip in clients.keys() {
                unique.insert(ip);
            }
        }
        if let Ok(streams) = self.active_streams.lock() {
            for (&ip, &cnt) in streams.iter() {
                if cnt > 0 {
                    unique.insert(ip);
                }
            }
        }
        unique.len()
    }

    pub fn touch_client(&self, ip: IpAddr) {
        let inserted = if let Ok(mut clients) = self.connected_clients.lock() {
            clients.insert(ip, Instant::now()).is_none()
        } else {
            false
        };
        if inserted {
            self.clients_ui_notify.notify_one();
        }
    }

    pub fn register_stream_client(self: &Arc<Self>, ip: IpAddr) -> StreamClientGuard {
        self.touch_client(ip);
        if let Ok(mut streams) = self.active_streams.lock() {
            *streams.entry(ip).or_insert(0) += 1;
        }
        self.clients_ui_notify.notify_one();
        StreamClientGuard {
            state: self.clone(),
            ip,
        }
    }

    pub fn clear_connected_clients(&self) {
        if let Ok(mut clients) = self.connected_clients.lock() {
            clients.clear();
        }
        self.clients_ui_notify.notify_one();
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

/// Resilient JSON loader with short retry loop (handles transient antivirus/update locks)
/// and `.bak` fallback. Returns `(value, true)` when the file was cleanly read or genuinely absent,
/// and `(Default, false)` when an existing file could not be read/parsed (preventing accidental overwrites).
fn load_json_resilient<T: serde::de::DeserializeOwned + Default>(path: &Path) -> (T, bool) {
    let bak_path = path
        .file_name()
        .map(|f| path.with_file_name(format!("{}.bak", f.to_string_lossy())));
    let mut file_existed = false;

    for attempt in 0..5u32 {
        match std::fs::read_to_string(path) {
            Ok(s) => {
                file_existed = true;
                if let Ok(parsed) = serde_json::from_str::<T>(s.trim_start_matches('\u{feff}')) {
                    return (parsed, true);
                }
            }
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
                break;
            }
            Err(_) => {
                file_existed = true;
            }
        }
        if attempt + 1 < 5 {
            std::thread::sleep(Duration::from_millis(100));
        }
    }

    if let Some(bak) = bak_path {
        if let Ok(s) = std::fs::read_to_string(&bak) {
            if let Ok(parsed) = serde_json::from_str::<T>(s.trim_start_matches('\u{feff}')) {
                return (parsed, true);
            }
        }
    }

    (T::default(), !file_existed)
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
    if let Some(ConnectInfo(addr)) = req.extensions().get::<ConnectInfo<SocketAddr>>() {
        if !is_private_lan_ip(addr.ip()) {
            return (
                StatusCode::FORBIDDEN,
                crate::i18n::pick6(
                    "Accès réseau local uniquement",
                    "Local network access only",
                    "Solo acceso de red local",
                    "Apenas acesso à rede local",
                    "Nur lokaler Netzwerkzugriff",
                    "Solo accesso dalla rete locale",
                ),
            )
                .into_response();
        }
    }

    let expected_port = state.port;
    let Some(host_val) = req.headers().get(header::HOST).and_then(|v| v.to_str().ok()) else {
        return (
            StatusCode::BAD_REQUEST,
            crate::i18n::pick6(
                "En-tête Host requis",
                "Host header required",
                "Encabezado Host requerido",
                "Cabeçalho Host obrigatório",
                "Host-Header erforderlich",
                "Intestazione Host obbligatoria",
            ),
        )
            .into_response();
    };
    if !is_valid_host_header(host_val, expected_port) {
        return (
            StatusCode::FORBIDDEN,
            crate::i18n::pick6(
                "Host non autorisé",
                "Host not allowed",
                "Host no permitido",
                "Host não permitido",
                "Host nicht zulässig",
                "Host non consentito",
            ),
        )
            .into_response();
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
        return Err((
            StatusCode::UNAUTHORIZED,
            crate::i18n::pick6(
                "Authentification requise",
                "Authentication required",
                "Autenticación requerida",
                "Autenticação obrigatória",
                "Authentifizierung erforderlich",
                "Autenticazione richiesta",
            ),
        )
            .into_response());
    };
    if state.tokens.verify_session_token(token) {
        Ok(())
    } else {
        Err((
            StatusCode::UNAUTHORIZED,
            crate::i18n::pick6(
                "Session expirée ou invalide",
                "Session expired or invalid",
                "Sesión expirada o no válida",
                "Sessão expirada ou inválida",
                "Sitzung abgelaufen oder ungültig",
                "Sessione scaduta o non valida",
            ),
        )
            .into_response())
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PingResponse {
    app: &'static str,
    version: &'static str,
    api_version: u32,
    min_client_api_version: u32,
    server_id: String,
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
        server_id: state.server_id.clone(),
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
    persistent_session: bool,
    server_id: String,
}

async fn auth_handler(
    State(state): State<Arc<AppState>>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Json(req): Json<AuthRequest>,
) -> Response {
    let ip = addr.ip();
    // Anti-burst lock (`SEC-H4`): allow at most 1 concurrent Argon2 attempt per IP and check lockout
    let Some(_attempt_guard) = state.rate_limiter.try_begin_attempt(ip) else {
        return (
            StatusCode::TOO_MANY_REQUESTS,
            crate::i18n::pick6(
                "Trop de tentatives PIN. Réessaie dans quelques instants.",
                "Too many PIN attempts. Please try again shortly.",
                "Demasiados intentos de PIN. Inténtalo de nuevo en unos instantes.",
                "Muitas tentativas de PIN. Tente novamente em instantes.",
                "Zu viele PIN-Versuche. Bitte versuche es gleich erneut.",
                "Troppi tentativi PIN. Riprova tra qualche istante.",
            ),
        )
            .into_response();
    };

    let _argon_permit = match state.auth_semaphore.clone().try_acquire_owned() {
        Ok(p) => p,
        Err(_) => {
            return (
                StatusCode::SERVICE_UNAVAILABLE,
                crate::i18n::pick6(
                    "Serveur occupé",
                    "Server busy",
                    "Servidor ocupado",
                    "Servidor ocupado",
                    "Server ausgelastet",
                    "Server occupato",
                ),
            )
                .into_response();
        }
    };

    if state.rate_limiter.is_locked(ip) {
        return (
            StatusCode::TOO_MANY_REQUESTS,
            crate::i18n::pick6(
                "Trop de tentatives PIN. Réessaie dans quelques instants.",
                "Too many PIN attempts. Please try again shortly.",
                "Demasiados intentos de PIN. Inténtalo de nuevo en unos instantes.",
                "Muitas tentativas de PIN. Tente novamente em instantes.",
                "Zu viele PIN-Versuche. Bitte versuche es gleich erneut.",
                "Troppi tentativi PIN. Riprova tra qualche istante.",
            ),
        )
            .into_response();
    }

    let candidate = req.pin.trim().to_string();
    if candidate.is_empty() || candidate.len() > 64 {
        state.rate_limiter.record_failure(ip);
        return (
            StatusCode::UNAUTHORIZED,
            crate::i18n::pick6(
                "Code PIN incorrect",
                "Incorrect PIN",
                "Código PIN incorrecto",
                "Código PIN incorreto",
                "Falscher PIN-Code",
                "Codice PIN errato",
            ),
        )
            .into_response();
    }

    let pin_hash = state.config.read().await.pin_hash.clone();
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
            crate::i18n::pick6(
                "Code PIN incorrect",
                "Incorrect PIN",
                "Código PIN incorrecto",
                "Código PIN incorreto",
                "Falscher PIN-Code",
                "Codice PIN errato",
            ),
        )
            .into_response();
    }

    state.rate_limiter.record_success(ip);
    state.touch_client(ip);
    if !state.first_client_authed.swap(true, Ordering::AcqRel) {
        state.first_client_notify.notify_one();
    }
    let token = state.tokens.issue_session_token();
    Json(AuthResponse {
        token,
        expires_in_secs: 0,
        persistent_session: true,
        server_id: state.server_id.clone(),
    })
    .into_response()
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct LibraryResponse {
    server_name: String,
    server_id: String,
    version: &'static str,
    api_version: u32,
    min_client_api_version: u32,
    items: Vec<PublicMediaItem>,
}

async fn library_handler(
    State(state): State<Arc<AppState>>,
    peer: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if let Some(Extension(ConnectInfo(addr))) = peer {
        state.touch_client(addr.ip());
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
        server_id: state.server_id.clone(),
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
    peer: Option<Extension<ConnectInfo<SocketAddr>>>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if let Some(Extension(ConnectInfo(addr))) = peer {
        state.touch_client(addr.ip());
    }
    if !is_valid_item_id(&id) {
        return (
            StatusCode::BAD_REQUEST,
            crate::i18n::pick6(
                "Identifiant invalide",
                "Invalid identifier",
                "Identificador no válido",
                "Identificador inválido",
                "Ungültige Kennung",
                "Identificativo non valido",
            ),
        )
            .into_response();
    }
    let exists = state.catalog.read().await.iter().any(|i| i.id == id);
    if !exists {
        return (
            StatusCode::NOT_FOUND,
            crate::i18n::pick6(
                "Média introuvable",
                "Media not found",
                "Archivo no encontrado",
                "Mídia não encontrada",
                "Medium nicht gefunden",
                "File multimediale non trovato",
            ),
        )
            .into_response();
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
    peer: Option<Extension<ConnectInfo<SocketAddr>>>,
    AxumPath(id): AxumPath<String>,
    Query(query): Query<StreamQuery>,
    headers: HeaderMap,
) -> Response {
    if !is_valid_item_id(&id) {
        return (
            StatusCode::BAD_REQUEST,
            crate::i18n::pick6(
                "Identifiant invalide",
                "Invalid identifier",
                "Identificador no válido",
                "Identificador inválido",
                "Ungültige Kennung",
                "Identificativo non valido",
            ),
        )
            .into_response();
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
            crate::i18n::pick6(
                "Jeton de lecture requis ou expiré",
                "Stream token required or expired",
                "Token de reproducción requerido o expirado",
                "Token de reprodução obrigatório ou expirado",
                "Stream-Token erforderlich oder abgelaufen",
                "Token di riproduzione richiesto o scaduto",
            ),
        )
            .into_response();
    }

    let peer_ip = peer.map(|Extension(ConnectInfo(addr))| addr.ip());
    if let Some(ip) = peer_ip {
        state.touch_client(ip);
    }

    let item_opt = state.catalog.read().await.iter().find(|i| i.id == id).cloned();
    let Some(item) = item_opt else {
        return (
            StatusCode::NOT_FOUND,
            crate::i18n::pick6(
                "Média introuvable",
                "Media not found",
                "Archivo no encontrado",
                "Mídia não encontrada",
                "Medium nicht gefunden",
                "File multimediale non trovato",
            ),
        )
            .into_response();
    };

    let stream_permit = match state.stream_semaphore.clone().try_acquire_owned() {
        Ok(p) => p,
        Err(_) => {
            return (
                StatusCode::TOO_MANY_REQUESTS,
                crate::i18n::pick6(
                    "Trop de flux vidéo simultanés sur Zakiev Bridge",
                    "Too many concurrent video streams on Zakiev Bridge",
                    "Demasiadas transmisiones simultáneas en Zakiev Bridge",
                    "Muitos fluxos de vídeo simultâneos no Zakiev Bridge",
                    "Zu viele gleichzeitige Videostreams auf Zakiev Bridge",
                    "Troppi flussi video simultanei su Zakiev Bridge",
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
        let drive = item.drive_label.unwrap_or_else(|| {
            crate::i18n::pick6(
                "Disque externe",
                "External drive",
                "Disco externo",
                "Disco externo",
                "Externes Laufwerk",
                "Disco esterno",
            )
            .to_string()
        });
        let msg = crate::i18n::pick6(
            "Fichier hors ligne ({drive} débranché sur le PC)",
            "File offline ({drive} disconnected on PC)",
            "Archivo sin conexión ({drive} desconectado en el PC)",
            "Arquivo offline ({drive} desconectado no PC)",
            "Datei offline ({drive} am PC getrennt)",
            "File offline ({drive} scollegato dal PC)",
        )
        .replace("{drive}", &drive);
        return (StatusCode::SERVICE_UNAVAILABLE, msg).into_response();
    }

    let mut file = match File::open(&item.file_path).await {
        Ok(f) => f,
        Err(_) => {
            return (
                StatusCode::SERVICE_UNAVAILABLE,
                crate::i18n::pick6(
                    "Fichier inaccessible sur le PC",
                    "File inaccessible on PC",
                    "Archivo inaccesible en el PC",
                    "Arquivo inacessível no PC",
                    "Datei auf dem PC nicht erreichbar",
                    "File inaccessibile sul PC",
                ),
            )
                .into_response();
        }
    };
    let Ok(meta) = file.metadata().await else {
        return (
            StatusCode::INTERNAL_SERVER_ERROR,
            crate::i18n::pick6(
                "Erreur métadonnées fichier",
                "File metadata error",
                "Error de metadatos del archivo",
                "Erro nos metadados do arquivo",
                "Fehler bei den Dateimetadaten",
                "Errore metadati del file",
            ),
        )
            .into_response();
    };
    let file_size = meta.len();
    let content_type = mime_for_video_ext(&item.extension);
    let client_guard = peer_ip.map(|ip| state.register_stream_client(ip));

    if let Some(range_val) = headers.get(header::RANGE).and_then(|v| v.to_str().ok()) {
        let Some((start, end)) = parse_byte_range(range_val, file_size) else {
            let mut resp = (StatusCode::RANGE_NOT_SATISFIABLE, "Range not satisfiable").into_response();
            if let Ok(cr) = HeaderValue::from_str(&format!("bytes */{file_size}")) {
                resp.headers_mut().insert(header::CONTENT_RANGE, cr);
            }
            return resp;
        };

        let Some(chunk_len) = end.checked_sub(start).and_then(|d| d.checked_add(1)) else {
            return (StatusCode::RANGE_NOT_SATISFIABLE, "Range not satisfiable").into_response();
        };

        if file.seek(SeekFrom::Start(start)).await.is_err() {
            return (StatusCode::INTERNAL_SERVER_ERROR, "Seek error").into_response();
        }

        let limited = file.take(chunk_len);
        let stream = async_reader_stream(limited, stream_permit, client_guard);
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

    let stream = async_reader_stream(file, stream_permit, client_guard);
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
    client_guard: Option<StreamClientGuard>,
) -> impl futures_util::Stream<Item = Result<Bytes, std::io::Error>> + Send + 'static {
    let initial_buf = BytesMut::with_capacity(STREAM_CHUNK_SIZE);
    futures_util::stream::unfold(
        (Some(reader), initial_buf, permit, client_guard),
        |(mut reader_opt, mut buf, permit, client_guard)| async move {
            let r = reader_opt.as_mut()?;
            buf.clear();
            if buf.capacity() < STREAM_CHUNK_SIZE {
                buf.reserve(STREAM_CHUNK_SIZE);
            }
            match r.read_buf(&mut buf).await {
                Ok(0) => None,
                Ok(_) => {
                    let chunk = buf.split().freeze();
                    Some((Ok(chunk), (reader_opt, buf, permit, client_guard)))
                }
                Err(e) => {
                    // Drop the reader so the stream terminates cleanly on the next poll
                    Some((Err(e), (None, buf, permit, client_guard)))
                }
            }
        },
    )
}

async fn subtitle_handler(
    State(state): State<Arc<AppState>>,
    peer: Option<Extension<ConnectInfo<SocketAddr>>>,
    AxumPath((id, sub_index)): AxumPath<(String, usize)>,
    headers: HeaderMap,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if let Some(Extension(ConnectInfo(addr))) = peer {
        state.touch_client(addr.ip());
    }
    if !is_valid_item_id(&id) || sub_index > 32 {
        return (StatusCode::BAD_REQUEST, "Invalid parameter").into_response();
    }

    let item_opt = state.catalog.read().await.iter().find(|i| i.id == id).cloned();
    let Some(item) = item_opt else {
        return (
            StatusCode::NOT_FOUND,
            crate::i18n::pick6(
                "Média introuvable",
                "Media not found",
                "Archivo no encontrado",
                "Mídia não encontrada",
                "Medium nicht gefunden",
                "File multimediale non trovato",
            ),
        )
            .into_response();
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
        if is_dangerous_reparse_point(&p, &meta) || !meta.is_file() {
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
        SubCheck::NotFound => return (StatusCode::NOT_FOUND, "Subtitle not found").into_response(),
        SubCheck::Forbidden => return (StatusCode::FORBIDDEN, "Subtitle forbidden").into_response(),
        SubCheck::TooLarge => {
            return (StatusCode::PAYLOAD_TOO_LARGE, "Subtitle too large").into_response()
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
        Err(_) => (StatusCode::SERVICE_UNAVAILABLE, "Subtitle unavailable").into_response(),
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
    peer: Option<Extension<ConnectInfo<SocketAddr>>>,
    AxumPath(id): AxumPath<String>,
    headers: HeaderMap,
    Json(req): Json<SaveProgressRequest>,
) -> Response {
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if let Some(Extension(ConnectInfo(addr))) = peer {
        state.touch_client(addr.ip());
    }
    if !is_valid_item_id(&id) {
        return (StatusCode::BAD_REQUEST, "Invalid identifier").into_response();
    }
    if req.position_ms > MAX_PROGRESS_MS
        || req.duration_ms > MAX_PROGRESS_MS
        || (req.duration_ms > 0 && req.position_ms > req.duration_ms.saturating_add(60_000))
    {
        return (StatusCode::BAD_REQUEST, "Invalid progress bounds").into_response();
    }

    // Security: reject unknown media IDs so progress.json cannot grow unboundedly
    let exists = state.catalog.read().await.iter().any(|i| i.id == id);
    if !exists {
        return (StatusCode::NOT_FOUND, "Unknown media").into_response();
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
            "serverId": state.server_id,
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
