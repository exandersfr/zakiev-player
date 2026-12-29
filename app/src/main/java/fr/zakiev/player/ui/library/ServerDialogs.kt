package fr.zakiev.player.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.zakiev.player.BuildConfig
import fr.zakiev.player.R
import fr.zakiev.player.data.DurationFilterConfig
import fr.zakiev.player.data.DurationFilterSteps
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.ResumePolicy
import fr.zakiev.player.data.WatchStatus
import kotlin.math.roundToInt
import fr.zakiev.player.model.DiscoveredServer
import fr.zakiev.player.model.PlaybackRecord
import fr.zakiev.player.model.RemoteMediaItem
import fr.zakiev.player.model.ServerConnectionConfig
import fr.zakiev.player.ui.components.RemoteBitmapImage
import fr.zakiev.player.ui.theme.ZakievColors
import fr.zakiev.player.ui.tv.LocalIsTv
import fr.zakiev.player.ui.tv.TvBranding
import fr.zakiev.player.ui.tv.tvClickable
import fr.zakiev.player.ui.tv.tvFocusHighlight
import fr.zakiev.player.util.AppLanguage
import fr.zakiev.player.util.AudioLanguagePreference
import fr.zakiev.player.util.TimeFormatter

private val RemoteDetailsScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color(0xBB13151B))
)

/**
 * Icon 3A (Hi-Fi Monolithe Noir) miniature badge rendered cleanly with cached Brush/Stroke/Path.
 */
@Composable
fun ZakievBrandBadge(
    isBridge: Boolean = false,
    size: Dp = 34.dp,
    modifier: Modifier = Modifier,
) {
    val ledColor = if (isBridge) ZakievColors.BridgeGreen else ZakievColors.Accent
    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val corner = CornerRadius(w * 0.24f, h * 0.24f)
                val bgBrush = Brush.verticalGradient(
                    listOf(Color(0xFF1B1D23), Color(0xFF121418), Color(0xFF0B0C0F))
                )
                val borderStroke = Stroke(width = w * 0.035f)
                val ledCenter = Offset(w * 0.79f, h * 0.21f)
                val ledHaloColor = ledColor.copy(alpha = 0.28f)
                val diagPath = Path().apply {
                    if (isBridge) {
                        moveTo(w * 0.426f, h * 0.387f)
                        lineTo(w * 0.566f, h * 0.387f)
                        lineTo(w * 0.574f, h * 0.613f)
                        lineTo(w * 0.434f, h * 0.613f)
                    } else {
                        moveTo(w * 0.65f, h * 0.29f)
                        lineTo(w * 0.77f, h * 0.29f)
                        lineTo(w * 0.35f, h * 0.71f)
                        lineTo(w * 0.23f, h * 0.71f)
                    }
                    close()
                }
                val barCorner = CornerRadius(w * 0.03f, h * 0.03f)
                val topBarTopLeft = if (isBridge) {
                    Offset(w * 0.230f, h * 0.297f)
                } else {
                    Offset(w * 0.23f, h * 0.255f)
                }
                val bottomBarTopLeft = if (isBridge) {
                    Offset(w * 0.418f, h * 0.598f)
                } else {
                    Offset(w * 0.23f, h * 0.635f)
                }
                val barSize = if (isBridge) {
                    Size(w * 0.352f, h * 0.106f)
                } else {
                    Size(w * 0.54f, h * 0.11f)
                }

                onDrawBehind {
                    drawRoundRect(brush = bgBrush, cornerRadius = corner)
                    drawRoundRect(
                        color = Color(0xFF2C303A),
                        cornerRadius = corner,
                        style = borderStroke,
                    )
                    drawCircle(color = ledHaloColor, radius = w * 0.11f, center = ledCenter)
                    drawCircle(color = ledColor, radius = w * 0.055f, center = ledCenter)
                    drawPath(path = diagPath, color = ZakievColors.Accent)
                    drawRoundRect(
                        color = Color(0xFFF3F3EE),
                        topLeft = topBarTopLeft,
                        size = barSize,
                        cornerRadius = barCorner,
                    )
                    drawRoundRect(
                        color = Color(0xFFF3F3EE),
                        topLeft = bottomBarTopLeft,
                        size = barSize,
                        cornerRadius = barCorner,
                    )
                }
            }
    )
}

