/*
 * TopologyStore.kt — app-process state for the Live Device Topology screen.
 *
 * - Local node card: the DURABLE engine identity (PLAT-002, stage 5) — restored
 *   from Keystore-wrapped DERs, so the pin stays stable across launches; the
 *   key DER never touches disk (§22.3, EVD-006).
 * - Trust records: real engine TrustStore JSON persisted under the same
 *   Keystore master key via KeystoreIdentityStore; revoke via
 *   carryon_trust_revoke (§18.4.9) — trust_generation bumps, reconnect fails
 *   closed.
 * - Sessions: recorded from demo runs with EXACT §16.2/plan.md readiness states
 *   (Idle, Preparing, CutProposed, CutSealed, Importing, ActionReady,
 *   ReadOnlyActive, Failed, Inconclusive, Aborted) — never the bare "Ready".
 */
package com.carryon.app.ui

import android.content.Context
import android.os.Build
import android.util.Log
import dev.carryon.kit.AbiVersion
import dev.carryon.kit.Identity
import dev.carryon.kit.Trust
import dev.carryon.kit.TrustRecord
import dev.carryon.kit.abiVersion
import com.carryon.app.demo.DemoState
import com.carryon.app.secure.KeystoreIdentityStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Exact readiness states (plan.md §3 Sessions; engine model/session.rs). */
object ReadinessStates {
    val ALL = listOf(
        "Idle", "Preparing", "CutProposed", "CutSealed", "Importing",
        "ActionReady", "ReadOnlyActive", "Failed", "Inconclusive", "Aborted",
    )
}

data class IdentityCard(
    val deviceName: String,
    val shortPin: String,
    val abi: AbiVersion,
    val listenerAddr: String?,
)

/** One observed session row for the Topology/Sessions screens. */
data class SessionRow(
    val sessionId: String,
    val title: String,
    /** Exact state string — one of [ReadinessStates.ALL]; never bare "Ready". */
    val state: String,
    val authorityEpoch: Long?,
    val mayMutate: Boolean?,
    val cutNumber: Long?,
    val role: String,
)

class TopologyStore(private val context: Context) {

    private val appContext: Context = context.applicationContext ?: context

    private val _identity = MutableStateFlow<IdentityCard?>(null)
    val identity: StateFlow<IdentityCard?> = _identity.asStateFlow()

    private val _trust = MutableStateFlow<List<TrustRecord>>(emptyList())
    val trust: StateFlow<List<TrustRecord>> = _trust.asStateFlow()

    private val _sessions = MutableStateFlow<List<SessionRow>>(emptyList())
    val sessions: StateFlow<List<SessionRow>> = _sessions.asStateFlow()

    /** Serializes lazy Keystore + native handle initialization across coroutines. */
    private val loadMutex = Mutex()

    /** Guards all reads/writes/mutations of [engineIdentity] and [engineTrust]
     *  so the native `CarryonTrust` pointer is never concurrently mutated while
     *  being read or serialized. */
    private val storeLock = Any()

    /** Engine handle for the app identity (open for the process; pilot scope). */
    private var engineIdentity: Identity? = null
    private var engineTrust: Trust? = null
    @Volatile private var historyLoaded = false

    /** Lazily restore the DURABLE identity from Keystore (PLAT-002), load the
     *  sealed trust store, and restore persisted history. IO-safe and
     *  concurrency-safe; cold start never races Keystore key generation. */
    suspend fun ensureLoaded(): IdentityCard? = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            val (id, records) = synchronized(storeLock) {
                val loadedId = engineIdentity
                    ?: KeystoreIdentityStore.loadOrCreateIdentity(appContext, deviceName())
                        .also { engineIdentity = it }
                val loadedTrust = ensureTrustLoadedLocked()
                loadedId to loadedTrust.records()
            }
            val abi = abiVersion()
            val card = IdentityCard(
                deviceName = deviceName(),
                shortPin = id.pinHex().take(16) + "…",
                abi = abi,
                listenerAddr = _identity.value?.listenerAddr,
            )
            _identity.update { card }
            _trust.update { records }

