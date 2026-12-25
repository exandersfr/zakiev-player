package fr.zakiev.player.ui.tv

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import fr.zakiev.player.util.AppLanguageManager
import java.util.Locale

/**
 * Provides whether the app is currently running on an Android TV / Google TV / Leanback device.
 * Phone users see zero layout/visual regressions; TV users automatically get D-Pad-friendly
 * landscape layouts, remote shortcuts, and prominent focus rings.
 */
val LocalIsTv = staticCompositionLocalOf { false }

object TvDeviceDetector {
    fun isTv(context: Context): Boolean {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
            return true
        }
        val pm = context.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            return true
        }
        if (!pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
            return true
        }
        return false
    }
}

/**
 * Neutral family-friendly branding on Android TV ("ZK Player" / "Serveur PC")
 * while preserving full "Zakiev Player" / "Zakiev Bridge" branding on phones.
 */
object TvBranding {
    const val TV_APP_NAME = "ZK Player"
    const val PHONE_APP_NAME = "Zakiev Player"
    val TV_SERVER_NAME: String
        get() = when (AppLanguageManager.effectiveFormatLanguageCode()) {
            "fr" -> "Serveur PC"
            "es", "pt" -> "Servidor PC"
            "de" -> "PC-Server"
            "it" -> "Server PC"
            else -> "PC Server"
        }

    private val zakievBridgeRegex = Regex("Zakiev\\s+Bridge", RegexOption.IGNORE_CASE)
    private val zakievPlayerRegex = Regex("Zakiev\\s+Player", RegexOption.IGNORE_CASE)

    fun appName(isTv: Boolean): String = if (isTv) TV_APP_NAME else PHONE_APP_NAME

    fun sanitizeServerName(rawName: String, isTv: Boolean): String {
        val trimmed = rawName.trim()
        if (!isTv) return trimmed
        if (trimmed.isBlank() || trimmed.equals("Zakiev Bridge", ignoreCase = true)) {
            return TV_SERVER_NAME
        }
        return zakievBridgeRegex.replace(trimmed, TV_SERVER_NAME)
    }

    fun sanitizeText(text: String, isTv: Boolean): String {
        if (!isTv) return text
        var out = zakievBridgeRegex.replace(text, TV_SERVER_NAME)
        out = zakievPlayerRegex.replace(out, TV_APP_NAME)
        return out
    }
}

/**
 * High-contrast TV/D-Pad focus ring + optional subtle scale lift.
 * Completely invisible in touch mode (when nothing has keyboard/D-Pad focus).
 */
fun Modifier.tvFocusHighlight(
    shape: Shape,
    borderWidth: Dp = 2.5.dp,
    borderColor: Color = Color.White,
    focusedScale: Float = 1.04f,
    focusedTint: Color = Color.Transparent,
    interactionSource: MutableInteractionSource? = null,
): Modifier = composed {
    val focused: Boolean = if (interactionSource != null) {
        val state by interactionSource.collectIsFocusedAsState()
        state
    } else {
        var localFocused by remember { mutableStateOf(false) }
        return@composed this
            .onFocusChanged { localFocused = it.isFocused }
            .applyTvFocusVisual(
                isFocused = localFocused,
                shape = shape,
                borderWidth = borderWidth,
                borderColor = borderColor,
                focusedScale = focusedScale,
                focusedTint = focusedTint,
            )
    }

    this.applyTvFocusVisual(
        isFocused = focused,
        shape = shape,
        borderWidth = borderWidth,
        borderColor = borderColor,
        focusedScale = focusedScale,
        focusedTint = focusedTint,
    )
}

private fun Modifier.applyTvFocusVisual(
    isFocused: Boolean,
    shape: Shape,
    borderWidth: Dp,
    borderColor: Color,
    focusedScale: Float,
    focusedTint: Color,
): Modifier = this
    .zIndex(if (isFocused) 2f else 0f)
    .graphicsLayer {
        val s = if (isFocused) focusedScale else 1f
        scaleX = s
        scaleY = s
    }
    .then(
        if (isFocused) {
            Modifier
                .then(if (focusedTint != Color.Transparent) Modifier.background(focusedTint, shape) else Modifier)
                .border(borderWidth, borderColor, shape)
        } else {
            Modifier
        }
    )

/**
 * Convenience helper for non-clickable containers that still want clean D-Pad focus tracking.
 */
fun Modifier.tvFocusableVisual(
    shape: Shape,
    borderWidth: Dp = 2.dp,
    borderColor: Color = Color.White,
    focusedScale: Float = 1.03f,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    this
        .tvFocusHighlight(
            shape = shape,
            borderWidth = borderWidth,
            borderColor = borderColor,
            focusedScale = focusedScale,
            interactionSource = interactionSource,
        )
        .focusable(interactionSource = interactionSource)
}

