use crate::models::{UpdateCheckResult, BRIDGE_VERSION, OFFICIAL_GITHUB_REPO};
use crate::security::{is_reparse_point_or_symlink, parse_sha256_sums, sha256_hex_file};
use futures_util::StreamExt;
use reqwest::redirect::Policy;
use reqwest::{Client, Url};
use serde_json::Value;
use std::fs;
use std::path::PathBuf;
use std::sync::OnceLock;
use std::time::Duration;
use tokio::io::AsyncWriteExt;

const MAX_API_BYTES: usize = 1024 * 1024;
const MAX_CHECKSUMS_BYTES: usize = 64 * 1024;
const MAX_EXE_BYTES: u64 = 100 * 1024 * 1024;

pub fn parse_semver(raw: &str) -> Option<(u32, u32, u32)> {
    let cleaned = raw
        .trim()
        .trim_start_matches(['v', 'V'])
        .split('-')
        .next()
        .unwrap_or("");
    if cleaned.is_empty() {
        return None;
    }
    let mut parts = cleaned.split('.');
    let major = parts.next()?.parse::<u32>().ok()?;
    let minor = parts.next().unwrap_or("0").parse::<u32>().ok()?;
    let patch = parts.next().unwrap_or("0").parse::<u32>().ok()?;
    Some((major, minor, patch))
}

pub fn is_newer(latest: &str, current: &str) -> bool {
    match (parse_semver(latest), parse_semver(current)) {
        (Some(l), Some(c)) => l > c,
        _ => false,
    }
}

pub fn is_allowed_github_url(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw.trim()) else {
        return false;
    };
    if url.scheme() != "https" {
        return false;
    }
    if !url.username().is_empty() || url.password().is_some() {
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
    matches!(
        host.to_ascii_lowercase().as_str(),
        "api.github.com"
            | "github.com"
            | "objects.githubusercontent.com"
            | "release-assets.githubusercontent.com"
    )
}

fn shared_github_client() -> Result<&'static Client, String> {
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
                .timeout(Duration::from_secs(60))
                .connect_timeout(Duration::from_secs(10))
                .redirect(policy)
                .user_agent(format!("ZakievBridge/{BRIDGE_VERSION}"))
                .build()
                .map_err(|_| "Impossible d'initialiser le client HTTPS.".to_string())
        })
        .as_ref()
        .map_err(Clone::clone)
}

async fn read_bounded_response(resp: reqwest::Response, max_bytes: usize) -> Result<Vec<u8>, String> {
    if let Some(len) = resp.content_length() {
        if len > max_bytes as u64 {
            return Err("Réponse GitHub trop volumineuse.".to_string());
        }
    }
    let mut out = Vec::with_capacity(
        resp.content_length()
            .map(|l| (l as usize).min(max_bytes))
            .unwrap_or(8 * 1024),
    );
    let mut stream = resp.bytes_stream();
    while let Some(chunk_res) = stream.next().await {
        let chunk = chunk_res.map_err(|_| "Lecture de la réponse GitHub impossible.".to_string())?;
        if out.len().saturating_add(chunk.len()) > max_bytes {
            return Err("Réponse GitHub trop volumineuse.".to_string());
        }
        out.extend_from_slice(&chunk);
    }
    Ok(out)
}

pub fn is_bridge_exe_asset(name: &str) -> bool {
    let low = name.trim().to_ascii_lowercase();
    if !low.ends_with(".exe") {
        return false;
    }
    let compact: String = low.chars().filter(|c| c.is_ascii_alphanumeric()).collect();
    compact.contains("zakievbridge")
}

fn normalize_asset_key(name: &str) -> String {
    name.trim()
        .to_ascii_lowercase()
        .chars()
        .map(|c| if matches!(c, ' ' | '_' | '-') { '.' } else { c })
        .collect()
}

pub fn lookup_asset_sha256(sums: &std::collections::HashMap<String, String>, asset_name: &str) -> Option<String> {
    let exact = asset_name.trim().to_ascii_lowercase();
    if let Some(h) = sums.get(&exact) {
        return Some(h.clone());
    }
    let norm_target = normalize_asset_key(asset_name);
    sums.iter()
        .find(|(k, _)| normalize_asset_key(k) == norm_target)
        .map(|(_, v)| v.clone())
}

