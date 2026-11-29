/*
 * StudioScreen.kt — Carry-On Studio (Live Canvas), crafted with Apple Human
 * Interface Guidelines / Cupertino aesthetics (layered frosted surfaces,
 * crisp hairline borders, Freeform/PencilKit-inspired floating tool dock,
 * spring physics, tactile haptics, and clear spatial hierarchy).
 *
 * Architecture mirrors MainContent.kt / MainRoutes.kt:
 *  - [StudioContent] is 100% STATELESS and JNI-free so previews and Roborazzi
 *    screenshot tests render cleanly without loading native libraries.
 *  - [StudioRoute] binds live state from `AppGraph.studioRunner` (backed by
 *    the real Carry-On engine: `org.carryon.editor`, LAN TLS 1.3, CORE-004
 *    SHA-256 verification, and L4 single-writer authority transfer).
 */
package com.carryon.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carryon.app.studio.CanvasPoint
import com.carryon.app.studio.CanvasStroke
import com.carryon.app.studio.StudioAuthority
import com.carryon.app.studio.StudioPalette
import com.carryon.app.studio.StudioPeerOption
import com.carryon.app.studio.StudioTool
import com.carryon.app.studio.StudioToolKind
import com.carryon.app.studio.StudioTransferPhase
import com.carryon.app.studio.StudioUiState
import com.carryon.app.ui.AppGraph
import com.carryon.app.ui.model.formatBytes
import com.carryon.app.ui.theme.ConsoleTextStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/* ---- Apple HIG / Cupertino color tokens ---------------------------------- */

private data class CupertinoPalette(
    val groupedBg: Color,
    val surfaceElevated: Color,
    val frostedDock: Color,
    val segmentedTrack: Color,
    val segmentedThumb: Color,
    val hairline: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val systemBlue: Color,
    val systemGreen: Color,
    val systemOrange: Color,
    val systemRed: Color,
    val pillNeutralBg: Color,
)

private val CupertinoLight = CupertinoPalette(
    groupedBg = Color(0xFFF2F2F7),
    surfaceElevated = Color(0xFFFFFFFF),
    frostedDock = Color(0xF2FFFFFF),
    segmentedTrack = Color(0xFFE5E5EA),
    segmentedThumb = Color(0xFFFFFFFF),
    hairline = Color(0x1F000000),
    labelPrimary = Color(0xFF1C1C1E),
    labelSecondary = Color(0xFF636366),
    systemBlue = Color(0xFF007AFF),
    systemGreen = Color(0xFF34C759),
    systemOrange = Color(0xFFFF9500),
    systemRed = Color(0xFFFF3B30),
    pillNeutralBg = Color(0x14767680),
)

private val CupertinoDark = CupertinoPalette(
    groupedBg = Color(0xFF000000),
    surfaceElevated = Color(0xFF1C1C1E),
    frostedDock = Color(0xEB1C1C1E),
    segmentedTrack = Color(0xFF2C2C2E),
    segmentedThumb = Color(0xFF3A3A3C),
    hairline = Color(0x2EFFFFFF),
    labelPrimary = Color(0xFFFFFFFF),
    labelSecondary = Color(0xFFAEAEB2),
    systemBlue = Color(0xFF0A84FF),
    systemGreen = Color(0xFF30D158),
    systemOrange = Color(0xFFFF9F0A),
    systemRed = Color(0xFFFF453A),
    pillNeutralBg = Color(0x2E767680),
)

@Composable
private fun rememberCupertinoPalette(): CupertinoPalette {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (isDark) CupertinoDark else CupertinoLight
}

/* ---- Stateful route wrapper ---------------------------------------------- */

