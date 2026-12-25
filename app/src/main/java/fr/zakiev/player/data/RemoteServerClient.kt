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
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Locale

sealed class RemoteLibraryResult {
    data class Success(
        val serverName: String,
        val version: String,
        val items: List<RemoteMediaItem>,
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
            cachedSessionToken = sessionToken
            secretPrefs.putString(KEY_SESSION_TOKEN, sessionToken)
        }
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
        plainPrefs.edit().clear().apply()
        secretPrefs.clear()
        cachedSessionToken = ""
        _config.value = ServerConnectionConfig()
    }

    fun normalizeBaseUrl(raw: String): String? = NetBounds.normalizeAndValidateServerBaseUrl(raw)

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
                        val key = "$host:$port"
                        found[key] = DiscoveredServer(
                            host = host,
                            port = port,
                            serverName = json.optString("serverName", "Zakiev Bridge").trim().take(48).ifBlank { "Zakiev Bridge" },
                            version = json.optString("version", "").trim().take(24),
                            requiresPin = json.optBoolean("requiresPin", true),
                            serverId = json.optString("serverId", "").trim().take(64),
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
                    429 -> AuthTokenResult.Rejected(context.getString(R.string.server_err_pin_rate_limit))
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

    private fun ensureSessionToken(
        baseUrl: String,
        explicitPin: String? = null,
        forceRefresh: Boolean = false,
        allowStoredPinAcrossIpChange: Boolean = false,
    ): AuthTokenResult {
        val currentCfg = _config.value
        val sameServer = baseUrl == currentCfg.baseUrl
        val cleanExplicitPin = explicitPin?.trim()?.takeIf { it.isNotEmpty() }
        val existingToken = cachedSessionToken ?: secretPrefs.getString(KEY_SESSION_TOKEN).also {
            cachedSessionToken = it
        }
        if (!forceRefresh && cleanExplicitPin == null && sameServer && existingToken.isNotBlank()) {
            return AuthTokenResult.Ok(existingToken, persistentSession = currentCfg.persistentSession, serverId = currentCfg.serverId)
        }

        // If the server switched identity (DHCP/ARP spoofing on shared Wi-Fi), NEVER auto-resend stored PIN!
        if (cleanExplicitPin == null && sameServer && currentCfg.serverId.isNotBlank()) {
            val livePing = pingBlocking(baseUrl)
            if (livePing != null && livePing.serverId.isNotBlank() && livePing.serverId != currentCfg.serverId) {
                return AuthTokenResult.Rejected(context.getString(R.string.server_err_identity_changed))
            }
        }

        val storedPin = if (sameServer || allowStoredPinAcrossIpChange) {
            secretPrefs.getString(KEY_PIN).trim()
        } else {
            ""
        }
        val pinToUse = cleanExplicitPin ?: storedPin
        if (pinToUse.isEmpty()) {
            // Persistent-session clients no longer store the PIN: ask user to re-pair once if revoked
            return AuthTokenResult.Rejected(context.getString(R.string.server_err_session_expired))
        }

        val authRes = authenticateForToken(baseUrl, pinToUse)
        if (authRes is AuthTokenResult.Ok && sameServer) {
            cachedSessionToken = authRes.token
            secretPrefs.putString(KEY_SESSION_TOKEN, authRes.token)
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
        return authRes
    }

    suspend fun fetchLibrary(
        baseUrlOverride: String? = null,
        pinOverride: String? = null,
        expectedServerId: String? = null,
    ): RemoteLibraryResult = withContext(Dispatchers.IO) {
        val cfg = _config.value
        val rawUrl = baseUrlOverride ?: cfg.baseUrl
        val baseUrl = normalizeBaseUrl(rawUrl)
            ?: return@withContext RemoteLibraryResult.NetworkError(context.getString(R.string.server_err_invalid_bridge_addr))

        val isExplicitConnect = baseUrlOverride != null
        val cleanPinOverride = pinOverride?.trim()?.takeIf { it.isNotEmpty() }
        // If user clicked Connect leaving PIN blank on a saved persistent session with same IP/serverId, try existing session token first!
        val reuseSavedTokenOnReconnect = isExplicitConnect &&
            cleanPinOverride == null &&
            (baseUrl == cfg.baseUrl || (!expectedServerId.isNullOrBlank() && expectedServerId == cfg.serverId)) &&
            (cachedSessionToken ?: secretPrefs.getString(KEY_SESSION_TOKEN)).isNotBlank()

        val firstAuth = if (reuseSavedTokenOnReconnect) {
            AuthTokenResult.Ok(
                token = (cachedSessionToken ?: secretPrefs.getString(KEY_SESSION_TOKEN)),
                persistentSession = cfg.persistentSession,
                serverId = expectedServerId?.ifBlank { cfg.serverId } ?: cfg.serverId,
            )
        } else {
            ensureSessionToken(
                baseUrl = baseUrl,
                explicitPin = cleanPinOverride,
                forceRefresh = cleanPinOverride != null,
                allowStoredPinAcrossIpChange = isExplicitConnect && cleanPinOverride == null,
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
                allowStoredPinAcrossIpChange = isExplicitConnect,
            )
            if (reAuth is AuthTokenResult.Ok) {
                activeAuth = reAuth
                result = fetchLibraryWithToken(baseUrl, reAuth.token)
            } else if (reAuth is AuthTokenResult.Rejected) {
                return@withContext RemoteLibraryResult.AuthError(reAuth.message)
            }
        }

        if (result is RemoteLibraryResult.Success) {
            val discoveredServerId = expectedServerId?.ifBlank { null }
                ?: activeAuth.serverId.ifBlank { null }
                ?: if (cfg.serverId.isBlank() && baseUrl == cfg.baseUrl) {
                    pingBlocking(baseUrl)?.serverId?.ifBlank { null }
                } else {
                    null
                }
            if (isExplicitConnect) {
                val pinToPersist = cleanPinOverride ?: secretPrefs.getString(KEY_PIN)
                saveConfig(
                    baseUrl = baseUrl,
                    pin = pinToPersist,
                    serverName = result.serverName,
                    sessionToken = activeAuth.token,
                    serverId = discoveredServerId ?: cfg.serverId,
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
                        val itemsArr = json.optJSONArray("items") ?: JSONArray()
                        val items = buildList {
                            for (i in 0 until itemsArr.length()) {
                                val obj = itemsArr.optJSONObject(i) ?: continue
                                parseRemoteItem(obj)?.let { add(it) }
                            }
                        }
                        RemoteLibraryResult.Success(serverName, version, items)
                    }
                    401, 403 -> RemoteLibraryResult.AuthError(context.getString(R.string.server_err_session_expired))
                    429 -> RemoteLibraryResult.AuthError(context.getString(R.string.server_err_too_many_requests))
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
     */
    suspend fun requestStreamToken(remoteItemId: String): String? = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.isConfigured || !NetBounds.isValidRemoteItemId(remoteItemId)) return@withContext null

        val auth = ensureSessionToken(cfg.baseUrl)
        val bearer = (auth as? AuthTokenResult.Ok)?.token ?: return@withContext null

        val first = fetchStreamTokenOnce(cfg.baseUrl, remoteItemId, bearer)
        if (first != null) return@withContext first

        val retryAuth = ensureSessionToken(cfg.baseUrl, forceRefresh = true)
        val retryBearer = (retryAuth as? AuthTokenResult.Ok)?.token ?: return@withContext null
        fetchStreamTokenOnce(cfg.baseUrl, remoteItemId, retryBearer)
    }

    private fun fetchStreamTokenOnce(baseUrl: String, remoteItemId: String, bearer: String): String? = runCatching {
        val conn = openNoRedirectConnection("$baseUrl/api/stream-token/$remoteItemId", "POST", 4000, 4000).apply {
            doOutput = true
            setRequestProperty("Authorization", "Bearer $bearer")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.use { NetBounds.readTextBounded(it, MAX_SMALL_JSON_BYTES) }
                JSONObject(body).optString("token").trim().takeIf { it.isNotBlank() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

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
    ): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        instanceFollowRedirects = false
        setRequestProperty("X-Zakiev-Api-Version", CLIENT_API_VERSION.toString())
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
