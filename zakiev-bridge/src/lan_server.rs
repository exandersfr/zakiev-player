use crate::models::{
    default_compiled_tmdb_key, find_sibling_subtitles, opaque_folder_id, CatalogFile, MediaItem,
    ProgressFile, ProgressRecord, PublicMediaItem, PublicSubtitleEntry, ServerConfig,
    SubtitleDirIndex, BRIDGE_API_VERSION, BRIDGE_VERSION, DISCOVERY_UDP_PORT,
    MIN_CLIENT_API_VERSION,
};
use crate::security::{
    is_dangerous_reparse_point, is_deleted_on_online_drive, is_deleted_on_online_drive_cached,
    is_private_lan_ip, is_reparse_point_or_symlink, is_safe_video_file_cached,
    is_valid_host_header, is_valid_item_id, open_safe_video_file, probe_drive_root_cached,
    unix_now_secs, validate_open_file_handle_for_path, validate_safe_local_path, verify_pin_argon2,
    write_bytes_atomic, write_bytes_atomic_ex, AuthRateLimiter, DriveProbe, TokenManager,
};
use axum::{
    body::{to_bytes, Body},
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
use std::io::Read as _;
use std::net::{IpAddr, SocketAddr};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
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
const MAX_STREAMS_PER_IP: usize = 6;
const MAX_IN_FLIGHT_REQUESTS_PER_IP: usize = 8;
const HANDLER_REQUEST_TIMEOUT_SECS: u64 = 12;
const STREAM_CHUNK_READ_TIMEOUT_SECS: u64 = 30;
const LIBRARY_CACHE_TTL_SECS: u64 = 3;
const MAX_UDP_PER_IP_PER_SEC: u32 = 4;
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
    pub in_flight_requests: std::sync::Mutex<HashMap<IpAddr, usize>>,
    pub clients_ui_notify: Arc<Notify>,
    pub first_client_authed: AtomicBool,
    pub first_client_notify: Arc<Notify>,
    pub auth_alert_notify: Arc<Notify>,
    pub config_save_blocked: AtomicBool,
    pub catalog_save_blocked: AtomicBool,
    pub progress_save_blocked: AtomicBool,
    pub library_version: AtomicU64,
    pub library_cache: RwLock<Option<(Instant, u64, Bytes)>>,
    pub config_write_lock: Mutex<()>,
    pub catalog_write_lock: Mutex<()>,
    pub progress_write_lock: Mutex<()>,
    pub progress_pending_ui: std::sync::Mutex<HashMap<String, ProgressRecord>>,
    pub progress_ui_notify: Arc<Notify>,
    pub progress_dirty: AtomicBool,
    pub progress_flush_notify: Arc<Notify>,
    pub catalog_ui_notify: Arc<Notify>,
    /// Dedicated non-proxy HTTP client & runtime cache for Bridge PC ↔ PC (strictly local desktop UI only — NEVER read by LAN API routes!)
    pub peer_http_client: Client,
    pub peer_runtime: RwLock<HashMap<String, crate::peer_client::PeerRuntimeState>>,
    pub peer_progress_last_sent: std::sync::Mutex<HashMap<String, Instant>>,
}

struct InFlightIpGuard {
    state: Arc<AppState>,
    ip: IpAddr,
}

