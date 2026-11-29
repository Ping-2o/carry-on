/*
 * MainContent.kt — the consumer screens for Receive, Devices, and History,
 * written as 100% STATELESS composables over UiModels (zero JNI, zero AppGraph).
 *
 * Crafted in "The Relay Studio" Cupertino / Apple HIG aesthetic:
 *  - Warm Alabaster (#F5F3EE) / Deep Charcoal (#0B0B0C) surround
 *  - Elevated white / graphite sheets (24.dp hero, 14.dp inset groups)
 *  - 0.5.dp hairline dividers, International Relay Vermilion capsule CTAs
 *  - Warm, human copy — zero developer jargon or engine logs.
 */
package com.carryon.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.carryon.app.ui.design.ActivityListItem
import com.carryon.app.ui.design.DeviceListItem
import com.carryon.app.ui.design.IconBadge
import com.carryon.app.ui.design.KeyValueRow
import com.carryon.app.ui.design.MetricRow
import com.carryon.app.ui.design.MetricTile
import com.carryon.app.ui.design.RelayEmptyState
import com.carryon.app.ui.design.RelayHairlineDivider
import com.carryon.app.ui.design.RelayHeroCard
import com.carryon.app.ui.design.RelayInsetGroup
import com.carryon.app.ui.design.RelayPillButton
import com.carryon.app.ui.design.RelayTonalButton
import com.carryon.app.ui.design.Space
import com.carryon.app.ui.design.StatusChip
import com.carryon.app.ui.model.ActivityRole
import com.carryon.app.ui.model.ActivityUi
import com.carryon.app.ui.model.DeviceStatus
import com.carryon.app.ui.model.DevicesUiState
import com.carryon.app.ui.model.ReceivePhase
import com.carryon.app.ui.model.ReceiveUiState
import com.carryon.app.ui.model.SessionStates
import com.carryon.app.ui.model.Tone
import com.carryon.app.ui.model.formatBytes
import com.carryon.app.ui.model.formatMs
import com.carryon.app.ui.theme.LocalRelayColors

// ---------------------------------------------------------------- scaffolds

