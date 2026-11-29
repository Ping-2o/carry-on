/*
 * PairingScreen.kt — "The Relay Studio" device pairing ceremony.
 *
 * Supports both directions over the real Carry-On engine (PairingFlow):
 *  - Scan Mac's QR (CameraX live viewfinder + 6-digit code fallback)
 *  - Show My QR (arms this phone and renders a high-contrast QR + 6-digit code)
 *  - Mutual verification code confirmation on both devices before pinning trust
 *
 * Scanned QR strings are screened by QrScanGate and validated fail-closed by
 * `pairingPayloadParse` before prefilling the connection fields.
 */
package com.carryon.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.carryon.app.pairing.PairingArmed
import com.carryon.app.pairing.PairingFlow
import com.carryon.app.pairing.PairingState
import com.carryon.app.pairing.QrScanGate
import com.carryon.app.pairing.QrScanResult
import com.carryon.app.ui.AppGraph
import com.carryon.app.ui.design.IconBadge
import com.carryon.app.ui.design.RelayHeroCard
import com.carryon.app.ui.design.RelayInsetGroup
import com.carryon.app.ui.design.RelayPillButton
import com.carryon.app.ui.design.RelayTonalButton
import com.carryon.app.ui.design.Space
import com.carryon.app.ui.model.Tone
import com.carryon.app.ui.theme.ConsoleTextStyle
import com.carryon.app.ui.theme.LocalRelayColors
import com.carryon.app.ui.theme.Mono
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dev.carryon.kit.pairingPayloadParse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

private enum class PairingMode(val label: String) {
    ScanMac("Scan Mac's QR"),
    ShowMine("Show My QR"),
}

private data class PairingBanner(val message: String, val isSuccess: Boolean)

