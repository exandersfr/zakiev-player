use argon2::{
    password_hash::{PasswordHash, PasswordHasher, PasswordVerifier, SaltString},
    Argon2,
};
use base64::{engine::general_purpose::STANDARD as B64, Engine as _};
use hmac::{Hmac, Mac};
use rand::rngs::OsRng;
use rand::Rng;
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::fs::{self, File};
use std::io::Read;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use subtle::ConstantTimeEq;

type HmacSha256 = Hmac<Sha256>;

static ATOMIC_WRITE_SEQ: AtomicU64 = AtomicU64::new(1);

const SESSION_TTL_SECS: u64 = 12 * 3600;
const STREAM_TTL_SECS: u64 = 4 * 3600;
const MAX_RATE_LIMIT_IPS: usize = 512;

pub fn generate_random_pin_6() -> String {
    let mut rng = OsRng;
    let code: u32 = rng.gen_range(100_000..1_000_000);
    format!("{code:06}")
}

pub fn hash_pin_argon2(pin: &str) -> Result<String, String> {
    let salt = SaltString::generate(&mut OsRng);
    let argon2 = Argon2::default();
    argon2
        .hash_password(pin.as_bytes(), &salt)
        .map(|h| h.to_string())
        .map_err(|e| format!("Argon2 hash failed: {e}"))
}

pub fn verify_pin_argon2(pin: &str, hash: &str) -> bool {
    let parsed = match PasswordHash::new(hash) {
        Ok(p) => p,
        Err(_) => return false,
    };
    Argon2::default()
        .verify_password(pin.as_bytes(), &parsed)
        .is_ok()
}

pub fn sha256_hex_bytes(data: &[u8]) -> String {
    let mut hasher = Sha256::new();
    hasher.update(data);
    let digest = hasher.finalize();
    digest.iter().map(|b| format!("{b:02x}")).collect()
}

pub fn sha256_hex_file(path: &Path) -> Result<String, String> {
    let mut file = File::open(path).map_err(|e| format!("Open file failed: {e}"))?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 32 * 1024];
    loop {
        let n = file.read(&mut buf).map_err(|e| format!("Read file failed: {e}"))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    let digest = hasher.finalize();
    Ok(digest.iter().map(|b| format!("{b:02x}")).collect())
}

pub fn parse_sha256_sums(content: &str) -> HashMap<String, String> {
    let mut out = HashMap::new();
    for raw_line in content.lines() {
        let line = raw_line.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let Some(ws_idx) = line.find(char::is_whitespace) else {
            continue;
        };
        if ws_idx != 64 {
            continue;
        }
        let hash = line[..64].to_ascii_lowercase();
        if !hash.bytes().all(|b| b.is_ascii_hexdigit()) {
            continue;
        }
        let fname = line[ws_idx..]
            .trim()
            .trim_start_matches('*')
            .rsplit(['/', '\\'])
            .next()
            .unwrap_or("")
            .to_ascii_lowercase();
        if !fname.is_empty() {
            out.insert(fname, hash);
        }
    }
    out
}

/// Ephemeral HMAC-SHA256 token issuer/verifier using a random 256-bit key generated per process boot.
pub struct TokenManager {
    secret: [u8; 32],
}

impl TokenManager {
    pub fn new() -> Self {
        let mut secret = [0u8; 32];
        OsRng.fill(&mut secret);
        Self { secret }
    }

    pub fn issue_session_token(&self) -> String {
        self.issue_scoped_token("session", SESSION_TTL_SECS)
    }

    pub fn verify_session_token(&self, token: &str) -> bool {
        self.verify_scoped_token(token, "session")
    }

    pub fn issue_stream_token(&self, item_id: &str) -> String {
        self.issue_scoped_token(&format!("stream:{item_id}"), STREAM_TTL_SECS)
    }

    pub fn verify_stream_token(&self, token: &str, expected_item_id: &str) -> bool {
        self.verify_scoped_token(token, &format!("stream:{expected_item_id}"))
    }

    fn issue_scoped_token(&self, scope: &str, ttl_secs: u64) -> String {
        let exp = unix_now_secs().saturating_add(ttl_secs);
        let nonce: u64 = OsRng.gen();
        let payload = format!("{scope}|{exp}|{nonce:016x}");
        let sig = self.compute_mac(payload.as_bytes());
        format!(
            "{}.{}",
            B64.encode(payload.as_bytes()),
            B64.encode(sig)
        )
    }

