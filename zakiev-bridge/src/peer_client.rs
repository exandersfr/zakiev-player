use crate::models::{
    is_subtitle_extension, LocalUiMediaItem, ProgressRecord, PublicSubtitleEntry, RemotePeerConfig,
    TmdbMetadata, BRIDGE_API_VERSION, BRIDGE_VERSION, DEFAULT_PORT, DISCOVERY_UDP_PORT,
};
use crate::security::{
    dpapi_unprotect_base64, generate_random_server_id, has_active_tailscale_interface,
    is_private_lan_ip, is_reparse_point_or_symlink, is_valid_item_id,
};
use crate::tmdb::parse_media_query_with_ancestors;
use futures_util::StreamExt;
use reqwest::{Client, StatusCode, Url};
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};
use tokio::net::UdpSocket;

pub const MAX_REMOTE_PEERS: usize = 16;
pub const PEER_ITEM_PREFIX: &str = "peer:";
const MAX_SMALL_JSON_BYTES: usize = 64 * 1024;
const MAX_LIBRARY_JSON_BYTES: usize = 32 * 1024 * 1024;
const MAX_PEER_ITEMS: usize = 10_000;
const MAX_PEER_SUBTITLES_PER_ITEM: usize = 16;
const MAX_SUBTITLE_BYTES: usize = 5 * 1024 * 1024;

pub fn generate_peer_id() -> String {
    generate_random_server_id().chars().take(16).collect()
}

pub fn make_peer_item_id(peer_id: &str, remote_item_id: &str) -> String {
    format!("{PEER_ITEM_PREFIX}{peer_id}:{remote_item_id}")
}

/// Parses a composite UI item ID (`peer:<peer_id>:<remote_item_id>`) while strictly validating
/// both segments against `is_valid_item_id` to prevent injection or path traversal.
pub fn parse_peer_item_id(composite_id: &str) -> Option<(&str, &str)> {
    let rest = composite_id.strip_prefix(PEER_ITEM_PREFIX)?;
    let (peer_id, remote_id) = rest.split_once(':')?;
    if is_valid_item_id(peer_id) && is_valid_item_id(remote_id) {
        Some((peer_id, remote_id))
    } else {
        None
    }
}

pub fn build_peer_http_client() -> Client {
    Client::builder()
        .no_proxy()
        .redirect(reqwest::redirect::Policy::none())
        .connect_timeout(Duration::from_secs(3))
        .timeout(Duration::from_secs(8))
        .user_agent(format!("ZakievBridge/{BRIDGE_VERSION}"))
        .build()
        .expect("Failed to build peer HTTP client")
}

fn has_explicit_port_in_raw(raw_with_scheme: &str) -> bool {
    let after_scheme = match raw_with_scheme.split_once("://") {
        Some((_, rest)) => rest,
        None => raw_with_scheme,
    };
    let authority = after_scheme
        .split(['/', '?', '#'])
        .next()
        .unwrap_or("");
    if let Some(after_bracket) = authority.strip_prefix('[') {
        after_bracket
            .split_once("]:")
            .map(|(_, p)| !p.is_empty() && p.chars().all(|c| c.is_ascii_digit()))
            .unwrap_or(false)
    } else {
        authority
            .rsplit_once(':')
            .map(|(_, p)| !p.is_empty() && p.chars().all(|c| c.is_ascii_digit()))
            .unwrap_or(false)
    }
}

/// Normalizes and validates a peer Bridge URL (strictly private LAN IPs or local hostnames).
pub fn normalize_peer_url(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim().trim_end_matches('/');
    if trimmed.is_empty() || trimmed.len() > 256 {
        return Err(crate::i18n::pick6(
            "Adresse du PC invalide.",
            "Invalid PC address.",
            "Dirección del PC no válida.",
            "Endereço do PC inválido.",
            "Ungültige PC-Adresse.",
            "Indirizzo del PC non valido.",
        )
        .to_string());
    }

    let with_scheme = if trimmed.contains("://") {
        trimmed.to_string()
    } else {
        format!("http://{trimmed}")
    };

    let parsed = Url::parse(&with_scheme).map_err(|_| {
        crate::i18n::pick6(
            "Format d'adresse invalide (ex. 192.168.1.42:8765).",
            "Invalid address format (e.g. 192.168.1.42:8765).",
            "Formato de dirección no válido (ej. 192.168.1.42:8765).",
            "Formato de endereço inválido (ex. 192.168.1.42:8765).",
            "Ungültiges Adressformat (z. B. 192.168.1.42:8765).",
            "Formato indirizzo non valido (es. 192.168.1.42:8765).",
        )
        .to_string()
    })?;

    let scheme = parsed.scheme();
    if scheme != "http" && scheme != "https" {
        return Err(crate::i18n::pick6(
            "Seul le protocole HTTP/HTTPS sur réseau local est autorisé.",
            "Only local-network HTTP/HTTPS protocol is allowed.",
            "Solo se permite HTTP/HTTPS en red local.",
            "Apenas HTTP/HTTPS em rede local é permitido.",
            "Nur lokales HTTP/HTTPS im Netzwerk ist erlaubt.",
            "È consentito solo HTTP/HTTPS su rete locale.",
        )
        .to_string());
    }
    if !parsed.username().is_empty()
        || parsed.password().is_some()
        || parsed.query().is_some()
        || parsed.fragment().is_some()
        || (!parsed.path().is_empty() && parsed.path() != "/")
    {
        return Err(crate::i18n::pick6(
            "L'adresse ne doit contenir que l'IP (ou le nom local) et le port.",
            "Address must contain only the IP (or local host) and port.",
            "La dirección solo debe contener la IP (o nombre local) y el puerto.",
            "O endereço deve conter apenas o IP (ou nome local) e a porta.",
            "Die Adresse darf nur IP (oder lokalen Hostnamen) und Port enthalten.",
            "L'indirizzo deve contenere solo IP (o host locale) e porta.",
        )
        .to_string());
    }

    let explicit_port = has_explicit_port_in_raw(&with_scheme);
    let port = match parsed.port() {
        Some(p) if p > 0 => p,
        None if explicit_port => parsed.port_or_known_default().unwrap_or(DEFAULT_PORT),
        _ => DEFAULT_PORT,
    };

    let raw_host = parsed.host_str().ok_or_else(private_lan_only_error)?;
    let trimmed_ip = raw_host.trim_start_matches('[').trim_end_matches(']');
    let host_formatted = if let Ok(ip) = trimmed_ip.parse::<IpAddr>() {
        if !is_private_lan_ip(ip) {
            return Err(private_lan_only_error());
        }
        match ip {
            IpAddr::V4(v4) => v4.to_string(),
            IpAddr::V6(v6) => format!("[{v6}]"),
        }
    } else {
        let lower = raw_host.to_ascii_lowercase();
        let allowed_local = lower == "localhost"
            || lower.ends_with(".local")
            || lower.ends_with(".lan")
            || (lower.ends_with(".ts.net") && has_active_tailscale_interface());
        if !allowed_local {
            return Err(private_lan_only_error());
        }
        lower
    };

    Ok(format!("{scheme}://{host_formatted}:{port}"))
}

fn private_lan_only_error() -> String {
    crate::i18n::pick6(
        "Connexion refusée : seule une adresse de réseau local (LAN privé) est autorisée.",
        "Connection refused: only private local network (LAN) addresses are allowed.",
        "Conexión rechazada: solo se permiten direcciones de red local privada (LAN).",
        "Conexão recusada: apenas endereços de rede local privada (LAN) são permitidos.",
        "Verbindung abgelehnt: nur private lokale Netzwerkadressen (LAN) sind erlaubt.",
        "Connessione rifiutata: sono consentiti solo indirizzi di rete locale privata (LAN).",
    )
    .to_string()
}

