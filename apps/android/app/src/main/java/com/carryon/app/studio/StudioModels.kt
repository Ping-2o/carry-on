/*
 * StudioModels.kt — pure Kotlin data models, JSON serialization, §3.8-safe
 * StudioDescriptor wire contract (`org.carryon.studio.v1`), SHA-256 helpers,
 * and presentation state for Carry-On Studio (Live Canvas).
 *
 * ZERO `dev.carryon.kit.*` JNI imports so JVM unit tests and Robolectric /
 * Roborazzi screenshot tests run cleanly without loading native libraries.
 *
 * Wire parity: matches the macOS `org.carryon.studio.v1` JSON schema and
 * feature-negotiation descriptor 1:1.
 *
 * Claim labels (§2): models make no transport claim. Local loopback handoffs
 * are labeled LOCAL; LAN transfers to non-loopback addresses are labeled
 * PHYSICAL; no platform is "supported" until §30 passes on real hardware.
 */
package com.carryon.app.studio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.round

/** Normalized canvas point in `[0.0, 1.0]`. */
data class CanvasPoint(
    val x: Double,
    val y: Double,
)

/** Drawing tool kind carried over the wire (`"pen"` | `"marker"` | `"eraser"`). */
enum class StudioToolKind(val wireValue: String, val label: String) {
    PEN("pen", "Pen"),
    MARKER("marker", "Marker"),
    ERASER("eraser", "Eraser");

    companion object {
        fun fromWire(raw: String?): StudioToolKind = when (raw?.lowercase()) {
            "marker" -> MARKER
            "eraser" -> ERASER
            else -> PEN
        }
    }
}

/** Curated Apple HIG color swatch. */
data class StudioSwatch(
    val hex: String,
    val name: String,
)

/** Brush weight preset (normalized to artboard width). */
data class StudioBrushWeight(
    val width: Double,
    val label: String,
)

object StudioPalette {
    val SWATCHES: List<StudioSwatch> = listOf(
        StudioSwatch("#1C1C1E", "Ink"),
        StudioSwatch("#007AFF", "Blue"),
        StudioSwatch("#FF3B30", "Coral Red"),
        StudioSwatch("#34C759", "Emerald"),
        StudioSwatch("#FF9500", "Tangerine"),
        StudioSwatch("#5856D6", "Indigo"),
    )

    val WEIGHTS: List<StudioBrushWeight> = listOf(
        StudioBrushWeight(0.004, "Fine"),
        StudioBrushWeight(0.009, "Medium"),
        StudioBrushWeight(0.018, "Bold"),
    )

    const val DEFAULT_COLOR = "#007AFF"
    const val DEFAULT_WIDTH = 0.009
    const val DEFAULT_BG = "#FFFFFF"
}

/** Active tool state carried inside [CanvasDocument]. */
data class StudioTool(
    val color: String = StudioPalette.DEFAULT_COLOR,
    val width: Double = StudioPalette.DEFAULT_WIDTH,
    val kind: StudioToolKind = StudioToolKind.PEN,
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("color", color)
        put("width", StudioValidation.round4Unclamped(width.coerceIn(0.001, 0.1)))
        put("kind", kind.wireValue)
    }

    companion object {
        fun fromJsonObject(o: JSONObject?): StudioTool {
            if (o == null) return StudioTool()
            val color = o.optString("color", StudioPalette.DEFAULT_COLOR)
                .takeIf { StudioValidation.isValidHexColor(it) }
                ?: StudioPalette.DEFAULT_COLOR
            val rawW = o.optDouble("width", StudioPalette.DEFAULT_WIDTH)
            val width = if (rawW.isFinite()) rawW.coerceIn(0.001, 0.1) else StudioPalette.DEFAULT_WIDTH
            val kind = StudioToolKind.fromWire(o.optString("kind", "pen"))
            return StudioTool(color = color, width = width, kind = kind)
        }
    }
}