    fn verify_scoped_token(&self, token: &str, expected_scope: &str) -> bool {
        let Some((payload_b64, sig_b64)) = token.split_once('.') else {
            return false;
        };
        let Ok(payload_bytes) = B64.decode(payload_b64) else {
            return false;
        };
        let Ok(sig_bytes) = B64.decode(sig_b64) else {
            return false;
        };
        let expected_sig = self.compute_mac(&payload_bytes);
        if sig_bytes.len() != expected_sig.len()
            || sig_bytes.ct_eq(&expected_sig).unwrap_u8() != 1
        {
            return false;
        }
        let Ok(payload) = std::str::from_utf8(&payload_bytes) else {
            return false;
        };
        let mut parts = payload.split('|');
        let Some(scope) = parts.next() else {
            return false;
        };
        let Some(exp_str) = parts.next() else {
            return false;
        };
        if scope.as_bytes().ct_eq(expected_scope.as_bytes()).unwrap_u8() != 1 {
            return false;
        }
        let Ok(exp) = exp_str.parse::<u64>() else {
            return false;
        };
        unix_now_secs() <= exp
    }

    fn compute_mac(&self, data: &[u8]) -> [u8; 32] {
        let mut mac = <HmacSha256 as Mac>::new_from_slice(&self.secret)
            .expect("HMAC accepts 32-byte key");
        mac.update(data);
        let bytes = mac.finalize().into_bytes();
        let mut out = [0u8; 32];
        out.copy_from_slice(&bytes);
        out
    }
}

/// Per-IP rate limiter with exponential backoff for PIN authentication.
pub struct AuthRateLimiter {
    entries: Mutex<HashMap<IpAddr, RateEntry>>,
}

struct RateEntry {
    failures: u32,
    locked_until: Option<Instant>,
    last_seen: Instant,
}

impl AuthRateLimiter {
    pub fn new() -> Self {
        Self {
            entries: Mutex::new(HashMap::new()),
        }
    }

    pub fn is_locked(&self, ip: IpAddr) -> bool {
        let mut map = match self.entries.lock() {
            Ok(g) => g,
            Err(_) => return false,
        };
        if let Some(entry) = map.get(&ip) {
            if let Some(until) = entry.locked_until {
                if Instant::now() < until {
                    return true;
                }
            }
        }
        if map.len() > MAX_RATE_LIMIT_IPS {
            let cutoff = Instant::now() - Duration::from_secs(600);
            map.retain(|_, v| v.last_seen > cutoff);
        }
        false
    }

    pub fn record_failure(&self, ip: IpAddr) {
        let mut map = match self.entries.lock() {
            Ok(g) => g,
            Err(_) => return,
        };
        let now = Instant::now();
        if !map.contains_key(&ip) && map.len() >= MAX_RATE_LIMIT_IPS {
            if let Some(oldest_ip) = map
                .iter()
                .min_by_key(|(_, v)| v.last_seen)
                .map(|(k, _)| *k)
            {
                map.remove(&oldest_ip);
            }
        }
        let entry = map.entry(ip).or_insert(RateEntry {
            failures: 0,
            locked_until: None,
            last_seen: now,
        });
        entry.failures = entry.failures.saturating_add(1);
        entry.last_seen = now;
        if entry.failures >= 5 {
            let exp_step = (entry.failures - 5).min(4);
            let penalty_secs = (15u64 << exp_step).min(300);
            entry.locked_until = Some(now + Duration::from_secs(penalty_secs));
        }
    }

    pub fn record_success(&self, ip: IpAddr) {
        if let Ok(mut map) = self.entries.lock() {
            map.remove(&ip);
        }
    }
}

pub fn unix_now_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

/// Validates that a Host header matches a local/LAN IP or localhost on the configured port (anti-DNS rebinding).
pub fn is_valid_host_header(host_header: &str, expected_port: u16) -> bool {
    let trimmed = host_header.trim();
    if trimmed.is_empty() || trimmed.len() > 255 {
        return false;
    }
    let (host, port_opt) = if let Some(rest) = trimmed.strip_prefix('[') {
        let Some((h, after)) = rest.split_once(']') else {
            return false;
        };
        let p = after.strip_prefix(':').and_then(|s| s.parse::<u16>().ok());
        (h, p)
    } else if let Some((h, p_str)) = trimmed.rsplit_once(':') {
        let Ok(p) = p_str.parse::<u16>() else {
            return false;
        };
        (h, Some(p))
    } else {
        (trimmed, None)
    };

    if let Some(p) = port_opt {
        if p != expected_port {
            return false;
        }
    }

    let lower = host.to_ascii_lowercase();
    if lower == "localhost" || lower.ends_with(".local") || lower.ends_with(".lan") || lower.ends_with(".ts.net") {
        return true;
    }
    if let Ok(ip) = lower.parse::<IpAddr>() {
        return is_private_lan_ip(ip);
    }
    false
}

