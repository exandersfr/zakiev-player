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
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiFind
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.zakiev.player.BuildConfig
import fr.zakiev.player.data.AppUpdateInfo
import fr.zakiev.player.data.DurationFilterConfig
import fr.zakiev.player.data.DurationFilterSteps
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.ResumePolicy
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
import fr.zakiev.player.util.TimeFormatter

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
                text = "Un projet ",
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
                text = " • par ",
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
                text = "Zakiev Player v${BuildConfig.VERSION_NAME} • À propos & licences",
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
    releasesUrl: String,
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
                    text = if (isTv) "Serveur PC" else "Zakiev Bridge (PC)",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = if (isTv) {
                        "Lance l'application serveur sur le PC (même réseau local), sélectionne le PC ci-dessous puis saisis le code PIN affiché sur le PC."
                    } else {
                        "Lance Zakiev Bridge sur ton PC Windows (même Wi-Fi ou Tailscale), puis saisis le code PIN affiché dans sa fenêtre."
                    },
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.5.sp,
                )

                if (!isTv) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onOpenUrl(releasesUrl) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = ZakievColors.BridgeGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text("Télécharger Zakiev Bridge (GitHub)", color = ZakievColors.TextPrimary, fontSize = 12.sp)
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
                        Text("Recherche sur le réseau...", color = Color.White, fontSize = 12.sp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.WifiFind,
                            contentDescription = null,
                            tint = ZakievColors.Accent,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isTv) "Rechercher mon PC sur le réseau" else "Rechercher mon PC en Wi-Fi",
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                    }
                }

                if (discoveredServers.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (isTv) {
                            "PC détectés (appuie sur OK pour pré-remplir l'IP) :"
                        } else {
                            "PC détectés (touche pour pré-remplir l'IP) :"
                        },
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
                                    contentDescription = "PIN requis",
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
                    label = { Text("Adresse IP locale (ou HTTPS)") },
                    placeholder = { Text("192.168.1.42:8765") },
                    singleLine = true,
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
                            when {
                                config.hasPin -> "Code PIN (laisser vide si inchangé ou resaisir)"
                                isTv -> "Code PIN (affiché sur le PC)"
                                else -> "Code PIN (affiché dans Zakiev Bridge)"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        autoCorrectEnabled = false,
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showPin = !showPin }) {
                            Icon(
                                imageVector = if (showPin) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Afficher / masquer",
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
                            text = if (isTv) "Déconnecter le serveur PC" else "Déconnecter Zakiev Bridge",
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
                    Text("Connecter")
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
                Text("Fermer", color = ZakievColors.TextSecondary)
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
                    text = "Min : ${previewCfg.minLabel}",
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
                    text = "Max : ${previewCfg.maxLabel}",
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
            text = previewCfg.summaryText(),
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
    Box(
        modifier = modifier
            .tvClickable(
                shape = RoundedCornerShape(8.dp),
                enabled = enabled,
                focusedScale = 1.05f,
                onClick = onClick,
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
) {
    var minIdx by remember(initialConfig) { mutableStateOf(initialConfig.minStepIndex) }
    var maxIdx by remember(initialConfig) { mutableStateOf(initialConfig.maxStepIndex) }

    AlertDialog(
        onDismissRequest = { onApplyFilter(minIdx, maxIdx) },
        containerColor = ZakievColors.Surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZakievBrandBadge(isBridge = false, size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Filtrer la durée des vidéos ?",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Tu peux exclure automatiquement les vidéos trop courtes (TikTok, captures d'écran, clips WhatsApp…) ou trop longues dans l'onglet Téléphone :",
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
                    Text("Appliquer ce filtre", fontWeight = FontWeight.SemiBold)
                }

                Spacer(Modifier.height(8.dp))

                OutlinedButton(
                    onClick = { onDisableFilter(minIdx, maxIdx) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Désactiver la fonctionnalité (tout afficher)",
                        color = ZakievColors.TextPrimary,
                        fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(12.dp))

                Surface(
                    color = ZakievColors.SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ZakievColors.Divider, RoundedCornerShape(10.dp)),
                ) {
                    Text(
                        text = "Rappel : tu pourras modifier ces durées ou activer/désactiver cette option à tout moment dans les Paramètres (⚙️).",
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

@Composable
fun AppSettingsDialog(
    customTmdbKey: String,
    hasBuiltInTmdbKey: Boolean,
    cachedTmdbCount: Int,
    durationFilter: DurationFilterConfig,
    manualZoomEnabled: Boolean,
    totalLocalVideos: Int,
    hiddenByDurationCount: Int,
    officialGithubRepo: String,
    officialReleasesUrl: String,
    updateInfo: AppUpdateInfo?,
    isCheckingUpdate: Boolean,
    onDismiss: () -> Unit,
    onSaveSettings: (tmdbKey: String, filterEnabled: Boolean, minStepIndex: Int, maxStepIndex: Int, manualZoom: Boolean) -> Unit,
    onClearTmdbCache: () -> Unit,
    onCheckUpdate: () -> Unit,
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

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ZakievColors.Surface,
        title = { Text("Paramètres", color = Color.White) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // Duration filter section (min/max slider + disable toggle underneath)
                Text(
                    text = if (isTv) "Filtre de durée (vidéos locales / USB)" else "Filtre de durée (vidéos du téléphone)",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                if (totalLocalVideos > 0 && filterEnabled && hiddenByDurationCount > 0) {
                    Text(
                        text = "${totalLocalVideos - hiddenByDurationCount} / $totalLocalVideos affichées ($hiddenByDurationCount masquées)",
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
                            text = if (filterEnabled) "Filtre de durée activé" else "Filtre de durée désactivé",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (filterEnabled) "Désactiver pour afficher toutes les vidéos" else "Activer pour masquer les vidéos hors plage",
                            color = ZakievColors.TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = filterEnabled,
                        onCheckedChange = { filterEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = ZakievColors.Accent,
                        ),
                    )
                }

                if (!isTv) {
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = ZakievColors.Divider)
                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = "Lecteur vidéo (zoom au pincement)",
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
                                onClick = { manualZoom = !manualZoom },
                            )
                            .background(ZakievColors.SurfaceElevated)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Zoom manuel",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (manualZoom) {
                                    "ON : pincer permet de zoomer librement (100% à 400%)."
                                } else {
                                    "OFF : pincer agrandit automatiquement sur les 4 bords (haut, bas, gauche, droite) sans bandes noires."
                                },
                                color = ZakievColors.TextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = manualZoom,
                            onCheckedChange = { manualZoom = it },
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
                    text = "Métadonnées TMDB ($cachedTmdbCount fiches en cache)",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (hasBuiltInTmdbKey) {
                        "Clé TMDB officielle intégrée active. Laisse vide ou saisis ta propre clé personnelle (chiffrée dans Android Keystore)."
                    } else {
                        "Saisis ta clé API TMDB v3 personnelle (chiffrée dans Android Keystore)."
                    },
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text("Clé API TMDB personnelle (optionnelle)") },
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
                                contentDescription = "Afficher / masquer",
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
                    Text("Vider le cache TMDB", color = ZakievColors.TextPrimary, fontSize = 12.sp)
                }

                if (!isTv) {
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = ZakievColors.Divider)
                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = "Mises à jour GitHub (v${BuildConfig.VERSION_NAME})",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Vérification sur $officialGithubRepo (aucun token) — ouvre GitHub dans ton navigateur pour télécharger les nouvelles versions.",
                        color = ZakievColors.TextSecondary,
                        fontSize = 11.5.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onCheckUpdate,
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = ZakievColors.Accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isCheckingUpdate) "Vérification..." else "Vérifier les mises à jour",
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                    }

                    if (updateInfo != null) {
                        Spacer(Modifier.height(6.dp))
                        val statusText = when {
                            updateInfo.hasUpdate -> "Nouvelle version ${updateInfo.latestVersion} disponible !"
                            !updateInfo.error.isNullOrBlank() -> updateInfo.error
                            else -> "Zakiev Player est à jour (v${updateInfo.currentVersion})."
                        }
                        Text(
                            text = statusText,
                            color = if (updateInfo.hasUpdate) Color(0xFF4ADE80) else ZakievColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                        if (updateInfo.hasUpdate) {
                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = { onOpenUrl(updateInfo.releasePageUrl) },
                                colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Ouvrir GitHub (${updateInfo.latestVersion})")
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = { onOpenUrl(officialReleasesUrl) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Voir les versions sur GitHub", color = ZakievColors.TextSecondary, fontSize = 12.sp)
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = ZakievColors.Divider)
                    Spacer(Modifier.height(10.dp))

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
                        Text("À propos & licences", color = ZakievColors.TextPrimary, fontSize = 12.sp)
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text("Un projet ", color = ZakievColors.TextMuted, fontSize = 11.5.sp)
                        Text(
                            text = "Zakiev",
                            color = ZakievColors.TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable { onOpenUrl("https://zakiev.fr") },
                        )
                        Text(" • par ", color = ZakievColors.TextMuted, fontSize = 11.5.sp)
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
                onClick = { onSaveSettings(keyInput, filterEnabled, minStepIdx, maxStepIdx, manualZoom) },
                interactionSource = saveInteraction,
                colors = ButtonDefaults.buttonColors(containerColor = ZakievColors.Accent),
                modifier = Modifier.tvFocusHighlight(
                    shape = RoundedCornerShape(20.dp),
                    focusedScale = 1.05f,
                    interactionSource = saveInteraction,
                ),
            ) {
                Text("Enregistrer")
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
                Text("Fermer", color = ZakievColors.TextSecondary)
            }
        },
    )
}

@Composable
fun AboutAndLicensesDialog(
    officialGithubRepo: String,
    onOpenUrl: (String) -> Unit,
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
                    Text("Version ${BuildConfig.VERSION_NAME}", color = ZakievColors.TextSecondary, fontSize = 12.sp)
                }
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Un projet ", color = ZakievColors.TextSecondary, fontSize = 13.sp)
                    Text(
                        text = "Zakiev",
                        color = ZakievColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { onOpenUrl("https://zakiev.fr") },
                    )
                    Text(" • par ", color = ZakievColors.TextSecondary, fontSize = 13.sp)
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
                    text = "Dépôt officiel : github.com/$officialGithubRepo",
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable { onOpenUrl("https://github.com/$officialGithubRepo") },
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = ZakievColors.Divider)
                Spacer(Modifier.height(10.dp))

                Text("Clause d'usage", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Zakiev Player est un lecteur vidéo local et réseau personnel (LAN). Il ne fournit, n'héberge et ne distribue aucun contenu audiovisuel.",
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )

                Spacer(Modifier.height(10.dp))
                Text("Attribution TMDB", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.",
                    color = ZakievColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )

                Spacer(Modifier.height(10.dp))
                Text("Licences open-source", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "• Zakiev Player & Zakiev Bridge — Licence MIT\n" +
                        "• LibVLC (VideoLAN) — GNU LGPL v2.1 ou ultérieure (lié dynamiquement)\n" +
                        "• AndroidX, Jetpack Compose & Material 3 — Apache License 2.0\n" +
                        "• Kotlin & Kotlinx Coroutines — Apache License 2.0",
                    color = ZakievColors.TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fermer", color = ZakievColors.Accent)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteVideoDetailsModalSheet(
    item: RemoteMediaItem,
    localRecord: PlaybackRecord?,
    remoteImageCache: RemoteImageCache,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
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
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xBB13151B)))
                        )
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
                            text = "Hors ligne (${item.driveLabel ?: "disque externe"})",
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

            val subline = buildList {
                metadata?.year?.let { add(it) }
                add(item.folderName)
                add(item.extension)
                if (item.sizeBytes > 0L) add(TimeFormatter.formatFileSize(item.sizeBytes))
                if (item.subtitles.isNotEmpty()) add("${item.subtitles.size} sous-titre(s)")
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

            if (item.isAvailable) {
                val (watchPos, watchDur) = if (localRecord != null && localRecord.durationMs > 0L) {
                    localRecord.positionMs to localRecord.durationMs
                } else {
                    item.progressPositionMs to item.progressDurationMs
                }
                val isTvSheet = LocalIsTv.current
                val playLabel = when {
                    ResumePolicy.shouldResume(watchPos, watchDur) ->
                        "Reprendre à ${TimeFormatter.formatDuration(watchPos)}"
                    ResumePolicy.isCompleted(watchPos, watchDur) ->
                        "Regarder à nouveau"
                    isTvSheet ->
                        "Lire maintenant"
                    else ->
                        "Lire depuis Zakiev Bridge"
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
                            text = "Fichier hors ligne : ${item.driveLabel ?: "le disque dur externe"} n'est actuellement pas branché sur le PC.",
                            color = Color(0xFFFDE68A),
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }

            if (!metadata?.overview.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                Text("Synopsis", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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
                Text("Réalisation : ${metadata!!.director}", color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }
            if (!metadata?.cast.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("Avec : ${metadata!!.cast.joinToString(", ")}", color = ZakievColors.TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
