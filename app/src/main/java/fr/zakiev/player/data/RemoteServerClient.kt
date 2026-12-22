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
import java.net.InetAddress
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
    data class Ok(val token: String) : AuthTokenResult()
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
        return ServerConnectionConfig(
            baseUrl = validUrl,
            hasPin = hasPin,
            serverName = plainPrefs.getString(KEY_SERVER_NAME, "").orEmpty(),
        )
    }

    fun saveConfig(baseUrl: String, pin: String, serverName: String = "", sessionToken: String? = null) {
        val normalized = NetBounds.normalizeAndValidateServerBaseUrl(baseUrl) ?: return
        val cleanPin = pin.trim()
        val cleanName = serverName.trim().take(48).ifBlank { _config.value.serverName }
        plainPrefs.edit()
            .putString(KEY_BASE_URL, normalized)
            .putString(KEY_SERVER_NAME, cleanName)
            .apply()
        secretPrefs.putString(KEY_PIN, cleanPin)
        if (sessionToken != null) {
            cachedSessionToken = sessionToken
            secretPrefs.putString(KEY_SESSION_TOKEN, sessionToken)
        }
        _config.value = ServerConnectionConfig(
            baseUrl = normalized,
            hasPin = cleanPin.isNotBlank(),
            serverName = cleanName,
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
                socket.soTimeout = 350
                val probe = DISCOVERY_PROBE.toByteArray(Charsets.UTF_8)
                val packet = DatagramPacket(
                    probe,
                    probe.size,
                    InetAddress.getByName("255.255.255.255"),
                    DISCOVERY_UDP_PORT,
                )
                socket.send(packet)

                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(1024)
                while (System.currentTimeMillis() < deadline && found.size < MAX_DISCOVERED_SERVERS) {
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
                        if (token.isNotBlank()) {
                            AuthTokenResult.Ok(token)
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

    private fun ensureSessionToken(baseUrl: String, explicitPin: String? = null, forceRefresh: Boolean = false): AuthTokenResult {
        val currentCfg = _config.value
        val sameServer = baseUrl == currentCfg.baseUrl
        val existingToken = cachedSessionToken ?: secretPrefs.getString(KEY_SESSION_TOKEN).also {
            cachedSessionToken = it
        }
        if (!forceRefresh && explicitPin == null && sameServer && existingToken.isNotBlank()) {
            return AuthTokenResult.Ok(existingToken)
        }
        val pinToUse = (explicitPin ?: if (sameServer) secretPrefs.getString(KEY_PIN) else "").trim()
        val authRes = authenticateForToken(baseUrl, pinToUse)
        if (authRes is AuthTokenResult.Ok && sameServer) {
            cachedSessionToken = authRes.token
            secretPrefs.putString(KEY_SESSION_TOKEN, authRes.token)
        }
        return authRes
    }

    suspend fun fetchLibrary(
        baseUrlOverride: String? = null,
        pinOverride: String? = null,
    ): RemoteLibraryResult = withContext(Dispatchers.IO) {
        val cfg = _config.value
        val rawUrl = baseUrlOverride ?: cfg.baseUrl
        val baseUrl = normalizeBaseUrl(rawUrl)
            ?: return@withContext RemoteLibraryResult.NetworkError(context.getString(R.string.server_err_invalid_bridge_addr))

        val firstAuth = ensureSessionToken(baseUrl, explicitPin = pinOverride, forceRefresh = pinOverride != null)
        val token = when (firstAuth) {
            is AuthTokenResult.Ok -> firstAuth.token
            is AuthTokenResult.Rejected -> return@withContext RemoteLibraryResult.AuthError(firstAuth.message)
            is AuthTokenResult.Network -> return@withContext RemoteLibraryResult.NetworkError(firstAuth.message)
        }

        val firstTry = fetchLibraryWithToken(baseUrl, token)
        if (firstTry is RemoteLibraryResult.AuthError && pinOverride == null && baseUrl == cfg.baseUrl) {
            // Token may have expired: transparently re-authenticate once with stored encrypted PIN
            val reAuth = ensureSessionToken(baseUrl, explicitPin = null, forceRefresh = true)
            if (reAuth is AuthTokenResult.Ok) {
                return@withContext fetchLibraryWithToken(baseUrl, reAuth.token)
            }
        }

        if (firstTry is RemoteLibraryResult.Success && baseUrlOverride != null && pinOverride != null) {
            saveConfig(baseUrl, pinOverride, firstTry.serverName, token)
        } else if (firstTry is RemoteLibraryResult.Success &&
            firstTry.serverName.isNotBlank() &&
            firstTry.serverName != cfg.serverName &&
            baseUrl == cfg.baseUrl
        ) {
            plainPrefs.edit().putString(KEY_SERVER_NAME, firstTry.serverName.take(48)).apply()
            _config.value = _config.value.copy(serverName = firstTry.serverName.take(48))
        }
        firstTry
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

        runCatching {
            val conn = openNoRedirectConnection("${cfg.baseUrl}/api/progress/$remoteItemId", "POST", 4000, 4000).apply {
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
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadRemoteSubtitleToCache(url: String, fileName: String): File? = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.isConfigured || !NetBounds.isSameOrigin(url, cfg.baseUrl)) return@withContext null
        val auth = ensureSessionToken(cfg.baseUrl)
        val bearer = (auth as? AuthTokenResult.Ok)?.token ?: return@withContext null

        runCatching {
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
                if (conn.responseCode in 200..299) {
                    if (conn.contentLengthLong > MAX_SUBTITLE_BYTES) return@runCatching null
                    conn.inputStream.use { input ->
                        tmpFile.outputStream().use { output ->
                            NetBounds.copyToBounded(input, output, MAX_SUBTITLE_BYTES)
                        }
                    }
                    if (!tmpFile.renameTo(outFile)) {
                        tmpFile.copyTo(outFile, overwrite = true)
                        tmpFile.delete()
                    }
                    outFile
                } else {
                    null
                }
            } finally {
                conn.disconnect()
                if (tmpFile.exists()) tmpFile.delete()
            }
        }.getOrNull()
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

        return MediaMetadata(
            mediaKey = mediaKey,
            tmdbId = t.optInt("tmdbId", 0),
            isEpisode = t.optBoolean("isEpisode", false),
            title = t.optString("title", "").take(200),
            originalTitle = optCleanString("originalTitle"),
            episodeTitle = optCleanString("episodeTitle"),
            seasonNumber = if (t.isNull("seasonNumber")) null else t.optInt("seasonNumber"),
            episodeNumber = if (t.isNull("episodeNumber")) null else t.optInt("episodeNumber"),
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
        private const val KEY_PIN = "pin"
        private const val KEY_SESSION_TOKEN = "session_token"
    }
}