pub fn is_private_lan_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => is_private_v4(v4),
        IpAddr::V6(v6) => is_private_v6(v6),
    }
}

fn is_private_v4(ip: Ipv4Addr) -> bool {
    let [a, b, _, _] = ip.octets();
    ip.is_loopback()
        || ip.is_private()
        || ip.is_link_local()
        || (a == 100 && (64..=127).contains(&b)) // RFC 6598 / Tailscale CGNAT
}

fn is_private_v6(ip: Ipv6Addr) -> bool {
    let first = ip.octets()[0];
    ip.is_loopback()
        || (first & 0xfe) == 0xfc // fc00::/7 ULA (Tailscale fd7a::)
        || (ip.octets()[0] == 0xfe && (ip.octets()[1] & 0xc0) == 0x80) // fe80::/10 link-local
}

pub fn is_valid_item_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 64
        && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}

/// Checks whether a `fs::Metadata` (from `symlink_metadata`) represents a symlink or Windows NTFS reparse point.
pub fn is_reparse_point_from_meta(meta: &fs::Metadata) -> bool {
    if meta.file_type().is_symlink() {
        return true;
    }
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        const FILE_ATTRIBUTE_REPARSE_POINT: u32 = 0x0400;
        if (meta.file_attributes() & FILE_ATTRIBUTE_REPARSE_POINT) != 0 {
            return true;
        }
    }
    false
}

/// Validates path syntax and blocked system folders without hitting the filesystem.
fn validate_path_syntax_and_blocklist(path: &Path) -> Result<(), String> {
    let raw = path.to_string_lossy();
    if raw.is_empty()
        || raw.starts_with("\\\\")
        || raw.starts_with("//")
        || raw.contains('\0')
    {
        return Err("Chemin réseau UNC ou espace de noms Windows refusé.".to_string());
    }
    if !path.is_absolute() {
        return Err("Chemin relatif refusé.".to_string());
    }
    for comp in path.components() {
        if matches!(comp, Component::ParentDir) {
            return Err("Traversée de chemin '..' refusée.".to_string());
        }
    }

    let lower = raw.to_ascii_lowercase().replace('/', "\\");
    let blocked_fragments = [
        "\\windows\\",
        "\\program files\\",
        "\\program files (x86)\\",
        "\\.ssh\\",
        "\\zakievbridge\\",
        "\\zakiev-bridge\\",
        "\\system32\\",
    ];
    if blocked_fragments.iter().any(|frag| lower.contains(frag)) {
        return Err("Répertoire système ou sensible refusé.".to_string());
    }
    Ok(())
}

/// Rejects symlinks/NTFS junctions on ancestor directories using an optional per-batch cache.
pub fn validate_ancestors_safe(
    path: &Path,
    mut ancestor_cache: Option<&mut HashMap<PathBuf, bool>>,
) -> Result<(), String> {
    for ancestor in path.ancestors().skip(1) {
        if ancestor.parent().is_none() {
            break;
        }
        if let Some(cache) = ancestor_cache.as_deref_mut() {
            if let Some(&is_safe) = cache.get(ancestor) {
                if !is_safe {
                    return Err("Dossier parent lien symbolique ou jonction NTFS refusé.".to_string());
                }
                // All ancestors above this cached directory were already verified safe.
                break;
            }
            let safe = !is_reparse_point_or_symlink(ancestor);
            cache.insert(ancestor.to_path_buf(), safe);
            if !safe {
                return Err("Dossier parent lien symbolique ou jonction NTFS refusé.".to_string());
            }
        } else if is_reparse_point_or_symlink(ancestor) {
            return Err("Dossier parent lien symbolique ou jonction NTFS refusé.".to_string());
        }
    }
    Ok(())
}