/**
 * Clickable project credit placed both at the very bottom of scrolling lists and inside About.
 * Exact requested wording: "Un projet Zakiev • par Exanders.com"
 */
@Composable
fun ProjectAttributionFooter(
    onOpenUrl: (String) -> Unit,
    onOpenAbout: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Clean family TV mode: hide personal branding/credits footer on Android TV
    if (LocalIsTv.current) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider(color = ZakievColors.Divider.copy(alpha = 0.7f))
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.footer_project_prefix),
                color = ZakievColors.TextMuted,
                fontSize = 12.sp,
            )
            Text(
                text = "Zakiev",
                color = ZakievColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { onOpenUrl("https://zakiev.fr") },
            )
            Text(
                text = stringResource(R.string.footer_project_middle),
                color = ZakievColors.TextMuted,
                fontSize = 12.sp,
            )
            Text(
                text = "Exanders.com",
                color = ZakievColors.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { onOpenUrl("https://exanders.com") },
            )
        }
        if (onOpenAbout != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.footer_version_about, BuildConfig.VERSION_NAME),
                color = ZakievColors.TextMuted,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpenAbout)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
fun ServerConnectionDialog(
    config: ServerConnectionConfig,
    bridgeDownloadUrl: String,
    isConnecting: Boolean,
    isDiscovering: Boolean,
    discoveredServers: List<DiscoveredServer>,
    errorMessage: String?,
    onDiscover: () -> Unit,
    onConnect: (url: String, pin: String) -> Unit,
    onDisconnect: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isTv = LocalIsTv.current
    var urlInput by remember(config.baseUrl) { mutableStateOf(config.baseUrl) }
    var pinInput by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onDiscover()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ZakievColors.Surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZakievBrandBadge(isBridge = true, size = 28.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(if (isTv) R.string.bridge_title_tv else R.string.bridge_title_phone),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(if (isTv) R.string.bridge_desc_tv else R.string.bridge_desc_phone),
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.5.sp,
                )

                if (!isTv) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onOpenUrl(bridgeDownloadUrl) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = ZakievColors.BridgeGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(stringResource(R.string.bridge_download_btn), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(8.dp))
                val discoverInteraction = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = onDiscover,
                    enabled = !isDiscovering,
                    interactionSource = discoverInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusHighlight(
                            shape = RoundedCornerShape(24.dp),
                            focusedScale = 1.02f,
                            interactionSource = discoverInteraction,
                        ),
                ) {
                    if (isDiscovering) {
                        CircularProgressIndicator(
                            color = ZakievColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.bridge_searching_network), color = Color.White, fontSize = 12.sp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.WifiFind,
                            contentDescription = null,
                            tint = ZakievColors.Accent,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(if (isTv) R.string.bridge_search_tv else R.string.bridge_search_wifi),
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                    }
                }

                if (discoveredServers.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(if (isTv) R.string.bridge_detected_tv else R.string.bridge_detected_phone),
                        color = ZakievColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    discoveredServers.forEach { server ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .tvClickable(
                                    shape = RoundedCornerShape(10.dp),
                                    focusedScale = 1.02f,
                                    onClick = {
                                        // Security: pre-fill URL only, never silently auto-connect on 1 tap
                                        urlInput = server.baseUrl
                                    },
                                )
                                .background(ZakievColors.SurfaceElevated)
                                .border(
                                    1.dp,
                                    if (urlInput == server.baseUrl) ZakievColors.BridgeGreen else ZakievColors.Divider,
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = TvBranding.sanitizeServerName(server.serverName, isTv),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = server.baseUrl,
                                    color = ZakievColors.TextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                            if (server.requiresPin) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = stringResource(R.string.cd_pin_required),
                                    tint = ZakievColors.BridgeGreen,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(stringResource(R.string.bridge_ip_label)) },
                    placeholder = { Text("192.168.1.42:8765") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ZakievColors.Accent,
                        unfocusedBorderColor = ZakievColors.Divider,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    label = {
                        Text(
                            stringResource(
                                when {
                                    config.hasPin -> R.string.bridge_pin_label_saved
                                    isTv -> R.string.bridge_pin_label_tv
                                    else -> R.string.bridge_pin_label_phone
                                }
                            )
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showPin = !showPin }) {
                            Icon(
                                imageVector = if (showPin) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(R.string.cd_toggle_visibility),
                                tint = ZakievColors.TextSecondary,
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ZakievColors.Accent,
                        unfocusedBorderColor = ZakievColors.Divider,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = TvBranding.sanitizeText(errorMessage, isTv),
                        color = Color(0xFFFF6B78),
                        fontSize = 12.sp,
                    )
                }

                if (config.isConfigured) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onDisconnect) {
                        Text(
                            text = stringResource(if (isTv) R.string.bridge_disconnect_tv else R.string.bridge_disconnect_phone),
                            color = Color(0xFFFF6B78),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        },
        confirmButton = {
            val connectInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = { onConnect(urlInput, pinInput) },
                enabled = urlInput.isNotBlank() && !isConnecting,
                interactionSource = connectInteraction,
                colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                modifier = Modifier.tvFocusHighlight(
                    shape = RoundedCornerShape(20.dp),
                    focusedScale = 1.05f,
                    interactionSource = connectInteraction,
                ),
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Text(stringResource(R.string.bridge_connect_btn))
                }
            }
        },
        dismissButton = {
            val dismissInteraction = remember { MutableInteractionSource() }
            TextButton(
                onClick = onDismiss,
                interactionSource = dismissInteraction,
                modifier = Modifier.tvFocusHighlight(
                    shape = RoundedCornerShape(20.dp),
                    focusedScale = 1.05f,
                    interactionSource = dismissInteraction,
                ),
            ) {
                Text(stringResource(R.string.action_close), color = ZakievColors.TextSecondary)
            }
        },
    )
}

