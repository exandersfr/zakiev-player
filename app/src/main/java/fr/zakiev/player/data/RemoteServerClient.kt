package fr.zakiev.player.data

import android.content.Context
import fr.zakiev.player.R
import fr.zakiev.player.model.DiscoveredServer
import fr.zakiev.player.model.MediaMetadata
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.RemoteSubtitleItem
import fr.zakiev.player.model.ServerConnectionConfig
import fr.zakiev.player.model.ServerPingInfo
import fr.zakiev.player.util.NetBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

sealed class RemoteLibraryResult {
    data class Success(
        val serverName: String,
        val version: String,
        val items: List<RemoteMediaItem>,
        val serverTimeSecs: Long = 0L,
    ) : RemoteLibraryResult()

    data class AuthError(val message: String) : RemoteLibraryResult()
    data class NetworkError(val message: String) : RemoteLibraryResult()
}

private sealed class AuthTokenResult {
    data class Ok(
        val token: String,
        val persistentSession: Boolean = false,
        val serverId: String = "",
    ) : AuthTokenResult()
    data class Rejected(val message: String) : AuthTokenResult()
    data class Network(val message: String) : AuthTokenResult()
}

/**
 * Hardened Zakiev Bridge LAN client:
 * - Encrypted PIN & session token storage via Android Keystore (SecurePrefs)
 * - Strict base URL validation (cleartext HTTP restricted to private LAN/Tailscale/loopback)
 * - No automatic HTTP redirects (anti-SSRF / anti-token leak)
 * - PIN exchanged via POST /api/auth for temporary HMAC session token (Authorization: Bearer)
 * - Per-item ephemeral stream tokens via POST /api/stream-token/:id (never static PIN in URLs)
 * - Bounded reads and strict TMDB image URL allowlist on remote metadata
 */
class RemoteServerClient(private val context: Context) {
    private val plainPrefs = context.getSharedPreferences(PREFS_META_NAME, Context.MODE_PRIVATE)
    private val secretPrefs = SecurePrefs(context, PREFS_SECRET_NAME)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<ServerConnectionConfig> = _config.asStateFlow()

    @Volatile
    private var cachedSessionToken: String? = null
    private val authMutex = Mutex()
    private val configEpoch = AtomicLong(0L)
    @Volatile
    private var authBlockedUntilUserAction: Boolean = false

    private fun loadConfig(): ServerConnectionConfig {
        val rawUrl = plainPrefs.getString(KEY_BASE_URL, "").orEmpty()
        val validUrl = NetBounds.normalizeAndValidateServerBaseUrl(rawUrl).orEmpty()
        val hasPin = secretPrefs.hasKey(KEY_PIN)
        val persistent = plainPrefs.getBoolean(KEY_PERSISTENT_SESSION, false)
        val hasSession = secretPrefs.hasKey(KEY_SESSION_TOKEN)
        return ServerConnectionConfig(
            baseUrl = validUrl,
            hasPin = hasPin || (persistent && hasSession),
            serverName = plainPrefs.getString(KEY_SERVER_NAME, "").orEmpty(),
            serverId = plainPrefs.getString(KEY_SERVER_ID, "").orEmpty(),
            persistentSession = persistent,
        )
    }

    fun saveConfig(
        baseUrl: String,
        pin: String,
        serverName: String = "",
        sessionToken: String? = null,
        serverId: String? = null,
        persistentSession: Boolean? = null,
    ) {
        val normalized = NetBounds.normalizeAndValidateServerBaseUrl(baseUrl) ?: return
        val cleanPin = pin.trim()
        val cleanName = serverName.trim().take(48).ifBlank { _config.value.serverName }
        val effectiveServerId = serverId?.trim()?.take(64)?.ifBlank { null }
            ?: if (normalized == _config.value.baseUrl) _config.value.serverId else ""
        val effectivePersistent = persistentSession ?: _config.value.persistentSession
        plainPrefs.edit()
            .putString(KEY_BASE_URL, normalized)
            .putString(KEY_SERVER_NAME, cleanName)
            .putString(KEY_SERVER_ID, effectiveServerId)
            .putBoolean(KEY_PERSISTENT_SESSION, effectivePersistent)
            .apply()
        // When connected to a v2.4.0+ Bridge issuing persistent DPAPI-backed sessions, stop storing the PIN on disk!
        if (effectivePersistent && !sessionToken.isNullOrBlank()) {
            secretPrefs.remove(KEY_PIN)
        } else if (cleanPin.isNotBlank()) {
            secretPrefs.putString(KEY_PIN, cleanPin)
        }
        if (sessionToken != null) {
            cachedSessionToken = sessionToken.takeIf { it.isNotBlank() }
            secretPrefs.putString(KEY_SESSION_TOKEN, sessionToken)
        }
        authBlockedUntilUserAction = false
        configEpoch.incrementAndGet()
        val hasSavedAuth = secretPrefs.hasKey(KEY_PIN) || (effectivePersistent && secretPrefs.hasKey(KEY_SESSION_TOKEN))
        _config.value = ServerConnectionConfig(
            baseUrl = normalized,
            hasPin = hasSavedAuth,
            serverName = cleanName,
            serverId = effectiveServerId,
            persistentSession = effectivePersistent,
        )
    }