/// Rejects UNC paths (`\\server\share`), Windows device namespaces (`\\.\`, `\\?\`), relative paths,
/// parent traversal, sensitive system directories, and symlinks/NTFS junctions.
pub fn validate_safe_local_path(path: &Path) -> Result<(), String> {
    validate_path_syntax_and_blocklist(path)?;
    if is_reparse_point_or_symlink(path) {
        return Err("Lien symbolique ou jonction NTFS refusé.".to_string());
    }
    validate_ancestors_safe(path, None)
}

/// Returns true if `path` is a symlink or a Windows NTFS reparse point / junction.
pub fn is_reparse_point_or_symlink(path: &Path) -> bool {
    let Ok(meta) = fs::symlink_metadata(path) else {
        return false;
    };
    is_reparse_point_from_meta(&meta)
}

/// Verifies MPEG-TS binary sync byte (`0x47`) at offset 0 and 188 (or 192 for M2TS)
/// so plain-text TypeScript `.ts` source files are never imported or streamed.
pub fn verify_mpeg_ts_magic(path: &Path) -> bool {
    let Ok(mut f) = File::open(path) else {
        return false;
    };
    let mut buf = [0u8; 576];
    let Ok(n) = f.read(&mut buf) else {
        return false;
    };
    if n < 377 {
        return false;
    }
    let standard_ts = buf[0] == 0x47 && buf[188] == 0x47 && (n < 377 || buf[376] == 0x47);
    let m2ts_192 = n >= 389 && buf[4] == 0x47 && buf[196] == 0x47 && buf[388] == 0x47;
    standard_ts || m2ts_192
}

#[allow(dead_code)]
pub fn is_safe_video_file(path: &Path, ext: &str) -> bool {
    is_safe_video_file_cached(path, ext, None, None)
}

/// Fast single-`symlink_metadata` video safety check with optional ancestor cache and `.ts` magic cache
/// keyed by `(file_size, mtime_secs)` so streaming Range requests & catalog refreshes don't repeatedly
/// stat every ancestor directory or re-read 576 bytes of every `.ts` file.
pub fn is_safe_video_file_cached(
    path: &Path,
    ext: &str,
    ancestor_cache: Option<&mut HashMap<PathBuf, bool>>,
    ts_cache: Option<(&str, &Mutex<HashMap<String, (u64, u64, bool)>>)>,
) -> bool {
    if validate_path_syntax_and_blocklist(path).is_err() {
        return false;
    }
    let Ok(meta) = fs::symlink_metadata(path) else {
        return false;
    };
    if is_reparse_point_from_meta(&meta) || !meta.is_file() {
        return false;
    }
    if validate_ancestors_safe(path, ancestor_cache).is_err() {
        return false;
    }
    if ext.eq_ignore_ascii_case("ts") {
        let size = meta.len();
        let mtime = meta
            .modified()
            .ok()
            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
            .map(|d| d.as_secs())
            .unwrap_or(0);
        if let Some((item_id, cache_mutex)) = ts_cache {
            if let Ok(guard) = cache_mutex.lock() {
                if let Some(&(c_size, c_mtime, c_ok)) = guard.get(item_id) {
                    if c_size == size && c_mtime == mtime {
                        return c_ok;
                    }
                }
            }
            let valid = verify_mpeg_ts_magic(path);
            if let Ok(mut guard) = cache_mutex.lock() {
                if guard.len() >= 2048 && !guard.contains_key(item_id) {
                    guard.clear();
                }
                guard.insert(item_id.to_string(), (size, mtime, valid));
            }
            return valid;
        }
        return verify_mpeg_ts_magic(path);
    }
    true
}

/// Writes bytes atomically using a unique temporary file and atomic rename (`MoveFileExW` on Windows).
pub fn write_bytes_atomic(path: &Path, data: &[u8]) -> Result<(), String> {
    write_bytes_atomic_ex(path, data, true)
}