@Composable
fun DurationRangeSliderSection(
    enabled: Boolean,
    minStepIndex: Int,
    maxStepIndex: Int,
    onRangeChange: (minIdx: Int, maxIdx: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    val previewCfg = DurationFilterConfig(
        enabled = enabled,
        minStepIndex = minStepIndex,
        maxStepIndex = maxStepIndex,
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = ZakievColors.SurfaceElevated,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.border(
                    1.dp,
                    if (enabled) ZakievColors.Accent.copy(alpha = 0.55f) else ZakievColors.Divider,
                    RoundedCornerShape(8.dp),
                ),
            ) {
                Text(
                    text = stringResource(R.string.duration_min_label, previewCfg.minLabel(context)),
                    color = if (enabled) Color.White else ZakievColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            Text("—", color = ZakievColors.TextMuted, fontSize = 12.sp)
            Surface(
                color = ZakievColors.SurfaceElevated,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.border(
                    1.dp,
                    if (enabled) ZakievColors.Accent.copy(alpha = 0.55f) else ZakievColors.Divider,
                    RoundedCornerShape(8.dp),
                ),
            ) {
                Text(
                    text = stringResource(R.string.duration_max_label, previewCfg.maxLabel(context)),
                    color = if (enabled) Color.White else ZakievColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        if (isTv) {
            // D-Pad friendly step buttons on Android TV (touch RangeSlider is hard with a remote)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TvDurationStepButton("Min −", enabled && minStepIndex > 0, Modifier.weight(1f)) {
                    val (safeMin, safeMax) = DurationFilterSteps.clampRange(minStepIndex - 1, maxStepIndex)
                    onRangeChange(safeMin, safeMax)
                }
                TvDurationStepButton("Min +", enabled && minStepIndex < maxStepIndex, Modifier.weight(1f)) {
                    val (safeMin, safeMax) = DurationFilterSteps.clampRange(minStepIndex + 1, maxStepIndex)
                    onRangeChange(safeMin, safeMax)
                }
                TvDurationStepButton("Max −", enabled && maxStepIndex > minStepIndex, Modifier.weight(1f)) {
                    val (safeMin, safeMax) = DurationFilterSteps.clampRange(minStepIndex, maxStepIndex - 1)
                    onRangeChange(safeMin, safeMax)
                }
                TvDurationStepButton("Max +", enabled && maxStepIndex < DurationFilterSteps.lastIndex, Modifier.weight(1f)) {
                    val (safeMin, safeMax) = DurationFilterSteps.clampRange(minStepIndex, maxStepIndex + 1)
                    onRangeChange(safeMin, safeMax)
                }
            }
            Spacer(Modifier.height(6.dp))
        } else {
            RangeSlider(
                value = minStepIndex.toFloat()..maxStepIndex.toFloat(),
                onValueChange = { range ->
                    val rawMin = range.start.roundToInt()
                    val rawMax = range.endInclusive.roundToInt()
                    val (safeMin, safeMax) = DurationFilterSteps.clampRange(rawMin, rawMax)
                    onRangeChange(safeMin, safeMax)
                },
                valueRange = 0f..DurationFilterSteps.lastIndex.toFloat(),
                steps = (DurationFilterSteps.lastIndex - 1).coerceAtLeast(0),
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = ZakievColors.Accent,
                    activeTrackColor = ZakievColors.Accent,
                    inactiveTrackColor = ZakievColors.SurfaceHighlight,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Text(
            text = previewCfg.summaryText(context),
            color = ZakievColors.TextSecondary,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
        )
    }
}

@Composable
private fun TvDurationStepButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Keep button focusable on TV even at range bounds so D-Pad focus never jumps unexpectedly
    Box(
        modifier = modifier
            .tvClickable(
                shape = RoundedCornerShape(8.dp),
                enabled = true,
                focusedScale = 1.05f,
                onClick = { if (enabled) onClick() },
            )
            .background(if (enabled) ZakievColors.SurfaceElevated else ZakievColors.Surface)
            .border(1.dp, ZakievColors.Divider, RoundedCornerShape(8.dp))
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) Color.White else ZakievColors.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun DurationFilterOnboardingDialog(
    initialConfig: DurationFilterConfig,
    onApplyFilter: (minStepIndex: Int, maxStepIndex: Int) -> Unit,
    onDisableFilter: (minStepIndex: Int, maxStepIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var minIdx by remember(initialConfig) { mutableStateOf(initialConfig.minStepIndex) }
    var maxIdx by remember(initialConfig) { mutableStateOf(initialConfig.maxStepIndex) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ZakievColors.Surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZakievBrandBadge(isBridge = false, size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.duration_onboarding_title),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.duration_onboarding_desc),
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )

                Spacer(Modifier.height(14.dp))

                DurationRangeSliderSection(
                    enabled = true,
                    minStepIndex = minIdx,
                    maxStepIndex = maxIdx,
                    onRangeChange = { newMin, newMax ->
                        minIdx = newMin
                        maxIdx = newMax
                    },
                )

                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = { onApplyFilter(minIdx, maxIdx) },
                    colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.duration_onboarding_apply), fontWeight = FontWeight.SemiBold)
                }

                Spacer(Modifier.height(8.dp))

                OutlinedButton(
                    onClick = { onDisableFilter(minIdx, maxIdx) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.duration_onboarding_disable),
                        color = ZakievColors.TextPrimary,
                        fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(4.dp))

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.duration_onboarding_skip),
                        color = ZakievColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(8.dp))

                Surface(
                    color = ZakievColors.SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ZakievColors.Divider, RoundedCornerShape(10.dp)),
                ) {
                    Text(
                        text = stringResource(R.string.duration_onboarding_hint),
                        color = ZakievColors.TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {},
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppSettingsDialog(
    customTmdbKey: String,
    hasBuiltInTmdbKey: Boolean,
    cachedTmdbCount: Int,
    durationFilter: DurationFilterConfig,
    manualZoomEnabled: Boolean,
    preferredAudioLanguage: AudioLanguagePreference,
    appLanguage: AppLanguage,
    autoPlayNextEpisode: Boolean,
    totalLocalVideos: Int,
    hiddenByDurationCount: Int,
    onDismiss: () -> Unit,
    onSaveSettings: (
        tmdbKey: String,
        filterEnabled: Boolean,
        minStepIndex: Int,
        maxStepIndex: Int,
        manualZoom: Boolean,
        preferredAudioLanguage: AudioLanguagePreference,
        appLanguage: AppLanguage,
        autoPlayNextEpisode: Boolean,
    ) -> Unit,
    onClearTmdbCache: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val isTv = LocalIsTv.current
    var keyInput by remember(customTmdbKey) { mutableStateOf(customTmdbKey) }
    var showKey by remember { mutableStateOf(false) }
    var filterEnabled by remember(durationFilter) { mutableStateOf(durationFilter.enabled) }
    var minStepIdx by remember(durationFilter) { mutableStateOf(durationFilter.minStepIndex) }
    var maxStepIdx by remember(durationFilter) { mutableStateOf(durationFilter.maxStepIndex) }
    var manualZoom by remember(manualZoomEnabled) { mutableStateOf(manualZoomEnabled) }
    var selectedAudioLang by remember(preferredAudioLanguage) { mutableStateOf(preferredAudioLanguage) }
    var selectedAppLang by remember(appLanguage) { mutableStateOf(appLanguage) }
    var autoNext by remember(autoPlayNextEpisode) { mutableStateOf(autoPlayNextEpisode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ZakievColors.Surface,
        title = { Text(stringResource(R.string.settings_title), color = Color.White) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // Interface language selector (6 languages + Auto)
                Text(
                    text = stringResource(R.string.settings_ui_lang_section),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.settings_ui_lang_hint),
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val isSelected = selectedAppLang == lang
                        val label = if (lang == AppLanguage.AUTO) {
                            stringResource(R.string.ui_lang_auto)
                        } else {
                            lang.nativeLabel
                        }
                        Row(
                            modifier = Modifier
                                .tvClickable(
                                    shape = RoundedCornerShape(10.dp),
                                    focusedScale = 1.03f,
                                    onClick = { selectedAppLang = lang },
                                )
                                .background(
                                    if (isSelected) ZakievColors.Accent.copy(alpha = 0.18f) else ZakievColors.SurfaceElevated
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) ZakievColors.Accent else ZakievColors.Divider,
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color.White else ZakievColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (isSelected) {
                                Spacer(Modifier.width(5.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = ZakievColors.Accent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(12.dp))

                // Duration filter section (min/max slider + disable toggle underneath)
                Text(
                    text = stringResource(if (isTv) R.string.settings_duration_title_tv else R.string.settings_duration_title_phone),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                if (totalLocalVideos > 0 && filterEnabled && hiddenByDurationCount > 0) {
                    Text(
                        text = stringResource(
                            R.string.settings_duration_shown_hidden,
                            totalLocalVideos - hiddenByDurationCount,
                            totalLocalVideos,
                            hiddenByDurationCount,
                        ),
                        color = ZakievColors.Accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                DurationRangeSliderSection(
                    enabled = filterEnabled,
                    minStepIndex = minStepIdx,
                    maxStepIndex = maxStepIdx,
                    onRangeChange = { newMin, newMax ->
                        minStepIdx = newMin
                        maxStepIdx = newMax
                    },
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvClickable(
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.01f,
                            onClick = { filterEnabled = !filterEnabled },
                        )
                        .background(ZakievColors.SurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(if (filterEnabled) R.string.settings_duration_enabled else R.string.settings_duration_disabled),
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(if (filterEnabled) R.string.settings_duration_enabled_sub else R.string.settings_duration_disabled_sub),
                            color = ZakievColors.TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = filterEnabled,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = ZakievColors.Accent,
                        ),
                    )
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(12.dp))

                // Playback section: auto-play next episode + (non-TV) manual pinch zoom
                Text(
                    text = stringResource(R.string.settings_playback_section),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvClickable(
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.01f,
                            onClick = { autoNext = !autoNext },
                        )
                        .background(ZakievColors.SurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_auto_next_title),
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.settings_auto_next_sub),
                            color = ZakievColors.TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = autoNext,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = ZakievColors.Accent,
                        ),
                    )
                }

                if (!isTv) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvClickable(
                                shape = RoundedCornerShape(10.dp),
                                focusedScale = 1.01f,
                                onClick = { manualZoom = !manualZoom },
                            )
                            .background(ZakievColors.SurfaceElevated)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.player_manual_zoom),
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(if (manualZoom) R.string.settings_manual_zoom_on else R.string.settings_manual_zoom_off),
                                color = ZakievColors.TextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = manualZoom,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ZakievColors.Accent,
                            ),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.settings_audio_lang_section),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.settings_audio_lang_hint),
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                )
                Spacer(Modifier.height(8.dp))
                val audioLangOptions = listOf(
                    AudioLanguagePreference.AUTO to R.string.audio_lang_auto,
                    AudioLanguagePreference.FRENCH_VFF to R.string.audio_lang_fr_vff,
                    AudioLanguagePreference.FRENCH_VFQ to R.string.audio_lang_fr_vfq,
                    AudioLanguagePreference.ENGLISH to R.string.audio_lang_en,
                    AudioLanguagePreference.SPANISH to R.string.audio_lang_es,
                    AudioLanguagePreference.PORTUGUESE to R.string.audio_lang_pt,
                    AudioLanguagePreference.GERMAN to R.string.audio_lang_de,
                    AudioLanguagePreference.ITALIAN to R.string.audio_lang_it,
                    AudioLanguagePreference.JAPANESE to R.string.audio_lang_ja,
                    AudioLanguagePreference.FILE_DEFAULT to R.string.audio_lang_default,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    audioLangOptions.forEach { (pref, labelRes) ->
                        val isSelected = selectedAudioLang == pref
                        Row(
                            modifier = Modifier
                                .tvClickable(
                                    shape = RoundedCornerShape(10.dp),
                                    focusedScale = 1.02f,
                                    onClick = { selectedAudioLang = pref },
                                )
                                .background(
                                    if (isSelected) ZakievColors.Accent.copy(alpha = 0.18f) else ZakievColors.SurfaceElevated
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) ZakievColors.Accent else ZakievColors.Divider,
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                color = if (isSelected) Color.White else ZakievColors.TextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (isSelected) {
                                Spacer(Modifier.width(5.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = ZakievColors.Accent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.settings_tmdb_section, cachedTmdbCount),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(if (hasBuiltInTmdbKey) R.string.settings_tmdb_builtin_hint else R.string.settings_tmdb_custom_hint),
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text(stringResource(R.string.settings_tmdb_key_label)) },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(R.string.cd_toggle_visibility),
                                tint = ZakievColors.TextSecondary,
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ZakievColors.Accent,
                        unfocusedBorderColor = ZakievColors.Divider,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onClearTmdbCache,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_tmdb_clear_cache), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                }

                if (!isTv) {
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = ZakievColors.Divider)
                    Spacer(Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = onOpenHelp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = null,
                            tint = ZakievColors.Accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_help_gestures), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                    }

                    Spacer(Modifier.height(6.dp))

                    OutlinedButton(
                        onClick = onOpenAbout,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = ZakievColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_about_licenses), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(stringResource(R.string.footer_project_prefix), color = ZakievColors.TextMuted, fontSize = 11.5.sp)
                        Text(
                            text = "Zakiev",
                            color = ZakievColors.TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable { onOpenUrl("https://zakiev.fr") },
                        )
                        Text(stringResource(R.string.footer_project_middle), color = ZakievColors.TextMuted, fontSize = 11.5.sp)
                        Text(
                            text = "Exanders.com",
                            color = ZakievColors.Accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable { onOpenUrl("https://exanders.com") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            val saveInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = {
                    onSaveSettings(
                        keyInput,
                        filterEnabled,
                        minStepIdx,
                        maxStepIdx,
                        manualZoom,
                        selectedAudioLang,
                        selectedAppLang,
                        autoNext,
                    )
                },
                interactionSource = saveInteraction,
                colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                modifier = Modifier.tvFocusHighlight(
                    shape = RoundedCornerShape(20.dp),
                    focusedScale = 1.05f,
                    interactionSource = saveInteraction,
                ),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            val closeInteraction = remember { MutableInteractionSource() }
            TextButton(
                onClick = onDismiss,
                interactionSource = closeInteraction,
                modifier = Modifier.tvFocusHighlight(
                    shape = RoundedCornerShape(20.dp),
                    focusedScale = 1.05f,
                    interactionSource = closeInteraction,
                ),
            ) {
                Text(stringResource(R.string.action_close), color = ZakievColors.TextSecondary)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutAndLicensesDialog(
    officialGithubRepo: String,
    onOpenHelp: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSendFeedbackEmail: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ZakievColors.Surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZakievBrandBadge(isBridge = false, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Zakiev Player", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), color = ZakievColors.TextSecondary, fontSize = 12.sp)
                }
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.footer_project_prefix), color = ZakievColors.TextSecondary, fontSize = 13.sp)
                    Text(
                        text = "Zakiev",
                        color = ZakievColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { onOpenUrl("https://zakiev.fr") },
                    )
                    Text(stringResource(R.string.footer_project_middle), color = ZakievColors.TextSecondary, fontSize = 13.sp)
                    Text(
                        text = "Exanders.com",
                        color = ZakievColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { onOpenUrl("https://exanders.com") },
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.about_official_repo, officialGithubRepo),
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable { onOpenUrl("https://github.com/$officialGithubRepo") },
                )

                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.about_privacy_policy),
                        color = ZakievColors.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { onOpenUrl("https://zakiev.fr/player/privacy/") },
                    )
                    Text("•", color = ZakievColors.TextMuted, fontSize = 12.sp)
                    Text(
                        text = stringResource(R.string.about_legal_notice),
                        color = ZakievColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { onOpenUrl("https://zakiev.fr/player/legal/") },
                    )
                }

                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenHelp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                        contentDescription = null,
                        tint = ZakievColors.Accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_help_gestures), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                }

                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onSendFeedbackEmail,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Email,
                        contentDescription = null,
                        tint = ZakievColors.BridgeGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.feedback_send_email), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                }

                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { onOpenUrl("https://github.com/$officialGithubRepo/issues") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BugReport,
                        contentDescription = null,
                        tint = ZakievColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.feedback_report_github), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(10.dp))

                Text(stringResource(R.string.about_usage_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.about_usage_body),
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )

                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.about_tmdb_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.about_tmdb_body),
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )

                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.about_licenses_title), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.about_licenses_body),
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = ZakievColors.Accent)
            }
        },
    )
}

