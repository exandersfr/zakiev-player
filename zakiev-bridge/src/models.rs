use crate::security::{
    dpapi_protect_base64, dpapi_unprotect_base64, generate_random_pin_6,
    generate_random_secret_32, generate_random_server_id, hash_pin_argon2, sha256_hex_bytes,
};
use base64::{engine::general_purpose::STANDARD as B64, Engine as _};
use directories::ProjectDirs;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};

pub const BRIDGE_VERSION: &str = env!("CARGO_PKG_VERSION");
/// Internal micro-patch revision for same-version hotfixes (0 = base release, 1+ = hotfix).
pub const BRIDGE_PATCH_REV: u32 = 6;
/// Additive LAN protocol contract version (kept backwards-compatible across app/Bridge versions).
pub const BRIDGE_API_VERSION: u32 = 1;
pub const MIN_CLIENT_API_VERSION: u32 = 1;
pub const DEFAULT_PORT: u16 = 8765;
pub const DISCOVERY_UDP_PORT: u16 = 8766;
pub const OFFICIAL_GITHUB_REPO: &str = match option_env!("ZAKIEV_GITHUB_REPO") {
    Some(r) => r,
    None => "exandersfr/zakiev-player",
};

pub fn default_compiled_tmdb_key() -> &'static str {
    option_env!("ZAKIEV_DEFAULT_TMDB_KEY").unwrap_or("")
}

/// Persistent local config stored in `%LOCALAPPDATA%\ZakievBridge\config.json`.
/// Never serialized directly over the network.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerConfig {
    #[serde(default = "default_server_name")]
    pub server_name: String,
    /// Persistent random server identity (128-bit hex) used by Android to detect IP/server changes
    #[serde(default)]
    pub server_id: String,
    #[serde(default = "default_port")]
    pub port: u16,
    /// Argon2id hash of the active PIN (used for authentication)
    #[serde(default)]
    pub pin_hash: String,
    /// DPAPI-encrypted copy of the PIN so the local desktop window can display it to the PC owner
    #[serde(default)]
    pub pin_dpapi: String,
    /// DPAPI-encrypted 32-byte HMAC secret so paired LAN sessions survive Bridge restarts
    #[serde(default)]
    pub hmac_secret_dpapi: String,
    /// DPAPI-encrypted user-supplied custom TMDB API key (empty -> uses compile-time default key)
    #[serde(default)]
    pub tmdb_api_key_dpapi: String,
    /// Enable automatic TMDB metadata & poster enrichment (opt-out supported in Settings)
    #[serde(default = "default_true")]
    pub tmdb_enabled: bool,
    /// Dismissed the one-time portable Downloads tip modal
    #[serde(default)]
    pub portable_tip_dismissed: bool,
    #[serde(default)]
    pub watched_folders: Vec<String>,
    /// File paths explicitly removed by the user so Rescan does not re-add them
    #[serde(default)]
    pub excluded_paths: Vec<String>,
    /// Preferred audio track language for the built-in PC player ("auto" | "fr_vff" | "fr_vfq" | "en" | "es" | "pt" | "de" | "it" | "ja" | "default")
    #[serde(default = "default_preferred_audio_lang")]
    pub preferred_audio_lang: String,
    /// Preferred subtitle track language for the built-in PC player ("default" | "off" | "forced" | "fr" | "en" | "es" | "pt" | "de" | "it" | "ja")
    #[serde(default = "default_preferred_subtitle_lang")]
    pub preferred_subtitle_lang: String,
    /// Subtitle font scale multiplier in built-in PC player (0.5..=2.0, default 1.0)
    #[serde(default = "default_subtitle_scale")]
    pub subtitle_scale: f64,
    /// Manual UI language override ("auto" | "fr" | "en" | "es" | "pt" | "de" | "it")
    #[serde(default = "default_ui_language")]
    pub ui_language: String,
    /// Automatically chain to the next episode when watching series in PC player
    #[serde(default = "default_true")]
    pub auto_play_next_episode: bool,
    /// Automatically detect newly added video files in watched folders every 5 minutes
    #[serde(default = "default_true")]
    pub auto_scan_folders: bool,
    /// Keep Zakiev Bridge running in the Windows System Tray when closing the window
    #[serde(default = "default_true")]
    pub minimize_to_tray: bool,
    /// Register Zakiev Bridge to launch minimized at Windows sign-in (HKCU Run)
    #[serde(default)]
    pub launch_at_startup: bool,
    /// Header compact mode: None = auto-collapse on first connected device, Some(true/false) = user pinned
    #[serde(default)]
    pub compact_header_mode: Option<bool>,
    /// Saved desktop window normal bounds and maximized state (default maximized = true)
    #[serde(default)]
    pub window_x: Option<i32>,
    #[serde(default)]
    pub window_y: Option<i32>,
    #[serde(default)]
    pub window_width: Option<u32>,
    #[serde(default)]
    pub window_height: Option<u32>,
    #[serde(default = "default_true")]
    pub window_maximized: bool,
    /// Configured remote Zakiev Bridge peers on the LAN (PC ↔ PC direct client only, NEVER relayed)
    #[serde(default)]
    pub remote_peers: Vec<RemotePeerConfig>,
}