/// Validates and resolves `base_url` to a literal private LAN IP origin (`http://<ip>:<port>`)
/// so both `reqwest` and `libmpv` never suffer DNS rebinding TOCTOU.
pub async fn resolve_safe_peer_origin(base_url: &str) -> Result<String, String> {
    let normalized = normalize_peer_url(base_url)?;
    let parsed = Url::parse(&normalized).map_err(|_| private_lan_only_error())?;
    let scheme = parsed.scheme();
    let port = parsed.port_or_known_default().unwrap_or(DEFAULT_PORT);
    let raw_host = parsed.host_str().ok_or_else(private_lan_only_error)?;
    let trimmed_ip = raw_host.trim_start_matches('[').trim_end_matches(']');

    if let Ok(ip) = trimmed_ip.parse::<IpAddr>() {
        if !is_private_lan_ip(ip) {
            return Err(private_lan_only_error());
        }
        return Ok(match ip {
            IpAddr::V4(v4) => format!("{scheme}://{v4}:{port}"),
            IpAddr::V6(v6) => format!("{scheme}://[{v6}]:{port}"),
        });
    }

    let lookup_res = tokio::time::timeout(
        Duration::from_secs(3),
        tokio::net::lookup_host((raw_host, port)),
    )
    .await
    .map_err(|_| {
        crate::i18n::pick6(
            "Impossible de résoudre le nom de ce PC sur le réseau local.",
            "Unable to resolve this PC hostname on the local network.",
            "No se pudo resolver el nombre de este PC en la red local.",
            "Não foi possível resolver o nome deste PC na rede local.",
            "Hostname dieses PCs konnte im lokalen Netzwerk nicht aufgelöst werden.",
            "Impossibile risolvere il nome di questo PC sulla rete locale.",
        )
        .to_string()
    })?
    .map_err(|_| {
        crate::i18n::pick6(
            "Nom de PC introuvable sur le réseau local.",
            "PC hostname not found on the local network.",
            "Nombre del PC no encontrado en la red local.",
            "Nome do PC não encontrado na rede local.",
            "PC-Hostname im lokalen Netzwerk nicht gefunden.",
            "Nome del PC non trovato sulla rete locale.",
        )
        .to_string()
    })?;

    let addrs: Vec<SocketAddr> = lookup_res.collect();
    if addrs.is_empty() {
        return Err(private_lan_only_error());
    }
    // Anti-DNS-rebinding: EVERY resolved IP must be a private LAN IP
    if !addrs.iter().all(|a| is_private_lan_ip(a.ip())) {
        return Err(private_lan_only_error());
    }
    let chosen = addrs
        .iter()
        .find(|a| a.ip().is_ipv4())
        .or_else(|| addrs.first())
        .unwrap();
    let ip_lit = match chosen.ip() {
        IpAddr::V4(v4) => v4.to_string(),
        IpAddr::V6(v6) => format!("[{v6}]"),
    };
    Ok(format!("{scheme}://{ip_lit}:{port}"))
}