/** One stroke on the Studio artboard. */
data class CanvasStroke(
    val id: String,
    val color: String,
    val width: Double,
    val kind: StudioToolKind,
    val points: List<CanvasPoint>,
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("id", id)
        put("color", color)
        put("width", StudioValidation.round4Unclamped(width.coerceIn(0.001, 0.1)))
        put("kind", kind.wireValue)
        put("points", JSONArray().apply {
            for (pt in points) {
                put(JSONArray().apply {
                    put(StudioValidation.round4(pt.x))
                    put(StudioValidation.round4(pt.y))
                })
            }
        })
    }

    companion object {
        fun fromJsonObject(o: JSONObject, fallbackIndex: Int): CanvasStroke? {
            val id = o.optString("id", "s-$fallbackIndex").ifBlank { "s-$fallbackIndex" }
            val color = o.optString("color", StudioPalette.DEFAULT_COLOR)
                .takeIf { StudioValidation.isValidHexColor(it) }
                ?: StudioPalette.DEFAULT_COLOR
            val rawW = o.optDouble("width", StudioPalette.DEFAULT_WIDTH)
            val width = if (rawW.isFinite()) rawW.coerceIn(0.001, 0.1) else StudioPalette.DEFAULT_WIDTH
            val kind = StudioToolKind.fromWire(o.optString("kind", "pen"))
            val ptsArr = o.optJSONArray("points") ?: return null
            val pts = ArrayList<CanvasPoint>(ptsArr.length())
            for (i in 0 until ptsArr.length()) {
                val pair = ptsArr.optJSONArray(i) ?: continue
                if (pair.length() < 2) continue
                val rx = pair.optDouble(0, Double.NaN)
                val ry = pair.optDouble(1, Double.NaN)
                if (!rx.isFinite() || !ry.isFinite()) continue
                pts.add(CanvasPoint(x = rx.coerceIn(0.0, 1.0), y = ry.coerceIn(0.0, 1.0)))
            }
            if (pts.isEmpty()) return null
            return CanvasStroke(id = id, color = color, width = width, kind = kind, points = pts)
        }
    }
}

/**
 * The canonical Carry-On Studio canvas document (`org.carryon.studio.v1`).
 * Serialized to UTF-8 JSON and carried verbatim as `editor.document.v1` and
 * `editor.unsaved_edits.v1` inside `org.carryon.editor`.
 */
data class CanvasDocument(
    val v: Int = 1,
    val id: String = "studio-canvas-1",
    val title: String = "Carry-On Studio",
    val note: String = "",
    val bg: String = StudioPalette.DEFAULT_BG,
    val tool: StudioTool = StudioTool(),
    val strokes: List<CanvasStroke> = emptyList(),
    val revision: Long = 1L,
    val lastEditor: String = "Android",
) {
    fun toJson(): String = JSONObject().apply {
        put("v", v)
        put("id", id)
        put("title", title)
        put("note", note)
        put("bg", bg)
        put("tool", tool.toJsonObject())
        put("strokes", JSONArray().apply {
            for (s in strokes) {
                if (s.points.isNotEmpty()) put(s.toJsonObject())
            }
        })
        put("revision", revision)
        put("last_editor", lastEditor)
    }.toString()

    companion object {
        const val SCHEMA_VERSION = 1

        /** Parse strictly from UTF-8 JSON; throws [IllegalArgumentException] on unsupported version. */
        fun fromJson(raw: String): CanvasDocument {
            val o = JSONObject(raw)
            val version = o.optInt("v", -1)
            require(version == SCHEMA_VERSION) { "unsupported studio document version: $version" }
            val id = o.optString("id", "studio-canvas-1").ifBlank { "studio-canvas-1" }
            val title = o.optString("title", "Carry-On Studio").ifBlank { "Carry-On Studio" }
            val note = o.optString("note", "")
            val bg = o.optString("bg", StudioPalette.DEFAULT_BG)
                .takeIf { StudioValidation.isValidHexColor(it) }
                ?: StudioPalette.DEFAULT_BG
            val tool = StudioTool.fromJsonObject(o.optJSONObject("tool"))
            val strokesArr = o.optJSONArray("strokes")
            val strokes = if (strokesArr != null) {
                buildList {
                    for (i in 0 until strokesArr.length()) {
                        val so = strokesArr.optJSONObject(i) ?: continue
                        CanvasStroke.fromJsonObject(so, i + 1)?.let(::add)
                    }
                }
            } else {
                emptyList()
            }
            val rev = o.optLong("revision", 1L).coerceAtLeast(0L)
            val lastEditor = o.optString("last_editor", "Unknown").ifBlank { "Unknown" }
            return CanvasDocument(
                v = version,
                id = id,
                title = title,
                note = note,
                bg = bg,
                tool = tool,
                strokes = strokes,
                revision = rev,
                lastEditor = lastEditor,
            )
        }
    }
}

