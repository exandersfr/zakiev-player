package fr.zakiev.player

import fr.zakiev.player.util.NetBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class NetBoundsSecurityTest {

    @Test
    fun validatesGitHubRepoSlugStrictly() {
        assertTrue(NetBounds.isValidGitHubRepoSlug("exandersfr/zakiev-player"))
        assertTrue(NetBounds.isValidGitHubRepoSlug("user-1/repo.name_2"))
        assertFalse(NetBounds.isValidGitHubRepoSlug("exandersfr/../other"))
        assertFalse(NetBounds.isValidGitHubRepoSlug("exandersfr/zakiev?x=1"))
        assertFalse(NetBounds.isValidGitHubRepoSlug("exandersfr/zakiev#frag"))
        assertFalse(NetBounds.isValidGitHubRepoSlug("only-owner"))
        assertFalse(NetBounds.isValidGitHubRepoSlug("a/b/c"))
    }

    @Test
    fun enforcesGitHubDownloadAllowlist() {
        assertTrue(
            NetBounds.isAllowedGitHubDownloadUrl(
                "https://github.com/exandersfr/zakiev-player/releases/download/v1.3.0/ZakievPlayer.apk"
            )
        )
        assertTrue(
            NetBounds.isAllowedGitHubDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-2e65be/abc"
            )
        )
        assertTrue(
            NetBounds.isAllowedGitHubDownloadUrl(
                "https://release-assets.githubusercontent.com/abc"
            )
        )
        assertFalse(NetBounds.isAllowedGitHubDownloadUrl("http://github.com/exandersfr/zakiev-player"))
        assertFalse(NetBounds.isAllowedGitHubDownloadUrl("https://evil.com/github.com/x.apk"))
        assertFalse(NetBounds.isAllowedGitHubDownloadUrl("https://user:pass@github.com/a/b"))
        assertFalse(NetBounds.isAllowedGitHubDownloadUrl("javascript:alert(1)"))
    }

    @Test
    fun enforcesTmdbImageAllowlist() {
        assertTrue(NetBounds.isAllowedTmdbImageUrl("https://image.tmdb.org/t/p/w500/abc123.jpg"))
        assertFalse(NetBounds.isAllowedTmdbImageUrl("http://image.tmdb.org/t/p/w500/abc123.jpg"))
        assertFalse(NetBounds.isAllowedTmdbImageUrl("https://192.168.1.1/secret.jpg"))
        assertFalse(NetBounds.isAllowedTmdbImageUrl("https://image.tmdb.org/t/p/w500/../../etc/passwd"))
        assertFalse(NetBounds.isAllowedTmdbImageUrl("https://evil.com/t/p/w500/a.jpg"))
    }

    @Test
    fun validatesServerBaseUrlAndBlocksPublicCleartextHttp() {
        assertEquals(
            "http://192.168.1.42:8765",
            NetBounds.normalizeAndValidateServerBaseUrl("192.168.1.42"),
        )
        assertEquals(
            "http://100.88.12.5:8765",
            NetBounds.normalizeAndValidateServerBaseUrl("http://100.88.12.5:8765/"),
        )
        assertEquals(
            "https://bridge.zakiev.fr",
            NetBounds.normalizeAndValidateServerBaseUrl("https://bridge.zakiev.fr"),
        )
        // Public cleartext HTTP must be rejected (including public domains starting with fc/fd)
        assertNull(NetBounds.normalizeAndValidateServerBaseUrl("http://example.com:8765"))
        assertNull(NetBounds.normalizeAndValidateServerBaseUrl("http://fd-example.com:8765"))
        assertNull(NetBounds.normalizeAndValidateServerBaseUrl("http://fc-cdn.org:8765"))
        assertEquals(
            "http://[fd7a:115c:a1e0::1]:8765",
            NetBounds.normalizeAndValidateServerBaseUrl("http://[fd7a:115c:a1e0::1]:8765"),
        )
        // Userinfo, paths, queries, invalid ports must be rejected
        assertNull(NetBounds.normalizeAndValidateServerBaseUrl("http://user:pass@192.168.1.1:8765"))
        assertNull(NetBounds.normalizeAndValidateServerBaseUrl("http://192.168.1.1:8765/evil"))
        assertNull(NetBounds.normalizeAndValidateServerBaseUrl("http://192.168.1.1:8765?a=1"))
        assertNull(NetBounds.normalizeAndValidateServerBaseUrl("http://192.168.1.1:99999"))

        // External HTTPS allowlist
        assertTrue(NetBounds.isAllowedExternalHttpsUrl("https://github.com/exandersfr/zakiev-player/releases/latest"))
        assertTrue(NetBounds.isAllowedExternalHttpsUrl("https://zakiev.fr"))
        assertTrue(NetBounds.isAllowedExternalHttpsUrl("https://exanders.com"))
        assertFalse(NetBounds.isAllowedExternalHttpsUrl("https://evil.example/zakiev"))
        assertFalse(NetBounds.isAllowedExternalHttpsUrl("http://github.com/exandersfr/zakiev-player"))
    }

    @Test
    fun parsesSha256SumsAndStripsStreamTokens() {
        val sample = """
            # Checksums
            0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef  ZakievPlayer-v1.3.0-arm64-v8a.apk
            fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210 *ZakievBridge-v1.3.0-windows-x64.exe
            not-a-valid-line
        """.trimIndent()
        val parsed = NetBounds.parseSha256Sums(sample)
        assertEquals(2, parsed.size)
        assertEquals(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            parsed["zakievplayer-v1.3.0-arm64-v8a.apk"],
        )
        assertEquals(
            "http://192.168.1.10:8765/api/stream/abc123",
            NetBounds.stripQueryAndFragment("http://192.168.1.10:8765/api/stream/abc123?token=secret#top"),
        )
    }

    @Test
    fun enforcesBoundedReads() {
        val ok = NetBounds.readBytesBounded(ByteArrayInputStream(ByteArray(100)), 100)
        assertNotNull(ok)
        assertEquals(100, ok.size)

        var threw = false
        try {
            NetBounds.readBytesBounded(ByteArrayInputStream(ByteArray(101)), 100)
        } catch (_: IOException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun validatesRemoteItemIdAgainstTraversal() {
        assertTrue(NetBounds.isValidRemoteItemId("a1b2c3d4e5f60718"))
        assertFalse(NetBounds.isValidRemoteItemId("../config"))
        assertFalse(NetBounds.isValidRemoteItemId("id?pin=1234"))
        assertFalse(NetBounds.isValidRemoteItemId(""))
    }
}
