package fr.zakiev.player.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import fr.zakiev.player.util.VideoZoomMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class DoubleTapZone { LEFT, CENTER, RIGHT }

private enum class DragMode {
    NONE,
    HORIZONTAL_SEEK,
    BRIGHTNESS,
    VOLUME,
    PINCH,
}

/**
 * Unified conflict-free gesture modifier for a plein écran video player:
 * - Single tap: toggle controls
 * - Double tap left/right: cumulative -10s / +10s seek
 * - Double tap center: play/pause
 * - Long press (~360ms): temporary 2x playback speed until finger release
 * - Vertical drag left/right: screen brightness / media volume (ignoring top/bottom system edges)
 * - Horizontal drag: live timeline scrubbing
 * - Two-finger pinch:
 *   - Auto mode (default): switch between Fit and 4-edge Fill (proportional zoom)
 *   - Manual mode (ON): smooth continuous zoom from 100% to 400%
 */
fun Modifier.playerGestures(
    enabled: Boolean,
    getDurationMs: () -> Long,
    getCurrentPositionMs: () -> Long,
    isManualZoomEnabled: () -> Boolean,
    onSingleTap: () -> Unit,
    onDoubleTap: (DoubleTapZone) -> Unit,
    onLongPressSpeedChange: (Boolean) -> Unit,
    onHorizontalScrubStart: (startPositionMs: Long) -> Unit,
    onHorizontalScrubUpdate: (targetMs: Long, deltaMs: Long) -> Unit,
    onHorizontalScrubEnd: (finalTargetMs: Long) -> Unit,
    onBrightnessDrag: (deltaFraction: Float) -> Unit,
    onBrightnessDragEnd: () -> Unit,
    onVolumeDrag: (deltaFraction: Float) -> Unit,
    onVolumeDragEnd: () -> Unit,
    onPinchZoom: (zoomIn: Boolean) -> Unit,
    onManualPinchStart: () -> Float,
    onManualPinchUpdate: (zoomFactor: Float) -> Unit,
    onManualPinchEnd: (zoomFactor: Float) -> Unit,
): Modifier {
    if (!enabled) return this

    return this.pointerInput(enabled) {
        coroutineScope {
            val gestureScope = this
            val touchSlop = viewConfiguration.touchSlop
            val edgeGuardVerticalPx = 36.dp.toPx()
            val edgeGuardHorizontalPx = 38.dp.toPx()
            val doubleTapWindowMs = 240L
            val longPressTimeoutMs = 360L

            var lastTapTimeMs = 0L
            var lastTapPos = Offset.Zero
            var pendingSingleTapJob: Job? = null
            var inDoubleTapChainUntilMs = 0L
            var activeChainZone: DoubleTapZone? = null

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val width = size.width.toFloat().coerceAtLeast(1f)
                val height = size.height.toFloat().coerceAtLeast(1f)
                val startPos = down.position
                val startInVerticalEdge =
                    startPos.y < edgeGuardVerticalPx || startPos.y > (height - edgeGuardVerticalPx)
                val startInHorizontalEdge =
                    startPos.x < edgeGuardHorizontalPx || startPos.x > (width - edgeGuardHorizontalPx)
                val startInAnyEdgeGuard = startInVerticalEdge || startInHorizontalEdge

                var dragMode = DragMode.NONE
                var movedPastSlop = false
                var longPressActive = false
                var wasCancelled = false
                var pinchTriggered = false
                var manualPinchActive = false
                var manualZoomStart = 1f
                var manualZoomCurrent = 1f
                var cumulativeZoom = 1f
                var totalDragX = 0f
                var scrubStartPosMs = 0L
                var scrubTargetMs = 0L

                val longPressJob = if (startInAnyEdgeGuard) {
                    null
                } else {
                    gestureScope.launch {
                        delay(longPressTimeoutMs)
                        if (!movedPastSlop && !wasCancelled && dragMode == DragMode.NONE) {
                            longPressActive = true
                            pendingSingleTapJob?.cancel()
                            onLongPressSpeedChange(true)
                        }
                    }
                }

                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressedChanges = event.changes.filter { it.pressed }

                        if (pressedChanges.isEmpty()) {
                            if (event.changes.any { it.isConsumed }) {
                                wasCancelled = true
                            }
                            break
                        }
                        if (dragMode == DragMode.NONE && !longPressActive && event.changes.any { it.isConsumed }) {
                            wasCancelled = true
                            break
                        }

                        // Two-finger pinch handling
                        if (pressedChanges.size >= 2) {
                            longPressJob?.cancel()
                            if (longPressActive) {
                                longPressActive = false
                                onLongPressSpeedChange(false)
                            }
                            if (dragMode == DragMode.HORIZONTAL_SEEK) {
                                onHorizontalScrubEnd(scrubTargetMs)
                            } else if (dragMode == DragMode.BRIGHTNESS) {
                                onBrightnessDragEnd()
                            } else if (dragMode == DragMode.VOLUME) {
                                onVolumeDragEnd()
                            }
                            val enteringPinch = dragMode != DragMode.PINCH
                            dragMode = DragMode.PINCH
                            movedPastSlop = true
                            if (enteringPinch) {
                                cumulativeZoom = 1f
                                if (isManualZoomEnabled()) {
                                    manualPinchActive = true
                                    manualZoomStart = VideoZoomMath.clampManualZoom(onManualPinchStart())
                                    manualZoomCurrent = manualZoomStart
                                }
                            }
                            val zoom = event.calculateZoom()
                            if (zoom.isFinite() && zoom > 0f) {
                                cumulativeZoom *= zoom
                                if (manualPinchActive) {
                                    val nextZoom = VideoZoomMath.clampManualZoom(manualZoomStart * cumulativeZoom)
                                    if (abs(nextZoom - manualZoomCurrent) >= 0.005f) {
                                        manualZoomCurrent = nextZoom
                                        onManualPinchUpdate(nextZoom)
                                    }
                                } else if (!pinchTriggered) {
                                    if (cumulativeZoom >= 1.12f) {
                                        pinchTriggered = true
                                        onPinchZoom(true)
                                    } else if (cumulativeZoom <= 0.88f) {
                                        pinchTriggered = true
                                        onPinchZoom(false)
                                    }
                                }
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        if (dragMode == DragMode.PINCH) {
                            // Wait until all fingers lift after a pinch
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        val change = pressedChanges.first()
                        val delta = change.positionChange()
                        if (delta == Offset.Zero) continue

                        val distFromStart = (change.position - startPos).getDistance()
                        if (!movedPastSlop && distFromStart > touchSlop) {
                            movedPastSlop = true
                            longPressJob?.cancel()
                            if (longPressActive) {
                                // Keep 2x active even if finger drifts slightly while holding
                                change.consume()
                                continue
                            }

                            val dxTotal = change.position.x - startPos.x
                            val dyTotal = change.position.y - startPos.y

                            if (abs(dxTotal) > abs(dyTotal) * 1.15f) {
                                if (!startInHorizontalEdge) {
                                    dragMode = DragMode.HORIZONTAL_SEEK
                                    scrubStartPosMs = getCurrentPositionMs()
                                    scrubTargetMs = scrubStartPosMs
                                    totalDragX = dxTotal
                                    onHorizontalScrubStart(scrubStartPosMs)
                                }
                            } else if (!startInAnyEdgeGuard) {
                                dragMode = if (startPos.x < width * 0.5f) {
                                    DragMode.BRIGHTNESS
                                } else {
                                    DragMode.VOLUME
                                }
                            }
                        }

                        if (longPressActive) {
                            change.consume()
                            continue
                        }

                        when (dragMode) {
                            DragMode.HORIZONTAL_SEEK -> {
                                totalDragX += delta.x
                                val duration = getDurationMs()
                                // Full-width drag spans ~90s (or full clip for shorter videos)
                                val spanMs = if (duration > 0L) {
                                    duration.coerceIn(20_000L, 120_000L)
                                } else {
                                    90_000L
                                }
                                val rawDeltaMs = ((totalDragX / width) * spanMs).toLong()
                                scrubTargetMs = if (duration > 0L) {
                                    (scrubStartPosMs + rawDeltaMs).coerceIn(0L, duration)
                                } else {
                                    (scrubStartPosMs + rawDeltaMs).coerceAtLeast(0L)
                                }
                                val appliedDelta = scrubTargetMs - scrubStartPosMs
                                onHorizontalScrubUpdate(scrubTargetMs, appliedDelta)
                                change.consume()
                            }

                            DragMode.BRIGHTNESS -> {
                                val deltaFraction = (-delta.y / (height * 0.65f))
                                onBrightnessDrag(deltaFraction)
                                change.consume()
                            }

                            DragMode.VOLUME -> {
                                val deltaFraction = (-delta.y / (height * 0.65f))
                                onVolumeDrag(deltaFraction)
                                change.consume()
                            }

                            DragMode.NONE, DragMode.PINCH -> Unit
                        }
                    }
                } catch (ce: CancellationException) {
                    wasCancelled = true
                    throw ce
                } finally {
                    longPressJob?.cancel()
                    if (longPressActive) {
                        onLongPressSpeedChange(false)
                    }
                    when (dragMode) {
                        DragMode.HORIZONTAL_SEEK -> {
                            // On Android predictive-back/system gesture cancellation, restore starting position
                            onHorizontalScrubEnd(if (wasCancelled) scrubStartPosMs else scrubTargetMs)
                        }
                        DragMode.BRIGHTNESS -> onBrightnessDragEnd()
                        DragMode.VOLUME -> onVolumeDragEnd()
                        DragMode.PINCH -> {
                            if (manualPinchActive) {
                                onManualPinchEnd(manualZoomCurrent)
                            }
                        }
                        DragMode.NONE -> {
                            if (!wasCancelled && !movedPastSlop && !longPressActive) {
                                val now = System.currentTimeMillis()
                                val zone = when {
                                    startPos.x < width * 0.36f -> DoubleTapZone.LEFT
                                    startPos.x > width * 0.64f -> DoubleTapZone.RIGHT
                                    else -> DoubleTapZone.CENTER
                                }

                                val isContinuingChain = now <= inDoubleTapChainUntilMs &&
                                    activeChainZone == zone &&
                                    zone != DoubleTapZone.CENTER

                                val isSecondTap = (now - lastTapTimeMs) <= doubleTapWindowMs &&
                                    (startPos - lastTapPos).getDistance() < width * 0.25f

                                if (isContinuingChain || isSecondTap) {
                                    pendingSingleTapJob?.cancel()
                                    lastTapTimeMs = 0L
                                    if (zone != DoubleTapZone.CENTER) {
                                        inDoubleTapChainUntilMs = now + 700L
                                        activeChainZone = zone
                                    } else {
                                        inDoubleTapChainUntilMs = 0L
                                        activeChainZone = null
                                    }
                                    onDoubleTap(zone)
                                } else {
                                    lastTapTimeMs = now
                                    lastTapPos = startPos
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = gestureScope.launch {
                                        delay(doubleTapWindowMs)
                                        onSingleTap()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
