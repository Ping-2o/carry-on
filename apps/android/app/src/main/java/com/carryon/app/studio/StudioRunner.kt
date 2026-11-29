/*
 * StudioRunner.kt — real Carry-On engine state machine for Carry-On Studio
 * (Live Canvas), backed 100% by `dev.carryon.kit` (`org.carryon.editor`,
 * LAN TLS 1.3 with mutual certificate pinning, CORE-004 SHA-256 verification,
 * L4 single-writer authority transfer `may_mutate`, and signed evidence).
 *
 * Wire contract: `org.carryon.studio.v1` (exact 1:1 parity with macOS).
 *
 * Lifetime & threading discipline:
 *  - Every blocking engine call runs on Dispatchers.IO.
 *  - Borrowed durable handles (`topology.durableIdentity()` and
 *    `topology.durableTrust()`) are NEVER closed here; only temporary
 *    manual-pin `Trust` stores and per-handoff `Core`/`Session` handles are
 *    closed in `finally` / `.use {}`.
 *  - The Studio `Listener` is bound once and reused; it is NEVER closed while
 *    a background thread is blocked inside `Session.accept` (avoiding UAF).
 *  - Wire counters (`wire.bytes()`) are sampled ONLY between completed wire
 *    operations (`Session` is not thread-safe).
 *
 * Claim labels (§2 law):
 *  - Loopback (`127.0.0.1`) runs are strictly labeled `LOCAL` (never physical).
 *  - LAN transfers to non-loopback addresses are labeled `PHYSICAL`.
 *  - No platform is claimed "supported" until §30 passes on real hardware.
 */
package com.carryon.app.studio