/** Top-level Cupertino destination: collapsing large header + width-capped inset list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopLevelScaffold(
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val relay = LocalRelayColors.current
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = relay.surround,
        topBar = {
            Column {
                LargeTopAppBar(
                    title = {
                        Text(
                            text = title,
                            color = relay.inkPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    actions = actions,
                    scrollBehavior = scroll,
                    colors = TopAppBarDefaults.largeTopAppBarColors(
                        containerColor = relay.surround,
                        scrolledContainerColor = relay.frostedTabBar,
                        titleContentColor = relay.inkPrimary,
                        actionIconContentColor = relay.inkPrimary,
                    ),
                )
                if (scroll.state.overlappedFraction > 0.05f) {
                    HorizontalDivider(thickness = 0.5.dp, color = relay.hairline)
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(relay.surround),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.l,
                    end = Space.l,
                    top = padding.calculateTopPadding() + Space.xs,
                    bottom = padding.calculateBottomPadding() + Space.xxl,
                ),
                verticalArrangement = Arrangement.spacedBy(Space.l),
                content = content,
            )
        }
    }
}

/** Pushed destination with clean Cupertino top bar and 0.5.dp hairline rule. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScaffold(title: String, onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    val relay = LocalRelayColors.current
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = relay.surround,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = relay.inkPrimary,
                        )
                    },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = relay.accent,
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = relay.surround,
                        titleContentColor = relay.inkPrimary,
                    ),
                )
                HorizontalDivider(thickness = 0.5.dp, color = relay.hairline)
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(relay.surround)
                .padding(padding),
        ) {
            content()
        }
    }
}

private fun ActivityRole.icon(): ImageVector = when (this) {
    ActivityRole.Received -> Icons.Outlined.Download
    ActivityRole.Sent -> Icons.Outlined.Upload
    ActivityRole.Prepared -> Icons.Outlined.Inventory2
    ActivityRole.Demo -> Icons.Outlined.Brush
}

// ------------------------------------------------------------------ receive

@Composable
fun ReceiveContent(
    state: ReceiveUiState,
    onAccept: () -> Unit,
    onRearm: () -> Unit,
    onCopyPin: () -> Unit,
    onPair: () -> Unit = {},
) {
    val relay = LocalRelayColors.current
    val haptics = LocalHapticFeedback.current

    TopLevelScaffold(
        title = "Receive",
        actions = {
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRearm()
                },
                enabled = state.phase != ReceivePhase.Receiving,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Refresh listener",
                    tint = relay.inkSecondary,
                )
            }
        },
    ) {
        item(key = "hero") {
            val status = when (state.phase) {
                ReceivePhase.Arming -> ReceiveHeroCopy(
                    icon = Icons.Outlined.Wifi,
                    tone = Tone.Neutral,
                    badge = "Preparing",
                    title = "Getting ready…",
                    body = "Opening a direct Wi-Fi connection so your Mac can reach this phone.",
                )
                ReceivePhase.Waiting -> if (state.trustedCount > 0) {
                    ReceiveHeroCopy(
                        icon = Icons.Outlined.Download,
                        tone = Tone.Info,
                        badge = "Ready to receive",
                        title = "Waiting for your Mac",
                        body = "Send any file from Carry-On on your Mac — it arrives verified and opens right away.",
                    )
                } else {
                    ReceiveHeroCopy(
                        icon = Icons.Outlined.QrCodeScanner,
                        tone = Tone.Warning,
                        badge = "Pairing needed",
                        title = "Pair your Mac first",
                        body = "A quick QR scan establishes trust between your devices. After that, transfers take one tap.",
                    )
                }
                ReceivePhase.Receiving -> ReceiveHeroCopy(
                    icon = Icons.Outlined.Download,
                    tone = Tone.Info,
                    badge = "Receiving",
                    title = "Receiving file…",
                    body = "Verifying every byte before opening.",
                )
                ReceivePhase.Done -> ReceiveHeroCopy(
                    icon = Icons.Outlined.CheckCircle,
                    tone = Tone.Success,
                    badge = "Verified",
                    title = "All caught up",
                    body = SessionStates.explanation(state.sessionState ?: "ActionReady"),
                )
                ReceivePhase.Failed -> ReceiveHeroCopy(
                    icon = Icons.Outlined.ErrorOutline,
                    tone = Tone.Danger,
                    badge = "Stopped",
                    title = "Transfer didn't finish",
                    body = state.error ?: "Stopped safely — nothing was opened.",
                )
            }

            RelayHeroCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.m),
                ) {
                    IconBadge(status.icon, status.tone, size = 48.dp)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatusChip(
                            text = status.badge,
                            tone = status.tone,
                            showDot = state.phase == ReceivePhase.Waiting && state.trustedCount > 0,
                        )
                        Text(
                            text = status.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = relay.inkPrimary,
                        )
                    }
                }
                Text(
                    text = status.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = relay.inkSecondary,
                )
                if (state.phase == ReceivePhase.Receiving || state.phase == ReceivePhase.Arming) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = relay.accent,
                        trackColor = relay.tintedPill,
                        strokeCap = StrokeCap.Round,
                    )
                }
                when (state.phase) {
                    ReceivePhase.Waiting -> {
                        if (state.trustedCount > 0) {
                            RelayPillButton(
                                text = "Accept from Mac",
                                onClick = onAccept,
                                icon = Icons.Outlined.Download,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            RelayPillButton(
                                text = "Pair a Device",
                                onClick = onPair,
                                icon = Icons.Outlined.QrCodeScanner,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    ReceivePhase.Done -> {
                        RelayTonalButton(
                            text = "Receive Another",
                            onClick = onRearm,
                            icon = Icons.Outlined.Refresh,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    ReceivePhase.Failed -> {
                        RelayPillButton(
                            text = "Try Again",
                            onClick = onRearm,
                            icon = Icons.Outlined.Refresh,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    else -> Unit
                }
            }
        }

        if (state.phase == ReceivePhase.Done) {
            item(key = "metrics") {
                MetricRow {
                    MetricTile(
                        label = "Size",
                        value = formatBytes(state.bytesReceived),
                        icon = Icons.Outlined.Download,
                        modifier = Modifier.weight(1f),
                        tone = Tone.Info,
                    )
                    MetricTile(
                        label = "Time",
                        value = formatMs(state.elapsedMs),
                        icon = Icons.Outlined.Speed,
                        modifier = Modifier.weight(1f),
                        tone = Tone.Neutral,
                    )
                    MetricTile(
                        label = "Integrity",
                        value = if (state.verified == true) "Verified" else "Pending",
                        icon = Icons.Outlined.Verified,
                        modifier = Modifier.weight(1f),
                        tone = if (state.verified == true) Tone.Success else Tone.Warning,
                    )
                }
            }
        }

        item(key = "phone") {
            RelayInsetGroup(
                header = "This Phone",
                headerAction = {
                    StatusChip(
                        text = if (state.advertising) "Visible on Wi-Fi" else "Paused",
                        tone = if (state.advertising) Tone.Success else Tone.Neutral,
                        showDot = state.advertising,
                    )
                },
            ) {
                KeyValueRow(label = "Name", value = state.deviceName)
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Wi-Fi Address",
                    value = state.address.ifBlank { "Starting…" },
                    mono = true,
                )
                RelayHairlineDivider(startIndent = Space.l)
                KeyValueRow(
                    label = "Device ID",
                    value = state.shortPin.ifBlank { "…" },
                    mono = true,
                    trailing = {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCopyPin()
                            },
                            enabled = state.fullPin.isNotBlank(),
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Copy device ID",
                                tint = relay.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                )
            }
        }

        item(key = "footer") {
            Text(
                text = "Files travel directly over your Wi-Fi and open in the right app once verified.",
                style = MaterialTheme.typography.bodySmall,
                color = relay.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.l),
            )
        }
    }
}

private data class ReceiveHeroCopy(
    val icon: ImageVector,
    val tone: Tone,
    val badge: String,
    val title: String,
    val body: String,
)

// ------------------------------------------------------------------ devices

@Composable
fun DevicesContent(
    state: DevicesUiState,
    onPair: () -> Unit,
    onRevoke: (String) -> Unit,
) {
    val relay = LocalRelayColors.current
    TopLevelScaffold(title = "Devices") {
        item(key = "pair-cta") {
            RelayPillButton(
                text = "Scan QR or Pair",
                onClick = onPair,
                icon = Icons.Outlined.QrCodeScanner,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(key = "nearby") {
            RelayInsetGroup(
                header = "Nearby on Wi-Fi",
                headerAction = {
                    StatusChip(
                        text = if (state.browsing) "Scanning" else "Paused",
                        tone = if (state.browsing) Tone.Info else Tone.Neutral,
                        showDot = state.browsing,
                    )
                },
            ) {
                if (state.nearby.isEmpty()) {
                    RelayEmptyState(
                        icon = Icons.Outlined.Wifi,
                        title = "No Macs nearby yet",
                        message = "Open Carry-On on your Mac while connected to the same Wi-Fi network.",
                    )
                } else {
                    state.nearby.forEachIndexed { index, device ->
                        if (index > 0) RelayHairlineDivider()
                        DeviceListItem(device = device, onClick = onPair)
                    }
                }
            }
        }

        item(key = "trusted") {
            RelayInsetGroup(header = "Trusted Devices") {
                if (state.trusted.isEmpty()) {
                    RelayEmptyState(
                        icon = Icons.Outlined.Security,
                        title = "No paired devices yet",
                        message = "Pair once with a QR scan — after that, passing work takes one tap.",
                        actionLabel = "Pair a Device",
                        actionIcon = Icons.Outlined.QrCodeScanner,
                        onAction = onPair,
                    )
                } else {
                    state.trusted.forEachIndexed { index, device ->
                        if (index > 0) RelayHairlineDivider()
                        DeviceListItem(
                            device = device,
                            trailing = {
                                if (device.status == DeviceStatus.Paired) {
                                    TextButton(onClick = { onRevoke(device.id) }) {
                                        Text(
                                            text = "Remove",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = relay.crimson,
                                        )
                                    }
                                } else {
                                    StatusChip(device.status.label, device.status.tone)
                                }
                            },
                        )
                    }
                }
            }
        }

        item(key = "this-device") {
            RelayInsetGroup(header = "This Phone") {
                DeviceListItem(device = state.thisDevice)
            }
        }
    }
}

// ------------------------------------------------------------------ history

@Composable
fun HistoryContent(
    items: List<ActivityUi>,
    onOpenStudio: () -> Unit = {},
) {
    val relay = LocalRelayColors.current
    TopLevelScaffold(title = "History") {
        if (items.isEmpty()) {
            item(key = "empty") {
                RelayHeroCard(contentPadding = Space.l) {
                    RelayEmptyState(
                        icon = Icons.Outlined.History,
                        title = "No handoffs yet",
                        message = "Canvases and files you pass between your devices will appear here.",
                        actionLabel = "Open Studio",
                        actionIcon = Icons.Outlined.Brush,
                        onAction = onOpenStudio,
                    )
                }
            }
        } else {
            item(key = "list") {
                RelayInsetGroup(header = "Recent Handoffs") {
                    items.forEachIndexed { index, item ->
                        if (index > 0) RelayHairlineDivider()
                        ActivityListItem(item = item, icon = item.role.icon())
                    }
                }
            }
            item(key = "caption") {
                Spacer(Modifier.height(Space.xs))
                Text(
                    text = "Direct over Wi-Fi · End-to-end encrypted",
                    style = MaterialTheme.typography.bodySmall,
                    color = relay.inkSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