/**
 * Pure validation, sanitization, rounding, and digest helpers for Studio.
 * No JNI dependencies.
 */
object StudioValidation {
    const val MAX_FIELD_LEN = 64

    /** SHA-256 of bytes, 64 lowercase hex characters (matches engine CORE-004). */
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Strict 64-lowercase-hex SHA-256 digest / certificate pin validation. */
    fun isValidSha256Hex(s: String): Boolean =
        s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' }

    /** Strip `=` and ASCII control characters, trim, cap at 64 chars. */
    fun sanitizeField(raw: String, fallback: String): String {
        val cleaned = buildString {
            for (c in raw) {
                if (c != '=' && c.code >= 0x20 && c.code != 0x7F) {
                    append(c)
                }
            }
        }.trim().take(MAX_FIELD_LEN)
        return cleaned.ifEmpty { fallback }
    }

    /** Evidence class derived from target address (§2 claim law). */
    fun evidenceClass(dialing: String): String {
        val trimmed = dialing.trim()
        val host = if (trimmed.startsWith("[")) {
            trimmed.substringAfter('[').substringBefore(']')
        } else {
            trimmed.substringBeforeLast(':')
        }
        return if (host == "127.0.0.1" || host.equals("localhost", ignoreCase = true) || host == "::1") {
            "local"
        } else {
            "physical"
        }
    }

    /** Clamp normalized coordinate to `[0.0, 1.0]` and round to 4 decimal places. */
    fun round4(value: Double): Double {
        val clamped = if (value.isFinite()) value.coerceIn(0.0, 1.0) else 0.0
        val rounded = round(clamped * 10_000.0) / 10_000.0
        return if (rounded == 0.0) 0.0 else rounded // avoid -0.0
    }

    /** Round a finite number to 4 decimal places without `[0, 1]` clamping. */
    fun round4Unclamped(value: Double): Double {
        if (!value.isFinite()) return 0.0
        val rounded = round(value * 10_000.0) / 10_000.0
        return if (rounded == 0.0) 0.0 else rounded
    }

