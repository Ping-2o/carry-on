/*
 * StudioScreen.kt — "The Relay Studio" Live Canvas for Android.
 *
 * Crafted in Apple HIG / Cupertino aesthetics matching macOS token-for-token:
 *  - Warm Alabaster (#F5F3EE) / Deep Charcoal (#0B0B0C) surround
 *  - Archival warm white (#FFFDF9) 4:3 paper artboard with #E6E2D8 dot grid (24.dp)
 *  - Floating frosted Cupertino tool dock (24.dp) + International Relay Vermilion
 *    (#FF4F17 / #FF6433) capsule CTA
 *  - Semantic status pills only: "Editing here" (Emerald) vs "On <Peer>" (Amber + Lock)
 *  - Clean "Transfer Details" bottom sheet instead of raw debug logs
 *
 * Architecture:
 *  - [StudioContent] is 100% STATELESS and JNI-free (safe for previews & Roborazzi).
 *  - [StudioRoute] binds live state from `AppGraph.studioRunner`.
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
import androidx.compose.material.icons.automirrored.outlined.Send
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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import com.carryon.app.studio.StudioSwatch
import com.carryon.app.studio.StudioTool
import com.carryon.app.studio.StudioToolKind
import com.carryon.app.studio.StudioTransferPhase
import com.carryon.app.studio.StudioTransferReceipt
import com.carryon.app.studio.StudioTrustedPeer
import com.carryon.app.studio.StudioUiState
import com.carryon.app.studio.StudioValidation
import com.carryon.app.ui.AppGraph
import com.carryon.app.ui.design.KeyValueRow
import com.carryon.app.ui.design.RelayHairlineDivider
import com.carryon.app.ui.design.RelayInsetGroup
import com.carryon.app.ui.design.Space
import com.carryon.app.ui.design.StatusChip
import com.carryon.app.ui.model.Tone
import com.carryon.app.ui.model.formatBytes
import com.carryon.app.ui.model.formatMs
import com.carryon.app.ui.theme.ConsoleTextStyle
import com.carryon.app.ui.theme.LocalRelayColors
import com.carryon.app.ui.theme.RelayColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Curated archival studio inks (all standard #RRGGBB hex carried seamlessly over the wire). */
private val RelayInkSwatches: List<StudioSwatch> = listOf(
    StudioSwatch("#141413", "Charcoal"),
    StudioSwatch("#FF4F17", "Vermilion"),
    StudioSwatch("#007AFF", "Cobalt"),
    StudioSwatch("#28CD41", "Emerald"),
    StudioSwatch("#FF9500", "Amber"),
    StudioSwatch("#5856D6", "Indigo"),
)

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
        onUpdateManualPeer = { addr, pin -> runner.updateManualPeer(addr, pin) },
        onUpdateManualPeerNamed = { addr, pin, name -> runner.updateManualPeer(addr, pin, name) },
        onSelectRememberedPeer = runner::selectRememberedPeer,
        onRefreshPeers = runner::refreshDiscovery,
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
        onNewCanvas = runner::newCanvas,
        onPair = onPair,
        onDismissToast = runner::dismissToast,
        onDismissError = runner::dismissError,
    )
}

/* ---- Stateless Cupertino Relay Studio UI (zero JNI) ---------------------- */