@Composable
fun StudioRoute(onPair: () -> Unit) {
    val runner = AppGraph.studioRunner
    val state by runner.state.collectAsState()

    DisposableEffect(Unit) {
        runner.onScreenActive()
        onDispose { runner.onScreenInactive() }
    }

    StudioContent(
        state = state,
        onAddStroke = runner::addStroke,
        onUndo = runner::undo,
        onClear = runner::clearCanvas,
        onSelectColor = runner::selectColor,
        onSelectToolKind = runner::selectToolKind,
        onSelectWidth = runner::selectWidth,
        onUpdateTitle = runner::updateTitle,
        onUpdateNote = runner::updateNote,
        onSelectPeer = runner::selectPeer,
        onUpdateManualPeer = runner::updateManualPeer,
        onContinueOnPeer = {
            val addr = state.effectiveTargetAddr
            if (addr != null) {
                runner.sendToPeer(
                    targetAddr = addr,
                    peerName = state.effectiveTargetName,
                    manualPin = state.manualPin,
                )
            }
        },
        onRunLocalLoopback = runner::runLocalLoopbackHandoff,
        onNewCanvas = runner::newCanvas,
        onPair = onPair,
        onDismissToast = runner::dismissToast,
        onDismissError = runner::dismissError,
    )
}

/* ---- Stateless Cupertino Studio UI (zero JNI) ---------------------------- */

@Composable
fun StudioContent(
    state: StudioUiState,
    onAddStroke: (List<CanvasPoint>) -> Unit = {},
    onUndo: () -> Unit = {},
    onClear: () -> Unit = {},
    onSelectColor: (String) -> Unit = {},
    onSelectToolKind: (StudioToolKind) -> Unit = {},
    onSelectWidth: (Double) -> Unit = {},
    onUpdateTitle: (String) -> Unit = {},
    onUpdateNote: (String) -> Unit = {},
    onSelectPeer: (String?) -> Unit = {},
    onUpdateManualPeer: (addr: String, pin: String) -> Unit = { _, _ -> },
    onContinueOnPeer: () -> Unit = {},
    onRunLocalLoopback: () -> Unit = {},
    onNewCanvas: () -> Unit = {},
    onPair: () -> Unit = {},
    onDismissToast: () -> Unit = {},
    onDismissError: () -> Unit = {},
) {
    val palette = rememberCupertinoPalette()
    val haptics = LocalHapticFeedback.current
    val uiScope = rememberCoroutineScope()

    // Spring horizontal shake when user attempts to draw while Read-Only.
    val shakeOffsetX = remember { Animatable(0f) }
    val triggerReadOnlyShake: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        uiScope.launch {
            shakeOffsetX.snapTo(0f)
            val impulse = listOf(-14f, 14f, -10f, 8f, -4f, 0f)
            for (target in impulse) {
                shakeOffsetX.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.4f, stiffness = 800f),
                )
            }
        }
    }

    // Auto-dismiss handoff toast pill after 4.2 seconds.
    LaunchedEffect(state.showToast, state.lastReceipt?.timestampMs) {
        if (state.showToast) {
            delay(4200)
            onDismissToast()
        }
    }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showPeerDialog by remember { mutableStateOf(false) }
    var showDetailsDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.groupedBg)
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Compact Cupertino top bar
        StudioTopBar(
            state = state,
            palette = palette,
            showOverflowMenu = showOverflowMenu,
            onToggleOverflow = { showOverflowMenu = it },
            onRenameClick = {
                if (state.isReadOnly) triggerReadOnlyShake() else showRenameDialog = true
            },
            onPeerClick = { showPeerDialog = true },
            onManualPeer = {
                showOverflowMenu = false
                showPeerDialog = true
            },
            onLocalLoopback = {
                showOverflowMenu = false
                onRunLocalLoopback()
            },
            onNewCanvas = {
                showOverflowMenu = false
                onNewCanvas()
            },
            onTechnicalDetails = {
                showOverflowMenu = false
                showDetailsDialog = true
            },
        )

        // 2. Inline pairing prompt when zero peers are paired
        AnimatedVisibility(
            visible = state.needsPairingPrompt,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut(),
        ) {
            CupertinoPairingBanner(palette = palette, onPair = onPair)
        }

        // 3. Inline error banner (if any)
        AnimatedVisibility(
            visible = state.error != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut(),
        ) {
            state.error?.let { err ->
                CupertinoErrorBanner(
                    message = err,
                    palette = palette,
                    onDismiss = onDismissError,
                )
            }
        }

        // 4. Spatial canvas stage (takes the visual center of gravity)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StudioArtboard(
                    strokes = state.document.strokes,
                    tool = state.document.tool,
                    bgHex = state.document.bg,
                    authority = state.authority,
                    showToast = state.showToast,
                    toastText = state.lastReceipt?.toastLabel(),
                    shakeOffsetPx = shakeOffsetX.value,
                    palette = palette,
                    onStrokeCommitted = onAddStroke,
                    onReadOnlyTouch = triggerReadOnlyShake,
                    onDismissToast = onDismissToast,
                )

                // Inline crisp sticky-note pill (carries to Mac!)
                CupertinoStickyNotePill(
                    note = state.document.note,
                    isReadOnly = state.isReadOnly,
                    palette = palette,
                    onClick = {
                        if (state.isReadOnly) triggerReadOnlyShake() else showNoteDialog = true
                    },
                )
            }
        }

        // 5. Floating Cupertino frosted bottom dock
        StudioBottomDock(
            state = state,
            palette = palette,
            onSelectColor = { hex ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectColor(hex)
            },
            onSelectToolKind = { kind ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectToolKind(kind)
            },
            onSelectWidth = { w ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectWidth(w)
            },
            onUndo = {
                if (state.isReadOnly) triggerReadOnlyShake() else {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUndo()
                }
            },
            onClear = {
                if (state.isReadOnly) triggerReadOnlyShake() else {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClear()
                }
            },
            onPrimaryAction = {
                if (state.effectiveTargetAddr == null) {
                    showPeerDialog = true
                } else {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onContinueOnPeer()
                }
            },
        )
    }

    // ---- Dialogs ----

    if (showRenameDialog) {
        RenameCanvasDialog(
            initial = state.document.title,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newTitle ->
                onUpdateTitle(newTitle)
                showRenameDialog = false
            },
        )
    }

    if (showNoteDialog) {
        StickyNoteDialog(
            initial = state.document.note,
            onDismiss = { showNoteDialog = false },
            onConfirm = { newNote ->
                onUpdateNote(newNote)
                showNoteDialog = false
            },
        )
    }

    if (showPeerDialog) {
        PeerAndManualDialog(
            state = state,
            palette = palette,
            onSelectPeer = { id ->
                onSelectPeer(id)
                showPeerDialog = false
            },
            onSaveManual = { addr, pin ->
                onUpdateManualPeer(addr, pin)
                showPeerDialog = false
            },
            onDismiss = { showPeerDialog = false },
        )
    }

    if (showDetailsDialog) {
        TechnicalDetailsDialog(
            state = state,
            palette = palette,
            onDismiss = { showDetailsDialog = false },
        )
    }
}