/// Persistent configuration for a linked remote Zakiev Bridge PC on the LAN.
/// Stored in local `config.json` with a DPAPI-encrypted session token (PIN is never stored).
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RemotePeerConfig {
    pub id: String,
    pub name: String,
    pub base_url: String,
    #[serde(default)]
    pub server_id: String,
    #[serde(default = "default_true")]
    pub visible: bool,
    #[serde(default)]
    pub session_token_dpapi: String,
    #[serde(default)]
    pub added_at: u64,
}

fn default_server_name() -> String {
    "Zakiev Bridge".to_string()
}

fn default_port() -> u16 {
    DEFAULT_PORT
}

pub fn default_preferred_audio_lang() -> String {
    "auto".to_string()
}

pub fn default_preferred_subtitle_lang() -> String {
    "default".to_string()
}

pub fn default_subtitle_scale() -> f64 {
    1.0
}

pub fn default_ui_language() -> String {
    "auto".to_string()
}

fn default_true() -> bool {
    true
}

pub fn normalize_preferred_audio_lang(raw: &str) -> &'static str {
    match raw.trim().to_ascii_lowercase().as_str() {
        "fr_vff" => "fr_vff",
        "fr_vfq" => "fr_vfq",
        "en" => "en",
        "es" => "es",
        "pt" => "pt",
        "de" => "de",
        "it" => "it",
        "ja" => "ja",
        "default" => "default",
        _ => "auto",
    }
}

pub fn normalize_preferred_subtitle_lang(raw: &str) -> &'static str {
    match raw.trim().to_ascii_lowercase().as_str() {
        "off" => "off",
        "forced" => "forced",
        "fr" => "fr",
        "en" => "en",
        "es" => "es",
        "pt" => "pt",
        "de" => "de",
        "it" => "it",
        "ja" => "ja",
        _ => "default",
    }
}

pub fn clamp_subtitle_scale(scale: f64) -> f64 {
    if !scale.is_finite() {
        return 1.0;
    }
    ((scale.clamp(0.5, 2.0) * 100.0).round()) / 100.0
}

