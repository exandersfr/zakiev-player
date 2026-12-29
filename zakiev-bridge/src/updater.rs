use crate::models::{UpdateCheckResult, BRIDGE_PATCH_REV, BRIDGE_VERSION, OFFICIAL_GITHUB_REPO};
use crate::security::{
    is_reparse_point_or_symlink, parse_sha256_sums, sha256_hex_file, validate_ancestors_safe,
};
use futures_util::StreamExt;
use rand::Rng;
use reqwest::redirect::Policy;
use reqwest::{Client, Url};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::fs;
use std::path::PathBuf;
use std::sync::OnceLock;
use std::time::Duration;
use tokio::io::AsyncWriteExt;

const MAX_API_BYTES: usize = 1024 * 1024;
const MAX_CHECKSUMS_BYTES: usize = 64 * 1024;
const MAX_PATCH_MANIFEST_BYTES: usize = 16 * 1024;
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

/// Parses an optional micro-patch suffix such as `v2.3.1-2`, `v2.3.1-p2`, or `v2.3.1-patch2`.
pub fn parse_patch_suffix(raw: &str) -> u32 {
    let Some((_, suffix)) = raw.trim().split_once('-') else {
        return 0;
    };
    let s = suffix.trim().to_ascii_lowercase();
    let digits = s
        .strip_prefix("patch")
        .or_else(|| s.strip_prefix('p'))
        .unwrap_or(&s)
        .trim_start_matches(['.', '-', '_']);
    digits.parse::<u32>().unwrap_or(0)
}

pub fn should_apply_micro_patch(
    remote_patch: u32,
    local_patch: u32,
    remote_sha256: Option<&str>,
    current_exe_sha256: Option<&str>,
) -> bool {
    if remote_patch <= local_patch {
        return false;
    }
    if let (Some(rem), Some(cur)) = (remote_sha256, current_exe_sha256) {
        let r = rem.trim();
        let c = cur.trim();
        if r.len() == 64 && c.len() == 64 && r.eq_ignore_ascii_case(c) {
            return false;
        }
    }
    true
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
    let host_low = host.to_ascii_lowercase();
    let repo_low = OFFICIAL_GITHUB_REPO.to_ascii_lowercase();
    let path_low = url.path().to_ascii_lowercase();
    if path_low.split('/').any(|seg| seg == "..") {
        return false;
    }
    match host_low.as_str() {
        "api.github.com" => path_low.starts_with(&format!("/repos/{repo_low}/")),
        "github.com" => path_low.starts_with(&format!("/{repo_low}/")),
        "objects.githubusercontent.com" | "release-assets.githubusercontent.com" => true,
        _ => false,
    }
}

/// Strictly validates a GitHub Release asset download URL against the exact official repo prefix (`SEC-03`).
pub fn is_allowed_official_release_download_url(raw: &str) -> bool {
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
    if !host.eq_ignore_ascii_case("github.com") {
        return false;
    }
    let path_low = url.path().to_ascii_lowercase();
    if path_low.split('/').any(|seg| seg == "..") {
        return false;
    }
    let expected_prefix = format!("/{}/releases/download/", OFFICIAL_GITHUB_REPO.to_ascii_lowercase());
    path_low.starts_with(&expected_prefix) && path_low.len() > expected_prefix.len()
}

pub fn is_allowed_official_release_page_url(raw: &str) -> bool {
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
    if !host.eq_ignore_ascii_case("github.com") {
        return false;
    }
    let path_low = url.path().to_ascii_lowercase();
    let expected_prefix = format!("/{}/releases", OFFICIAL_GITHUB_REPO.to_ascii_lowercase());
    path_low == expected_prefix || path_low.starts_with(&format!("{expected_prefix}/"))
}

fn build_github_client(timeout_secs: u64) -> Result<Client, String> {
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
        if !is_allowed_github_url(attempt.url().as_str()) {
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
        .timeout(Duration::from_secs(timeout_secs))
        .connect_timeout(Duration::from_secs(10))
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
}

fn shared_github_client() -> Result<&'static Client, String> {
    static CLIENT: OnceLock<Result<Client, String>> = OnceLock::new();
    CLIENT
        .get_or_init(|| build_github_client(30))
        .as_ref()
        .map_err(Clone::clone)
}