/**
 * One-liner clickable modifier with built-in high-contrast TV/D-Pad focus ring & subtle lift.
 * Invisible in touch mode on phones; unmistakable from 3 meters on Android TV.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tvClickable(
    shape: Shape,
    enabled: Boolean = true,
    borderWidth: Dp = 2.5.dp,
    borderColor: Color = Color.White,
    focusedScale: Float = 1.04f,
    focusedTint: Color = Color(0x18FFFFFF),
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    this
        .tvFocusHighlight(
            shape = shape,
            borderWidth = borderWidth,
            borderColor = borderColor,
            focusedScale = focusedScale,
            focusedTint = focusedTint,
            interactionSource = interactionSource,
        )
        .clip(shape)
        .then(
            if (onLongClick != null) {
                Modifier.combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
            } else {
                Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onClick,
                )
            }
        )
}

/**
 * IconButton wrapper with a crisp white circular focus halo for D-Pad / TV remotes.
 */
@Composable
fun TvIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
        modifier = modifier.tvFocusHighlight(
            shape = CircleShape,
            borderWidth = 2.dp,
            borderColor = Color.White,
            focusedScale = 1.12f,
            focusedTint = Color(0x33FFFFFF),
            interactionSource = interactionSource,
        ),
        content = content,
    )
}

/**
 * Pure, JVM-testable mapping of Android TV remote / media hardware key presses inside the video player.
 */
enum class PlayerRemoteAction {
    NONE,
    TOGGLE_PLAY_PAUSE,
    PLAY,
    PAUSE,
    SEEK_BACKWARD_10S,
    SEEK_FORWARD_10S,
    PREVIOUS_EPISODE,
    NEXT_EPISODE,
    SHOW_CONTROLS,
    HIDE_CONTROLS,
    OPEN_SETTINGS,
    OPEN_INFO,
    TOGGLE_SUBTITLES,
    OPEN_EPISODES,
}

object PlayerRemoteKeyMapper {
    /**
     * Maps a hardware KeyDown event to a high-level player action.
     *
     * When [hasOverlayModal] is true (bottom sheet or side panel open), D-Pad keys MUST return [PlayerRemoteAction.NONE]
     * so standard Compose focus navigation moves inside the sheet/panel!
     *
     * When [controlsVisible] is true, D-Pad directional keys also return [PlayerRemoteAction.NONE] so the user can
     * navigate between the play/pause, episodes, subtitles, settings, and seek controls — while dedicated media keys
     * (PLAY_PAUSE, REWIND, FAST_FORWARD, MENU, CAPTIONS) continue to work globally.
     */
    fun mapKeyDown(
        keyCode: Int,
        controlsVisible: Boolean,
        hasOverlayModal: Boolean,
    ): PlayerRemoteAction {
        // Dedicated media remote buttons work even when controls are visible (unless modal sheet is open)
        if (!hasOverlayModal) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_SPACE -> return PlayerRemoteAction.TOGGLE_PLAY_PAUSE
                KeyEvent.KEYCODE_MEDIA_PLAY -> return PlayerRemoteAction.PLAY
                KeyEvent.KEYCODE_MEDIA_PAUSE -> return PlayerRemoteAction.PAUSE
                KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
                KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> return PlayerRemoteAction.SEEK_BACKWARD_10S
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
                KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> return PlayerRemoteAction.SEEK_FORWARD_10S
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_CHANNEL_UP -> return PlayerRemoteAction.NEXT_EPISODE
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_CHANNEL_DOWN -> return PlayerRemoteAction.PREVIOUS_EPISODE
                KeyEvent.KEYCODE_MENU -> return PlayerRemoteAction.OPEN_SETTINGS
                KeyEvent.KEYCODE_INFO -> return PlayerRemoteAction.OPEN_INFO
                KeyEvent.KEYCODE_CAPTIONS -> return PlayerRemoteAction.TOGGLE_SUBTITLES
            }
        }

        if (hasOverlayModal) {
            return PlayerRemoteAction.NONE
        }

        if (!controlsVisible) {
            // Controls hidden: D-Pad acts directly like Netflix / Plex / Kodi on Android TV
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> PlayerRemoteAction.TOGGLE_PLAY_PAUSE
                KeyEvent.KEYCODE_DPAD_LEFT -> PlayerRemoteAction.SEEK_BACKWARD_10S
                KeyEvent.KEYCODE_DPAD_RIGHT -> PlayerRemoteAction.SEEK_FORWARD_10S
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN -> PlayerRemoteAction.SHOW_CONTROLS
                else -> PlayerRemoteAction.NONE
            }
        }

        // Controls visible: BACK hides controls first (instead of instantly closing video);
        // D-Pad moves focus freely across overlay buttons!
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE -> PlayerRemoteAction.HIDE_CONTROLS
            else -> PlayerRemoteAction.NONE
        }
    }
}
