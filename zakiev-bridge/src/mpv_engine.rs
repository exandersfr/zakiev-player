use crate::models::{OFFICIAL_GITHUB_REPO, BRIDGE_VERSION};
use crate::security::{is_reparse_point_or_symlink, sha256_hex_file};
use crate::updater::is_allowed_github_url;
use futures_util::StreamExt;
use libloading::Library;
use reqwest::redirect::Policy;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::ffi::{c_char, c_double, c_int, c_void, CStr, CString};
use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};
use tokio::io::AsyncWriteExt;

/// Pinned official LGPL x86_64 libmpv archive (mpv v0.42.0, single self-contained libmpv-2.dll).
pub const ENGINE_ARCHIVE_SHA256: &str =
    "af91fbd64da407caa519c5df7ac045e7306bba08fe71e839b154d835d08012c3";
pub const ENGINE_DLL_SHA256: &str =
    "cf0c240d16cb0c0761c700e9f1ba0a93f0722b77e2241b6521c1cd625665d069";
pub const ENGINE_FALLBACK_URL: &str =
    "https://github.com/zhongfly/mpv-winbuild/releases/download/2026-12-19-af46702b05/mpv-dev-lgpl-x86_64-20261219-git-af46702b05.7z";

const MAX_ENGINE_ARCHIVE_BYTES: u64 = 64 * 1024 * 1024;
const MAX_ENGINE_DLL_BYTES: u64 = 160 * 1024 * 1024;

// libmpv C ABI constants (verified against include/mpv/client.h API 2.7)
const MPV_FORMAT_NONE: c_int = 0;
const MPV_FORMAT_STRING: c_int = 1;
const MPV_FORMAT_FLAG: c_int = 3;
const MPV_FORMAT_INT64: c_int = 4;
const MPV_FORMAT_DOUBLE: c_int = 5;

const MPV_EVENT_NONE: c_int = 0;
const MPV_EVENT_SHUTDOWN: c_int = 1;
const MPV_EVENT_END_FILE: c_int = 7;
const MPV_EVENT_FILE_LOADED: c_int = 8;
const MPV_EVENT_PLAYBACK_RESTART: c_int = 21;
const MPV_EVENT_PROPERTY_CHANGE: c_int = 22;

const MPV_END_FILE_REASON_EOF: c_int = 0;
const MPV_END_FILE_REASON_ERROR: c_int = 4;

const OBS_TIME_POS: u64 = 1;
const OBS_DURATION: u64 = 2;
const OBS_PAUSE: u64 = 3;
const OBS_EOF_REACHED: u64 = 4;
const OBS_PAUSED_FOR_CACHE: u64 = 5;
const OBS_VOLUME: u64 = 6;
const OBS_MUTE: u64 = 7;
const OBS_SPEED: u64 = 8;
const OBS_TRACK_LIST: u64 = 9;
const OBS_AID: u64 = 10;
const OBS_SID: u64 = 11;
const OBS_SUB_VIS: u64 = 12;

#[repr(C)]
struct MpvEvent {
    event_id: c_int,
    error: c_int,
    reply_userdata: u64,
    data: *mut c_void,
}

#[repr(C)]
struct MpvEventProperty {
    name: *const c_char,
    format: c_int,
    data: *mut c_void,
}