    /** Extract a clean host label from `host:port` or `[ipv6]:port`. */
    fun extractHostLabel(addr: String): String {
        val trimmed = addr.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("[")) {
            trimmed.substringAfter('[').substringBefore(']')
        } else {
            val lastColon = trimmed.lastIndexOf(':')
            if (lastColon > 0) trimmed.substring(0, lastColon) else trimmed
        }
    }

    /** True iff [raw] is a valid `host:port` or `[ipv6]:port` dial target with port in `1..65535`. */
    fun isValidDialAddress(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        val host: String
        val portText: String
        if (trimmed.startsWith("[")) {
            val close = trimmed.indexOf("]:")
            if (close <= 1) return false
            host = trimmed.substring(1, close)
            portText = trimmed.substring(close + 2)
        } else {
            val colon = trimmed.lastIndexOf(':')
            if (colon <= 0 || colon >= trimmed.lastIndex) return false
            host = trimmed.substring(0, colon)
            portText = trimmed.substring(colon + 1)
            // Unbracketed IPv6 has multiple colons and is not valid for Rust ToSocketAddrs.
            if (host.contains(':')) return false
        }
        if (host.isEmpty()) return false
        if (portText.length > 5 || portText.startsWith("0")) return false
        val port = portText.toIntOrNull() ?: return false
        return port in 1..65535
    }

    /**
     * True iff [raw] is a valid non-loopback, non-wildcard, non-link-local `host:port`
     * suitable for advertising as `reply_addr` in `org.carryon.studio.v1`.
     */
    fun isRoutableReplyAddr(raw: String): Boolean {
        if (!isValidDialAddress(raw)) return false
        val host = extractHostLabel(raw).lowercase()
        if (host.isEmpty()) return false
        if (host == "127.0.0.1" || host == "localhost" || host == "::1") return false
        if (host == "0.0.0.0" || host == "::") return false
        if (host.startsWith("fe80:")) return false
        return true
    }

    /** Validate `#RRGGBB` or `#AARRGGBB` hex colors. */
    fun isValidHexColor(s: String): Boolean {
        if (!s.startsWith("#")) return false
        val hex = s.substring(1)
        if (hex.length != 6 && hex.length != 8) return false
        return hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }
}

/**
 * The §3.8-safe Studio feature-negotiation descriptor exchanged over
 * `clientNegotiate` / `serverNegotiate`. Data only — never executable paths,
 * class names, or shell strings. Unknown keys are ignored; malformed or missing
 * required fields fail closed (`null`).
 */
data class StudioDescriptor(
    val session: String,
    val cut: Long,
    val docHash: String,
    val docId: String,
    val from: String,
    val rev: Long,
    val evid: String,
    val replyAddr: String? = null,
) {
    /** Encode as the exact `org.carryon.studio.v1` feature array. */
    fun features(): List<String> = buildList {
        add(MARKER)
        add("session=${StudioValidation.sanitizeField(session, "")}")
        add("cut=$cut")
        add("doc_hash=${docHash.lowercase()}")
        add("doc_id=${StudioValidation.sanitizeField(docId, "studio-canvas-1")}")
        add("from=${StudioValidation.sanitizeField(from, "Carry-On")}")
        add("rev=$rev")
        add("evid=$evid")
        val cleanReply = replyAddr?.let { StudioValidation.sanitizeField(it, "") }
        if (!cleanReply.isNullOrEmpty() && StudioValidation.isValidDialAddress(cleanReply)) {
            add("reply_addr=$cleanReply")
        }
    }

    companion object {
        const val MARKER = "org.carryon.studio.v1"

        /**
         * Parse from the negotiated features list. Fails closed (`null`) on
         * missing marker, duplicate known keys, missing fields, non-64-hex
         * `doc_hash`, negative `cut`/`rev`, or invalid `evid`.
         *
         * Optional `reply_addr=<host:port>` is backward-compatible: omitted by
         * older senders (`null`), ignored by older receivers.
         */
        fun parse(features: List<String>): StudioDescriptor? {
            if (MARKER !in features) return null
            var session: String? = null
            var cut: Long? = null
            var docHash: String? = null
            var docId: String? = null
            var from: String? = null
            var rev: Long? = null
            var evid: String? = null
            var seenReplyAddr = false
            var replyAddr: String? = null

            for (f in features) {
                val eq = f.indexOf('=')
                if (eq <= 0) continue
                val key = f.substring(0, eq)
                val value = f.substring(eq + 1)
                when (key) {
                    "session" -> {
                        if (session != null) return null
                        session = value.trim()
                    }
                    "cut" -> {
                        if (cut != null) return null
                        cut = value.toLongOrNull() ?: return null
                    }
                    "doc_hash" -> {
                        if (docHash != null) return null
                        docHash = value.trim()
                    }
                    "doc_id" -> {
                        if (docId != null) return null
                        docId = StudioValidation.sanitizeField(value, "")
                    }
                    "from" -> {
                        if (from != null) return null
                        from = StudioValidation.sanitizeField(value, "")
                    }
                    "rev" -> {
                        if (rev != null) return null
                        rev = value.toLongOrNull() ?: return null
                    }
                    "evid" -> {
                        if (evid != null) return null
                        evid = value.trim()
                    }
                    "reply_addr" -> {
                        if (seenReplyAddr) return null
                        seenReplyAddr = true
                        val clean = StudioValidation.sanitizeField(value, "")
                        replyAddr = clean.takeIf { StudioValidation.isValidDialAddress(it) }
                    }
                    else -> Unit // unknown keys ignored, never interpreted (§3.8)
                }
            }

            val s = session?.takeIf { it.isNotBlank() } ?: return null
            val c = cut?.takeIf { it >= 0L } ?: return null
            val h = docHash?.takeIf { StudioValidation.isValidSha256Hex(it) } ?: return null
            val dId = docId?.takeIf { it.isNotBlank() } ?: return null
            val fr = from?.takeIf { it.isNotBlank() } ?: return null
            val r = rev?.takeIf { it >= 0L } ?: return null
            val e = evid?.takeIf { it == "physical" || it == "local" } ?: return null
            return StudioDescriptor(
                session = s,
                cut = c,
                docHash = h,
                docId = dId,
                from = fr,
                rev = r,
                evid = e,
                replyAddr = replyAddr,
            )
        }
    }
}