    fun disconnect() {
        configEpoch.incrementAndGet()
        authBlockedUntilUserAction = false
        plainPrefs.edit().clear().apply()
        secretPrefs.clear()
        cachedSessionToken = null
        _config.value = ServerConnectionConfig()
    }

    fun normalizeBaseUrl(raw: String): String? = NetBounds.normalizeAndValidateServerBaseUrl(raw)

    /** Resolves `.local`/`.lan`/`.ts.net` to a validated private IP literal before passing to LibVLC (`NET-02`). */
    suspend fun resolveSafeStreamBaseUrl(rawBaseUrl: String): String? = withContext(Dispatchers.IO) {
        val normalized = normalizeBaseUrl(rawBaseUrl) ?: return@withContext null
        NetBounds.resolvePrivateLanUrl(normalized)
    }

    /**
     * Broadcasts a UDP discovery probe on local Wi-Fi (port 8766) to find Zakiev Bridge PCs.
     * Validates private LAN source addresses, port range, bounds count, and handles malformed packets safely.
     */
    suspend fun discoverLanServers(timeoutMs: Int = 1400): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, DiscoveredServer>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 300
                val probe = DISCOVERY_PROBE.toByteArray(Charsets.UTF_8)
                val broadcastTargets = LinkedHashSet<InetAddress>().apply {
                    add(InetAddress.getByName("255.255.255.255"))
                    runCatching {
                        val ifaces = NetworkInterface.getNetworkInterfaces()
                        while (ifaces != null && ifaces.hasMoreElements()) {
                            val iface = ifaces.nextElement()
                            if (!iface.isUp || iface.isLoopback) continue
                            for (ia in iface.interfaceAddresses) {
                                val bcast = ia.broadcast
                                if (bcast is Inet4Address && !bcast.isLoopbackAddress) {
                                    add(bcast)
                                }
                            }
                        }
                    }
                }
                fun sendProbes() {
                    for (target in broadcastTargets) {
                        runCatching {
                            socket.send(DatagramPacket(probe, probe.size, target, DISCOVERY_UDP_PORT))
                        }
                    }
                }
                sendProbes()
                var sentSecondWave = false
                val startMs = System.currentTimeMillis()
                val deadline = startMs + timeoutMs
                val buf = ByteArray(1024)
                while (System.currentTimeMillis() < deadline && found.size < MAX_DISCOVERED_SERVERS) {
                    if (!sentSecondWave && System.currentTimeMillis() - startMs >= 450L) {
                        sentSecondWave = true
                        sendProbes()
                    }
                    val reply = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(reply)
                        val addr = reply.address ?: continue
                        if (!NetBounds.isPrivateLanAddress(addr)) continue
                        val host = addr.hostAddress ?: continue
                        val text = String(reply.data, 0, reply.length, Charsets.UTF_8)
                        val json = runCatching { JSONObject(text) }.getOrNull() ?: continue
                        if (json.optString("app") != EXPECTED_SERVER_APP) continue
                        val port = json.optInt("port", 8765)
                        if (port !in 1..65535) continue
                        val srvId = json.optString("serverId", "").trim().take(64)
                        // Deduplicate per serverId or IP so one host cannot saturate discovery by varying port (`NET-05`)
                        val key = if (srvId.isNotBlank()) "id:$srvId" else "ip:$host"
                        found[key] = DiscoveredServer(
                            host = host,
                            port = port,
                            serverName = json.optString("serverName", "Zakiev Bridge").trim().take(48).ifBlank { "Zakiev Bridge" },
                            version = json.optString("version", "").trim().take(24),
                            requiresPin = json.optBoolean("requiresPin", true),
                            serverId = srvId,
                            apiVersion = json.optInt("apiVersion", 1),
                            minClientApiVersion = json.optInt("minClientApiVersion", 1),
                        )
                    } catch (_: SocketTimeoutException) {
                        // continue until deadline
                    } catch (_: Throwable) {
                        // Ignore malformed individual packets without aborting discovery
                    }
                }
            }
        }
        found.values.toList()
    }

    suspend fun ping(rawBaseUrl: String): ServerPingInfo? = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(rawBaseUrl) ?: return@withContext null
        runCatching {
            val conn = openNoRedirectConnection("$baseUrl/api/ping", "GET", 4500, 4500)
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_SMALL_JSON_BYTES) }
                    val json = JSONObject(body)
                    if (json.optString("app") != EXPECTED_SERVER_APP) return@runCatching null
                    ServerPingInfo(
                        serverName = json.optString("serverName", "Zakiev Bridge").trim().take(48),
                        version = json.optString("version", "").trim().take(24),
                        requiresPin = json.optBoolean("requiresPin", true),
                        totalItems = json.optInt("totalItems", 0),
                        onlineItems = json.optInt("onlineItems", 0),
                        offlineItems = json.optInt("offlineItems", 0),
                        serverId = json.optString("serverId", "").trim().take(64),
                        apiVersion = json.optInt("apiVersion", 1),
                        minClientApiVersion = json.optInt("minClientApiVersion", 1),
                    )
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun authenticateForToken(baseUrl: String, pin: String): AuthTokenResult {
        return try {
            val conn = openNoRedirectConnection("$baseUrl/api/auth", "POST", 4500, 5000).apply {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                val payload = JSONObject().put("pin", pin).toString()
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                when (conn.responseCode) {
                    in 200..299 -> {
                        val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_SMALL_JSON_BYTES) }
                        val json = JSONObject(body)
                        val token = json.optString("token").trim()
                        val persistent = json.optBoolean("persistentSession", false)
                        val srvId = json.optString("serverId", "").trim().take(64)
                        if (token.isNotBlank()) {
                            AuthTokenResult.Ok(token, persistentSession = persistent, serverId = srvId)
                        } else {
                            AuthTokenResult.Rejected(context.getString(R.string.server_err_invalid_auth))
                        }
                    }
                    401, 403 -> AuthTokenResult.Rejected(context.getString(R.string.server_err_pin_required))
                    429 -> AuthTokenResult.Network(context.getString(R.string.server_err_pin_rate_limit))
                    else -> AuthTokenResult.Network(context.getString(R.string.server_err_http, conn.responseCode))
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            AuthTokenResult.Network(context.getString(R.string.server_err_unreachable_network))
        }
    }

    private fun pingBlocking(baseUrl: String): ServerPingInfo? = runCatching {
        val conn = openNoRedirectConnection("$baseUrl/api/ping", "GET", 3500, 3500)
        try {
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_SMALL_JSON_BYTES) }
                val json = JSONObject(body)
                if (json.optString("app") != EXPECTED_SERVER_APP) return@runCatching null
                ServerPingInfo(
                    serverName = json.optString("serverName", "Zakiev Bridge").trim().take(48),
                    version = json.optString("version", "").trim().take(24),
                    requiresPin = json.optBoolean("requiresPin", true),
                    totalItems = json.optInt("totalItems", 0),
                    onlineItems = json.optInt("onlineItems", 0),
                    offlineItems = json.optInt("offlineItems", 0),
                    serverId = json.optString("serverId", "").trim().take(64),
                    apiVersion = json.optInt("apiVersion", 1),
                    minClientApiVersion = json.optInt("minClientApiVersion", 1),
                )
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun readSavedSessionToken(): String {
        cachedSessionToken?.takeIf { it.isNotBlank() }?.let { return it }
        val loaded = secretPrefs.getString(KEY_SESSION_TOKEN)
        // Only cache non-empty tokens so transient Keystore failures do not poison the session (`SEC-02`)
        if (loaded.isNotBlank()) {
            cachedSessionToken = loaded
        }
        return loaded
    }

    private suspend fun ensureSessionToken(
        baseUrl: String,
        explicitPin: String? = null,
        forceRefresh: Boolean = false,
        userInitiated: Boolean = false,
    ): AuthTokenResult = authMutex.withLock {
        val startEpoch = configEpoch.get()
        val currentCfg = _config.value
        val sameServer = baseUrl == currentCfg.baseUrl
        val cleanExplicitPin = explicitPin?.trim()?.takeIf { it.isNotEmpty() }

        if (userInitiated || cleanExplicitPin != null) {
            authBlockedUntilUserAction = false
        }

        val existingToken = readSavedSessionToken()
        if (!forceRefresh && cleanExplicitPin == null && sameServer && existingToken.isNotBlank()) {
            return@withLock AuthTokenResult.Ok(
                existingToken,
                persistentSession = currentCfg.persistentSession,
                serverId = currentCfg.serverId,
            )
        }

        // After an auth rejection, never keep hammering Bridge from background ticks (`NET-03`)
        if (!userInitiated && cleanExplicitPin == null && authBlockedUntilUserAction) {
            return@withLock AuthTokenResult.Rejected(context.getString(R.string.server_err_session_expired))
        }

        // Strict identity verification before ever auto-sending a stored PIN (`NET-01`):
        // - NEVER send a stored PIN to a different URL than the saved baseUrl.
        // - If we know serverId, require ping to succeed and return the exact matching serverId.
        if (cleanExplicitPin == null) {
            if (!sameServer) {
                return@withLock AuthTokenResult.Rejected(context.getString(R.string.server_err_pin_required))
            }
            if (currentCfg.serverId.isNotBlank()) {
                val livePing = pingBlocking(baseUrl)
                    ?: return@withLock AuthTokenResult.Network(context.getString(R.string.server_err_unreachable_network))
                if (livePing.serverId.isBlank() || livePing.serverId != currentCfg.serverId) {
                    authBlockedUntilUserAction = true
                    return@withLock AuthTokenResult.Rejected(context.getString(R.string.server_err_identity_changed))
                }
            }
        }

        val storedPin = if (sameServer) secretPrefs.getString(KEY_PIN).trim() else ""
        val pinToUse = cleanExplicitPin ?: storedPin
        if (pinToUse.isEmpty()) {
            authBlockedUntilUserAction = true
            return@withLock AuthTokenResult.Rejected(context.getString(R.string.server_err_session_expired))
        }

        val authRes = authenticateForToken(baseUrl, pinToUse)
        if (authRes is AuthTokenResult.Rejected) {
            if (cleanExplicitPin == null) {
                authBlockedUntilUserAction = true
            }
            return@withLock authRes
        }
        // Guard against disconnect() racing while auth was in flight (`NET-06`)
        if (authRes is AuthTokenResult.Ok && sameServer && configEpoch.get() == startEpoch) {
            cachedSessionToken = authRes.token
            secretPrefs.putString(KEY_SESSION_TOKEN, authRes.token)
            authBlockedUntilUserAction = false
            if (authRes.persistentSession || (authRes.serverId.isNotBlank() && currentCfg.serverId.isBlank())) {
                saveConfig(
                    baseUrl = baseUrl,
                    pin = pinToUse,
                    serverName = currentCfg.serverName,
                    sessionToken = authRes.token,
                    serverId = authRes.serverId.ifBlank { currentCfg.serverId },
                    persistentSession = authRes.persistentSession || currentCfg.persistentSession,
                )
            }
        }
        authRes
    }

    suspend fun fetchLibrary(
        baseUrlOverride: String? = null,
        pinOverride: String? = null,
        expectedServerId: String? = null,
    ): RemoteLibraryResult = withContext(Dispatchers.IO) {
        val startEpoch = configEpoch.get()
        val cfg = _config.value
        val rawUrl = baseUrlOverride ?: cfg.baseUrl
        val baseUrl = normalizeBaseUrl(rawUrl)
            ?: return@withContext RemoteLibraryResult.NetworkError(context.getString(R.string.server_err_invalid_bridge_addr))

        val isExplicitConnect = baseUrlOverride != null
        val cleanPinOverride = pinOverride?.trim()?.takeIf { it.isNotEmpty() }
        val savedToken = readSavedSessionToken()
        // Only reuse saved Bearer across URL change if cfg.serverId is non-blank AND matches expectedServerId (`NET-01`).
        // Never reuse or send a stored PIN to a new URL!
        val canReuseSavedToken = isExplicitConnect &&
            cleanPinOverride == null &&
            savedToken.isNotBlank() &&
            (baseUrl == cfg.baseUrl || (cfg.serverId.isNotBlank() && !expectedServerId.isNullOrBlank() && expectedServerId == cfg.serverId))

        val firstAuth = if (canReuseSavedToken) {
            AuthTokenResult.Ok(
                token = savedToken,
                persistentSession = cfg.persistentSession,
                serverId = expectedServerId?.ifBlank { cfg.serverId } ?: cfg.serverId,
            )
        } else {
            ensureSessionToken(
                baseUrl = baseUrl,
                explicitPin = cleanPinOverride,
                forceRefresh = cleanPinOverride != null,
                userInitiated = isExplicitConnect,
            )
        }
        var activeAuth = when (firstAuth) {
            is AuthTokenResult.Ok -> firstAuth
            is AuthTokenResult.Rejected -> return@withContext RemoteLibraryResult.AuthError(firstAuth.message)
            is AuthTokenResult.Network -> return@withContext RemoteLibraryResult.NetworkError(firstAuth.message)
        }

        var result = fetchLibraryWithToken(baseUrl, activeAuth.token)
        if (result is RemoteLibraryResult.AuthError && cleanPinOverride == null) {
            val reAuth = ensureSessionToken(
                baseUrl = baseUrl,
                explicitPin = null,
                forceRefresh = true,
                userInitiated = isExplicitConnect,
            )
            if (reAuth is AuthTokenResult.Ok) {
                activeAuth = reAuth
                result = fetchLibraryWithToken(baseUrl, reAuth.token)
            } else if (reAuth is AuthTokenResult.Rejected) {
                return@withContext RemoteLibraryResult.AuthError(reAuth.message)
            } else if (reAuth is AuthTokenResult.Network) {
                return@withContext RemoteLibraryResult.NetworkError(reAuth.message)
            }
        }

        // Do not persist or revive config if disconnect() ran while fetchLibrary was in flight (`NET-06`)
        if (result is RemoteLibraryResult.Success && configEpoch.get() == startEpoch) {
            val discoveredServerId = expectedServerId?.ifBlank { null }
                ?: activeAuth.serverId.ifBlank { null }
                ?: if (cfg.serverId.isBlank() && baseUrl == cfg.baseUrl) {
                    pingBlocking(baseUrl)?.serverId?.ifBlank { null }
                } else {
                    null
                }
            if (isExplicitConnect) {
                val pinToPersist = cleanPinOverride ?: if (baseUrl == cfg.baseUrl) secretPrefs.getString(KEY_PIN) else ""
                // Pass discoveredServerId directly so an old serverId is never copied onto a new URL without ID (`NET-04`)
                saveConfig(
                    baseUrl = baseUrl,
                    pin = pinToPersist,
                    serverName = result.serverName,
                    sessionToken = activeAuth.token,
                    serverId = discoveredServerId,
                    persistentSession = activeAuth.persistentSession,
                )
            } else if (baseUrl == cfg.baseUrl) {
                val nameChanged = result.serverName.isNotBlank() && result.serverName != cfg.serverName
                val idAdopted = !discoveredServerId.isNullOrBlank() && cfg.serverId.isBlank()
                if (nameChanged || idAdopted) {
                    val newName = if (nameChanged) result.serverName.take(48) else cfg.serverName
                    val newId = if (idAdopted) discoveredServerId!! else cfg.serverId
                    plainPrefs.edit()
                        .putString(KEY_SERVER_NAME, newName)
                        .putString(KEY_SERVER_ID, newId)
                        .apply()
                    _config.value = _config.value.copy(serverName = newName, serverId = newId)
                }
            }
        }
        result
    }

    private fun fetchLibraryWithToken(baseUrl: String, token: String): RemoteLibraryResult {
        return try {
            val conn = openNoRedirectConnection("$baseUrl/api/library", "GET", 5000, 8000).apply {
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                when (conn.responseCode) {
                    in 200..299 -> {
                        val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_LIBRARY_JSON_BYTES) }
                        val json = JSONObject(body)
                        val minClientApi = json.optInt("minClientApiVersion", 1)
                        if (minClientApi > CLIENT_API_VERSION) {
                            return RemoteLibraryResult.NetworkError(context.getString(R.string.server_err_client_update_required))
                        }
                        val serverName = json.optString("serverName", "Zakiev Bridge").trim().take(48)
                        val version = json.optString("version", "").trim().take(24)
                        val serverTimeSecs = json.optLong("serverTimeSecs", 0L).coerceAtLeast(0L)
                        val itemsArr = json.optJSONArray("items") ?: JSONArray()
                        val items = buildList {
                            for (i in 0 until itemsArr.length()) {
                                val obj = itemsArr.optJSONObject(i) ?: continue
                                parseRemoteItem(obj)?.let { add(it) }
                            }
                        }
                        RemoteLibraryResult.Success(serverName, version, items, serverTimeSecs = serverTimeSecs)
                    }
                    401, 403 -> RemoteLibraryResult.AuthError(context.getString(R.string.server_err_session_expired))
                    // Treat 429 as NetworkError so it never triggers an automatic PIN re-auth loop (`NET-03`)
                    429 -> RemoteLibraryResult.NetworkError(context.getString(R.string.server_err_too_many_requests))
                    else -> RemoteLibraryResult.NetworkError(context.getString(R.string.server_err_http, conn.responseCode))
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            RemoteLibraryResult.NetworkError(context.getString(R.string.server_err_unreachable_network))
        }
    }

    /**
     * Requests a short-lived, single-item stream token for LibVLC playback so the PIN never appears in URLs.
     * Only re-authenticates on HTTP 401/403 (never on 429 or transient network errors, `NET-03`).
     */
    suspend fun requestStreamToken(remoteItemId: String): String? = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.isConfigured || !NetBounds.isValidRemoteItemId(remoteItemId)) return@withContext null

        val auth = ensureSessionToken(cfg.baseUrl)
        val bearer = (auth as? AuthTokenResult.Ok)?.token ?: return@withContext null

        val (firstToken, firstCode) = fetchStreamTokenOnce(cfg.baseUrl, remoteItemId, bearer)
        if (firstToken != null) return@withContext firstToken
        if (firstCode != 401 && firstCode != 403) return@withContext null

        val retryAuth = ensureSessionToken(cfg.baseUrl, forceRefresh = true)
        val retryBearer = (retryAuth as? AuthTokenResult.Ok)?.token ?: return@withContext null
        fetchStreamTokenOnce(cfg.baseUrl, remoteItemId, retryBearer).first
    }

    private fun fetchStreamTokenOnce(baseUrl: String, remoteItemId: String, bearer: String): Pair<String?, Int> = runCatching {
        val conn = openNoRedirectConnection("$baseUrl/api/stream-token/$remoteItemId", "POST", 4000, 4000).apply {
            doOutput = true
            setRequestProperty("Authorization", "Bearer $bearer")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code in 200..299) {
                val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_SMALL_JSON_BYTES) }
                val tok = JSONObject(body).optString("token").trim().takeIf { it.isNotBlank() }
                tok to code
            } else {
                null to code
            }
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(null to -1)

    suspend fun reportProgress(remoteItemId: String, positionMs: Long, durationMs: Long) = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.isConfigured || !NetBounds.isValidRemoteItemId(remoteItemId)) return@withContext
        val auth = ensureSessionToken(cfg.baseUrl)
        val bearer = (auth as? AuthTokenResult.Ok)?.token ?: return@withContext

        val code = postProgressOnce(cfg.baseUrl, remoteItemId, positionMs, durationMs, bearer)
        if (code == 401 || code == 403) {
            val retryAuth = ensureSessionToken(cfg.baseUrl, forceRefresh = true)
            val retryBearer = (retryAuth as? AuthTokenResult.Ok)?.token ?: return@withContext
            postProgressOnce(cfg.baseUrl, remoteItemId, positionMs, durationMs, retryBearer)
        }
    }

    private fun postProgressOnce(
        baseUrl: String,
        remoteItemId: String,
        positionMs: Long,
        durationMs: Long,
        bearer: String,
    ): Int = runCatching {
        val conn = openNoRedirectConnection("$baseUrl/api/progress/$remoteItemId", "POST", 4000, 4000).apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $bearer")
        }
        try {
            val payload = JSONObject()
                .put("positionMs", positionMs.coerceAtLeast(0L))
                .put("durationMs", durationMs.coerceAtLeast(0L))
                .toString()
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            // Drain response body so HttpURLConnection can reuse the keep-alive TCP socket
            runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { stream ->
                    val drain = ByteArray(1024)
                    while (stream.read(drain) > 0) { /* drain */ }
                }
            }
            code
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(-1)

    suspend fun downloadRemoteSubtitleToCache(url: String, fileName: String): File? = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.isConfigured || !NetBounds.isSameOrigin(url, cfg.baseUrl)) return@withContext null
        val auth = ensureSessionToken(cfg.baseUrl)
        val bearer = (auth as? AuthTokenResult.Ok)?.token ?: return@withContext null

        val (firstFile, firstCode) = downloadSubtitleOnce(url, fileName, bearer)
        if (firstFile != null) return@withContext firstFile
        if (firstCode == 401 || firstCode == 403) {
            val retryAuth = ensureSessionToken(cfg.baseUrl, forceRefresh = true)
            val retryBearer = (retryAuth as? AuthTokenResult.Ok)?.token ?: return@withContext null
            return@withContext downloadSubtitleOnce(url, fileName, retryBearer).first
        }
        null
    }

    private fun downloadSubtitleOnce(url: String, fileName: String, bearer: String): Pair<File?, Int> {
        return runCatching {
            val ext = fileName.substringAfterLast('.', "srt").lowercase(Locale.ROOT)
                .takeIf { it in SubtitleFinder.SUPPORTED_EXTENSIONS } ?: "srt"
            val safeBase = fileName.substringBeforeLast('.', fileName)
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .take(60)
                .ifBlank { "remote_sub" }
            val hash = NetBounds.sha256Hex(url.toByteArray(Charsets.UTF_8)).take(10)
            val dir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            SubtitleFinder.pruneSubtitleCache(dir)
            val tmpFile = File(dir, "remote_${safeBase}_${hash}.$ext.tmp")
            val outFile = File(dir, "remote_${safeBase}_${hash}.$ext")

            val conn = openNoRedirectConnection(url, "GET", 6000, 8000).apply {
                setRequestProperty("Authorization", "Bearer $bearer")
            }
            try {
                val code = conn.responseCode
                if (code in 200..299) {
                    if (conn.contentLengthLong > MAX_SUBTITLE_BYTES) return@runCatching (null to code)
                    conn.inputStream.use { input ->
                        tmpFile.outputStream().use { output ->
                            NetBounds.copyToBounded(input, output, MAX_SUBTITLE_BYTES)
                        }
                    }
                    if (!tmpFile.renameTo(outFile)) {
                        tmpFile.copyTo(outFile, overwrite = true)
                        tmpFile.delete()
                    }
                    outFile to code
                } else {
                    null to code
                }
            } finally {
                conn.disconnect()
                if (tmpFile.exists()) tmpFile.delete()
            }
        }.getOrDefault(null to -1)
    }

    private fun openNoRedirectConnection(
        url: String,
        method: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        // Resolve `.local`/`.lan`/`.ts.net` to validated private IP literal before opening cleartext HTTP (`NET-02`)
        // and bypass any system Wi-Fi HTTP proxy (`NET-07`) so PIN/Bearer never leak off-LAN.
        val safeUrl = NetBounds.resolvePrivateLanUrl(url)
            ?: throw IOException("Refusing non-private LAN host for cleartext HTTP")
        return (URL(safeUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            setRequestProperty("X-Zakiev-Api-Version", CLIENT_API_VERSION.toString())
        }
    }

    private fun parseRemoteItem(obj: JSONObject): RemoteMediaItem? {
        val id = obj.optString("id").trim()
        if (!NetBounds.isValidRemoteItemId(id)) return null
        val mediaKey = "remote:$id"
        val subsArr = obj.optJSONArray("subtitles")
        val subs = buildList {
            if (subsArr != null) {
                for (i in 0 until subsArr.length().coerceAtMost(32)) {
                    val s = subsArr.optJSONObject(i) ?: continue
                    val idx = s.optInt("index", i)
                    if (idx < 0 || idx > 64) continue
                    add(
                        RemoteSubtitleItem(
                            index = idx,
                            name = s.optString("name", context.getString(R.string.track_subtitle_numbered, i + 1)).take(120),
                            extension = s.optString("extension", "srt").take(10),
                        )
                    )
                }
            }
        }

        val tmdbObj = obj.optJSONObject("tmdb")
        val tmdbMeta = tmdbObj?.let { parseTmdbObject(mediaKey, it) }
        val progObj = obj.optJSONObject("progress")

        return RemoteMediaItem(
            id = id,
            fileName = obj.optString("fileName", "video").take(260),
            title = obj.optString("title", context.getString(R.string.remote_video_fallback)).take(200),
            folderName = obj.optString("folderName", "PC").take(120),
            folderId = obj.optString("folderId", "").take(64),
            sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
            extension = obj.optString("extension", "VID").take(12),
            isAvailable = obj.optBoolean("isAvailable", false),
            driveLabel = obj.optString("driveLabel").takeIf { it.isNotBlank() && it != "null" }?.take(32),
            subtitles = subs,
            tmdb = tmdbMeta,
            progressPositionMs = progObj?.optLong("positionMs", 0L)?.coerceAtLeast(0L) ?: 0L,
            progressDurationMs = progObj?.optLong("durationMs", 0L)?.coerceAtLeast(0L) ?: 0L,
            progressUpdatedAtSec = progObj?.optLong("updatedAt", 0L)?.coerceAtLeast(0L) ?: 0L,
            addedAtSec = obj.optLong("addedAt", 0L).coerceAtLeast(0L),
        )
    }

    private fun parseTmdbObject(mediaKey: String, t: JSONObject): MediaMetadata {
        fun stringList(key: String): List<String> {
            val arr = t.optJSONArray(key) ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length().coerceAtMost(10)) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.take(80)?.let { add(it) }
                }
            }
        }
        fun optCleanString(key: String): String? =
            t.optString(key).takeIf { it.isNotBlank() && it != "null" }?.take(240)
        fun optTmdbImage(key: String): String? =
            t.optString(key).trim().takeIf { NetBounds.isAllowedTmdbImageUrl(it) }

        val seasonNum = if (t.isNull("seasonNumber")) null else t.optInt("seasonNumber")
        val episodeNum = if (t.isNull("episodeNumber")) null else t.optInt("episodeNumber")
        val mediaType = t.optString("mediaType", "").trim().lowercase(Locale.ROOT)
        val isEpisode = t.optBoolean("isEpisode", false) || (mediaType == "tv" && seasonNum != null)

        return MediaMetadata(
            mediaKey = mediaKey,
            tmdbId = t.optInt("tmdbId", 0),
            isEpisode = isEpisode,
            title = t.optString("title", "").take(200),
            originalTitle = optCleanString("originalTitle"),
            episodeTitle = optCleanString("episodeTitle"),
            seasonNumber = seasonNum,
            episodeNumber = episodeNum,
            year = optCleanString("year")?.take(10),
            rating = if (t.isNull("rating")) null else t.optDouble("rating").takeIf { !it.isNaN() && it > 0.0 },
            runtimeMinutes = if (t.isNull("runtimeMinutes")) null else t.optInt("runtimeMinutes").takeIf { it > 0 },
            genres = stringList("genres"),
            overview = t.optString("overview", "").take(2500),
            director = optCleanString("director"),
            cast = stringList("cast"),
            posterUrl = optTmdbImage("posterUrl"),
            backdropUrl = optTmdbImage("backdropUrl"),
            stillUrl = optTmdbImage("stillUrl"),
        )
    }

    companion object {
        const val CLIENT_API_VERSION = 1
        const val DISCOVERY_UDP_PORT = 8766
        private const val DISCOVERY_PROBE = "ZAKIEV_BRIDGE_DISCOVER"
        private const val EXPECTED_SERVER_APP = "ZakievBridge"
        private const val MAX_DISCOVERED_SERVERS = 20

        private const val MAX_SMALL_JSON_BYTES = 64L * 1024L
        private const val MAX_LIBRARY_JSON_BYTES = 10L * 1024L * 1024L
        private const val MAX_SUBTITLE_BYTES = 10L * 1024L * 1024L

        private const val PREFS_META_NAME = "zakiev_bridge_meta_prefs"
        private const val PREFS_SECRET_NAME = "zakiev_bridge_secret_prefs"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_SERVER_NAME = "server_name"
        private const val KEY_SERVER_ID = "server_id"
        private const val KEY_PERSISTENT_SESSION = "persistent_session"
        private const val KEY_PIN = "pin"
        private const val KEY_SESSION_TOKEN = "session_token"
    }
}
