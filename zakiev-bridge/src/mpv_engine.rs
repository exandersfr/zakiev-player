use crate::models::{OFFICIAL_GITHUB_REPO, BRIDGE_VERSION};
use crate::security::{is_reparse_point_or_symlink, sha256_hex_file, validate_safe_engine_path};
use futures_util::StreamExt;
use libloading::Library;
use reqwest::redirect::Policy;
use reqwest::{Client, Url};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::ffi::{c_char, c_double, c_int, c_void, CStr, CString};
use std::fs;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{mpsc, Arc, Mutex, OnceLock};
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
const MPV_EVENT_START_FILE: c_int = 6;
const MPV_EVENT_END_FILE: c_int = 7;
const MPV_EVENT_FILE_LOADED: c_int = 8;
const MPV_EVENT_PLAYBACK_RESTART: c_int = 21;
const MPV_EVENT_PROPERTY_CHANGE: c_int = 22;

const MAX_CHAPTERS_COUNT: usize = 500;
const MAX_TRACKS_COUNT: usize = 200;
const MAX_METADATA_TEXT_CHARS: usize = 256;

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
const OBS_SUB_DELAY: u64 = 13;
const OBS_CHAPTER_LIST: u64 = 14;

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
struct MpvEventStartFile {
    playlist_entry_id: i64,
}

#[repr(C)]
struct MpvEventEndFile {
    reason: c_int,
    error: c_int,
    playlist_entry_id: i64,
    playlist_insert_id: i64,
    playlist_insert_num_entries: c_int,
}

#[derive(Debug, Clone)]
pub enum EngineLoadError {
    HashMismatch(String),
    Other(String),
}