async fn read_bounded_bytes(resp: reqwest::Response, max_bytes: usize) -> Result<Vec<u8>, String> {
    let too_large = || {
        crate::i18n::pick6(
            "Réponse distante trop volumineuse.",
            "Remote response too large.",
            "Respuesta remota demasiado grande.",
            "Resposta remota muito grande.",
            "Antwort des entfernten PCs ist zu groß.",
            "Risposta remota troppo grande.",
        )
        .to_string()
    };
    if let Some(len) = resp.content_length() {
        if len as usize > max_bytes {
            return Err(too_large());
        }
    }
    let mut out = Vec::new();
    let mut stream = resp.bytes_stream();
    while let Some(chunk_res) = stream.next().await {
        let chunk = chunk_res.map_err(|_| {
            crate::i18n::pick6(
                "Erreur réseau lors de la lecture distante.",
                "Network error while reading remote response.",
                "Error de red al leer la respuesta remota.",
                "Erro de rede ao ler a resposta remota.",
                "Netzwerkfehler beim Lesen der entfernten Antwort.",
                "Errore di rete durante la lettura della risposta remota.",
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

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DiscoveredPeer {
    pub server_id: String,
    pub server_name: String,
    pub base_url: String,
    pub version: String,
    pub already_configured: bool,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct UdpDiscoveryReply {
    #[serde(default)]
    app: String,
    #[serde(default)]
    version: String,
    #[serde(default)]
    server_id: String,
    #[serde(default)]
    server_name: String,
    #[serde(default)]
    port: u16,
}

#[cfg(target_os = "windows")]
fn collect_lan_broadcast_addrs() -> Vec<SocketAddr> {
    use windows_sys::Win32::Foundation::{ERROR_BUFFER_OVERFLOW, NO_ERROR};
    use windows_sys::Win32::NetworkManagement::IpHelper::{
        GetAdaptersAddresses, GAA_FLAG_SKIP_ANYCAST, GAA_FLAG_SKIP_DNS_SERVER,
        GAA_FLAG_SKIP_FRIENDLY_NAME, GAA_FLAG_SKIP_MULTICAST, IP_ADAPTER_ADDRESSES_LH,
    };
    use windows_sys::Win32::Networking::WinSock::{AF_INET, SOCKADDR_IN};

    let mut targets = vec![SocketAddr::from((Ipv4Addr::BROADCAST, DISCOVERY_UDP_PORT))];
    let flags = GAA_FLAG_SKIP_ANYCAST
        | GAA_FLAG_SKIP_MULTICAST
        | GAA_FLAG_SKIP_DNS_SERVER
        | GAA_FLAG_SKIP_FRIENDLY_NAME;
    let mut size: u32 = 16 * 1024;
    let mut buf: Vec<u8> = vec![0u8; size as usize];

    for _ in 0..3 {
        let rc = unsafe {
            GetAdaptersAddresses(
                AF_INET as u32,
                flags,
                std::ptr::null_mut(),
                buf.as_mut_ptr() as *mut IP_ADAPTER_ADDRESSES_LH,
                &mut size,
            )
        };
        if rc == ERROR_BUFFER_OVERFLOW {
            buf.resize(size as usize, 0);
            continue;
        }
        if rc != NO_ERROR {
            return targets;
        }
        let mut cur = buf.as_ptr() as *const IP_ADAPTER_ADDRESSES_LH;
        while !cur.is_null() {
            let adapter = unsafe { &*cur };
            if adapter.OperStatus == 1 && adapter.IfType != 24 {
                let mut uni = adapter.FirstUnicastAddress;
                while !uni.is_null() {
                    let ua = unsafe { &*uni };
                    if !ua.Address.lpSockaddr.is_null() {
                        let sa = unsafe { &*(ua.Address.lpSockaddr as *const SOCKADDR_IN) };
                        if sa.sin_family == AF_INET {
                            let o = unsafe { sa.sin_addr.S_un.S_un_b };
                            let ip = Ipv4Addr::new(o.s_b1, o.s_b2, o.s_b3, o.s_b4);
                            let prefix = ua.OnLinkPrefixLength;
                            if ip.is_private() && (1..=30).contains(&prefix) {
                                let ip_u32 = u32::from(ip);
                                let mask = !0u32 << (32 - prefix);
                                let bcast = Ipv4Addr::from(ip_u32 | !mask);
                                let addr = SocketAddr::from((bcast, DISCOVERY_UDP_PORT));
                                if !targets.contains(&addr) {
                                    targets.push(addr);
                                }
                            }
                        }
                    }
                    uni = ua.Next;
                }
            }
            cur = adapter.Next;
        }
        break;
    }
    targets
}

#[cfg(not(target_os = "windows"))]
fn collect_lan_broadcast_addrs() -> Vec<SocketAddr> {
    vec![SocketAddr::from((Ipv4Addr::BROADCAST, DISCOVERY_UDP_PORT))]
}

/// Broadcasts `ZAKIEV_BRIDGE_DISCOVER` on UDP 8766 across active LAN adapters and returns all
/// responding Zakiev Bridge instances — strictly excluding `self_server_id`.
pub async fn discover_lan_peers(
    self_server_id: &str,
    configured_server_ids: &HashSet<String>,
) -> Vec<DiscoveredPeer> {
    let Ok(socket) = UdpSocket::bind("0.0.0.0:0").await else {
        return Vec::new();
    };
    let _ = socket.set_broadcast(true);

    let targets = collect_lan_broadcast_addrs();
    let probe = b"ZAKIEV_BRIDGE_DISCOVER";
    for t in &targets {
        let _ = socket.send_to(probe, t).await;
    }

    let mut found: HashMap<String, (bool, DiscoveredPeer)> = HashMap::new();
    let mut buf = [0u8; 1024];
    let start = Instant::now();
    let mut second_burst_sent = false;
    let total_window = Duration::from_millis(1300);

    loop {
        let elapsed = start.elapsed();
        if elapsed >= total_window {
            break;
        }
        if !second_burst_sent && elapsed >= Duration::from_millis(450) {
            second_burst_sent = true;
            for t in &targets {
                let _ = socket.send_to(probe, t).await;
            }
        }
        let remaining = total_window.saturating_sub(elapsed).min(Duration::from_millis(250));
        match tokio::time::timeout(remaining, socket.recv_from(&mut buf)).await {
            Ok(Ok((n, src))) => {
                if !is_private_lan_ip(src.ip()) {
                    continue;
                }
                let Ok(reply) = serde_json::from_slice::<UdpDiscoveryReply>(&buf[..n]) else {
                    continue;
                };
                if reply.app != "ZakievBridge" || reply.port == 0 {
                    continue;
                }
                let sid = reply.server_id.trim();
                if sid.is_empty() || sid.len() > 64 || sid == self_server_id {
                    continue;
                }
                let clean_name: String = reply
                    .server_name
                    .trim()
                    .chars()
                    .take(48)
                    .collect();
                let display_name = if clean_name.is_empty() {
                    "Zakiev Bridge".to_string()
                } else {
                    clean_name
                };
                let (ip_lit, is_rfc1918) = match src.ip() {
                    IpAddr::V4(v4) => (v4.to_string(), v4.is_private()),
                    IpAddr::V6(v6) => (format!("[{v6}]"), false),
                };
                let base_url = format!("http://{ip_lit}:{}", reply.port);
                let version: String = reply.version.trim().chars().take(24).collect();
                let candidate = DiscoveredPeer {
                    server_id: sid.to_string(),
                    server_name: display_name,
                    base_url,
                    version,
                    already_configured: configured_server_ids.contains(sid),
                };
                match found.get(sid) {
                    Some((existing_rfc1918, _)) if *existing_rfc1918 && !is_rfc1918 => {}
                    _ => {
                        found.insert(sid.to_string(), (is_rfc1918, candidate));
                    }
                }
            }
            _ => continue,
        }
    }

    let mut list: Vec<DiscoveredPeer> = found.into_values().map(|(_, p)| p).collect();
    list.sort_by(|a, b| a.server_name.to_lowercase().cmp(&b.server_name.to_lowercase()));
    list
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct RemotePingResponse {
    #[serde(default)]
    app: String,
    #[serde(default = "default_api_ver")]
    min_client_api_version: u32,
    #[serde(default)]
    server_id: String,
    #[serde(default)]
    server_name: String,
}

fn default_api_ver() -> u32 {
    1
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct RemoteAuthResponse {
    #[serde(default)]
    token: String,
    #[serde(default)]
    server_id: String,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct RemoteLibraryResponse {
    #[serde(default)]
    server_id: String,
    #[serde(default)]
    version: String,
    #[serde(default)]
    items: Vec<RemotePublicMediaItem>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct RemotePublicMediaItem {
    #[serde(default)]
    id: String,
    #[serde(default)]
    file_name: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    folder_name: String,
    #[serde(default)]
    size_bytes: u64,
    #[serde(default)]
    extension: String,
    #[serde(default)]
    added_at: u64,
    #[serde(default)]
    is_available: bool,
    #[serde(default)]
    drive_label: Option<String>,
    #[serde(default)]
    subtitles: Vec<PublicSubtitleEntry>,
    #[serde(default)]
    tmdb: Option<TmdbMetadata>,
    #[serde(default)]
    progress: Option<ProgressRecord>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct RemoteStreamTokenResponse {
    #[serde(default)]
    token: String,
}

#[derive(Debug, Clone)]
pub struct PeerAuthSuccess {
    pub normalized_url: String,
    pub server_id: String,
    pub server_name: String,
    pub session_token: String,
}

#[derive(Debug, Clone)]
pub struct PeerMediaItem {
    pub id: String,
    pub file_name: String,
    pub title: String,
    pub folder_name: String,
    pub size_bytes: u64,
    pub extension: String,
    pub added_at: u64,
    pub is_available: bool,
    pub drive_label: Option<String>,
    pub subtitles: Vec<PublicSubtitleEntry>,
    pub tmdb: Option<TmdbMetadata>,
    pub progress: Option<ProgressRecord>,
    pub parsed_series_title: Option<String>,
    pub parsed_season: Option<i32>,
    pub parsed_episode: Option<i32>,
}

#[derive(Debug, Clone, Default)]
pub struct PeerRuntimeState {
    pub online: bool,
    pub auth_required: bool,
    pub last_error: Option<String>,
    pub server_version: Option<String>,
    pub items: Vec<PeerMediaItem>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UiPeerSummary {
    pub id: String,
    pub name: String,
    pub base_url: String,
    pub server_id: String,
    pub visible: bool,
    pub online: bool,
    pub auth_required: bool,
    pub last_error: Option<String>,
    pub item_count: usize,
    pub online_item_count: usize,
    pub version: Option<String>,
}

fn sanitize_tmdb_url(url_opt: Option<String>) -> Option<String> {
    url_opt.filter(|u| u.starts_with("https://image.tmdb.org/") && u.len() <= 512)
}

fn sanitize_tmdb_metadata(mut meta: TmdbMetadata) -> TmdbMetadata {
    meta.title = meta.title.trim().chars().take(200).collect();
    meta.original_title = meta
        .original_title
        .map(|s| s.trim().chars().take(200).collect());
    meta.episode_title = meta
        .episode_title
        .map(|s| s.trim().chars().take(200).collect());
    meta.overview = meta.overview.trim().chars().take(2000).collect();
    meta.director = meta.director.map(|s| s.trim().chars().take(120).collect());
    meta.genres = meta
        .genres
        .into_iter()
        .take(12)
        .map(|g| g.trim().chars().take(48).collect())
        .collect();
    meta.cast = meta
        .cast
        .into_iter()
        .take(12)
        .map(|c| c.trim().chars().take(80).collect())
        .collect();
    meta.poster_url = sanitize_tmdb_url(meta.poster_url);
    meta.backdrop_url = sanitize_tmdb_url(meta.backdrop_url);
    meta.still_url = sanitize_tmdb_url(meta.still_url);
    meta
}

/// Verifies a remote Zakiev Bridge via `/api/ping` (enforcing private LAN, non-self `serverId`,
/// and optional `expected_server_id`), then authenticates via `POST /api/auth` to obtain a
/// persistent session token. The PIN is never persisted.
pub async fn ping_and_auth_peer(
    client: &Client,
    raw_url: &str,
    pin: &str,
    self_server_id: &str,
    expected_server_id: Option<&str>,
) -> Result<PeerAuthSuccess, String> {
    let clean_pin = pin.trim();
    if clean_pin.is_empty() || clean_pin.len() > 64 {
        return Err(crate::i18n::pick6(
            "Entre le code PIN du PC distant.",
            "Enter the remote PC PIN.",
            "Introduce el código PIN del PC remoto.",
            "Digite o código PIN do PC remoto.",
            "Gib den PIN-Code des entfernten PCs ein.",
            "Inserisci il codice PIN del PC remoto.",
        )
        .to_string());
    }

    let normalized_url = normalize_peer_url(raw_url)?;
    let origin = resolve_safe_peer_origin(&normalized_url).await?;

    let ping_resp = client
        .get(format!("{origin}/api/ping"))
        .send()
        .await
        .map_err(|_| {
            crate::i18n::pick6(
                "PC distant inaccessible. Vérifie que Zakiev Bridge est ouvert sur ce PC et sur le même réseau.",
                "Remote PC unreachable. Make sure Zakiev Bridge is running on the same network.",
                "PC remoto inaccesible. Verifica que Zakiev Bridge esté abierto en la misma red.",
                "PC remoto inacessível. Verifique se o Zakiev Bridge está aberto na mesma rede.",
                "Entfernter PC nicht erreichbar. Prüfe, ob Zakiev Bridge im selben Netzwerk läuft.",
                "PC remoto irraggiungibile. Verifica che Zakiev Bridge sia aperto sulla stessa rete.",
            )
            .to_string()
        })?;

    if !ping_resp.status().is_success() {
        return Err(crate::i18n::pick6(
            "Ce serveur n'est pas un Zakiev Bridge compatible.",
            "This server is not a compatible Zakiev Bridge.",
            "Este servidor no es un Zakiev Bridge compatible.",
            "Este servidor não é um Zakiev Bridge compatível.",
            "Dieser Server ist kein kompatibles Zakiev Bridge.",
            "Questo server non è un Zakiev Bridge compatibile.",
        )
        .to_string());
    }

    let ping_bytes = read_bounded_bytes(ping_resp, MAX_SMALL_JSON_BYTES).await?;
    let ping: RemotePingResponse = serde_json::from_slice(&ping_bytes).map_err(|_| {
        crate::i18n::pick6(
            "Réponse /api/ping invalide.",
            "Invalid /api/ping response.",
            "Respuesta /api/ping no válida.",
            "Resposta /api/ping inválida.",
            "Ungültige /api/ping-Antwort.",
            "Risposta /api/ping non valida.",
        )
        .to_string()
    })?;

    if ping.app != "ZakievBridge" || ping.server_id.trim().is_empty() {
        return Err(crate::i18n::pick6(
            "Ce serveur n'est pas un Zakiev Bridge compatible.",
            "This server is not a compatible Zakiev Bridge.",
            "Este servidor no es un Zakiev Bridge compatible.",
            "Este servidor não é um Zakiev Bridge compatível.",
            "Dieser Server ist kein kompatibles Zakiev Bridge.",
            "Questo server non è un Zakiev Bridge compatibile.",
        )
        .to_string());
    }

    let remote_sid = ping.server_id.trim().to_string();
    if remote_sid == self_server_id {
        return Err(crate::i18n::pick6(
            "Tu ne peux pas connecter ce PC à lui-même.",
            "You cannot connect this PC to itself.",
            "No puedes conectar este PC consigo mismo.",
            "Você não pode conectar este PC a si mesmo.",
            "Du kannst diesen PC nicht mit sich selbst verbinden.",
            "Non puoi connettere questo PC a se stesso.",
        )
        .to_string());
    }
    if let Some(exp) = expected_server_id.filter(|s| !s.is_empty()) {
        if exp != remote_sid {
            return Err(crate::i18n::pick6(
                "Un autre serveur Zakiev Bridge répond à cette adresse. Vérifie l'IP.",
                "A different Zakiev Bridge server responded at this address. Check the IP.",
                "Otro servidor Zakiev Bridge respondió en esta dirección. Verifica la IP.",
                "Outro servidor Zakiev Bridge respondeu neste endereço. Verifique o IP.",
                "Ein anderer Zakiev Bridge-Server hat unter dieser Adresse geantwortet. Prüfe die IP.",
                "Un altro server Zakiev Bridge ha risposto a questo indirizzo. Verifica l'IP.",
            )
            .to_string());
        }
    }
    if ping.min_client_api_version > BRIDGE_API_VERSION {
        return Err(crate::i18n::pick6(
            "Le PC distant utilise une version plus récente. Mets à jour Zakiev Bridge.",
            "The remote PC uses a newer version. Please update Zakiev Bridge.",
            "El PC remoto usa una versión más reciente. Actualiza Zakiev Bridge.",
            "O PC remoto usa uma versão mais recente. Atualize o Zakiev Bridge.",
            "Der entfernte PC nutzt eine neuere Version. Bitte aktualisiere Zakiev Bridge.",
            "Il PC remoto usa una versione più recente. Aggiorna Zakiev Bridge.",
        )
        .to_string());
    }

    let auth_resp = client
        .post(format!("{origin}/api/auth"))
        .json(&serde_json::json!({ "pin": clean_pin }))
        .send()
        .await
        .map_err(|_| {
            crate::i18n::pick6(
                "Erreur réseau pendant la vérification du PIN.",
                "Network error while verifying PIN.",
                "Error de red al verificar el PIN.",
                "Erro de rede ao verificar o PIN.",
                "Netzwerkfehler bei der PIN-Prüfung.",
                "Errore di rete durante la verifica del PIN.",
            )
            .to_string()
        })?;

    match auth_resp.status() {
        StatusCode::OK => {}
        StatusCode::UNAUTHORIZED => {
            return Err(crate::i18n::pick6(
                "Code PIN incorrect.",
                "Incorrect PIN.",
                "Código PIN incorrecto.",
                "Código PIN incorreto.",
                "Falscher PIN-Code.",
                "Codice PIN errato.",
            )
            .to_string());
        }
        StatusCode::TOO_MANY_REQUESTS => {
            return Err(crate::i18n::pick6(
                "Trop de tentatives PIN sur le PC distant. Réessaie dans quelques instants.",
                "Too many PIN attempts on the remote PC. Try again shortly.",
                "Demasiados intentos de PIN en el PC remoto. Inténtalo en unos instantes.",
                "Muitas tentativas de PIN no PC remoto. Tente novamente em instantes.",
                "Zu viele PIN-Versuche auf dem entfernten PC. Bitte kurz warten.",
                "Troppi tentativi PIN sul PC remoto. Riprova tra qualche istante.",
            )
            .to_string());
        }
        _ => {
            return Err(crate::i18n::pick6(
                "Authentification refusée par le PC distant.",
                "Authentication rejected by remote PC.",
                "Autenticación rechazada por el PC remoto.",
                "Autenticação recusada pelo PC remoto.",
                "Authentifizierung vom entfernten PC abgelehnt.",
                "Autenticazione rifiutata dal PC remoto.",
            )
            .to_string());
        }
    }

    let auth_bytes = read_bounded_bytes(auth_resp, MAX_SMALL_JSON_BYTES).await?;
    let auth: RemoteAuthResponse = serde_json::from_slice(&auth_bytes).map_err(|_| {
        crate::i18n::pick6(
            "Réponse d'authentification invalide.",
            "Invalid authentication response.",
            "Respuesta de autenticación no válida.",
            "Resposta de autenticação inválida.",
            "Ungültige Authentifizierungsantwort.",
            "Risposta di autenticazione non valida.",
        )
        .to_string()
    })?;

    if auth.token.trim().is_empty() {
        return Err(crate::i18n::pick6(
            "Jeton de session vide renvoyé par le PC distant.",
            "Empty session token returned by remote PC.",
            "El PC remoto devolvió un token de sesión vacío.",
            "Token de sessão vazio retornado pelo PC remoto.",
            "Leeres Sitzungs-Token vom entfernten PC erhalten.",
            "Token di sessione vuoto restituito dal PC remoto.",
        )
        .to_string());
    }
    if !auth.server_id.trim().is_empty() && auth.server_id.trim() != remote_sid {
        return Err(crate::i18n::pick6(
            "Identifiant de serveur incohérent.",
            "Inconsistent server identifier.",
            "Identificador de servidor inconsistente.",
            "Identificador de servidor inconsistente.",
            "Inkonsistente Server-Kennung.",
            "Identificativo del server incoerente.",
        )
        .to_string());
    }

    let clean_name: String = ping.server_name.trim().chars().take(48).collect();
    Ok(PeerAuthSuccess {
        normalized_url,
        server_id: remote_sid,
        server_name: if clean_name.is_empty() {
            "Zakiev Bridge".to_string()
        } else {
            clean_name
        },
        session_token: auth.token.trim().to_string(),
    })
}

/// Verifies that `origin` still belongs to the exact pinned `peer.server_id` via unauthenticated
/// `GET /api/ping` BEFORE transmitting any Bearer session token (`P2-2`, anti-DHCP token leak).
async fn verify_pinned_peer_identity(
    client: &Client,
    origin: &str,
    peer: &RemotePeerConfig,
    self_server_id: &str,
) -> Result<(), String> {
    let expected_sid = peer.server_id.trim();
    if expected_sid.is_empty() {
        return Err(crate::i18n::pick6(
            "Identifiant serveur absent — reconnecte ce PC dans Autres PC.",
            "Missing server identifier — reconnect this PC in Other PCs.",
            "Identificador de servidor ausente: vuelve a conectar este PC en Otros PC.",
            "Identificador do servidor ausente — reconecte este PC em Outros PCs.",
            "Server-Kennung fehlt — verbinde diesen PC unter Andere PCs neu.",
            "Identificativo server assente — riconnetti questo PC in Altri PC.",
        )
        .to_string());
    }
    let ping_resp = client
        .get(format!("{origin}/api/ping"))
        .send()
        .await
        .map_err(|_| {
            crate::i18n::pick6(
                "PC hors ligne ou injoignable sur le réseau local.",
                "PC offline or unreachable on the local network.",
                "PC sin conexión o inaccesible en la red local.",
                "PC offline ou inacessível na rede local.",
                "PC offline oder im lokalen Netzwerk nicht erreichbar.",
                "PC offline o irraggiungibile sulla rete locale.",
            )
            .to_string()
        })?;
    if !ping_resp.status().is_success() {
        return Err(format!("HTTP {}", ping_resp.status().as_u16()));
    }
    let ping_bytes = read_bounded_bytes(ping_resp, MAX_SMALL_JSON_BYTES).await?;
    let ping: RemotePingResponse = serde_json::from_slice(&ping_bytes).map_err(|_| {
        crate::i18n::pick6(
            "Réponse /api/ping invalide.",
            "Invalid /api/ping response.",
            "Respuesta /api/ping no válida.",
            "Resposta /api/ping inválida.",
            "Ungültige /api/ping-Antwort.",
            "Risposta /api/ping non valida.",
        )
        .to_string()
    })?;
    let remote_sid = ping.server_id.trim();
    if ping.app != "ZakievBridge" || remote_sid.is_empty() {
        return Err(crate::i18n::pick6(
            "Ce serveur n'est pas un Zakiev Bridge compatible.",
            "This server is not a compatible Zakiev Bridge.",
            "Este servidor no es un Zakiev Bridge compatible.",
            "Este servidor não é um Zakiev Bridge compatível.",
            "Dieser Server ist kein kompatibles Zakiev Bridge.",
            "Questo server non è un Zakiev Bridge compatibile.",
        )
        .to_string());
    }
    if remote_sid == self_server_id {
        return Err(crate::i18n::pick6(
            "Tu ne peux pas connecter ce PC à lui-même.",
            "You cannot connect this PC to itself.",
            "No puedes conectar este PC consigo mismo.",
            "Você não pode conectar este PC a si mesmo.",
            "Du kannst diesen PC nicht mit sich selbst verbinden.",
            "Non puoi connettere questo PC a se stesso.",
        )
        .to_string());
    }
    if remote_sid != expected_sid {
        return Err(crate::i18n::pick6(
            "Un autre PC répond à cette IP (serverId différent). Modifie l'adresse.",
            "Another PC responded at this IP (different serverId). Update the address.",
            "Otro PC respondió en esta IP (serverId distinto). Actualiza la dirección.",
            "Outro PC respondeu neste IP (serverId diferente). Atualize o endereço.",
            "Ein anderer PC antwortet unter dieser IP (andere serverId). Adresse aktualisieren.",
            "Un altro PC risponde a questo IP (serverId diverso). Aggiorna l'indirizzo.",
        )
        .to_string());
    }
    Ok(())
}

/// Fetches a configured remote peer's `/api/library` directly over the private LAN.
/// Strictly verifies `server_id` pinning via `/api/ping` BEFORE sending Bearer token (`P2-2`)
/// and never relays peer items to local `/api/library`.
pub async fn fetch_peer_library(
    client: &Client,
    peer: &RemotePeerConfig,
    self_server_id: &str,
) -> PeerRuntimeState {
    let token = dpapi_unprotect_base64(&peer.session_token_dpapi).unwrap_or_default();
    if token.trim().is_empty() {
        return PeerRuntimeState {
            online: false,
            auth_required: true,
            last_error: Some(
                crate::i18n::pick6(
                    "Session absente ou expirée — saisis le PIN pour reconnecter.",
                    "Session missing or expired — enter PIN to reconnect.",
                    "Sesión ausente o expirada: introduce el PIN para reconectar.",
                    "Sessão ausente ou expirada — digite o PIN para reconectar.",
                    "Sitzung fehlt oder abgelaufen — PIN zum Neuverbinden eingeben.",
                    "Sessione assente o scaduta — inserisci il PIN per riconnetterti.",
                )
                .to_string(),
            ),
            ..Default::default()
        };
    }

    let origin = match resolve_safe_peer_origin(&peer.base_url).await {
        Ok(o) => o,
        Err(e) => {
            return PeerRuntimeState {
                online: false,
                auth_required: false,
                last_error: Some(e),
                ..Default::default()
            };
        }
    };

    if let Err(e) = verify_pinned_peer_identity(client, &origin, peer, self_server_id).await {
        return PeerRuntimeState {
            online: false,
            auth_required: peer.server_id.trim().is_empty(),
            last_error: Some(e),
            ..Default::default()
        };
    }

    let resp = match client
        .get(format!("{origin}/api/library"))
        .bearer_auth(token.trim())
        .send()
        .await
    {
        Ok(r) => r,
        Err(_) => {
            return PeerRuntimeState {
                online: false,
                auth_required: false,
                last_error: Some(
                    crate::i18n::pick6(
                        "PC hors ligne ou injoignable sur le réseau local.",
                        "PC offline or unreachable on the local network.",
                        "PC sin conexión o inaccesible en la red local.",
                        "PC offline ou inacessível na rede local.",
                        "PC offline oder im lokalen Netzwerk nicht erreichbar.",
                        "PC offline o irraggiungibile sulla rete locale.",
                    )
                    .to_string(),
                ),
                ..Default::default()
            };
        }
    };

    if matches!(resp.status(), StatusCode::UNAUTHORIZED | StatusCode::FORBIDDEN) {
        return PeerRuntimeState {
            online: false,
            auth_required: true,
            last_error: Some(
                crate::i18n::pick6(
                    "Session révoquée ou PIN modifié — reconnecte ce PC.",
                    "Session revoked or PIN changed — reconnect this PC.",
                    "Sesión revocada o PIN cambiado: vuelve a conectar este PC.",
                    "Sessão revogada ou PIN alterado — reconecte este PC.",
                    "Sitzung widerrufen oder PIN geändert — verbinde diesen PC erneut.",
                    "Sessione revocata o PIN cambiato — riconnetti questo PC.",
                )
                .to_string(),
            ),
            ..Default::default()
        };
    }
    if !resp.status().is_success() {
        return PeerRuntimeState {
            online: false,
            auth_required: false,
            last_error: Some(format!("HTTP {}", resp.status().as_u16())),
            ..Default::default()
        };
    }

    let bytes = match read_bounded_bytes(resp, MAX_LIBRARY_JSON_BYTES).await {
        Ok(b) => b,
        Err(e) => {
            return PeerRuntimeState {
                online: false,
                auth_required: false,
                last_error: Some(e),
                ..Default::default()
            };
        }
    };

    let parsed: RemoteLibraryResponse = match serde_json::from_slice(&bytes) {
        Ok(p) => p,
        Err(_) => {
            return PeerRuntimeState {
                online: false,
                auth_required: false,
                last_error: Some(
                    crate::i18n::pick6(
                        "Réponse /api/library invalide.",
                        "Invalid /api/library response.",
                        "Respuesta /api/library no válida.",
                        "Resposta /api/library inválida.",
                        "Ungültige /api/library-Antwort.",
                        "Risposta /api/library non valida.",
                    )
                    .to_string(),
                ),
                ..Default::default()
            };
        }
    };

    let remote_sid = parsed.server_id.trim();
    if remote_sid.is_empty() || remote_sid == self_server_id || remote_sid != peer.server_id.trim()
    {
        return PeerRuntimeState {
            online: false,
            auth_required: false,
            last_error: Some(
                crate::i18n::pick6(
                    "Un autre PC répond à cette IP (serverId différent). Modifie l'adresse.",
                    "Another PC responded at this IP (different serverId). Update the address.",
                    "Otro PC respondió en esta IP (serverId distinto). Actualiza la dirección.",
                    "Outro PC respondeu neste IP (serverId diferente). Atualize o endereço.",
                    "Ein anderer PC antwortet unter dieser IP (andere serverId). Adresse aktualisieren.",
                    "Un altro PC risponde a questo IP (serverId diverso). Aggiorna l'indirizzo.",
                )
                .to_string(),
            ),
            ..Default::default()
        };
    }

    let items: Vec<PeerMediaItem> = parsed
        .items
        .into_iter()
        .take(MAX_PEER_ITEMS)
        .filter(|it| is_valid_item_id(&it.id))
        .map(|it| {
            let file_name: String = it.file_name.trim().chars().take(256).collect();
            let title: String = it.title.trim().chars().take(256).collect();
            let folder_name: String = it.folder_name.trim().chars().take(128).collect();
            let extension: String = it
                .extension
                .trim()
                .chars()
                .take(12)
                .collect::<String>()
                .to_ascii_uppercase();
            let drive_label = it
                .drive_label
                .map(|d| d.trim().chars().take(40).collect::<String>())
                .filter(|d| !d.is_empty());
            let subtitles: Vec<PublicSubtitleEntry> = it
                .subtitles
                .into_iter()
                .take(MAX_PEER_SUBTITLES_PER_ITEM)
                .filter(|s| s.index <= 32 && is_subtitle_extension(&s.extension))
                .map(|mut s| {
                    s.name = s.name.trim().chars().take(180).collect();
                    s.extension = s.extension.trim().to_ascii_lowercase();
                    s
                })
                .collect();
            let tmdb = it.tmdb.map(sanitize_tmdb_metadata);

            let (folder_parent, folder_gp) = match folder_name.split_once(" • ") {
                Some((gp, par)) => (Some(par), Some(gp)),
                None => (Some(folder_name.as_str()), None),
            };
            let parsed_q = parse_media_query_with_ancestors(&file_name, folder_parent, folder_gp);
            let (parsed_series_title, parsed_season, parsed_episode) = if parsed_q.is_episode() {
                (
                    Some(parsed_q.clean_title),
                    parsed_q.season,
                    parsed_q.episode,
                )
            } else {
                (None, None, None)
            };

            PeerMediaItem {
                id: it.id,
                file_name,
                title,
                folder_name,
                size_bytes: it.size_bytes,
                extension,
                added_at: it.added_at,
                is_available: it.is_available,
                drive_label,
                subtitles,
                tmdb,
                progress: it.progress,
                parsed_series_title,
                parsed_season,
                parsed_episode,
            }
        })
        .collect();

    PeerRuntimeState {
        online: true,
        auth_required: false,
        last_error: None,
        server_version: Some(parsed.version.trim().chars().take(24).collect()),
        items,
    }
}

pub enum StreamTokenError {
    AuthRequired(String),
    Other(String),
}

/// Requests an ephemeral stream token from a remote peer and returns the resolved private-IP
/// direct HTTP stream URL (`http://<ip>:<port>/api/stream/<id>?token=...`) for `libmpv`.
pub async fn request_peer_stream_url(
    client: &Client,
    peer: &RemotePeerConfig,
    remote_item_id: &str,
    self_server_id: &str,
) -> Result<(String, String), StreamTokenError> {
    if !is_valid_item_id(remote_item_id) {
        return Err(StreamTokenError::Other(
            crate::i18n::pick6(
                "Identifiant vidéo distant invalide.",
                "Invalid remote video identifier.",
                "Identificador de vídeo remoto no válido.",
                "Identificador de vídeo remoto inválido.",
                "Ungültige entfernte Video-Kennung.",
                "Identificativo video remoto non valido.",
            )
            .to_string(),
        ));
    }
    let token = dpapi_unprotect_base64(&peer.session_token_dpapi).unwrap_or_default();
    if token.trim().is_empty() {
        return Err(StreamTokenError::AuthRequired(
            crate::i18n::pick6(
                "Session expirée pour ce PC distant. Reconnecte-le dans Autres PC.",
                "Session expired for this remote PC. Reconnect it in Other PCs.",
                "Sesión expirada para este PC remoto. Vuelve a conectarlo en Otros PC.",
                "Sessão expirada para este PC remoto. Reconecte em Outros PCs.",
                "Sitzung für diesen PC abgelaufen. Verbinde ihn unter Andere PCs neu.",
                "Sessione scaduta per questo PC remoto. Riconnettilo in Altri PC.",
            )
            .to_string(),
        ));
    }
    let origin = resolve_safe_peer_origin(&peer.base_url)
        .await
        .map_err(StreamTokenError::Other)?;
    verify_pinned_peer_identity(client, &origin, peer, self_server_id)
        .await
        .map_err(StreamTokenError::Other)?;

    let resp = client
        .post(format!("{origin}/api/stream-token/{remote_item_id}"))
        .bearer_auth(token.trim())
        .send()
        .await
        .map_err(|_| {
            StreamTokenError::Other(
                crate::i18n::pick6(
                    "Impossible de joindre le PC distant pour démarrer la lecture.",
                    "Unable to reach the remote PC to start playback.",
                    "No se pudo conectar al PC remoto para iniciar la reproducción.",
                    "Não foi possível conectar ao PC remoto para iniciar a reprodução.",
                    "Entfernter PC zum Starten der Wiedergabe nicht erreichbar.",
                    "Impossibile raggiungere il PC remoto per avviare la riproduzione.",
                )
                .to_string(),
            )
        })?;

    if matches!(resp.status(), StatusCode::UNAUTHORIZED | StatusCode::FORBIDDEN) {
        return Err(StreamTokenError::AuthRequired(
            crate::i18n::pick6(
                "Session révoquée sur le PC distant. Reconnecte-le dans Autres PC.",
                "Session revoked on the remote PC. Reconnect it in Other PCs.",
                "Sesión revocada en el PC remoto. Vuelve a conectarlo en Otros PC.",
                "Sessão revogada no PC remoto. Reconecte em Outros PCs.",
                "Sitzung auf dem entfernten PC widerrufen. Verbinde ihn unter Andere PCs neu.",
                "Sessione revocata sul PC remoto. Riconnettilo in Altri PC.",
            )
            .to_string(),
        ));
    }
    if resp.status() == StatusCode::NOT_FOUND {
        return Err(StreamTokenError::Other(
            crate::i18n::pick6(
                "Vidéo introuvable sur le PC distant (actualise la bibliothèque).",
                "Video not found on remote PC (refresh the library).",
                "Vídeo no encontrado en el PC remoto (actualiza la biblioteca).",
                "Vídeo não encontrado no PC remoto (atualize a biblioteca).",
                "Video auf dem entfernten PC nicht gefunden (Bibliothek aktualisieren).",
                "Video non trovato sul PC remoto (aggiorna la libreria).",
            )
            .to_string(),
        ));
    }
    if !resp.status().is_success() {
        return Err(StreamTokenError::Other(
            crate::i18n::pick6(
                "Erreur PC distant (HTTP {code}).",
                "Remote PC error (HTTP {code}).",
                "Error del PC remoto (HTTP {code}).",
                "Erro do PC remoto (HTTP {code}).",
                "Fehler des entfernten PCs (HTTP {code}).",
                "Errore del PC remoto (HTTP {code}).",
            )
            .replace("{code}", &resp.status().as_u16().to_string()),
        ));
    }

    let bytes = read_bounded_bytes(resp, MAX_SMALL_JSON_BYTES)
        .await
        .map_err(StreamTokenError::Other)?;
    let parsed: RemoteStreamTokenResponse = serde_json::from_slice(&bytes).map_err(|_| {
        StreamTokenError::Other(
            crate::i18n::pick6(
                "Jeton de lecture distant invalide.",
                "Invalid remote stream token.",
                "Token de reproducción remoto no válido.",
                "Token de reprodução remoto inválido.",
                "Ungültiges entferntes Stream-Token.",
                "Token di riproduzione remoto non valido.",
            )
            .to_string(),
        )
    })?;
    if parsed.token.trim().is_empty() {
        return Err(StreamTokenError::Other(
            crate::i18n::pick6(
                "Jeton de lecture distant vide.",
                "Empty remote stream token.",
                "Token de reproducción remoto vacío.",
                "Token de reprodução remoto vazio.",
                "Leeres entferntes Stream-Token.",
                "Token di riproduzione remoto vuoto.",
            )
            .to_string(),
        ));
    }

    let stream_url = format!(
        "{origin}/api/stream/{remote_item_id}?token={}",
        urlencoding::encode(parsed.token.trim())
    );
    Ok((origin, stream_url))
}

pub fn cleanup_peer_subtitles_dir(data_dir: &Path) {
    let dir = data_dir.join("peer_subs");
    if !dir.exists() || is_reparse_point_or_symlink(&dir) {
        return;
    }
    if let Ok(entries) = std::fs::read_dir(&dir) {
        for entry in entries.flatten() {
            let p = entry.path();
            if !is_reparse_point_or_symlink(&p) && p.is_file() {
                let _ = std::fs::remove_file(p);
            }
        }
    }
}

/// Downloads a remote peer item's external subtitles into `%LOCALAPPDATA%\ZakievBridge\peer_subs\`
/// using Bearer auth so `libmpv` can load them cleanly without exposing the session token.
pub async fn download_peer_subtitles(
    client: &Client,
    data_dir: &Path,
    peer: &RemotePeerConfig,
    resolved_origin: &str,
    remote_item_id: &str,
    subtitles: &[PublicSubtitleEntry],
) -> Vec<String> {
    if subtitles.is_empty() || !is_valid_item_id(&peer.id) || !is_valid_item_id(remote_item_id) {
        return Vec::new();
    }
    let token = dpapi_unprotect_base64(&peer.session_token_dpapi).unwrap_or_default();
    if token.trim().is_empty() {
        return Vec::new();
    }

    let sub_dir = data_dir.join("peer_subs");
    if is_reparse_point_or_symlink(&sub_dir) {
        return Vec::new();
    }
    if std::fs::create_dir_all(&sub_dir).is_err() {
        return Vec::new();
    }
    cleanup_peer_subtitles_dir(data_dir);

    let mut local_paths: Vec<String> = Vec::new();
    for sub in subtitles.iter().take(MAX_PEER_SUBTITLES_PER_ITEM) {
        let ext = sub.extension.trim().to_ascii_lowercase();
        if sub.index > 32 || !is_subtitle_extension(&ext) {
            continue;
        }
        let url = format!("{resolved_origin}/api/subtitles/{remote_item_id}/{}", sub.index);
        let Ok(resp) = client.get(&url).bearer_auth(token.trim()).send().await else {
            continue;
        };
        if !resp.status().is_success() {
            continue;
        }
        let Ok(bytes) = read_bounded_bytes(resp, MAX_SUBTITLE_BYTES).await else {
            continue;
        };
        if bytes.is_empty() {
            continue;
        }
        let dest: PathBuf = sub_dir.join(format!("{}_{}_{}.{}", peer.id, remote_item_id, sub.index, ext));
        if is_reparse_point_or_symlink(&dest) {
            continue;
        }
        if tokio::fs::write(&dest, &bytes).await.is_ok() {
            local_paths.push(dest.to_string_lossy().to_string());
        }
    }
    local_paths
}

/// Pushes playback progress (`positionMs`, `durationMs`) back to the source peer PC's
/// `POST /api/progress/:id` endpoint so progress stays synced without polluting local `progress.json`.
pub async fn push_peer_progress(
    client: &Client,
    peer: &RemotePeerConfig,
    remote_item_id: &str,
    position_ms: u64,
    duration_ms: u64,
    self_server_id: &str,
) -> Result<(), String> {
    if !is_valid_item_id(remote_item_id) {
        return Err("Invalid remote item id".to_string());
    }
    let token = dpapi_unprotect_base64(&peer.session_token_dpapi).unwrap_or_default();
    if token.trim().is_empty() {
        return Err("Missing peer token".to_string());
    }
    let origin = resolve_safe_peer_origin(&peer.base_url).await?;
    verify_pinned_peer_identity(client, &origin, peer, self_server_id).await?;
    let resp = client
        .post(format!("{origin}/api/progress/{remote_item_id}"))
        .bearer_auth(token.trim())
        .json(&serde_json::json!({
            "positionMs": position_ms,
            "durationMs": duration_ms,
        }))
        .send()
        .await
        .map_err(|_| "Failed to push progress to remote peer".to_string())?;

    if resp.status().is_success() {
        Ok(())
    } else {
        Err(format!("Peer progress HTTP {}", resp.status().as_u16()))
    }
}

/// Builds the desktop UI peer summaries + visible remote `LocalUiMediaItem`s.
/// Strictly for local desktop WebView IPC — NEVER exposed by `lan_server.rs`!
pub fn build_peers_ui_payload(
    configs: &[RemotePeerConfig],
    runtime: &HashMap<String, PeerRuntimeState>,
) -> (Vec<UiPeerSummary>, Vec<LocalUiMediaItem>) {
    let mut summaries = Vec::with_capacity(configs.len());
    let mut peer_items = Vec::new();

    for cfg in configs {
        let rt = runtime.get(&cfg.id);
        let online = rt.map(|r| r.online).unwrap_or(false);
        let auth_required = rt.map(|r| r.auth_required).unwrap_or(false);
        let last_error = rt.and_then(|r| r.last_error.clone());
        let version = rt.and_then(|r| r.server_version.clone());
        let items_slice = rt.map(|r| r.items.as_slice()).unwrap_or(&[]);
        let item_count = items_slice.len();
        let online_item_count = items_slice.iter().filter(|i| i.is_available).count();

        summaries.push(UiPeerSummary {
            id: cfg.id.clone(),
            name: cfg.name.clone(),
            base_url: cfg.base_url.clone(),
            server_id: cfg.server_id.clone(),
            visible: cfg.visible,
            online,
            auth_required,
            last_error,
            item_count,
            online_item_count,
            version,
        });

        if cfg.visible && online {
            for it in items_slice {
                peer_items.push(LocalUiMediaItem {
                    id: make_peer_item_id(&cfg.id, &it.id),
                    file_path: String::new(),
                    file_name: it.file_name.clone(),
                    title: it.title.clone(),
                    folder_name: it.folder_name.clone(),
                    size_bytes: it.size_bytes,
                    extension: it.extension.clone(),
                    added_at: it.added_at,
                    is_available: it.is_available,
                    drive_label: it.drive_label.clone(),
                    subtitle_count: it.subtitles.len(),
                    tmdb: it.tmdb.clone(),
                    progress: it.progress.clone(),
                    parsed_series_title: it.parsed_series_title.clone(),
                    parsed_season: it.parsed_season,
                    parsed_episode: it.parsed_episode,
                    source_peer_id: Some(cfg.id.clone()),
                    source_peer_name: Some(cfg.name.clone()),
                });
            }
        }
    }

    (summaries, peer_items)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn composite_peer_id_roundtrips_and_blocks_injection() {
        let id = make_peer_item_id("peer1234abcd", "a1b2c3d4e5f67890");
        assert_eq!(id, "peer:peer1234abcd:a1b2c3d4e5f67890");
        assert_eq!(
            parse_peer_item_id(&id),
            Some(("peer1234abcd", "a1b2c3d4e5f67890"))
        );
        // Local IDs and malformed IDs must never parse as peer IDs
        assert_eq!(parse_peer_item_id("a1b2c3d4e5f67890"), None);
        assert_eq!(parse_peer_item_id("peer:../evil:1234"), None);
        assert_eq!(parse_peer_item_id("peer:ok:../etc/passwd"), None);
        assert_eq!(parse_peer_item_id("peer:ok:a:b"), None);
        assert_eq!(parse_peer_item_id("peer::1234"), None);
        // Local is_valid_item_id rejects ':' so peer IDs can never hit local LAN routes
        assert!(!is_valid_item_id(&id));
    }

    #[test]
    fn normalize_peer_url_enforces_private_lan_only() {
        assert_eq!(
            normalize_peer_url("192.168.1.42").unwrap(),
            "http://192.168.1.42:8765"
        );
        assert_eq!(
            normalize_peer_url("http://192.168.1.42:8765/").unwrap(),
            "http://192.168.1.42:8765"
        );
        assert_eq!(
            normalize_peer_url("http://10.0.0.5:9000").unwrap(),
            "http://10.0.0.5:9000"
        );
        assert_eq!(
            normalize_peer_url("pc-salon.local").unwrap(),
            "http://pc-salon.local:8765"
        );
        assert_eq!(
            normalize_peer_url("http://localhost:8765").unwrap(),
            "http://localhost:8765"
        );

        // Public IPs, public domains, credentials, query/path injection MUST fail
        assert!(normalize_peer_url("http://8.8.8.8:8765").is_err());
        assert!(normalize_peer_url("https://evil.example.com:8765").is_err());
        assert!(normalize_peer_url("http://user:pass@192.168.1.42:8765").is_err());
        assert!(normalize_peer_url("http://192.168.1.42:8765/api/library").is_err());
        assert!(normalize_peer_url("http://192.168.1.42:8765?foo=bar").is_err());
        assert!(normalize_peer_url("file:///C:/Windows/System32").is_err());
    }

    #[test]
    fn build_peers_ui_payload_respects_visibility_and_online_state() {
        let cfg_visible_online = RemotePeerConfig {
            id: "p1".to_string(),
            name: "PC Salon".to_string(),
            base_url: "http://192.168.1.42:8765".to_string(),
            server_id: "srv1".to_string(),
            visible: true,
            session_token_dpapi: String::new(),
            added_at: 1,
        };
        let cfg_hidden_online = RemotePeerConfig {
            id: "p2".to_string(),
            name: "PC Bureau".to_string(),
            base_url: "http://192.168.1.43:8765".to_string(),
            server_id: "srv2".to_string(),
            visible: false,
            session_token_dpapi: String::new(),
            added_at: 2,
        };
        let sample_item = PeerMediaItem {
            id: "item1234".to_string(),
            file_name: "Matrix.mkv".to_string(),
            title: "Matrix".to_string(),
            folder_name: "Films".to_string(),
            size_bytes: 1024,
            extension: "MKV".to_string(),
            added_at: 10,
            is_available: true,
            drive_label: Some("Disque D:".to_string()),
            subtitles: Vec::new(),
            tmdb: None,
            progress: None,
            parsed_series_title: None,
            parsed_season: None,
            parsed_episode: None,
        };
        let mut rt = HashMap::new();
        rt.insert(
            "p1".to_string(),
            PeerRuntimeState {
                online: true,
                items: vec![sample_item.clone()],
                ..Default::default()
            },
        );
        rt.insert(
            "p2".to_string(),
            PeerRuntimeState {
                online: true,
                items: vec![sample_item],
                ..Default::default()
            },
        );

        let (summaries, ui_items) =
            build_peers_ui_payload(&[cfg_visible_online, cfg_hidden_online], &rt);
        assert_eq!(summaries.len(), 2);
        assert_eq!(ui_items.len(), 1, "Hidden peer items must not be emitted into grid");
        assert_eq!(ui_items[0].id, "peer:p1:item1234");
        assert_eq!(ui_items[0].source_peer_id.as_deref(), Some("p1"));
        assert_eq!(ui_items[0].source_peer_name.as_deref(), Some("PC Salon"));
        assert!(ui_items[0].file_path.is_empty());
    }
}