/* ---- UI / presentation models (stateless, zero JNI) ----------------------- */

/** L4 single-writer authority state of the current Studio canvas (§21.2). */
sealed class StudioAuthority {
    data object ActiveWriter : StudioAuthority()
    data class ReadOnly(val heldBy: String, val epoch: Long? = null) : StudioAuthority()
}

enum class StudioTransferPhase { IDLE, SENDING, RECEIVING }

/** One discovered or selectable Studio peer. */
data class StudioPeerOption(
    val id: String,
    val name: String,
    val address: String,
    val deviceClass: String,
    val isTrusted: Boolean,
)

/** One trusted (paired) device surfaced to the Studio peer picker (pure Kotlin, zero JNI). */
data class StudioTrustedPeer(
    val name: String,
    val shortPin: String,
    val knownAddr: String? = null,
)

/**
 * Pure peer-selection logic for Studio (JVM unit-testable, zero JNI).
 * Priority: remembered address -> remembered name -> paired-device name match ->
 * desktop/laptop class -> first discovered peer.
 */
object StudioPeerSelection {
    fun pickPreferredPeer(
        nearbyPeers: List<StudioPeerOption>,
        trustedNames: Collection<String> = emptyList(),
        lastPeerAddr: String = "",
        lastPeerName: String = "",
    ): StudioPeerOption? {
        if (nearbyPeers.isEmpty()) return null
        val cleanLastAddr = lastPeerAddr.trim()
        if (cleanLastAddr.isNotEmpty()) {
            nearbyPeers.firstOrNull { it.address == cleanLastAddr }?.let { return it }
        }
        val cleanLastName = lastPeerName.trim()
        if (cleanLastName.isNotEmpty()) {
            nearbyPeers.firstOrNull { it.name.equals(cleanLastName, ignoreCase = true) }?.let { return it }
        }
        val lowerTrusted = trustedNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (lowerTrusted.isNotEmpty()) {
            nearbyPeers.firstOrNull { peer ->
                val pn = peer.name.lowercase()
                lowerTrusted.any { tn -> pn.contains(tn) || tn.contains(pn) }
            }?.let { return it }
        }
        nearbyPeers.firstOrNull {
            it.deviceClass.equals("desktop", ignoreCase = true) ||
                it.deviceClass.equals("laptop", ignoreCase = true)
        }?.let { return it }
        return nearbyPeers.first()
    }
}