/// Atomic file replacement with optional `MOVEFILE_WRITE_THROUGH` (omit for frequent non-critical progress ticks).
pub fn write_bytes_atomic_ex(path: &Path, data: &[u8], write_through: bool) -> Result<(), String> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("create_dir_all: {e}"))?;
    }
    let seq = ATOMIC_WRITE_SEQ.fetch_add(1, Ordering::Relaxed);
    let pid = std::process::id();
    let file_name = path
        .file_name()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| "data".to_string());
    let tmp_path: PathBuf = path.with_file_name(format!("{file_name}.{pid}.{seq}.tmp"));

    fs::write(&tmp_path, data).map_err(|e| format!("write tmp: {e}"))?;

    #[cfg(windows)]
    {
        use std::os::windows::ffi::OsStrExt;
        use windows_sys::Win32::Storage::FileSystem::{
            MoveFileExW, MOVEFILE_REPLACE_EXISTING, MOVEFILE_WRITE_THROUGH,
        };
        let src_w: Vec<u16> = tmp_path.as_os_str().encode_wide().chain(Some(0)).collect();
        let dst_w: Vec<u16> = path.as_os_str().encode_wide().chain(Some(0)).collect();
        let flags = if write_through {
            MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH
        } else {
            MOVEFILE_REPLACE_EXISTING
        };
        let ok = unsafe { MoveFileExW(src_w.as_ptr(), dst_w.as_ptr(), flags) };
        if ok == 0 {
            let _ = fs::remove_file(&tmp_path);
            return Err("MoveFileExW atomic replace failed".to_string());
        }
        Ok(())
    }

    #[cfg(not(windows))]
    {
        let _ = write_through;
        fs::rename(&tmp_path, path).map_err(|e| {
            let _ = fs::remove_file(&tmp_path);
            format!("rename: {e}")
        })
    }
}

/// Encrypts a secret UTF-8 string using Windows DPAPI (current user scope, zero prompt).
#[cfg(windows)]
pub fn dpapi_protect_base64(plain: &str) -> Result<String, String> {
    if plain.is_empty() {
        return Ok(String::new());
    }
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptProtectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    let mut bytes = plain.as_bytes().to_vec();
    let in_blob = CRYPT_INTEGER_BLOB {
        cbData: bytes.len() as u32,
        pbData: bytes.as_mut_ptr(),
    };
    let mut out_blob = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: std::ptr::null_mut(),
    };

    let ok = unsafe {
        CryptProtectData(
            &in_blob,
            std::ptr::null(),
            std::ptr::null(),
            std::ptr::null_mut(),
            std::ptr::null(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut out_blob,
        )
    };
    if ok == 0 || out_blob.pbData.is_null() {
        return Err("Windows DPAPI CryptProtectData failed".to_string());
    }
    let slice = unsafe { std::slice::from_raw_parts(out_blob.pbData, out_blob.cbData as usize) };
    let encoded = B64.encode(slice);
    unsafe {
        LocalFree(out_blob.pbData as _);
    }
    Ok(format!("dpapi_v1:{encoded}"))
}

#[cfg(not(windows))]
pub fn dpapi_protect_base64(plain: &str) -> Result<String, String> {
    Ok(plain.to_string())
}

#[cfg(windows)]
pub fn dpapi_unprotect_base64(stored: &str) -> Option<String> {
    if stored.is_empty() {
        return Some(String::new());
    }
    let payload = stored.strip_prefix("dpapi_v1:")?;
    let mut encrypted = B64.decode(payload).ok()?;

    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptUnprotectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    let in_blob = CRYPT_INTEGER_BLOB {
        cbData: encrypted.len() as u32,
        pbData: encrypted.as_mut_ptr(),
    };
    let mut out_blob = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: std::ptr::null_mut(),
    };

    let ok = unsafe {
        CryptUnprotectData(
            &in_blob,
            std::ptr::null_mut(),
            std::ptr::null(),
            std::ptr::null_mut(),
            std::ptr::null(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut out_blob,
        )
    };
    if ok == 0 || out_blob.pbData.is_null() {
        return None;
    }
    let slice = unsafe { std::slice::from_raw_parts_mut(out_blob.pbData, out_blob.cbData as usize) };
    let result = std::str::from_utf8(slice).ok().map(|s| s.to_string());
    for b in slice.iter_mut() {
        unsafe { std::ptr::write_volatile(b, 0) };
    }
    unsafe {
        LocalFree(out_blob.pbData as _);
    }
    result
}

#[cfg(not(windows))]
pub fn dpapi_unprotect_base64(stored: &str) -> Option<String> {
    Some(stored.to_string())
}

/// Validates an external HTTPS URL against allowed project/reference domains and opens it via Win32 ShellExecuteW (no cmd.exe).
pub fn is_allowed_external_https_url(raw: &str) -> bool {
    let trimmed = raw.trim();
    if !trimmed.starts_with("https://") || trimmed.contains([' ', '\r', '\n', '\t', '"', '\'']) {
        return false;
    }
    let after = &trimmed["https://".len()..];
    let host = after
        .split(['/', '?', '#'])
        .next()
        .unwrap_or("")
        .to_ascii_lowercase();
    if host.contains('@') || host.is_empty() {
        return false;
    }
    matches!(
        host.as_str(),
        "zakiev.fr"
            | "www.zakiev.fr"
            | "exanders.com"
            | "www.exanders.com"
            | "github.com"
            | "www.themoviedb.org"
            | "themoviedb.org"
    )
}

