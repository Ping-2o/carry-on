/*
 * UiModels.kt — app-level, presentation-only models. Screens are stateless
 * `XContent(state, callbacks)` composables over these, so they render the same
 * from live engine state (MainRoutes.kt) and from deterministic fixtures
 * (Roborazzi screenshots, previews). Zero `dev.carryon.kit.*` JNI imports.
 */
package com.carryon.app.ui.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopMac
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.ui.graphics.vector.ImageVector
import com.carryon.app.studio.CanvasDocument
import com.carryon.app.studio.CanvasPoint
import com.carryon.app.studio.CanvasStroke
import com.carryon.app.studio.StudioAuthority
import com.carryon.app.studio.StudioPeerOption
import com.carryon.app.studio.StudioTool
import com.carryon.app.studio.StudioToolKind
import com.carryon.app.studio.StudioTransferPhase
import com.carryon.app.studio.StudioUiState

enum class Tone { Neutral, Info, Success, Warning, Danger }

enum class DeviceKind(val icon: ImageVector) {
    Laptop(Icons.Outlined.Laptop),
    Desktop(Icons.Outlined.DesktopMac),
    Phone(Icons.Outlined.PhoneAndroid),
    Tablet(Icons.Outlined.TabletAndroid),
    Unknown(Icons.Outlined.Devices);

    companion object {
        fun fromDeviceClass(deviceClass: String): DeviceKind = when (deviceClass.lowercase()) {
            "laptop" -> Laptop
            "desktop" -> Desktop
            "mobile", "phone" -> Phone
            "tablet" -> Tablet
            else -> Unknown
        }

        fun guess(name: String): DeviceKind {
            val n = name.lowercase()
            return when {
                "macbook" in n || "laptop" in n -> Laptop
                "mac" in n || "imac" in n || "desktop" in n || "pc" in n -> Desktop
                "tab" in n || "pad" in n -> Tablet
                "pixel" in n || "phone" in n || "galaxy" in n -> Phone
                else -> Unknown
            }
        }
    }
}

enum class DeviceStatus(val label: String, val tone: Tone) {
    Nearby("Nearby", Tone.Info),
    Paired("Trusted", Tone.Success),
    Revoked("Removed", Tone.Danger),
    ThisDevice("This phone", Tone.Neutral),
}

data class DeviceUi(
    val id: String,
    val name: String,
    val kind: DeviceKind,
    val detail: String,
    val status: DeviceStatus,
    val address: String? = null,
)

enum class ActivityRole(val label: String) {
    Received("Received"),
    Sent("Sent"),
    Prepared("Prepared"),
    Demo("Local"),
}

data class ActivityUi(
    val id: String,
    val title: String,
    val subtitle: String,
    /** Internal engine state string mapped to human copy via [SessionStates]. */
    val state: String,
    val role: ActivityRole,
    val whenLabel: String = "",
) {
    val stateLabel: String get() = SessionStates.label(state)
    val tone: Tone get() = SessionStates.tone(state)
}

/** Calm, human product wording for session states. */
object SessionStates {
    fun label(state: String): String = when (state) {
        "Idle" -> "Ready"
        "Preparing" -> "Getting ready"
        "CutProposed" -> "Almost ready"
        "CutSealed" -> "Ready to pass"
        "Importing" -> "Receiving"
        "ActionReady" -> "Opened"
        "ReadOnlyActive" -> "Viewing"
        "Failed" -> "Stopped"
        "Inconclusive" -> "Unconfirmed"
        "Aborted" -> "Canceled"
        else -> state
    }

    fun tone(state: String): Tone = when (state) {
        "ActionReady", "ReadOnlyActive" -> Tone.Success
        "CutSealed", "CutProposed", "Importing", "Preparing" -> Tone.Info
        "Inconclusive", "Aborted" -> Tone.Warning
        "Failed" -> Tone.Danger
        else -> Tone.Neutral
    }

    fun explanation(state: String): String = when (state) {
        "Idle" -> "Ready whenever you are."
        "Preparing" -> "Packaging your latest changes."
        "CutProposed" -> "Wrapping up before handoff."
        "CutSealed" -> "Ready to pick up on another device."
        "Importing" -> "Receiving and checking every byte."
        "ActionReady" -> "Verified and opened right where you left off."
        "ReadOnlyActive" -> "Verified and ready to view."
        "Failed" -> "Stopped safely — nothing was opened."
        "Inconclusive" -> "Couldn't confirm whether the transfer finished."
        "Aborted" -> "Canceled before anything was opened."
        else -> ""
    }
}

enum class ReceivePhase { Arming, Waiting, Receiving, Done, Failed }

data class ReceiveUiState(
    val phase: ReceivePhase,
    val deviceName: String,
    val address: String,
    val shortPin: String,
    val fullPin: String,
    val advertising: Boolean,
    val advertisedName: String,
    val trustedCount: Int,
    val sessionState: String?,
    val bytesReceived: Long,
    val elapsedMs: Long,
    val verified: Boolean?,
    val error: String?,
    val console: List<String> = emptyList(),
)

data class DevicesUiState(
    val thisDevice: DeviceUi,
    val browsing: Boolean,
    val nearby: List<DeviceUi>,
    val trusted: List<DeviceUi>,
    val firstPeerLatencyMs: Long?,
)

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(java.util.Locale.US, "%.1f MB", mb)
    return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatMs(ms: Long): String =
    if (ms < 1000) "$ms ms" else String.format(java.util.Locale.US, "%.1f s", ms / 1000.0)