/** Measured receipt from the most recent completed Studio handoff. */
data class StudioTransferReceipt(
    val direction: String,       // "sent" | "received" | "local_loopback"
    val peerName: String,
    val evidenceClass: String,   // "physical" | "local"
    val elapsedMs: Long,
    val bytesSent: Long,
    val bytesRecv: Long,
    val docHash: String,
    val sha256Verified: Boolean,
    val evidenceVerified: Boolean,
    val sessionId: String,
    val cutNumber: Long,
    val authorityEpoch: Long?,
    val mayMutateAfter: Boolean,
    val timestampMs: Long = 0L,
) {
    /** Honest §2 disclosure line — never conflates LOCAL with PHYSICAL. */
    fun disclosure(): String = if (evidenceClass == "physical") {
        "PHYSICAL cross-device handoff over LAN TLS 1.3 (two machines; NOT a supported platform per §30)."
    } else {
        "LOCAL loopback handoff on ONE device (127.0.0.1 TLS 1.3; NOT physical cross-device evidence per §2/§30)."
    }

    /** Compact Cupertino toast copy. */
    fun toastLabel(): String {
        val badge = if (sha256Verified) "SHA-256 ✓" else "Unverified"
        return when (direction) {
            "received" -> "Continued from $peerName · ${elapsedMs} ms · $badge"
            "local_loopback" -> "Local Hand-Off (LOCAL) · ${elapsedMs} ms · $badge"
            else -> "Continued on $peerName · ${elapsedMs} ms · L4 Read-Only"
        }
    }
}

/** Complete stateless UI snapshot rendered by `StudioContent`. */
data class StudioUiState(
    val document: CanvasDocument = CanvasDocument(),
    val authority: StudioAuthority = StudioAuthority.ActiveWriter,
    val transferPhase: StudioTransferPhase = StudioTransferPhase.IDLE,
    val listenerReady: Boolean = false,
    val listenAddr: String = "",
    val ownShortPin: String = "",
    val ownFullPin: String = "",
    val ownDeviceName: String = "Android",
    val trustedPeerCount: Int = 0,
    val trustedPeers: List<StudioTrustedPeer> = emptyList(),
    val nearbyPeers: List<StudioPeerOption> = emptyList(),
    val selectedPeerId: String? = null,
    val lastPeerName: String = "",
    val lastPeerAddr: String = "",
    val isBrowsing: Boolean = false,
    val manualAddr: String = "",
    val manualPin: String = "",
    val lastReceipt: StudioTransferReceipt? = null,
    val showToast: Boolean = false,
    val error: String? = null,
    val statusLog: List<String> = emptyList(),
) {
    val isReadOnly: Boolean get() = authority is StudioAuthority.ReadOnly

    val selectedPeer: StudioPeerOption?
        get() = nearbyPeers.firstOrNull { it.id == selectedPeerId }
            ?: StudioPeerSelection.pickPreferredPeer(
                nearbyPeers = nearbyPeers,
                trustedNames = trustedPeers.map { it.name },
                lastPeerAddr = lastPeerAddr,
                lastPeerName = lastPeerName,
            )

    val effectiveTargetAddr: String?
        get() {
            val manual = manualAddr.trim()
            if (StudioValidation.isValidDialAddress(manual)) return manual
            val live = selectedPeer?.address?.trim()
            if (!live.isNullOrEmpty() && StudioValidation.isValidDialAddress(live)) return live
            val remembered = lastPeerAddr.trim()
            if (StudioValidation.isValidDialAddress(remembered)) return remembered
            return null
        }

    val effectiveTargetName: String
        get() {
            val manual = manualAddr.trim()
            if (StudioValidation.isValidDialAddress(manual)) {
                nearbyPeers.firstOrNull { it.address == manual }?.let { return it.name }
                if (lastPeerAddr.trim() == manual && lastPeerName.isNotBlank()) return lastPeerName
                if (trustedPeers.size == 1 && trustedPeers[0].name.isNotBlank()) return trustedPeers[0].name
                return StudioValidation.extractHostLabel(manual).ifEmpty { manual }
            }
            selectedPeer?.let { return it.name }
            val remembered = lastPeerAddr.trim()
            if (StudioValidation.isValidDialAddress(remembered)) {
                return lastPeerName.ifBlank {
                    StudioValidation.extractHostLabel(remembered).ifEmpty { "Mac" }
                }
            }
            return "Mac"
        }

    val canSend: Boolean
        get() = !isReadOnly && transferPhase == StudioTransferPhase.IDLE && effectiveTargetAddr != null

    val needsPairingPrompt: Boolean
        get() = trustedPeerCount == 0 && !StudioValidation.isValidSha256Hex(manualPin.trim().lowercase())
}