#[repr(C)]
struct MpvEventEndFile {
    reason: c_int,
    error: c_int,
    playlist_entry_id: i64,
    playlist_insert_id: i64,
    playlist_insert_num_entries: c_int,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EngineStatus {
    pub installed: bool,
    pub install_dir: String,
    pub dll_path: String,
    pub estimated_download_mb: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlayerTrack {
    pub id: i64,
    pub track_type: String,
    pub title: String,
    pub lang: String,
    pub codec: String,
    pub selected: bool,
    pub external: bool,
    pub default_track: bool,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerStateSnapshot {
    pub active: bool,
    pub paused: bool,
    pub buffering: bool,
    pub eof: bool,
    pub position_secs: f64,
    pub duration_secs: f64,
    pub volume: f64,
    pub muted: bool,
    pub speed: f64,
    pub aspect_mode: String,
    pub sub_visible: bool,
    pub audio_tracks: Vec<PlayerTrack>,
    pub subtitle_tracks: Vec<PlayerTrack>,
    pub active_audio_id: Option<i64>,
    pub active_sub_id: Option<i64>,
    pub error: Option<String>,
}

impl Default for PlayerStateSnapshot {
    fn default() -> Self {
        Self {
            active: false,
            paused: false,
            buffering: false,
            eof: false,
            position_secs: 0.0,
            duration_secs: 0.0,
            volume: 100.0,
            muted: false,
            speed: 1.0,
            aspect_mode: "fit".to_string(),
            sub_visible: true,
            audio_tracks: Vec::new(),
            subtitle_tracks: Vec::new(),
            active_audio_id: None,
            active_sub_id: None,
            error: None,
        }
    }
}

#[derive(Debug, Clone)]
pub enum PlayerCallbackEvent {
    State(PlayerStateSnapshot),
    ProgressTick {
        position_ms: u64,
        duration_ms: u64,
        force_save: bool,
    },
    EndOfFile,
    PlaybackError(String),
}

/// Candidate directories for storing the on-demand libmpv engine (NEVER next to the .exe):
/// 1. `%ProgramFiles%\Zakiev Bridge\engine` (only if already present or writable without UAC/admin)
/// 2. `%APPDATA%\Zakiev Bridge\engine` (Windows AppData\Roaming — zero admin rights required)
fn program_files_engine_dir() -> Option<PathBuf> {
    std::env::var("ProgramFiles")
        .ok()
        .filter(|s| !s.trim().is_empty())
        .map(|pf| PathBuf::from(pf).join("Zakiev Bridge").join("engine"))
}

fn roaming_engine_dir() -> PathBuf {
    if let Ok(appdata) = std::env::var("APPDATA") {
        if !appdata.trim().is_empty() {
            return PathBuf::from(appdata).join("Zakiev Bridge").join("engine");
        }
    }
    crate::models::data_dir().join("engine")
}

fn is_dir_writable_without_uac(dir: &Path) -> bool {
    if is_reparse_point_or_symlink(dir) {
        return false;
    }
    if !dir.exists() && fs::create_dir_all(dir).is_err() {
        return false;
    }
    let probe = dir.join(".zakiev-write-probe.tmp");
    match fs::OpenOptions::new()
        .create(true)
        .write(true)
        .truncate(true)
        .open(&probe)
    {
        Ok(_) => {
            let _ = fs::remove_file(&probe);
            true
        }
        Err(_) => false,
    }
}

/// Returns the best install directory without ever requesting UAC/admin elevation.
pub fn resolve_engine_install_dir() -> PathBuf {
    if let Some(pf_dir) = program_files_engine_dir() {
        if pf_dir.join("libmpv-2.dll").is_file() || is_dir_writable_without_uac(&pf_dir) {
            return pf_dir;
        }
    }
    let roaming = roaming_engine_dir();
    let _ = fs::create_dir_all(&roaming);
    roaming
}

/// Finds an already-installed libmpv-2.dll (Program Files first, then AppData\Roaming).
/// Never looks next to the `.exe` or in PATH.
pub fn find_installed_engine_dll() -> Option<PathBuf> {
    let mut candidates = Vec::with_capacity(2);
    if let Some(pf) = program_files_engine_dir() {
        candidates.push(pf.join("libmpv-2.dll"));
    }
    candidates.push(roaming_engine_dir().join("libmpv-2.dll"));

    for p in candidates {
        if p.is_file() && !is_reparse_point_or_symlink(&p) {
            if let Ok(meta) = fs::metadata(&p) {
                if meta.len() > 5_000_000 && meta.len() <= MAX_ENGINE_DLL_BYTES {
                    return Some(p);
                }
            }
        }
    }
    None
}

pub fn get_engine_status() -> EngineStatus {
    if let Some(dll) = find_installed_engine_dll() {
        let dir = dll
            .parent()
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_default();
        return EngineStatus {
            installed: true,
            install_dir: dir,
            dll_path: dll.to_string_lossy().to_string(),
            estimated_download_mb: 28.4,
        };
    }
    let target_dir = resolve_engine_install_dir();
    let target_dll = target_dir.join("libmpv-2.dll");
    EngineStatus {
        installed: false,
        install_dir: target_dir.to_string_lossy().to_string(),
        dll_path: target_dll.to_string_lossy().to_string(),
        estimated_download_mb: 28.4,
    }
}

pub fn engine_download_urls() -> Vec<String> {
    vec![
        format!(
            "https://github.com/{OFFICIAL_GITHUB_REPO}/releases/download/engine-mpv-v1/mpv-dev-lgpl-x86_64.7z"
        ),
        ENGINE_FALLBACK_URL.to_string(),
    ]
}

fn shared_engine_http_client() -> Result<&'static Client, String> {
    static CLIENT: OnceLock<Result<Client, String>> = OnceLock::new();
    CLIENT
        .get_or_init(|| {
            let policy = Policy::custom(|attempt| {
                if attempt.previous().len() >= 5 {
                    return attempt.error("Trop de redirections GitHub.");
                }
                if !is_allowed_github_url(attempt.url().as_str()) {
                    return attempt.error("Redirection hors domaine GitHub refusée.");
                }
                attempt.follow()
            });
            Client::builder()
                .timeout(Duration::from_secs(300))
                .connect_timeout(Duration::from_secs(15))
                .redirect(policy)
                .user_agent(format!("ZakievBridge/{BRIDGE_VERSION}"))
                .build()
                .map_err(|_| "Impossible d'initialiser le client HTTPS.".to_string())
        })
        .as_ref()
        .map_err(Clone::clone)
}

/// Downloads the pinned LGPL libmpv archive over HTTPS, verifies archive SHA-256,
/// extracts ONLY `libmpv-2.dll` in pure Rust, verifies DLL SHA-256, and installs it
/// into `%ProgramFiles%\Zakiev Bridge\engine` (if writable) or `%APPDATA%\Zakiev Bridge\engine`.
pub async fn download_and_install_engine<F>(mut on_progress: F) -> Result<PathBuf, String>
where
    F: FnMut(u8, &str),
{
    if let Some(existing) = find_installed_engine_dll() {
        let actual = sha256_hex_file(&existing)?;
        if actual.eq_ignore_ascii_case(ENGINE_DLL_SHA256) {
            on_progress(100, "Moteur vidéo déjà installé et vérifié.");
            return Ok(existing);
        }
        // Corrupted or stale DLL -> remove and reinstall cleanly
        let _ = fs::remove_file(&existing);
    }

    let install_dir = resolve_engine_install_dir();
    if is_reparse_point_or_symlink(&install_dir) {
        return Err("Dossier d'installation du moteur invalide (lien symbolique).".to_string());
    }
    fs::create_dir_all(&install_dir)
        .map_err(|e| format!("Impossible de créer le dossier du moteur vidéo : {e}"))?;

    let archive_tmp = install_dir.join("libmpv-engine.7z.part");
    let dll_tmp = install_dir.join("libmpv-2.dll.part");
    let dll_final = install_dir.join("libmpv-2.dll");
    let _ = fs::remove_file(&archive_tmp);
    let _ = fs::remove_file(&dll_tmp);

    let client = shared_engine_http_client()?;
    on_progress(2, "Connexion à GitHub...");

    let mut response_opt = None;
    let mut last_err = String::new();
    for url in engine_download_urls() {
        if !is_allowed_github_url(&url) {
            continue;
        }
        match client.get(&url).send().await {
            Ok(resp) if resp.status().is_success() => {
                response_opt = Some(resp);
                break;
            }
            Ok(resp) => {
                last_err = format!("HTTP {}", resp.status().as_u16());
            }
            Err(e) => {
                last_err = e.to_string();
            }
        }
    }

    let resp = response_opt.ok_or_else(|| {
        format!("Impossible de télécharger le moteur vidéo libmpv ({last_err}).")
    })?;

    let total = resp.content_length().unwrap_or(29_735_068);
    if total > MAX_ENGINE_ARCHIVE_BYTES {
        return Err("Archive du moteur vidéo trop volumineuse.".to_string());
    }

    let mut file = tokio::fs::File::create(&archive_tmp)
        .await
        .map_err(|e| format!("Impossible d'écrire le fichier temporaire : {e}"))?;

    let mut downloaded: u64 = 0;
    let mut last_pct: u8 = 0;
    let mut stream = resp.bytes_stream();
    while let Some(chunk_res) = stream.next().await {
        let chunk = chunk_res.map_err(|_| "Erreur réseau pendant le téléchargement.".to_string())?;
        downloaded = downloaded.saturating_add(chunk.len() as u64);
        if downloaded > MAX_ENGINE_ARCHIVE_BYTES {
            let _ = tokio::fs::remove_file(&archive_tmp).await;
            return Err("Archive du moteur vidéo dépassant la taille autorisée.".to_string());
        }
        file.write_all(&chunk)
            .await
            .map_err(|e| format!("Erreur d'écriture disque : {e}"))?;

        let pct = ((downloaded as f64 / total.max(1) as f64) * 76.0).clamp(3.0, 76.0) as u8;
        if pct >= last_pct.saturating_add(2) || pct == 76 {
            last_pct = pct;
            let dl_mb = downloaded as f64 / (1024.0 * 1024.0);
            let tot_mb = total as f64 / (1024.0 * 1024.0);
            on_progress(
                pct,
                &format!("Téléchargement du moteur vidéo... {dl_mb:.1} / {tot_mb:.1} Mo"),
            );
        }
    }
    file.flush()
        .await
        .map_err(|e| format!("Impossible de finaliser l'écriture : {e}"))?;
    drop(file);

    on_progress(79, "Vérification SHA-256 de l'archive...");
    let archive_path_verify = archive_tmp.clone();
    let archive_sha = tokio::task::spawn_blocking(move || sha256_hex_file(&archive_path_verify))
        .await
        .map_err(|_| "Erreur interne lors de la vérification SHA-256.".to_string())??;

    if !archive_sha.eq_ignore_ascii_case(ENGINE_ARCHIVE_SHA256) {
        let _ = fs::remove_file(&archive_tmp);
        return Err(
            "Échec de vérification SHA-256 de l'archive libmpv : téléchargement refusé par sécurité."
                .to_string(),
        );
    }

    on_progress(84, "Extraction sécurisée de libmpv-2.dll...");
    let archive_path_ext = archive_tmp.clone();
    let dll_tmp_ext = dll_tmp.clone();
    tokio::task::spawn_blocking(move || extract_libmpv_dll_from_7z(&archive_path_ext, &dll_tmp_ext))
        .await
        .map_err(|_| "Erreur interne lors de l'extraction.".to_string())??;
    let _ = fs::remove_file(&archive_tmp);

    on_progress(95, "Vérification SHA-256 de libmpv-2.dll...");
    let dll_verify = dll_tmp.clone();
    let dll_sha = tokio::task::spawn_blocking(move || sha256_hex_file(&dll_verify))
        .await
        .map_err(|_| "Erreur interne lors de la vérification DLL.".to_string())??;

    if !dll_sha.eq_ignore_ascii_case(ENGINE_DLL_SHA256) {
        let _ = fs::remove_file(&dll_tmp);
        return Err(
            "Échec de vérification SHA-256 de libmpv-2.dll : fichier refusé par sécurité."
                .to_string(),
        );
    }

    if dll_final.exists() {
        let _ = fs::remove_file(&dll_final);
    }
    fs::rename(&dll_tmp, &dll_final)
        .map_err(|e| format!("Impossible d'installer libmpv-2.dll : {e}"))?;

    on_progress(100, "Moteur vidéo libmpv prêt !");
    Ok(dll_final)
}

fn extract_libmpv_dll_from_7z(archive_path: &Path, dest_dll_path: &Path) -> Result<(), String> {
    let mut found = false;
    let mut file = fs::File::open(archive_path)
        .map_err(|e| format!("Impossible d'ouvrir l'archive 7z : {e}"))?;
    let len = file
        .metadata()
        .map_err(|e| format!("Impossible de lire la taille de l'archive : {e}"))?
        .len();

    let mut archive = sevenz_rust::SevenZReader::new(&mut file, len, sevenz_rust::Password::empty())
        .map_err(|e| format!("Archive 7z invalide : {e}"))?;

    archive
        .for_each_entries(|entry, reader| {
            if entry.is_directory() {
                return Ok(true);
            }
            let normalized = entry.name().replace('\\', "/");
            let file_name = normalized.rsplit('/').next().unwrap_or("");
            if !file_name.eq_ignore_ascii_case("libmpv-2.dll") {
                return Ok(true);
            }
            if entry.size() > MAX_ENGINE_DLL_BYTES {
                return Err(sevenz_rust::Error::other("libmpv-2.dll dépasse la limite de taille"));
            }

            let mut out = fs::File::create(dest_dll_path)
                .map_err(|e| sevenz_rust::Error::other(format!("Création DLL impossible: {e}")))?;
            let mut buf = vec![0u8; 256 * 1024];
            let mut written: u64 = 0;
            loop {
                let n = reader
                    .read(&mut buf)
                    .map_err(|e| sevenz_rust::Error::other(format!("Lecture 7z impossible: {e}")))?;
                if n == 0 {
                    break;
                }
                written = written.saturating_add(n as u64);
                if written > MAX_ENGINE_DLL_BYTES {
                    return Err(sevenz_rust::Error::other("libmpv-2.dll trop volumineuse"));
                }
                out.write_all(&buf[..n])
                    .map_err(|e| sevenz_rust::Error::other(format!("Écriture DLL impossible: {e}")))?;
            }
            out.flush()
                .map_err(|e| sevenz_rust::Error::other(format!("Flush DLL impossible: {e}")))?;
            found = true;
            Ok(false)
        })
        .map_err(|e| format!("Échec d'extraction 7z : {e}"))?;

    if !found {
        let _ = fs::remove_file(dest_dll_path);
        return Err("libmpv-2.dll introuvable dans l'archive téléchargée.".to_string());
    }
    Ok(())
}

// =============================================================================
// Dynamic FFI wrapper around libmpv-2.dll
// =============================================================================

type FnMpvCreate = unsafe extern "C" fn() -> *mut c_void;
type FnMpvInitialize = unsafe extern "C" fn(*mut c_void) -> c_int;
type FnMpvSetOptionString = unsafe extern "C" fn(*mut c_void, *const c_char, *const c_char) -> c_int;
type FnMpvSetOption = unsafe extern "C" fn(*mut c_void, *const c_char, c_int, *mut c_void) -> c_int;
type FnMpvCommand = unsafe extern "C" fn(*mut c_void, *const *const c_char) -> c_int;
type FnMpvSetPropertyString =
    unsafe extern "C" fn(*mut c_void, *const c_char, *const c_char) -> c_int;
type FnMpvSetProperty =
    unsafe extern "C" fn(*mut c_void, *const c_char, c_int, *mut c_void) -> c_int;
type FnMpvGetPropertyString = unsafe extern "C" fn(*mut c_void, *const c_char) -> *mut c_char;
type FnMpvObserveProperty =
    unsafe extern "C" fn(*mut c_void, u64, *const c_char, c_int) -> c_int;
type FnMpvWaitEvent = unsafe extern "C" fn(*mut c_void, c_double) -> *const MpvEvent;
type FnMpvWakeup = unsafe extern "C" fn(*mut c_void);
type FnMpvFree = unsafe extern "C" fn(*mut c_void);
type FnMpvTerminateDestroy = unsafe extern "C" fn(*mut c_void);
type FnMpvErrorString = unsafe extern "C" fn(c_int) -> *const c_char;

struct MpvApi {
    _lib: Library,
    create: FnMpvCreate,
    initialize: FnMpvInitialize,
    set_option_string: FnMpvSetOptionString,
    set_option: FnMpvSetOption,
    command: FnMpvCommand,
    set_property_string: FnMpvSetPropertyString,
    set_property: FnMpvSetProperty,
    get_property_string: FnMpvGetPropertyString,
    observe_property: FnMpvObserveProperty,
    wait_event: FnMpvWaitEvent,
    wakeup: FnMpvWakeup,
    free: FnMpvFree,
    terminate_destroy: FnMpvTerminateDestroy,
    error_string: FnMpvErrorString,
}

unsafe impl Send for MpvApi {}
unsafe impl Sync for MpvApi {}

impl MpvApi {
    fn load(dll_path: &Path) -> Result<Arc<Self>, String> {
        if is_reparse_point_or_symlink(dll_path) {
            return Err("Chargement refusé : libmpv-2.dll est un lien symbolique.".to_string());
        }
        let actual_sha = sha256_hex_file(dll_path)?;
        if !actual_sha.eq_ignore_ascii_case(ENGINE_DLL_SHA256) {
            return Err(
                "Empreinte SHA-256 de libmpv-2.dll invalide. Supprime le dossier engine ou réinstalle le moteur."
                    .to_string(),
            );
        }

        let lib = unsafe { Library::new(dll_path) }
            .map_err(|e| format!("Impossible de charger libmpv-2.dll : {e}"))?;

        macro_rules! load_sym {
            ($name:literal, $ty:ty) => {{
                let sym = unsafe { lib.get::<$ty>($name) }
                    .map_err(|e| format!("Symbole libmpv manquant : {e}"))?;
                *sym
            }};
        }

        let api = Self {
            create: load_sym!(b"mpv_create\0", FnMpvCreate),
            initialize: load_sym!(b"mpv_initialize\0", FnMpvInitialize),
            set_option_string: load_sym!(b"mpv_set_option_string\0", FnMpvSetOptionString),
            set_option: load_sym!(b"mpv_set_option\0", FnMpvSetOption),
            command: load_sym!(b"mpv_command\0", FnMpvCommand),
            set_property_string: load_sym!(b"mpv_set_property_string\0", FnMpvSetPropertyString),
            set_property: load_sym!(b"mpv_set_property\0", FnMpvSetProperty),
            get_property_string: load_sym!(b"mpv_get_property_string\0", FnMpvGetPropertyString),
            observe_property: load_sym!(b"mpv_observe_property\0", FnMpvObserveProperty),
            wait_event: load_sym!(b"mpv_wait_event\0", FnMpvWaitEvent),
            wakeup: load_sym!(b"mpv_wakeup\0", FnMpvWakeup),
            free: load_sym!(b"mpv_free\0", FnMpvFree),
            terminate_destroy: load_sym!(b"mpv_terminate_destroy\0", FnMpvTerminateDestroy),
            error_string: load_sym!(b"mpv_error_string\0", FnMpvErrorString),
            _lib: lib,
        };
        Ok(Arc::new(api))
    }

    fn err_msg(&self, code: c_int) -> String {
        unsafe {
            let p = (self.error_string)(code);
            if p.is_null() {
                format!("mpv error {code}")
            } else {
                CStr::from_ptr(p).to_string_lossy().to_string()
            }
        }
    }
}

static SHARED_API: Mutex<Option<Arc<MpvApi>>> = Mutex::new(None);

fn load_or_get_shared_api(dll_path: &Path) -> Result<Arc<MpvApi>, String> {
    let mut guard = SHARED_API.lock().map_err(|_| "Verrou interne libmpv corrompu.".to_string())?;
    if let Some(api) = guard.as_ref() {
        return Ok(api.clone());
    }
    let api = MpvApi::load(dll_path)?;
    *guard = Some(api.clone());
    Ok(api)
}

#[derive(Debug, Default)]
struct PendingLoadState {
    seek_secs: Option<f64>,
    external_subtitles: Vec<String>,
}

pub struct MpvPlayer {
    api: Arc<MpvApi>,
    handle: usize,
    running: Arc<AtomicBool>,
    snapshot: Arc<Mutex<PlayerStateSnapshot>>,
    pending_load: Arc<Mutex<PendingLoadState>>,
    event_thread: Option<JoinHandle<()>>,
}

impl MpvPlayer {
    pub fn new<F>(dll_path: &Path, target_hwnd: isize, on_event: F) -> Result<Self, String>
    where
        F: Fn(PlayerCallbackEvent) + Send + Sync + 'static,
    {
        let api = load_or_get_shared_api(dll_path)?;
        let raw_handle = unsafe { (api.create)() };
        if raw_handle.is_null() {
            return Err("mpv_create() a échoué.".to_string());
        }

        let set_opt_str = |k: &str, v: &str| {
            if let (Ok(ck), Ok(cv)) = (CString::new(k), CString::new(v)) {
                unsafe {
                    (api.set_option_string)(raw_handle, ck.as_ptr(), cv.as_ptr());
                }
            }
        };

        // Embed libmpv directly into our dedicated Win32 child HWND
        let mut wid_val: i64 = target_hwnd as i64;
        if let Ok(ck) = CString::new("wid") {
            let rc = unsafe {
                (api.set_option)(
                    raw_handle,
                    ck.as_ptr(),
                    MPV_FORMAT_INT64,
                    (&mut wid_val as *mut i64).cast::<c_void>(),
                )
            };
            if rc < 0 {
                unsafe { (api.terminate_destroy)(raw_handle) };
                return Err(format!("mpv wid option échouée : {}", api.err_msg(rc)));
            }
        }

        // Hardware-accelerated GPU rendering (D3D11) + full custom overlay UI
        set_opt_str("vo", "gpu");
        set_opt_str("gpu-api", "d3d11");
        set_opt_str("hwdec", "auto-safe");
        set_opt_str("keep-open", "yes");
        set_opt_str("idle", "yes");
        set_opt_str("osc", "no");
        set_opt_str("osd-level", "0");
        set_opt_str("input-default-bindings", "no");
        set_opt_str("input-vo-keyboard", "no");
        set_opt_str("input-cursor", "no");
        set_opt_str("cursor-autohide", "no");
        set_opt_str("sub-auto", "fuzzy");
        set_opt_str("slang", "fr,fre,fra,en,eng");
        set_opt_str("alang", "fr,fre,fra,en,eng,jpn,ja");
        set_opt_str("volume-max", "150");
        set_opt_str("hr-seek", "yes");
        set_opt_str("demuxer-max-bytes", "64MiB");
        set_opt_str("demuxer-max-back-bytes", "32MiB");
        set_opt_str("audio-client-name", "Zakiev Bridge");

        let init_rc = unsafe { (api.initialize)(raw_handle) };
        if init_rc < 0 {
            unsafe { (api.terminate_destroy)(raw_handle) };
            return Err(format!(
                "mpv_initialize() a échoué : {}",
                api.err_msg(init_rc)
            ));
        }

        // Observe live playback properties
        let observe = |id: u64, name: &str, fmt: c_int| {
            if let Ok(cn) = CString::new(name) {
                unsafe {
                    (api.observe_property)(raw_handle, id, cn.as_ptr(), fmt);
                }
            }
        };
        observe(OBS_TIME_POS, "time-pos", MPV_FORMAT_DOUBLE);
        observe(OBS_DURATION, "duration", MPV_FORMAT_DOUBLE);
        observe(OBS_PAUSE, "pause", MPV_FORMAT_FLAG);
        observe(OBS_EOF_REACHED, "eof-reached", MPV_FORMAT_FLAG);
        observe(OBS_PAUSED_FOR_CACHE, "paused-for-cache", MPV_FORMAT_FLAG);
        observe(OBS_VOLUME, "volume", MPV_FORMAT_DOUBLE);
        observe(OBS_MUTE, "mute", MPV_FORMAT_FLAG);
        observe(OBS_SPEED, "speed", MPV_FORMAT_DOUBLE);
        observe(OBS_TRACK_LIST, "track-list", MPV_FORMAT_NONE);
        observe(OBS_AID, "aid", MPV_FORMAT_STRING);
        observe(OBS_SID, "sid", MPV_FORMAT_STRING);
        observe(OBS_SUB_VIS, "sub-visibility", MPV_FORMAT_FLAG);

        let running = Arc::new(AtomicBool::new(true));
        let snapshot = Arc::new(Mutex::new(PlayerStateSnapshot::default()));
        let pending_load = Arc::new(Mutex::new(PendingLoadState::default()));
        let handle_addr = raw_handle as usize;

        let api_bg = api.clone();
        let running_bg = running.clone();
        let snap_bg = snapshot.clone();
        let pend_bg = pending_load.clone();
        let cb = Arc::new(on_event);

        let event_thread = thread::Builder::new()
            .name("zakiev-mpv-events".to_string())
            .spawn(move || {
                let mut last_emit = Instant::now() - Duration::from_secs(1);
                let mut last_progress_emit = Instant::now() - Duration::from_secs(10);
                let mut dirty_time = false;

                while running_bg.load(Ordering::Acquire) {
                    let ev_ptr = unsafe { (api_bg.wait_event)(handle_addr as *mut c_void, 0.25) };
                    if ev_ptr.is_null() {
                        continue;
                    }
                    let ev = unsafe { &*ev_ptr };
                    let mut emit_now = false;
                    let mut force_progress = false;

                    match ev.event_id {
                        MPV_EVENT_NONE => {}
                        MPV_EVENT_SHUTDOWN => {
                            running_bg.store(false, Ordering::Release);
                            break;
                        }
                        MPV_EVENT_FILE_LOADED => {
                            let (seek_to, ext_subs) = {
                                let mut p = pend_bg.lock().unwrap_or_else(|e| e.into_inner());
                                (p.seek_secs.take(), std::mem::take(&mut p.external_subtitles))
                            };
                            if let Some(secs) = seek_to {
                                if secs > 1.0 {
                                    let _ = send_mpv_cmd(
                                        &api_bg,
                                        handle_addr,
                                        &["seek", &format!("{secs:.2}"), "absolute"],
                                    );
                                }
                            }
                            for sub_path in ext_subs {
                                let _ = send_mpv_cmd(
                                    &api_bg,
                                    handle_addr,
                                    &["sub-add", &sub_path, "auto"],
                                );
                            }
                            let (audio, subs) = read_tracks(&api_bg, handle_addr);
                            if let Ok(mut st) = snap_bg.lock() {
                                st.active = true;
                                st.eof = false;
                                st.error = None;
                                st.audio_tracks = audio;
                                st.subtitle_tracks = subs;
                                st.active_audio_id =
                                    st.audio_tracks.iter().find(|t| t.selected).map(|t| t.id);
                                st.active_sub_id =
                                    st.subtitle_tracks.iter().find(|t| t.selected).map(|t| t.id);
                            }
                            emit_now = true;
                        }
                        MPV_EVENT_PLAYBACK_RESTART => {
                            if let Ok(mut st) = snap_bg.lock() {
                                st.buffering = false;
                            }
                            emit_now = true;
                        }
                        MPV_EVENT_END_FILE => {
                            if !ev.data.is_null() {
                                let end = unsafe { &*(ev.data as *const MpvEventEndFile) };
                                if end.reason == MPV_END_FILE_REASON_ERROR {
                                    let msg = format!(
                                        "Impossible de lire cette vidéo ({}).",
                                        api_bg.err_msg(end.error)
                                    );
                                    if let Ok(mut st) = snap_bg.lock() {
                                        st.error = Some(msg.clone());
                                    }
                                    cb(PlayerCallbackEvent::PlaybackError(msg));
                                    emit_now = true;
                                } else if end.reason == MPV_END_FILE_REASON_EOF {
                                    if let Ok(mut st) = snap_bg.lock() {
                                        st.eof = true;
                                    }
                                    force_progress = true;
                                    cb(PlayerCallbackEvent::EndOfFile);
                                    emit_now = true;
                                }
                            }
                        }
                        MPV_EVENT_PROPERTY_CHANGE => {
                            if !ev.data.is_null() {
                                let prop = unsafe { &*(ev.data as *const MpvEventProperty) };
                                match ev.reply_userdata {
                                    OBS_TIME_POS => {
                                        if prop.format == MPV_FORMAT_DOUBLE && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_double) };
                                            if v.is_finite() && v >= 0.0 {
                                                if let Ok(mut st) = snap_bg.lock() {
                                                    st.position_secs = v;
                                                }
                                                dirty_time = true;
                                            }
                                        }
                                    }
                                    OBS_DURATION => {
                                        if prop.format == MPV_FORMAT_DOUBLE && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_double) };
                                            if v.is_finite() && v >= 0.0 {
                                                if let Ok(mut st) = snap_bg.lock() {
                                                    st.duration_secs = v;
                                                }
                                                emit_now = true;
                                            }
                                        }
                                    }
                                    OBS_PAUSE => {
                                        if prop.format == MPV_FORMAT_FLAG && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_int) } != 0;
                                            if let Ok(mut st) = snap_bg.lock() {
                                                st.paused = v;
                                            }
                                            if v {
                                                force_progress = true;
                                            }
                                            emit_now = true;
                                        }
                                    }
                                    OBS_EOF_REACHED => {
                                        if prop.format == MPV_FORMAT_FLAG && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_int) } != 0;
                                            let became_eof = if let Ok(mut st) = snap_bg.lock() {
                                                let prev = st.eof;
                                                st.eof = v;
                                                v && !prev
                                            } else {
                                                false
                                            };
                                            if became_eof {
                                                force_progress = true;
                                                cb(PlayerCallbackEvent::EndOfFile);
                                            }
                                            emit_now = true;
                                        }
                                    }
                                    OBS_PAUSED_FOR_CACHE => {
                                        if prop.format == MPV_FORMAT_FLAG && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_int) } != 0;
                                            if let Ok(mut st) = snap_bg.lock() {
                                                st.buffering = v;
                                            }
                                            emit_now = true;
                                        }
                                    }
                                    OBS_VOLUME => {
                                        if prop.format == MPV_FORMAT_DOUBLE && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_double) };
                                            if v.is_finite() {
                                                if let Ok(mut st) = snap_bg.lock() {
                                                    st.volume = v.clamp(0.0, 150.0);
                                                }
                                                emit_now = true;
                                            }
                                        }
                                    }
                                    OBS_MUTE => {
                                        if prop.format == MPV_FORMAT_FLAG && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_int) } != 0;
                                            if let Ok(mut st) = snap_bg.lock() {
                                                st.muted = v;
                                            }
                                            emit_now = true;
                                        }
                                    }
                                    OBS_SPEED => {
                                        if prop.format == MPV_FORMAT_DOUBLE && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_double) };
                                            if v.is_finite() && v > 0.0 {
                                                if let Ok(mut st) = snap_bg.lock() {
                                                    st.speed = v;
                                                }
                                                emit_now = true;
                                            }
                                        }
                                    }
                                    OBS_TRACK_LIST | OBS_AID | OBS_SID => {
                                        let (audio, subs) = read_tracks(&api_bg, handle_addr);
                                        if let Ok(mut st) = snap_bg.lock() {
                                            st.audio_tracks = audio;
                                            st.subtitle_tracks = subs;
                                            st.active_audio_id = st
                                                .audio_tracks
                                                .iter()
                                                .find(|t| t.selected)
                                                .map(|t| t.id);
                                            st.active_sub_id = st
                                                .subtitle_tracks
                                                .iter()
                                                .find(|t| t.selected)
                                                .map(|t| t.id);
                                        }
                                        emit_now = true;
                                    }
                                    OBS_SUB_VIS => {
                                        if prop.format == MPV_FORMAT_FLAG && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_int) } != 0;
                                            if let Ok(mut st) = snap_bg.lock() {
                                                st.sub_visible = v;
                                            }
                                            emit_now = true;
                                        }
                                    }
                                    _ => {}
                                }
                            }
                        }
                        _ => {}
                    }

                    let now = Instant::now();
                    if emit_now || (dirty_time && now.duration_since(last_emit) >= Duration::from_millis(220)) {
                        dirty_time = false;
                        last_emit = now;
                        if let Ok(st) = snap_bg.lock() {
                            cb(PlayerCallbackEvent::State(st.clone()));
                        }
                    }

                    if force_progress || now.duration_since(last_progress_emit) >= Duration::from_secs(3) {
                        if let Ok(st) = snap_bg.lock() {
                            if st.active && st.duration_secs > 1.0 {
                                last_progress_emit = now;
                                cb(PlayerCallbackEvent::ProgressTick {
                                    position_ms: (st.position_secs.max(0.0) * 1000.0) as u64,
                                    duration_ms: (st.duration_secs.max(0.0) * 1000.0) as u64,
                                    force_save: force_progress,
                                });
                            }
                        }
                    }
                }
            })
            .map_err(|e| format!("Impossible de démarrer le thread libmpv : {e}"))?;

        Ok(Self {
            api,
            handle: handle_addr,
            running,
            snapshot,
            pending_load,
            event_thread: Some(event_thread),
        })
    }

    pub fn load_file(
        &self,
        video_path: &str,
        start_secs: Option<f64>,
        external_subtitles: Vec<String>,
    ) -> Result<(), String> {
        {
            let mut p = self.pending_load.lock().unwrap_or_else(|e| e.into_inner());
            p.seek_secs = start_secs.filter(|s| *s > 1.0);
            p.external_subtitles = external_subtitles;
        }
        {
            if let Ok(mut st) = self.snapshot.lock() {
                st.active = true;
                st.paused = false;
                st.eof = false;
                st.error = None;
                st.position_secs = start_secs.unwrap_or(0.0).max(0.0);
                st.duration_secs = 0.0;
                st.audio_tracks.clear();
                st.subtitle_tracks.clear();
            }
        }
        let _ = self.set_prop_flag("pause", false);
        send_mpv_cmd(&self.api, self.handle, &["loadfile", video_path, "replace"])
    }

    pub fn current_snapshot(&self) -> PlayerStateSnapshot {
        self.snapshot
            .lock()
            .map(|s| s.clone())
            .unwrap_or_default()
    }

    pub fn toggle_pause(&self) -> Result<(), String> {
        send_mpv_cmd(&self.api, self.handle, &["cycle", "pause"])
    }

    pub fn set_pause(&self, paused: bool) -> Result<(), String> {
        self.set_prop_flag("pause", paused)
    }

    pub fn seek_absolute(&self, secs: f64) -> Result<(), String> {
        let clamped = secs.max(0.0);
        send_mpv_cmd(
            &self.api,
            self.handle,
            &["seek", &format!("{clamped:.3}"), "absolute", "exact"],
        )
    }

    pub fn seek_relative(&self, delta_secs: f64) -> Result<(), String> {
        send_mpv_cmd(
            &self.api,
            self.handle,
            &["seek", &format!("{delta_secs:.2}"), "relative"],
        )
    }

    pub fn set_volume(&self, volume: f64) -> Result<(), String> {
        let clamped = volume.clamp(0.0, 150.0);
        self.set_prop_double("volume", clamped)
    }

    pub fn toggle_mute(&self) -> Result<(), String> {
        send_mpv_cmd(&self.api, self.handle, &["cycle", "mute"])
    }

    pub fn set_speed(&self, speed: f64) -> Result<(), String> {
        let clamped = speed.clamp(0.25, 4.0);
        self.set_prop_double("speed", clamped)
    }

    pub fn set_audio_track(&self, id: i64) -> Result<(), String> {
        self.set_prop_str("aid", &id.to_string())
    }

    pub fn set_subtitle_track(&self, id: Option<i64>) -> Result<(), String> {
        match id {
            Some(tid) => {
                let _ = self.set_prop_flag("sub-visibility", true);
                self.set_prop_str("sid", &tid.to_string())
            }
            None => self.set_prop_str("sid", "no"),
        }
    }

    pub fn toggle_subtitles(&self) -> Result<(), String> {
        send_mpv_cmd(&self.api, self.handle, &["cycle", "sub-visibility"])
    }

    pub fn add_external_subtitle(&self, path: &str) -> Result<(), String> {
        send_mpv_cmd(&self.api, self.handle, &["sub-add", path, "select"])
    }

    pub fn set_aspect_mode(&self, mode: &str) -> Result<String, String> {
        let normalized = normalize_aspect_mode(mode);
        match normalized {
            "fill" => {
                self.set_prop_str("keepaspect", "yes")?;
                self.set_prop_double("panscan", 1.0)?;
            }
            "stretch" => {
                self.set_prop_double("panscan", 0.0)?;
                self.set_prop_str("keepaspect", "no")?;
            }
            _ => {
                self.set_prop_str("keepaspect", "yes")?;
                self.set_prop_double("panscan", 0.0)?;
            }
        }
        if let Ok(mut st) = self.snapshot.lock() {
            st.aspect_mode = normalized.to_string();
        }
        Ok(normalized.to_string())
    }

    pub fn stop(&self) {
        if let Ok(mut st) = self.snapshot.lock() {
            st.active = false;
            st.paused = true;
        }
        let _ = send_mpv_cmd(&self.api, self.handle, &["stop"]);
    }

    fn set_prop_str(&self, name: &str, value: &str) -> Result<(), String> {
        let cn = CString::new(name).map_err(|_| "Nom de propriété invalide.".to_string())?;
        let cv = CString::new(value).map_err(|_| "Valeur de propriété invalide.".to_string())?;
        let rc = unsafe {
            (self.api.set_property_string)(self.handle as *mut c_void, cn.as_ptr(), cv.as_ptr())
        };
        if rc < 0 {
            Err(self.api.err_msg(rc))
        } else {
            Ok(())
        }
    }

    fn set_prop_flag(&self, name: &str, value: bool) -> Result<(), String> {
        let cn = CString::new(name).map_err(|_| "Nom de propriété invalide.".to_string())?;
        let mut flag: c_int = if value { 1 } else { 0 };
        let rc = unsafe {
            (self.api.set_property)(
                self.handle as *mut c_void,
                cn.as_ptr(),
                MPV_FORMAT_FLAG,
                (&mut flag as *mut c_int).cast::<c_void>(),
            )
        };
        if rc < 0 {
            Err(self.api.err_msg(rc))
        } else {
            Ok(())
        }
    }

    fn set_prop_double(&self, name: &str, value: f64) -> Result<(), String> {
        let cn = CString::new(name).map_err(|_| "Nom de propriété invalide.".to_string())?;
        let mut v: c_double = value;
        let rc = unsafe {
            (self.api.set_property)(
                self.handle as *mut c_void,
                cn.as_ptr(),
                MPV_FORMAT_DOUBLE,
                (&mut v as *mut c_double).cast::<c_void>(),
            )
        };
        if rc < 0 {
            Err(self.api.err_msg(rc))
        } else {
            Ok(())
        }
    }
}