            if (!historyLoaded) {
                historyLoaded = true
                val savedHistory = loadHistoryFromDisk()
                if (savedHistory.isNotEmpty()) {
                    _sessions.update { current ->
                        if (current.isEmpty()) savedHistory else current
                    }
                }
            }
            card
        }
    }

    private fun deviceName(): String =
        (Build.MODEL ?: "carryon-device").take(24).ifBlank { "carryon-device" }

    private fun ensureTrustLoadedLocked(): Trust {
        engineTrust?.let { return it }
        val loaded = loadTrust()
        engineTrust = loaded
        return loaded
    }

    private fun loadTrust(): Trust = try {
        val json = KeystoreIdentityStore.loadTrust(appContext)
        if (json != null) Trust.fromJson(json) else Trust.empty()
    } catch (e: Exception) {
        Log.e(TAG, "loadTrust failed (fail closed to empty): ${e.message}")
        Trust.empty() // corrupt store -> fail open as empty (no peers), never crash
    }

    /** Persist current trust JSON under [storeLock]; returns true iff saved cleanly. */
    private fun persistTrustLocked(): Boolean {
        val t = engineTrust ?: return false
        return try {
            KeystoreIdentityStore.saveTrust(appContext, t.toJson())
            true
        } catch (e: Exception) {
            Log.e(TAG, "persistTrust FAILED — paired devices may not survive relaunch: ${e.message}", e)
            false
        }
    }

    /** Record the demo run's real pairing into the app trust store. The demo's
     *  identities are ephemeral (per-run); their FULL pins are public material
     *  (EVD-006 excludes only private keys) and were genuinely pinned. */
    fun recordDemoPairing(sourcePinHex: String, destPinHex: String, utc: String) {
        if (sourcePinHex.isBlank() || destPinHex.isBlank()) return
        val records = synchronized(storeLock) {
            runCatching {
                val t = ensureTrustLoadedLocked()
                t.pair("carryon-src (demo)", sourcePinHex, utc)
                t.pair("carryon-dst (demo)", destPinHex, utc)
                persistTrustLocked()
                t.records()
            }.getOrNull()
        }
        if (records != null) _trust.update { records }
    }

    /** §18.4.6-7: record a genuinely paired peer (QR/provisional pairing, stage
     *  5) — synchronous wrapper kept for existing callers; never silently drops
     *  when `engineTrust` hasn't been initialized yet. */
    fun recordPairing(deviceName: String, pinHex: String, utc: String): Boolean {
        if (pinHex.isBlank()) return false
        var saved = false
        val records = synchronized(storeLock) {
            runCatching {
                val t = ensureTrustLoadedLocked()
                t.pair(deviceName.ifBlank { "peer" }, pinHex, utc)
                saved = persistTrustLocked()
                t.records()
            }.onFailure { e ->
                Log.e(TAG, "recordPairing failed: ${e.message}", e)
            }.getOrNull()
        }
        if (records != null) _trust.update { records }
        return saved
    }

    /** IO-offloaded pairing persistence for Compose screens: ensures identity +
     *  trust are loaded, records the peer, seals to Keystore-backed disk
     *  atomically, and returns true iff disk persistence succeeded. */
    suspend fun recordPairingAsync(deviceName: String, pinHex: String, utc: String): Boolean {
        ensureLoaded()
        return withContext(Dispatchers.IO) {
            recordPairing(deviceName, pinHex, utc)
        }
    }

    /** §18.4.9 revocation — bumps trust_generation; reconnect fails closed. */
    fun revoke(pinHex: String) {
        val records = synchronized(storeLock) {
            runCatching {
                val t = ensureTrustLoadedLocked()
                t.revoke(pinHex)
                persistTrustLocked()
                t.records()
            }.onFailure { e ->
                Log.e(TAG, "revoke failed: ${e.message}", e)
            }.getOrNull()
        }
        if (records != null) _trust.update { records }
    }

    /** The durable engine identity handle (pairing flows); lazily loaded. */
    suspend fun durableIdentity(): Identity? {
        ensureLoaded()
        return synchronized(storeLock) { engineIdentity }
    }

    /** The durable, Keystore-sealed trust store handle (stage-6 receive: the
     *  accept path pins the source from it — no pin typing when paired;
     *  unpaired/revoked sources fail the TLS handshake closed, §18.5). */
    suspend fun durableTrust(): Trust? {
        ensureLoaded()
        return synchronized(storeLock) { engineTrust }
    }

    /**
     * Thread-safe serialized snapshot of the durable TrustStore JSON so callers
     * (`StudioRunner`, `ReceiveRunner`) can build an isolated [Trust.fromJson]
     * handle per TLS operation without aliasing the shared native handle.
     */
    suspend fun trustJsonSnapshot(): String {
        ensureLoaded()
        return withContext(Dispatchers.IO) {
            synchronized(storeLock) {
                runCatching { ensureTrustLoadedLocked().toJson() }.getOrDefault(EMPTY_TRUST_JSON)
            }
        }
    }

    /** Record one completed handoff session (newest-first) and persist to filesDir. */
    fun recordSession(row: SessionRow) {
        val updated = _sessions.updateAndGetCompat { current ->
            (listOf(row) + current.filterNot { it.sessionId == row.sessionId && it.role == row.role })
                .take(MAX_HISTORY_ROWS)
        }
        saveHistoryToDisk(updated)
    }

    private fun <T> MutableStateFlow<T>.updateAndGetCompat(transform: (T) -> T): T {
        while (true) {
            val prev = value
            val next = transform(prev)
            if (compareAndSet(prev, next)) return next
        }
    }

    /** Record the completed demo run's mirror session with its exact state. */
    fun recordDemoSession(state: DemoState) {
        val bundleJson = state.evidenceBundleJson ?: return
        runCatching {
            val bundle = JSONObject(bundleJson)
            val sessionId = bundle.getString("session_id")
            val epoch = state.authorityEpoch
            val rows = listOf(
                SessionRow(
                    sessionId = sessionId,
                    title = "demo ${state.scenario.sessionTitle}",
                    state = if (state.destMayMutate == true) "ActionReady" else "Importing",
                    authorityEpoch = epoch,
                    mayMutate = state.destMayMutate,
                    cutNumber = null,
                    role = "destination (owner)",
                ),
                SessionRow(
                    sessionId = sessionId,
                    title = "demo source (same logical session)",
                    state = if (state.sourceMayMutate == false) "ReadOnlyActive" else "Failed",
                    authorityEpoch = null,
                    mayMutate = state.sourceMayMutate,
                    cutNumber = null,
                    role = "source (relinquished)",
                ),
            )
            val updated = _sessions.updateAndGetCompat { current -> (rows + current).take(MAX_HISTORY_ROWS) }
            saveHistoryToDisk(updated)
        }
    }

    /** Called by Studio / Demo when a listener binds/unbinds (topology card). */
    fun setListenerAddr(addr: String?) {
        _identity.update { it?.copy(listenerAddr = addr) }
    }

    /* ---- durable history persistence (filesDir/history.json) --------------- */

    private fun historyFile(): File = File(appContext.filesDir, HISTORY_FILENAME)

    private fun saveHistoryToDisk(rows: List<SessionRow>) {
        runCatching {
            val arr = JSONArray()
            for (r in rows) {
                arr.put(
                    JSONObject().apply {
                        put("session_id", r.sessionId)
                        put("title", r.title)
                        put("state", r.state)
                        if (r.authorityEpoch != null) put("authority_epoch", r.authorityEpoch)
                        if (r.mayMutate != null) put("may_mutate", r.mayMutate)
                        if (r.cutNumber != null) put("cut_number", r.cutNumber)
                        put("role", r.role)
                    },
                )
            }
            val bytes = arr.toString().toByteArray(Charsets.UTF_8)
            val target = historyFile()
            val tmp = File(appContext.filesDir, "$HISTORY_FILENAME.tmp")
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                FileOutputStream(target).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                    fos.fd.sync()
                }
                tmp.delete()
            }
        }.onFailure { e ->
            Log.w(TAG, "saveHistoryToDisk failed: ${e.message}")
        }
    }

    private fun loadHistoryFromDisk(): List<SessionRow> = runCatching {
        val f = historyFile()
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText(Charsets.UTF_8))
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val sid = o.optString("session_id", "").ifBlank { continue }
                val title = o.optString("title", "Untitled handoff")
                val state = o.optString("state", "ActionReady")
                val epoch = if (o.has("authority_epoch")) o.optLong("authority_epoch") else null
                val mayMutate = if (o.has("may_mutate")) o.optBoolean("may_mutate") else null
                val cut = if (o.has("cut_number")) o.optLong("cut_number") else null
                val role = o.optString("role", "")
                add(
                    SessionRow(
                        sessionId = sid,
                        title = title,
                        state = state,
                        authorityEpoch = epoch,
                        mayMutate = mayMutate,
                        cutNumber = cut,
                        role = role,
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    companion object {
        private const val TAG = "CarryOnTopology"
        private const val EMPTY_TRUST_JSON = """{"peers":{}}"""
        private const val HISTORY_FILENAME = "history.json"
        private const val MAX_HISTORY_ROWS = 30
    }
}
