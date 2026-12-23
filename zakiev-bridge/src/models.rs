use crate::security::{dpapi_protect_base64, dpapi_unprotect_base64, generate_random_pin_6, hash_pin_argon2, sha256_hex_bytes};
use directories::ProjectDirs;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};

pub const BRIDGE_VERSION: &str = env!("CARGO_PKG_VERSION");
/// Internal micro-patch revision for same-version hotfixes (0 = base release, 1+ = hotfix).
pub const BRIDGE_PATCH_REV: u32 = 0;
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
    #[serde(default = "default_port")]
    pub port: u16,
    /// Argon2id hash of the active PIN (used for authentication)
    #[serde(default)]
    pub pin_hash: String,
    /// DPAPI-encrypted copy of the PIN so the local desktop window can display it to the PC owner
    #[serde(default)]
    pub pin_dpapi: String,
    /// DPAPI-encrypted user-supplied custom TMDB API key (empty -> uses compile-time default key)
    #[serde(default)]
    pub tmdb_api_key_dpapi: String,
    #[serde(default)]
    pub watched_folders: Vec<String>,
    /// Preferred audio track language for the built-in PC player ("auto" | "fr_vff" | "fr_vfq" | "en" | "es" | "pt" | "de" | "it" | "ja" | "default")
    #[serde(default = "default_preferred_audio_lang")]
    pub preferred_audio_lang: String,
    /// Manual UI language override ("auto" | "fr" | "en" | "es" | "pt" | "de" | "it")
    #[serde(default = "default_ui_language")]
    pub ui_language: String,
    /// Automatically chain to the next episode when watching series in PC player
    #[serde(default = "default_true")]
    pub auto_play_next_episode: bool,
    /// Keep Zakiev Bridge running in the Windows System Tray when closing the window
    #[serde(default = "default_true")]
    pub minimize_to_tray: bool,
    /// Register Zakiev Bridge to launch minimized at Windows sign-in (HKCU Run)
    #[serde(default)]
    pub launch_at_startup: bool,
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

impl Default for ServerConfig {
    fn default() -> Self {
        let pin = generate_random_pin_6();
        let pin_hash = hash_pin_argon2(&pin).unwrap_or_default();
        let pin_dpapi = dpapi_protect_base64(&pin).unwrap_or_default();
        Self {
            server_name: default_server_name(),
            port: DEFAULT_PORT,
            pin_hash,
            pin_dpapi,
            tmdb_api_key_dpapi: String::new(),
            watched_folders: Vec::new(),
            preferred_audio_lang: default_preferred_audio_lang(),
            ui_language: default_ui_language(),
            auto_play_next_episode: true,
            minimize_to_tray: true,
            launch_at_startup: false,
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

    #[allow(dead_code)]
    pub fn set_pin(&mut self, raw_pin: &str) -> Result<(), String> {
        let clean = raw_pin.trim();
        if clean.len() < 4 || clean.len() > 32 {
            return Err(crate::i18n::pick6(
                "Le code PIN doit contenir entre 4 et 32 caractères.",
                "PIN must be between 4 and 32 characters.",
                "El código PIN debe tener entre 4 y 32 caracteres.",
                "O código PIN deve ter entre 4 e 32 caracteres.",
                "Der PIN-Code muss zwischen 4 und 32 Zeichen lang sein.",
                "Il codice PIN deve avere tra 4 e 32 caratteri.",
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

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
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
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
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

/// Per-batch directory subtitle index to avoid O(N²) directory scans when a folder contains many episodes.
#[derive(Default)]
pub struct SubtitleDirIndex {
    dirs: HashMap<PathBuf, Vec<IndexedSubFile>>,
}

impl SubtitleDirIndex {
    fn scan_parent_dir(parent: &Path) -> Vec<IndexedSubFile> {
        let mut dirs = vec![parent.to_path_buf()];
        for sub_name in SUBTITLE_SUBDIRS {
            let candidate = parent.join(sub_name);
            if let Ok(meta) = std::fs::symlink_metadata(&candidate) {
                if !crate::security::is_reparse_point_from_meta(&meta) && meta.is_dir() {
                    dirs.push(candidate);
                }
            }
        }

        let mut indexed = Vec::new();
        for dir in dirs {
            let Ok(entries) = std::fs::read_dir(&dir) else {
                continue;
            };
            for entry in entries.flatten().take(512) {
                let p = entry.path();
                // Check subtitle extension in memory BEFORE calling symlink_metadata!
                let Some(ext) = p.extension().map(|e| e.to_string_lossy().to_lowercase()) else {
                    continue;
                };
                if !is_subtitle_extension(&ext) {
                    continue;
                }
                let Ok(meta) = std::fs::symlink_metadata(&p) else {
                    continue;
                };
                if crate::security::is_reparse_point_from_meta(&meta)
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
        indexed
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

        let candidates = self
            .dirs
            .entry(parent.to_path_buf())
            .or_insert_with(|| Self::scan_parent_dir(parent));

        let mut found: Vec<(i32, &IndexedSubFile)> = Vec::new();
        for sub in candidates.iter() {
            let score = score_subtitle_stem(&sub.stem_lower, &video_stem);
            if score > 0 {
                found.push((score, sub));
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
            if rest.contains("fr") || rest.contains("vf") || rest.contains("fre") {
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