impl Default for ServerConfig {
    fn default() -> Self {
        let pin = generate_random_pin_6();
        let pin_hash = hash_pin_argon2(&pin).unwrap_or_default();
        let pin_dpapi = dpapi_protect_base64(&pin).unwrap_or_default();
        let secret = generate_random_secret_32();
        let hmac_secret_dpapi = dpapi_protect_base64(&B64.encode(secret)).unwrap_or_default();
        Self {
            server_name: default_server_name(),
            server_id: generate_random_server_id(),
            port: DEFAULT_PORT,
            pin_hash,
            pin_dpapi,
            hmac_secret_dpapi,
            tmdb_api_key_dpapi: String::new(),
            tmdb_enabled: true,
            portable_tip_dismissed: false,
            watched_folders: Vec::new(),
            excluded_paths: Vec::new(),
            preferred_audio_lang: default_preferred_audio_lang(),
            preferred_subtitle_lang: default_preferred_subtitle_lang(),
            subtitle_scale: default_subtitle_scale(),
            ui_language: default_ui_language(),
            auto_play_next_episode: true,
            auto_scan_folders: true,
            minimize_to_tray: true,
            launch_at_startup: false,
            compact_header_mode: None,
            window_x: None,
            window_y: None,
            window_width: None,
            window_height: None,
            window_maximized: true,
            remote_peers: Vec::new(),
        }
    }
}

impl ServerConfig {
    pub fn ensure_pin_initialized(&mut self) -> bool {
        if self.pin_hash.is_empty() {
            let pin = generate_random_pin_6();
            if let Ok(h) = hash_pin_argon2(&pin) {
                self.pin_hash = h;
                self.pin_dpapi = dpapi_protect_base64(&pin).unwrap_or_default();
                return true;
            }
        }
        false
    }

    pub fn ensure_identity_and_secret(&mut self) -> (bool, [u8; 32]) {
        let mut changed = false;
        if self.server_id.trim().is_empty() {
            self.server_id = generate_random_server_id();
            changed = true;
        }
        if let Some(decoded_b64) = dpapi_unprotect_base64(&self.hmac_secret_dpapi) {
            if !decoded_b64.is_empty() {
                if let Ok(raw) = B64.decode(decoded_b64.trim()) {
                    if raw.len() == 32 {
                        let mut key = [0u8; 32];
                        key.copy_from_slice(&raw);
                        return (changed, key);
                    }
                }
            }
        }
        let fresh = generate_random_secret_32();
        if let Ok(enc) = dpapi_protect_base64(&B64.encode(fresh)) {
            self.hmac_secret_dpapi = enc;
            changed = true;
        }
        (changed, fresh)
    }

    pub fn encrypt_hmac_secret(secret: &[u8; 32]) -> Result<String, String> {
        let mut b64 = B64.encode(secret);
        let enc = dpapi_protect_base64(&b64);
        unsafe {
            for b in b64.as_bytes_mut() {
                std::ptr::write_volatile(b, 0);
            }
        }
        enc
    }

    #[allow(dead_code)]
    pub fn set_hmac_secret(&mut self, secret: &[u8; 32]) -> Result<(), String> {
        self.hmac_secret_dpapi = Self::encrypt_hmac_secret(secret)?;
        Ok(())
    }

    #[allow(dead_code)]
    pub fn set_pin(&mut self, raw_pin: &str) -> Result<(), String> {
        let clean = raw_pin.trim();
        if clean.len() < 6 || clean.len() > 32 {
            return Err(crate::i18n::pick6(
                "Le code PIN doit contenir entre 6 et 32 caractères.",
                "PIN must be between 6 and 32 characters.",
                "El código PIN debe tener entre 6 y 32 caracteres.",
                "O código PIN deve ter entre 6 e 32 caracteres.",
                "Der PIN-Code muss zwischen 6 und 32 Zeichen lang sein.",
                "Il codice PIN deve avere tra 6 e 32 caratteri.",
            )
            .to_string());
        }
        self.pin_hash = hash_pin_argon2(clean)?;
        self.pin_dpapi = dpapi_protect_base64(clean)?;
        Ok(())
    }

    pub fn display_pin_for_local_ui(&self) -> String {
        dpapi_unprotect_base64(&self.pin_dpapi).unwrap_or_default()
    }