pub async fn check_github_update() -> UpdateCheckResult {
    let Ok(client) = shared_github_client() else {
        return err_result("Erreur client HTTPS.");
    };

    let url = format!("https://api.github.com/repos/{OFFICIAL_GITHUB_REPO}/releases/latest");
    if !is_allowed_github_url(&url) {
        return err_result("Dépôt GitHub officiel invalide.");
    }

    let resp = match client
        .get(&url)
        .header("Accept", "application/vnd.github+json")
        .send()
        .await
    {
        Ok(r) => r,
        Err(_) => return err_result("Impossible de contacter GitHub pour vérifier les mises à jour."),
    };

    if resp.status().as_u16() == 404 {
        return UpdateCheckResult {
            current_version: BRIDGE_VERSION.to_string(),
            latest_version: None,
            has_update: false,
            asset_name: None,
            download_url: None,
            checksums_url: None,
            release_url: Some(format!("https://github.com/{OFFICIAL_GITHUB_REPO}/releases")),
            release_notes: None,
            error: None,
        };
    }

    if !resp.status().is_success() {
        return err_result(&format!("GitHub a répondu HTTP {}.", resp.status().as_u16()));
    }

    let bytes = match read_bounded_response(resp, MAX_API_BYTES).await {
        Ok(b) => b,
        Err(msg) => return err_result(&msg),
    };

    let Ok(json) = serde_json::from_slice::<Value>(&bytes) else {
        return err_result("Réponse JSON GitHub invalide.");
    };

    let tag = json
        .get("tag_name")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .trim()
        .to_string();

    let release_url = json
        .get("html_url")
        .and_then(|v| v.as_str())
        .filter(|u| is_allowed_github_url(u))
        .map(|s| s.to_string());

    let release_notes = json
        .get("body")
        .and_then(|v| v.as_str())
        .filter(|s| !s.trim().is_empty())
        .map(|s| s.to_string());

    let mut asset_name: Option<String> = None;
    let mut download_url: Option<String> = None;
    let mut checksums_url: Option<String> = None;

    if let Some(assets) = json.get("assets").and_then(|v| v.as_array()) {
        for asset in assets {
            let name = asset.get("name").and_then(|v| v.as_str()).unwrap_or("").trim();
            let dl = asset
                .get("browser_download_url")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim();
            if !is_allowed_github_url(dl) {
                continue;
            }
            let low = name.to_ascii_lowercase();
            if low == "sha256sums.txt" || low == "checksums.txt" {
                checksums_url = Some(dl.to_string());
            } else if is_bridge_exe_asset(name) {
                asset_name = Some(name.to_string());
                download_url = Some(dl.to_string());
            }
        }
    }

    let has_update = is_newer(&tag, BRIDGE_VERSION);
    UpdateCheckResult {
        current_version: BRIDGE_VERSION.to_string(),
        latest_version: if tag.is_empty() { None } else { Some(tag) },
        has_update,
        asset_name,
        download_url,
        checksums_url,
        release_url,
        release_notes,
        error: None,
    }
}