impl Drop for MpvPlayer {
    fn drop(&mut self) {
        self.running.store(false, Ordering::Release);
        let _ = send_mpv_cmd(&self.api, self.handle, &["quit"]);
        unsafe {
            (self.api.wakeup)(self.handle as *mut c_void);
        }
        if let Some(t) = self.event_thread.take() {
            let _ = t.join();
        }
        unsafe {
            (self.api.terminate_destroy)(self.handle as *mut c_void);
        }
    }
}

fn send_mpv_cmd(api: &MpvApi, handle: usize, args: &[&str]) -> Result<(), String> {
    let c_args: Vec<CString> = args
        .iter()
        .map(|s| CString::new(*s).map_err(|_| "Argument libmpv invalide (NUL).".to_string()))
        .collect::<Result<_, _>>()?;
    let mut ptrs: Vec<*const c_char> = c_args.iter().map(|s| s.as_ptr()).collect();
    ptrs.push(std::ptr::null());
    let rc = unsafe { (api.command)(handle as *mut c_void, ptrs.as_ptr()) };
    if rc < 0 {
        Err(api.err_msg(rc))
    } else {
        Ok(())
    }
}

fn read_tracks(api: &MpvApi, handle: usize) -> (Vec<PlayerTrack>, Vec<PlayerTrack>) {
    let Ok(cn) = CString::new("track-list") else {
        return (Vec::new(), Vec::new());
    };
    let raw_ptr = unsafe { (api.get_property_string)(handle as *mut c_void, cn.as_ptr()) };
    if raw_ptr.is_null() {
        return (Vec::new(), Vec::new());
    }
    let raw_json = unsafe { CStr::from_ptr(raw_ptr).to_string_lossy().to_string() };
    unsafe { (api.free)(raw_ptr.cast::<c_void>()) };
    parse_mpv_track_list_json(&raw_json)
}

