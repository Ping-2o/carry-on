/*
 * MainRoutes.kt — thin stateful wrappers: collect live engine/topology state
 * from AppGraph, map it to warm presentation models, and hand it to the
 * stateless consumer composables in MainContent.kt.
 */
package com.carryon.app.ui.screens

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.carryon.app.discovery.DiscoveredPeer
import com.carryon.app.handoff.ReceiveState
import com.carryon.app.ui.AppGraph
import com.carryon.app.ui.SessionRow
import com.carryon.app.ui.model.ActivityRole
import com.carryon.app.ui.model.ActivityUi
import com.carryon.app.ui.model.DeviceKind
import com.carryon.app.ui.model.DeviceStatus
import com.carryon.app.ui.model.DeviceUi
import com.carryon.app.ui.model.DevicesUiState
import com.carryon.app.ui.model.ReceivePhase
import com.carryon.app.ui.model.ReceiveUiState
import dev.carryon.kit.TrustRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

fun DiscoveredPeer.toUi(): DeviceUi = DeviceUi(
    id = instanceId,
    name = serviceName,
    kind = DeviceKind.fromDeviceClass(deviceClass),
    detail = if (pairingRequired) "On your Wi-Fi · Pair to connect" else "On your Wi-Fi · Ready",
    status = DeviceStatus.Nearby,
    address = dialAddress,
)

fun TrustRecord.toUi(): DeviceUi = DeviceUi(
    id = pinHex,
    name = deviceName,
    kind = DeviceKind.guess(deviceName),
    detail = if (revoked) "Removed · won't reconnect" else "Paired · Ready for one-tap handoff",
    status = if (revoked) DeviceStatus.Revoked else DeviceStatus.Paired,
)

fun SessionRow.toUi(): ActivityUi {
    val r = role.lowercase()
    val activityRole = when {
        "demo" in r -> ActivityRole.Demo
        "target" in r || "receiv" in r || "mirror" in r || "dest" in r -> ActivityRole.Received
        "source" in r || "send" in r -> ActivityRole.Sent
        else -> ActivityRole.Prepared
    }
    val directionLabel = when (activityRole) {
        ActivityRole.Received -> "Received on this phone"
        ActivityRole.Sent -> "Passed to paired device"
        ActivityRole.Prepared -> "Saved for handoff"
        ActivityRole.Demo -> "Local check"
    }
    return ActivityUi(
        id = sessionId,
        title = title.ifBlank { "Untitled handoff" },
        subtitle = directionLabel,
        state = state,
        role = activityRole,
        whenLabel = "",
    )
}

fun ReceiveState.toUi(deviceName: String, advertising: Boolean, advertisedName: String): ReceiveUiState {
    val result = lastResult
    val phase = when {
        running -> ReceivePhase.Receiving
        error != null -> ReceivePhase.Failed
        result != null && result.ok -> ReceivePhase.Done
        result != null -> ReceivePhase.Failed
        armed -> ReceivePhase.Waiting
        else -> ReceivePhase.Arming
    }
    return ReceiveUiState(
        phase = phase,
        deviceName = deviceName,
        address = displayAddr,
        shortPin = shortPin,
        fullPin = pinHex,
        advertising = advertising,
        advertisedName = advertisedName,
        trustedCount = pairedRecords,
        sessionState = sessionState,
        bytesReceived = bytesRecv,
        elapsedMs = runElapsedMs,
        verified = result?.verifyOk,
        error = error ?: if (result?.refused == true) "The file didn't pass verification, so nothing was opened." else null,
        console = console,
    )
}

@Composable
fun ReceiveRoute(onPair: () -> Unit) {
    val runner = AppGraph.receiveRunner
    val state by runner.state.collectAsState()
    val discovery by AppGraph.discovery.state.collectAsState()
    val identity by AppGraph.topology.identity.collectAsState()
    val clipboard = LocalClipboardManager.current

    // Arm once, advertise the armed port over NSD (owner-scoped so leaving
    // Receive never tears down Studio's discovery).
    LaunchedEffect(Unit) { runner.arm() }
    LaunchedEffect(state.displayAddr) {
        val port = state.displayAddr.substringAfterLast(':').toIntOrNull()
        if (state.armed && port != null && port > 0) {
            AppGraph.discovery.advertise(port = port, owner = "receive")
        }
    }
    DisposableEffect(Unit) { onDispose { AppGraph.discovery.stopAdvertise(owner = "receive") } }

    ReceiveContent(
        state = state.toUi(
            deviceName = identity?.deviceName ?: Build.MODEL,
            advertising = discovery.advertising,
            advertisedName = discovery.advertisedName,
        ),
        onAccept = { runner.accept(null, 0L) },
        onRearm = { runner.arm() },
        onCopyPin = { clipboard.setText(AnnotatedString(state.pinHex)) },
        onPair = onPair,
    )
}

@Composable
fun DevicesRoute(onPair: () -> Unit) {
    val topology = AppGraph.topology
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { topology.ensureLoaded() }
    val identity by topology.identity.collectAsState()
    val trust by topology.trust.collectAsState()
    val discovery by AppGraph.discovery.state.collectAsState()
    DisposableEffect(Unit) {
        AppGraph.discovery.startBrowse(owner = "devices")
        onDispose { AppGraph.discovery.stopBrowse(owner = "devices") }
    }
    val name = identity?.deviceName ?: Build.MODEL
    val selfId = AppGraph.discovery.localInstanceId
    DevicesContent(
        state = DevicesUiState(
            thisDevice = DeviceUi(
                id = "self",
                name = name,
                kind = DeviceKind.Phone,
                detail = "Android ${Build.VERSION.RELEASE} · Ready on Wi-Fi",
                status = DeviceStatus.ThisDevice,
                address = identity?.listenerAddr,
            ),
            browsing = discovery.browsing,
            nearby = discovery.peers.filter { it.instanceId != selfId }.map { it.toUi() },
            trusted = trust.map { it.toUi() },
            firstPeerLatencyMs = discovery.firstPeerLatencyMs,
        ),
        onPair = onPair,
        onRevoke = { pin -> scope.launch(Dispatchers.IO) { topology.revoke(pin) } },
    )
}

@Composable
fun HistoryRoute(onOpenStudio: () -> Unit) {
    val topology = AppGraph.topology
    LaunchedEffect(Unit) { topology.ensureLoaded() }
    val sessions by topology.sessions.collectAsState()
    HistoryContent(
        items = sessions.map { it.toUi() },
        onOpenStudio = onOpenStudio,
    )
}