impl EngineLoadError {
    pub fn message(&self) -> &str {
        match self {
            EngineLoadError::HashMismatch(s) | EngineLoadError::Other(s) => s,
        }
    }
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

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlayerChapter {
    pub index: usize,
    pub title: String,
    pub time_secs: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ChapterWindow {
    pub start_secs: f64,
    pub end_secs: f64,
    pub title: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackMarkers {
    pub intro: Option<ChapterWindow>,
    pub outro: Option<ChapterWindow>,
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
    pub sub_delay_secs: f64,
    pub sub_scale: f64,
    pub markers: PlaybackMarkers,
    pub chapters: Vec<PlayerChapter>,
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
            sub_delay_secs: 0.0,
            sub_scale: 1.0,
            markers: PlaybackMarkers::default(),
            chapters: Vec::new(),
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
    FileLoaded {
        item_id: String,
    },
    ProgressTick {
        item_id: String,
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

/// Returns the best writable install directory without ever requesting UAC/admin elevation (`BUG-B11`).
pub fn resolve_engine_install_dir() -> PathBuf {
    if let Some(pf_dir) = program_files_engine_dir() {
        if is_dir_writable_without_uac(&pf_dir) {
            return pf_dir;
        }
    }
    let roaming = roaming_engine_dir();
    let _ = fs::create_dir_all(&roaming);
    roaming
}

/// Finds an already-installed libmpv-2.dll (user AppData\Roaming first so non-admin upgrades
/// always win over a stale read-only Program Files copy, then Program Files).
/// Never looks next to the `.exe` or in PATH.
pub fn find_installed_engine_dll() -> Option<PathBuf> {
    let mut candidates = Vec::with_capacity(2);
    candidates.push(roaming_engine_dir().join("libmpv-2.dll"));
    if let Some(pf) = program_files_engine_dir() {
        candidates.push(pf.join("libmpv-2.dll"));
    }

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

fn is_allowed_engine_download_url(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw.trim()) else {
        return false;
    };
    if url.scheme() != "https" || !url.username().is_empty() || url.password().is_some() {
        return false;
    }
    if let Some(p) = url.port() {
        if p != 443 {
            return false;
        }
    }
    let Some(host) = url.host_str() else {
        return false;
    };
    let host_low = host.to_ascii_lowercase();
    let path_low = url.path().to_ascii_lowercase();
    if path_low.split('/').any(|seg| seg == "..") {
        return false;
    }
    match host_low.as_str() {
        "github.com" => {
            let official = format!("/{}/releases/download/", OFFICIAL_GITHUB_REPO.to_ascii_lowercase());
            path_low.starts_with(&official)
                || path_low.starts_with("/zhongfly/mpv-winbuild/releases/download/")
        }
        "objects.githubusercontent.com" | "release-assets.githubusercontent.com" => true,
        _ => false,
    }
}

fn shared_engine_http_client() -> Result<&'static Client, String> {
    static CLIENT: OnceLock<Result<Client, String>> = OnceLock::new();
    CLIENT
        .get_or_init(|| {
            let policy = Policy::custom(|attempt| {
                if attempt.previous().len() >= 5 {
                    return attempt.error(crate::i18n::pick6(
                        "Trop de redirections GitHub.",
                        "Too many GitHub redirects.",
                        "Demasiadas redirecciones de GitHub.",
                        "Muitos redirecionamentos do GitHub.",
                        "Zu viele GitHub-Weiterleitungen.",
                        "Troppi reindirizzamenti GitHub.",
                    ));
                }
                if !is_allowed_engine_download_url(attempt.url().as_str()) {
                    return attempt.error(crate::i18n::pick6(
                        "Redirection hors domaine GitHub refusée.",
                        "Redirect outside GitHub domain blocked.",
                        "Redirección fuera de GitHub bloqueada.",
                        "Redirecionamento fora do GitHub bloqueado.",
                        "Weiterleitung außerhalb von GitHub blockiert.",
                        "Reindirizzamento fuori da GitHub bloccato.",
                    ));
                }
                attempt.follow()
            });
            Client::builder()
                .read_timeout(Duration::from_secs(30))
                .connect_timeout(Duration::from_secs(15))
                .redirect(policy)
                .user_agent(format!("ZakievBridge/{BRIDGE_VERSION}"))
                .build()
                .map_err(|_| {
                    crate::i18n::pick6(
                        "Impossible d'initialiser le client HTTPS.",
                        "Failed to initialize HTTPS client.",
                        "No se pudo inicializar el cliente HTTPS.",
                        "Falha ao inicializar o cliente HTTPS.",
                        "HTTPS-Client konnte nicht initialisiert werden.",
                        "Impossibile inizializzare il client HTTPS.",
                    )
                    .to_string()
                })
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
            on_progress(
                100,
                crate::i18n::pick6(
                    "Moteur vidéo déjà installé et vérifié.",
                    "Video engine already installed and verified.",
                    "Motor de vídeo ya instalado y verificado.",
                    "Motor de vídeo já instalado e verificado.",
                    "Video-Engine bereits installiert und überprüft.",
                    "Motore video già installato e verificato.",
                ),
            );
            return Ok(existing);
        }
        // Corrupted or stale DLL -> remove if writable (roaming will override read-only Program Files)
        let _ = fs::remove_file(&existing);
    }

    let install_dir = resolve_engine_install_dir();
    if is_reparse_point_or_symlink(&install_dir) {
        return Err(crate::i18n::pick6(
            "Dossier d'installation du moteur invalide (lien symbolique).",
            "Invalid engine installation directory (symbolic link).",
            "Carpeta de instalación del motor no válida (enlace simbólico).",
            "Pasta de instalação do motor inválida (link simbólico).",
            "Ungültiges Installationsverzeichnis (symbolischer Link).",
            "Cartella di installazione non valida (collegamento simbolico).",
        )
        .to_string());
    }
    fs::create_dir_all(&install_dir).map_err(|e| {
        crate::i18n::pick6(
            "Impossible de créer le dossier du moteur vidéo : {err}",
            "Unable to create video engine folder: {err}",
            "No se pudo crear la carpeta del motor de vídeo: {err}",
            "Não foi possível criar a pasta do motor de vídeo: {err}",
            "Ordner für Video-Engine konnte nicht erstellt werden: {err}",
            "Impossibile creare la cartella del motore video: {err}",
        )
        .replace("{err}", &e.to_string())
    })?;

    let archive_tmp = install_dir.join("libmpv-engine.7z.part");
    let dll_tmp = install_dir.join("libmpv-2.dll.part");
    let dll_final = install_dir.join("libmpv-2.dll");
    let _ = fs::remove_file(&archive_tmp);
    let _ = fs::remove_file(&dll_tmp);

    let client = shared_engine_http_client()?;
    on_progress(
        2,
        crate::i18n::pick6(
            "Connexion à GitHub...",
            "Connecting to GitHub...",
            "Conectando con GitHub...",
            "Conectando ao GitHub...",
            "Verbindung zu GitHub...",
            "Connessione a GitHub...",
        ),
    );

    // Include full download + SHA-256 verification inside mirror fallback loop (`MPV-07`)
    let mut last_err = String::new();
    let mut downloaded_verified = false;
    for url in engine_download_urls() {
        if !is_allowed_engine_download_url(&url) {
            continue;
        }
        let _ = fs::remove_file(&archive_tmp);
        let resp = match client.get(&url).send().await {
            Ok(r) if r.status().is_success() => r,
            Ok(r) => {
                last_err = format!("HTTP {}", r.status().as_u16());
                continue;
            }
            Err(e) => {
                last_err = e.to_string();
                continue;
            }
        };

        let total = resp.content_length().unwrap_or(29_735_068);
        if total > MAX_ENGINE_ARCHIVE_BYTES {
            last_err = crate::i18n::pick6(
                "Archive du moteur vidéo trop volumineuse.",
                "Video engine archive is too large.",
                "El archivo del motor de vídeo es demasiado grande.",
                "Arquivo do motor de vídeo muito grande.",
                "Video-Engine-Archiv ist zu groß.",
                "Archivio del motore video troppo grande.",
            )
            .to_string();
            continue;
        }

        let mut file = match tokio::fs::File::create(&archive_tmp).await {
            Ok(f) => f,
            Err(e) => {
                return Err(crate::i18n::pick6(
                    "Impossible d'écrire le fichier temporaire : {err}",
                    "Unable to write temporary file: {err}",
                    "No se pudo escribir el archivo temporal: {err}",
                    "Não foi possível gravar o arquivo temporário: {err}",
                    "Temporäre Datei konnte nicht geschrieben werden: {err}",
                    "Impossibile scrivere il file temporaneo: {err}",
                )
                .replace("{err}", &e.to_string()));
            }
        };

        let mut downloaded: u64 = 0;
        let mut last_pct: u8 = 0;
        let mut hasher = Sha256::new();
        let mut stream = resp.bytes_stream();
        let mut stream_ok = true;
        while let Some(chunk_res) = stream.next().await {
            let chunk = match chunk_res {
                Ok(c) => c,
                Err(_) => {
                    last_err = crate::i18n::pick6(
                        "Erreur réseau pendant le téléchargement.",
                        "Network error during download.",
                        "Error de red durante la descarga.",
                        "Erro de rede durante o download.",
                        "Netzwerkfehler während des Downloads.",
                        "Errore di rete durante il download.",
                    )
                    .to_string();
                    stream_ok = false;
                    break;
                }
            };
            downloaded = downloaded.saturating_add(chunk.len() as u64);
            if downloaded > MAX_ENGINE_ARCHIVE_BYTES {
                last_err = crate::i18n::pick6(
                    "Archive du moteur vidéo dépassant la taille autorisée.",
                    "Video engine archive exceeded allowed size.",
                    "El archivo del motor de vídeo superó el tamaño permitido.",
                    "Arquivo do motor de vídeo excedeu o tamanho permitido.",
                    "Video-Engine-Archiv überschreitet die zulässige Größe.",
                    "L'archivio del motore video supera la dimensione consentita.",
                )
                .to_string();
                stream_ok = false;
                break;
            }
            if let Err(e) = file.write_all(&chunk).await {
                drop(file);
                let _ = fs::remove_file(&archive_tmp);
                return Err(crate::i18n::pick6(
                    "Erreur d'écriture disque : {err}",
                    "Disk write error: {err}",
                    "Error de escritura en disco: {err}",
                    "Erro de gravação em disco: {err}",
                    "Festplattenschreibfehler: {err}",
                    "Errore di scrittura su disco: {err}",
                )
                .replace("{err}", &e.to_string()));
            }
            hasher.update(&chunk);

            let pct = ((downloaded as f64 / total.max(1) as f64) * 76.0).clamp(3.0, 76.0) as u8;
            if pct >= last_pct.saturating_add(2) || pct == 76 {
                last_pct = pct;
                let dl_mb = downloaded as f64 / (1024.0 * 1024.0);
                let tot_mb = total as f64 / (1024.0 * 1024.0);
                let msg = crate::i18n::pick6(
                    "Téléchargement du moteur vidéo... {dl} / {tot} Mo",
                    "Downloading video engine... {dl} / {tot} MB",
                    "Descargando motor de vídeo... {dl} / {tot} MB",
                    "Baixando motor de vídeo... {dl} / {tot} MB",
                    "Video-Engine wird heruntergeladen... {dl} / {tot} MB",
                    "Download motore video... {dl} / {tot} MB",
                )
                .replace("{dl}", &format!("{dl_mb:.1}"))
                .replace("{tot}", &format!("{tot_mb:.1}"));
                on_progress(pct, &msg);
            }
        }
        if !stream_ok {
            drop(file);
            let _ = fs::remove_file(&archive_tmp);
            continue;
        }
        if let Err(e) = file.flush().await {
            drop(file);
            let _ = fs::remove_file(&archive_tmp);
            return Err(crate::i18n::pick6(
                "Impossible de finaliser l'écriture : {err}",
                "Failed to flush file: {err}",
                "No se pudo finalizar la escritura: {err}",
                "Falha ao finalizar gravação: {err}",
                "Datei konnte nicht abgeschlossen werden: {err}",
                "Impossibile completare la scrittura: {err}",
            )
            .replace("{err}", &e.to_string()));
        }
        drop(file);

        on_progress(
            79,
            crate::i18n::pick6(
                "Vérification SHA-256 de l'archive...",
                "Verifying archive SHA-256...",
                "Verificando SHA-256 del archivo...",
                "Verificando SHA-256 do arquivo...",
                "SHA-256 des Archivs wird geprüft...",
                "Verifica SHA-256 dell'archivio...",
            ),
        );
        let archive_sha: String = hasher
            .finalize()
            .iter()
            .map(|b| format!("{b:02x}"))
            .collect();
        if !archive_sha.eq_ignore_ascii_case(ENGINE_ARCHIVE_SHA256) {
            let _ = fs::remove_file(&archive_tmp);
            last_err = crate::i18n::pick6(
                "Échec de vérification SHA-256 de l'archive libmpv : téléchargement refusé par sécurité.",
                "libmpv archive SHA-256 verification failed: download rejected for security.",
                "Error SHA-256 en el archivo libmpv: descarga rechazada por seguridad.",
                "Falha SHA-256 no arquivo libmpv: download recusado por segurança.",
                "SHA-256-Prüfung des libmpv-Archivs fehlgeschlagen: aus Sicherheitsgründen abgelehnt.",
                "Verifica SHA-256 dell'archivio libmpv fallita: download rifiutato per sicurezza.",
            )
            .to_string();
            continue;
        }
        downloaded_verified = true;
        break;
    }

    if !downloaded_verified {
        return Err(crate::i18n::pick6(
            "Impossible de télécharger le moteur vidéo libmpv ({err}).",
            "Failed to download libmpv video engine ({err}).",
            "No se pudo descargar el motor de vídeo libmpv ({err}).",
            "Falha ao baixar o motor de vídeo libmpv ({err}).",
            "libmpv-Video-Engine konnte nicht heruntergeladen werden ({err}).",
            "Impossibile scaricare il motore video libmpv ({err}).",
        )
        .replace("{err}", &last_err));
    }

    on_progress(
        84,
        crate::i18n::pick6(
            "Extraction sécurisée de libmpv-2.dll...",
            "Extracting libmpv-2.dll securely...",
            "Extrayendo libmpv-2.dll de forma segura...",
            "Extraindo libmpv-2.dll com segurança...",
            "libmpv-2.dll wird sicher entpackt...",
            "Estrazione sicura di libmpv-2.dll...",
        ),
    );
    let archive_path_ext = archive_tmp.clone();
    let dll_tmp_ext = dll_tmp.clone();
    tokio::task::spawn_blocking(move || extract_libmpv_dll_from_7z(&archive_path_ext, &dll_tmp_ext))
        .await
        .map_err(|_| {
            crate::i18n::pick6(
                "Erreur interne lors de l'extraction.",
                "Internal error during extraction.",
                "Error interno durante la extracción.",
                "Erro interno durante a extração.",
                "Interner Fehler beim Entpacken.",
                "Errore interno durante l'estrazione.",
            )
            .to_string()
        })??;
    let _ = fs::remove_file(&archive_tmp);

    on_progress(
        95,
        crate::i18n::pick6(
            "Vérification SHA-256 de libmpv-2.dll...",
            "Verifying libmpv-2.dll SHA-256...",
            "Verificando SHA-256 de libmpv-2.dll...",
            "Verificando SHA-256 de libmpv-2.dll...",
            "SHA-256 von libmpv-2.dll wird geprüft...",
            "Verifica SHA-256 di libmpv-2.dll...",
        ),
    );
    let dll_verify = dll_tmp.clone();
    let dll_sha = tokio::task::spawn_blocking(move || sha256_hex_file(&dll_verify))
        .await
        .map_err(|_| {
            crate::i18n::pick6(
                "Erreur interne lors de la vérification DLL.",
                "Internal error during DLL verification.",
                "Error interno al verificar la DLL.",
                "Erro interno durante a verificação da DLL.",
                "Interner Fehler bei der DLL-Prüfung.",
                "Errore interno durante la verifica DLL.",
            )
            .to_string()
        })??;

    if !dll_sha.eq_ignore_ascii_case(ENGINE_DLL_SHA256) {
        let _ = fs::remove_file(&dll_tmp);
        return Err(crate::i18n::pick6(
            "Échec de vérification SHA-256 de libmpv-2.dll : fichier refusé par sécurité.",
            "libmpv-2.dll SHA-256 verification failed: file rejected for security.",
            "Error SHA-256 en libmpv-2.dll: archivo rechazado por seguridad.",
            "Falha SHA-256 em libmpv-2.dll: arquivo recusado por segurança.",
            "SHA-256-Prüfung von libmpv-2.dll fehlgeschlagen: aus Sicherheitsgründen abgelehnt.",
            "Verifica SHA-256 di libmpv-2.dll fallita: file rifiutato per sicurezza.",
        )
        .to_string());
    }

    if dll_final.exists() {
        let _ = fs::remove_file(&dll_final);
    }
    fs::rename(&dll_tmp, &dll_final).map_err(|e| {
        crate::i18n::pick6(
            "Impossible d'installer libmpv-2.dll : {err}",
            "Failed to install libmpv-2.dll: {err}",
            "No se pudo instalar libmpv-2.dll: {err}",
            "Falha ao instalar libmpv-2.dll: {err}",
            "libmpv-2.dll konnte nicht installiert werden: {err}",
            "Impossibile installare libmpv-2.dll: {err}",
        )
        .replace("{err}", &e.to_string())
    })?;

    on_progress(
        100,
        crate::i18n::pick6(
            "Moteur vidéo libmpv prêt !",
            "libmpv video engine ready!",
            "¡Motor de vídeo libmpv listo!",
            "Motor de vídeo libmpv pronto!",
            "libmpv-Video-Engine bereit!",
            "Motore video libmpv pronto!",
        ),
    );
    Ok(dll_final)
}

fn extract_libmpv_dll_from_7z(archive_path: &Path, dest_dll_path: &Path) -> Result<(), String> {
    let mut found = false;
    let mut file = fs::File::open(archive_path)
        .map_err(|e| format!("Failed to open 7z archive: {e}"))?;

    let mut archive =
        sevenz_rust2::ArchiveReader::new(&mut file, sevenz_rust2::Password::empty())
            .map_err(|e| format!("Invalid 7z archive: {e}"))?;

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
                return Err(sevenz_rust2::Error::Other(std::borrow::Cow::Borrowed(
                    "libmpv-2.dll exceeds max size",
                )));
            }

            let mut out = fs::File::create(dest_dll_path).map_err(|e| {
                sevenz_rust2::Error::Other(std::borrow::Cow::Owned(format!(
                    "Failed to create DLL: {e}"
                )))
            })?;
            let mut buf = vec![0u8; 256 * 1024];
            let mut written: u64 = 0;
            loop {
                let n = reader.read(&mut buf).map_err(|e| {
                    sevenz_rust2::Error::Other(std::borrow::Cow::Owned(format!(
                        "Failed to read 7z stream: {e}"
                    )))
                })?;
                if n == 0 {
                    break;
                }
                written = written.saturating_add(n as u64);
                if written > MAX_ENGINE_DLL_BYTES {
                    return Err(sevenz_rust2::Error::Other(std::borrow::Cow::Borrowed(
                        "libmpv-2.dll too large",
                    )));
                }
                out.write_all(&buf[..n]).map_err(|e| {
                    sevenz_rust2::Error::Other(std::borrow::Cow::Owned(format!(
                        "Failed to write DLL: {e}"
                    )))
                })?;
            }
            out.flush().map_err(|e| {
                sevenz_rust2::Error::Other(std::borrow::Cow::Owned(format!(
                    "Failed to flush DLL: {e}"
                )))
            })?;
            found = true;
            Ok(false)
        })
        .map_err(|e| format!("7z extraction failed: {e}"))?;

    if !found {
        let _ = fs::remove_file(dest_dll_path);
        return Err("libmpv-2.dll not found in downloaded archive.".to_string());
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
    fn load(dll_path: &Path) -> Result<Arc<Self>, EngineLoadError> {
        validate_safe_engine_path(dll_path).map_err(|_| {
            EngineLoadError::Other(
                crate::i18n::pick6(
                    "Chargement refusé : chemin libmpv-2.dll non sécurisé.",
                    "Load rejected: unsafe libmpv-2.dll path.",
                    "Carga rechazada: ruta no segura de libmpv-2.dll.",
                    "Carregamento recusado: caminho inseguro para libmpv-2.dll.",
                    "Laden abgelehnt: unsicherer Pfad für libmpv-2.dll.",
                    "Caricamento rifiutato: percorso non sicuro per libmpv-2.dll.",
                )
                .to_string(),
            )
        })?;

        // Open with FILE_SHARE_READ only so the file cannot be swapped/modified between SHA-256
        // verification and LoadLibraryExW (anti-TOCTOU, SEC-H2).
        let mut locked_file = {
            let mut opts = fs::OpenOptions::new();
            opts.read(true);
            #[cfg(windows)]
            {
                use std::os::windows::fs::OpenOptionsExt;
                const FILE_SHARE_READ: u32 = 0x0000_0001;
                opts.share_mode(FILE_SHARE_READ);
            }
            opts.open(dll_path).map_err(|e| {
                EngineLoadError::Other(
                    crate::i18n::pick6(
                        "Impossible d'ouvrir libmpv-2.dll : {err}",
                        "Failed to open libmpv-2.dll: {err}",
                        "No se pudo abrir libmpv-2.dll: {err}",
                        "Falha ao abrir libmpv-2.dll: {err}",
                        "libmpv-2.dll konnte nicht geöffnet werden: {err}",
                        "Impossibile aprire libmpv-2.dll: {err}",
                    )
                    .replace("{err}", &e.to_string()),
                )
            })?
        };

        let actual_sha = {
            let mut hasher = Sha256::new();
            let mut buf = [0u8; 32 * 1024];
            loop {
                let n = locked_file
                    .read(&mut buf)
                    .map_err(|e| EngineLoadError::Other(format!("Read DLL failed: {e}")))?;
                if n == 0 {
                    break;
                }
                hasher.update(&buf[..n]);
            }
            let digest = hasher.finalize();
            digest.iter().map(|b| format!("{b:02x}")).collect::<String>()
        };
        if !actual_sha.eq_ignore_ascii_case(ENGINE_DLL_SHA256) {
            // Auto-remove corrupted/stale DLL so reinstall proceeds cleanly (`MPV-04`)
            drop(locked_file);
            let _ = fs::remove_file(dll_path);
            return Err(EngineLoadError::HashMismatch(
                crate::i18n::pick6(
                    "Empreinte SHA-256 de libmpv-2.dll invalide. Réinstallation automatique proposée.",
                    "Invalid SHA-256 hash for libmpv-2.dll. Reinstallation required.",
                    "Hash SHA-256 de libmpv-2.dll no válido. Se requiere reinstalación.",
                    "Hash SHA-256 de libmpv-2.dll inválido. Reinstalação necessária.",
                    "Ungültiger SHA-256-Hash für libmpv-2.dll. Neuinstallation erforderlich.",
                    "Hash SHA-256 di libmpv-2.dll non valido. Reinstallazione richiesta.",
                )
                .to_string(),
            ));
        }

        // Resolve transitive Windows DLL dependencies ONLY from System32 (`MPV-03`)
        #[cfg(windows)]
        let lib: Library = {
            const LOAD_LIBRARY_SEARCH_SYSTEM32: u32 = 0x0000_0800;
            let win_lib = unsafe {
                libloading::os::windows::Library::load_with_flags(
                    dll_path,
                    LOAD_LIBRARY_SEARCH_SYSTEM32,
                )
            }
            .map_err(|e| {
                EngineLoadError::Other(
                    crate::i18n::pick6(
                        "Impossible de charger libmpv-2.dll : {err}",
                        "Failed to load libmpv-2.dll: {err}",
                        "No se pudo cargar libmpv-2.dll: {err}",
                        "Falha ao carregar libmpv-2.dll: {err}",
                        "libmpv-2.dll konnte nicht geladen werden: {err}",
                        "Impossibile caricare libmpv-2.dll: {err}",
                    )
                    .replace("{err}", &e.to_string()),
                )
            })?;
            win_lib.into()
        };
        #[cfg(not(windows))]
        let lib: Library = unsafe { Library::new(dll_path) }
            .map_err(|e| EngineLoadError::Other(format!("Failed to load libmpv-2.dll: {e}")))?;
        drop(locked_file);

        macro_rules! load_sym {
            ($name:literal, $ty:ty) => {{
                let sym = unsafe { lib.get::<$ty>($name) }
                    .map_err(|e| EngineLoadError::Other(format!("Symbole libmpv manquant : {e}")))?;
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

fn load_or_get_shared_api(dll_path: &Path) -> Result<Arc<MpvApi>, EngineLoadError> {
    let mut guard = SHARED_API
        .lock()
        .map_err(|_| EngineLoadError::Other("Verrou interne libmpv corrompu.".to_string()))?;
    if let Some(api) = guard.as_ref() {
        return Ok(api.clone());
    }
    let api = MpvApi::load(dll_path)?;
    *guard = Some(api.clone());
    Ok(api)
}

/// Preloads and SHA-256 verifies `libmpv-2.dll` off the UI thread (`MPV-08`, `MPV-04`).
pub fn preload_engine_api(dll_path: &Path) -> Result<(), EngineLoadError> {
    load_or_get_shared_api(dll_path).map(|_| ())
}

/// RAII handle guard ensuring `mpv_terminate_destroy` runs on any early initialization/spawn failure (`MPV-09`).
struct RawMpvHandleGuard {
    api: Arc<MpvApi>,
    handle: *mut c_void,
}

impl RawMpvHandleGuard {
    fn into_addr(mut self) -> usize {
        let addr = self.handle as usize;
        self.handle = std::ptr::null_mut();
        addr
    }
}

impl Drop for RawMpvHandleGuard {
    fn drop(&mut self) {
        if !self.handle.is_null() {
            unsafe {
                (self.api.terminate_destroy)(self.handle);
            }
            self.handle = std::ptr::null_mut();
        }
    }
}

#[derive(Debug, Default)]
struct PendingLoadState {
    desired_seq: u64,
    desired_item_id: String,
    desired_external_subtitles: Vec<String>,
    desired_preferred_audio_lang: String,
    desired_preferred_subtitle_lang: String,
    active_entry_id: Option<i64>,
    active_seq: u64,
    loaded_item_id: Option<String>,
    audio_pref_applied: bool,
    sub_pref_applied: bool,
    file_ready: bool,
}

enum MpvCommand {
    LoadFile {
        video_path: String,
        start_secs: Option<f64>,
        alang_hint: String,
        slang_hint: String,
        sub_scale: f64,
    },
    Cmd(Vec<String>),
    SetPropStr(String, String),
    SetPropFlag(String, bool),
    SetPropDouble(String, f64),
    SetAspect(String),
    TogglePause { is_eof: bool },
    SeekToChapter(f64),
    SetSubtitleTrack(Option<i64>),
    Stop,
    Quit,
}

pub struct MpvPlayer {
    api: Arc<MpvApi>,
    handle: usize,
    running: Arc<AtomicBool>,
    snapshot: Arc<Mutex<PlayerStateSnapshot>>,
    pending_load: Arc<Mutex<PendingLoadState>>,
    load_seq_counter: AtomicU64,
    cmd_tx: Option<mpsc::Sender<MpvCommand>>,
    cmd_thread: Option<JoinHandle<()>>,
    event_thread: Option<JoinHandle<()>>,
}

impl MpvPlayer {
    pub fn new<F>(dll_path: &Path, target_hwnd: isize, on_event: F) -> Result<Self, EngineLoadError>
    where
        F: Fn(PlayerCallbackEvent) + Send + Sync + 'static,
    {
        let api = load_or_get_shared_api(dll_path)?;
        let raw_handle = unsafe { (api.create)() };
        if raw_handle.is_null() {
            return Err(EngineLoadError::Other("mpv_create() a échoué.".to_string()));
        }
        let handle_guard = RawMpvHandleGuard {
            api: api.clone(),
            handle: raw_handle,
        };

        let set_opt_required = |k: &str, v: &str| -> Result<(), EngineLoadError> {
            let ck = CString::new(k)
                .map_err(|_| EngineLoadError::Other(format!("Option mpv invalide: {k}")))?;
            let cv = CString::new(v)
                .map_err(|_| EngineLoadError::Other(format!("Valeur mpv invalide: {k}")))?;
            let rc = unsafe { (api.set_option_string)(raw_handle, ck.as_ptr(), cv.as_ptr()) };
            if rc < 0 {
                return Err(EngineLoadError::Other(format!(
                    "Option de sécurité mpv '{k}' refusée : {}",
                    api.err_msg(rc)
                )));
            }
            Ok(())
        };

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
                return Err(EngineLoadError::Other(format!(
                    "mpv wid option échouée : {}",
                    api.err_msg(rc)
                )));
            }
        }

        // Security hardening (return codes strictly checked, `MPV-06`):
        // disable external mpv config, Lua scripts, yt-dlp, IPC socket, auto subtitle globbing,
        // MKV external segment references, neighbor file autoloading, and unsafe playlists.
        set_opt_required("config", "no")?;
        set_opt_required("load-scripts", "no")?;
        set_opt_required("ytdl", "no")?;
        set_opt_required("input-ipc-server", "")?;
        set_opt_required("sub-auto", "no")?;
        set_opt_required("access-references", "no")?;
        set_opt_required("autoload-files", "no")?;
        set_opt_required("load-unsafe-playlists", "no")?;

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
        set_opt_str("slang", crate::i18n::slang_default());
        set_opt_str("alang", crate::i18n::alang_default());
        set_opt_str("volume-max", "150");
        set_opt_str("hr-seek", "yes");
        set_opt_str("demuxer-max-bytes", "64MiB");
        set_opt_str("demuxer-max-back-bytes", "32MiB");
        set_opt_str("network-timeout", "15");
        set_opt_str("http-proxy", "");
        set_opt_str("tls-verify", "yes");
        set_opt_str("audio-client-name", "Zakiev Bridge");

        let init_rc = unsafe { (api.initialize)(raw_handle) };
        if init_rc < 0 {
            return Err(EngineLoadError::Other(format!(
                "mpv_initialize() a échoué : {}",
                api.err_msg(init_rc)
            )));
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
        observe(OBS_SUB_DELAY, "sub-delay", MPV_FORMAT_DOUBLE);
        observe(OBS_CHAPTER_LIST, "chapter-list", MPV_FORMAT_NONE);

        let running = Arc::new(AtomicBool::new(true));
        let snapshot = Arc::new(Mutex::new(PlayerStateSnapshot::default()));
        let pending_load = Arc::new(Mutex::new(PendingLoadState::default()));
        let handle_addr = raw_handle as usize;

        // Dedicated non-blocking command worker thread (`MPV-02`) so UI thread never blocks on libmpv
        let (cmd_tx, cmd_rx) = mpsc::channel::<MpvCommand>();
        let api_cmd = api.clone();
        let cmd_thread = thread::Builder::new()
            .name("zakiev-mpv-cmd".to_string())
            .spawn(move || {
                while let Ok(cmd) = cmd_rx.recv() {
                    match cmd {
                        MpvCommand::LoadFile {
                            video_path,
                            start_secs,
                            alang_hint,
                            slang_hint,
                            sub_scale,
                        } => {
                            let _ = set_mpv_prop_str(&api_cmd, handle_addr, "alang", &alang_hint);
                            let _ = set_mpv_prop_str(&api_cmd, handle_addr, "slang", &slang_hint);
                            let _ = set_mpv_prop_double(&api_cmd, handle_addr, "sub-delay", 0.0);
                            let _ = set_mpv_prop_double(&api_cmd, handle_addr, "sub-scale", sub_scale);
                            // Apply resume offset natively via mpv's `start` option (`MPV-01`)
                            let start_opt = match start_secs {
                                Some(s) if s > 1.0 => format!("+{s:.2}"),
                                _ => "none".to_string(),
                            };
                            let _ = set_mpv_prop_str(&api_cmd, handle_addr, "start", &start_opt);
                            let _ = set_mpv_prop_flag(&api_cmd, handle_addr, "pause", false);
                            let _ = send_mpv_cmd(
                                &api_cmd,
                                handle_addr,
                                &["loadfile", &video_path, "replace"],
                            );
                        }
                        MpvCommand::Cmd(args) => {
                            let refs: Vec<&str> = args.iter().map(|s| s.as_str()).collect();
                            let _ = send_mpv_cmd(&api_cmd, handle_addr, &refs);
                        }
                        MpvCommand::SetPropStr(k, v) => {
                            let _ = set_mpv_prop_str(&api_cmd, handle_addr, &k, &v);
                        }
                        MpvCommand::SetPropFlag(k, v) => {
                            let _ = set_mpv_prop_flag(&api_cmd, handle_addr, &k, v);
                        }
                        MpvCommand::SetPropDouble(k, v) => {
                            let _ = set_mpv_prop_double(&api_cmd, handle_addr, &k, v);
                        }
                        MpvCommand::SetAspect(mode) => match mode.as_str() {
                            "fill" => {
                                let _ = set_mpv_prop_str(&api_cmd, handle_addr, "keepaspect", "yes");
                                let _ = set_mpv_prop_double(&api_cmd, handle_addr, "panscan", 1.0);
                            }
                            "stretch" => {
                                let _ = set_mpv_prop_double(&api_cmd, handle_addr, "panscan", 0.0);
                                let _ = set_mpv_prop_str(&api_cmd, handle_addr, "keepaspect", "no");
                            }
                            _ => {
                                let _ = set_mpv_prop_str(&api_cmd, handle_addr, "keepaspect", "yes");
                                let _ = set_mpv_prop_double(&api_cmd, handle_addr, "panscan", 0.0);
                            }
                        },
                        MpvCommand::TogglePause { is_eof } => {
                            if is_eof {
                                let _ = send_mpv_cmd(
                                    &api_cmd,
                                    handle_addr,
                                    &["seek", "0.000", "absolute", "exact"],
                                );
                                let _ = set_mpv_prop_flag(&api_cmd, handle_addr, "pause", false);
                            } else {
                                let _ = send_mpv_cmd(&api_cmd, handle_addr, &["cycle", "pause"]);
                            }
                        }
                        MpvCommand::SeekToChapter(secs) => {
                            let _ = send_mpv_cmd(
                                &api_cmd,
                                handle_addr,
                                &["seek", &format!("{:.3}", secs.max(0.0)), "absolute", "exact"],
                            );
                            let _ = set_mpv_prop_flag(&api_cmd, handle_addr, "pause", false);
                        }
                        MpvCommand::SetSubtitleTrack(id) => match id {
                            Some(tid) => {
                                let _ = set_mpv_prop_flag(&api_cmd, handle_addr, "sub-visibility", true);
                                let _ = set_mpv_prop_str(&api_cmd, handle_addr, "sid", &tid.to_string());
                            }
                            None => {
                                let _ = set_mpv_prop_str(&api_cmd, handle_addr, "sid", "no");
                            }
                        },
                        MpvCommand::Stop => {
                            let _ = send_mpv_cmd(&api_cmd, handle_addr, &["stop"]);
                        }
                        MpvCommand::Quit => {
                            let _ = send_mpv_cmd(&api_cmd, handle_addr, &["quit"]);
                            break;
                        }
                    }
                }
            })
            .map_err(|e| {
                EngineLoadError::Other(format!("Impossible de démarrer le thread commandes libmpv : {e}"))
            })?;

        let api_bg = api.clone();
        let running_bg = running.clone();
        let snap_bg = snapshot.clone();
        let pend_bg = pending_load.clone();
        let cb = Arc::new(on_event);

        let event_thread = match thread::Builder::new()
            .name("zakiev-mpv-events".to_string())
            .spawn(move || {
                let mut last_emit = Instant::now()
                    .checked_sub(Duration::from_secs(1))
                    .unwrap_or_else(Instant::now);
                let mut last_progress_emit = Instant::now()
                    .checked_sub(Duration::from_secs(10))
                    .unwrap_or_else(Instant::now);
                let mut last_reported_pos_secs: f64 = -1.0;
                let mut last_reported_item_id: String = String::new();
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
                        MPV_EVENT_START_FILE => {
                            if !ev.data.is_null() {
                                let sf = unsafe { &*(ev.data as *const MpvEventStartFile) };
                                if let Ok(mut p) = pend_bg.lock() {
                                    p.active_entry_id = Some(sf.playlist_entry_id);
                                    p.active_seq = p.desired_seq;
                                    p.file_ready = false;
                                }
                            }
                        }
                        MPV_EVENT_FILE_LOADED => {
                            // Only consume pending subtitles/audio preference if this FILE_LOADED
                            // belongs to the latest requested load_seq (`MPV-01`)
                            let load_info = {
                                let mut p = pend_bg.lock().unwrap_or_else(|e| e.into_inner());
                                if p.active_seq != 0 && p.active_seq != p.desired_seq {
                                    None
                                } else {
                                    p.file_ready = true;
                                    let item_id = p.desired_item_id.clone();
                                    p.loaded_item_id = Some(item_id.clone());
                                    Some((
                                        item_id,
                                        std::mem::take(&mut p.desired_external_subtitles),
                                        p.desired_preferred_audio_lang.clone(),
                                        p.audio_pref_applied,
                                        p.desired_preferred_subtitle_lang.clone(),
                                        p.sub_pref_applied,
                                    ))
                                }
                            };
                            let Some((
                                loaded_item_id,
                                ext_subs,
                                pref_lang,
                                already_applied,
                                pref_sub_lang,
                                sub_already_applied,
                            )) = load_info
                            else {
                                continue;
                            };

                            // Reset mpv's global `start` option back to "none" once loaded
                            let _ = set_mpv_prop_str(&api_bg, handle_addr, "start", "none");

                            for sub_path in ext_subs {
                                let _ = send_mpv_cmd(
                                    &api_bg,
                                    handle_addr,
                                    &["sub-add", &sub_path, "auto"],
                                );
                            }
                            let (mut audio, mut subs) = read_tracks(&api_bg, handle_addr);
                            if !already_applied && audio.len() > 1 {
                                if let Ok(mut p) = pend_bg.lock() {
                                    p.audio_pref_applied = true;
                                }
                                let active_id = audio.iter().find(|t| t.selected).map(|t| t.id);
                                if let Some(chosen_id) = select_preferred_audio_track(
                                    &audio,
                                    &pref_lang,
                                    crate::i18n::lang(),
                                ) {
                                    if active_id != Some(chosen_id) {
                                        let _ = set_mpv_prop_str(
                                            &api_bg,
                                            handle_addr,
                                            "aid",
                                            &chosen_id.to_string(),
                                        );
                                        let refreshed = read_tracks(&api_bg, handle_addr);
                                        audio = refreshed.0;
                                        subs = refreshed.1;
                                    }
                                }
                            }
                            if !sub_already_applied && (!subs.is_empty() || pref_sub_lang == "off") {
                                if let Ok(mut p) = pend_bg.lock() {
                                    p.sub_pref_applied = true;
                                }
                                if let Some(chosen_sub) = select_preferred_subtitle_track(
                                    &subs,
                                    &pref_sub_lang,
                                    crate::i18n::lang(),
                                ) {
                                    let active_sid = subs.iter().find(|t| t.selected).map(|t| t.id);
                                    if active_sid != chosen_sub {
                                        match chosen_sub {
                                            Some(tid) => {
                                                let _ = set_mpv_prop_flag(
                                                    &api_bg,
                                                    handle_addr,
                                                    "sub-visibility",
                                                    true,
                                                );
                                                let _ = set_mpv_prop_str(
                                                    &api_bg,
                                                    handle_addr,
                                                    "sid",
                                                    &tid.to_string(),
                                                );
                                            }
                                            None => {
                                                let _ = set_mpv_prop_str(
                                                    &api_bg,
                                                    handle_addr,
                                                    "sid",
                                                    "no",
                                                );
                                            }
                                        }
                                        let refreshed = read_tracks(&api_bg, handle_addr);
                                        audio = refreshed.0;
                                        subs = refreshed.1;
                                    }
                                }
                            }
                            let known_dur = snap_bg
                                .lock()
                                .map(|st| st.duration_secs)
                                .unwrap_or(0.0);
                            let (markers, chapters) = read_chapters(&api_bg, handle_addr, known_dur);
                            if let Ok(mut st) = snap_bg.lock() {
                                st.active = true;
                                st.eof = false;
                                st.error = None;
                                st.markers = markers;
                                st.chapters = chapters;
                                st.audio_tracks = audio;
                                st.subtitle_tracks = subs;
                                st.active_audio_id =
                                    st.audio_tracks.iter().find(|t| t.selected).map(|t| t.id);
                                st.active_sub_id =
                                    st.subtitle_tracks.iter().find(|t| t.selected).map(|t| t.id);
                            }
                            if !loaded_item_id.is_empty() {
                                cb(PlayerCallbackEvent::FileLoaded {
                                    item_id: loaded_item_id,
                                });
                            }
                            emit_now = true;
                        }
                        MPV_EVENT_PLAYBACK_RESTART => {
                            let is_current = pend_bg
                                .lock()
                                .map(|p| p.active_seq == 0 || p.active_seq == p.desired_seq)
                                .unwrap_or(false);
                            if is_current {
                                if let Ok(mut st) = snap_bg.lock() {
                                    st.buffering = false;
                                }
                                emit_now = true;
                            }
                        }
                        MPV_EVENT_END_FILE => {
                            if !ev.data.is_null() {
                                let end = unsafe { &*(ev.data as *const MpvEventEndFile) };
                                // Ignore stale END_FILE from an earlier playlist entry (`MPV-01`)
                                let matches_current = pend_bg
                                    .lock()
                                    .map(|p| {
                                        p.active_entry_id
                                            .map(|id| id == end.playlist_entry_id)
                                            .unwrap_or(true)
                                            && (p.active_seq == 0 || p.active_seq == p.desired_seq)
                                    })
                                    .unwrap_or(false);
                                if !matches_current {
                                    continue;
                                }
                                if end.reason == MPV_END_FILE_REASON_ERROR {
                                    let err_txt = api_bg.err_msg(end.error);
                                    let msg = crate::i18n::pick6(
                                        "Impossible de lire cette vidéo ({err}).",
                                        "Unable to play this video ({err}).",
                                        "No se puede reproducir este vídeo ({err}).",
                                        "Não foi possível reproduzir este vídeo ({err}).",
                                        "Dieses Video kann nicht abgespielt werden ({err}).",
                                        "Impossibile riprodurre questo video ({err}).",
                                    )
                                    .replace("{err}", &err_txt);
                                    if let Ok(mut st) = snap_bg.lock() {
                                        st.error = Some(msg.clone());
                                    }
                                    cb(PlayerCallbackEvent::PlaybackError(msg));
                                    emit_now = true;
                                } else if end.reason == MPV_END_FILE_REASON_EOF {
                                    // Only trigger EndOfFile auto-chain if playback truly reached the end (`MPV-11`)
                                    let near_end = if let Ok(mut st) = snap_bg.lock() {
                                        st.eof = true;
                                        st.duration_secs <= 10.0
                                            || st.position_secs >= (st.duration_secs - 5.0)
                                    } else {
                                        false
                                    };
                                    force_progress = true;
                                    if near_end {
                                        cb(PlayerCallbackEvent::EndOfFile);
                                    }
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
                                                let ready = pend_bg
                                                    .lock()
                                                    .map(|p| p.file_ready)
                                                    .unwrap_or(false);
                                                if ready {
                                                    if let Ok(mut st) = snap_bg.lock() {
                                                        st.position_secs = v;
                                                    }
                                                    dirty_time = true;
                                                }
                                            }
                                        }
                                    }
                                    OBS_DURATION => {
                                        if prop.format == MPV_FORMAT_DOUBLE && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_double) };
                                            if v.is_finite() && v >= 0.0 {
                                                let (markers, chapters) = read_chapters(&api_bg, handle_addr, v);
                                                if let Ok(mut st) = snap_bg.lock() {
                                                    st.duration_secs = v;
                                                    if st.markers != markers || st.chapters != chapters {
                                                        st.markers = markers;
                                                        st.chapters = chapters;
                                                    }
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
                                            let (became_eof, near_end) = if let Ok(mut st) = snap_bg.lock() {
                                                let prev = st.eof;
                                                st.eof = v;
                                                let ok_end = st.duration_secs <= 10.0
                                                    || st.position_secs >= (st.duration_secs - 5.0);
                                                (v && !prev, ok_end)
                                            } else {
                                                (false, false)
                                            };
                                            if became_eof {
                                                force_progress = true;
                                                if near_end {
                                                    cb(PlayerCallbackEvent::EndOfFile);
                                                }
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
                                        let (mut audio, mut subs) =
                                            read_tracks(&api_bg, handle_addr);
                                        if ev.reply_userdata == OBS_TRACK_LIST {
                                            if audio.len() > 1 {
                                                let pref_to_apply = {
                                                    let mut p = pend_bg
                                                        .lock()
                                                        .unwrap_or_else(|e| e.into_inner());
                                                    if !p.audio_pref_applied {
                                                        p.audio_pref_applied = true;
                                                        Some(p.desired_preferred_audio_lang.clone())
                                                    } else {
                                                        None
                                                    }
                                                };
                                                if let Some(pref_lang) = pref_to_apply {
                                                    let active_id =
                                                        audio.iter().find(|t| t.selected).map(|t| t.id);
                                                    if let Some(chosen_id) =
                                                        select_preferred_audio_track(
                                                            &audio,
                                                            &pref_lang,
                                                            crate::i18n::lang(),
                                                        )
                                                    {
                                                        if active_id != Some(chosen_id) {
                                                            let _ = set_mpv_prop_str(
                                                                &api_bg,
                                                                handle_addr,
                                                                "aid",
                                                                &chosen_id.to_string(),
                                                            );
                                                            let refreshed =
                                                                read_tracks(&api_bg, handle_addr);
                                                            audio = refreshed.0;
                                                            subs = refreshed.1;
                                                        }
                                                    }
                                                }
                                            }
                                            if !subs.is_empty() {
                                                let sub_pref_to_apply = {
                                                    let mut p = pend_bg
                                                        .lock()
                                                        .unwrap_or_else(|e| e.into_inner());
                                                    if !p.sub_pref_applied {
                                                        p.sub_pref_applied = true;
                                                        Some(p.desired_preferred_subtitle_lang.clone())
                                                    } else {
                                                        None
                                                    }
                                                };
                                                if let Some(pref_sub) = sub_pref_to_apply {
                                                    if let Some(chosen_sub) =
                                                        select_preferred_subtitle_track(
                                                            &subs,
                                                            &pref_sub,
                                                            crate::i18n::lang(),
                                                        )
                                                    {
                                                        let active_sid = subs
                                                            .iter()
                                                            .find(|t| t.selected)
                                                            .map(|t| t.id);
                                                        if active_sid != chosen_sub {
                                                            match chosen_sub {
                                                                Some(tid) => {
                                                                    let _ = set_mpv_prop_flag(
                                                                        &api_bg,
                                                                        handle_addr,
                                                                        "sub-visibility",
                                                                        true,
                                                                    );
                                                                    let _ = set_mpv_prop_str(
                                                                        &api_bg,
                                                                        handle_addr,
                                                                        "sid",
                                                                        &tid.to_string(),
                                                                    );
                                                                }
                                                                None => {
                                                                    let _ = set_mpv_prop_str(
                                                                        &api_bg,
                                                                        handle_addr,
                                                                        "sid",
                                                                        "no",
                                                                    );
                                                                }
                                                            }
                                                            let refreshed =
                                                                read_tracks(&api_bg, handle_addr);
                                                            audio = refreshed.0;
                                                            subs = refreshed.1;
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        let changed = if let Ok(mut st) = snap_bg.lock() {
                                            let next_aid = audio.iter().find(|t| t.selected).map(|t| t.id);
                                            let next_sid = subs.iter().find(|t| t.selected).map(|t| t.id);
                                            let diff = st.audio_tracks != audio
                                                || st.subtitle_tracks != subs
                                                || st.active_audio_id != next_aid
                                                || st.active_sub_id != next_sid;
                                            if diff {
                                                st.audio_tracks = audio;
                                                st.subtitle_tracks = subs;
                                                st.active_audio_id = next_aid;
                                                st.active_sub_id = next_sid;
                                            }
                                            diff
                                        } else {
                                            false
                                        };
                                        if changed {
                                            emit_now = true;
                                        }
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
                                    OBS_SUB_DELAY => {
                                        if prop.format == MPV_FORMAT_DOUBLE && !prop.data.is_null() {
                                            let v = unsafe { *(prop.data as *const c_double) };
                                            if v.is_finite() {
                                                if let Ok(mut st) = snap_bg.lock() {
                                                    st.sub_delay_secs = (v * 1000.0).round() / 1000.0;
                                                }
                                                emit_now = true;
                                            }
                                        }
                                    }
                                    OBS_CHAPTER_LIST => {
                                        let dur = snap_bg
                                            .lock()
                                            .map(|st| st.duration_secs)
                                            .unwrap_or(0.0);
                                        let (markers, chapters) = read_chapters(&api_bg, handle_addr, dur);
                                        let changed = if let Ok(mut st) = snap_bg.lock() {
                                            let diff = st.markers != markers || st.chapters != chapters;
                                            if diff {
                                                st.markers = markers;
                                                st.chapters = chapters;
                                            }
                                            diff
                                        } else {
                                            false
                                        };
                                        if changed {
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

                    // Do NOT rewrite progress while paused unless position moved >= 0.5s or force_progress (`MPV-05`)
                    if force_progress || now.duration_since(last_progress_emit) >= Duration::from_secs(3) {
                        let ready_item = pend_bg.lock().ok().and_then(|p| {
                            if p.file_ready {
                                p.loaded_item_id.clone()
                            } else {
                                None
                            }
                        });
                        if let Some(item_id) = ready_item {
                            if let Ok(st) = snap_bg.lock() {
                                if st.active && st.duration_secs > 1.0 {
                                    let moved = item_id != last_reported_item_id
                                        || (st.position_secs - last_reported_pos_secs).abs() >= 0.5;
                                    if force_progress || moved {
                                        last_progress_emit = now;
                                        last_reported_pos_secs = st.position_secs;
                                        last_reported_item_id = item_id.clone();
                                        cb(PlayerCallbackEvent::ProgressTick {
                                            item_id,
                                            position_ms: (st.position_secs.max(0.0) * 1000.0) as u64,
                                            duration_ms: (st.duration_secs.max(0.0) * 1000.0) as u64,
                                            force_save: force_progress,
                                        });
                                    }
                                }
                            }
                        }
                    }
                }
            }) {
            Ok(t) => t,
            Err(e) => {
                let _ = cmd_tx.send(MpvCommand::Quit);
                let _ = cmd_thread.join();
                return Err(EngineLoadError::Other(format!(
                    "Impossible de démarrer le thread libmpv : {e}"
                )));
            }
        };

        let owned_handle = handle_guard.into_addr();
        Ok(Self {
            api,
            handle: owned_handle,
            running,
            snapshot,
            pending_load,
            load_seq_counter: AtomicU64::new(0),
            cmd_tx: Some(cmd_tx),
            cmd_thread: Some(cmd_thread),
            event_thread: Some(event_thread),
        })
    }

    fn enqueue(&self, cmd: MpvCommand) -> Result<(), String> {
        self.cmd_tx
            .as_ref()
            .ok_or_else(|| "Lecteur libmpv arrêté.".to_string())?
            .send(cmd)
            .map_err(|_| "File de commandes libmpv fermée.".to_string())
    }

    pub fn load_file(
        &self,
        item_id: &str,
        video_path: &str,
        start_secs: Option<f64>,
        external_subtitles: Vec<String>,
        preferred_audio_lang: &str,
        preferred_subtitle_lang: &str,
        subtitle_scale: f64,
    ) -> Result<(), String> {
        let normalized_pref = crate::models::normalize_preferred_audio_lang(preferred_audio_lang);
        let normalized_sub_pref = crate::models::normalize_preferred_subtitle_lang(preferred_subtitle_lang);
        let clamped_sub_scale = crate::models::clamp_subtitle_scale(subtitle_scale);
        let next_seq = self.load_seq_counter.fetch_add(1, Ordering::AcqRel) + 1;
        {
            let mut p = self.pending_load.lock().unwrap_or_else(|e| e.into_inner());
            p.desired_seq = next_seq;
            p.desired_item_id = item_id.to_string();
            p.desired_external_subtitles = external_subtitles;
            p.desired_preferred_audio_lang = normalized_pref.to_string();
            p.desired_preferred_subtitle_lang = normalized_sub_pref.to_string();
            p.audio_pref_applied = false;
            p.sub_pref_applied = false;
            p.file_ready = false;
        }
        let alang_hint = match normalized_pref {
            "fr_vff" | "fr_vfq" => "fr,fre,fra,en,eng",
            "en" => "en,eng,fr,fre,fra",
            "es" => "es,spa,en,eng",
            "pt" => "pt,por,en,eng",
            "de" => "de,deu,ger,en,eng",
            "it" => "it,ita,en,eng",
            "ja" => "ja,jpn,en,eng",
            "default" => "",
            _ => crate::i18n::alang_default(),
        };
        let slang_hint = match normalized_sub_pref {
            "fr" => "fr,fre,fra",
            "en" => "en,eng",
            "es" => "es,spa",
            "pt" => "pt,por",
            "de" => "de,deu,ger",
            "it" => "it,ita",
            "ja" => "ja,jpn",
            "off" => "",
            _ => crate::i18n::slang_default(),
        };
        {
            if let Ok(mut st) = self.snapshot.lock() {
                st.active = true;
                st.paused = false;
                st.eof = false;
                st.error = None;
                st.position_secs = start_secs.unwrap_or(0.0).max(0.0);
                st.duration_secs = 0.0;
                st.sub_delay_secs = 0.0;
                st.sub_scale = clamped_sub_scale;
                st.markers = PlaybackMarkers::default();
                st.chapters.clear();
                st.audio_tracks.clear();
                st.subtitle_tracks.clear();
            }
        }
        self.enqueue(MpvCommand::LoadFile {
            video_path: video_path.to_string(),
            start_secs: start_secs.filter(|s| *s > 1.0),
            alang_hint: alang_hint.to_string(),
            slang_hint: slang_hint.to_string(),
            sub_scale: clamped_sub_scale,
        })
    }

    pub fn current_snapshot(&self) -> PlayerStateSnapshot {
        self.snapshot
            .lock()
            .map(|s| s.clone())
            .unwrap_or_default()
    }

    pub fn is_file_ready(&self) -> bool {
        self.pending_load.lock().map(|p| p.file_ready).unwrap_or(false)
    }

    pub fn loaded_item_id(&self) -> Option<String> {
        self.pending_load
            .lock()
            .ok()
            .and_then(|p| if p.file_ready { p.loaded_item_id.clone() } else { None })
    }

    pub fn toggle_pause(&self) -> Result<(), String> {
        let (is_eof, pos, dur) = self
            .snapshot
            .lock()
            .map(|s| (s.eof, s.position_secs, s.duration_secs))
            .unwrap_or((false, 0.0, 0.0));
        if is_eof && dur > 10.0 && pos > 1.0 && pos < (dur - 5.0) {
            // Premature network EOF: resume at current position instead of restarting at 0:00 (`P1-4`)
            self.enqueue(MpvCommand::SeekToChapter(pos))
        } else {
            self.enqueue(MpvCommand::TogglePause { is_eof })
        }
    }

    pub fn seek_to_chapter(&self, secs: f64) -> Result<(), String> {
        self.enqueue(MpvCommand::SeekToChapter(secs))
    }

    pub fn set_pause(&self, paused: bool) -> Result<(), String> {
        self.enqueue(MpvCommand::SetPropFlag("pause".to_string(), paused))
    }

    pub fn seek_absolute(&self, secs: f64) -> Result<(), String> {
        let clamped = secs.max(0.0);
        self.enqueue(MpvCommand::Cmd(vec![
            "seek".to_string(),
            format!("{clamped:.3}"),
            "absolute".to_string(),
            "exact".to_string(),
        ]))
    }

    pub fn seek_relative(&self, delta_secs: f64) -> Result<(), String> {
        self.enqueue(MpvCommand::Cmd(vec![
            "seek".to_string(),
            format!("{delta_secs:.2}"),
            "relative".to_string(),
        ]))
    }

    pub fn set_volume(&self, volume: f64) -> Result<(), String> {
        let clamped = volume.clamp(0.0, 150.0);
        self.enqueue(MpvCommand::SetPropDouble("volume".to_string(), clamped))
    }

    pub fn toggle_mute(&self) -> Result<(), String> {
        self.enqueue(MpvCommand::Cmd(vec!["cycle".to_string(), "mute".to_string()]))
    }

    pub fn set_speed(&self, speed: f64) -> Result<(), String> {
        let clamped = speed.clamp(0.25, 4.0);
        self.enqueue(MpvCommand::SetPropDouble("speed".to_string(), clamped))
    }

    pub fn set_audio_track(&self, id: i64) -> Result<(), String> {
        if let Ok(mut p) = self.pending_load.lock() {
            p.audio_pref_applied = true;
        }
        self.enqueue(MpvCommand::SetPropStr("aid".to_string(), id.to_string()))
    }

    pub fn set_subtitle_track(&self, id: Option<i64>) -> Result<(), String> {
        if let Ok(mut p) = self.pending_load.lock() {
            p.sub_pref_applied = true;
        }
        self.enqueue(MpvCommand::SetSubtitleTrack(id))
    }

    pub fn set_sub_scale(&self, scale: f64) -> Result<f64, String> {
        let clamped = crate::models::clamp_subtitle_scale(scale);
        self.enqueue(MpvCommand::SetPropDouble("sub-scale".to_string(), clamped))?;
        if let Ok(mut st) = self.snapshot.lock() {
            st.sub_scale = clamped;
        }
        Ok(clamped)
    }

    pub fn toggle_subtitles(&self) -> Result<(), String> {
        self.enqueue(MpvCommand::Cmd(vec![
            "cycle".to_string(),
            "sub-visibility".to_string(),
        ]))
    }

    pub fn add_external_subtitle(&self, path: &str) -> Result<(), String> {
        if let Ok(mut p) = self.pending_load.lock() {
            p.sub_pref_applied = true;
        }
        self.enqueue(MpvCommand::Cmd(vec![
            "sub-add".to_string(),
            path.to_string(),
            "select".to_string(),
        ]))
    }

    pub fn set_sub_delay(&self, delay_secs: f64) -> Result<(), String> {
        let clamped = (delay_secs.clamp(-30.0, 30.0) * 1000.0).round() / 1000.0;
        self.enqueue(MpvCommand::SetPropDouble("sub-delay".to_string(), clamped))?;
        if let Ok(mut st) = self.snapshot.lock() {
            st.sub_delay_secs = clamped;
        }
        Ok(())
    }

    pub fn adjust_sub_delay(&self, delta_secs: f64) -> Result<(), String> {
        let current = self
            .snapshot
            .lock()
            .map(|s| s.sub_delay_secs)
            .unwrap_or(0.0);
        self.set_sub_delay(current + delta_secs)
    }

    pub fn skip_intro(&self) -> Result<(), String> {
        let intro_end = self
            .snapshot
            .lock()
            .ok()
            .and_then(|s| s.markers.intro.as_ref().map(|w| w.end_secs));
        if let Some(target_secs) = intro_end {
            self.seek_to_chapter(target_secs)?;
        }
        Ok(())
    }

    pub fn set_aspect_mode(&self, mode: &str) -> Result<String, String> {
        let normalized = normalize_aspect_mode(mode);
        self.enqueue(MpvCommand::SetAspect(normalized.to_string()))?;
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
        let _ = self.enqueue(MpvCommand::Stop);
    }
}

impl Drop for MpvPlayer {
    fn drop(&mut self) {
        self.running.store(false, Ordering::Release);
        if let Some(tx) = self.cmd_tx.take() {
            let _ = tx.send(MpvCommand::Quit);
            drop(tx);
        }
        if let Some(t) = self.cmd_thread.take() {
            let _ = t.join();
        }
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

fn set_mpv_prop_str(api: &MpvApi, handle: usize, name: &str, value: &str) -> Result<(), String> {
    let cn = CString::new(name).map_err(|_| "Nom de propriété invalide.".to_string())?;
    let cv = CString::new(value).map_err(|_| "Valeur de propriété invalide.".to_string())?;
    let rc = unsafe { (api.set_property_string)(handle as *mut c_void, cn.as_ptr(), cv.as_ptr()) };
    if rc < 0 {
        Err(api.err_msg(rc))
    } else {
        Ok(())
    }
}

fn set_mpv_prop_flag(api: &MpvApi, handle: usize, name: &str, value: bool) -> Result<(), String> {
    let cn = CString::new(name).map_err(|_| "Nom de propriété invalide.".to_string())?;
    let mut flag: c_int = if value { 1 } else { 0 };
    let rc = unsafe {
        (api.set_property)(
            handle as *mut c_void,
            cn.as_ptr(),
            MPV_FORMAT_FLAG,
            (&mut flag as *mut c_int).cast::<c_void>(),
        )
    };
    if rc < 0 {
        Err(api.err_msg(rc))
    } else {
        Ok(())
    }
}

fn set_mpv_prop_double(api: &MpvApi, handle: usize, name: &str, value: f64) -> Result<(), String> {
    let cn = CString::new(name).map_err(|_| "Nom de propriété invalide.".to_string())?;
    let mut v: c_double = value;
    let rc = unsafe {
        (api.set_property)(
            handle as *mut c_void,
            cn.as_ptr(),
            MPV_FORMAT_DOUBLE,
            (&mut v as *mut c_double).cast::<c_void>(),
        )
    };
    if rc < 0 {
        Err(api.err_msg(rc))
    } else {
        Ok(())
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

fn fold_ascii_lower(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        match ch {
            'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' | 'À' | 'Á' | 'Â' | 'Ã' | 'Ä' | 'Å' => out.push('a'),
            'ç' | 'Ç' => out.push('c'),
            'è' | 'é' | 'ê' | 'ë' | 'È' | 'É' | 'Ê' | 'Ë' => out.push('e'),
            'ì' | 'í' | 'î' | 'ï' | 'Ì' | 'Í' | 'Î' | 'Ï' => out.push('i'),
            'ñ' | 'Ñ' => out.push('n'),
            'ò' | 'ó' | 'ô' | 'õ' | 'ö' | 'Ò' | 'Ó' | 'Ô' | 'Õ' | 'Ö' => out.push('o'),
            'ù' | 'ú' | 'û' | 'ü' | 'Ù' | 'Ú' | 'Û' | 'Ü' => out.push('u'),
            'ý' | 'ÿ' | 'Ý' | 'Ÿ' => out.push('y'),
            'œ' | 'Œ' => out.push_str("oe"),
            'æ' | 'Æ' => out.push_str("ae"),
            _ => {
                for lc in ch.to_lowercase() {
                    out.push(lc);
                }
            }
        }
    }
    out
}

fn tokenize_track_text(normalized: &str) -> Vec<String> {
    let mut tokens = Vec::new();
    let mut cur = String::new();
    let flush = |cur: &mut String, tokens: &mut Vec<String>| {
        if !cur.is_empty() {
            let tok = std::mem::take(cur);
            if tok.contains('-') || tok.contains('_') {
                for part in tok.split(|c| c == '-' || c == '_') {
                    if !part.is_empty() {
                        tokens.push(part.to_string());
                    }
                }
            }
            tokens.push(tok);
        }
    };
    for ch in normalized.chars() {
        if ch.is_alphanumeric() || ch == '-' || ch == '_' {
            cur.push(ch);
        } else {
            flush(&mut cur, &mut tokens);
        }
    }
    flush(&mut cur, &mut tokens);
    tokens
}

fn has_any_token(tokens: &[String], needles: &[&str]) -> bool {
    tokens.iter().any(|t| needles.iter().any(|n| t == n))
}

fn read_chapters(api: &MpvApi, handle: usize, duration_secs: f64) -> (PlaybackMarkers, Vec<PlayerChapter>) {
    let Ok(cn) = CString::new("chapter-list") else {
        return (PlaybackMarkers::default(), Vec::new());
    };
    let raw_ptr = unsafe { (api.get_property_string)(handle as *mut c_void, cn.as_ptr()) };
    if raw_ptr.is_null() {
        return (PlaybackMarkers::default(), Vec::new());
    }
    let raw_json = unsafe { CStr::from_ptr(raw_ptr).to_string_lossy().to_string() };
    unsafe { (api.free)(raw_ptr.cast::<c_void>()) };
    parse_mpv_chapters_json(&raw_json, duration_secs)
}

fn contains_phrase(norm: &str, phrase: &str) -> bool {
    let mut search_from = 0usize;
    while let Some(rel) = norm[search_from..].find(phrase) {
        let start = search_from + rel;
        let end = start + phrase.len();
        let before_ok = start == 0
            || norm[..start]
                .chars()
                .next_back()
                .map(|c| !c.is_alphanumeric())
                .unwrap_or(true);
        let after_ok = end >= norm.len()
            || norm[end..]
                .chars()
                .next()
                .map(|c| !c.is_alphanumeric())
                .unwrap_or(true);
        if before_ok && after_ok {
            return true;
        }
        search_from = start + 1;
    }
    false
}

pub fn parse_mpv_chapters_json(raw_json: &str, duration_secs: f64) -> (PlaybackMarkers, Vec<PlayerChapter>) {
    let Ok(arr) = serde_json::from_str::<Vec<serde_json::Value>>(raw_json) else {
        return (PlaybackMarkers::default(), Vec::new());
    };
    if arr.is_empty() {
        return (PlaybackMarkers::default(), Vec::new());
    }

    // Bound chapters and metadata title length (`MPV-10`)
    let mut chapters: Vec<(f64, String)> = arr
        .into_iter()
        .take(MAX_CHAPTERS_COUNT)
        .filter_map(|v| {
            let time = v.get("time").and_then(|t| t.as_f64())?;
            if !time.is_finite() || time < 0.0 {
                return None;
            }
            let title: String = v
                .get("title")
                .and_then(|s| s.as_str())
                .unwrap_or("")
                .trim()
                .chars()
                .take(MAX_METADATA_TEXT_CHARS)
                .collect();
            Some((time, title))
        })
        .collect();
    chapters.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal));

    let player_chapters: Vec<PlayerChapter> = chapters
        .iter()
        .enumerate()
        .map(|(index, (time_secs, title))| PlayerChapter {
            index,
            title: title.clone(),
            time_secs: *time_secs,
        })
        .collect();

    let effective_dur = if duration_secs > 1.0 {
        duration_secs
    } else {
        chapters.last().map(|c| c.0 + 90.0).unwrap_or(0.0)
    };
    if effective_dur < 60.0 {
        return (PlaybackMarkers::default(), player_chapters);
    }

    let mut intro: Option<ChapterWindow> = None;
    let mut outro: Option<ChapterWindow> = None;

    for (idx, (start, raw_title)) in chapters.iter().enumerate() {
        if raw_title.is_empty() {
            continue;
        }
        // Skip duplicate timestamps when determining chapter end (`P2-C8`)
        let end = chapters[idx + 1..]
            .iter()
            .find(|c| c.0 > *start + 0.5)
            .map(|c| c.0)
            .unwrap_or(effective_dur)
            .max(*start);
        let span = end - *start;
        let norm = fold_ascii_lower(raw_title);
        let tokens = tokenize_track_text(&norm);

        let is_intro = is_intro_chapter(&norm, &tokens);
        let is_outro = !is_intro && is_outro_chapter(&norm, &tokens);

        if is_intro && intro.is_none() {
            let max_intro_start = (effective_dur * 0.40).min(600.0);
            if *start <= max_intro_start && (10.0..=240.0).contains(&span) {
                intro = Some(ChapterWindow {
                    start_secs: *start,
                    end_secs: end,
                    title: raw_title.clone(),
                });
            }
        } else if is_outro && outro.is_none() {
            let min_outro_start = effective_dur * 0.60;
            let remaining = effective_dur - *start;
            let max_outro_rem = (effective_dur * 0.30).min(600.0);
            if *start >= min_outro_start && span >= 8.0 && remaining <= max_outro_rem {
                outro = Some(ChapterWindow {
                    start_secs: *start,
                    end_secs: end,
                    title: raw_title.clone(),
                });
            }
        }
    }

    (PlaybackMarkers { intro, outro }, player_chapters)
}

fn is_intro_chapter(norm: &str, tokens: &[String]) -> bool {
    const PHRASES: &[&str] = &[
        "opening",
        "intro",
        "title sequence",
        "opening theme",
        "opening credits",
        "generique de debut",
        "generique debut",
        "avant-propos",
        "abertura",
        "vorspann",
        "sigla iniziale",
    ];
    const EXACT_TOKENS: &[&str] = &["op", "op1", "op2", "intro", "opening"];
    if contains_phrase(norm, "ending")
        || contains_phrase(norm, "outro")
        || contains_phrase(norm, "fin")
    {
        return false;
    }
    PHRASES.iter().any(|p| contains_phrase(norm, p)) || has_any_token(tokens, EXACT_TOKENS)
}

fn is_outro_chapter(norm: &str, tokens: &[String]) -> bool {
    const PHRASES: &[&str] = &[
        "outro",
        "ending",
        "end credits",
        "closing credits",
        "closing theme",
        "ending theme",
        "generique de fin",
        "generique fin",
        "creditos finales",
        "creditos",
        "encerramento",
        "abspann",
        "titoli di coda",
    ];
    const EXACT_TOKENS: &[&str] = &["ed", "ed1", "ed2", "outro", "ending", "credits", "generique"];
    if contains_phrase(norm, "opening")
        || contains_phrase(norm, "debut")
        || contains_phrase(norm, "post-credits")
        || contains_phrase(norm, "post credits")
        || contains_phrase(norm, "after credits")
        || contains_phrase(norm, "stinger")
        || contains_phrase(norm, "preview")
        || contains_phrase(norm, "next episode")
        || contains_phrase(norm, "prochain episode")
    {
        return false;
    }
    PHRASES.iter().any(|p| contains_phrase(norm, p)) || has_any_token(tokens, EXACT_TOKENS)
}

fn has_bracketed_code(norm_title: &str, code: &str) -> bool {
    norm_title.contains(&format!("[{code}]")) || norm_title.contains(&format!("({code})"))
}

/// Deterministic, sub-millisecond audio track selector supporting 6 UI languages,
/// Japanese/VO, and VFF vs VFQ priority.
/// Returns `None` when the file's original default track should be preserved.
pub fn select_preferred_audio_track(
    tracks: &[PlayerTrack],
    preference: &str,
    active_lang: crate::i18n::Lang,
) -> Option<i64> {
    if tracks.len() <= 1 {
        return None;
    }
    let effective = match crate::models::normalize_preferred_audio_lang(preference) {
        "auto" => match active_lang {
            crate::i18n::Lang::Fr => "fr_vff",
            crate::i18n::Lang::Es => "es",
            crate::i18n::Lang::Pt => "pt",
            crate::i18n::Lang::De => "de",
            crate::i18n::Lang::It => "it",
            crate::i18n::Lang::En => "en",
        },
        "default" => return None,
        other => other,
    };

    const VFF_TOKENS: &[&str] = &[
        "vff",
        "truefrench",
        "parisian",
        "metropolitain",
        "metropolitaine",
        "fr-fr",
        "fr_fr",
    ];
    const VFQ_TOKENS: &[&str] = &[
        "vfq",
        "quebec",
        "quebecois",
        "quebecoise",
        "fr-ca",
        "fr_ca",
    ];
    const VFI_TOKENS: &[&str] = &["vfi", "vf2"];
    const FR_LANG_CODES: &[&str] = &[
        "fr", "fre", "fra", "fr-fr", "fr_fr", "fr-ca", "fr_ca", "fr-be", "fr_be", "fr-ch", "fr_ch",
    ];
    const FR_TEXT_TOKENS: &[&str] = &[
        "fr",
        "fre",
        "fra",
        "french",
        "francais",
        "francaise",
        "vf",
        "vff",
        "vfq",
        "vfi",
        "vf2",
        "truefrench",
        "fr-fr",
        "fr_fr",
        "fr-ca",
        "fr_ca",
        "quebec",
        "quebecois",
        "quebecoise",
        "parisian",
        "metropolitain",
        "metropolitaine",
    ];
    const EN_LANG_CODES: &[&str] = &[
        "en", "eng", "en-us", "en_us", "en-gb", "en_gb", "en-au", "en_au", "en-ca", "en_ca",
    ];
    const EN_TEXT_TOKENS: &[&str] = &[
        "eng", "english", "anglais", "anglaise", "en-us", "en_us", "en-gb", "en_gb", "voa",
    ];
    const ES_LANG_CODES: &[&str] = &[
        "es", "spa", "es-es", "es_es", "es-la", "es_la", "es-mx", "es_mx", "es-419", "es_419",
    ];
    const ES_TEXT_TOKENS: &[&str] = &[
        "spa", "spanish", "espanol", "espagnol", "espagnole", "castellano", "castilian",
        "latino", "es-es", "es_es", "es-la", "es_la", "es-mx", "es_mx", "es-419", "es_419",
    ];
    const PT_LANG_CODES: &[&str] = &[
        "pt", "por", "pt-br", "pt_br", "pt-pt", "pt_pt",
    ];
    const PT_TEXT_TOKENS: &[&str] = &[
        "por", "portuguese", "portugues", "portugais", "portugaise", "brasileiro", "brasil",
        "brazilian", "pt-br", "pt_br", "pt-pt", "pt_pt",
    ];
    const DE_LANG_CODES: &[&str] = &[
        "de", "deu", "ger", "de-de", "de_de", "de-at", "de_at", "de-ch", "de_ch",
    ];
    const DE_TEXT_TOKENS: &[&str] = &[
        "deu", "ger", "german", "deutsch", "allemand", "allemande", "aleman", "alemao", "tedesco",
        "de-de", "de_de", "de-at", "de_at", "de-ch", "de_ch",
    ];
    const IT_LANG_CODES: &[&str] = &[
        "it", "ita", "it-it", "it_it", "it-ch", "it_ch",
    ];
    const IT_TEXT_TOKENS: &[&str] = &[
        "ita", "italian", "italiano", "italien", "italienne", "italienisch", "it-it", "it_it",
    ];
    const JA_LANG_CODES: &[&str] = &[
        "ja", "jpn", "jp", "ja-jp", "ja_jp",
    ];
    const JA_TEXT_TOKENS: &[&str] = &[
        "jpn", "japanese", "japonais", "japonaise", "japones", "japanisch", "giapponese",
        "nihongo", "ja-jp", "ja_jp",
    ];
    const COMMENTARY_PHRASES: &[&str] = &[
        "commentary",
        "commentaire",
        "audio description",
        "audiodescription",
        "visually impaired",
        "descriptive",
        "director",
        "realisateur",
        "kommentar",
        "comentarios",
        "commento",
    ];

    let mut best_id: Option<i64> = None;
    let mut best_score: i32 = 0;

    for track in tracks {
        let norm_lang = fold_ascii_lower(track.lang.trim());
        let norm_title = fold_ascii_lower(track.title.trim());
        let combined = format!("{norm_lang} {norm_title}");
        let tokens = tokenize_track_text(&combined);

        let has_fr_base =
            FR_LANG_CODES.contains(&norm_lang.as_str()) || has_any_token(&tokens, FR_TEXT_TOKENS);

        let is_vff = has_any_token(&tokens, VFF_TOKENS)
            || (has_fr_base && has_any_token(&tokens, &["france"]))
            || combined.contains("true french")
            || combined.contains("french (france)")
            || combined.contains("francais (france)");
        let is_vfq = has_any_token(&tokens, VFQ_TOKENS)
            || (has_fr_base && has_any_token(&tokens, &["canada", "canadian"]))
            || combined.contains("canadian french")
            || combined.contains("french (canada)")
            || combined.contains("francais (canada)");
        let is_vfi = has_any_token(&tokens, VFI_TOKENS)
            || (combined.contains("international") && has_fr_base);

        let is_french = has_fr_base || is_vff || is_vfq || is_vfi;

        let is_spanish = (ES_LANG_CODES.contains(&norm_lang.as_str())
            || has_bracketed_code(&norm_title, "es")
            || has_any_token(&tokens, ES_TEXT_TOKENS))
            && !is_french;

        let is_portuguese = (PT_LANG_CODES.contains(&norm_lang.as_str())
            || has_bracketed_code(&norm_title, "pt")
            || has_any_token(&tokens, PT_TEXT_TOKENS))
            && !is_french;

        let is_german = (DE_LANG_CODES.contains(&norm_lang.as_str())
            || has_bracketed_code(&norm_title, "de")
            || has_any_token(&tokens, DE_TEXT_TOKENS))
            && !is_french
            && !is_spanish
            && !is_portuguese;

        let is_italian = (IT_LANG_CODES.contains(&norm_lang.as_str())
            || has_bracketed_code(&norm_title, "it")
            || has_any_token(&tokens, IT_TEXT_TOKENS))
            && !is_french;

        let is_japanese = (JA_LANG_CODES.contains(&norm_lang.as_str())
            || has_bracketed_code(&norm_title, "ja")
            || has_bracketed_code(&norm_title, "jp")
            || has_any_token(&tokens, JA_TEXT_TOKENS))
            && !is_french;

        let is_english = (EN_LANG_CODES.contains(&norm_lang.as_str())
            || has_bracketed_code(&norm_title, "en")
            || has_any_token(&tokens, EN_TEXT_TOKENS)
            || (tokens.iter().any(|t| t == "en") && !is_french && !is_spanish && !is_german)
            || (tokens.iter().any(|t| t == "vo")
                && !is_japanese
                && !is_french
                && !is_spanish
                && !is_german
                && !is_italian
                && !is_portuguese))
            && !is_french;

        let base_score = match effective {
            "fr_vff" => {
                if is_vff && !is_vfq {
                    120
                } else if is_french && !is_vfq && !is_vfi {
                    95
                } else if is_vfi {
                    85
                } else if is_vfq {
                    60
                } else {
                    0
                }
            }
            "fr_vfq" => {
                if is_vfq && !is_vff {
                    120
                } else if is_vfi {
                    90
                } else if is_french && !is_vff {
                    85
                } else if is_vff {
                    60
                } else {
                    0
                }
            }
            "en" => if is_english { 100 } else { 0 },
            "es" => if is_spanish { 100 } else { 0 },
            "pt" => if is_portuguese { 100 } else { 0 },
            "de" => if is_german { 100 } else { 0 },
            "it" => if is_italian { 100 } else { 0 },
            "ja" => if is_japanese { 100 } else { 0 },
            _ => 0,
        };

        if base_score <= 0 {
            continue;
        }

        let is_commentary = COMMENTARY_PHRASES.iter().any(|p| combined.contains(p))
            || has_bracketed_code(&norm_title, "ad")
            || combined.contains("audiodesc")
            || (tokens.iter().any(|t| t == "ad") && combined.contains("audio"));
        let penalty = if is_commentary { 80 } else { 0 };
        let default_bonus = if track.default_track { 2 } else { 0 };
        let score = (base_score - penalty + default_bonus).max(1);

        if score > best_score {
            best_score = score;
            best_id = Some(track.id);
        }
    }

    if best_score > 0 {
        best_id
    } else {
        None
    }
}

/// Deterministic subtitle track selector supporting `"default"`, `"off"`, `"forced"`, and explicit languages.
/// - Returns `None` when the file's original default subtitle selection should be preserved.
/// - Returns `Some(None)` to disable subtitles (`sid=no`).
/// - Returns `Some(Some(id))` to select a specific subtitle track.
pub fn select_preferred_subtitle_track(
    tracks: &[PlayerTrack],
    preference: &str,
    active_lang: crate::i18n::Lang,
) -> Option<Option<i64>> {
    let pref = crate::models::normalize_preferred_subtitle_lang(preference);
    if pref == "default" {
        return None;
    }
    if pref == "off" {
        return Some(None);
    }
    if tracks.is_empty() {
        return if pref == "forced" { Some(None) } else { None };
    }

    let matches_lang = |track: &PlayerTrack, code: &str| -> bool {
        let lang_norm = fold_ascii_lower(track.lang.trim());
        let title_norm = fold_ascii_lower(track.title.trim());
        let tokens: Vec<&str> = title_norm
            .split(|c: char| !c.is_alphanumeric() && c != '-' && c != '_')
            .filter(|s| !s.is_empty())
            .collect();
        let lang_codes: &[&str] = match code {
            "fr" => &["fr", "fre", "fra", "fr-fr", "fr_fr", "fr-ca", "fr_ca", "fr-be", "fr-ch"],
            "en" => &["en", "eng", "en-us", "en_us", "en-gb", "en_gb"],
            "es" => &["es", "spa", "es-es", "es-la", "es-mx", "es-419"],
            "pt" => &["pt", "por", "pt-br", "pt_br", "pt-pt", "pt_pt"],
            "de" => &["de", "deu", "ger", "de-de", "de-at", "de-ch"],
            "it" => &["it", "ita", "it-it", "it-ch"],
            "ja" => &["ja", "jpn", "jp", "ja-jp"],
            _ => &[],
        };
        let text_tokens: &[&str] = match code {
            "fr" => &["fr", "fre", "fra", "french", "francais", "francaise", "vf", "vff", "vfq"],
            "en" => &["eng", "english", "anglais", "anglaise"],
            "es" => &["spa", "spanish", "espanol", "espagnol", "castellano", "latino"],
            "pt" => &["por", "portuguese", "portugues", "portugais", "brasileiro", "brazilian"],
            "de" => &["deu", "ger", "german", "deutsch", "allemand", "tedesco"],
            "it" => &["ita", "italian", "italiano", "italien", "italienisch"],
            "ja" => &["jpn", "japanese", "japonais", "japones", "japanisch", "giapponese"],
            _ => &[],
        };
        lang_codes.contains(&lang_norm.as_str())
            || text_tokens.iter().any(|t| tokens.contains(t))
    };

    let is_forced = |track: &PlayerTrack| -> bool {
        let norm = fold_ascii_lower(track.title.trim());
        norm.contains("forced")
            || norm.contains("force")
            || norm.contains("forzado")
            || norm.contains("forzati")
            || norm.contains("forcado")
            || norm.contains("erzwungen")
            || norm.contains("signs")
            || norm.contains("songs")
    };

    let is_sdh_or_commentary = |track: &PlayerTrack| -> bool {
        let norm = fold_ascii_lower(track.title.trim());
        norm.contains("sdh")
            || norm.contains("cc")
            || norm.contains("hearing impaired")
            || norm.contains("malentendant")
            || norm.contains("sourd")
            || norm.contains("commentary")
            || norm.contains("commentaire")
    };

    if pref == "forced" {
        let ui_code = match active_lang {
            crate::i18n::Lang::Fr => "fr",
            crate::i18n::Lang::Es => "es",
            crate::i18n::Lang::Pt => "pt",
            crate::i18n::Lang::De => "de",
            crate::i18n::Lang::It => "it",
            crate::i18n::Lang::En => "en",
        };
        let mut best: Option<(i32, i64)> = None;
        for t in tracks {
            if !is_forced(t) {
                continue;
            }
            let mut score = 50;
            if matches_lang(t, ui_code) {
                score += 100;
            }
            if t.default_track {
                score += 5;
            }
            if best.map(|(bs, _)| score > bs).unwrap_or(true) {
                best = Some((score, t.id));
            }
        }
        return Some(best.map(|(_, id)| id));
    }

    let mut best: Option<(i32, i64)> = None;
    for t in tracks {
        if !matches_lang(t, pref) {
            continue;
        }
        let mut score = 100;
        if is_forced(t) {
            score -= 45;
        }
        if is_sdh_or_commentary(t) {
            score -= 25;
        }
        if t.external {
            score += 10;
        }
        if t.default_track {
            score += 3;
        }
        if best.map(|(bs, _)| score > bs).unwrap_or(true) {
            best = Some((score, t.id));
        }
    }
    best.map(|(_, id)| Some(id))
}

pub fn parse_mpv_track_list_json(raw_json: &str) -> (Vec<PlayerTrack>, Vec<PlayerTrack>) {
    let Ok(arr) = serde_json::from_str::<Vec<serde_json::Value>>(raw_json) else {
        return (Vec::new(), Vec::new());
    };

    let mut audio = Vec::new();
    let mut subs = Vec::new();

    // Bound tracks and metadata strings (`MPV-10`)
    for entry in arr.into_iter().take(MAX_TRACKS_COUNT) {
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
        let lang: String = entry
            .get("lang")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .chars()
            .take(64)
            .collect();
        let title: String = entry
            .get("title")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .chars()
            .take(MAX_METADATA_TEXT_CHARS)
            .collect();
        let codec: String = entry
            .get("codec")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .chars()
            .take(64)
            .collect::<String>()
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
            assert!(is_allowed_engine_download_url(&url), "URL rejected: {url}");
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
    fn prefers_vff_over_vfq_and_supports_vfq_en_default() {
        let mk = |id: i64, lang: &str, title: &str, default_track: bool| PlayerTrack {
            id,
            track_type: "audio".to_string(),
            title: title.to_string(),
            lang: lang.to_string(),
            codec: "AC3".to_string(),
            selected: default_track,
            external: false,
            default_track,
        };

        let hp = vec![
            mk(1, "fre", "VFQ 5.1", true),
            mk(2, "fre", "VFF TrueHD 7.1", false),
            mk(3, "eng", "VO Atmos", false),
        ];
        assert_eq!(select_preferred_audio_track(&hp, "fr_vff", crate::i18n::Lang::Fr), Some(2));
        assert_eq!(select_preferred_audio_track(&hp, "fr_vfq", crate::i18n::Lang::Fr), Some(1));
        assert_eq!(select_preferred_audio_track(&hp, "en", crate::i18n::Lang::Fr), Some(3));
        assert_eq!(select_preferred_audio_track(&hp, "auto", crate::i18n::Lang::Fr), Some(2));
        assert_eq!(select_preferred_audio_track(&hp, "auto", crate::i18n::Lang::En), Some(3));
        assert_eq!(select_preferred_audio_track(&hp, "default", crate::i18n::Lang::Fr), None);

        let quebec_vs_generic = vec![
            mk(10, "fre", "Français (Québec)", true),
            mk(11, "fre", "Français 5.1", false),
        ];
        assert_eq!(
            select_preferred_audio_track(&quebec_vs_generic, "fr_vff", crate::i18n::Lang::Fr),
            Some(11)
        );

        let commentary = vec![
            mk(1, "fre", "VFF Commentaire réalisateur", false),
            mk(2, "fre", "Français 5.1", false),
        ];
        assert_eq!(
            select_preferred_audio_track(&commentary, "fr_vff", crate::i18n::Lang::Fr),
            Some(2)
        );

        let multi_eu_ja = vec![
            mk(1, "jpn", "Japanese 5.1", true),
            mk(2, "deu", "Deutsch 5.1", false),
            mk(3, "spa", "Español Castellano", false),
            mk(4, "por", "Português Brasil", false),
            mk(5, "ita", "Italiano 5.1", false),
        ];
        assert_eq!(select_preferred_audio_track(&multi_eu_ja, "fr_vff", crate::i18n::Lang::Fr), None);
        assert_eq!(select_preferred_audio_track(&multi_eu_ja, "ja", crate::i18n::Lang::Fr), Some(1));
        assert_eq!(select_preferred_audio_track(&multi_eu_ja, "de", crate::i18n::Lang::Fr), Some(2));
        assert_eq!(select_preferred_audio_track(&multi_eu_ja, "auto", crate::i18n::Lang::Es), Some(3));
        assert_eq!(select_preferred_audio_track(&multi_eu_ja, "auto", crate::i18n::Lang::Pt), Some(4));
        assert_eq!(select_preferred_audio_track(&multi_eu_ja, "auto", crate::i18n::Lang::It), Some(5));

        // Guard against French/Spanish preposition "de" false-matching German
        let fr_with_de = vec![
            mk(1, "fre", "Piste de secours Français", true),
            mk(2, "eng", "English 5.1", false),
        ];
        assert_eq!(select_preferred_audio_track(&fr_with_de, "de", crate::i18n::Lang::De), None);

        // P2-C9: "English (Canada)" must not match French, and [AD] / commentary penalized by -80
        let en_canada = vec![
            mk(1, "eng", "English (Canada) 5.1", true),
            mk(2, "fre", "VFF [AD]", false),
            mk(3, "fre", "VFQ 5.1", false),
        ];
        assert_eq!(select_preferred_audio_track(&en_canada, "en", crate::i18n::Lang::En), Some(1));
        assert_eq!(select_preferred_audio_track(&en_canada, "fr_vff", crate::i18n::Lang::Fr), Some(3));
    }

    #[test]
    fn selects_preferred_subtitle_track_accurately() {
        let mk = |id: i64, lang: &str, title: &str, default_track: bool, external: bool| PlayerTrack {
            id,
            track_type: "sub".to_string(),
            title: title.to_string(),
            lang: lang.to_string(),
            codec: "subrip".to_string(),
            selected: false,
            default_track,
            external,
        };
        let tracks = vec![
            mk(1, "fre", "Français (Forced)", true, false),
            mk(2, "fre", "Français (Complet)", false, false),
            mk(3, "fre", "Français (SDH)", false, false),
            mk(4, "eng", "English", false, false),
            mk(5, "eng", "English (Forced)", false, false),
        ];
        assert_eq!(select_preferred_subtitle_track(&tracks, "default", crate::i18n::Lang::Fr), None);
        assert_eq!(select_preferred_subtitle_track(&tracks, "off", crate::i18n::Lang::Fr), Some(None));
        assert_eq!(select_preferred_subtitle_track(&tracks, "forced", crate::i18n::Lang::Fr), Some(Some(1)));
        assert_eq!(select_preferred_subtitle_track(&tracks, "forced", crate::i18n::Lang::En), Some(Some(5)));
        assert_eq!(select_preferred_subtitle_track(&tracks, "fr", crate::i18n::Lang::Fr), Some(Some(2)));
        assert_eq!(select_preferred_subtitle_track(&tracks, "en", crate::i18n::Lang::Fr), Some(Some(4)));
        assert_eq!(select_preferred_subtitle_track(&tracks, "de", crate::i18n::Lang::Fr), None);
        assert_eq!(crate::models::clamp_subtitle_scale(1.25), 1.25);
        assert_eq!(crate::models::clamp_subtitle_scale(0.1), 0.5);
        assert_eq!(crate::models::clamp_subtitle_scale(9.0), 2.0);
        assert_eq!(crate::models::clamp_subtitle_scale(f64::NAN), 1.0);
    }

    #[test]
    fn detects_intro_and_outro_chapters_from_mpv_json() {
        let sample = r#"[
            {"title":"Prologue","time":0.0},
            {"title":"OP","time":95.0},
            {"title":"Episode Part A","time":185.0},
            {"title":"Ending Credits","time":1320.0},
            {"title":"Post-Credits Scene","time":1410.0}
        ]"#;
        let (markers, chapters) = parse_mpv_chapters_json(sample, 1440.0);
        assert_eq!(chapters.len(), 5);
        assert_eq!(chapters[1].title, "OP");
        let intro = markers.intro.expect("intro chapter should be detected");
        assert!((intro.start_secs - 95.0).abs() < 0.01);
        assert!((intro.end_secs - 185.0).abs() < 0.01);
        let outro = markers.outro.expect("outro chapter should be detected");
        assert!((outro.start_secs - 1320.0).abs() < 0.01);
        assert!((outro.end_secs - 1410.0).abs() < 0.01);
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