/** High-contrast zxing BitMatrix drawn as Compose Canvas on pure white tile. */
@Composable
private fun QrCodeTile(payload: String, sizeDp: Int = 220) {
    val matrix = remember(payload) {
        try {
            QRCodeWriter().encode(
                payload,
                BarcodeFormat.QR_CODE,
                33,
                33,
                mapOf(EncodeHintType.MARGIN to 1),
            )
        } catch (_: Exception) {
            null
        }
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(0.5.dp, Color(0x14141413)),
        shadowElevation = 2.dp,
    ) {
        if (matrix == null) {
            Box(
                modifier = Modifier.size(sizeDp.dp).padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Use the 6-digit code below",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF6B6862),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Canvas(modifier = Modifier.size(sizeDp.dp).padding(16.dp)) {
                val cell = size.width / matrix.width.toFloat()
                for (x in 0 until matrix.width) {
                    for (y in 0 until matrix.height) {
                        if (matrix.get(x, y)) {
                            drawRect(
                                color = Color(0xFF141413),
                                topLeft = Offset(x * cell, y * cell),
                                size = Size(cell + 0.5f, cell + 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PairingScreen() {
    val relay = LocalRelayColors.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val topology = AppGraph.topology
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { topology.ensureLoaded() }

    var mode by remember { mutableStateOf(PairingMode.ScanMac) }
    var armed by remember { mutableStateOf<PairingArmed?>(null) }
    var arming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var awaiting by remember { mutableStateOf<PairingState.AwaitingConfirm?>(null) }
    var confirmDecision by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val acceptInFlight = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    var banner by remember { mutableStateOf<PairingBanner?>(null) }
    var srcAddr by remember { mutableStateOf("") }
    var srcCode by remember { mutableStateOf("") }
    var srcPayload by remember { mutableStateOf("") }
    var scannedPeerName by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }

    fun releaseArmedSafely(target: PairingArmed?) {
        if (target == null) return
        if (!acceptInFlight.get()) {
            runCatching { target.close() }
        } else {
            // Never close a Listener underneath a blocked JNI Session.acceptPairing
            // (UAF!). Instead nudge 127.0.0.1:<port> so acceptPairing returns and
            // closes the listener cleanly in its finally block.
            val port = target.wireAddr.substringAfterLast(':').toIntOrNull() ?: 0
            if (port > 0) {
                Thread {
                    runCatching {
                        Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", port), 400) }
                    }
                }.apply { isDaemon = true }.start()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            confirmDecision?.complete(false)
            confirmDecision = null
            releaseArmedSafely(armed)
            armed = null
        }
    }

    fun armThisPhone() {
        if (arming || armed != null || disposed.get()) return
        arming = true
        banner = null
        scope.launch {
            try {
                val card = topology.ensureLoaded() ?: return@launch
                val id = topology.durableIdentity() ?: return@launch
                val fresh = PairingFlow.armDestination(id, card.deviceName)
                if (disposed.get() || mode != PairingMode.ShowMine) {
                    runCatching { fresh.close() }
                } else {
                    armed = fresh
                }
            } catch (e: Exception) {
                banner = PairingBanner("Couldn't prepare QR code: ${e.message ?: "try again"}", isSuccess = false)
            } finally {
                arming = false
            }
        }
    }

    LaunchedEffect(mode) {
        if (mode == PairingMode.ShowMine) {
            scanning = false
            armThisPhone()
        } else {
            confirmDecision?.complete(false)
            confirmDecision = null
            releaseArmedSafely(armed)
            armed = null
        }
    }

    fun acceptScan(raw: String) {
        when (val screened = QrScanGate.screen(raw)) {
            is QrScanResult.Rejected -> {
                banner = PairingBanner("That QR code isn't from Carry-On. Try scanning your Mac's screen.", isSuccess = false)
            }
            is QrScanResult.Candidate -> try {
                val parsed = pairingPayloadParse(screened.payload)
                srcPayload = screened.payload
                srcAddr = parsed.addr
                srcCode = parsed.code
                scannedPeerName = parsed.deviceName
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                banner = PairingBanner("Found ${parsed.deviceName}. Tap Connect & Pair to finish.", isSuccess = true)
            } catch (_: Exception) {
                srcPayload = ""
                scannedPeerName = null
                banner = PairingBanner("That QR code couldn't be verified. Try again or type the 6-digit code.", isSuccess = false)
            }
        }
    }

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scanning = true
        } else {
            banner = PairingBanner("Camera access is off. You can enter the address and 6-digit code below.", isSuccess = false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(relay.surround),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.l, vertical = Space.l),
            verticalArrangement = Arrangement.spacedBy(Space.l),
        ) {
            // 1. Cupertino segmented mode switcher
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = relay.secondarySurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    PairingMode.entries.forEach { option ->
                        val selected = mode == option
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (selected) relay.elevatedSheet else Color.Transparent,
                            shadowElevation = if (selected && !relay.isDark) 1.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .clickable(enabled = !busy, role = Role.Tab) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    mode = option
                                },
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) relay.inkPrimary else relay.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // 2. Status / feedback banner
            AnimatedVisibility(visible = banner != null, enter = fadeIn(), exit = fadeOut()) {
                banner?.let { b ->
                    val accent = if (b.isSuccess) relay.emerald else relay.crimson
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accent.copy(alpha = if (relay.isDark) 0.16f else 0.11f),
                        border = BorderStroke(0.5.dp, accent.copy(alpha = 0.30f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (b.isSuccess) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = b.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = relay.inkPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 3. Mutual Verification Code Confirmation Card
            awaiting?.let { step ->
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = relay.elevatedSheet,
                    border = BorderStroke(1.dp, relay.accent.copy(alpha = 0.5f)),
                    shadowElevation = if (relay.isDark) 2.dp else 4.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(Space.xl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.m),
                    ) {
                        IconBadge(Icons.Outlined.Security, Tone.Info, size = 48.dp)
                        Text(
                            text = "Confirm Verification Code",
                            style = MaterialTheme.typography.titleLarge,
                            color = relay.inkPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Make sure ${step.peerName} shows this exact code before trusting it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = relay.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = relay.secondarySurface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = step.verification,
                                fontFamily = Mono,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp,
                                color = relay.inkPrimary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            RelayTonalButton(
                                text = "Decline",
                                onClick = { confirmDecision?.complete(false) },
                                modifier = Modifier.weight(1f),
                            )
                            RelayPillButton(
                                text = "Confirm",
                                onClick = { confirmDecision?.complete(true) },
                                modifier = Modifier.weight(1f),
                                height = 46.dp,
                            )
                        }
                    }
                }
            }

            // 4. Active pairing mode body
            if (mode == PairingMode.ScanMac) {
                RelayHeroCard {
                    if (scanning) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                border = BorderStroke(2.dp, relay.accent),
                                modifier = Modifier.size(260.dp),
                            ) {
                                QrScannerView(
                                    onScanned = { text ->
                                        scanning = false
                                        acceptScan(text)
                                    },
                                    onError = { why ->
                                        scanning = false
                                        banner = PairingBanner("Camera unavailable ($why). Enter the code below instead.", isSuccess = false)
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = "Point your camera at the QR code in Carry-On on your Mac.",
                                style = MaterialTheme.typography.bodySmall,
                                color = relay.inkSecondary,
                                textAlign = TextAlign.Center,
                            )
                            RelayTonalButton(
                                text = "Stop Camera",
                                onClick = { scanning = false },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Space.m),
                        ) {
                            IconBadge(Icons.Outlined.QrCodeScanner, Tone.Info, size = 52.dp)
                            Text(
                                text = scannedPeerName?.let { "Ready to pair with $it" } ?: "Scan your Mac's QR code",
                                style = MaterialTheme.typography.titleLarge,
                                color = relay.inkPrimary,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "Open Devices -> Pair on your Mac to display its QR code on screen.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = relay.inkSecondary,
                                textAlign = TextAlign.Center,
                            )
                            RelayPillButton(
                                text = if (scannedPeerName != null) "Scan Again" else "Open Camera",
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) scanning = true else cameraPermission.launch(Manifest.permission.CAMERA)
                                },
                                icon = Icons.Outlined.QrCodeScanner,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                RelayInsetGroup(
                    header = "Manual Code",
                    contentPadding = Space.l,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                        OutlinedTextField(
                            value = srcAddr,
                            onValueChange = {
                                srcAddr = it
                                srcPayload = ""
                                scannedPeerName = null
                            },
                            label = { Text("Mac address (e.g. 192.168.1.20:48961)") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = srcCode,
                            onValueChange = {
                                srcCode = it.take(12)
                                srcPayload = ""
                                scannedPeerName = null
                            },
                            label = { Text("6-digit code") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        RelayPillButton(
                            text = if (busy) "Connecting…" else "Connect & Pair",
                            onClick = {
                                scope.launch {
                                    val card = topology.ensureLoaded()
                                    val id = topology.durableIdentity() ?: run {
                                        banner = PairingBanner("Device identity is still starting. Try again in a moment.", isSuccess = false)
                                        return@launch
                                    }
                                    busy = true
                                    banner = null
                                    try {
                                        val state = PairingFlow.joinDestination(
                                            identity = id,
                                            addr = srcAddr.trim(),
                                            code = srcCode.trim(),
                                            payloadUri = srcPayload.trim().ifBlank { null },
                                            confirm = { step ->
                                                awaiting = step
                                                val decision = CompletableDeferred<Boolean>()
                                                confirmDecision = decision
                                                decision.await()
                                            },
                                            onEvent = {},
                                            localDeviceName = card?.deviceName ?: (android.os.Build.MODEL ?: "carryon-android"),
                                        )
                                        awaiting = null
                                        confirmDecision = null
                                        when (state) {
                                            is PairingState.Paired -> {
                                                val resolvedName = state.peerName
                                                    .takeUnless { it.isBlank() || it == "destination" }
                                                    ?: scannedPeerName
                                                    ?: "Mac"
                                                val saved = topology.recordPairingAsync(
                                                    resolvedName,
                                                    state.peerPin,
                                                    PairingFlow.utcNow(),
                                                )
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                banner = if (saved) {
                                                    PairingBanner("Paired with $resolvedName. You're ready for one-tap handoffs.", isSuccess = true)
                                                } else {
                                                    PairingBanner("Paired with $resolvedName for this session, but secure storage could not save it.", isSuccess = false)
                                                }
                                                srcAddr = ""
                                                srcCode = ""
                                                srcPayload = ""
                                                scannedPeerName = null
                                            }
                                            is PairingState.Refused -> {
                                                banner = PairingBanner("Pairing declined: ${state.why}", isSuccess = false)
                                            }
                                            PairingState.Cancelled -> {
                                                banner = PairingBanner("Pairing canceled. Nothing was saved.", isSuccess = false)
                                            }
                                            else -> Unit
                                        }
                                    } catch (e: Exception) {
                                        awaiting = null
                                        confirmDecision = null
                                        banner = PairingBanner("Couldn't reach that device: ${e.message ?: "check Wi-Fi and address"}", isSuccess = false)
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            icon = Icons.Outlined.Lock,
                            enabled = srcAddr.isNotBlank() && srcCode.isNotBlank() && !busy,
                            loading = busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                // Show My QR (Destination mode)
                RelayHeroCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.m),
                    ) {
                        val activeArmed = armed
                        if (activeArmed == null) {
                            Text(
                                text = if (arming) "Preparing QR code…" else "Couldn't open pairing listener",
                                style = MaterialTheme.typography.titleMedium,
                                color = relay.inkPrimary,
                            )
                            if (!arming) {
                                RelayPillButton(
                                    text = "Try Again",
                                    onClick = { armThisPhone() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            Text(
                                text = "Scan from your Mac",
                                style = MaterialTheme.typography.titleLarge,
                                color = relay.inkPrimary,
                            )
                            QrCodeTile(payload = activeArmed.payloadUri)
                            Surface(
                                shape = CircleShape,
                                color = relay.secondarySurface,
                                border = BorderStroke(0.5.dp, relay.hairline),
                            ) {
                                val formatted = if (activeArmed.code.length == 6) {
                                    "${activeArmed.code.substring(0, 3)} ${activeArmed.code.substring(3)}"
                                } else {
                                    activeArmed.code
                                }
                                Text(
                                    text = formatted,
                                    fontFamily = Mono,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 3.sp,
                                    color = relay.inkPrimary,
                                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                                )
                            }
                            Text(
                                text = activeArmed.displayAddr,
                                style = ConsoleTextStyle,
                                color = relay.inkSecondary,
                            )
                            if (awaiting == null) {
                                RelayPillButton(
                                    text = if (busy) "Waiting for your Mac…" else "Accept Pairing",
                                    onClick = {
                                        busy = true
                                        banner = null
                                        acceptInFlight.set(true)
                                        scope.launch {
                                            try {
                                                val state = PairingFlow.awaitPairing(
                                                    armed = activeArmed,
                                                    confirm = { step ->
                                                        awaiting = step
                                                        val decision = CompletableDeferred<Boolean>()
                                                        confirmDecision = decision
                                                        decision.await()
                                                    },
                                                    onEvent = {},
                                                )
                                                awaiting = null
                                                confirmDecision = null
                                                when (state) {
                                                    is PairingState.Paired -> {
                                                        val saved = topology.recordPairingAsync(
                                                            state.peerName,
                                                            state.peerPin,
                                                            PairingFlow.utcNow(),
                                                        )
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        banner = if (saved) {
                                                            PairingBanner("Paired with ${state.peerName}. You're ready for one-tap handoffs.", isSuccess = true)
                                                        } else {
                                                            PairingBanner("Paired with ${state.peerName} for this session, but secure storage could not save it.", isSuccess = false)
                                                        }
                                                    }
                                                    is PairingState.Refused -> {
                                                        if (!disposed.get()) {
                                                            banner = PairingBanner("Pairing declined: ${state.why}", isSuccess = false)
                                                        }
                                                    }
                                                    PairingState.Cancelled -> {
                                                        if (!disposed.get()) {
                                                            banner = PairingBanner("Pairing canceled. Nothing was saved.", isSuccess = false)
                                                        }
                                                    }
                                                    else -> Unit
                                                }
                                            } catch (e: Exception) {
                                                awaiting = null
                                                confirmDecision = null
                                                if (!disposed.get()) {
                                                    banner = PairingBanner("Connection ended: ${e.message ?: "try again"}", isSuccess = false)
                                                }
                                            } finally {
                                                acceptInFlight.set(false)
                                                // Safe to close listener ONLY after awaitPairing has returned.
                                                runCatching { activeArmed.close() }
                                                if (armed === activeArmed) {
                                                    armed = null
                                                }
                                                busy = false
                                                if (!disposed.get() && mode == PairingMode.ShowMine) {
                                                    armThisPhone()
                                                }
                                            }
                                        }
                                    },
                                    loading = busy,
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(Space.s))
        }
    }
}