fn shared_github_download_client() -> Result<&'static Client, String> {
    static CLIENT: OnceLock<Result<Client, String>> = OnceLock::new();
    CLIENT
        .get_or_init(|| build_github_client(300))
        .as_ref()
        .map_err(Clone::clone)
}

async fn read_bounded_response(resp: reqwest::Response, max_bytes: usize) -> Result<Vec<u8>, String> {
    let too_large = || {
        crate::i18n::pick6(
            "Réponse GitHub trop volumineuse.",
            "GitHub response too large.",
            "Respuesta de GitHub demasiado grande.",
            "Resposta do GitHub muito grande.",
            "GitHub-Antwort zu groß.",
            "Risposta GitHub troppo grande.",
        )
        .to_string()
    };
    if let Some(len) = resp.content_length() {
        if len > max_bytes as u64 {
            return Err(too_large());
        }
    }
    let mut out = Vec::with_capacity(
        resp.content_length()
            .map(|l| (l as usize).min(max_bytes))
            .unwrap_or(8 * 1024),
    );
    let mut stream = resp.bytes_stream();
    while let Some(chunk_res) = stream.next().await {
        let chunk = chunk_res.map_err(|_| {
            crate::i18n::pick6(
                "Lecture de la réponse GitHub impossible.",
                "Failed to read GitHub response.",
                "No se pudo leer la respuesta de GitHub.",
                "Falha ao ler a resposta do GitHub.",
                "GitHub-Antwort konnte nicht gelesen werden.",
                "Impossibile leggere la risposta di GitHub.",
            )
            .to_string()
        })?;
        if out.len().saturating_add(chunk.len()) > max_bytes {
            return Err(too_large());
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
        return err_result(crate::i18n::pick6(
            "Erreur client HTTPS.",
            "HTTPS client error.",
            "Error del cliente HTTPS.",
            "Erro no cliente HTTPS.",
            "HTTPS-Clientfehler.",
            "Errore del client HTTPS.",
        ));
    };

    let url = format!("https://api.github.com/repos/{OFFICIAL_GITHUB_REPO}/releases/latest");
    if !is_allowed_github_url(&url) {
        return err_result(crate::i18n::pick6(
            "Dépôt GitHub officiel invalide.",
            "Invalid official GitHub repository.",
            "Repositorio oficial de GitHub no válido.",
            "Repositório oficial do GitHub inválido.",
            "Ungültiges offizielles GitHub-Repository.",
            "Repository GitHub ufficiale non valido.",
        ));
    }

    let resp = match client
        .get(&url)
        .header("Accept", "application/vnd.github+json")
        .send()
        .await
    {
        Ok(r) => r,
        Err(_) => {
            return err_result(crate::i18n::pick6(
                "Impossible de contacter GitHub pour vérifier les mises à jour.",
                "Unable to contact GitHub to check for updates.",
                "No se pudo contactar con GitHub para buscar actualizaciones.",
                "Não foi possível contatar o GitHub para verificar atualizações.",
                "GitHub konnte zur Update-Prüfung nicht erreicht werden.",
                "Impossibile contattare GitHub per verificare gli aggiornamenti.",
            ))
        }
    };

    if resp.status().as_u16() == 404 {
        return UpdateCheckResult {
            current_version: BRIDGE_VERSION.to_string(),
            latest_version: None,
            has_update: false,
            is_micro_patch: false,
            latest_patch_rev: None,
            asset_name: None,
            download_url: None,
            checksums_url: None,
            release_url: Some(format!("https://github.com/{OFFICIAL_GITHUB_REPO}/releases")),
            release_notes: None,
            error: None,
        };
    }

    if !resp.status().is_success() {
        let code = resp.status().as_u16();
        let msg = crate::i18n::pick6(
            "GitHub a répondu HTTP {code}.",
            "GitHub returned HTTP {code}.",
            "GitHub devolvió HTTP {code}.",
            "GitHub retornou HTTP {code}.",
            "GitHub meldete HTTP {code}.",
            "GitHub ha restituito HTTP {code}.",
        )
        .replace("{code}", &code.to_string());
        return err_result(&msg);
    }

    let bytes = match read_bounded_response(resp, MAX_API_BYTES).await {
        Ok(b) => b,
        Err(msg) => return err_result(&msg),
    };

    let Ok(json) = serde_json::from_slice::<Value>(&bytes) else {
        return err_result(crate::i18n::pick6(
            "Réponse JSON GitHub invalide.",
            "Invalid GitHub JSON response.",
            "Respuesta JSON de GitHub no válida.",
            "Resposta JSON do GitHub inválida.",
            "Ungültige GitHub-JSON-Antwort.",
            "Risposta JSON di GitHub non valida.",
        ));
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
        .filter(|u| is_allowed_official_release_page_url(u))
        .map(|s| s.to_string());

    let mut release_notes = json
        .get("body")
        .and_then(|v| v.as_str())
        .filter(|s| !s.trim().is_empty())
        .map(|s| s.to_string());

    let mut asset_name: Option<String> = None;
    let mut download_url: Option<String> = None;
    let mut checksums_url: Option<String> = None;
    let mut patch_manifest_url: Option<String> = None;

    if let Some(assets) = json.get("assets").and_then(|v| v.as_array()) {
        for asset in assets {
            let name = asset.get("name").and_then(|v| v.as_str()).unwrap_or("").trim();
            let dl = asset
                .get("browser_download_url")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim();
            if !is_allowed_official_release_download_url(dl) {
                continue;
            }
            let low = name.to_ascii_lowercase();
            if low == "sha256sums.txt" || low == "checksums.txt" {
                checksums_url = Some(dl.to_string());
            } else if low == "bridge-patch.json" {
                patch_manifest_url = Some(dl.to_string());
            } else if is_bridge_exe_asset(name) {
                asset_name = Some(name.to_string());
                download_url = Some(dl.to_string());
            }
        }
    }

    let mut has_update = is_newer(&tag, BRIDGE_VERSION);
    let mut is_micro_patch = false;
    let mut latest_patch_rev: Option<u32> = None;

    // Same visible version (e.g. v2.4.0 == 2.4.0): check for a zero-version-bump micro-patch
    // Always verify SHA-256 against SHA256SUMS.txt + running exe to guarantee anti-loop (`SEC-10`).
    if !has_update
        && parse_semver(&tag).is_some()
        && parse_semver(&tag) == parse_semver(BRIDGE_VERSION)
        && download_url.is_some()
        && checksums_url.is_some()
    {
        let fetch_sums_sha = || async {
            let sums_u = checksums_url.as_deref()?;
            let a_name = asset_name.as_deref()?;
            let s_resp = client.get(sums_u).send().await.ok()?;
            if !s_resp.status().is_success() {
                return None;
            }
            let s_bytes = read_bounded_response(s_resp, MAX_CHECKSUMS_BYTES).await.ok()?;
            let sums = parse_sha256_sums(&String::from_utf8_lossy(&s_bytes));
            lookup_asset_sha256(&sums, a_name)
        };

        if let Some(manifest_url) = patch_manifest_url.as_deref() {
            if let Ok(m_resp) = client.get(manifest_url).send().await {
                if m_resp.status().is_success() {
                    if let Ok(m_bytes) = read_bounded_response(m_resp, MAX_PATCH_MANIFEST_BYTES).await {
                        if let Ok(m_json) = serde_json::from_slice::<Value>(&m_bytes) {
                            let m_ver = m_json.get("version").and_then(|v| v.as_str()).unwrap_or(&tag);
                            let remote_patch = m_json
                                .get("patch")
                                .and_then(|v| v.as_u64())
                                .and_then(|n| u32::try_from(n).ok())
                                .unwrap_or(0);
                            if parse_semver(m_ver) == parse_semver(BRIDGE_VERSION)
                                && remote_patch > BRIDGE_PATCH_REV
                            {
                                let manifest_sha = m_json
                                    .get("sha256")
                                    .and_then(|v| v.as_str())
                                    .map(|s| s.trim().to_string())
                                    .filter(|s| s.len() == 64);
                                let sums_sha = fetch_sums_sha().await;
                                let effective_remote_sha = sums_sha.or(manifest_sha);
                                let current_sha = tokio::task::spawn_blocking(|| {
                                    std::env::current_exe().ok().and_then(|p| sha256_hex_file(&p).ok())
                                })
                                .await
                                .ok()
                                .flatten();

                                if should_apply_micro_patch(
                                    remote_patch,
                                    BRIDGE_PATCH_REV,
                                    effective_remote_sha.as_deref(),
                                    current_sha.as_deref(),
                                ) {
                                    has_update = true;
                                    is_micro_patch = true;
                                    latest_patch_rev = Some(remote_patch);
                                    if let Some(notes) = m_json
                                        .get("notes")
                                        .and_then(|v| v.as_str())
                                        .filter(|s| !s.trim().is_empty())
                                    {
                                        release_notes = Some(notes.trim().to_string());
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            let suffix_patch = parse_patch_suffix(&tag);
            if suffix_patch > BRIDGE_PATCH_REV {
                let sums_sha = fetch_sums_sha().await;
                let current_sha = tokio::task::spawn_blocking(|| {
                    std::env::current_exe().ok().and_then(|p| sha256_hex_file(&p).ok())
                })
                .await
                .ok()
                .flatten();
                if should_apply_micro_patch(
                    suffix_patch,
                    BRIDGE_PATCH_REV,
                    sums_sha.as_deref(),
                    current_sha.as_deref(),
                ) {
                    has_update = true;
                    is_micro_patch = true;
                    latest_patch_rev = Some(suffix_patch);
                }
            }
        }
    }

    UpdateCheckResult {
        current_version: BRIDGE_VERSION.to_string(),
        latest_version: if tag.is_empty() { None } else { Some(tag) },
        has_update,
        is_micro_patch,
        latest_patch_rev,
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
    start_minimized: bool,
    mut on_progress: F,
) -> Result<(), String>
where
    F: FnMut(u8, &str),
{
    if !info.has_update {
        return Err(crate::i18n::pick6(
            "Zakiev Bridge est déjà à jour.",
            "Zakiev Bridge is already up to date.",
            "Zakiev Bridge ya está actualizado.",
            "Zakiev Bridge já está atualizado.",
            "Zakiev Bridge ist bereits aktuell.",
            "Zakiev Bridge è già aggiornato.",
        )
        .to_string());
    }
    let dl_url = info
        .download_url
        .as_deref()
        .filter(|u| is_allowed_official_release_download_url(u))
        .ok_or_else(|| {
            crate::i18n::pick6(
                "Lien de téléchargement Windows introuvable ou invalide.",
                "Windows download link missing or invalid.",
                "Enlace de descarga de Windows ausente o no válido.",
                "Link de download do Windows ausente ou inválido.",
                "Windows-Downloadlink fehlt oder ist ungültig.",
                "Link di download Windows mancante o non valido.",
            )
            .to_string()
        })?;
    let asset_name = info
        .asset_name
        .as_deref()
        .ok_or_else(|| {
            crate::i18n::pick6(
                "Nom de l'exécutable de mise à jour manquant.",
                "Update executable name is missing.",
                "Falta el nombre del ejecutable de actualización.",
                "Falta o nome do executável de atualização.",
                "Name der Update-Datei fehlt.",
                "Nome dell'eseguibile di aggiornamento mancante.",
            )
            .to_string()
        })?;
    let sums_url = info
        .checksums_url
        .as_deref()
        .filter(|u| is_allowed_official_release_download_url(u))
        .ok_or_else(|| {
            crate::i18n::pick6(
                "Fichier SHA256SUMS.txt absent de la release : mise à jour refusée.",
                "SHA256SUMS.txt missing from release: update rejected.",
                "Falta SHA256SUMS.txt en la versión: actualización rechazada.",
                "SHA256SUMS.txt ausente na versão: atualização recusada.",
                "SHA256SUMS.txt fehlt im Release: Update abgelehnt.",
                "SHA256SUMS.txt assente nella release: aggiornamento rifiutato.",
            )
            .to_string()
        })?;

    let current_exe = std::env::current_exe().map_err(|_| {
        crate::i18n::pick6(
            "Impossible de localiser Zakiev Bridge.exe.",
            "Unable to locate Zakiev Bridge.exe.",
            "No se pudo localizar Zakiev Bridge.exe.",
            "Não foi possível localizar Zakiev Bridge.exe.",
            "Zakiev Bridge.exe konnte nicht gefunden werden.",
            "Impossibile trovare Zakiev Bridge.exe.",
        )
        .to_string()
    })?;
    if is_reparse_point_or_symlink(&current_exe) || validate_ancestors_safe(&current_exe, None).is_err() {
        return Err(crate::i18n::pick6(
            "Refus de mise à jour sur un lien symbolique.",
            "Refusing to update a symbolic link.",
            "Actualización rechazada en un enlace simbólico.",
            "Atualização recusada em um link simbólico.",
            "Update auf einem symbolischen Link abgelehnt.",
            "Aggiornamento rifiutato su un collegamento simbolico.",
        )
        .to_string());
    }
    let exe_dir = current_exe.parent().ok_or_else(|| {
        crate::i18n::pick6(
            "Répertoire de l'exécutable invalide.",
            "Invalid executable directory.",
            "Directorio del ejecutable no válido.",
            "Diretório do executável inválido.",
            "Ungültiges Ausführungsverzeichnis.",
            "Directory dell'eseguibile non valida.",
        )
        .to_string()
    })?;
    let exe_name = current_exe
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("Zakiev Bridge.exe");

    let api_client = shared_github_client()?;
    let dl_client = shared_github_download_client()?;

    on_progress(
        5,
        crate::i18n::pick6(
            "Vérification des empreintes SHA-256...",
            "Checking SHA-256 checksums...",
            "Verificando sumas SHA-256...",
            "Verificando somas SHA-256...",
            "SHA-256-Prüfsummen werden geprüft...",
            "Verifica checksum SHA-256...",
        ),
    );
    let sums_resp = api_client.get(sums_url).send().await.map_err(|_| {
        crate::i18n::pick6(
            "Téléchargement de SHA256SUMS.txt impossible.",
            "Failed to download SHA256SUMS.txt.",
            "No se pudo descargar SHA256SUMS.txt.",
            "Falha ao baixar SHA256SUMS.txt.",
            "SHA256SUMS.txt konnte nicht heruntergeladen werden.",
            "Impossibile scaricare SHA256SUMS.txt.",
        )
        .to_string()
    })?;
    if !sums_resp.status().is_success() {
        return Err(crate::i18n::pick6(
            "SHA256SUMS.txt inaccessible sur GitHub.",
            "SHA256SUMS.txt unavailable on GitHub.",
            "SHA256SUMS.txt no disponible en GitHub.",
            "SHA256SUMS.txt indisponível no GitHub.",
            "SHA256SUMS.txt auf GitHub nicht verfügbar.",
            "SHA256SUMS.txt non disponibile su GitHub.",
        )
        .to_string());
    }
    let sums_bytes = read_bounded_response(sums_resp, MAX_CHECKSUMS_BYTES)
        .await
        .map_err(|_| {
            crate::i18n::pick6(
                "SHA256SUMS.txt trop volumineux ou illisible.",
                "SHA256SUMS.txt too large or unreadable.",
                "SHA256SUMS.txt demasiado grande o ilegible.",
                "SHA256SUMS.txt muito grande ou ilegível.",
                "SHA256SUMS.txt zu groß oder unlesbar.",
                "SHA256SUMS.txt troppo grande o illeggibile.",
            )
            .to_string()
        })?;
    let sums_text = String::from_utf8_lossy(&sums_bytes);
    let parsed_sums = parse_sha256_sums(&sums_text);
    let expected_hash = lookup_asset_sha256(&parsed_sums, asset_name).ok_or_else(|| {
        crate::i18n::pick6(
            "Empreinte SHA-256 absente pour {name}.",
            "Missing SHA-256 checksum for {name}.",
            "Falta suma SHA-256 para {name}.",
            "Soma SHA-256 ausente para {name}.",
            "SHA-256-Prüfsumme fehlt für {name}.",
            "Checksum SHA-256 mancante per {name}.",
        )
        .replace("{name}", asset_name)
    })?;

    on_progress(
        10,
        crate::i18n::pick6(
            "Téléchargement de la nouvelle version...",
            "Downloading new version...",
            "Descargando nueva versión...",
            "Baixando nova versão...",
            "Neue Version wird heruntergeladen...",
            "Download nuova versione...",
        ),
    );
    let resp = dl_client.get(dl_url).send().await.map_err(|_| {
        crate::i18n::pick6(
            "Impossible de télécharger la mise à jour.",
            "Failed to download update.",
            "No se pudo descargar la actualización.",
            "Falha ao baixar a atualização.",
            "Update konnte nicht heruntergeladen werden.",
            "Impossibile scaricare l'aggiornamento.",
        )
        .to_string()
    })?;
    if !resp.status().is_success() {
        let code = resp.status().as_u16();
        return Err(crate::i18n::pick6(
            "Échec téléchargement (HTTP {code}).",
            "Download failed (HTTP {code}).",
            "Error de descarga (HTTP {code}).",
            "Falha no download (HTTP {code}).",
            "Download fehlgeschlagen (HTTP {code}).",
            "Download non riuscito (HTTP {code}).",
        )
        .replace("{code}", &code.to_string()));
    }
    let total_len = resp.content_length().unwrap_or(0);
    if total_len > MAX_EXE_BYTES {
        return Err(crate::i18n::pick6(
            "Fichier de mise à jour trop volumineux.",
            "Update file too large.",
            "Archivo de actualización demasiado grande.",
            "Arquivo de atualização muito grande.",
            "Update-Datei zu groß.",
            "File di aggiornamento troppo grande.",
        )
        .to_string());
    }

    let rand_suffix: u64 = rand::rngs::OsRng.gen();
    let new_path: PathBuf =
        exe_dir.join(format!("{exe_name}.{}.{rand_suffix:016x}.new", std::process::id()));
    let old_path: PathBuf = exe_dir.join(format!("{exe_name}.old"));

    // Exclusive create_new without write sharing (`SEC-07`) + streaming SHA-256 digest
    let std_out = {
        let mut opts = fs::OpenOptions::new();
        opts.write(true).create_new(true);
        #[cfg(windows)]
        {
            use std::os::windows::fs::OpenOptionsExt;
            const FILE_SHARE_READ: u32 = 0x0000_0001;
            opts.share_mode(FILE_SHARE_READ);
        }
        opts.open(&new_path).map_err(|_| {
            crate::i18n::pick6(
                "Impossible d'écrire dans le dossier de Zakiev Bridge (vérifie les permissions).",
                "Unable to write to Zakiev Bridge folder (check permissions).",
                "No se puede escribir en la carpeta de Zakiev Bridge (verifica permisos).",
                "Não foi possível gravar na pasta do Zakiev Bridge (verifique permissões).",
                "Schreiben in den Zakiev Bridge-Ordner nicht möglich (Berechtigungen prüfen).",
                "Impossibile scrivere nella cartella di Zakiev Bridge (controlla i permessi).",
            )
            .to_string()
        })?
    };
    let mut out_file = tokio::fs::File::from_std(std_out);

    let mut downloaded: u64 = 0;
    let mut last_pct: u8 = 10;
    let mut hasher = Sha256::new();
    let mut stream = resp.bytes_stream();
    while let Some(chunk_res) = stream.next().await {
        let chunk = match chunk_res {
            Ok(c) => c,
            Err(_) => {
                drop(out_file);
                let _ = tokio::fs::remove_file(&new_path).await;
                return Err(crate::i18n::pick6(
                    "Connexion interrompue pendant le téléchargement.",
                    "Connection interrupted during download.",
                    "Conexión interrumpida durante la descarga.",
                    "Conexão interrompida durante o download.",
                    "Verbindung während des Downloads unterbrochen.",
                    "Connessione interrotta durante il download.",
                )
                .to_string());
            }
        };
        downloaded = downloaded.saturating_add(chunk.len() as u64);
        if downloaded > MAX_EXE_BYTES {
            drop(out_file);
            let _ = tokio::fs::remove_file(&new_path).await;
            return Err(crate::i18n::pick6(
                "Taille maximale autorisée dépassée.",
                "Maximum allowed file size exceeded.",
                "Se superó el tamaño máximo permitido.",
                "Tamanho máximo permitido excedido.",
                "Maximal zulässige Dateigröße überschritten.",
                "Dimensione massima consentita superata.",
            )
            .to_string());
        }
        if out_file.write_all(&chunk).await.is_err() {
            drop(out_file);
            let _ = tokio::fs::remove_file(&new_path).await;
            return Err(crate::i18n::pick6(
                "Erreur d'écriture disque pendant la mise à jour.",
                "Disk write error during update.",
                "Error de escritura en disco durante la actualización.",
                "Erro de gravação em disco durante a atualização.",
                "Festplattenschreibfehler während des Updates.",
                "Errore di scrittura su disco durante l'aggiornamento.",
            )
            .to_string());
        }
        hasher.update(&chunk);
        if total_len > 0 {
            let pct = (10 + ((downloaded * 80) / total_len)).min(90) as u8;
            if pct >= last_pct + 2 {
                last_pct = pct;
                on_progress(
                    pct,
                    crate::i18n::pick6(
                        "Téléchargement de la nouvelle version...",
                        "Downloading new version...",
                        "Descargando nueva versión...",
                        "Baixando nova versão...",
                        "Neue Version wird heruntergeladen...",
                        "Download nuova versione...",
                    ),
                );
            }
        }
    }
    if out_file.flush().await.is_err() || out_file.sync_all().await.is_err() {
        drop(out_file);
        let _ = fs::remove_file(&new_path);
        return Err(crate::i18n::pick6(
            "Erreur d'écriture disque pendant la finalisation de la mise à jour.",
            "Disk flush error while finalizing update.",
            "Error de escritura en disco al finalizar la actualización.",
            "Erro de gravação em disco ao finalizar a atualização.",
            "Festplattenfehler beim Abschließen des Updates.",
            "Errore di scrittura su disco durante il completamento dell'aggiornamento.",
        )
        .to_string());
    }

    on_progress(
        92,
        crate::i18n::pick6(
            "Vérification cryptographique SHA-256...",
            "Verifying SHA-256 checksum...",
            "Verificando firma SHA-256...",
            "Verificando soma SHA-256...",
            "SHA-256-Prüfsumme wird überprüft...",
            "Verifica crittografica SHA-256...",
        ),
    );
    let stream_hash: String = hasher
        .finalize()
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    if !stream_hash.eq_ignore_ascii_case(&expected_hash) {
        drop(out_file);
        let _ = fs::remove_file(&new_path);
        return Err(crate::i18n::pick6(
            "Vérification SHA-256 échouée : binaire rejeté par sécurité.",
            "SHA-256 verification failed: binary rejected for security.",
            "Verificación SHA-256 fallida: binario rechazado por seguridad.",
            "Verificação SHA-256 falhou: binário rejeitado por segurança.",
            "SHA-256-Prüfung fehlgeschlagen: Datei aus Sicherheitsgründen abgelehnt.",
            "Verifica SHA-256 fallita: binario rifiutato per sicurezza.",
        )
        .to_string());
    }
    // Keep handle locked (no write share) until hash passes, then close immediately before atomic swap
    drop(out_file);
    if is_reparse_point_or_symlink(&new_path) {
        let _ = fs::remove_file(&new_path);
        return Err("Update temp file became a symlink.".to_string());
    }

    on_progress(
        96,
        crate::i18n::pick6(
            "Application de la mise à jour et redémarrage...",
            "Applying update and restarting...",
            "Aplicando actualización y reiniciando...",
            "Aplicando atualização e reiniciando...",
            "Update wird angewendet und neu gestartet...",
            "Applicazione aggiornamento e riavvio...",
        ),
    );
    if old_path.exists() && !is_reparse_point_or_symlink(&old_path) {
        let _ = fs::remove_file(&old_path);
    }

    // Windows allows renaming a running executable on the same NTFS volume!
    if let Err(e) = fs::rename(&current_exe, &old_path) {
        let _ = fs::remove_file(&new_path);
        return Err(crate::i18n::pick6(
            "Impossible de préparer le remplacement de l'exécutable ({err}).",
            "Unable to prepare executable replacement ({err}).",
            "No se pudo preparar el reemplazo del ejecutable ({err}).",
            "Não foi possível preparar a substituição do executável ({err}).",
            "Ersetzen der ausführbaren Datei konnte nicht vorbereitet werden ({err}).",
            "Impossibile preparare la sostituzione dell'eseguibile ({err}).",
        )
        .replace("{err}", &e.to_string()));
    }
    if let Err(e) = fs::rename(&new_path, &current_exe) {
        // Rollback immediately!
        let _ = fs::rename(&old_path, &current_exe);
        let _ = fs::remove_file(&new_path);
        return Err(crate::i18n::pick6(
            "Impossible d'installer la nouvelle version ({err}).",
            "Unable to install new version ({err}).",
            "No se pudo instalar la nueva versión ({err}).",
            "Não foi possível instalar a nova versão ({err}).",
            "Neue Version konnte nicht installiert werden ({err}).",
            "Impossibile installare la nuova versione ({err}).",
        )
        .replace("{err}", &e.to_string()));
    }

    // Spawn the newly replaced executable directly (NO cmd.exe, NO batch, CREATE_NO_WINDOW)
    // Pass --wait-pid so the new process waits for clean state flush & socket release (`CRASH-B2`)
    let mut cmd = std::process::Command::new(&current_exe);
    cmd.arg("--cleanup-old")
        .arg("--wait-pid")
        .arg(std::process::id().to_string());
    if start_minimized {
        cmd.arg("--minimized");
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    if let Err(e) = cmd.spawn() {
        return Err(crate::i18n::pick6(
            "Mise à jour installée, relance Zakiev Bridge manuellement ({err}).",
            "Update installed, please restart Zakiev Bridge manually ({err}).",
            "Actualización instalada, reinicia Zakiev Bridge manualmente ({err}).",
            "Atualização instalada, reinicie o Zakiev Bridge manualmente ({err}).",
            "Update installiert, bitte starte Zakiev Bridge manuell neu ({err}).",
            "Aggiornamento installato, riavvia Zakiev Bridge manualmente ({err}).",
        )
        .replace("{err}", &e.to_string()));
    }

    on_progress(
        100,
        crate::i18n::pick6(
            "Redémarrage de Zakiev Bridge...",
            "Restarting Zakiev Bridge...",
            "Reiniciando Zakiev Bridge...",
            "Reiniciando Zakiev Bridge...",
            "Zakiev Bridge wird neu gestartet...",
            "Riavvio di Zakiev Bridge...",
        ),
    );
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
        is_micro_patch: false,
        latest_patch_rev: None,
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
    fn micro_patch_suffix_and_anti_loop_guard() {
        assert_eq!(parse_patch_suffix("v2.3.1"), 0);
        assert_eq!(parse_patch_suffix("v2.3.1-2"), 2);
        assert_eq!(parse_patch_suffix("v2.3.1-p3"), 3);
        assert_eq!(parse_patch_suffix("v2.3.1-patch4"), 4);

        let h1 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        let h2 = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";
        assert!(should_apply_micro_patch(1, 0, Some(h1), Some(h2)));
        // Anti-loop: identical binary SHA-256 must never re-download
        assert!(!should_apply_micro_patch(1, 0, Some(h1), Some(h1)));
        // Same or older patch rev must never trigger
        assert!(!should_apply_micro_patch(1, 1, Some(h1), Some(h2)));
        assert!(!should_apply_micro_patch(0, 0, Some(h1), Some(h2)));
    }

    #[test]
    fn github_url_allowlist() {
        assert!(is_allowed_github_url(
            "https://github.com/exandersfr/zakiev-player/releases/download/v1.4.0/Zakiev.Bridge.exe"
        ));
        assert!(is_allowed_official_release_download_url(
            "https://github.com/exandersfr/zakiev-player/releases/download/v2.4.0/Zakiev.Bridge.exe"
        ));
        assert!(!is_allowed_official_release_download_url(
            "https://github.com/attacker/evil-repo/releases/download/v2.4.0/Zakiev.Bridge.exe"
        ));
        assert!(!is_allowed_official_release_download_url(
            "https://github.com/exandersfr/zakiev-player/releases/download/../evil.exe"
        ));
        assert!(!is_allowed_github_url(
            "https://github.com/attacker/other-repo/releases/download/v1.0.0/x.exe"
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
