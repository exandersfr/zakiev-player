package fr.zakiev.player.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/**
 * Pure-Kotlin security validation and bounded I/O utilities (unit-testable on JVM).
 */
object NetBounds {

    private val GITHUB_REPO_REGEX = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})/[A-Za-z0-9._-]{1,100}$")
    private val REMOTE_ITEM_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")
    private val TMDB_IMAGE_PATH_REGEX = Regex("^/[A-Za-z0-9_.-]{1,120}$")
    private val TMDB_IMAGE_URL_REGEX = Regex("^https://image\\.tmdb\\.org/t/p/[a-zA-Z0-9_]{1,20}/[A-Za-z0-9_.-]{1,120}$")
    private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")

    private val ALLOWED_GITHUB_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    private val ALLOWED_EXTERNAL_HOSTS = setOf(
        "zakiev.fr",
        "www.zakiev.fr",
        "exanders.com",
        "www.exanders.com",
        "github.com",
        "www.github.com",
        "themoviedb.org",
        "www.themoviedb.org",
    )

    private val IPV6_HEX_COLON_REGEX = Regex("^[0-9a-f:]+$")

    fun isValidGitHubRepoSlug(repo: String): Boolean {
        if (!GITHUB_REPO_REGEX.matches(repo)) return false
        val parts = repo.split('/')
        if (parts.size != 2) return false
        val owner = parts[0]
        val name = parts[1]
        if (owner == "." || owner == ".." || name == "." || name == ".." || repo.contains("..")) return false
        return true
    }

    fun isAllowedGitHubDownloadUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (host !in ALLOWED_GITHUB_DOWNLOAD_HOSTS) return false
        if (uri.port != -1 && uri.port != 443) return false
        return true
    }

    fun isAllowedExternalHttpsUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (host !in ALLOWED_EXTERNAL_HOSTS) return false
        if (uri.port != -1 && uri.port != 443) return false
        return true
    }

    fun isAllowedTmdbImagePath(path: String?): Boolean {
        val clean = path?.trim() ?: return false
        if (clean.contains("..")) return false
        return TMDB_IMAGE_PATH_REGEX.matches(clean)
    }

    fun isAllowedTmdbImageUrl(rawUrl: String?): Boolean {
        val clean = rawUrl?.trim() ?: return false
        if (clean.contains("..")) return false
        return TMDB_IMAGE_URL_REGEX.matches(clean)
    }

    fun isValidRemoteItemId(id: String): Boolean = REMOTE_ITEM_ID_REGEX.matches(id)

    /**
     * Validates and normalizes a Zakiev Bridge server base URL.
     * Rejects userinfo, query, fragment, arbitrary paths, and invalid ports.
     * Cleartext HTTP is restricted strictly to private LAN / Tailscale CGNAT / loopback hosts.
     */
    fun normalizeAndValidateServerBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val candidate = run {
            val afterScheme = withScheme.substringAfter("://")
            val hasPort = if (afterScheme.startsWith("[")) {
                afterScheme.contains("]:")
            } else {
                afterScheme.contains(':')
            }
            val isExplicitHttps = withScheme.startsWith("https://", ignoreCase = true)
            if (!isExplicitHttps && !hasPort && !afterScheme.contains('/')) {
                "$withScheme:8765"
            } else {
                withScheme
            }
        }

        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        val path = uri.rawPath.orEmpty()
        if (path.isNotEmpty() && path != "/") return null
        val host = uri.host?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (host.isBlank()) return null
        val port = uri.port
        if (port != -1 && port !in 1..65535) return null

        if (scheme == "http" && !isPrivateLanOrLocalHost(host)) {
            return null
        }

        val portPart = if (port != -1) ":$port" else ""
        val formattedHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "$scheme://$formattedHost$portPart"
    }

    fun isPrivateLanAddress(addr: InetAddress): Boolean {
        if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress) return true
        if (addr is Inet4Address) {
            val b = addr.address
            val o0 = b[0].toInt() and 0xFF
            val o1 = b[1].toInt() and 0xFF
            // RFC 6598 / Tailscale CGNAT 100.64.0.0/10
            if (o0 == 100 && o1 in 64..127) return true
        }
        if (addr is Inet6Address) {
            val b = addr.address
            val first = b[0].toInt() and 0xFF
            // IPv6 Unique Local Address fc00::/7 (includes Tailscale fd7a::/16)
            if ((first and 0xFE) == 0xFC) return true
        }
        return false
    }

    fun isLiteralPrivateIp(host: String): Boolean {
        val clean = host.trim().lowercase(Locale.ROOT).trim('[', ']')
        val ipv4Parts = clean.split('.')
        if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
            val o0 = ipv4Parts[0].toInt()
            val o1 = ipv4Parts[1].toInt()
            return o0 == 10 ||
                o0 == 127 ||
                (o0 == 172 && o1 in 16..31) ||
                (o0 == 192 && o1 == 168) ||
                (o0 == 169 && o1 == 254) ||
                (o0 == 100 && o1 in 64..127)
        }
        if (clean == "::1") return true
        if (clean.contains(':') && IPV6_HEX_COLON_REGEX.matches(clean)) {
            val firstGroup = clean.substringBefore(':')
            val firstWord = if (firstGroup.length == 4) firstGroup.toIntOrNull(16) else null
            if (firstWord != null) {
                if ((firstWord and 0xFE00) == 0xFC00 || (firstWord and 0xFFC0) == 0xFE80) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Resolves `.local` / `.lan` / `.ts.net` / `localhost` hostnames on cleartext `http://` URLs
     * and verifies EVERY resolved IP passes [isPrivateLanAddress] before rewriting the URL to a
     * validated private IP literal (`NET-02`: prevents NXDOMAIN hijacking / public internet leaks).
     * Returns `null` if DNS fails or resolves to any public IP.
     */
    fun resolvePrivateLanUrl(
        rawUrl: String,
        resolver: (String) -> Array<InetAddress> = { host -> InetAddress.getAllByName(host) },
    ): String? {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme == "https") return rawUrl
        if (scheme != "http") return null
        if (uri.userInfo != null) return null
        val host = uri.host?.trim()?.lowercase(Locale.ROOT)?.trim('[', ']') ?: return null
        if (host.isBlank()) return null

        if (isLiteralPrivateIp(host)) {
            return rawUrl
        }
        if (!isPrivateLanOrLocalHost(host)) {
            return null
        }

        val resolved = runCatching { resolver(host) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        if (!resolved.all { isPrivateLanAddress(it) }) {
            return null
        }
        val chosen = resolved.firstOrNull { it is Inet4Address } ?: resolved.first()
        val ipLiteral = chosen.hostAddress?.substringBefore('%') ?: return null
        val formattedHost = if (ipLiteral.contains(':')) "[$ipLiteral]" else ipLiteral
        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        val pathPart = uri.rawPath.orEmpty()
        val queryPart = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "$scheme://$formattedHost$portPart$pathPart$queryPart"
    }

    fun isPrivateLanOrLocalHost(host: String): Boolean {
        val clean = host.trim().lowercase(Locale.ROOT).trim('[', ']')
        if (clean == "localhost" || clean.endsWith(".local") || clean.endsWith(".lan") || clean.endsWith(".ts.net")) {
            return true
        }
        return isLiteralPrivateIp(clean)
    }

    fun isSameOrigin(url: String, baseUrl: String): Boolean {
        val target = runCatching { URI(url) }.getOrNull() ?: return false
        val base = runCatching { URI(baseUrl) }.getOrNull() ?: return false
        val tScheme = target.scheme?.lowercase(Locale.ROOT) ?: return false
        val bScheme = base.scheme?.lowercase(Locale.ROOT) ?: return false
        if (tScheme != bScheme) return false
        if (!target.host.equals(base.host, ignoreCase = true)) return false
        val tPort = if (target.port == -1) defaultPort(tScheme) else target.port
        val bPort = if (base.port == -1) defaultPort(bScheme) else base.port
        return tPort == bPort && target.userInfo == null
    }

    private fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80

    @Throws(IOException::class)
    fun readBytesBounded(input: InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IOException("Response exceeds maximum allowed size ($maxBytes bytes)")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    @Throws(IOException::class)
    fun readTextBounded(input: InputStream, maxBytes: Long): String =
        String(readBytesBounded(input, maxBytes), Charsets.UTF_8)

    @Throws(IOException::class)
    fun copyToBounded(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        onBytesCopied: ((Long) -> Unit)? = null,
    ): Long {
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IOException("Stream exceeds maximum allowed size ($maxBytes bytes)")
            }
            output.write(buf, 0, read)
            onBytesCopied?.invoke(total)
        }
        return total
    }

    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    private fun bytesToHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return bytesToHex(digest.digest())
    }

    fun sha256Hex(bytes: ByteArray): String =
        bytesToHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /**
     * Parses a standard `sha256sum` file (`<64-hex>  <filename>` or `<64-hex> *<filename>`).
     * Returns map of lowercase basename -> lowercase 64-char hex sha256.
     */
    fun parseSha256Sums(content: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank() || line.startsWith("#")) return@forEach
            val firstSpace = line.indexOfFirst { it.isWhitespace() }
            if (firstSpace != 64) return@forEach
            val hash = line.substring(0, 64).lowercase(Locale.ROOT)
            if (!SHA256_HEX_REGEX.matches(hash)) return@forEach
            val fileName = line.substring(firstSpace).trim().trimStart('*')
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .lowercase(Locale.ROOT)
            if (fileName.isNotBlank()) {
                result[fileName] = hash
            }
        }
        return result
    }

    /**
     * Strips query/fragment from a URI string so ephemeral stream tokens are never persisted on disk.
     */
    fun stripQueryAndFragment(uriString: String): String {
        val cutQuery = uriString.substringBefore('?')
        return cutQuery.substringBefore('#')
    }

    /**
     * Strips query/fragment ONLY for HTTP/HTTPS URLs so SAF content:// URIs carrying query IDs stay intact.
     */
    fun stripQueryAndFragmentIfHttp(uriString: String): String {
        return if (uriString.startsWith("http://", ignoreCase = true) ||
            uriString.startsWith("https://", ignoreCase = true)
        ) {
            stripQueryAndFragment(uriString)
        } else {
            uriString
        }
    }
}