pub fn open_external_https_url(url: &str) -> bool {
    if !is_allowed_external_https_url(url) {
        return false;
    }
    #[cfg(windows)]
    {
        use std::ffi::OsStr;
        use std::os::windows::ffi::OsStrExt;
        use windows_sys::Win32::UI::Shell::ShellExecuteW;
        use windows_sys::Win32::UI::WindowsAndMessaging::SW_SHOWNORMAL;

        let op: Vec<u16> = OsStr::new("open").encode_wide().chain(Some(0)).collect();
        let target: Vec<u16> = OsStr::new(url).encode_wide().chain(Some(0)).collect();
        let hinst = unsafe {
            ShellExecuteW(
                std::ptr::null_mut(),
                op.as_ptr(),
                target.as_ptr(),
                std::ptr::null(),
                std::ptr::null(),
                SW_SHOWNORMAL,
            )
        };
        (hinst as usize) > 32
    }
    #[cfg(not(windows))]
    {
        let _ = url;
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn argon2_pin_and_hmac_tokens_work() {
        let pin = generate_random_pin_6();
        assert_eq!(pin.len(), 6);
        let hash = hash_pin_argon2(&pin).unwrap();
        assert!(verify_pin_argon2(&pin, &hash));
        assert!(!verify_pin_argon2("000000", &hash));

        let tm = TokenManager::new();
        let sess = tm.issue_session_token();
        assert!(tm.verify_session_token(&sess));
        assert!(!tm.verify_stream_token(&sess, "item1"));

        let st = tm.issue_stream_token("item1");
        assert!(tm.verify_stream_token(&st, "item1"));
        assert!(!tm.verify_stream_token(&st, "item2"));
        assert!(!tm.verify_session_token(&st));
    }

    #[test]
    fn rejects_unc_and_typescript_files() {
        assert!(validate_safe_local_path(Path::new(r"\\attacker\share\video.mp4")).is_err());
        assert!(validate_safe_local_path(Path::new(r"\\.\PhysicalDrive0")).is_err());
        assert!(validate_safe_local_path(Path::new(r"C:\Windows\System32\cmd.exe")).is_err());

        let tmp_ts = std::env::temp_dir().join("zakiev_test_source.ts");
        fs::write(&tmp_ts, "export const secret = 'not a video';\n".repeat(20)).unwrap();
        assert!(!verify_mpeg_ts_magic(&tmp_ts));

        let mut valid_ts = vec![0u8; 564];
        valid_ts[0] = 0x47;
        valid_ts[188] = 0x47;
        valid_ts[376] = 0x47;
        fs::write(&tmp_ts, &valid_ts).unwrap();
        assert!(verify_mpeg_ts_magic(&tmp_ts));
        let _ = fs::remove_file(&tmp_ts);
    }

    #[test]
    fn validates_host_header_anti_dns_rebinding() {
        assert!(is_valid_host_header("192.168.1.42:8765", 8765));
        assert!(is_valid_host_header("127.0.0.1:8765", 8765));
        assert!(is_valid_host_header("100.64.12.8:8765", 8765));
        assert!(is_valid_host_header("localhost:8765", 8765));
        assert!(!is_valid_host_header("evil.com:8765", 8765));
        assert!(!is_valid_host_header("192.168.1.42:9999", 8765));
    }

    #[test]
    fn dpapi_roundtrips_cleanly() {
        let enc = dpapi_protect_base64("secret_tmdb_12345").unwrap();
        let dec = dpapi_unprotect_base64(&enc).unwrap();
        assert_eq!(dec, "secret_tmdb_12345");
    }

    #[test]
    fn allows_only_trusted_external_https_urls() {
        assert!(is_allowed_external_https_url("https://zakiev.fr"));
        assert!(is_allowed_external_https_url("https://exanders.com"));
        assert!(is_allowed_external_https_url("https://github.com/exandersfr/zakiev-player/releases/latest"));
        assert!(!is_allowed_external_https_url("javascript:alert(1)"));
        assert!(!is_allowed_external_https_url("http://zakiev.fr"));
        assert!(!is_allowed_external_https_url("https://evil.example/zakiev.fr"));
    }
}