pub fn normalize_aspect_mode(mode: &str) -> &'static str {
    match mode.trim().to_ascii_lowercase().as_str() {
        "fill" | "remplir" | "crop" => "fill",
        "stretch" | "etirer" | "étirer" => "stretch",
        _ => "fit",
    }
}

pub fn parse_mpv_track_list_json(raw_json: &str) -> (Vec<PlayerTrack>, Vec<PlayerTrack>) {
    let Ok(arr) = serde_json::from_str::<Vec<serde_json::Value>>(raw_json) else {
        return (Vec::new(), Vec::new());
    };

    let mut audio = Vec::new();
    let mut subs = Vec::new();

    for entry in arr {
        let track_type = entry
            .get("type")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        if track_type != "audio" && track_type != "sub" {
            continue;
        }
        let Some(id) = entry.get("id").and_then(|v| v.as_i64()) else {
            continue;
        };
        let lang = entry
            .get("lang")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        let title = entry
            .get("title")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        let codec = entry
            .get("codec")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .to_ascii_uppercase();
        let selected = entry
            .get("selected")
            .and_then(|v| v.as_bool())
            .unwrap_or(false);
        let external = entry
            .get("external")
            .and_then(|v| v.as_bool())
            .unwrap_or(false);
        let default_track = entry
            .get("default")
            .and_then(|v| v.as_bool())
            .unwrap_or(false);

        let track = PlayerTrack {
            id,
            track_type: track_type.clone(),
            title,
            lang,
            codec,
            selected,
            external,
            default_track,
        };
        if track_type == "audio" {
            audio.push(track);
        } else {
            subs.push(track);
        }
    }

    (audio, subs)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_audio_and_subtitle_tracks_from_mpv_json() {
        let sample = r#"[
            {"id":1,"type":"video","codec":"hevc","selected":true},
            {"id":1,"type":"audio","lang":"fre","title":"VF TrueHD","codec":"truehd","selected":true,"default":true},
            {"id":2,"type":"audio","lang":"eng","title":"VO","codec":"ac3","selected":false},
            {"id":1,"type":"sub","lang":"fre","title":"Français (Forcés)","codec":"subrip","selected":true,"external":false},
            {"id":2,"type":"sub","lang":"fre","title":"movie.fr.srt","codec":"subrip","selected":false,"external":true}
        ]"#;
        let (audio, subs) = parse_mpv_track_list_json(sample);
        assert_eq!(audio.len(), 2);
        assert_eq!(audio[0].id, 1);
        assert_eq!(audio[0].lang, "fre");
        assert_eq!(audio[0].codec, "TRUEHD");
        assert!(audio[0].selected);
        assert_eq!(subs.len(), 2);
        assert!(!subs[0].external);
        assert!(subs[1].external);
    }

    #[test]
    fn normalizes_aspect_modes_safely() {
        assert_eq!(normalize_aspect_mode("fit"), "fit");
        assert_eq!(normalize_aspect_mode("fill"), "fill");
        assert_eq!(normalize_aspect_mode("Remplir"), "fill");
        assert_eq!(normalize_aspect_mode("étirer"), "stretch");
        assert_eq!(normalize_aspect_mode("unknown"), "fit");
    }

    #[test]
    fn engine_urls_are_strictly_github_https() {
        for url in engine_download_urls() {
            assert!(is_allowed_github_url(&url), "URL rejected: {url}");
        }
    }

    #[test]
    fn engine_dir_is_never_current_exe_dir() {
        let dir = resolve_engine_install_dir();
        if let Ok(exe) = std::env::current_exe() {
            if let Some(exe_dir) = exe.parent() {
                assert_ne!(dir, exe_dir);
            }
        }
    }

    #[test]
    fn extracts_real_libmpv_7z_when_provided() {
        let Ok(archive_path) = std::env::var("ZAKIEV_TEST_7Z_PATH") else {
            return;
        };
        let out_dll = std::env::temp_dir().join(format!("zakiev_test_libmpv_{}.dll", std::process::id()));
        let _ = fs::remove_file(&out_dll);
        extract_libmpv_dll_from_7z(Path::new(&archive_path), &out_dll)
            .expect("7z extraction should succeed");
        let sha = sha256_hex_file(&out_dll).expect("sha256 should succeed");
        let _ = fs::remove_file(&out_dll);
        assert_eq!(sha.to_ascii_lowercase(), ENGINE_DLL_SHA256);
    }
}