/** Deterministic fixtures for Roborazzi screenshots and Compose previews (zero JNI). */
object UiFixtures {
    val thisPhone = DeviceUi(
        id = "self",
        name = "Pixel 9 Pro",
        kind = DeviceKind.Phone,
        detail = "Android 15 · Ready on Wi-Fi",
        status = DeviceStatus.ThisDevice,
        address = "192.168.1.42:47021",
    )

    val nearby = listOf(
        DeviceUi(
            id = "n1",
            name = "MacBook Pro",
            kind = DeviceKind.Laptop,
            detail = "On your Wi-Fi · Ready",
            status = DeviceStatus.Nearby,
            address = "192.168.1.20:47100",
        ),
        DeviceUi(
            id = "n2",
            name = "Mac mini",
            kind = DeviceKind.Desktop,
            detail = "On your Wi-Fi · Pair to connect",
            status = DeviceStatus.Nearby,
            address = "192.168.1.31:47100",
        ),
    )

    val trusted = listOf(
        DeviceUi("t1", "MacBook Pro", DeviceKind.Laptop, "Paired · Ready for one-tap handoff", DeviceStatus.Paired),
        DeviceUi("t2", "Mac mini", DeviceKind.Desktop, "Paired · Ready for one-tap handoff", DeviceStatus.Paired),
    )

    val activity = listOf(
        ActivityUi("a1", "Product Wireframe", "Passed to MacBook Pro · 184 ms", "ActionReady", ActivityRole.Sent, "Just now"),
        ActivityUi("a2", "Quarterly-plan.key", "From MacBook Pro · 4.8 MB", "ActionReady", ActivityRole.Received, "Today 21:14"),
        ActivityUi("a3", "Studio-photos.zip", "From Mac mini · 12.1 MB", "ReadOnlyActive", ActivityRole.Received, "Today 18:02"),
        ActivityUi("a4", "Contract-draft.pdf", "Stopped before opening", "Failed", ActivityRole.Received, "Yesterday"),
    )

    val studio = StudioUiState(
        document = CanvasDocument(
            id = "studio-fixture-1",
            title = "Relay Sketch",
            note = "Refine header alignment on MacBook",
            bg = "#FFFFFF",
            tool = StudioTool(color = "#FF4F17", width = 0.009, kind = StudioToolKind.PEN),
            strokes = listOf(
                CanvasStroke(
                    id = "s-1",
                    color = "#141413",
                    width = 0.009,
                    kind = StudioToolKind.PEN,
                    points = listOf(
                        CanvasPoint(0.16, 0.62),
                        CanvasPoint(0.26, 0.36),
                        CanvasPoint(0.38, 0.32),
                        CanvasPoint(0.49, 0.50),
                        CanvasPoint(0.62, 0.28),
                        CanvasPoint(0.76, 0.34),
                    ),
                ),
                CanvasStroke(
                    id = "s-2",
                    color = "#FF4F17",
                    width = 0.012,
                    kind = StudioToolKind.PEN,
                    points = listOf(
                        CanvasPoint(0.22, 0.72),
                        CanvasPoint(0.42, 0.68),
                        CanvasPoint(0.64, 0.62),
                        CanvasPoint(0.82, 0.46),
                    ),
                ),
                CanvasStroke(
                    id = "s-3",
                    color = "#FF9500",
                    width = 0.018,
                    kind = StudioToolKind.MARKER,
                    points = listOf(
                        CanvasPoint(0.58, 0.28),
                        CanvasPoint(0.78, 0.28),
                    ),
                ),
            ),
            revision = 4L,
            lastEditor = "Pixel 9 Pro",
        ),
        authority = StudioAuthority.ActiveWriter,
        transferPhase = StudioTransferPhase.IDLE,
        listenerReady = true,
        listenAddr = "192.168.1.42:47021",
        ownShortPin = "7f3a9c21…",
        ownFullPin = "7f3a9c21" + "0".repeat(56),
        ownDeviceName = "Pixel 9 Pro",
        trustedPeerCount = 2,
        nearbyPeers = listOf(
            StudioPeerOption(
                id = "mac-1",
                name = "MacBook Pro",
                address = "192.168.1.20:48961",
                deviceClass = "laptop",
                isTrusted = true,
            ),
        ),
        selectedPeerId = "mac-1",
    )

    val receiveWaiting = ReceiveUiState(
        phase = ReceivePhase.Waiting,
        deviceName = thisPhone.name,
        address = "192.168.1.42:47021",
        shortPin = "7f3a9c21…",
        fullPin = "7f3a9c21d0e4b8a6" + "0".repeat(48),
        advertising = true,
        advertisedName = "carryon-7f3a9c21",
        trustedCount = 2,
        sessionState = null,
        bytesReceived = 0,
        elapsedMs = 0,
        verified = null,
        error = null,
    )

    val receiveDone = receiveWaiting.copy(
        phase = ReceivePhase.Done,
        sessionState = "ActionReady",
        bytesReceived = 5_033_165,
        elapsedMs = 412,
        verified = true,
    )

    val devices = DevicesUiState(
        thisDevice = thisPhone,
        browsing = true,
        nearby = nearby,
        trusted = trusted,
        firstPeerLatencyMs = 184,
    )
}
