package fr.zakiev.player

import android.view.KeyEvent
import fr.zakiev.player.ui.tv.PlayerRemoteAction
import fr.zakiev.player.ui.tv.PlayerRemoteKeyMapper
import fr.zakiev.player.ui.tv.TvBranding
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class TvRemoteKeyMapperTest {

    @Test
    fun hiddenControls_mapsDpadToDirectPlaybackControls() {
        assertEquals(
            PlayerRemoteAction.TOGGLE_PLAY_PAUSE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.TOGGLE_PLAY_PAUSE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_ENTER, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.SEEK_BACKWARD_10S,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.SEEK_FORWARD_10S,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.SHOW_CONTROLS,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_UP, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.SHOW_CONTROLS,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, controlsVisible = false, hasOverlayModal = false),
        )
    }

    @Test
    fun visibleControls_letsDpadNavigateOverlayAndBackHidesFirst() {
        assertEquals(
            PlayerRemoteAction.NONE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, controlsVisible = true, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.NONE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, controlsVisible = true, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.NONE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, controlsVisible = true, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.HIDE_CONTROLS,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_BACK, controlsVisible = true, hasOverlayModal = false),
        )
        // Dedicated media buttons still work even while overlay controls are shown
        assertEquals(
            PlayerRemoteAction.TOGGLE_PLAY_PAUSE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, controlsVisible = true, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.SEEK_FORWARD_10S,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, controlsVisible = true, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.OPEN_SETTINGS,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_MENU, controlsVisible = true, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.TOGGLE_SUBTITLES,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_CAPTIONS, controlsVisible = true, hasOverlayModal = false),
        )
    }

    @Test
    fun openModalOrDrawer_neverHijacksRemoteNavigation() {
        val keys = listOf(
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MENU,
        )
        keys.forEach { key ->
            assertEquals(
                "Expected NONE for key $key when modal is open",
                PlayerRemoteAction.NONE,
                PlayerRemoteKeyMapper.mapKeyDown(key, controlsVisible = false, hasOverlayModal = true),
            )
            assertEquals(
                "Expected NONE for key $key when modal is open",
                PlayerRemoteAction.NONE,
                PlayerRemoteKeyMapper.mapKeyDown(key, controlsVisible = true, hasOverlayModal = true),
            )
        }
    }

    @Test
    fun channelAndMediaNextPreviousKeys_switchEpisodes() {
        assertEquals(
            PlayerRemoteAction.NEXT_EPISODE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_MEDIA_NEXT, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.PREVIOUS_EPISODE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_MEDIA_PREVIOUS, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.NEXT_EPISODE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_CHANNEL_UP, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.PREVIOUS_EPISODE,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_CHANNEL_DOWN, controlsVisible = false, hasOverlayModal = false),
        )
        assertEquals(
            PlayerRemoteAction.OPEN_INFO,
            PlayerRemoteKeyMapper.mapKeyDown(KeyEvent.KEYCODE_INFO, controlsVisible = false, hasOverlayModal = false),
        )
    }

    @Test
    fun tvBranding_usesCleanZkPlayerOnTvAndPreservesPhoneBranding() {
        val previousLocale = Locale.getDefault()
        try {
            assertEquals("ZK Player", TvBranding.appName(isTv = true))
            assertEquals("Zakiev Player", TvBranding.appName(isTv = false))

            Locale.setDefault(Locale.FRENCH)
            assertEquals("Serveur PC", TvBranding.sanitizeServerName("Zakiev Bridge", isTv = true))
            assertEquals("Serveur PC", TvBranding.sanitizeServerName("", isTv = true))
            assertEquals("PC Salon", TvBranding.sanitizeServerName("PC Salon", isTv = true))
            assertEquals("Zakiev Bridge", TvBranding.sanitizeServerName("Zakiev Bridge", isTv = false))
            assertEquals(
                "Session Serveur PC expirée.",
                TvBranding.sanitizeText("Session Zakiev Bridge expirée.", isTv = true),
            )
            assertEquals(
                "Session Zakiev Bridge expirée.",
                TvBranding.sanitizeText("Session Zakiev Bridge expirée.", isTv = false),
            )

            Locale.setDefault(Locale.ENGLISH)
            assertEquals("PC Server", TvBranding.sanitizeServerName("Zakiev Bridge", isTv = true))
            assertEquals("PC Server", TvBranding.sanitizeServerName("", isTv = true))
            assertEquals(
                "PC Server session expired.",
                TvBranding.sanitizeText("Zakiev Bridge session expired.", isTv = true),
            )
        } finally {
            Locale.setDefault(previousLocale)
        }
    }
}
