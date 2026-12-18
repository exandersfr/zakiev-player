package fr.zakiev.player.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.zakiev.player.util.TimeFormatter
import kotlin.math.roundToInt

private val PlayerAccentRed = Color(0xFFFF0033)

/**
 * Authentic plein écran sleek seek bar:
 * - Thin 3dp rail expanding smoothly to 5.5dp when dragged
 * - Vibrant solid crimson progress & thumb dot
 * - Floating timestamp pill above thumb during scrub
 */
@Composable
fun PlayerSeekBar(
    positionMs: Long,
    durationMs: Long,
    onScrubStart: () -> Unit,
    onScrubMove: (targetMs: Long) -> Unit,
    onScrubEnd: (targetMs: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableIntStateOf(1) }

    val displayFraction = if (isDragging) {
        dragFraction
    } else if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val previewMs = (displayFraction * durationMs.coerceAtLeast(0L)).toLong()
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 5.5.dp else 3.dp,
        animationSpec = tween(140),
        label = "trackHeight",
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 9.dp else 6.5.dp,
        animationSpec = tween(140),
        label = "thumbRadius",
    )
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (isDragging && durationMs > 0L) {
            val bubbleHalfWidthPx = with(density) { 34.dp.toPx() }
            val rawX = (displayFraction * barWidthPx) - bubbleHalfWidthPx
            val clampedX = rawX.coerceIn(0f, (barWidthPx - bubbleHalfWidthPx * 2f).coerceAtLeast(0f))
            val yOffsetPx = with(density) { (-32).dp.toPx() }
            Box(
                modifier = Modifier
                    .offset { IntOffset(clampedX.roundToInt(), yOffsetPx.roundToInt()) }
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xE0141419))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    text = TimeFormatter.formatDuration(previewMs),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isDragging = true
                        onScrubStart()

                        var fraction = (down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        dragFraction = fraction
                        onScrubMove((fraction * durationMs).toLong())

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                fraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                dragFraction = fraction
                                onScrubMove((fraction * durationMs).toLong())
                                change.consume()
                            }
                        } finally {
                            if (isDragging) {
                                isDragging = false
                                onScrubEnd((dragFraction * durationMs).toLong())
                            }
                        }
                    }
                },
        ) {
            val cy = size.height / 2f
            val trackH = trackHeight.toPx()
            val radius = thumbRadius.toPx()
            val corner = CornerRadius(trackH / 2f, trackH / 2f)
            val activeWidth = (size.width * displayFraction).coerceIn(0f, size.width)

            // Background rail
            drawRoundRect(
                color = Color(0x5AFFFFFF),
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = corner,
            )

            // Played Zakiev crimson progress
            if (activeWidth > 0f) {
                drawRoundRect(
                    color = PlayerAccentRed,
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(activeWidth, trackH),
                    cornerRadius = corner,
                )
            }

            // Soft halo while scrubbing
            if (isDragging) {
                drawCircle(
                    color = Color(0x40FF0033),
                    radius = radius * 1.85f,
                    center = Offset(activeWidth, cy),
                )
            }

            // Solid Zakiev red thumb dot
            drawCircle(
                color = PlayerAccentRed,
                radius = radius,
                center = Offset(activeWidth, cy),
            )
        }
    }
}