@Composable
fun HelpAndGesturesDialog(
    officialGithubRepo: String,
    onOpenUrl: (String) -> Unit,
    onSendFeedbackEmail: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ZakievColors.Surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                    contentDescription = null,
                    tint = ZakievColors.Accent,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.help_dialog_title),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.help_section_gestures),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))

                HelpInfoRow(
                    icon = Icons.Rounded.TouchApp,
                    title = stringResource(R.string.help_gesture_tap_title),
                    description = stringResource(R.string.help_gesture_tap_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.FastForward,
                    title = stringResource(R.string.help_gesture_double_tap_title),
                    description = stringResource(R.string.help_gesture_double_tap_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.SwapHoriz,
                    title = stringResource(R.string.help_gesture_seek_title),
                    description = stringResource(R.string.help_gesture_seek_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.Brightness6,
                    title = stringResource(R.string.help_gesture_bright_vol_title),
                    description = stringResource(R.string.help_gesture_bright_vol_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.Speed,
                    title = stringResource(R.string.help_gesture_long_press_title),
                    description = stringResource(R.string.help_gesture_long_press_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.ZoomIn,
                    title = stringResource(R.string.help_gesture_pinch_title),
                    description = stringResource(R.string.help_gesture_pinch_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.help_gesture_lock_title),
                    description = stringResource(R.string.help_gesture_lock_desc),
                )

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.help_section_bridge),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))

                HelpInfoRow(
                    icon = Icons.Rounded.WifiFind,
                    iconTint = ZakievColors.BridgeGreen,
                    title = stringResource(R.string.help_bridge_tip_network_title),
                    description = stringResource(R.string.help_bridge_tip_network_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.Computer,
                    iconTint = ZakievColors.BridgeGreen,
                    title = stringResource(R.string.help_bridge_tip_pin_title),
                    description = stringResource(R.string.help_bridge_tip_pin_desc),
                )
                HelpInfoRow(
                    icon = Icons.Rounded.CheckCircle,
                    iconTint = ZakievColors.BridgeGreen,
                    title = stringResource(R.string.help_bridge_tip_sync_title),
                    description = stringResource(R.string.help_bridge_tip_sync_desc),
                )

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.help_section_feedback),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onSendFeedbackEmail,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Email,
                        contentDescription = null,
                        tint = ZakievColors.BridgeGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.feedback_send_email), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { onOpenUrl("https://github.com/$officialGithubRepo/issues") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BugReport,
                        contentDescription = null,
                        tint = ZakievColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.feedback_report_github), color = ZakievColors.TextPrimary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = ZakievColors.Accent)
            }
        },
    )
}