@OptIn(ExperimentalMaterial3Api::class)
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
    onNewCanvas: () -> Unit = {},
    onPair: () -> Unit = {},
    onDismissToast: () -> Unit = {},
    onDismissError: () -> Unit = {},
    onSelectRememberedPeer: (addr: String, name: String) -> Unit = { _, _ -> },
    onRefreshPeers: () -> Unit = {},
    onUpdateManualPeerNamed: ((addr: String, pin: String, name: String) -> Unit)? = null,
) {
    val relay = LocalRelayColors.current
    val haptics = LocalHapticFeedback.current
    val uiScope = rememberCoroutineScope()

    // Spring horizontal shake + haptic buzz when user attempts to draw while Read-Only.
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
    var showTransferSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(relay.surround)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Compact Cupertino Studio Header
        StudioTopBar(
            state = state,
            relay = relay,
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
            onNewCanvas = {
                showOverflowMenu = false
                onNewCanvas()
            },
            onTransferDetails = {
                showOverflowMenu = false
                showTransferSheet = true
            },
        )

        // 2. Inline pairing banner when zero peers are paired
        AnimatedVisibility(
            visible = state.needsPairingPrompt,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut(),
        ) {
            StudioPairingBanner(relay = relay, onPair = onPair)
        }

        // 3. Inline error banner (calm human framing)
        AnimatedVisibility(
            visible = state.error != null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut(),
        ) {
            state.error?.let { err ->
                StudioErrorBanner(
                    message = err,
                    relay = relay,
                    onDismiss = onDismissError,
                )
            }
        }

        // 4. Archival 4:3 Paper Artboard (visual center of gravity)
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
                    toastText = state.lastReceipt?.humanToast(),
                    shakeOffsetPx = shakeOffsetX.value,
                    relay = relay,
                    onStrokeCommitted = onAddStroke,
                    onReadOnlyTouch = triggerReadOnlyShake,
                    onToastClick = {
                        onDismissToast()
                        showTransferSheet = true
                    },
                )

                // Crisp inset sticky-note pill (carries with canvas to Mac)
                StudioStickyNotePill(
                    note = state.document.note,
                    isReadOnly = state.isReadOnly,
                    relay = relay,
                    onClick = {
                        if (state.isReadOnly) triggerReadOnlyShake() else showNoteDialog = true
                    },
                )
            }
        }

        // 5. Floating frosted Cupertino tool dock + Vermilion Continue pill
        StudioBottomDock(
            state = state,
            relay = relay,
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

    // ---- Dialogs & Transfer Details Bottom Sheet ----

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
        val peerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPeerDialog = false },
            sheetState = peerSheetState,
            containerColor = relay.surround,
            contentColor = relay.inkPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            PeerPickerSheetContent(
                state = state,
                relay = relay,
                onSelectPeer = { id ->
                    onSelectPeer(id)
                    showPeerDialog = false
                },
                onSelectRememberedPeer = { addr, name ->
                    onSelectRememberedPeer(addr, name)
                    showPeerDialog = false
                },
                onRefreshPeers = onRefreshPeers,
                onSaveManual = { addr, pin, preferredName ->
                    if (onUpdateManualPeerNamed != null) {
                        onUpdateManualPeerNamed(addr, pin, preferredName)
                    } else {
                        onUpdateManualPeer(addr, pin)
                    }
                    showPeerDialog = false
                },
                onPair = {
                    showPeerDialog = false
                    onPair()
                },
                onDismiss = { showPeerDialog = false },
            )
        }
    }

    if (showTransferSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTransferSheet = false },
            sheetState = sheetState,
            containerColor = relay.surround,
            contentColor = relay.inkPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            TransferDetailsSheetContent(
                state = state,
                relay = relay,
                onDismiss = { showTransferSheet = false },
            )
        }
    }
}

private fun StudioTransferReceipt.humanToast(): String = when (direction) {
    "received" -> "Picked up from $peerName · ${formatMs(elapsedMs)}"
    "local_loopback" -> "Verified locally · ${formatMs(elapsedMs)}"
    else -> "Continuing on $peerName · ${formatMs(elapsedMs)}"
}

/* ---- Top Bar ------------------------------------------------------------- */

