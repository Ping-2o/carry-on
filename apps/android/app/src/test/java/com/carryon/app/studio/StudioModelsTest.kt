/*
 * StudioModelsTest.kt — pure JVM unit tests for Carry-On Studio's wire
 * contract (`org.carryon.studio.v1`): CanvasDocument JSON round-trip,
 * 4-decimal rounding + coordinate clamping, StudioDescriptor encode/parse
 * (including fail-closed malformed/duplicate cases and §3.8 unknown-key
 * tolerance), SHA-256 helper, and §2 evidence-class honesty.
 *
 * Pure JVM (zero JNI): proves model and contract logic, not any transport
 * or hardware claim.
 */
package com.carryon.app.studio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioModelsTest {

    @Test
    fun canvasDocument_jsonRoundTrip_matchesWireContract() {
        val doc = CanvasDocument(
            v = 1,
            id = "studio-canvas-1",
            title = "Carry-On Studio",
            note = "Pick up on MacBook",
            bg = "#FFFFFF",
            tool = StudioTool(color = "#007AFF", width = 0.009, kind = StudioToolKind.PEN),
            strokes = listOf(
                CanvasStroke(
                    id = "s-1",
                    color = "#007AFF",
                    width = 0.009,
                    kind = StudioToolKind.PEN,
                    points = listOf(
                        CanvasPoint(0.12344, 0.45676),
                        CanvasPoint(0.5, 0.75),
                    ),
                ),
                CanvasStroke(
                    id = "s-2",
                    color = "#FF3B30",
                    width = 0.018,
                    kind = StudioToolKind.MARKER,
                    points = listOf(CanvasPoint(0.99999, 0.00001)),
                ),
            ),
            revision = 4L,
            lastEditor = "Android",
        )

        val json = doc.toJson()
        val obj = JSONObject(json)
        assertEquals(1, obj.getInt("v"))
        assertEquals("studio-canvas-1", obj.getString("id"))
        assertEquals("Carry-On Studio", obj.getString("title"))
        assertEquals("Pick up on MacBook", obj.getString("note"))
        assertEquals("#FFFFFF", obj.getString("bg"))
        assertEquals(4L, obj.getLong("revision"))
        assertEquals("Android", obj.getString("last_editor"))

        val toolObj = obj.getJSONObject("tool")
        assertEquals("#007AFF", toolObj.getString("color"))
        assertEquals(0.009, toolObj.getDouble("width"), 1e-6)
        assertEquals("pen", toolObj.getString("kind"))

        // Verify 4-decimal rounding on encoded points.
        val pt0 = obj.getJSONArray("strokes").getJSONObject(0).getJSONArray("points").getJSONArray(0)
        assertEquals(0.1234, pt0.getDouble(0), 1e-6)
        assertEquals(0.4568, pt0.getDouble(1), 1e-6)

        val decoded = CanvasDocument.fromJson(json)
        assertEquals(1, decoded.v)
        assertEquals(doc.id, decoded.id)
        assertEquals(doc.title, decoded.title)
        assertEquals(doc.note, decoded.note)
        assertEquals(doc.bg, decoded.bg)
        assertEquals(doc.tool, decoded.tool)
        assertEquals(doc.revision, decoded.revision)
        assertEquals(doc.lastEditor, decoded.lastEditor)
        assertEquals(2, decoded.strokes.size)
        assertEquals(CanvasPoint(0.1234, 0.4568), decoded.strokes[0].points[0])
        assertEquals(StudioToolKind.MARKER, decoded.strokes[1].kind)
        assertEquals(CanvasPoint(1.0, 0.0), decoded.strokes[1].points[0])
    }

    @Test
    fun canvasDocument_decode_clampsOutOfRangeCoordinates() {
        val raw = """
            {
              "v": 1,
              "id": "c-clamp",
              "title": "Clamp Test",
              "note": "",
              "bg": "#FFFFFF",
              "tool": { "color": "#5856D6", "width": 0.5, "kind": "eraser" },
              "strokes": [
                {
                  "id": "s-1",
                  "color": "#34C759",
                  "width": 0.009,
                  "kind": "pen",
                  "points": [[-0.5, 1.4], [0.25, 0.75]]
                }
              ],
              "revision": 2,
              "last_editor": "MacBook"
            }
        """.trimIndent()

        val doc = CanvasDocument.fromJson(raw)
        assertEquals(StudioToolKind.ERASER, doc.tool.kind)
        assertEquals(0.1, doc.tool.width, 1e-6)
        assertEquals(1, doc.strokes.size)
        assertEquals(CanvasPoint(0.0, 1.0), doc.strokes[0].points[0])
        assertEquals(CanvasPoint(0.25, 0.75), doc.strokes[0].points[1])
    }

    @Test(expected = IllegalArgumentException::class)
    fun canvasDocument_decode_rejectsUnsupportedVersion() {
        CanvasDocument.fromJson("""{"v":99,"id":"bad"}""")
    }

    // ---- StudioDescriptor (§3.8 fail-closed) ----

    private val validHash = "0123456789abcdef".repeat(4)

    private fun sampleDescriptor() = StudioDescriptor(
        session = "11111111-2222-3333-4444-555555555555",
        cut = 3L,
        docHash = validHash,
        docId = "studio-canvas-1",
        from = "MacBook Pro",
        rev = 12L,
        evid = "physical",
    )

    @Test
    fun descriptor_roundTrip_andSanitization() {
        val d = sampleDescriptor()
        val features = d.features()
        assertEquals(StudioDescriptor.MARKER, features.first())
        assertEquals(d, StudioDescriptor.parse(features))

        // Unknown extra features are ignored, never interpreted (§3.8).
        assertEquals(d, StudioDescriptor.parse(features + "exec=/bin/sh" + "unknown=123"))

        // Field sanitization strips '=' and control chars and caps at 64.
        val noisy = StudioDescriptor(
            session = d.session,
            cut = 1L,
            docHash = validHash,
            docId = "id=with=eq\u0007\n" + "x".repeat(80),
            from = "Mac=Book\u0000Pro",
            rev = 5L,
            evid = "local",
        )
        val parsed = StudioDescriptor.parse(noisy.features())
        assertNotNull(parsed)
        assertFalse(parsed!!.docId.contains('='))
        assertTrue(parsed.docId.length <= StudioValidation.MAX_FIELD_LEN)
        assertEquals("MacBookPro", parsed.from)
        assertEquals("local", parsed.evid)
    }

    @Test
    fun descriptor_failsClosed_onMalformedOrMissingFields() {
        val d = sampleDescriptor()
        val f = d.features()

        // Missing marker
        assertNull(StudioDescriptor.parse(f.filterNot { it == StudioDescriptor.MARKER }))
        // Empty / marker only
        assertNull(StudioDescriptor.parse(emptyList()))
        assertNull(StudioDescriptor.parse(listOf(StudioDescriptor.MARKER)))
        // Missing required keys
        assertNull(StudioDescriptor.parse(f.filterNot { it.startsWith("session=") }))
        assertNull(StudioDescriptor.parse(f.filterNot { it.startsWith("cut=") }))
        assertNull(StudioDescriptor.parse(f.filterNot { it.startsWith("doc_hash=") }))
        assertNull(StudioDescriptor.parse(f.filterNot { it.startsWith("doc_id=") }))
        assertNull(StudioDescriptor.parse(f.filterNot { it.startsWith("from=") }))
        assertNull(StudioDescriptor.parse(f.filterNot { it.startsWith("rev=") }))
        assertNull(StudioDescriptor.parse(f.filterNot { it.startsWith("evid=") }))
        // Duplicate key fails closed
        assertNull(StudioDescriptor.parse(f + "rev=99"))
        // Malformed doc_hash (wrong length, uppercase, non-hex)
        assertNull(StudioDescriptor.parse(f.map { if (it.startsWith("doc_hash=")) "doc_hash=abc" else it }))
        assertNull(StudioDescriptor.parse(f.map { if (it.startsWith("doc_hash=")) "doc_hash=${validHash.uppercase()}" else it }))
        assertNull(StudioDescriptor.parse(f.map { if (it.startsWith("doc_hash=")) "doc_hash=${"g".repeat(64)}" else it }))
        // Negative cut or rev
        assertNull(StudioDescriptor.parse(f.map { if (it.startsWith("cut=")) "cut=-1" else it }))
        assertNull(StudioDescriptor.parse(f.map { if (it.startsWith("rev=")) "rev=-5" else it }))
        // Invalid evid
        assertNull(StudioDescriptor.parse(f.map { if (it.startsWith("evid=")) "evid=cloud" else it }))
    }

    // ---- SHA-256 + evidence class honesty (§2) ----

    @Test
    fun sha256Hex_matchesStandardVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            StudioValidation.sha256Hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            StudioValidation.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun evidenceClass_andDisclosure_areHonest() {
        assertEquals("local", StudioValidation.evidenceClass("127.0.0.1:48961"))
        assertEquals("local", StudioValidation.evidenceClass("localhost:48961"))
        assertEquals("physical", StudioValidation.evidenceClass("192.168.1.25:48961"))

        val localReceipt = StudioTransferReceipt(
            direction = "local_loopback",
            peerName = "This Device",
            evidenceClass = "local",
            elapsedMs = 42L,
            bytesSent = 1024L,
            bytesRecv = 1024L,
            docHash = validHash,
            sha256Verified = true,
            evidenceVerified = true,
            sessionId = "s-1",
            cutNumber = 1L,
            authorityEpoch = 2L,
            mayMutateAfter = true,
        )
        assertTrue(localReceipt.disclosure().contains("LOCAL"))
        assertTrue(localReceipt.disclosure().contains("NOT physical"))

        val physicalReceipt = localReceipt.copy(
            direction = "received",
            peerName = "MacBook Pro",
            evidenceClass = "physical",
        )
        assertTrue(physicalReceipt.disclosure().contains("PHYSICAL"))
        assertTrue(physicalReceipt.disclosure().contains("NOT a supported platform"))
    }

    @Test
    fun persistedState_jsonAndAtomicFileRoundTrip() {
        val original = StudioPersistedState(
            document = CanvasDocument(
                v = 1,
                id = "studio-canvas-7",
                title = "Kitchen Remodel",
                note = "Check counter overhang",
                bg = "#FFFFFF",
                tool = StudioTool(color = "#FF4F17", width = 0.018, kind = StudioToolKind.MARKER),
                strokes = listOf(
                    CanvasStroke(
                        id = "s-4",
                        color = "#FF4F17",
                        width = 0.018,
                        kind = StudioToolKind.MARKER,
                        points = listOf(CanvasPoint(0.2, 0.3), CanvasPoint(0.8, 0.7)),
                    ),
                ),
                revision = 9L,
                lastEditor = "Pixel 9",
            ),
            authority = StudioAuthority.ReadOnly(heldBy = "MacBook Pro", epoch = 3L),
            lastPeerName = "MacBook Pro",
            lastPeerAddr = "192.168.1.20:48961",
            manualAddr = "",
            manualPin = "",
        )

        val tmpFile = java.io.File.createTempFile("studio-state-test", ".json")
        try {
            StudioPersistedState.saveTo(tmpFile, original)
            val loaded = StudioPersistedState.loadFrom(tmpFile)
            assertEquals(original, loaded)
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun extractHostLabel_handlesIpv4AndBracketedIpv6() {
        assertEquals("192.168.1.20", StudioValidation.extractHostLabel("192.168.1.20:48961"))
        assertEquals("2001:db8::1", StudioValidation.extractHostLabel("[2001:db8::1]:48961"))
    }

    // ---- reply_addr backward-compatible continuity ----

    @Test
    fun descriptor_replyAddr_roundTripsAndIsBackwardCompatible() {
        val withReply = sampleDescriptor().copy(replyAddr = "192.168.1.20:54321")
        val features = withReply.features()
        assertTrue(features.contains("reply_addr=192.168.1.20:54321"))
        val parsed = StudioDescriptor.parse(features)
        assertEquals(withReply, parsed)
        assertEquals("192.168.1.20:54321", parsed?.replyAddr)

        // Older sender omitting reply_addr still parses with null replyAddr.
        val withoutReply = sampleDescriptor()
        assertFalse(withoutReply.features().any { it.startsWith("reply_addr=") })
        assertNull(StudioDescriptor.parse(withoutReply.features())?.replyAddr)

        // Duplicate reply_addr fails closed.
        assertNull(StudioDescriptor.parse(features + "reply_addr=192.168.1.21:54321"))

        // Non-dialable reply_addr value is ignored (null) without rejecting the canvas.
        val badReplyFeatures = withoutReply.features() + "reply_addr=not-a-valid-addr"
        val parsedBadReply = StudioDescriptor.parse(badReplyFeatures)
        assertNotNull(parsedBadReply)
        assertNull(parsedBadReply?.replyAddr)
    }

    @Test
    fun validation_dialAndRoutableReplyAddr_checks() {
        assertTrue(StudioValidation.isValidDialAddress("192.168.1.20:54321"))
        assertTrue(StudioValidation.isValidDialAddress("127.0.0.1:54321"))
        assertTrue(StudioValidation.isValidDialAddress("[2001:db8::1]:54321"))
        assertFalse(StudioValidation.isValidDialAddress(""))
        assertFalse(StudioValidation.isValidDialAddress("192.168.1.20"))
        assertFalse(StudioValidation.isValidDialAddress("192.168.1.20:0"))
        assertFalse(StudioValidation.isValidDialAddress("192.168.1.20:70000"))
        assertFalse(StudioValidation.isValidDialAddress("fe80::1:54321"))

        assertTrue(StudioValidation.isRoutableReplyAddr("192.168.1.20:54321"))
        assertFalse(StudioValidation.isRoutableReplyAddr("127.0.0.1:54321"))
        assertFalse(StudioValidation.isRoutableReplyAddr("localhost:54321"))
        assertFalse(StudioValidation.isRoutableReplyAddr("0.0.0.0:54321"))
        assertFalse(StudioValidation.isRoutableReplyAddr("[::1]:54321"))
        assertFalse(StudioValidation.isRoutableReplyAddr("[fe80::1234]:54321"))
    }

    // ---- StudioUiState peer auto-selection, lastPeerAddr fallback, paired manual IP ----

    @Test
    fun uiState_autoSelectsDesktopOrPairedPeer_whenSelectionNullOrStale() {
        val phone = StudioPeerOption("p1", "Phone (1111)", "192.168.1.30:50001", "mobile", isTrusted = false)
        val mac = StudioPeerOption("m1", "Mac (2222)", "192.168.1.20:54321", "desktop", isTrusted = true)
        val state = StudioUiState(
            trustedPeerCount = 1,
            trustedPeers = listOf(StudioTrustedPeer(name = "MacBook Pro", shortPin = "abcdef123456…")),
            nearbyPeers = listOf(phone, mac),
            selectedPeerId = "stale-id",
        )
        assertEquals("m1", state.selectedPeer?.id)
        assertEquals("192.168.1.20:54321", state.effectiveTargetAddr)
        assertEquals("Mac (2222)", state.effectiveTargetName)
        assertTrue(state.canSend)
    }

    @Test
    fun uiState_fallsBackToLastPeerAddr_whenDiscoveryEmpty() {
        val state = StudioUiState(
            trustedPeerCount = 1,
            trustedPeers = listOf(StudioTrustedPeer(name = "MacBook Pro", shortPin = "abcdef123456…", knownAddr = "192.168.1.20:54321")),
            nearbyPeers = emptyList(),
            lastPeerName = "MacBook Pro",
            lastPeerAddr = "192.168.1.20:54321",
        )
        assertEquals("192.168.1.20:54321", state.effectiveTargetAddr)
        assertEquals("MacBook Pro", state.effectiveTargetName)
        assertTrue(state.canSend)
        assertFalse(state.needsPairingPrompt)
    }

    @Test
    fun uiState_pairedUserManualIp_worksWithoutManualPin() {
        val state = StudioUiState(
            trustedPeerCount = 1,
            trustedPeers = listOf(StudioTrustedPeer(name = "Pavel's MacBook", shortPin = "abcdef123456…")),
            nearbyPeers = emptyList(),
            manualAddr = "192.168.1.20:54321",
            manualPin = "",
        )
        assertEquals("192.168.1.20:54321", state.effectiveTargetAddr)
        assertEquals("Pavel's MacBook", state.effectiveTargetName)
        assertTrue(state.canSend)
        assertFalse(state.needsPairingPrompt)
    }
}