/**
 * Durable on-disk snapshot of Studio continuity state (`filesDir/studio_state.json`).
 * Pure Kotlin + `org.json` + `java.io.File` — zero JNI or Android deps.
 * Never holds secrets (EVD-006): only canvas strokes/notes, non-secret authority
 * indicator, and last peer display info.
 */
data class StudioPersistedState(
    val document: CanvasDocument = CanvasDocument(),
    val authority: StudioAuthority = StudioAuthority.ActiveWriter,
    val lastPeerName: String = "",
    val lastPeerAddr: String = "",
    val manualAddr: String = "",
    val manualPin: String = "",
) {
    fun toJson(): String = JSONObject().apply {
        put("v", SCHEMA_VERSION)
        put("document", JSONObject(document.toJson()))
        when (authority) {
            is StudioAuthority.ActiveWriter -> put("authority", "active_writer")
            is StudioAuthority.ReadOnly -> {
                put("authority", "read_only")
                put("authority_held_by", authority.heldBy)
                if (authority.epoch != null) put("authority_epoch", authority.epoch)
            }
        }
        put("last_peer_name", lastPeerName)
        put("last_peer_addr", lastPeerAddr)
        put("manual_addr", manualAddr)
        put("manual_pin", manualPin)
    }.toString()

    companion object {
        const val SCHEMA_VERSION = 1
        const val FILENAME = "studio_state.json"

        fun fromJson(raw: String): StudioPersistedState? = runCatching {
            val o = JSONObject(raw)
            if (o.optInt("v", -1) != SCHEMA_VERSION) return null
            val docObj = o.optJSONObject("document") ?: return null
            val doc = CanvasDocument.fromJson(docObj.toString())
            val auth = if (o.optString("authority", "active_writer") == "read_only") {
                val heldBy = o.optString("authority_held_by", "Mac").ifBlank { "Mac" }
                val epoch = if (o.has("authority_epoch")) o.optLong("authority_epoch") else null
                StudioAuthority.ReadOnly(heldBy = heldBy, epoch = epoch)
            } else {
                StudioAuthority.ActiveWriter
            }
            StudioPersistedState(
                document = doc,
                authority = auth,
                lastPeerName = o.optString("last_peer_name", ""),
                lastPeerAddr = o.optString("last_peer_addr", ""),
                manualAddr = o.optString("manual_addr", ""),
                manualPin = o.optString("manual_pin", ""),
            )
        }.getOrNull()

        /** Atomic temp-file + fsync + rename write to [file]. */
        fun saveTo(file: File, state: StudioPersistedState) {
            file.parentFile?.mkdirs()
            val bytes = state.toJson().toByteArray(Charsets.UTF_8)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                    fos.fd.sync()
                }
                if (!tmp.renameTo(file)) {
                    FileOutputStream(file).use { fos ->
                        fos.write(bytes)
                        fos.flush()
                        fos.fd.sync()
                    }
                    tmp.delete()
                }
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        }

        fun loadFrom(file: File): StudioPersistedState? {
            if (!file.exists()) return null
            return runCatching { fromJson(file.readText(Charsets.UTF_8)) }.getOrNull()
        }
    }
}