/// Native silent Windows self-update:
/// - Downloads SHA256SUMS.txt and the new Zakiev Bridge.exe over validated GitHub HTTPS
/// - Verifies cryptographic SHA-256 digest before touching the installed binary
/// - Atomically swaps the running executable -> .old and .new -> executable in-process
/// - Spawns the new binary directly with CREATE_NO_WINDOW (zero cmd.exe / zero PowerShell / zero .bat!)
pub async fn download_and_apply_update<F>(
    info: &UpdateCheckResult,
    mut on_progress: F,
) -> Result<(), String>
where
    F: FnMut(u8, &str),
{
    if !info.has_update {
        return Err("Zakiev Bridge est déjà à jour.".to_string());
    }
    let dl_url = info
        .download_url
        .as_deref()
        .filter(|u| is_allowed_github_url(u))
        .ok_or_else(|| "Lien de téléchargement Windows introuvable ou invalide.".to_string())?;
    let asset_name = info
        .asset_name
        .as_deref()
        .ok_or_else(|| "Nom de l'exécutable de mise à jour manquant.".to_string())?;
    let sums_url = info
        .checksums_url
        .as_deref()
        .filter(|u| is_allowed_github_url(u))
        .ok_or_else(|| "Fichier SHA256SUMS.txt absent de la release : mise à jour refusée.".to_string())?;

    let current_exe = std::env::current_exe()
        .map_err(|_| "Impossible de localiser Zakiev Bridge.exe.".to_string())?;
    if is_reparse_point_or_symlink(&current_exe) {
        return Err("Refus de mise à jour sur un lien symbolique.".to_string());
    }
    let exe_dir = current_exe
        .parent()
        .ok_or_else(|| "Répertoire de l'exécutable invalide.".to_string())?;
    let exe_name = current_exe
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("Zakiev Bridge.exe");

    let client = shared_github_client()?;

    on_progress(5, "Vérification des empreintes SHA-256...");
    let sums_resp = client
        .get(sums_url)
        .send()
        .await
        .map_err(|_| "Téléchargement de SHA256SUMS.txt impossible.".to_string())?;
    if !sums_resp.status().is_success() {
        return Err("SHA256SUMS.txt inaccessible sur GitHub.".to_string());
    }
    let sums_bytes = read_bounded_response(sums_resp, MAX_CHECKSUMS_BYTES)
        .await
        .map_err(|_| "SHA256SUMS.txt trop volumineux ou illisible.".to_string())?;
    let sums_text = String::from_utf8_lossy(&sums_bytes);
    let parsed_sums = parse_sha256_sums(&sums_text);
    let expected_hash = lookup_asset_sha256(&parsed_sums, asset_name)
        .ok_or_else(|| format!("Empreinte SHA-256 absente pour {asset_name}."))?;

    on_progress(10, "Téléchargement de la nouvelle version...");
    let resp = client
        .get(dl_url)
        .send()
        .await
        .map_err(|_| "Impossible de télécharger la mise à jour.".to_string())?;
    if !resp.status().is_success() {
        return Err(format!("Échec téléchargement (HTTP {}).", resp.status().as_u16()));
    }
    let total_len = resp.content_length().unwrap_or(0);
    if total_len > MAX_EXE_BYTES {
        return Err("Fichier de mise à jour trop volumineux.".to_string());
    }

    let new_path: PathBuf = exe_dir.join(format!("{exe_name}.{}.new", std::process::id()));
    let old_path: PathBuf = exe_dir.join(format!("{exe_name}.old"));

    let mut out_file = tokio::fs::File::create(&new_path)
        .await
        .map_err(|_| "Impossible d'écrire dans le dossier de Zakiev Bridge (vérifie les permissions).".to_string())?;

    let mut downloaded: u64 = 0;
    let mut last_pct: u8 = 10;
    let mut stream = resp.bytes_stream();
    while let Some(chunk_res) = stream.next().await {
        let chunk = match chunk_res {
            Ok(c) => c,
            Err(_) => {
                drop(out_file);
                let _ = tokio::fs::remove_file(&new_path).await;
                return Err("Connexion interrompue pendant le téléchargement.".to_string());
            }
        };
        downloaded = downloaded.saturating_add(chunk.len() as u64);
        if downloaded > MAX_EXE_BYTES {
            drop(out_file);
            let _ = tokio::fs::remove_file(&new_path).await;
            return Err("Taille maximale autorisée dépassée.".to_string());
        }
        if out_file.write_all(&chunk).await.is_err() {
            drop(out_file);
            let _ = tokio::fs::remove_file(&new_path).await;
            return Err("Erreur d'écriture disque pendant la mise à jour.".to_string());
        }
        if total_len > 0 {
            let pct = (10 + ((downloaded * 80) / total_len)).min(90) as u8;
            if pct >= last_pct + 2 {
                last_pct = pct;
                on_progress(pct, "Téléchargement de la nouvelle version...");
            }
        }
    }
    let _ = out_file.flush().await;
    drop(out_file);

    on_progress(92, "Vérification cryptographique SHA-256...");
    let hash_path = new_path.clone();
    let actual_hash = tokio::task::spawn_blocking(move || sha256_hex_file(&hash_path))
        .await
        .map_err(|_| "Erreur tâche de vérification SHA-256.".to_string())?
        .map_err(|e| {
            let _ = fs::remove_file(&new_path);
            e
        })?;
    if !actual_hash.eq_ignore_ascii_case(&expected_hash) {
        let _ = fs::remove_file(&new_path);
        return Err("Vérification SHA-256 échouée : binaire rejeté par sécurité.".to_string());
    }

    on_progress(96, "Application de la mise à jour et redémarrage...");
    if old_path.exists() && !is_reparse_point_or_symlink(&old_path) {
        let _ = fs::remove_file(&old_path);
    }

    // Windows allows renaming a running executable on the same NTFS volume!
    if let Err(e) = fs::rename(&current_exe, &old_path) {
        let _ = fs::remove_file(&new_path);
        return Err(format!("Impossible de préparer le remplacement de l'exécutable ({e})."));
    }
    if let Err(e) = fs::rename(&new_path, &current_exe) {
        // Rollback immediately!
        let _ = fs::rename(&old_path, &current_exe);
        let _ = fs::remove_file(&new_path);
        return Err(format!("Impossible d'installer la nouvelle version ({e})."));
    }

    // Spawn the newly replaced executable directly (NO cmd.exe, NO batch, CREATE_NO_WINDOW)
    let mut cmd = std::process::Command::new(&current_exe);
    cmd.arg("--cleanup-old");
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    if let Err(e) = cmd.spawn() {
        return Err(format!("Mise à jour installée, relance Zakiev Bridge manuellement ({e})."));
    }

    on_progress(100, "Redémarrage de Zakiev Bridge...");
    Ok(())
}