/* ---- Top Bar ------------------------------------------------------------- */

@Composable
private fun StudioTopBar(
    state: StudioUiState,
    palette: CupertinoPalette,
    showOverflowMenu: Boolean,
    onToggleOverflow: (Boolean) -> Unit,
    onRenameClick: () -> Unit,
    onPeerClick: () -> Unit,
    onManualPeer: () -> Unit,
    onLocalLoopback: () -> Unit,
    onNewCanvas: () -> Unit,
    onTechnicalDetails: () -> Unit,
) {
    val auth = state.authority
    val isReadOnly = auth is StudioAuthority.ReadOnly
    val statusAccent by animateColorAsState(
        targetValue = if (isReadOnly) palette.systemOrange else palette.systemGreen,
        label = "authorityAccent",
    )
    val statusBg by animateColorAsState(
        targetValue = if (isReadOnly) palette.systemOrange.copy(alpha = 0.14f) else palette.systemGreen.copy(alpha = 0.14f),
        label = "authorityBg",
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Document title + subtle rev counter (tap to rename)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onRenameClick)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    text = state.document.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val strokeCount = state.document.strokes.size
                val strokeWord = if (strokeCount == 1) "stroke" else "strokes"
                Text(
                    text = "Rev ${state.document.revision} · $strokeCount $strokeWord",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.labelSecondary,
                    maxLines = 1,
                )
            }

            // Overflow menu trigger
            Box {
                Surface(
                    shape = CircleShape,
                    color = palette.surfaceElevated,
                    border = BorderStroke(0.5.dp, palette.hairline),
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onToggleOverflow(true) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.MoreHoriz,
                            contentDescription = "Studio options",
                            tint = palette.labelPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { onToggleOverflow(false) },
                ) {
                    DropdownMenuItem(
                        text = { Text("Manual IP / PIN…") },
                        leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
                        onClick = onManualPeer,
                    )
                    DropdownMenuItem(
                        text = { Text("Local Hand-Off (LOCAL)") },
                        leadingIcon = { Icon(Icons.Outlined.Science, contentDescription = null) },
                        onClick = onLocalLoopback,
                    )
                    DropdownMenuItem(
                        text = { Text("New Canvas") },
                        leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                        onClick = onNewCanvas,
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Technical Details") },
                        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                        onClick = onTechnicalDetails,
                    )
                }
            }
        }

        // Second crisp capsule row: L4 Authority status + Peer selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Authority status capsule
            Surface(
                shape = CircleShape,
                color = statusBg,
                border = BorderStroke(0.5.dp, statusAccent.copy(alpha = 0.28f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isReadOnly) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = statusAccent,
                            modifier = Modifier.size(12.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(statusAccent, CircleShape),
                        )
                    }
                    Text(
                        text = when (auth) {
                            is StudioAuthority.ActiveWriter -> "Active · L4 Writer"
                            is StudioAuthority.ReadOnly -> "Read-Only · On ${auth.heldBy}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = statusAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Peer selector capsule
            val activePeer = state.selectedPeer
            val peerLabel = when {
                state.manualAddr.isNotBlank() -> "${state.manualAddr.substringBefore(':')} · Manual"
                activePeer != null -> "${activePeer.name} · Nearby"
                else -> "Select Peer"
            }
            Surface(
                shape = CircleShape,
                color = palette.surfaceElevated,
                border = BorderStroke(0.5.dp, palette.hairline),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onPeerClick),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        tint = if (state.effectiveTargetAddr != null) palette.systemBlue else palette.labelSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = peerLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/* ---- Inline Banners ------------------------------------------------------ */

@Composable
private fun CupertinoPairingBanner(
    palette: CupertinoPalette,
    onPair: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.systemBlue.copy(alpha = 0.11f),
        border = BorderStroke(0.5.dp, palette.systemBlue.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.WifiTethering,
                contentDescription = null,
                tint = palette.systemBlue,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Pair with your Mac to enable 1-tap handoff",
                style = MaterialTheme.typography.labelMedium,
                color = palette.labelPrimary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = palette.systemBlue,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onPair),
            ) {
                Text(
                    text = "Pair",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun CupertinoErrorBanner(
    message: String,
    palette: CupertinoPalette,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.systemRed.copy(alpha = 0.12f),
        border = BorderStroke(0.5.dp, palette.systemRed.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.labelMedium,
                color = palette.systemRed,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Dismiss error",
                    tint = palette.systemRed,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/* ---- Elevated 4:3 Paper Artboard ----------------------------------------- */

@Composable
private fun StudioArtboard(
    strokes: List<CanvasStroke>,
    tool: StudioTool,
    bgHex: String,
    authority: StudioAuthority,
    showToast: Boolean,
    toastText: String?,
    shakeOffsetPx: Float,
    palette: CupertinoPalette,
    onStrokeCommitted: (List<CanvasPoint>) -> Unit,
    onReadOnlyTouch: () -> Unit,
    onDismissToast: () -> Unit,
) {
    val isReadOnly = authority is StudioAuthority.ReadOnly
    val paperColor = remember(bgHex) { parseHexColor(bgHex, Color.White) }
    val activePoints = remember { mutableStateListOf<CanvasPoint>() }
    LaunchedEffect(isReadOnly) {
        if (isReadOnly) activePoints.clear()
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .offset { IntOffset(shakeOffsetPx.roundToInt(), 0) },
        shape = RoundedCornerShape(20.dp),
        color = paperColor,
        border = BorderStroke(0.5.dp, palette.hairline),
        shadowElevation = 6.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isReadOnly, tool) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (isReadOnly) {
                                onReadOnlyTouch()
                                // Drain gesture until lift so parent does not intercept erratically.
                                do {
                                    val ev = awaitPointerEvent()
                                } while (ev.changes.any { it.pressed })
                                return@awaitEachGesture
                            }

                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            activePoints.clear()
                            val startPt = CanvasPoint(
                                x = (down.position.x / w).toDouble().coerceIn(0.0, 1.0),
                                y = (down.position.y / h).toDouble().coerceIn(0.0, 1.0),
                            )
                            activePoints.add(startPt)
                            down.consume()

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val nx = (change.position.x / w).toDouble().coerceIn(0.0, 1.0)
                                val ny = (change.position.y / h).toDouble().coerceIn(0.0, 1.0)
                                val last = activePoints.lastOrNull()
                                if (last == null || hypot(nx - last.x, ny - last.y) >= 0.002) {
                                    activePoints.add(CanvasPoint(nx, ny))
                                }
                                change.consume()
                            }

                            if (activePoints.isNotEmpty()) {
                                val committed = activePoints.toList()
                                activePoints.clear()
                                onStrokeCommitted(committed)
                            }
                        }
                    },
            ) {
                // Crisp paper background
                drawRect(color = paperColor)

                // Subtle Apple Freeform dot grid (#E5E5EA)
                drawDotGrid(color = Color(0xFFE5E5EA))

                // Committed strokes
                for (stroke in strokes) {
                    drawStudioStroke(
                        points = stroke.points,
                        colorHex = stroke.color,
                        normalizedWidth = stroke.width,
                        kind = stroke.kind,
                        paperColor = paperColor,
                    )
                }

                // Live in-progress stroke
                if (activePoints.isNotEmpty()) {
                    drawStudioStroke(
                        points = activePoints,
                        colorHex = tool.color,
                        normalizedWidth = tool.width,
                        kind = tool.kind,
                        paperColor = paperColor,
                    )
                }
            }

            // Floating frosted Read-Only Lock Pill at top-center of artboard
            androidx.compose.animation.AnimatedVisibility(
                visible = isReadOnly,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
            ) {
                val heldBy = (authority as? StudioAuthority.ReadOnly)?.heldBy ?: "Peer"
                Surface(
                    shape = CircleShape,
                    color = Color(0xD91C1C1E),
                    border = BorderStroke(0.5.dp, Color(0x33FFFFFF)),
                    shadowElevation = 4.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = Color(0xFFFF9F0A),
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Read-Only · Editing on $heldBy",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                        )
                    }
                }
            }

            // Subtle floating toast pill on completed handoff
            androidx.compose.animation.AnimatedVisibility(
                visible = showToast && !toastText.isNullOrBlank(),
                enter = fadeIn() + slideInVertically(
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                ) { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp, start = 12.dp, end = 12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xE61C1C1E),
                    border = BorderStroke(0.5.dp, Color(0x33FFFFFF)),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onDismissToast),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF30D158),
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = toastText.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawDotGrid(color: Color) {
    val step = 18.dp.toPx().coerceAtLeast(12f)
    val radius = 1.dp.toPx().coerceAtLeast(1f)
    var y = step
    while (y < size.height) {
        var x = step
        while (x < size.width) {
            drawCircle(color = color, radius = radius, center = Offset(x, y))
            x += step
        }
        y += step
    }
}

private fun DrawScope.drawStudioStroke(
    points: List<CanvasPoint>,
    colorHex: String,
    normalizedWidth: Double,
    kind: StudioToolKind,
    paperColor: Color,
) {
    if (points.isEmpty()) return
    val baseColor = when (kind) {
        StudioToolKind.ERASER -> paperColor
        StudioToolKind.MARKER -> parseHexColor(colorHex, Color(0xFF007AFF)).copy(alpha = 0.36f)
        StudioToolKind.PEN -> parseHexColor(colorHex, Color(0xFF007AFF))
    }
    val widthMultiplier = when (kind) {
        StudioToolKind.PEN -> 1.0f
        StudioToolKind.MARKER -> 2.35f
        StudioToolKind.ERASER -> 2.8f
    }
    val strokePx = (normalizedWidth.toFloat() * size.width * widthMultiplier).coerceIn(2f, size.width * 0.18f)

    if (points.size == 1) {
        val pt = points[0]
        drawCircle(
            color = baseColor,
            radius = strokePx / 2f,
            center = Offset(pt.x.toFloat() * size.width, pt.y.toFloat() * size.height),
        )
        return
    }

    val path = Path()
    val firstX = points[0].x.toFloat() * size.width
    val firstY = points[0].y.toFloat() * size.height
    path.moveTo(firstX, firstY)

    var prevX = firstX
    var prevY = firstY
    for (i in 1 until points.size) {
        val currX = points[i].x.toFloat() * size.width
        val currY = points[i].y.toFloat() * size.height
        val midX = (prevX + currX) / 2f
        val midY = (prevY + currY) / 2f
        path.quadraticTo(prevX, prevY, midX, midY)
        prevX = currX
        prevY = currY
    }
    path.lineTo(prevX, prevY)

    drawPath(
        path = path,
        color = baseColor,
        style = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

/* ---- Inline Sticky-Note Pill --------------------------------------------- */

@Composable
private fun CupertinoStickyNotePill(
    note: String,
    isReadOnly: Boolean,
    palette: CupertinoPalette,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(0.5.dp, palette.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .alpha(if (isReadOnly) 0.72f else 1f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = if (note.isNotBlank()) palette.systemOrange else palette.labelSecondary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = note.ifBlank { "Add a note to carry with this canvas…" },
                style = MaterialTheme.typography.bodySmall,
                color = if (note.isNotBlank()) palette.labelPrimary else palette.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/* ---- Floating Cupertino Frosted Bottom Dock ------------------------------ */

@Composable
private fun StudioBottomDock(
    state: StudioUiState,
    palette: CupertinoPalette,
    onSelectColor: (String) -> Unit,
    onSelectToolKind: (StudioToolKind) -> Unit,
    onSelectWidth: (Double) -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onPrimaryAction: () -> Unit,
) {
    val tool = state.document.tool
    val toolsAlpha = if (state.isReadOnly) 0.45f else 1f

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = palette.frostedDock,
        border = BorderStroke(0.5.dp, palette.hairline),
        shadowElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Row 1: 6 Apple HIG color swatches + Undo & Clear
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(toolsAlpha),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioPalette.SWATCHES.forEach { swatch ->
                        val selected = tool.kind != StudioToolKind.ERASER &&
                            tool.color.equals(swatch.hex, ignoreCase = true)
                        CupertinoSwatchDot(
                            color = parseHexColor(swatch.hex, palette.systemBlue),
                            selected = selected,
                            ringColor = palette.labelPrimary,
                            onClick = { onSelectColor(swatch.hex) },
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onUndo,
                        enabled = state.document.strokes.isNotEmpty() && !state.isReadOnly,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = "Undo stroke",
                            tint = palette.labelPrimary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(
                        onClick = onClear,
                        enabled = state.document.strokes.isNotEmpty() && !state.isReadOnly,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Clear canvas",
                            tint = palette.systemRed,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            // Row 2: Pen / Marker / Eraser segmented capsule + 3 brush weight dots
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(toolsAlpha),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Cupertino segmented control
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.segmentedTrack,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        StudioToolKind.entries.forEach { kind ->
                            val selected = tool.kind == kind
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) palette.segmentedThumb else Color.Transparent,
                                shadowElevation = if (selected) 1.dp else 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable(role = Role.RadioButton) { onSelectToolKind(kind) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 3.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val icon = when (kind) {
                                        StudioToolKind.PEN -> Icons.Outlined.Edit
                                        StudioToolKind.MARKER -> Icons.Outlined.Brush
                                        StudioToolKind.ERASER -> Icons.Outlined.Close
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) palette.labelPrimary else palette.labelSecondary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = kind.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) palette.labelPrimary else palette.labelSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                // 3 brush weight selector dots
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.segmentedTrack,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StudioPalette.WEIGHTS.forEachIndexed { idx, preset ->
                            val selected = kotlin.math.abs(tool.width - preset.width) < 0.002
                            val dotSize = when (idx) {
                                0 -> 5.dp
                                1 -> 8.dp
                                else -> 12.dp
                            }
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) palette.segmentedThumb else Color.Transparent)
                                    .clickable(role = Role.RadioButton) { onSelectWidth(preset.width) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(dotSize)
                                        .background(
                                            if (selected) palette.labelPrimary else palette.labelSecondary,
                                            CircleShape,
                                        ),
                                )
                            }
                        }
                    }
                }
            }

            // Row 3: Prominent full-width Cupertino Handoff CTA pill
            CupertinoHandoffButton(
                state = state,
                palette = palette,
                onClick = onPrimaryAction,
            )
        }
    }
}

@Composable
private fun CupertinoSwatchDot(
    color: Color,
    selected: Boolean,
    ringColor: Color,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1.0f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 500f),
        label = "swatchScale",
    )
    Box(
        modifier = Modifier
            .size(30.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .then(
                if (selected) Modifier.border(2.dp, ringColor.copy(alpha = 0.85f), CircleShape)
                else Modifier,
            )
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(if (selected) 21.dp else 24.dp)
                .background(color, CircleShape)
                .border(0.5.dp, Color(0x26000000), CircleShape),
        )
    }
}