@Composable
private fun StudioTopBar(
    state: StudioUiState,
    relay: RelayColors,
    showOverflowMenu: Boolean,
    onToggleOverflow: (Boolean) -> Unit,
    onRenameClick: () -> Unit,
    onPeerClick: () -> Unit,
    onManualPeer: () -> Unit,
    onNewCanvas: () -> Unit,
    onTransferDetails: () -> Unit,
) {
    val auth = state.authority
    val isReadOnly = auth is StudioAuthority.ReadOnly
    val statusAccent by animateColorAsState(
        targetValue = if (isReadOnly) relay.amber else relay.emerald,
        label = "authorityAccent",
    )
    val statusBg by animateColorAsState(
        targetValue = statusAccent.copy(alpha = if (relay.isDark) 0.18f else 0.13f),
        label = "authorityBg",
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Document title + quiet stroke count (tap to rename)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onRenameClick)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    text = state.document.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = relay.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val strokeCount = state.document.strokes.size
                val subtitle = when (strokeCount) {
                    0 -> "Blank canvas"
                    1 -> "1 stroke"
                    else -> "$strokeCount strokes"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = relay.inkSecondary,
                    maxLines = 1,
                )
            }

            // Overflow menu trigger
            Box {
                Surface(
                    shape = CircleShape,
                    color = relay.elevatedSheet,
                    border = BorderStroke(0.5.dp, relay.hairline),
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onToggleOverflow(true) },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.MoreHoriz,
                            contentDescription = "Canvas options",
                            tint = relay.inkPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { onToggleOverflow(false) },
                    containerColor = relay.elevatedSheet,
                ) {
                    DropdownMenuItem(
                        text = { Text("New Canvas", color = relay.inkPrimary) },
                        leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null, tint = relay.inkPrimary) },
                        onClick = onNewCanvas,
                    )
                    DropdownMenuItem(
                        text = { Text("Choose Mac or Address…", color = relay.inkPrimary) },
                        leadingIcon = { Icon(Icons.Outlined.Devices, contentDescription = null, tint = relay.inkPrimary) },
                        onClick = onManualPeer,
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = relay.hairline)
                    DropdownMenuItem(
                        text = { Text("Transfer Details", color = relay.inkPrimary) },
                        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null, tint = relay.inkSecondary) },
                        onClick = onTransferDetails,
                    )
                }
            }
        }

        // Second crisp capsule row: Human status pill + Peer selector pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Authority status pill
            Surface(
                shape = CircleShape,
                color = statusBg,
                border = BorderStroke(0.5.dp, statusAccent.copy(alpha = 0.25f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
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
                            is StudioAuthority.ActiveWriter -> "Editing here"
                            is StudioAuthority.ReadOnly -> "On ${auth.heldBy}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = statusAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Peer selector capsule
            val hasTarget = state.effectiveTargetAddr != null
            val peerLabel = if (hasTarget) state.effectiveTargetName else "Choose Mac"
            Surface(
                shape = CircleShape,
                color = relay.elevatedSheet,
                border = BorderStroke(0.5.dp, relay.hairline),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onPeerClick),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        tint = if (hasTarget) relay.accent else relay.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = peerLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = relay.inkPrimary,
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
private fun StudioPairingBanner(
    relay: RelayColors,
    onPair: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = relay.elevatedSheet,
        border = BorderStroke(0.5.dp, relay.hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.QrCodeScanner,
                contentDescription = null,
                tint = relay.accent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Pair your Mac for one-tap handoff",
                style = MaterialTheme.typography.labelMedium,
                color = relay.inkPrimary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = relay.accent,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onPair),
            ) {
                Text(
                    text = "Pair",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun StudioErrorBanner(
    message: String,
    relay: RelayColors,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = relay.crimson.copy(alpha = if (relay.isDark) 0.16f else 0.10f),
        border = BorderStroke(0.5.dp, relay.crimson.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.labelMedium,
                color = relay.crimson,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Dismiss",
                    tint = relay.crimson,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/* ---- Elevated 4:3 Archival Paper Artboard -------------------------------- */

@Composable
private fun StudioArtboard(
    strokes: List<CanvasStroke>,
    tool: StudioTool,
    bgHex: String,
    authority: StudioAuthority,
    showToast: Boolean,
    toastText: String?,
    shakeOffsetPx: Float,
    relay: RelayColors,
    onStrokeCommitted: (List<CanvasPoint>) -> Unit,
    onReadOnlyTouch: () -> Unit,
    onToastClick: () -> Unit,
) {
    val isReadOnly = authority is StudioAuthority.ReadOnly
    // Render default white canvases on archival warm white (#FFFDF9) paper.
    val paperColor = remember(bgHex, relay.paperBackground) {
        if (bgHex.isBlank() || bgHex.equals("#FFFFFF", ignoreCase = true)) {
            relay.paperBackground
        } else {
            parseHexColor(bgHex, relay.paperBackground)
        }
    }
    val activePoints = remember { mutableStateListOf<CanvasPoint>() }
    val latestOnStrokeCommitted by rememberUpdatedState(onStrokeCommitted)
    val latestOnReadOnlyTouch by rememberUpdatedState(onReadOnlyTouch)
    LaunchedEffect(isReadOnly) {
        if (isReadOnly) activePoints.clear()
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .offset { IntOffset(shakeOffsetPx.roundToInt(), 0) },
        shape = RoundedCornerShape(24.dp),
        color = paperColor,
        border = BorderStroke(0.5.dp, relay.hairline),
        shadowElevation = if (relay.isDark) 2.dp else 6.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isReadOnly) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (isReadOnly) {
                                latestOnReadOnlyTouch()
                                do {
                                    val ev = awaitPointerEvent()
                                } while (ev.changes.any { it.pressed })
                                return@awaitEachGesture
                            }

                            val pointerId = down.id
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            activePoints.clear()
                            activePoints.add(
                                CanvasPoint(
                                    x = (down.position.x / w).toDouble().coerceIn(0.0, 1.0),
                                    y = (down.position.y / h).toDouble().coerceIn(0.0, 1.0),
                                ),
                            )
                            down.consume()

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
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
                                latestOnStrokeCommitted(committed)
                            }
                        }
                    },
            ) {
                // Archival warm paper sheet
                drawRect(color = paperColor)

                // Subtle archival dot grid (#E6E2D8)
                drawDotGrid(color = relay.paperDotGrid)

                // Committed strokes
                for (stroke in strokes) {
                    drawStudioStroke(
                        points = stroke.points,
                        colorHex = stroke.color,
                        normalizedWidth = stroke.width,
                        kind = stroke.kind,
                        paperColor = paperColor,
                        fallbackColor = relay.accent,
                    )
                }

                // Live stroke in progress
                if (activePoints.isNotEmpty()) {
                    drawStudioStroke(
                        points = activePoints,
                        colorHex = tool.color,
                        normalizedWidth = tool.width,
                        kind = tool.kind,
                        paperColor = paperColor,
                        fallbackColor = relay.accent,
                    )
                }
            }

            // Quiet blank-canvas prompt (disappears on first stroke)
            if (strokes.isEmpty() && activePoints.isEmpty() && !isReadOnly) {
                Text(
                    text = "Sketch here, then pass to Mac",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFB3AEA3),
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            // Floating dark-frosted Read-Only Lock Pill
            androidx.compose.animation.AnimatedVisibility(
                visible = isReadOnly,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
            ) {
                val heldBy = (authority as? StudioAuthority.ReadOnly)?.heldBy ?: "Mac"
                Surface(
                    shape = CircleShape,
                    color = Color(0xE0141413),
                    border = BorderStroke(0.5.dp, Color(0x2EFFFFFF)),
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
                            text = "Continuing on $heldBy",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                        )
                    }
                }
            }

            // Subtle floating handoff confirmation pill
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
                    color = Color(0xE6141413),
                    border = BorderStroke(0.5.dp, Color(0x2EFFFFFF)),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onToastClick),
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
    fallbackColor: Color,
) {
    if (points.isEmpty()) return
    val baseColor = when (kind) {
        StudioToolKind.ERASER -> paperColor
        StudioToolKind.MARKER -> parseHexColor(colorHex, fallbackColor).copy(alpha = 0.36f)
        StudioToolKind.PEN -> parseHexColor(colorHex, fallbackColor)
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
private fun StudioStickyNotePill(
    note: String,
    isReadOnly: Boolean,
    relay: RelayColors,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = relay.elevatedSheet,
        border = BorderStroke(0.5.dp, relay.hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .alpha(if (isReadOnly) 0.65f else 1f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = if (note.isNotBlank()) relay.accent else relay.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = note.ifBlank { "Add a note to carry along…" },
                style = MaterialTheme.typography.bodySmall,
                color = if (note.isNotBlank()) relay.inkPrimary else relay.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/* ---- Floating Frosted Tool Dock ------------------------------------------ */

@Composable
private fun StudioBottomDock(
    state: StudioUiState,
    relay: RelayColors,
    onSelectColor: (String) -> Unit,
    onSelectToolKind: (StudioToolKind) -> Unit,
    onSelectWidth: (Double) -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onPrimaryAction: () -> Unit,
) {
    val tool = state.document.tool
    val toolsAlpha = if (state.isReadOnly) 0.42f else 1f

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = relay.frostedDock,
        border = BorderStroke(0.5.dp, relay.hairline),
        shadowElevation = if (relay.isDark) 2.dp else 6.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Row 1: 6 archival ink swatches + Undo & Clear
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(toolsAlpha),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RelayInkSwatches.forEach { swatch ->
                        val selected = tool.kind != StudioToolKind.ERASER &&
                            tool.color.equals(swatch.hex, ignoreCase = true)
                        StudioSwatchDot(
                            color = parseHexColor(swatch.hex, relay.accent),
                            selected = selected,
                            ringColor = relay.inkPrimary,
                            onClick = { onSelectColor(swatch.hex) },
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val canUndoOrClear = state.document.strokes.isNotEmpty() && !state.isReadOnly
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndoOrClear,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = "Undo stroke",
                            tint = relay.inkPrimary.copy(alpha = if (canUndoOrClear) 1f else 0.32f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(
                        onClick = onClear,
                        enabled = canUndoOrClear,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Clear canvas",
                            tint = relay.crimson.copy(alpha = if (canUndoOrClear) 1f else 0.32f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            // Row 2: Segmented Pen / Marker / Eraser + 3 brush weight presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(toolsAlpha),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = relay.secondarySurface,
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
                                color = if (selected) relay.elevatedSheet else Color.Transparent,
                                shadowElevation = if (selected && !relay.isDark) 1.dp else 0.dp,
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
                                        tint = if (selected) relay.inkPrimary else relay.inkSecondary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = kind.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) relay.inkPrimary else relay.inkSecondary,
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
                    color = relay.secondarySurface,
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
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) relay.elevatedSheet else Color.Transparent)
                                    .clickable(role = Role.RadioButton) { onSelectWidth(preset.width) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(dotSize)
                                        .background(
                                            if (selected) relay.inkPrimary else relay.inkSecondary,
                                            CircleShape,
                                        ),
                                )
                            }
                        }
                    }
                }
            }

            // Row 3: Prominent full-width International Relay Vermilion capsule CTA
            StudioHandoffButton(
                state = state,
                relay = relay,
                onClick = onPrimaryAction,
            )
        }
    }
}

@Composable
private fun StudioSwatchDot(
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
private fun StudioHandoffButton(
    state: StudioUiState,
    relay: RelayColors,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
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
            isReceiving -> relay.emerald
            readOnly != null -> relay.tintedPill
            else -> relay.accent
        },
        label = "ctaBg",
    )
    val contentColor = if (readOnly != null && !isReceiving) relay.inkSecondary else Color.White

    val label = when {
        isSending -> "Continuing on ${state.effectiveTargetName}…"
        isReceiving -> "Receiving canvas…"
        readOnly != null -> "Waiting for ${readOnly.heldBy}"
        state.effectiveTargetAddr != null -> "Continue on ${state.effectiveTargetName}"
        else -> "Choose a Mac"
    }

    val clickable = readOnly == null && !isBusy

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .scale(pressScale)
            .clip(CircleShape)
            .clickable(
                enabled = clickable,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = CircleShape,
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
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(
                    imageVector = if (state.effectiveTargetAddr != null) {
                        Icons.AutoMirrored.Outlined.Send
                    } else {
                        Icons.Outlined.Devices
                    },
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

/* ---- Clean Transfer Details Bottom Sheet --------------------------------- */

@Composable
private fun TransferDetailsSheetContent(
    state: StudioUiState,
    relay: RelayColors,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(Space.l),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Transfer Details",
                style = MaterialTheme.typography.titleLarge,
                color = relay.inkPrimary,
            )
            StatusChip(
                text = if (state.isReadOnly) "Viewing" else "Editing here",
                tone = if (state.isReadOnly) Tone.Warning else Tone.Success,
                showDot = !state.isReadOnly,
                icon = if (state.isReadOnly) Icons.Outlined.Lock else null,
            )
        }

        val receipt = state.lastReceipt
        if (receipt == null) {
            RelayInsetGroup(header = "Status") {
                KeyValueRow(label = "Canvas", value = state.document.title)
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Connection",
                    value = if (state.listenerReady) "Ready on Wi-Fi" else "Starting…",
                )
                if (state.listenAddr.isNotBlank()) {
                    RelayHairlineDivider(startIndent = Space.l)
                    KeyValueRow(label = "Local Address", value = state.listenAddr, mono = true)
                }
            }
            Text(
                text = "Tap Continue on Mac when you're ready to pass this canvas over Wi-Fi.",
                style = MaterialTheme.typography.bodySmall,
                color = relay.inkSecondary,
            )
        } else {
            val totalBytes = (receipt.bytesSent + receipt.bytesRecv).coerceAtLeast(0L)
            RelayInsetGroup(header = "Last Handoff") {
                KeyValueRow(
                    label = "Device",
                    value = receipt.peerName,
                )
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Direction",
                    value = when (receipt.direction) {
                        "received" -> "Received on this phone"
                        "local_loopback" -> "Checked on this phone"
                        else -> "Passed to ${receipt.peerName}"
                    },
                )
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Speed",
                    value = formatMs(receipt.elapsedMs),
                    mono = true,
                )
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Data",
                    value = formatBytes(totalBytes),
                    mono = true,
                )
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Integrity",
                    value = if (receipt.sha256Verified) "Verified" else "Unconfirmed",
                )
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Path",
                    value = if (receipt.evidenceClass == "physical") "Direct over Wi-Fi" else "Local check",
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onDismiss),
            shape = CircleShape,
            color = relay.tintedPill,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelLarge,
                    color = relay.inkPrimary,
                )
            }
        }
    }
}