/// Silently removes leftover `*.exe.old` files after a self-update restart.
pub fn cleanup_old_binary_if_present() {
    let Ok(current_exe) = std::env::current_exe() else {
        return;
    };
    let Some(exe_dir) = current_exe.parent() else {
        return;
    };
    let mut candidates = Vec::new();
    if let Some(exe_name) = current_exe.file_name().and_then(|s| s.to_str()) {
        candidates.push(exe_dir.join(format!("{exe_name}.old")));
    }
    for legacy in ["Zakiev Bridge.exe.old", "Zakiev.Bridge.exe.old", "ZakievBridge.exe.old"] {
        let p = exe_dir.join(legacy);
        if !candidates.contains(&p) {
            candidates.push(p);
        }
    }
    let existing: Vec<PathBuf> = candidates
        .into_iter()
        .filter(|p| p.exists() && !is_reparse_point_or_symlink(p))
        .collect();
    if existing.is_empty() {
        return;
    }
    std::thread::spawn(move || {
        for old_path in existing {
            for _ in 0..8 {
                if fs::remove_file(&old_path).is_ok() {
                    break;
                }
                std::thread::sleep(Duration::from_millis(300));
            }
        }
    });
}

fn err_result(msg: &str) -> UpdateCheckResult {
    UpdateCheckResult {
        current_version: BRIDGE_VERSION.to_string(),
        latest_version: None,
        has_update: false,
        asset_name: None,
        download_url: None,
        checksums_url: None,
        release_url: Some(format!("https://github.com/{OFFICIAL_GITHUB_REPO}/releases")),
        release_notes: None,
        error: Some(msg.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn semver_ordering() {
        assert!(is_newer("v1.3.1", "1.3.0"));
        assert!(is_newer("2.0.0", "1.9.9"));
        assert!(!is_newer("v1.3.0", "1.3.0"));
        assert!(!is_newer("v1.2.9", "1.3.0"));
    }

    #[test]
    fn github_url_allowlist() {
        assert!(is_allowed_github_url(
            "https://github.com/exandersfr/zakiev-player/releases/download/v1.4.0/Zakiev.Bridge.exe"
        ));
        assert!(is_allowed_github_url(
            "https://objects.githubusercontent.com/github-production-release-asset/123"
        ));
        assert!(!is_allowed_github_url("http://github.com/exandersfr/zakiev-player"));
        assert!(!is_allowed_github_url("https://evil.com/ZakievBridge.exe"));
        assert!(!is_allowed_github_url("javascript:alert(1)"));
    }

    #[test]
    fn matches_spaced_and_dotted_bridge_exe_assets_and_checksums() {
        assert!(is_bridge_exe_asset("Zakiev Bridge.exe"));
        assert!(is_bridge_exe_asset("Zakiev.Bridge.exe"));
        assert!(is_bridge_exe_asset("ZakievBridge-v1.3.0-windows-x64.exe"));
        assert!(!is_bridge_exe_asset("OtherApp.exe"));
        assert!(!is_bridge_exe_asset("Zakiev Bridge.zip"));

        let sums = parse_sha256_sums(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef  Zakiev Bridge.exe\n",
        );
        // GitHub renames spaces to dots on upload -> lookup must still match cleanly!
        assert_eq!(
            lookup_asset_sha256(&sums, "Zakiev.Bridge.exe").as_deref(),
            Some("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
        );
        assert_eq!(
            lookup_asset_sha256(&sums, "Zakiev Bridge.exe").as_deref(),
            Some("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
        );
    }
}