@Composable
private fun CupertinoHandoffButton(
    state: StudioUiState,
    palette: CupertinoPalette,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1.0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 600f),
        label = "ctaScale",
    )

    val isSending = state.transferPhase == StudioTransferPhase.SENDING
    val isReceiving = state.transferPhase == StudioTransferPhase.RECEIVING
    val isBusy = isSending || isReceiving
    val readOnly = state.authority as? StudioAuthority.ReadOnly

    val bgColor by animateColorAsState(
        targetValue = when {
            isReceiving -> palette.systemGreen
            readOnly != null -> palette.pillNeutralBg
            else -> palette.systemBlue
        },
        label = "ctaBg",
    )
    val contentColor = if (readOnly != null && !isReceiving) palette.labelSecondary else Color.White

    val label = when {
        isSending -> "Continuing on ${state.effectiveTargetName}…"
        isReceiving -> "Receiving canvas…"
        readOnly != null -> "Waiting for ${readOnly.heldBy}…"
        state.effectiveTargetAddr != null -> "Continue on ${state.effectiveTargetName}"
        else -> "Choose Mac or Enter IP"
    }

    val clickable = readOnly == null && !isBusy

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(25.dp))
            .clickable(
                enabled = clickable,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = RoundedCornerShape(25.dp),
        color = bgColor,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
            } else if (readOnly != null) {
                Icon(
                    imageVector = Icons.Outlined.WifiTethering,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(
                    imageVector = Icons.Outlined.Devices,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ---- Clean Cupertino Dialogs --------------------------------------------- */

@Composable
private fun RenameCanvasDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Canvas") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(64) },
                singleLine = true,
                label = { Text("Canvas title") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.trim().isNotEmpty()) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun StickyNoteDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Canvas Note") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(280) },
                minLines = 2,
                maxLines = 4,
                label = { Text("Carried with the canvas to Mac") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PeerAndManualDialog(
    state: StudioUiState,
    palette: CupertinoPalette,
    onSelectPeer: (String?) -> Unit,
    onSaveManual: (addr: String, pin: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var addr by remember(state.manualAddr) { mutableStateOf(state.manualAddr) }
    var pin by remember(state.manualPin) { mutableStateOf(state.manualPin) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Continue Destination") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.nearbyPeers.isNotEmpty()) {
                    Text(
                        text = "Nearby Carry-On devices",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.labelSecondary,
                    )
                    state.nearbyPeers.forEach { peer: StudioPeerOption ->
                        val selected = state.manualAddr.isBlank() && state.selectedPeer?.id == peer.id
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) palette.systemBlue.copy(alpha = 0.12f) else palette.pillNeutralBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectPeer(peer.id) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Devices,
                                    contentDescription = null,
                                    tint = if (selected) palette.systemBlue else palette.labelSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = peer.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = peer.address,
                                        style = ConsoleTextStyle,
                                        color = palette.labelSecondary,
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = palette.systemBlue,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                }

                Text(
                    text = "Manual LAN address",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.labelSecondary,
                )
                OutlinedTextField(
                    value = addr,
                    onValueChange = { addr = it },
                    singleLine = true,
                    label = { Text("IP:Port (e.g. 192.168.1.20:48961)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    singleLine = true,
                    label = { Text("Optional 64-hex PIN (blank = paired trust)") },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (state.listenAddr.isNotBlank()) {
                    HorizontalDivider()
                    Text(
                        text = "This device listens at ${state.listenAddr}",
                        style = ConsoleTextStyle,
                        color = palette.labelSecondary,
                    )
                    if (state.ownShortPin.isNotBlank()) {
                        Text(
                            text = "Pin: ${state.ownShortPin} (${state.trustedPeerCount} paired)",
                            style = ConsoleTextStyle,
                            color = palette.labelSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSaveManual(addr, pin) }) { Text("Apply") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun TechnicalDetailsDialog(
    state: StudioUiState,
    palette: CupertinoPalette,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Studio Engine Details") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Protocol: org.carryon.studio.v1 over org.carryon.editor (TLS 1.3 + L4 authority transfer).",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.labelSecondary,
                )
                Text(
                    text = "Listener: ${state.listenAddr.ifBlank { "not bound" }} · Pin ${state.ownShortPin.ifBlank { "…" }}",
                    style = ConsoleTextStyle,
                )
                Text(
                    text = "Doc ID: ${state.document.id} · Rev ${state.document.revision} · Last editor: ${state.document.lastEditor}",
                    style = ConsoleTextStyle,
                )

                state.lastReceipt?.let { r ->
                    HorizontalDivider()
                    Text(
                        text = "Last handoff (${r.evidenceClass.uppercase()})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = r.disclosure(),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.labelSecondary,
                    )
                    Text(
                        text = "Elapsed: ${r.elapsedMs} ms · Sent ${formatBytes(r.bytesSent)} · Recv ${formatBytes(r.bytesRecv)}",
                        style = ConsoleTextStyle,
                    )
                    Text(
                        text = "SHA-256: ${r.docHash.take(20)}… (verified=${r.sha256Verified})",
                        style = ConsoleTextStyle,
                    )
                    Text(
                        text = "Session: ${r.sessionId.take(18)}… · Cut ${r.cutNumber} · Epoch ${r.authorityEpoch ?: "—"} · may_mutate=${r.mayMutateAfter}",
                        style = ConsoleTextStyle,
                    )
                    Text(
                        text = "Evidence bundle verified: ${r.evidenceVerified}",
                        style = ConsoleTextStyle,
                    )
                }

                if (state.statusLog.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = "Engine log",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    state.statusLog.takeLast(12).forEach { line ->
                        Text(text = line, style = ConsoleTextStyle)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

/* ---- Pure hex color parser (JVM + Robolectric safe) ---------------------- */

private fun parseHexColor(hex: String, fallback: Color): Color {
    val clean = hex.trim().removePrefix("#")
    val parsed = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        6 -> Color(0xFF000000L or parsed)
        8 -> Color(parsed)
        else -> fallback
    }
}