@Composable
private fun HelpInfoRow(
    icon: ImageVector,
    title: String,
    description: String,
    iconTint: Color = ZakievColors.Accent,
) {
    Surface(
        color = ZakievColors.SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .border(1.dp, ZakievColors.Divider.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteVideoDetailsModalSheet(
    item: RemoteMediaItem,
    localRecord: PlaybackRecord?,
    remoteImageCache: RemoteImageCache,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onMarkWatched: () -> Unit,
    onResetProgress: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val metadata = item.tmdb

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZakievColors.Surface,
        contentColor = ZakievColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black),
            ) {
                RemoteBitmapImage(
                    url = metadata?.preferredLandscapeImageUrl,
                    remoteImageCache = remoteImageCache,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(RemoteDetailsScrimBrush)
                )
                if (!item.isAvailable) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xE6D97706))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.UsbOff,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(
                                R.string.details_offline_drive,
                                item.driveLabel ?: stringResource(R.string.external_drive_fallback),
                            ),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                metadata?.formattedRating?.let { rating ->
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC000000))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "$rating / 10",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = metadata?.title ?: item.title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
            )
            if (metadata?.isEpisode == true) {
                val epHeader = listOfNotNull(metadata.episodeCode, metadata.episodeTitle).joinToString(" — ")
                if (epHeader.isNotBlank()) {
                    Text(
                        text = epHeader,
                        color = ZakievColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }

            val subtitlesCountLabel = if (item.subtitles.isNotEmpty()) {
                stringResource(R.string.details_subtitles_count, item.subtitles.size)
            } else {
                null
            }
            val subline = buildList {
                metadata?.year?.let { add(it) }
                add(item.folderName)
                add(item.extension)
                if (item.sizeBytes > 0L) add(TimeFormatter.formatFileSize(item.sizeBytes))
                subtitlesCountLabel?.let { add(it) }
            }.joinToString(" • ")
            Text(
                text = subline,
                color = ZakievColors.TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )

            if (!metadata?.genres.isNullOrEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    metadata!!.genres.forEach { genre ->
                        Surface(
                            color = ZakievColors.SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = genre,
                                color = ZakievColors.TextPrimary,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            val remoteUpdatedMs = item.progressUpdatedAtSec * 1000L
            val (watchPos, watchDur) = when {
                item.progressDurationMs > 0L && (localRecord == null || remoteUpdatedMs > localRecord.lastPlayedAt) ->
                    item.progressPositionMs to item.progressDurationMs
                localRecord != null && localRecord.durationMs > 0L ->
                    localRecord.positionMs to localRecord.durationMs
                else -> item.progressPositionMs to item.progressDurationMs
            }

            if (item.isAvailable) {
                val isTvSheet = LocalIsTv.current
                val playLabel = when {
                    ResumePolicy.shouldResume(watchPos, watchDur) ->
                        stringResource(R.string.details_resume_at, TimeFormatter.formatDuration(watchPos))
                    ResumePolicy.isCompleted(watchPos, watchDur) ->
                        stringResource(R.string.details_watch_again)
                    isTvSheet ->
                        stringResource(R.string.details_play_now)
                    else ->
                        stringResource(R.string.details_play_from_bridge)
                }
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(playLabel, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Surface(
                    color = Color(0x26D97706),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color(0x88D97706), RoundedCornerShape(12.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.UsbOff,
                            contentDescription = null,
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(
                                R.string.details_offline_banner,
                                item.driveLabel ?: stringResource(R.string.external_drive_the_fallback),
                            ),
                            color = Color(0xFFFDE68A),
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }

            val watchStatus = ResumePolicy.watchStatus(watchPos, watchDur)
            val showMarkWatched = watchStatus != WatchStatus.COMPLETED
            val showResetProgress = watchPos > 0L || localRecord != null
            if (showMarkWatched || showResetProgress) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showMarkWatched) {
                        val watchedInteraction = remember { MutableInteractionSource() }
                        OutlinedButton(
                            onClick = onMarkWatched,
                            interactionSource = watchedInteraction,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .tvFocusHighlight(
                                    shape = RoundedCornerShape(20.dp),
                                    focusedScale = 1.03f,
                                    interactionSource = watchedInteraction,
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF22C55E),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_mark_watched),
                                color = ZakievColors.TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (showResetProgress) {
                        val resetInteraction = remember { MutableInteractionSource() }
                        OutlinedButton(
                            onClick = onResetProgress,
                            interactionSource = resetInteraction,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .tvFocusHighlight(
                                    shape = RoundedCornerShape(20.dp),
                                    focusedScale = 1.03f,
                                    interactionSource = resetInteraction,
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                tint = ZakievColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_reset_progress),
                                color = ZakievColors.TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (!metadata?.overview.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.label_synopsis), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = metadata!!.overview,
                    color = ZakievColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }

            if (!metadata?.director.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.label_director, metadata!!.director!!), color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }
            if (!metadata?.cast.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.label_cast, metadata!!.cast.joinToString(", ")), color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