/* ---- Clean Dialogs ------------------------------------------------------- */

@Composable
private fun RenameCanvasDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val relay = LocalRelayColors.current
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = relay.elevatedSheet,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Rename Canvas", color = relay.inkPrimary) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(64) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                label = { Text("Title") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.trim().isNotEmpty()) {
                Text("Save", color = relay.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = relay.inkSecondary) }
        },
    )
}

@Composable
private fun StickyNoteDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val relay = LocalRelayColors.current
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = relay.elevatedSheet,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Canvas Note", color = relay.inkPrimary) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(280) },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(10.dp),
                label = { Text("Carried with your canvas") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) {
                Text("Save", color = relay.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = relay.inkSecondary) }
        },
    )
}

@Composable
private fun PeerPickerSheetContent(
    state: StudioUiState,
    relay: RelayColors,
    onSelectPeer: (String?) -> Unit,
    onSelectRememberedPeer: (addr: String, name: String) -> Unit,
    onRefreshPeers: () -> Unit,
    onSaveManual: (addr: String, pin: String, preferredName: String) -> Unit,
    onPair: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isPaired = state.trustedPeerCount > 0
    var addr by remember(state.manualAddr, state.lastPeerAddr) {
        mutableStateOf(state.manualAddr.ifBlank { state.lastPeerAddr })
    }
    var pin by remember(state.manualPin) { mutableStateOf(state.manualPin) }
    var showPinField by remember(isPaired, state.manualPin) {
        mutableStateOf(!isPaired || state.manualPin.isNotBlank())
    }
    var selectedTrustedName by remember(state.trustedPeers) {
        mutableStateOf(
            if (state.trustedPeers.size == 1) state.trustedPeers[0].name else "",
        )
    }

    val cleanAddr = addr.trim()
    val addrValid = StudioValidation.isValidDialAddress(cleanAddr)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        // Header: "Choose a Mac" + Refresh pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Choose a Mac",
                style = MaterialTheme.typography.titleLarge,
                color = relay.inkPrimary,
            )
            Surface(
                shape = CircleShape,
                color = relay.elevatedSheet,
                border = BorderStroke(0.5.dp, relay.hairline),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onRefreshPeers),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh nearby devices",
                        tint = relay.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Refresh",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = relay.accent,
                    )
                }
            }
        }

        // 1. Nearby discovered Macs on Wi-Fi
        Text(
            text = "Nearby on Wi-Fi",
            style = MaterialTheme.typography.labelMedium,
            color = relay.inkSecondary,
        )
        if (state.nearbyPeers.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.nearbyPeers.forEach { peer: StudioPeerOption ->
                    val selected = state.manualAddr.isBlank() && state.selectedPeer?.id == peer.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) relay.accent.copy(alpha = 0.12f) else relay.elevatedSheet,
                        border = BorderStroke(
                            0.5.dp,
                            if (selected) relay.accent.copy(alpha = 0.45f) else relay.hairline,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) { onSelectPeer(peer.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Devices,
                                contentDescription = null,
                                tint = if (selected) relay.accent else relay.inkSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = peer.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = relay.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = peer.address,
                                    style = ConsoleTextStyle,
                                    color = relay.inkSecondary,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = relay.accent,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = relay.elevatedSheet,
                border = BorderStroke(0.5.dp, relay.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.isBrowsing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = relay.accent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Wifi,
                            contentDescription = null,
                            tint = relay.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = if (state.isBrowsing) {
                            "Looking for your Mac on Wi-Fi… Open Carry-On on your Mac, or enter its address below."
                        } else {
                            "No Macs spotted yet. Tap Refresh or enter your Mac's address below."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = relay.inkSecondary,
                    )
                }
            }
        }

        // 2. Trusted (paired) devices — one-tap if address known, else prefill name & enter IP:port once
        if (state.trustedPeers.isNotEmpty()) {
            Text(
                text = "Paired Devices",
                style = MaterialTheme.typography.labelMedium,
                color = relay.inkSecondary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.trustedPeers.forEach { trusted: StudioTrustedPeer ->
                    val known = trusted.knownAddr
                    val isSelected = known != null && state.effectiveTargetAddr == known
                    val isPrefilled = known == null && selectedTrustedName == trusted.name
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected || isPrefilled) relay.accent.copy(alpha = 0.10f) else relay.elevatedSheet,
                        border = BorderStroke(
                            0.5.dp,
                            if (isSelected || isPrefilled) relay.accent.copy(alpha = 0.40f) else relay.hairline,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) {
                                if (known != null) {
                                    onSelectRememberedPeer(known, trusted.name)
                                } else {
                                    selectedTrustedName = trusted.name
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Devices,
                                contentDescription = null,
                                tint = if (isSelected) relay.accent else relay.emerald,
                                modifier = Modifier.size(19.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = trusted.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = relay.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = known ?: "Paired · Enter its Studio IP:port below (no PIN needed)",
                                    style = if (known != null) ConsoleTextStyle else MaterialTheme.typography.bodySmall,
                                    color = relay.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = relay.accent,
                                    modifier = Modifier.size(19.dp),
                                )
                            } else {
                                StatusChip(
                                    text = if (known != null) "Ready" else "Paired",
                                    tone = Tone.Success,
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = relay.hairline)

        // 3. Direct Mac address (IP:port) — no PIN needed when already paired!
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (selectedTrustedName.isNotBlank()) {
                    "Address for $selectedTrustedName"
                } else {
                    "Mac Address (IP:port)"
                },
                style = MaterialTheme.typography.labelMedium,
                color = relay.inkSecondary,
            )
            OutlinedTextField(
                value = addr,
                onValueChange = { addr = it },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                label = { Text("IP:port (e.g. 192.168.1.20:48961)") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (isPaired) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Already paired — no PIN needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = relay.emerald,
                    )
                    TextButton(onClick = { showPinField = !showPinField }) {
                        Text(
                            text = if (showPinField) "Hide PIN" else "Use custom PIN",
                            style = MaterialTheme.typography.labelSmall,
                            color = relay.inkSecondary,
                        )
                    }
                }
            }
            if (showPinField) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    label = {
                        Text(if (isPaired) "Device PIN (optional — paired trust used if blank)" else "Device PIN (64-char hex)")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Primary Vermilion "Use This Mac" capsule
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = addrValid,
                    role = Role.Button,
                    onClick = {
                        val effectivePin = if (showPinField) pin.trim() else ""
                        onSaveManual(cleanAddr, effectivePin, selectedTrustedName)
                    },
                ),
            shape = CircleShape,
            color = if (addrValid) relay.accent else relay.tintedPill,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = if (selectedTrustedName.isNotBlank()) "Use $selectedTrustedName" else "Use This Mac",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (addrValid) Color.White else relay.inkSecondary,
                )
            }
        }

        // Secondary actions row: Scan QR + Close
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onPair) {
                Icon(
                    imageVector = Icons.Outlined.QrCodeScanner,
                    contentDescription = null,
                    tint = relay.accent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isPaired) "Pair another Mac" else "Scan QR to pair a Mac",
                    color = relay.accent,
                )
            }
            TextButton(onClick = onDismiss) {
                Text("Close", color = relay.inkSecondary)
            }
        }
    }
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