import android.os.Build
import android.util.Log
import com.carryon.app.discovery.NsdDiscovery
import com.carryon.app.handoff.HandoffFlow
import com.carryon.app.ui.SessionRow
import com.carryon.app.ui.TopologyStore
import dev.carryon.kit.Core
import dev.carryon.kit.CoreException
import dev.carryon.kit.Err
import dev.carryon.kit.Identity
import dev.carryon.kit.ImportOutcome
import dev.carryon.kit.Listener
import dev.carryon.kit.Session
import dev.carryon.kit.Trust
import dev.carryon.kit.TrustRecord
import dev.carryon.kit.importCut
import dev.carryon.kit.mirrorSessionId
import dev.carryon.kit.pairDevices
import dev.carryon.kit.requestAuthorityTransfer
import dev.carryon.kit.serveAuthorityTransfer
import dev.carryon.kit.serveCut
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class StudioRunner(
    private val scope: CoroutineScope,
    private val baseDir: File,
    private val topology: TopologyStore,
    private val discovery: NsdDiscovery,
    private val stateDir: File = baseDir,
) {
    private val _state = MutableStateFlow(StudioUiState())
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    private val lifecycleMutex = Mutex()
    private val transferMutex = Mutex()
    private val persistMutex = Mutex()

    // Bound once and reused across screen visits so we never close a Listener
    // while a worker thread is blocked inside Session.accept.
    private var listener: Listener? = null
    @Volatile private var listenerPort: Int = 0
    private val acceptLoopRunning = AtomicBoolean(false)
    private val trustRefreshPending = AtomicBoolean(false)
    private val observersStarted = AtomicBoolean(false)
    private val restoredOnce = AtomicBoolean(false)

    @Volatile private var lastPeerName: String = ""
    @Volatile private var lastPeerAddr: String = ""

    private val workSeq = AtomicLong(0)
    private val strokeSeq = AtomicInteger(1)
    private val canvasSeq = AtomicInteger(1)

    /* ---- durable Studio state continuity (filesDir/studio_state.json) ------ */

    private fun stateFile(): File = File(stateDir, StudioPersistedState.FILENAME)

    /**
     * Restore last canvas, tool, authority, and peer preference from `filesDir`
     * on cold start. Safe to call multiple times (runs once).
     */
    fun restorePersistedState() {
        if (!restoredOnce.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            val saved = StudioPersistedState.loadFrom(stateFile()) ?: return@launch
            if (lastPeerAddr.isBlank() && saved.lastPeerAddr.isNotBlank()) {
                lastPeerAddr = saved.lastPeerAddr
                lastPeerName = saved.lastPeerName
            }
            bumpStrokeSeqPast(saved.document.strokes)
            _state.update { st ->
                val mergedPeerAddr = st.lastPeerAddr.ifBlank { saved.lastPeerAddr }
                val mergedPeerName = st.lastPeerName.ifBlank { saved.lastPeerName }
                // Never overwrite edits if the user already drew or received a canvas.
                if (st.document.strokes.isNotEmpty() || st.lastReceipt != null) {
                    st.copy(
                        lastPeerAddr = mergedPeerAddr,
                        lastPeerName = mergedPeerName,
                    )
                } else {
                    st.copy(
                        document = saved.document,
                        authority = saved.authority,
                        lastPeerAddr = mergedPeerAddr,
                        lastPeerName = mergedPeerName,
                        manualAddr = saved.manualAddr,
                        manualPin = saved.manualPin,
                    )
                }
            }
            if (listener != null && hasReceiverTrust()) {
                maybeStartAcceptLoop()
            }
        }
    }

    private fun schedulePersist() {
        val snap = _state.value
        val selectedPeer = snap.selectedPeer
        val peerName = selectedPeer?.name ?: snap.lastPeerName.ifBlank { lastPeerName }
        val peerAddr = selectedPeer?.address ?: snap.lastPeerAddr.ifBlank { lastPeerAddr }
        val persisted = StudioPersistedState(
            document = snap.document,
            authority = snap.authority,
            lastPeerName = peerName,
            lastPeerAddr = peerAddr,
            manualAddr = snap.manualAddr,
            manualPin = snap.manualPin,
        )
        scope.launch(Dispatchers.IO) {
            persistMutex.withLock {
                runCatching { StudioPersistedState.saveTo(stateFile(), persisted) }
                    .onFailure { e -> Log.w(TAG, "persist studio state failed: ${e.message}") }
            }
        }
    }

    private fun bumpStrokeSeqPast(strokes: List<CanvasStroke>) {
        var maxNum = strokeSeq.get()
        for (s in strokes) {
            val n = s.id.removePrefix("s-").toIntOrNull()
            if (n != null && n >= maxNum) maxNum = n + 1
        }
        strokeSeq.updateAndGet { cur -> maxOf(cur, maxNum) }
    }

    /* ---- screen lifecycle -------------------------------------------------- */

    /**
     * Called when the Studio screen enters composition: ensures durable
     * identity/trust are loaded, binds the reusable TLS listener, advertises
     * over NSD, starts browsing for nearby Macs, and starts the auto-accept
     * loop once at least one trusted peer (or valid manual pin) exists.
     */
    fun onScreenActive() {
        restorePersistedState()
        startObserversIfNeeded()
        scope.launch {
            lifecycleMutex.withLock {
                try {
                    val card = topology.ensureLoaded()
                    val id = topology.durableIdentity()
                        ?: throw IllegalStateException("Durable identity not loaded (Keystore)")
                    val fullPin = withContext(Dispatchers.IO) { id.pinHex() }
                    val shortPin = fullPin.take(16) + "…"
                    val deviceName = card?.deviceName ?: defaultDeviceName()
                    val activeTrustRecords = topology.trust.value.filter { !it.revoked }
                    val trustedCount = activeTrustRecords.size

                    if (listener == null) {
                        val bound = withContext(Dispatchers.IO) { Listener.bind("0.0.0.0:0") }
                        listener = bound
                        val wireAddr = withContext(Dispatchers.IO) { bound.addr() }
                        listenerPort = wireAddr.substringAfterLast(':').toIntOrNull() ?: 0
                    }
                    val port = listenerPort
                    val host = withContext(Dispatchers.IO) { HandoffFlow.siteLocalIpv4() } ?: "0.0.0.0"
                    val listenAddr = if (port > 0) "$host:$port" else ""
                    if (listenAddr.isNotBlank()) {
                        topology.setListenerAddr(listenAddr)
                    }

                    if (port > 0) {
                        discovery.advertise(port = port, owner = DISCOVERY_OWNER)
                    }
                    discovery.startBrowse(owner = DISCOVERY_OWNER)

                    _state.update { st ->
                        val trustedList = buildTrustedPeers(
                            records = activeTrustRecords,
                            nearbyPeers = st.nearbyPeers,
                            rememberedAddr = st.lastPeerAddr.ifBlank { lastPeerAddr },
                            rememberedName = st.lastPeerName.ifBlank { lastPeerName },
                        )
                        st.copy(
                            listenerReady = port > 0,
                            listenAddr = listenAddr,
                            ownShortPin = shortPin,
                            ownFullPin = fullPin,
                            ownDeviceName = deviceName,
                            trustedPeerCount = trustedCount,
                            trustedPeers = trustedList,
                            document = if (st.document.lastEditor == "Android") {
                                st.document.copy(lastEditor = deviceName)
                            } else {
                                st.document
                            },
                        )
                    }
                    log("studio: listening on $listenAddr (pin $shortPin, trusted=$trustedCount)")
                    if (port > 0) {
                        maybeStartAcceptLoop()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("studio init error: ${e.message}")
                    _state.update { it.copy(error = "Studio listener error: ${e.message}") }
                }
            }
        }
    }

    /**
     * Called when leaving the Studio screen. Releases only Studio's NSD
     * advertising/browsing ownership; intentionally keeps the TLS [listener]
     * alive so an in-flight `Session.accept` never suffers a use-after-free.
     */
    fun onScreenInactive() {
        discovery.stopAdvertise(DISCOVERY_OWNER)
        discovery.stopBrowse(DISCOVERY_OWNER)
    }

    private fun startObserversIfNeeded() {
        if (!observersStarted.compareAndSet(false, true)) return
        scope.launch {
            var lastTrustSig: List<Pair<String, Boolean>>? = null
            topology.trust.collect { records ->
                val activeRecords = records.filter { !it.revoked }
                val activeCount = activeRecords.size
                val sig = records.map { it.pinHex to it.revoked }.sortedBy { it.first }
                val changed = lastTrustSig != null && lastTrustSig != sig
                lastTrustSig = sig

                val trustedNames = activeRecords.map { it.deviceName }
                _state.update { st ->
                    val trustedList = buildTrustedPeers(
                        records = activeRecords,
                        nearbyPeers = st.nearbyPeers,
                        rememberedAddr = st.lastPeerAddr.ifBlank { lastPeerAddr },
                        rememberedName = st.lastPeerName.ifBlank { lastPeerName },
                    )
                    val keptSelection = st.selectedPeerId?.takeIf { id -> st.nearbyPeers.any { it.id == id } }
                    val autoPicked = if (keptSelection == null) {
                        StudioPeerSelection.pickPreferredPeer(
                            nearbyPeers = st.nearbyPeers,
                            trustedNames = trustedNames,
                            lastPeerAddr = st.lastPeerAddr.ifBlank { lastPeerAddr },
                            lastPeerName = st.lastPeerName.ifBlank { lastPeerName },
                        )?.id
                    } else {
                        keptSelection
                    }
                    st.copy(
                        trustedPeerCount = activeCount,
                        trustedPeers = trustedList,
                        selectedPeerId = autoPicked,
                    )
                }
                if (listener != null) {
                    if (acceptLoopRunning.get()) {
                        if (changed) {
                            // Wake the blocked Session.accept so it immediately re-clones
                            // the updated TrustStore (newly paired or revoked peer).
                            refreshAcceptLoopTrust()
                        }
                    } else if (hasReceiverTrust()) {
                        maybeStartAcceptLoop()
                    }
                }
            }
        }
        scope.launch {
            discovery.state.collect { d ->
                val selfName = d.advertisedName
                val selfId = discovery.localInstanceId
                val selfListenAddr = _state.value.listenAddr
                val activeRecords = topology.trust.value.filter { !it.revoked }
                val trustedNames = activeRecords.map { it.deviceName }
                val trustedNamesLower = trustedNames.map { it.lowercase() }.toSet()
                val peers = d.peers
                    .filter { p ->
                        p.host.isNotBlank() &&
                            p.port > 0 &&
                            p.serviceName != selfName &&
                            p.instanceId != selfId &&
                            (selfListenAddr.isBlank() || p.dialAddress != selfListenAddr)
                    }
                    .map { p ->
                        val addr = p.dialAddress
                        val isTrusted = trustedNamesLower.isNotEmpty() &&
                            trustedNamesLower.any { tn ->
                                p.serviceName.lowercase().contains(tn) || tn.contains(p.serviceName.lowercase())
                            }
                        StudioPeerOption(
                            id = p.instanceId.ifBlank { addr },
                            name = formatPeerDisplayName(p.serviceName, p.deviceClass),
                            address = addr,
                            deviceClass = p.deviceClass,
                            isTrusted = isTrusted || activeRecords.isNotEmpty(),
                        )
                    }
                _state.update { st ->
                    val keptSelection = st.selectedPeerId?.takeIf { id -> peers.any { it.id == id } }
                    val rememberedAddr = st.lastPeerAddr.ifBlank { lastPeerAddr }
                    val rememberedName = st.lastPeerName.ifBlank { lastPeerName }
                    val preferred = if (keptSelection == null) {
                        StudioPeerSelection.pickPreferredPeer(
                            nearbyPeers = peers,
                            trustedNames = trustedNames,
                            lastPeerAddr = rememberedAddr,
                            lastPeerName = rememberedName,
                        )?.id
                    } else {
                        keptSelection
                    }
                    val trustedList = buildTrustedPeers(
                        records = activeRecords,
                        nearbyPeers = peers,
                        rememberedAddr = rememberedAddr,
                        rememberedName = rememberedName,
                    )
                    st.copy(
                        isBrowsing = d.browsing,
                        nearbyPeers = peers,
                        trustedPeers = trustedList,
                        selectedPeerId = preferred,
                    )
                }
            }
        }
    }

    /**
     * Nudge a blocked `Session.accept` on `0.0.0.0:<listenerPort>` so the accept
     * loop immediately re-enters `Session.accept` with a fresh `Trust` snapshot
     * whenever pairing or revocation changes. Never closes `listener` (zero UAF).
     */
    private fun refreshAcceptLoopTrust() {
        val port = listenerPort
        if (port <= 0 || !acceptLoopRunning.get()) return
        trustRefreshPending.set(true)
        scope.launch(Dispatchers.IO) {
            runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 500)
                }
            }
        }
    }

    /* ---- background auto-accept receiver loop ------------------------------ */

    private fun maybeStartAcceptLoop() {
        val lis = listener ?: return
        if (!hasReceiverTrust()) return
        if (!acceptLoopRunning.compareAndSet(false, true)) return

        scope.launch(Dispatchers.IO) {
            try {
                log("receiver: auto-accept loop armed (TLS 1.3 mutual pin)")
                while (true) {
                    val id = topology.durableIdentity()
                    if (id == null) {
                        delay(500)
                        continue
                    }
                    val activeTrust = resolveAcceptTrust() ?: break
                    var wire: Session? = null
                    try {
                        wire = Session.accept(lis, id, activeTrust)
                        handleIncomingSession(wire)
                    } catch (e: CancellationException) {
                        runCatching { wire?.close() }
                        throw e
                    } catch (e: CoreException) {
                        runCatching { wire?.close() }
                        if (trustRefreshPending.getAndSet(false)) {
                            log("receiver: refreshed TLS trust snapshot")
                            continue
                        }
                        val msg = "incoming rejected: ${e.message}"
                        log(msg)
                        _state.update {
                            it.copy(
                                transferPhase = StudioTransferPhase.IDLE,
                                error = if (it.transferPhase == StudioTransferPhase.RECEIVING) msg else it.error,
                            )
                        }
                        delay(250)
                    } catch (e: Exception) {
                        runCatching { wire?.close() }
                        if (trustRefreshPending.getAndSet(false)) {
                            log("receiver: refreshed TLS trust snapshot")
                            continue
                        }
                        val msg = "incoming error: ${e.message}"
                        log(msg)
                        _state.update {
                            it.copy(
                                transferPhase = StudioTransferPhase.IDLE,
                                error = if (it.transferPhase == StudioTransferPhase.RECEIVING) msg else it.error,
                            )
                        }
                        delay(250)
                    } finally {
                        // Always close this per-accept isolated Trust snapshot.
                        runCatching { activeTrust.close() }
                    }
                }
            } finally {
                acceptLoopRunning.set(false)
                // Handle race where trust arrived just as the loop exited.
                if (listener != null && hasReceiverTrust()) {
                    maybeStartAcceptLoop()
                }
            }
        }
    }

    private fun hasReceiverTrust(): Boolean {
        val pin = _state.value.manualPin.trim().lowercase()
        if (StudioValidation.isValidSha256Hex(pin)) return true
        return topology.trust.value.any { !it.revoked }
    }

    /**
     * Build a fresh isolated [Trust] snapshot for one `Session.accept` call
     * (never aliases `TopologyStore`'s native handle). Caller MUST close it.
     * Returns `null` if zero active non-revoked peers exist.
     */
    private suspend fun resolveAcceptTrust(): Trust? {
        val trustJson = topology.trustJsonSnapshot()
        val store = runCatching { Trust.fromJson(trustJson) }.getOrNull() ?: return null
        val pin = _state.value.manualPin.trim().lowercase()
        if (StudioValidation.isValidSha256Hex(pin)) {
            val isRevoked = runCatching {
                store.records().firstOrNull { it.pinHex == pin }?.revoked == true
            }.getOrDefault(false)
            if (!isRevoked) {
                runCatching { store.pair("manual-peer", pin, utcNow()) }
            }
        }
        val activeCount = runCatching { store.records().count { !it.revoked } }.getOrDefault(0)
        if (activeCount <= 0) {
            runCatching { store.close() }
            return null
        }
        return store
    }

    /**
     * Exact receiver pipeline (`org.carryon.studio.v1`) on one accepted TLS 1.3
     * `Session` — 1:1 parity with macOS. Closes `wire` before returning.
     */
    private fun handleIncomingSession(wire: Session) {
        val started = System.nanoTime()
        val negJson = wire.serverNegotiate("[]")
        val features = HandoffFlow.jsonList(negJson)
        val d = StudioDescriptor.parse(features)
        if (d == null) {
            log("receiver: ignored non-studio session features=$features")
            runCatching { wire.close() }
            return
        }

        _state.update { it.copy(transferPhase = StudioTransferPhase.RECEIVING, error = null) }
        log("receiver: accepted ${d.docId} rev=${d.rev} from ${d.from} (${d.evid.uppercase()})")

        val workDir = File(baseDir, "studio/recv-${stamp()}-${workSeq.incrementAndGet()}").apply { mkdirs() }
        Core.open(workDir.resolve("core").absolutePath).use { core ->
            val outcome = core.importCut(wire, d.session, d.cut)
            val mirrorCut = when (outcome) {
                is ImportOutcome.Completed -> outcome.mirrorCut
                else -> {
                    runCatching { wire.close() }
                    throw CoreException(Err.E_TRANSFER_BASE + 5, "import did not complete: $outcome")
                }
            }

            // CORE-004 fail-closed SHA-256 verification before trusting bytes.
            val rawBytes = core.readObjectBytes(d.docHash)
            val measuredHash = StudioValidation.sha256Hex(rawBytes)
            if (measuredHash != d.docHash) {
                runCatching { wire.close() }
                throw CoreException(
                    Err.E_OBJECT_BASE + 5,
                    "CORE-004 SHA-256 mismatch: declared=${d.docHash.take(12)}… measured=${measuredHash.take(12)}…",
                )
            }

            val rawJson = rawBytes.toString(Charsets.UTF_8)
            val receivedDoc = CanvasDocument.fromJson(rawJson)

            // Register org.carryon.editor with the EXACT rawJson for both
            // document and unsaved so auth_hash matches the sender byte-for-byte.
            val adapterParams = JSONObject().apply {
                put("session", d.docId)
                put("document", rawJson)
                put("unsaved", rawJson)
                put("cursor", d.rev)
                put("active_tab", receivedDoc.tool.color)
            }.toString()
            core.registerAdapter(EDITOR_ADAPTER_ID, adapterParams)

            val mirrorSid = mirrorSessionId(d.session)
            core.executeActionAs(
                cutRefJson(mirrorSid, mirrorCut),
                """{"class":"session.restore","params":{}}""",
                EDITOR_ADAPTER_ID,
            )

            // L4 authority transfer (§21.2): mirror starts read-only, becomes writer.
            if (core.mayMutate(mirrorSid)) {
                runCatching { wire.close() }
                throw CoreException(Err.E_AUTH_BASE + 2, "mirror session must not start authoritative")
            }
            val receiptJson = core.requestAuthorityTransfer(wire, mirrorSid, EDITOR_ADAPTER_ID)
            val newEpoch = parseEpoch(receiptJson)
            if (!core.mayMutate(mirrorSid)) {
                runCatching { wire.close() }
                throw CoreException(Err.E_AUTH_BASE, "destination did not gain L4 authority (§21.2)")
            }

            // Sample wire counters strictly between completed wire ops, then close wire.
            val (sent, recv) = wire.bytes()
            wire.close()

            val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
            val extra = JSONObject().apply {
                put("role", "destination")
                put("level", "L4-studio-canvas")
                put("protocol", StudioDescriptor.MARKER)
                put("evidence_class", d.evid)
                put("doc_id", d.docId)
                put("doc_hash", d.docHash)
                put("sha256_verified", true)
                put("revision", d.rev)
                put("from_device", d.from)
                put("bytes_transferred_sent", sent)
                put("bytes_transferred_recv", recv)
                put("elapsed_ms", elapsedMs)
                put("may_mutate_after", true)
                if (newEpoch != null) put("authority_epoch", newEpoch)
            }
            val bundle = core.exportEvidenceWith(mirrorSid, extra.toString())
            val bundleFile = File(workDir, "evidence.json").apply { writeText(bundle) }
            val report = core.verifyEvidence(bundleFile.absolutePath)
            val verifyOk = JSONObject(report).optBoolean("ok", false)

            val receipt = StudioTransferReceipt(
                direction = "received",
                peerName = d.from,
                evidenceClass = d.evid,
                elapsedMs = elapsedMs,
                bytesSent = sent,
                bytesRecv = recv,
                docHash = d.docHash,
                sha256Verified = true,
                evidenceVerified = verifyOk,
                sessionId = mirrorSid,
                cutNumber = mirrorCut,
                authorityEpoch = newEpoch,
                mayMutateAfter = true,
                timestampMs = System.currentTimeMillis(),
            )

            bumpStrokeSeqPast(receivedDoc.strokes)
            val incomingReplyAddr = d.replyAddr?.takeIf { StudioValidation.isRoutableReplyAddr(it) }
            if (incomingReplyAddr != null) {
                lastPeerName = d.from
                lastPeerAddr = incomingReplyAddr
                log("receiver: remembered reply_addr=$incomingReplyAddr for ${d.from}")
            }
            val activeRecords = topology.trust.value.filter { !it.revoked }
            _state.update { st ->
                val nextPeerAddr = incomingReplyAddr ?: st.lastPeerAddr
                val nextPeerName = if (incomingReplyAddr != null) d.from else st.lastPeerName
                val matchedNearbyId = incomingReplyAddr?.let { addr ->
                    st.nearbyPeers.firstOrNull { it.address == addr }?.id
                }
                val clearStaleManual = incomingReplyAddr != null &&
                    st.manualAddr.isNotBlank() &&
                    StudioValidation.extractHostLabel(st.manualAddr) == StudioValidation.extractHostLabel(incomingReplyAddr)
                st.copy(
                    document = receivedDoc,
                    authority = StudioAuthority.ActiveWriter,
                    transferPhase = StudioTransferPhase.IDLE,
                    lastPeerName = nextPeerName,
                    lastPeerAddr = nextPeerAddr,
                    selectedPeerId = matchedNearbyId ?: st.selectedPeerId,
                    manualAddr = if (clearStaleManual) "" else st.manualAddr,
                    trustedPeers = buildTrustedPeers(
                        records = activeRecords,
                        nearbyPeers = st.nearbyPeers,
                        rememberedAddr = nextPeerAddr,
                        rememberedName = nextPeerName,
                    ),
                    lastReceipt = receipt,
                    showToast = true,
                    error = null,
                )
            }
            topology.recordSession(
                SessionRow(
                    sessionId = mirrorSid,
                    title = receivedDoc.title,
                    state = if (verifyOk) "ActionReady" else "Inconclusive",
                    authorityEpoch = newEpoch,
                    mayMutate = true,
                    cutNumber = mirrorCut,
                    role = "received from ${d.from}",
                ),
            )
            schedulePersist()
            log("receiver: continued from ${d.from} in ${elapsedMs}ms (${d.evid.uppercase()}, recv=$recv B, verify=$verifyOk)")
        }
    }

    /* ---- sender (TLS client, 1:1 parity with macOS) ------------------------ */

    /**
     * Continue the current canvas on [targetAddr] (`host:port`) via the real
     * Carry-On engine: snapshot -> seal cut -> TLS 1.3 connect -> negotiate
     * `org.carryon.studio.v1` -> `serveCut` -> `serveAuthorityTransfer` ->
     * verify `!mayMutate` -> export & verify evidence -> flip UI to Read-Only.
     */
    fun sendToPeer(targetAddr: String, peerName: String, manualPin: String = "") {
        scope.launch {
            transferMutex.withLock {
                val snapshot = _state.value
                if (snapshot.isReadOnly) {
                    _state.update { it.copy(error = "Canvas is Read-Only — editing authority is on another device") }
                    return@withLock
                }
                if (snapshot.transferPhase != StudioTransferPhase.IDLE) return@withLock

                val cleanAddr = targetAddr.trim()
                if (!StudioValidation.isValidDialAddress(cleanAddr)) {
                    _state.update { it.copy(error = "Select a nearby Mac or enter an IP:port address") }
                    return@withLock
                }

                val cleanPin = manualPin.trim().lowercase()
                if (cleanPin.isNotEmpty() && !StudioValidation.isValidSha256Hex(cleanPin)) {
                    _state.update { it.copy(error = "Manual pin must be 64 lowercase hex characters") }
                    return@withLock
                }

                _state.update { it.copy(transferPhase = StudioTransferPhase.SENDING, error = null) }
                val started = System.nanoTime()

                var senderTrust: Trust? = null
                try {
                    // Always ensure durable identity & trust are loaded before dialing.
                    val card = topology.ensureLoaded()
                    val id = topology.durableIdentity()
                        ?: throw IllegalStateException("Durable device identity is not ready")
                    val localName = card?.deviceName ?: snapshot.ownDeviceName

                    // Build a fresh isolated Trust handle on IO so we never alias
                    // TopologyStore's native handle while Session.accept is running.
                    val activeTrust: Trust = withContext(Dispatchers.IO) {
                        if (cleanPin.isEmpty()) {
                            val json = topology.trustJsonSnapshot()
                            val store = Trust.fromJson(json)
                            if (store.records().none { !it.revoked }) {
                                runCatching { store.close() }
                                throw IllegalStateException("Pair with $peerName first, or enter its Device ID")
                            }
                            store
                        } else {
                            Trust.empty().apply { pair("peer", cleanPin, utcNow()) }
                        }
                    }.also { senderTrust = it }

                    val safeDocId = StudioValidation.sanitizeField(snapshot.document.id, "studio-canvas-1")
                    val doc = snapshot.document.copy(id = safeDocId, lastEditor = localName)
                    val canvasJson = doc.toJson()
                    val canvasBytes = canvasJson.toByteArray(Charsets.UTF_8)
                    val docHash = StudioValidation.sha256Hex(canvasBytes)
                    val evid = StudioValidation.evidenceClass(cleanAddr)

                    log("sender: connecting to $cleanAddr (${evid.uppercase()}, ${canvasBytes.size} B, sha256=${docHash.take(12)}…)")

                    val workDir = File(baseDir, "studio/send-${stamp()}-${workSeq.incrementAndGet()}").apply { mkdirs() }
                    val replyAddr = withContext(Dispatchers.IO) {
                        val existing = snapshot.listenAddr
                        if (StudioValidation.isRoutableReplyAddr(existing)) {
                            existing
                        } else if (listenerPort > 0) {
                            HandoffFlow.siteLocalIpv4()
                                ?.let { "$it:$listenerPort" }
                                ?.takeIf { StudioValidation.isRoutableReplyAddr(it) }
                        } else {
                            null
                        }
                    }
                    val receipt = withContext(Dispatchers.IO) {
                        Core.open(workDir.resolve("core").absolutePath).use { core ->
                            val adapterParams = JSONObject().apply {
                                put("session", doc.id)
                                put("document", canvasJson)
                                put("unsaved", canvasJson)
                                put("cursor", doc.revision)
                                put("active_tab", doc.tool.color)
                            }.toString()
                            core.registerAdapter(EDITOR_ADAPTER_ID, adapterParams)

                            val sid = core.createSession(
                                JSONObject().apply {
                                    put("adapter_id", EDITOR_ADAPTER_ID)
                                    put("title", doc.title)
                                    put("privacy", "personal")
                                    put("authority_mode", "single_writer")
                                }.toString(),
                            )
                            val cut = core.createCut(sid)

                            val descriptor = StudioDescriptor(
                                session = sid,
                                cut = cut.number,
                                docHash = docHash,
                                docId = doc.id,
                                from = localName,
                                rev = doc.revision,
                                evid = evid,
                                replyAddr = replyAddr,
                            )

                            var sent = 0L
                            var recv = 0L
                            var authReceiptJson = ""
                            Session.connect(cleanAddr, id, activeTrust).use { wire ->
                                wire.clientNegotiate(JSONArray(descriptor.features()).toString())
                                core.serveCut(wire)
                                authReceiptJson = core.serveAuthorityTransfer(wire, sid, cut.number)
                                if (core.mayMutate(sid)) {
                                    throw CoreException(
                                        Err.E_AUTH_BASE,
                                        "source remained writable after authority transfer (§21.2)",
                                    )
                                }
                                val (s, r) = wire.bytes()
                                sent = s
                                recv = r
                            }

                            val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
                            val newEpoch = parseEpoch(authReceiptJson)
                            val extra = JSONObject().apply {
                                put("role", "source")
                                put("level", "L4-studio-canvas")
                                put("protocol", StudioDescriptor.MARKER)
                                put("evidence_class", evid)
                                put("doc_id", doc.id)
                                put("doc_hash", docHash)
                                put("revision", doc.revision)
                                put("target_addr", cleanAddr)
                                put("bytes_transferred_sent", sent)
                                put("bytes_transferred_recv", recv)
                                put("elapsed_ms", elapsedMs)
                                put("may_mutate_after", false)
                                if (newEpoch != null) put("authority_epoch", newEpoch)
                            }
                            val bundle = core.exportEvidenceWith(sid, extra.toString())
                            val bundleFile = File(workDir, "evidence.json").apply { writeText(bundle) }
                            val report = core.verifyEvidence(bundleFile.absolutePath)
                            val verifyOk = JSONObject(report).optBoolean("ok", false)

                            StudioTransferReceipt(
                                direction = "sent",
                                peerName = peerName,
                                evidenceClass = evid,
                                elapsedMs = elapsedMs,
                                bytesSent = sent,
                                bytesRecv = recv,
                                docHash = docHash,
                                sha256Verified = true,
                                evidenceVerified = verifyOk,
                                sessionId = sid,
                                cutNumber = cut.number,
                                authorityEpoch = newEpoch,
                                mayMutateAfter = false,
                                timestampMs = System.currentTimeMillis(),
                            )
                        }
                    }

                    lastPeerName = peerName
                    lastPeerAddr = cleanAddr
                    val activeRecords = topology.trust.value.filter { !it.revoked }
                    _state.update { st ->
                        st.copy(
                            document = doc,
                            authority = StudioAuthority.ReadOnly(
                                heldBy = peerName,
                                epoch = receipt.authorityEpoch,
                            ),
                            transferPhase = StudioTransferPhase.IDLE,
                            lastPeerName = peerName,
                            lastPeerAddr = cleanAddr,
                            trustedPeers = buildTrustedPeers(
                                records = activeRecords,
                                nearbyPeers = st.nearbyPeers,
                                rememberedAddr = cleanAddr,
                                rememberedName = peerName,
                            ),
                            lastReceipt = receipt,
                            showToast = true,
                            error = null,
                        )
                    }
                    topology.recordSession(
                        SessionRow(
                            sessionId = receipt.sessionId,
                            title = doc.title,
                            state = "ReadOnlyActive",
                            authorityEpoch = receipt.authorityEpoch,
                            mayMutate = false,
                            cutNumber = receipt.cutNumber,
                            role = "source (sent to $peerName)",
                        ),
                    )
                    schedulePersist()
                    log("sender: relinquished L4 authority to $peerName in ${receipt.elapsedMs}ms (${receipt.evidenceClass.uppercase()}, sent=${receipt.bytesSent} B)")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: CoreException) {
                    val detail = e.message ?: Err.name(e.code)
                    val msg = "Couldn't pass to $peerName ($cleanAddr): $detail"
                    log(msg)
                    _state.update { it.copy(transferPhase = StudioTransferPhase.IDLE, error = msg) }
                } catch (e: Exception) {
                    val msg = e.message ?: "Handoff to $peerName failed"
                    log("sender error: $msg")
                    _state.update { it.copy(transferPhase = StudioTransferPhase.IDLE, error = msg) }
                } finally {
                    // Always close the isolated per-transfer Trust handle.
                    runCatching { senderTrust?.close() }
                }
            }
        }
    }

    /* ---- bonus local loopback hand-off (LOCAL, §2 honest) ------------------ */

    /**
     * Runs the EXACT `org.carryon.studio.v1` protocol between two independent
     * in-process `Core`s over `127.0.0.1` TLS 1.3 using `pairDevices`.
     * Strictly labeled `LOCAL` per spec §2 (never physical cross-device).
     */
    fun runLocalLoopbackHandoff() {
        scope.launch {
            transferMutex.withLock {
                if (_state.value.transferPhase != StudioTransferPhase.IDLE) return@withLock
                _state.update { it.copy(transferPhase = StudioTransferPhase.SENDING, error = null) }
                val started = System.nanoTime()
                log("local: starting 127.0.0.1 loopback hand-off (LOCAL, §2)")

                try {
                    val snapshot = _state.value
                    val doc = snapshot.document.copy(lastEditor = snapshot.ownDeviceName)
                    val canvasJson = doc.toJson()
                    val canvasBytes = canvasJson.toByteArray(Charsets.UTF_8)
                    val docHash = StudioValidation.sha256Hex(canvasBytes)
                    val workDir = File(baseDir, "studio/local-${stamp()}-${workSeq.incrementAndGet()}").apply { mkdirs() }

                    val (receivedDoc, receipt) = withContext(Dispatchers.IO) {
                        Identity.generate("studio-local-src").use { srcId ->
                            Identity.generate("studio-local-dst").use { dstId ->
                                val paired = pairDevices(srcId, dstId, utcNow())
                                Trust.fromJson(paired.localTrustJson).use { srcTrust ->
                                    Trust.fromJson(paired.remoteTrustJson).use { dstTrust ->
                                        Listener.bind("127.0.0.1:0").use { lis ->
                                            val addr = lis.addr()
                                            coroutineScope {
                                                // Destination coroutine (server).
                                                val dstDeferred = async(Dispatchers.IO) {
                                                    Session.accept(lis, dstId, dstTrust).use { wire ->
                                                        val features = HandoffFlow.jsonList(wire.serverNegotiate("[]"))
                                                        val d = StudioDescriptor.parse(features)
                                                            ?: throw CoreException(Err.ERR_BAD_JSON, "malformed loopback descriptor")
                                                        Core.open(workDir.resolve("dst").absolutePath).use { dstCore ->
                                                            val outcome = dstCore.importCut(wire, d.session, d.cut)
                                                            val mirrorCut = (outcome as? ImportOutcome.Completed)?.mirrorCut
                                                                ?: throw CoreException(Err.E_TRANSFER_BASE + 5, "loopback import incomplete: $outcome")
                                                            val rawBytes = dstCore.readObjectBytes(d.docHash)
                                                            if (StudioValidation.sha256Hex(rawBytes) != d.docHash) {
                                                                throw CoreException(Err.E_OBJECT_BASE + 5, "CORE-004 mismatch on loopback")
                                                            }
                                                            val rawJson = rawBytes.toString(Charsets.UTF_8)
                                                            val parsedDoc = CanvasDocument.fromJson(rawJson)
                                                            dstCore.registerAdapter(
                                                                EDITOR_ADAPTER_ID,
                                                                JSONObject().apply {
                                                                    put("session", d.docId)
                                                                    put("document", rawJson)
                                                                    put("unsaved", rawJson)
                                                                    put("cursor", d.rev)
                                                                    put("active_tab", parsedDoc.tool.color)
                                                                }.toString(),
                                                            )
                                                            val mirrorSid = mirrorSessionId(d.session)
                                                            dstCore.executeActionAs(
                                                                cutRefJson(mirrorSid, mirrorCut),
                                                                """{"class":"session.restore","params":{}}""",
                                                                EDITOR_ADAPTER_ID,
                                                            )
                                                            if (dstCore.mayMutate(mirrorSid)) {
                                                                throw CoreException(Err.E_AUTH_BASE + 2, "mirror must start read-only")
                                                            }
                                                            val authJson = dstCore.requestAuthorityTransfer(wire, mirrorSid, EDITOR_ADAPTER_ID)
                                                            if (!dstCore.mayMutate(mirrorSid)) {
                                                                throw CoreException(Err.E_AUTH_BASE, "dest did not become owner")
                                                            }
                                                            val (s, r) = wire.bytes()
                                                            val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
                                                            val epoch = parseEpoch(authJson)
                                                            val extra = JSONObject().apply {
                                                                put("role", "destination")
                                                                put("level", "L4-studio-canvas")
                                                                put("protocol", StudioDescriptor.MARKER)
                                                                put("evidence_class", "local")
                                                                put("doc_id", d.docId)
                                                                put("doc_hash", d.docHash)
                                                                put("sha256_verified", true)
                                                                put("bytes_transferred_sent", s)
                                                                put("bytes_transferred_recv", r)
                                                                put("elapsed_ms", elapsedMs)
                                                                put("may_mutate_after", true)
                                                            }
                                                            val bundle = dstCore.exportEvidenceWith(mirrorSid, extra.toString())
                                                            val bundleFile = File(workDir, "evidence-local.json").apply { writeText(bundle) }
                                                            val verifyOk = JSONObject(dstCore.verifyEvidence(bundleFile.absolutePath)).optBoolean("ok", false)
                                                            parsedDoc to StudioTransferReceipt(
                                                                direction = "local_loopback",
                                                                peerName = "This Device (Loopback)",
                                                                evidenceClass = "local",
                                                                elapsedMs = elapsedMs,
                                                                bytesSent = s,
                                                                bytesRecv = r,
                                                                docHash = d.docHash,
                                                                sha256Verified = true,
                                                                evidenceVerified = verifyOk,
                                                                sessionId = mirrorSid,
                                                                cutNumber = mirrorCut,
                                                                authorityEpoch = epoch,
                                                                mayMutateAfter = true,
                                                                timestampMs = System.currentTimeMillis(),
                                                            )
                                                        }
                                                    }
                                                }

                                                // Source coroutine (client).
                                                Core.open(workDir.resolve("src").absolutePath).use { srcCore ->
                                                    srcCore.registerAdapter(
                                                        EDITOR_ADAPTER_ID,
                                                        JSONObject().apply {
                                                            put("session", doc.id)
                                                            put("document", canvasJson)
                                                            put("unsaved", canvasJson)
                                                            put("cursor", doc.revision)
                                                            put("active_tab", doc.tool.color)
                                                        }.toString(),
                                                    )
                                                    val sid = srcCore.createSession(
                                                        JSONObject().apply {
                                                            put("adapter_id", EDITOR_ADAPTER_ID)
                                                            put("title", doc.title)
                                                            put("privacy", "personal")
                                                            put("authority_mode", "single_writer")
                                                        }.toString(),
                                                    )
                                                    val cut = srcCore.createCut(sid)
                                                    val descriptor = StudioDescriptor(
                                                        session = sid,
                                                        cut = cut.number,
                                                        docHash = docHash,
                                                        docId = doc.id,
                                                        from = snapshot.ownDeviceName,
                                                        rev = doc.revision,
                                                        evid = "local",
                                                    )
                                                    Session.connect(addr, srcId, srcTrust).use { wire ->
                                                        wire.clientNegotiate(JSONArray(descriptor.features()).toString())
                                                        srcCore.serveCut(wire)
                                                        srcCore.serveAuthorityTransfer(wire, sid, cut.number)
                                                        if (srcCore.mayMutate(sid)) {
                                                            throw CoreException(Err.E_AUTH_BASE, "source did not drop authority on loopback")
                                                        }
                                                    } // client Session closed BEFORE awaiting server
                                                }

                                                dstDeferred.await()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    bumpStrokeSeqPast(receivedDoc.strokes)
                    _state.update { st ->
                        st.copy(
                            document = receivedDoc,
                            authority = StudioAuthority.ActiveWriter,
                            transferPhase = StudioTransferPhase.IDLE,
                            lastReceipt = receipt,
                            showToast = true,
                            error = null,
                        )
                    }
                    topology.recordSession(
                        SessionRow(
                            sessionId = receipt.sessionId,
                            title = receivedDoc.title,
                            state = if (receipt.evidenceVerified) "ActionReady" else "Inconclusive",
                            authorityEpoch = receipt.authorityEpoch,
                            mayMutate = true,
                            cutNumber = receipt.cutNumber,
                            role = "demo (local loopback)",
                        ),
                    )
                    schedulePersist()
                    log("local: completed in ${receipt.elapsedMs}ms (LOCAL, SHA-256 verified, evidence=${receipt.evidenceVerified})")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: CoreException) {
                    val msg = "Local hand-off failed: ${e.message ?: Err.name(e.code)}"
                    log(msg)
                    _state.update { it.copy(transferPhase = StudioTransferPhase.IDLE, error = msg) }
                } catch (e: Exception) {
                    val msg = "Local hand-off failed: ${e.message}"
                    log(msg)
                    _state.update { it.copy(transferPhase = StudioTransferPhase.IDLE, error = msg) }
                }
            }
        }
    }

    /* ---- local canvas mutations (gated on ActiveWriter) -------------------- */

    fun addStroke(points: List<CanvasPoint>) {
        if (points.isEmpty()) return
        var mutated = false
        _state.update { st ->
            if (st.isReadOnly) return@update st
            mutated = true
            val tool = st.document.tool
            val stroke = CanvasStroke(
                id = "s-${strokeSeq.getAndIncrement()}",
                color = if (tool.kind == StudioToolKind.ERASER) st.document.bg else tool.color,
                width = tool.width,
                kind = tool.kind,
                points = points,
            )
            st.copy(
                document = st.document.copy(
                    strokes = st.document.strokes + stroke,
                    revision = st.document.revision + 1L,
                    lastEditor = st.ownDeviceName,
                ),
            )
        }
        if (mutated) schedulePersist()
    }

    fun undo() {
        var mutated = false
        _state.update { st ->
            if (st.isReadOnly || st.document.strokes.isEmpty()) return@update st
            mutated = true
            st.copy(
                document = st.document.copy(
                    strokes = st.document.strokes.dropLast(1),
                    revision = st.document.revision + 1L,
                    lastEditor = st.ownDeviceName,
                ),
            )
        }
        if (mutated) schedulePersist()
    }

    fun clearCanvas() {
        var mutated = false
        _state.update { st ->
            if (st.isReadOnly || st.document.strokes.isEmpty()) return@update st
            mutated = true
            st.copy(
                document = st.document.copy(
                    strokes = emptyList(),
                    revision = st.document.revision + 1L,
                    lastEditor = st.ownDeviceName,
                ),
            )
        }
        if (mutated) schedulePersist()
    }

    fun selectColor(hex: String) {
        if (!StudioValidation.isValidHexColor(hex)) return
        _state.update { st ->
            val currentKind = st.document.tool.kind
            val nextKind = if (currentKind == StudioToolKind.ERASER) StudioToolKind.PEN else currentKind
            st.copy(
                document = st.document.copy(
                    tool = st.document.tool.copy(color = hex, kind = nextKind),
                ),
            )
        }
        schedulePersist()
    }

    fun selectToolKind(kind: StudioToolKind) {
        _state.update { st ->
            st.copy(document = st.document.copy(tool = st.document.tool.copy(kind = kind)))
        }
        schedulePersist()
    }

    fun selectWidth(width: Double) {
        _state.update { st ->
            st.copy(
                document = st.document.copy(
                    tool = st.document.tool.copy(width = width.coerceIn(0.001, 0.1)),
                ),
            )
        }
        schedulePersist()
    }

    fun updateTitle(newTitle: String) {
        val clean = newTitle.trim().take(StudioValidation.MAX_FIELD_LEN)
        if (clean.isEmpty()) return
        var mutated = false
        _state.update { st ->
            if (st.isReadOnly) return@update st
            mutated = true
            st.copy(
                document = st.document.copy(
                    title = clean,
                    revision = st.document.revision + 1L,
                    lastEditor = st.ownDeviceName,
                ),
            )
        }
        if (mutated) schedulePersist()
    }

    fun updateNote(newNote: String) {
        val clean = newNote.take(280)
        var mutated = false
        _state.update { st ->
            if (st.isReadOnly) return@update st
            mutated = true
            st.copy(
                document = st.document.copy(
                    note = clean,
                    revision = st.document.revision + 1L,
                    lastEditor = st.ownDeviceName,
                ),
            )
        }
        if (mutated) schedulePersist()
    }

    /**
     * Start a brand-new local canvas session with fresh ActiveWriter authority
     * (never mutates a previously relinquished session — preserves §21.2).
     */
    fun newCanvas() {
        val nextId = "studio-canvas-${canvasSeq.incrementAndGet()}"
        _state.update { st ->
            st.copy(
                document = CanvasDocument(
                    id = nextId,
                    title = "Carry-On Studio",
                    note = "",
                    tool = st.document.tool,
                    strokes = emptyList(),
                    revision = 1L,
                    lastEditor = st.ownDeviceName,
                ),
                authority = StudioAuthority.ActiveWriter,
                error = null,
            )
        }
        schedulePersist()
        log("studio: started fresh local canvas ($nextId)")
    }

    fun refreshDiscovery() {
        discovery.restartBrowse(DISCOVERY_OWNER)
    }

    fun selectPeer(peerId: String?) {
        val picked = _state.value.nearbyPeers.firstOrNull { it.id == peerId }
        if (picked != null) {
            lastPeerName = picked.name
            lastPeerAddr = picked.address
        }
        val activeRecords = topology.trust.value.filter { !it.revoked }
        _state.update { st ->
            val nextAddr = picked?.address ?: st.lastPeerAddr
            val nextName = picked?.name ?: st.lastPeerName
            st.copy(
                selectedPeerId = peerId,
                manualAddr = "",
                lastPeerAddr = nextAddr,
                lastPeerName = nextName,
                trustedPeers = buildTrustedPeers(
                    records = activeRecords,
                    nearbyPeers = st.nearbyPeers,
                    rememberedAddr = nextAddr,
                    rememberedName = nextName,
                ),
            )
        }
        schedulePersist()
    }

    fun selectRememberedPeer(addr: String, name: String) {
        val cleanAddr = addr.trim()
        if (!StudioValidation.isValidDialAddress(cleanAddr)) return
        val cleanName = name.trim().ifEmpty { StudioValidation.extractHostLabel(cleanAddr).ifEmpty { "Mac" } }
        lastPeerAddr = cleanAddr
        lastPeerName = cleanName
        val activeRecords = topology.trust.value.filter { !it.revoked }
        _state.update { st ->
            val matchedNearbyId = st.nearbyPeers.firstOrNull { it.address == cleanAddr }?.id
            st.copy(
                selectedPeerId = matchedNearbyId ?: st.selectedPeerId,
                manualAddr = "",
                lastPeerAddr = cleanAddr,
                lastPeerName = cleanName,
                trustedPeers = buildTrustedPeers(
                    records = activeRecords,
                    nearbyPeers = st.nearbyPeers,
                    rememberedAddr = cleanAddr,
                    rememberedName = cleanName,
                ),
            )
        }
        schedulePersist()
    }

    fun updateManualPeer(addr: String, pin: String, preferredName: String = "") {
        val cleanAddr = addr.trim()
        val cleanPin = pin.trim().lowercase()
        val prevPin = _state.value.manualPin
        val activeRecords = topology.trust.value.filter { !it.revoked }
        val resolvedName = when {
            preferredName.isNotBlank() -> preferredName.trim()
            cleanAddr.isNotEmpty() && activeRecords.size == 1 && activeRecords[0].deviceName.isNotBlank() ->
                activeRecords[0].deviceName
            cleanAddr.isNotEmpty() -> StudioValidation.extractHostLabel(cleanAddr).ifEmpty { cleanAddr }
            else -> ""
        }
        if (cleanAddr.isNotEmpty()) {
            lastPeerAddr = cleanAddr
            lastPeerName = resolvedName
        }
        _state.update { st ->
            val nextAddr = if (cleanAddr.isNotEmpty()) cleanAddr else st.lastPeerAddr
            val nextName = if (cleanAddr.isNotEmpty()) resolvedName else st.lastPeerName
            st.copy(
                manualAddr = cleanAddr,
                manualPin = cleanPin,
                lastPeerAddr = nextAddr,
                lastPeerName = nextName,
                trustedPeers = buildTrustedPeers(
                    records = activeRecords,
                    nearbyPeers = st.nearbyPeers,
                    rememberedAddr = nextAddr,
                    rememberedName = nextName,
                ),
            )
        }
        schedulePersist()
        if (listener != null) {
            if (acceptLoopRunning.get() && prevPin != cleanPin) {
                refreshAcceptLoopTrust()
            } else if (hasReceiverTrust()) {
                maybeStartAcceptLoop()
            }
        }
    }

    fun dismissToast() {
        _state.update { it.copy(showToast = false) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    /* ---- helpers ----------------------------------------------------------- */

    private fun log(line: String) {
        _state.update { st ->
            st.copy(statusLog = (st.statusLog + line).takeLast(MAX_LOG_LINES))
        }
    }

    private fun parseEpoch(receiptJson: String): Long? = runCatching {
        val o = JSONObject(receiptJson)
        when {
            o.has("new_epoch") -> o.optLong("new_epoch", -1L).takeIf { it >= 0L }
            o.has("epoch") -> o.optLong("epoch", -1L).takeIf { it >= 0L }
            else -> null
        }
    }.getOrNull()

    private fun cutRefJson(session: String, number: Long): String =
        JSONObject().apply {
            put("session", session)
            put("number", number)
        }.toString()

    private fun defaultDeviceName(): String =
        (Build.MODEL ?: "Android").take(24).ifBlank { "Android" }

    private fun buildTrustedPeers(
        records: List<TrustRecord>,
        nearbyPeers: List<StudioPeerOption>,
        rememberedAddr: String,
        rememberedName: String,
    ): List<StudioTrustedPeer> {
        val cleanRemembered = rememberedAddr.trim().takeIf { StudioValidation.isValidDialAddress(it) }
        val cleanRememberedName = rememberedName.trim()
        val singleTrusted = records.size == 1
        return records.map { r ->
            val rName = r.deviceName.trim().ifEmpty { "Paired Mac" }
            val rLower = rName.lowercase()
            val matchedNearby = nearbyPeers.firstOrNull { p ->
                val pn = p.name.lowercase()
                pn.contains(rLower) || rLower.contains(pn)
            }?.address
            val matchedRemembered = when {
                cleanRemembered == null -> null
                cleanRememberedName.equals(rName, ignoreCase = true) -> cleanRemembered
                cleanRememberedName.isNotBlank() &&
                    (cleanRememberedName.lowercase().contains(rLower) || rLower.contains(cleanRememberedName.lowercase())) ->
                    cleanRemembered
                singleTrusted -> cleanRemembered
                else -> null
            }
            StudioTrustedPeer(
                name = rName,
                shortPin = r.pinHex.take(12) + "…",
                knownAddr = matchedNearby ?: matchedRemembered,
            )
        }
    }

    private fun formatPeerDisplayName(serviceName: String, deviceClass: String): String {
        val trimmed = serviceName.trim()
        if (trimmed.isNotEmpty() && !trimmed.startsWith("carryon-")) return trimmed
        val shortTag = trimmed.removePrefix("carryon-").ifEmpty { trimmed }
        return when (deviceClass.lowercase()) {
            "desktop", "laptop" -> if (shortTag.isNotEmpty()) "Mac ($shortTag)" else "Mac"
            "mobile" -> if (shortTag.isNotEmpty()) "Phone ($shortTag)" else "Phone"
            else -> trimmed.ifEmpty { "Nearby Peer" }
        }
    }

    private fun utcNow(): String = HandoffFlow.utcNow()

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    companion object {
        private const val TAG = "CarryOnStudio"
        private const val DISCOVERY_OWNER = "studio"
        const val EDITOR_ADAPTER_ID = "org.carryon.editor"
        private const val MAX_LOG_LINES = 80
    }
}