impl Drop for InFlightIpGuard {
    fn drop(&mut self) {
        if let Ok(mut map) = self.state.in_flight_requests.lock() {
            if let Some(count) = map.get_mut(&self.ip) {
                if *count <= 1 {
                    map.remove(&self.ip);
                } else {
                    *count -= 1;
                }
            }
        }
    }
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

/// Moves an unreadable existing JSON file to `<name>.corrupt-<ts>` so original data is preserved
/// before allowing future writes. Returns `true` if the file could NOT be quarantined (caller must block saves, `SEC-06`).
fn quarantine_corrupt_file_or_block(path: &Path) -> bool {
    if !path.exists() {
        return false;
    }
    if is_reparse_point_or_symlink(path) {
        return true;
    }
    let Some(fname) = path.file_name().map(|f| f.to_string_lossy().to_string()) else {
        return true;
    };
    let ts = unix_now_secs();
    let corrupt_path = path.with_file_name(format!("{fname}.corrupt-{ts}"));
    if is_reparse_point_or_symlink(&corrupt_path) {
        return true;
    }
    std::fs::rename(path, &corrupt_path).is_err()
}

impl AppState {
    pub fn load_or_init(data_dir: PathBuf) -> Self {
        let config_path = data_dir.join("config.json");
        let catalog_path = data_dir.join("catalog.json");
        let progress_path = data_dir.join("progress.json");

        let (mut config, config_ok) = load_json_resilient::<ServerConfig>(&config_path);
        let config_save_blocked = if !config_ok {
            quarantine_corrupt_file_or_block(&config_path)
        } else {
            false
        };

        let pin_was_created = config.ensure_pin_initialized();
        let (identity_changed, hmac_secret) = config.ensure_identity_and_secret();

        let (catalog_file, catalog_ok) = load_json_resilient::<CatalogFile>(&catalog_path);
        let catalog_save_blocked = if !catalog_ok {
            quarantine_corrupt_file_or_block(&catalog_path)
        } else {
            false
        };

        let (mut progress_file, progress_ok) = load_json_resilient::<ProgressFile>(&progress_path);
        let progress_save_blocked = if !progress_ok {
            quarantine_corrupt_file_or_block(&progress_path)
        } else {
            false
        };

        // Prune orphaned progress records ONLY if both catalog.json and progress.json loaded cleanly
        let mut pruned_progress = false;
        if catalog_ok && progress_ok {
            let valid_ids: HashSet<&str> = catalog_file.items.iter().map(|i| i.id.as_str()).collect();
            let before_prog = progress_file.records.len();
            progress_file.records.retain(|k, _| valid_ids.contains(k.as_str()));
            pruned_progress = progress_file.records.len() < before_prog;
        }

        // Never overwrite an existing unreadable config.json with a freshly generated PIN
        if !config_save_blocked && (pin_was_created || identity_changed || !config_path.exists()) {
            if let Ok(bytes) = serde_json::to_vec_pretty(&config) {
                let _ = write_bytes_atomic(&config_path, &bytes);
            }
        }
        if pruned_progress && !progress_save_blocked {
            if let Ok(bytes) = serde_json::to_vec(&progress_file) {
                let _ = write_bytes_atomic_ex(&progress_path, &bytes, false);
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
            in_flight_requests: std::sync::Mutex::new(HashMap::new()),
            clients_ui_notify: Arc::new(Notify::new()),
            first_client_authed: AtomicBool::new(false),
            first_client_notify: Arc::new(Notify::new()),
            auth_alert_notify: Arc::new(Notify::new()),
            config_save_blocked: AtomicBool::new(config_save_blocked),
            catalog_save_blocked: AtomicBool::new(catalog_save_blocked),
            progress_save_blocked: AtomicBool::new(progress_save_blocked),
            library_version: AtomicU64::new(1),
            library_cache: RwLock::new(None),
            config_write_lock: Mutex::new(()),
            catalog_write_lock: Mutex::new(()),
            progress_write_lock: Mutex::new(()),
            progress_pending_ui: std::sync::Mutex::new(HashMap::new()),
            progress_ui_notify: Arc::new(Notify::new()),
            progress_dirty: AtomicBool::new(false),
            progress_flush_notify: Arc::new(Notify::new()),
            catalog_ui_notify: Arc::new(Notify::new()),
            peer_http_client: crate::peer_client::build_peer_http_client(),
            peer_runtime: RwLock::new(HashMap::new()),
            peer_progress_last_sent: std::sync::Mutex::new(HashMap::new()),
        }
    }

    pub fn invalidate_library_cache(&self) {
        self.library_version.fetch_add(1, Ordering::AcqRel);
    }

    fn try_acquire_in_flight(self: &Arc<Self>, ip: IpAddr) -> Option<InFlightIpGuard> {
        let mut map = self.in_flight_requests.lock().ok()?;
        let cur = map.get(&ip).copied().unwrap_or(0);
        if cur >= MAX_IN_FLIGHT_REQUESTS_PER_IP {
            return None;
        }
        map.insert(ip, cur + 1);
        Some(InFlightIpGuard {
            state: self.clone(),
            ip,
        })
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

    /// Atomically checks per-IP stream quota (`MAX_STREAMS_PER_IP`, `SEC-09`) and registers the active stream.
    pub fn try_register_stream_client(self: &Arc<Self>, ip: IpAddr) -> Option<StreamClientGuard> {
        {
            let mut streams = self.active_streams.lock().ok()?;
            let cur = streams.get(&ip).copied().unwrap_or(0);
            if cur >= MAX_STREAMS_PER_IP {
                return None;
            }
            streams.insert(ip, cur + 1);
        }
        self.touch_client(ip);
        self.clients_ui_notify.notify_one();
        Some(StreamClientGuard {
            state: self.clone(),
            ip,
        })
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

    pub async fn save_config(&self) -> Result<(), String> {
        self.invalidate_library_cache();
        if self.config_save_blocked.load(Ordering::Acquire) {
            return Err("Sauvegarde config.json bloquée (fichier initial corrompu ou verrouillé).".to_string());
        }
        let _guard = self.config_write_lock.lock().await;
        let cfg = self.config.read().await.clone();
        let path = self.data_dir.join("config.json");
        tokio::task::spawn_blocking(move || {
            let bytes = serde_json::to_vec_pretty(&cfg)
                .map_err(|e| format!("Sérialisation config.json échouée: {e}"))?;
            write_bytes_atomic(&path, &bytes)
        })
        .await
        .map_err(|e| format!("Tâche sauvegarde config.json interrompue: {e}"))?
    }

    pub async fn save_catalog(&self) -> Result<(), String> {
        self.invalidate_library_cache();
        if self.catalog_save_blocked.load(Ordering::Acquire) {
            return Err("Sauvegarde catalog.json bloquée (fichier initial corrompu ou verrouillé).".to_string());
        }
        let _guard = self.catalog_write_lock.lock().await;
        let items = self.catalog.read().await.clone();
        let path = self.data_dir.join("catalog.json");
        tokio::task::spawn_blocking(move || {
            let wrapper = CatalogFile { items };
            let bytes = serde_json::to_vec_pretty(&wrapper)
                .map_err(|e| format!("Sérialisation catalog.json échouée: {e}"))?;
            write_bytes_atomic(&path, &bytes)
        })
        .await
        .map_err(|e| format!("Tâche sauvegarde catalog.json interrompue: {e}"))?
    }

    pub async fn save_progress(&self, write_through: bool) -> Result<(), String> {
        self.invalidate_library_cache();
        if self.progress_save_blocked.load(Ordering::Acquire) {
            return Err("Sauvegarde progress.json bloquée (fichier initial corrompu ou verrouillé).".to_string());
        }
        let _guard = self.progress_write_lock.lock().await;
        let records = self.progress.read().await.clone();
        let path = self.data_dir.join("progress.json");
        tokio::task::spawn_blocking(move || {
            let wrapper = ProgressFile { records };
            let bytes = serde_json::to_vec(&wrapper)
                .map_err(|e| format!("Sérialisation progress.json échouée: {e}"))?;
            write_bytes_atomic_ex(&path, &bytes, write_through)
        })
        .await
        .map_err(|e| format!("Tâche sauvegarde progress.json interrompue: {e}"))?
    }

    /// Removes catalog items confirmed deleted on mounted/online drives without touching `excluded_paths`
    /// (so re-adding a file at the same path later works seamlessly). Preserves items on disconnected drives.
    pub async fn remove_pruned_item_ids(
        &self,
        removed_ids: &HashSet<String>,
        notify_ui: bool,
    ) -> usize {
        if removed_ids.is_empty() || self.catalog_save_blocked.load(Ordering::Acquire) {
            return 0;
        }
        let removed_count = {
            let mut cat = self.catalog.write().await;
            let before = cat.len();
            cat.retain(|i| !removed_ids.contains(&i.id));
            before.saturating_sub(cat.len())
        };
        if removed_count == 0 {
            return 0;
        }
        {
            let mut stats = self.cached_stats.write().await;
            stats.0 = stats.0.saturating_sub(removed_count);
            if stats.1 > stats.0 {
                stats.1 = stats.0;
            }
        }
        if let Ok(mut cache) = self.ts_magic_cache.lock() {
            for id in removed_ids {
                cache.remove(id);
            }
        }
        let prog_removed = {
            let mut prog = self.progress.write().await;
            let before = prog.len();
            for id in removed_ids {
                prog.remove(id);
            }
            prog.len() != before
        };
        if prog_removed {
            self.progress_dirty.store(true, Ordering::Release);
            self.progress_flush_notify.notify_one();
        }
        let _ = self.save_catalog().await;
        if notify_ui {
            self.catalog_ui_notify.notify_one();
        }
        removed_count
    }

    /// Persists backfilled Windows volume serial numbers for legacy catalog entries seen online (`r5`).
    pub async fn backfill_volume_serials(&self, updates: &[(String, u32)]) {
        if updates.is_empty() || self.catalog_save_blocked.load(Ordering::Acquire) {
            return;
        }
        let mut changed = false;
        {
            let mut cat = self.catalog.write().await;
            let map: HashMap<&str, u32> = updates.iter().map(|(id, s)| (id.as_str(), *s)).collect();
            for item in cat.iter_mut() {
                if item.volume_serial.is_none() {
                    if let Some(&serial) = map.get(item.id.as_str()) {
                        item.volume_serial = Some(serial);
                        changed = true;
                    }
                }
            }
        }
        if changed {
            let _ = self.save_catalog().await;
        }
    }

    /// Scans the whole catalog, backfills missing `volume_serial` on online files, and prunes items
    /// whose files were confirmed deleted on the exact same online volume (`r5`).
    /// Items on disconnected/offline drives or recycled USB drive letters are preserved as offline.
    pub async fn prune_deleted_items_on_online_drives(&self, notify_ui: bool) -> usize {
        if self.catalog_save_blocked.load(Ordering::Acquire) {
            return 0;
        }
        let snapshot: Vec<(String, String, Option<u32>)> = {
            self.catalog
                .read()
                .await
                .iter()
                .map(|i| (i.id.clone(), i.file_path.clone(), i.volume_serial))
                .collect()
        };
        if snapshot.is_empty() {
            return 0;
        }
        let (removed_ids, backfills) = tokio::task::spawn_blocking(move || {
            let mut drive_cache: HashMap<PathBuf, DriveProbe> = HashMap::new();
            let mut ids = HashSet::new();
            let mut backfills: Vec<(String, u32)> = Vec::new();
            for (id, file_path, expected_serial) in snapshot {
                let p = Path::new(&file_path);
                if expected_serial.is_none() && std::fs::symlink_metadata(p).is_ok() {
                    if let Some(serial) = probe_drive_root_cached(p, Some(&mut drive_cache)).volume_serial {
                        backfills.push((id, serial));
                    }
                    continue;
                }
                if is_deleted_on_online_drive_cached(p, expected_serial, Some(&mut drive_cache)) {
                    ids.insert(id);
                }
            }
            (ids, backfills)
        })
        .await
        .unwrap_or_default();

        if !backfills.is_empty() {
            self.backfill_volume_serials(&backfills).await;
        }
        self.remove_pruned_item_ids(&removed_ids, notify_ui).await
    }

    /// Checks a single catalog item and prunes it immediately if its file was deleted on the same online drive.
    /// Returns `true` if the item was deleted and removed from the catalog.
    pub async fn prune_item_if_deleted_on_online_drive(
        &self,
        item_id: &str,
        notify_ui: bool,
    ) -> bool {
        if self.catalog_save_blocked.load(Ordering::Acquire) {
            return false;
        }
        let entry = {
            self.catalog
                .read()
                .await
                .iter()
                .find(|i| i.id == item_id)
                .map(|i| (i.file_path.clone(), i.volume_serial))
        };
        let Some((fp, expected_serial)) = entry else {
            return false;
        };
        let deleted = tokio::task::spawn_blocking(move || {
            is_deleted_on_online_drive(Path::new(&fp), expected_serial)
        })
        .await
        .unwrap_or(false);
        if !deleted {
            return false;
        }
        let mut ids = HashSet::with_capacity(1);
        ids.insert(item_id.to_string());
        self.remove_pruned_item_ids(&ids, notify_ui).await > 0
    }
}

/// Resilient JSON loader with short retry loop on both primary and `.bak` files
/// (handles transient antivirus/update locks, `SEC-06`). Returns `(value, true)` when cleanly read
/// or genuinely absent, and `(Default, false)` when an existing file could not be read/parsed.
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
        for attempt in 0..3u32 {
            match std::fs::read_to_string(&bak) {
                Ok(s) => {
                    if let Ok(parsed) = serde_json::from_str::<T>(s.trim_start_matches('\u{feff}')) {
                        return (parsed, true);
                    }
                }
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => break,
                Err(_) => {}
            }
            if attempt + 1 < 3 {
                std::thread::sleep(Duration::from_millis(100));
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
    // Fail-closed if ConnectInfo is missing (`SEC-11`)
    let Some(ConnectInfo(addr)) = req.extensions().get::<ConnectInfo<SocketAddr>>().copied() else {
        return (StatusCode::INTERNAL_SERVER_ERROR, "Server configuration error").into_response();
    };
    let peer_ip = addr.ip();
    if !is_private_lan_ip(peer_ip) {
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

    // Per-IP in-flight request cap (`SEC-01`) so a slow client cannot exhaust global ConcurrencyLimitLayer(64)
    let Some(_in_flight_guard) = state.try_acquire_in_flight(peer_ip) else {
        return (
            StatusCode::TOO_MANY_REQUESTS,
            crate::i18n::pick6(
                "Trop de requêtes simultanées",
                "Too many concurrent requests",
                "Demasiadas solicitudes simultáneas",
                "Muitas solicitações simultâneas",
                "Zu viele gleichzeitige Anfragen",
                "Troppe richieste simultanee",
            ),
        )
            .into_response();
    };

    // Handler timeout under ConcurrencyLimitLayer (`SEC-01`): aborts slow-body POSTs without cutting
    // off streaming response bodies (which stream after `next.run(req)` returns the Response).
    let mut resp = match tokio::time::timeout(
        Duration::from_secs(HANDLER_REQUEST_TIMEOUT_SECS),
        next.run(req),
    )
    .await
    {
        Ok(r) => r,
        Err(_) => {
            return (StatusCode::REQUEST_TIMEOUT, "Request timeout").into_response();
        }
    };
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

async fn ping_handler(
    State(state): State<Arc<AppState>>,
    headers: HeaderMap,
) -> Json<PingResponse> {
    let server_name = state.config.read().await.server_name.clone();
    // Hide library item counters from unauthenticated callers (`SEC-08`, 100% compatible with Android v2.4.0)
    let is_authed = extract_bearer_token(&headers)
        .map(|t| state.tokens.verify_session_token(t))
        .unwrap_or(false);
    let (total, online) = if is_authed {
        *state.cached_stats.read().await
    } else {
        (0, 0)
    };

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
    body: Body,
) -> Response {
    let ip = addr.ip();
    // Check lockout & anti-burst lock BEFORE reading request body (`SEC-01`, `SEC-H4`)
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

    let raw_bytes = match to_bytes(body, 4 * 1024).await {
        Ok(b) => b,
        Err(_) => return (StatusCode::BAD_REQUEST, "Invalid request body").into_response(),
    };
    let req: AuthRequest = match serde_json::from_slice(&raw_bytes) {
        Ok(r) => r,
        Err(_) => return (StatusCode::BAD_REQUEST, "Invalid JSON payload").into_response(),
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

    let candidate = req.pin.trim().to_string();
    if candidate.is_empty() || candidate.len() > 64 {
        if state.rate_limiter.record_failure(ip) {
            state.auth_alert_notify.notify_one();
        }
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
        if state.rate_limiter.record_failure(ip) {
            state.auth_alert_notify.notify_one();
        }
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
    // Ensure a freshly connected client gets an immediate live library check (including deleted-file pruning)
    state.invalidate_library_cache();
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
    server_time_secs: u64,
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

    // Short TTL response cache (3s) invalidated on catalog/config/progress changes (`SEC-09`)
    let ver = state.library_version.load(Ordering::Acquire);
    {
        let cache = state.library_cache.read().await;
        if let Some((cached_at, cached_ver, ref payload)) = *cache {
            if cached_ver == ver && cached_at.elapsed() < Duration::from_secs(LIBRARY_CACHE_TTL_SECS) {
                return (
                    StatusCode::OK,
                    [(header::CONTENT_TYPE, "application/json")],
                    payload.clone(),
                )
                    .into_response();
            }
        }
    }

    let server_name = state.config.read().await.server_name.clone();
    let items = state.catalog.read().await.clone();
    let progress = state.progress.read().await.clone();
    let ts_cache = state.ts_magic_cache.clone();
    let allow_prune = !state.catalog_save_blocked.load(Ordering::Acquire);

    let (public_items, total_count, online_count, pruned_ids, backfills) =
        tokio::task::spawn_blocking(move || {
            let mut sub_index = SubtitleDirIndex::default();
            let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();
            let mut drive_cache: HashMap<PathBuf, DriveProbe> = HashMap::new();
            let mut pruned_ids: HashSet<String> = HashSet::new();
            let mut backfills: Vec<(String, u32)> = Vec::new();
            let mut total_count = 0usize;
            let mut online_count = 0usize;
            let mut out = Vec::with_capacity(items.len());
            for item in items {
                let p = Path::new(&item.file_path);
                let is_available = is_safe_video_file_cached(
                    p,
                    &item.extension,
                    Some(&mut ancestor_cache),
                    Some((&item.id, &ts_cache)),
                );
                if is_available && item.volume_serial.is_none() && allow_prune {
                    if let Some(serial) =
                        probe_drive_root_cached(p, Some(&mut drive_cache)).volume_serial
                    {
                        backfills.push((item.id.clone(), serial));
                    }
                }
                if !is_available
                    && allow_prune
                    && is_deleted_on_online_drive_cached(
                        p,
                        item.volume_serial,
                        Some(&mut drive_cache),
                    )
                {
                    pruned_ids.insert(item.id);
                    continue;
                }
                total_count += 1;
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
                out.push(PublicMediaItem {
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
                });
            }
            (out, total_count, online_count, pruned_ids, backfills)
        })
        .await
        .unwrap_or_else(|_| (Vec::new(), 0, 0, HashSet::new(), Vec::new()));

    if !backfills.is_empty() {
        state.backfill_volume_serials(&backfills).await;
    }
    let cache_ver = if !pruned_ids.is_empty() || !backfills.is_empty() {
        if !pruned_ids.is_empty() {
            let _ = state.remove_pruned_item_ids(&pruned_ids, true).await;
        }
        state.library_version.load(Ordering::Acquire)
    } else {
        ver
    };

    *state.cached_stats.write().await = (total_count, online_count);

    let resp_obj = LibraryResponse {
        server_name,
        server_id: state.server_id.clone(),
        version: BRIDGE_VERSION,
        api_version: BRIDGE_API_VERSION,
        min_client_api_version: MIN_CLIENT_API_VERSION,
        server_time_secs: unix_now_secs(),
        items: public_items,
    };
    let Ok(serialized) = serde_json::to_vec(&resp_obj) else {
        return StatusCode::INTERNAL_SERVER_ERROR.into_response();
    };
    let payload = Bytes::from(serialized);
    if state.library_version.load(Ordering::Acquire) == cache_ver {
        *state.library_cache.write().await = Some((Instant::now(), cache_ver, payload.clone()));
    }
    (
        StatusCode::OK,
        [(header::CONTENT_TYPE, "application/json")],
        payload,
    )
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
    if state.prune_item_if_deleted_on_online_drive(&id, true).await {
        return (
            StatusCode::NOT_FOUND,
            crate::i18n::pick6(
                "Fichier supprimé du disque — retiré de Zakiev Bridge",
                "File deleted from disk — removed from Zakiev Bridge",
                "Archivo eliminado del disco — retirado de Zakiev Bridge",
                "Arquivo excluído do disco — removido do Zakiev Bridge",
                "Datei vom Datenträger gelöscht — aus Zakiev Bridge entfernt",
                "File eliminato dal disco — rimosso da Zakiev Bridge",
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

    // Per-IP stream quota (`SEC-09`) BEFORE taking a global semaphore slot
    let client_guard = if let Some(ip) = peer_ip {
        match state.try_register_stream_client(ip) {
            Some(g) => Some(g),
            None => {
                return (
                    StatusCode::TOO_MANY_REQUESTS,
                    crate::i18n::pick6(
                        "Trop de flux vidéo simultanés depuis cet appareil",
                        "Too many concurrent video streams from this device",
                        "Demasiadas transmisiones simultáneas desde este dispositivo",
                        "Muitos fluxos de vídeo simultâneos deste dispositivo",
                        "Zu viele gleichzeitige Videostreams von diesem Gerät",
                        "Troppi flussi video simultanei da questo dispositivo",
                    ),
                )
                    .into_response();
            }
        }
    } else {
        None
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

    // Single check-and-open sequence via handle validation (`SEC-04`, `SEC-07`, zero TOCTOU)
    let path_buf = PathBuf::from(&item.file_path);
    let ext_clone = item.extension.clone();
    let item_id_clone = item.id.clone();
    let ts_cache = state.ts_magic_cache.clone();
    let open_res = tokio::task::spawn_blocking(move || {
        open_safe_video_file(&path_buf, &ext_clone, Some((&item_id_clone, &ts_cache)))
    })
    .await
    .unwrap_or_else(|_| Err("Join error".to_string()));

    let (std_file, file_size) = match open_res {
        Ok(v) => v,
        Err(_) => {
            if state.prune_item_if_deleted_on_online_drive(&item.id, true).await {
                return (
                    StatusCode::NOT_FOUND,
                    crate::i18n::pick6(
                        "Fichier supprimé du disque — retiré de Zakiev Bridge",
                        "File deleted from disk — removed from Zakiev Bridge",
                        "Archivo eliminado del disco — retirado de Zakiev Bridge",
                        "Arquivo excluído do disco — removido do Zakiev Bridge",
                        "Datei vom Datenträger gelöscht — aus Zakiev Bridge entfernt",
                        "File eliminato dal disco — rimosso da Zakiev Bridge",
                    ),
                )
                    .into_response();
            }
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
    };
    let mut file = File::from_std(std_file);
    let content_type = mime_for_video_ext(&item.extension);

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
            match tokio::time::timeout(
                Duration::from_secs(STREAM_CHUNK_READ_TIMEOUT_SECS),
                r.read_buf(&mut buf),
            )
            .await
            {
                Ok(Ok(0)) => None,
                Ok(Ok(_)) => {
                    let chunk = buf.split().freeze();
                    Some((Ok(chunk), (reader_opt, buf, permit, client_guard)))
                }
                Ok(Err(e)) => {
                    // Drop the reader so the stream terminates cleanly on the next poll
                    Some((Err(e), (None, buf, permit, client_guard)))
                }
                Err(_) => Some((
                    Err(std::io::Error::new(
                        std::io::ErrorKind::TimedOut,
                        "Stream read timeout",
                    )),
                    (None, buf, permit, client_guard),
                )),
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
    enum SubReadResult {
        NotFound,
        Forbidden,
        TooLarge,
        Unavailable,
        Ok(Vec<u8>),
    }

    // Single handle open + validation + bounded read via .take(MAX + 1) (`SEC-07`, zero TOCTOU)
    let read_res = tokio::task::spawn_blocking(move || {
        let Some(sub) = find_sibling_subtitles(&video_path).into_iter().nth(sub_index) else {
            return SubReadResult::NotFound;
        };
        let p = PathBuf::from(sub.path);
        if validate_safe_local_path(&p).is_err() {
            return SubReadResult::Forbidden;
        }
        let Ok(link_meta) = std::fs::symlink_metadata(&p) else {
            return SubReadResult::NotFound;
        };
        if is_dangerous_reparse_point(&p, &link_meta) || !link_meta.is_file() {
            return SubReadResult::Forbidden;
        }
        let Ok(file) = std::fs::File::open(&p) else {
            return SubReadResult::Unavailable;
        };
        if validate_open_file_handle_for_path(&file, &p).is_err() {
            return SubReadResult::Forbidden;
        }
        let Ok(meta) = file.metadata() else {
            return SubReadResult::Unavailable;
        };
        if !meta.is_file() {
            return SubReadResult::Forbidden;
        }
        if meta.len() > MAX_SUBTITLE_READ_BYTES {
            return SubReadResult::TooLarge;
        }
        let mut buf = Vec::with_capacity((meta.len() as usize).min(64 * 1024));
        if file
            .take(MAX_SUBTITLE_READ_BYTES.saturating_add(1))
            .read_to_end(&mut buf)
            .is_err()
        {
            return SubReadResult::Unavailable;
        }
        if (buf.len() as u64) > MAX_SUBTITLE_READ_BYTES {
            return SubReadResult::TooLarge;
        }
        SubReadResult::Ok(buf)
    })
    .await
    .unwrap_or(SubReadResult::Unavailable);

    match read_res {
        SubReadResult::NotFound => (StatusCode::NOT_FOUND, "Subtitle not found").into_response(),
        SubReadResult::Forbidden => (StatusCode::FORBIDDEN, "Subtitle forbidden").into_response(),
        SubReadResult::TooLarge => {
            (StatusCode::PAYLOAD_TOO_LARGE, "Subtitle too large").into_response()
        }
        SubReadResult::Unavailable => {
            (StatusCode::SERVICE_UNAVAILABLE, "Subtitle unavailable").into_response()
        }
        SubReadResult::Ok(bytes) => (
            StatusCode::OK,
            [(header::CONTENT_TYPE, "text/plain; charset=utf-8")],
            bytes,
        )
            .into_response(),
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
    body: Body,
) -> Response {
    // Verify session & item ID BEFORE reading body bytes (`SEC-01`)
    if let Err(resp) = require_session(&state, &headers) {
        return resp;
    }
    if let Some(Extension(ConnectInfo(addr))) = peer {
        state.touch_client(addr.ip());
    }
    if !is_valid_item_id(&id) {
        return (StatusCode::BAD_REQUEST, "Invalid identifier").into_response();
    }
    let raw_bytes = match to_bytes(body, 16 * 1024).await {
        Ok(b) => b,
        Err(_) => return (StatusCode::BAD_REQUEST, "Invalid request body").into_response(),
    };
    let req: SaveProgressRequest = match serde_json::from_slice(&raw_bytes) {
        Ok(r) => r,
        Err(_) => return (StatusCode::BAD_REQUEST, "Invalid JSON payload").into_response(),
    };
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
    state.invalidate_library_cache();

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
    let mut per_ip_window: HashMap<IpAddr, u32> = HashMap::new();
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
            per_ip_window.clear();
        }
        if responses_in_window >= 20 {
            continue;
        }
        // Per-IP UDP rate limit (`SEC-09`)
        if !per_ip_window.contains_key(&peer.ip()) && per_ip_window.len() >= 256 {
            continue;
        }
        let ip_cnt = per_ip_window.entry(peer.ip()).or_insert(0);
        if *ip_cnt >= MAX_UDP_PER_IP_PER_SEC {
            continue;
        }
        *ip_cnt += 1;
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

    #[tokio::test]
    async fn prune_removes_deleted_files_on_online_drive_and_preserves_offline_and_existing() {
        let base = std::env::temp_dir().join(format!(
            "zakiev_lan_prune_{}_{}",
            std::process::id(),
            unix_now_secs()
        ));
        let data_dir = base.join("data");
        let media_dir = base.join("media");
        std::fs::create_dir_all(&data_dir).unwrap();
        std::fs::create_dir_all(&media_dir).unwrap();

        let keep_file = media_dir.join("KeepMovie.mkv");
        let gone_file = media_dir.join("GoneMovie.mkv");
        let click_gone_file = media_dir.join("ClickGone.mkv");
        std::fs::write(&keep_file, b"keep").unwrap();
        std::fs::write(&gone_file, b"gone").unwrap();
        std::fs::write(&click_gone_file, b"click").unwrap();

        let real_serial = crate::security::get_volume_serial_for_path(&keep_file);
        let mk_item = |id: &str, path: &Path, volume_serial: Option<u32>| MediaItem {
            id: id.to_string(),
            file_path: path.to_string_lossy().to_string(),
            file_name: path
                .file_name()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_default(),
            title: id.to_string(),
            folder_path: path
                .parent()
                .map(|p| p.to_string_lossy().to_string())
                .unwrap_or_default(),
            folder_name: "media".to_string(),
            size_bytes: 1024,
            extension: "mkv".to_string(),
            added_at: 1,
            drive_label: Some("Disque C:".to_string()),
            volume_serial,
            tmdb: None,
        };

        let state = AppState::load_or_init(data_dir);
        let recycled_usb_file = media_dir.join("FromAnotherExternalDisk.mkv");
        let wrong_serial = real_serial.map(|s| s ^ 0x1234_5678).or(Some(0xBEEF_CAFE));
        let mut initial_items = vec![
            mk_item("id_keep", &keep_file, None),
            mk_item("id_gone", &gone_file, real_serial),
            mk_item("id_click", &click_gone_file, real_serial),
            mk_item("id_recycled_usb", &recycled_usb_file, wrong_serial),
        ];

        #[cfg(windows)]
        let offline_added = {
            let unused = (b'D'..=b'Z').rev().find(|&b| {
                let root = format!("{}:\\", b as char);
                std::fs::metadata(&root).is_err()
            });
            if let Some(letter) = unused {
                let offline_path =
                    PathBuf::from(format!("{}:\\Films\\ExternalDisk.mkv", letter as char));
                initial_items.push(mk_item("id_offline", &offline_path, Some(0xABCD_EF01)));
                true
            } else {
                false
            }
        };
        #[cfg(not(windows))]
        let offline_added = false;

        *state.catalog.write().await = initial_items;
        state.progress.write().await.insert(
            "id_gone".to_string(),
            ProgressRecord {
                position_ms: 120_000,
                duration_ms: 600_000,
                updated_at: 100,
            },
        );

        // Delete one file before batch prune
        std::fs::remove_file(&gone_file).unwrap();
        let pruned = state.prune_deleted_items_on_online_drives(false).await;
        assert_eq!(pruned, 1);
        {
            let cat = state.catalog.read().await;
            let kept = cat.iter().find(|i| i.id == "id_keep").expect("keep item preserved");
            assert_eq!(kept.volume_serial, real_serial, "legacy online item must backfill volume_serial");
            assert!(!cat.iter().any(|i| i.id == "id_gone"));
            assert!(cat.iter().any(|i| i.id == "id_click"));
            assert!(
                cat.iter().any(|i| i.id == "id_recycled_usb"),
                "item from a different volume_serial on same drive letter MUST NEVER be pruned"
            );
            if offline_added {
                assert!(cat.iter().any(|i| i.id == "id_offline"));
            }
        }
        assert!(!state.progress.read().await.contains_key("id_gone"));
        // Auto-pruned paths must NOT be added to excluded_paths
        assert!(state.config.read().await.excluded_paths.is_empty());

        // Single-item click check: still present -> false; deleted -> true & removed
        assert!(!state.prune_item_if_deleted_on_online_drive("id_click", false).await);
        std::fs::remove_file(&click_gone_file).unwrap();
        assert!(state.prune_item_if_deleted_on_online_drive("id_click", false).await);
        assert!(!state.catalog.read().await.iter().any(|i| i.id == "id_click"));
        if offline_added {
            assert!(!state.prune_item_if_deleted_on_online_drive("id_offline", false).await);
            assert!(state.catalog.read().await.iter().any(|i| i.id == "id_offline"));
        }

        let _ = std::fs::remove_dir_all(&base);
    }
}