    #[allow(dead_code)]
    pub fn set_custom_tmdb_key(&mut self, raw_key: &str) -> Result<(), String> {
        let clean = raw_key.trim();
        if clean.is_empty() {
            self.tmdb_api_key_dpapi.clear();
        } else {
            self.tmdb_api_key_dpapi = dpapi_protect_base64(clean)?;
        }
        Ok(())
    }

    pub fn custom_tmdb_key(&self) -> String {
        dpapi_unprotect_base64(&self.tmdb_api_key_dpapi).unwrap_or_default()
    }

    #[allow(dead_code)]
    pub fn effective_tmdb_key(&self) -> String {
        let custom = self.custom_tmdb_key();
        if !custom.is_empty() {
            custom
        } else {
            default_compiled_tmdb_key().to_string()
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SubtitleEntry {
    pub index: usize,
    pub name: String,
    pub path: String,
    pub extension: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PublicSubtitleEntry {
    pub index: usize,
    pub name: String,
    pub extension: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct TmdbMetadata {
    pub tmdb_id: i64,
    pub media_type: String,
    pub is_episode: bool,
    pub title: String,
    pub original_title: Option<String>,
    pub episode_title: Option<String>,
    pub season_number: Option<i32>,
    pub episode_number: Option<i32>,
    pub year: Option<String>,
    pub rating: Option<f64>,
    pub runtime_minutes: Option<i32>,
    pub genres: Vec<String>,
    pub overview: String,
    pub director: Option<String>,
    pub cast: Vec<String>,
    pub poster_url: Option<String>,
    pub backdrop_url: Option<String>,
    pub still_url: Option<String>,
}

/// Internal catalog entry persisted locally in `%LOCALAPPDATA%\ZakievBridge\catalog.json`.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct MediaItem {
    pub id: String,
    pub file_path: String,
    pub file_name: String,
    pub title: String,
    pub folder_name: String,
    pub folder_path: String,
    pub size_bytes: u64,
    pub extension: String,
    pub added_at: u64,
    pub drive_label: Option<String>,
    /// Windows volume serial number (`GetVolumeInformationW`) used to ensure auto-pruning never
    /// deletes catalog entries when another USB drive/key recycles the same drive letter (`r5`).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub volume_serial: Option<u32>,
    pub tmdb: Option<TmdbMetadata>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ProgressRecord {
    pub position_ms: u64,
    pub duration_ms: u64,
    pub updated_at: u64,
}

/// Sanitized media item returned to LAN mobile clients — NEVER exposes PC `filePath` or `folderPath`.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PublicMediaItem {
    pub id: String,
    pub file_name: String,
    pub title: String,
    pub folder_name: String,
    pub folder_id: String,
    pub size_bytes: u64,
    pub extension: String,
    pub added_at: u64,
    pub is_available: bool,
    pub drive_label: Option<String>,
    pub subtitles: Vec<PublicSubtitleEntry>,
    pub tmdb: Option<TmdbMetadata>,
    pub progress: Option<ProgressRecord>,
}

/// Local-only desktop UI view of a media item (sent ONLY over native wry IPC, never on TCP).
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct LocalUiMediaItem {
    pub id: String,
    pub file_path: String,
    pub file_name: String,
    pub title: String,
    pub folder_name: String,
    pub size_bytes: u64,
    pub extension: String,
    pub added_at: u64,
    pub is_available: bool,
    pub drive_label: Option<String>,
    pub subtitle_count: usize,
    pub tmdb: Option<TmdbMetadata>,
    pub progress: Option<ProgressRecord>,
    pub parsed_series_title: Option<String>,
    pub parsed_season: Option<i32>,
    pub parsed_episode: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub source_peer_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub source_peer_name: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct CatalogFile {
    pub items: Vec<MediaItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ProgressFile {
    pub records: HashMap<String, ProgressRecord>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateCheckResult {
    pub current_version: String,
    pub latest_version: Option<String>,
    pub has_update: bool,
    pub is_micro_patch: bool,
    pub latest_patch_rev: Option<u32>,
    pub asset_name: Option<String>,
    pub download_url: Option<String>,
    pub checksums_url: Option<String>,
    pub release_url: Option<String>,
    pub release_notes: Option<String>,
    pub error: Option<String>,
}

pub fn data_dir() -> PathBuf {
    if let Some(proj) = ProjectDirs::from("fr", "zakiev", "ZakievBridge") {
        let dir = proj.data_local_dir().to_path_buf();
        let _ = std::fs::create_dir_all(&dir);
        return dir;
    }
    if let Ok(local_app) = std::env::var("LOCALAPPDATA") {
        let dir = PathBuf::from(local_app).join("ZakievBridge");
        let _ = std::fs::create_dir_all(&dir);
        return dir;
    }
    let dir = PathBuf::from("zakiev-bridge-data");
    let _ = std::fs::create_dir_all(&dir);
    dir
}

pub fn stable_id_for_path(path: &str) -> String {
    let normalized = path.trim().to_ascii_lowercase().replace('/', "\\");
    sha256_hex_bytes(normalized.as_bytes())[..16].to_string()
}

pub fn opaque_folder_id(folder_path: &str) -> String {
    let normalized = folder_path.trim().to_ascii_lowercase().replace('/', "\\");
    sha256_hex_bytes(normalized.as_bytes())[..12].to_string()
}

pub fn extract_drive_label(path: &str) -> Option<String> {
    let bytes = path.as_bytes();
    if bytes.len() >= 2 && bytes[0].is_ascii_alphabetic() && bytes[1] == b':' {
        let letter = (bytes[0] as char).to_ascii_uppercase();
        let prefix = crate::i18n::pick6("Disque", "Drive", "Disco", "Disco", "Laufwerk", "Unità");
        return Some(format!("{prefix} {letter}:"));
    }
    None
}

pub fn is_video_extension(ext: &str) -> bool {
    matches!(
        ext.to_ascii_lowercase().as_str(),
        "mp4" | "mkv" | "m4v" | "webm" | "avi" | "mov" | "ts" | "m2ts" | "flv" | "wmv" | "mpg" | "mpeg"
    )
}

pub fn is_subtitle_extension(ext: &str) -> bool {
    matches!(
        ext.to_ascii_lowercase().as_str(),
        "srt" | "ass" | "ssa" | "vtt" | "sub"
    )
}

#[cfg(windows)]
const SUBTITLE_SUBDIRS: &[&str] = &["Subs", "Subtitles"];
#[cfg(not(windows))]
const SUBTITLE_SUBDIRS: &[&str] = &["Subs", "subs", "Subtitles", "subtitles"];

struct IndexedSubFile {
    stem_lower: String,
    path: PathBuf,
    name: String,
    extension: String,
}

struct IndexedSubDir {
    subs: Vec<IndexedSubFile>,
    video_stems: Vec<String>,
}

/// Per-batch directory subtitle index to avoid O(N²) directory scans when a folder contains many episodes.
#[derive(Default)]
pub struct SubtitleDirIndex {
    dirs: HashMap<PathBuf, IndexedSubDir>,
}

impl SubtitleDirIndex {
    fn scan_parent_dir(parent: &Path) -> IndexedSubDir {
        let mut dirs = vec![parent.to_path_buf()];
        for sub_name in SUBTITLE_SUBDIRS {
            let candidate = parent.join(sub_name);
            if let Ok(meta) = std::fs::symlink_metadata(&candidate) {
                if !crate::security::is_dangerous_reparse_point(&candidate, &meta) && meta.is_dir() {
                    dirs.push(candidate);
                }
            }
        }

        let mut indexed = Vec::new();
        let mut video_stems = Vec::new();
        for (dir_idx, dir) in dirs.into_iter().enumerate() {
            let Ok(entries) = std::fs::read_dir(&dir) else {
                continue;
            };
            // Scan up to 8192 entries and filter subtitle extension BEFORE applying the 512 subtitle cap
            for entry in entries.flatten().take(8192) {
                let p = entry.path();
                let Some(ext) = p.extension().map(|e| e.to_string_lossy().to_lowercase()) else {
                    continue;
                };
                if dir_idx == 0 && is_video_extension(&ext) {
                    if let Some(stem_lower) = p.file_stem().map(|s| s.to_string_lossy().to_lowercase()) {
                        video_stems.push(stem_lower);
                    }
                    continue;
                }
                if !is_subtitle_extension(&ext) || indexed.len() >= 512 {
                    continue;
                }
                let Ok(meta) = std::fs::symlink_metadata(&p) else {
                    continue;
                };
                if crate::security::is_dangerous_reparse_point(&p, &meta)
                    || !meta.is_file()
                    || meta.len() > 5 * 1024 * 1024
                {
                    continue;
                }
                let Some(stem_lower) = p.file_stem().map(|s| s.to_string_lossy().to_lowercase())
                else {
                    continue;
                };
                let name = p
                    .file_name()
                    .map(|s| s.to_string_lossy().to_string())
                    .unwrap_or_default();
                indexed.push(IndexedSubFile {
                    stem_lower,
                    path: p,
                    name,
                    extension: ext,
                });
            }
        }
        IndexedSubDir {
            subs: indexed,
            video_stems,
        }
    }

    pub fn find_for_video(&mut self, video_path: &Path) -> Vec<SubtitleEntry> {
        let Some(parent) = video_path.parent() else {
            return Vec::new();
        };
        let Some(video_stem) = video_path
            .file_stem()
            .map(|s| s.to_string_lossy().to_lowercase())
        else {
            return Vec::new();
        };

        let dir_entry = self
            .dirs
            .entry(parent.to_path_buf())
            .or_insert_with(|| Self::scan_parent_dir(parent));

        let mut found: Vec<(i32, &IndexedSubFile)> = Vec::new();
        for sub in dir_entry.subs.iter() {
            let score = score_subtitle_stem(&sub.stem_lower, &video_stem);
            if score > 0 {
                // Reject subtitles that belong to a more specific sibling video stem
                // (e.g. "Matrix - Reloaded.fr.srt" must not attach to "Matrix.mkv")
                let belongs_to_longer_video = dir_entry.video_stems.iter().any(|other| {
                    other.len() > video_stem.len()
                        && score_subtitle_stem(&sub.stem_lower, other) > 0
                });
                if !belongs_to_longer_video {
                    found.push((score, sub));
                }
            }
        }

        found.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.name.cmp(&b.1.name)));
        found
            .into_iter()
            .take(16)
            .enumerate()
            .map(|(index, (_, sub))| SubtitleEntry {
                index,
                name: sub.name.clone(),
                path: sub.path.to_string_lossy().to_string(),
                extension: sub.extension.clone(),
            })
            .collect()
    }
}

fn score_subtitle_stem(stem: &str, video_stem: &str) -> i32 {
    if stem == video_stem {
        100
    } else if let Some(rest) = stem.strip_prefix(video_stem) {
        if rest.starts_with('.')
            || rest.starts_with('_')
            || rest.starts_with('-')
            || rest.starts_with(' ')
        {
            let has_fr_token = rest
                .split(|c: char| !c.is_alphanumeric())
                .any(|tok| {
                    matches!(
                        tok,
                        "fr" | "fre" | "fra" | "vf" | "vff" | "vfq" | "vfi" | "french" | "francais" | "français"
                    )
                });
            if has_fr_token {
                90
            } else {
                75
            }
        } else {
            0
        }
    } else {
        0
    }
}

pub fn find_sibling_subtitles(video_path: &Path) -> Vec<SubtitleEntry> {
    let mut index = SubtitleDirIndex::default();
    index.find_for_video(video_path)
}
