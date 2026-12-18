use crate::security::{dpapi_protect_base64, dpapi_unprotect_base64, generate_random_pin_6, hash_pin_argon2, sha256_hex_bytes};
use directories::ProjectDirs;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};

pub const BRIDGE_VERSION: &str = env!("CARGO_PKG_VERSION");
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
}

fn default_server_name() -> String {
    "Zakiev Bridge".to_string()
}

fn default_port() -> u16 {
    DEFAULT_PORT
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

    pub fn set_pin(&mut self, raw_pin: &str) -> Result<(), String> {
        let clean = raw_pin.trim();
        if clean.len() < 4 || clean.len() > 32 {
            return Err("Le code PIN doit contenir entre 4 et 32 caractères.".to_string());
        }
        self.pin_hash = hash_pin_argon2(clean)?;
        self.pin_dpapi = dpapi_protect_base64(clean)?;
        Ok(())
    }

    pub fn display_pin_for_local_ui(&self) -> String {
        dpapi_unprotect_base64(&self.pin_dpapi).unwrap_or_default()
    }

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
    pub is_available: bool,
    pub drive_label: Option<String>,
    pub subtitle_count: usize,
    pub tmdb: Option<TmdbMetadata>,
    pub progress: Option<ProgressRecord>,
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
        return Some(format!("Disque {letter}:"));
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

pub fn find_sibling_subtitles(video_path: &Path) -> Vec<SubtitleEntry> {
    let Some(parent) = video_path.parent() else {
        return Vec::new();
    };
    let Some(video_stem) = video_path
        .file_stem()
        .map(|s| s.to_string_lossy().to_lowercase())
    else {
        return Vec::new();
    };

    let mut dirs = vec![parent.to_path_buf()];
    for sub_name in ["Subs", "subs", "Subtitles", "subtitles"] {
        let candidate = parent.join(sub_name);
        if candidate.is_dir() && !crate::security::is_reparse_point_or_symlink(&candidate) {
            dirs.push(candidate);
        }
    }

    let mut found: Vec<(i32, PathBuf, String, String)> = Vec::new();
    for dir in dirs {
        let Ok(entries) = std::fs::read_dir(&dir) else {
            continue;
        };
        for entry in entries.flatten().take(256) {
            let p = entry.path();
            if crate::security::is_reparse_point_or_symlink(&p) {
                continue;
            }
            let Ok(meta) = std::fs::symlink_metadata(&p) else {
                continue;
            };
            if !meta.is_file() || meta.len() > 5 * 1024 * 1024 {
                continue;
            }
            let Some(ext) = p.extension().map(|e| e.to_string_lossy().to_lowercase()) else {
                continue;
            };
            if !is_subtitle_extension(&ext) {
                continue;
            }
            let Some(stem) = p.file_stem().map(|s| s.to_string_lossy().to_lowercase()) else {
                continue;
            };
            let score = if stem == video_stem {
                100
            } else if let Some(rest) = stem.strip_prefix(&video_stem) {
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
            };
            if score > 0 {
                let name = p
                    .file_name()
                    .map(|s| s.to_string_lossy().to_string())
                    .unwrap_or_default();
                found.push((score, p, name, ext));
            }
        }
    }

    found.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.2.cmp(&b.2)));
    found
        .into_iter()
        .take(16)
        .enumerate()
        .map(|(index, (_, p, name, extension))| SubtitleEntry {
            index,
            name,
            path: p.to_string_lossy().to_string(),
            extension,
        })
        .collect()
}
