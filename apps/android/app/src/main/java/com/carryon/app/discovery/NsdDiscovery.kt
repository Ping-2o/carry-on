/*
 * NsdDiscovery.kt — ENGINE-CONTRACT discovery on Android (stage 4).
 *
 * The platform NSD responder registers + browses `_carryon._tcp` (native
 * NSD — the Android side of the §18.3 split; the engine's own mdns backend is
 * the macOS/desktop path), but the ENGINE owns the TXT contract:
 *
 *   - the TXT this device ADVERTISES is built by the engine
 *     (DiscoveryContract.encode — it can only ever emit the §18.3 minimal set);
 *   - every RECEIVED record is validated by the engine
 *     (DiscoveryContract.validate — fail closed: a malformed record is DROPPED,
 *     never repaired; foreign keys are ignored, never interpreted).
 *
 * TXT keys (§18.3 minimal metadata ONLY):
 *   pm — protocol major version
 *   id — short instance identifier (random 8-hex, not a user name)
 *   pr — pairing-required flag
 *   dc — coarse device class: desktop | mobile | unknown
 *   ch — ephemeral connection hint (the bound listener port, or "none")
 *
 * Battery (plan stage 4): foreground-first — the UI owns the lifecycle
 * (advertise on the Receive screen while armed, browse on the Topology screen;
 * nothing self-schedules). A small peer cache with a TTL keeps recent peers
 * visible, revalidated by the connect itself.
 *
 * LABEL (§2): a discovered peer is a NETWORK FACT. Connection still pins the
 * peer's certificate fingerprint (manual pin until stage-5 pairing UX); no
 * platform is "supported" (§30 unrun). Discovery runs are labeled per the
 * physical procedure in docs/evidence/.
 */
package com.carryon.app.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dev.carryon.kit.CoreException
import dev.carryon.kit.DiscoveryContract
import dev.carryon.kit.DiscoveryTxt
import dev.carryon.kit.abiVersion
import dev.carryon.kit.Err
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** The §18.3 service type. */
const val CARRYON_SERVICE_TYPE: String = "_carryon._tcp"

/** How long a resolved peer stays listed without a re-announcement
 *  (mirrors the engine's mdns cache TTL on the desktop side). */
const val PEER_CACHE_TTL_MS: Long = 30_000

/** UI copy — the label is law (§2). */
const val DISCOVERY_LABEL: String =
    "Engine-contract discovery (§18.3) — the engine builds + validates the TXT; " +
        "NSD registers/browses. Discovery is a network fact, never a pairing; " +
        "platform supported: NO (§30 unrun)."

/** One engine-validated peer (minimal metadata only). */
data class DiscoveredPeer(
    val serviceName: String,
    val instanceId: String,
    val protocolMajor: Int,
    val pairingRequired: Boolean,
    val deviceClass: String,
    /** The resolved SRV host (IPv4 preferred; IPv6 without `%scope`), a dial
     * candidate revalidated by the connect itself (discovery never vouches). */
    val host: String,
    val port: Int,
    val validatedAtElapsedMs: Long,
    /** Foreign TXT keys the engine ignored (diagnostics only). */
    val ignoredKeys: List<String>,
) {
    /** Properly formatted `host:port` (or `[ipv6]:port`) ready for Rust `Session.connect`. */
    val dialAddress: String
        get() = NsdAddressPicker.formatHostPort(host, port)
}

data class DiscoveryState(
    val advertising: Boolean = false,
    val advertisedName: String = "",
    val browsing: Boolean = false,
    val peers: List<DiscoveredPeer> = emptyList(),
    val lastError: String? = null,
    /** Net-003 (plan stage 4): wall-clock ms from browse start to the FIRST
     * engine-validated peer — measured with the monotonic clock (§18.10),
     * shown in the UI + recorded in the physical-run evidence. */
    val firstPeerLatencyMs: Long? = null,
    /** Why the engine's fail-closed filter dropped records (diagnostics). */
    val rejections: List<String> = emptyList(),
)

private data class AdvertiseSpec(
    val port: Int,
    val deviceClass: String,
    val pairingRequired: Boolean,
)

/**
 * NSD register + browse behind the ENGINE's §18.3 TXT contract. Callbacks
 * arrive on a dedicated/main executor; state is a plain StateFlow the UI collects.
 *
 * Owner-scoped lifecycle (`owner` token) prevents cross-tab Compose
 * `DisposableEffect.onDispose` races where an exiting tab tears down an
 * entering tab's active browse or advertise registration.
 */
class NsdDiscovery(private val context: Context) {

    private val nsd: NsdManager? =
        (context.applicationContext ?: context).getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val wifiManager: WifiManager? =
        (context.applicationContext ?: context).getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var multicastLock: WifiManager.MulticastLock? = null

    private val _state = MutableStateFlow(DiscoveryState())
    val state: StateFlow<DiscoveryState> = _state.asStateFlow()

    /** Short random instance identifier (NOT a user/device name — §18.3). */
    private val instanceId: String =
        UUID.randomUUID().toString().replace("-", "").take(8)

    /** Exposed so callers can filter self reliably even before registration completes. */
    val localInstanceId: String get() = instanceId

    private val ownServiceName: String get() = "carryon-$instanceId"

    private val nsdLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val callbackExecutor: Executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "carryon-nsd").apply { isDaemon = true }
    }

    /** Monotonic-base for cache TTL + NET-003 (uptime ms). */
    @Volatile private var browseStartedAtElapsedMs: Long? = null

    private val browseOwners = LinkedHashSet<String>()
    private val advertiseOwners = LinkedHashMap<String, AdvertiseSpec>()

    private var regListener: NsdManager.RegistrationListener? = null
    /** The port the CURRENT registration advertises (re-arm re-registers). */
    private var advertisedPort: Int? = null
    private var discListener: NsdManager.DiscoveryListener? = null

    /** API 34+ live ServiceInfoCallbacks keyed by DNS-SD serviceName. */
    private val infoCallbacks = HashMap<String, Any>()

    /** Pre-API-34 serialized resolve queue (prevents FAILURE_ALREADY_ACTIVE code 3). */
    private val pendingResolves = ArrayDeque<Pair<NsdServiceInfo, Int>>()
    private var resolveInFlight = false

    /**
     * Advertise this device for [owner]. `port` = the bound engine listener port,
     * or 0 for presence-only (`ch` = "none"). The TXT is built by the ENGINE
     * (fail-closed: an encode error surfaces in state and nothing is advertised).
     */
    @Suppress("DEPRECATION") // pre-API-34 NsdManager API; fine for minSdk 29
    fun advertise(
        port: Int,
        deviceClass: String = "mobile",
        pairingRequired: Boolean = true,
        owner: String = DEFAULT_OWNER,
    ) {
        val manager = nsd ?: run {
            _state.update { it.copy(lastError = "NSD unavailable on this device") }
            return
        }
        synchronized(nsdLock) {
            advertiseOwners[owner] = AdvertiseSpec(port, deviceClass, pairingRequired)
            registerActiveAdvertisementLocked(manager, port, deviceClass, pairingRequired)
        }
    }

    @Suppress("DEPRECATION")
    private fun registerActiveAdvertisementLocked(
        manager: NsdManager,
        port: Int,
        deviceClass: String,
        pairingRequired: Boolean,
    ) {
        // Re-arm means a NEW listener/port: the old registration advertises a
        // dead port (found by the 2026-11-08 physical run — connection
        // refused). Re-register when the port changed, never silently keep
        // the stale one.
        if (regListener != null) {
            if (advertisedPort == port) return // already advertising THIS port
            runCatching { manager.unregisterService(regListener) }
            regListener = null
            advertisedPort = null
        }
        // ---- engine owns the advertised TXT (§18.3) ----
        val txt = DiscoveryTxt(
            protocolMajor = abiVersion().major,
            instanceId = instanceId,
            pairingRequired = pairingRequired,
            deviceClass = deviceClass,
            connectionHint = if (port > 0) port.toString() else "none",
        )
        val pairs: List<Pair<String, String>> = try {
            NsdTxtPairs.decodePairs(DiscoveryContract.encode(txt))
        } catch (e: CoreException) {
            _state.update {
                it.copy(lastError = "engine refused the TXT contract: ${e.message}")
            }
            return
        }
        val info = NsdServiceInfo().apply {
            serviceName = ownServiceName
            serviceType = CARRYON_SERVICE_TYPE
            setPort(if (port > 0) port else 0)
            pairs.forEach { (k, v) -> setAttribute(k, v.take(255)) }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                val isCurrent = synchronized(nsdLock) { regListener === this }
                if (!isCurrent) return
                _state.update {
                    it.copy(advertising = true, advertisedName = serviceInfo.serviceName)
                }
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                val wasCurrent = synchronized(nsdLock) {
                    if (regListener === this) {
                        regListener = null
                        advertisedPort = null
                        true
                    } else {
                        false
                    }
                }
                if (wasCurrent) {
                    _state.update { it.copy(advertising = false, lastError = "register failed (code $errorCode)") }
                }
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                val wasCurrent = synchronized(nsdLock) {
                    if (regListener === this) {
                        regListener = null
                        advertisedPort = null
                        true
                    } else {
                        false
                    }
                }
                if (wasCurrent) {
                    _state.update { it.copy(advertising = false, advertisedName = "") }
                }
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                val isCurrent = synchronized(nsdLock) { regListener === this }
                if (isCurrent) {
                    _state.update { it.copy(lastError = "unregister failed (code $errorCode)") }
                }
            }
        }
        regListener = listener
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            advertisedPort = port
        } catch (e: IllegalArgumentException) {
            _state.update { it.copy(lastError = "register rejected: ${e.message}") }
            regListener = null
            advertisedPort = null
        }
    }

    /** Stop advertising for [owner]; keeps advertising if another owner is still active. */
    @Suppress("DEPRECATION")
    fun stopAdvertise(owner: String = DEFAULT_OWNER) {
        val manager = nsd ?: return
        synchronized(nsdLock) {
            advertiseOwners.remove(owner)
            val remaining = advertiseOwners.values.lastOrNull()
            if (remaining != null) {
                registerActiveAdvertisementLocked(
                    manager,
                    remaining.port,
                    remaining.deviceClass,
                    remaining.pairingRequired,
                )
            } else {
                regListener?.let {
                    runCatching { manager.unregisterService(it) }
                    regListener = null
                    advertisedPort = null
                }
                _state.update { it.copy(advertising = false, advertisedName = "") }
            }
        }
    }

    /** Browse for `_carryon._tcp` peers for [owner]; resolve + ENGINE-validate their TXT. */
    @Suppress("DEPRECATION")
    fun startBrowse(owner: String = DEFAULT_OWNER) {
        val manager = nsd ?: run {
            _state.update { it.copy(lastError = "NSD unavailable on this device") }
            return
        }
        synchronized(nsdLock) {
            browseOwners.add(owner)
            if (discListener != null) {
                // Already browsing: prune any expired peers so UI stays fresh.
                val now = android.os.SystemClock.elapsedRealtime()
                _state.update { st ->
                    st.copy(peers = st.peers.filter { now - it.validatedAtElapsedMs < PEER_CACHE_TTL_MS })
                }
                return
            }
            browseStartedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
            acquireMulticastLockLocked()
            _state.update { it.copy(browsing = true, firstPeerLatencyMs = null) }
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {
                    val isCurrent = synchronized(nsdLock) { discListener === this }
                    if (isCurrent) {
                        _state.update { it.copy(browsing = true) }
                    }
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    val wasCurrent = synchronized(nsdLock) {
                        if (discListener === this) {
                            discListener = null
                            releaseMulticastLockLocked()
                            true
                        } else {
                            false
                        }
                    }
                    if (wasCurrent) {
                        _state.update {
                            it.copy(browsing = false, lastError = "browse start failed (code $errorCode)")
                        }
                    }
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    val isCurrent = synchronized(nsdLock) { discListener === this }
                    if (!isCurrent) return
                    if (!serviceInfo.serviceType.contains(CARRYON_SERVICE_TYPE)) return
                    if (isSelfServiceName(serviceInfo.serviceName)) return
                    resolveDiscoveredService(manager, serviceInfo)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    val isCurrent = synchronized(nsdLock) { discListener === this }
                    if (!isCurrent) return
                    unregisterServiceCallback(manager, serviceInfo.serviceName)
                    _state.update { st ->
                        st.copy(peers = st.peers.filter { it.serviceName != serviceInfo.serviceName })
                    }
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    val wasCurrent = synchronized(nsdLock) {
                        if (discListener === this) {
                            discListener = null
                            releaseMulticastLockLocked()
                            true
                        } else {
                            false
                        }
                    }
                    if (wasCurrent) {
                        _state.update { it.copy(browsing = false) }
                    }
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    val isCurrent = synchronized(nsdLock) { discListener === this }
                    if (isCurrent) {
                        _state.update { it.copy(lastError = "browse stop failed (code $errorCode)") }
                    }
                }
            }
            discListener = listener
            try {
                manager.discoverServices("$CARRYON_SERVICE_TYPE.", NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (e: IllegalArgumentException) {
                releaseMulticastLockLocked()
                _state.update { it.copy(browsing = false, lastError = "browse rejected: ${e.message}") }
                discListener = null
            }
        }
    }

    /**
     * Force a fresh mDNS browse cycle (user-triggered "Refresh" in the peer picker).
     * Tears down the current NSD listener cleanly and starts a fresh browse immediately.
     */
    @Suppress("DEPRECATION")
    fun restartBrowse(owner: String = DEFAULT_OWNER) {
        val manager = nsd ?: run {
            _state.update { it.copy(lastError = "NSD unavailable on this device") }
            return
        }
        synchronized(nsdLock) {
            browseOwners.add(owner)
            tearDownBrowseLocked(manager)
        }
        startBrowse(owner)
    }

    /** Stop browsing for [owner]; tears down NSD discovery only when no owners remain. */
    @Suppress("DEPRECATION")
    fun stopBrowse(owner: String = DEFAULT_OWNER) {
        val manager = nsd ?: return
        synchronized(nsdLock) {
            browseOwners.remove(owner)
            if (browseOwners.isNotEmpty()) return
            tearDownBrowseLocked(manager)
        }
    }

    private fun isSelfServiceName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val advertised = _state.value.advertisedName
        return name == ownServiceName || (advertised.isNotBlank() && name == advertised)
    }

    private fun resolveDiscoveredService(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            registerServiceInfoCallbackApi34(manager, serviceInfo)
        } else {
            enqueueLegacyResolve(manager, serviceInfo, attempt = 0)
        }
    }

    private fun registerServiceInfoCallbackApi34(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val name = serviceInfo.serviceName ?: return
        synchronized(nsdLock) {
            if (discListener == null) return
            // Replace any previous callback for this serviceName so restarts pick up new ports cleanly.
            val prev = infoCallbacks.remove(name) as? NsdManager.ServiceInfoCallback
            if (prev != null) {
                runCatching { manager.unregisterServiceInfoCallback(prev) }
            }
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    synchronized(nsdLock) {
                        if (infoCallbacks[name] === this) infoCallbacks.remove(name)
                    }
                    reject("$name: resolve callback failed (code $errorCode)")
                }

                override fun onServiceUpdated(updated: NsdServiceInfo) {
                    val addrs = updated.hostAddresses
                    handleResolvedService(updated, addrs)
                }

                override fun onServiceLost() {
                    _state.update { st -> st.copy(peers = st.peers.filter { it.serviceName != name }) }
                }

                override fun onServiceInfoCallbackUnregistered() {
                    synchronized(nsdLock) {
                        if (infoCallbacks[name] === this) infoCallbacks.remove(name)
                    }
                }
            }
            infoCallbacks[name] = cb
            try {
                manager.registerServiceInfoCallback(serviceInfo, callbackExecutor, cb)
            } catch (e: Exception) {
                infoCallbacks.remove(name)
                reject("$name: resolve callback rejected (${e.message})")
            }
        }
    }

    private fun unregisterServiceCallback(manager: NsdManager, serviceName: String?) {
        if (serviceName.isNullOrBlank()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val cb = synchronized(nsdLock) { infoCallbacks.remove(serviceName) } as? NsdManager.ServiceInfoCallback
        if (cb != null) {
            runCatching { manager.unregisterServiceInfoCallback(cb) }
        }
    }

    /**
     * Serialized pre-API-34 resolve queue: Android's legacy `NsdManager.resolveService`
     * fails with `FAILURE_ALREADY_ACTIVE` (code 3) when called concurrently or with a
     * shared `ResolveListener` instance. We queue resolves one-by-one with a fresh
     * listener per call.
     */
    @Suppress("DEPRECATION")
    private fun enqueueLegacyResolve(manager: NsdManager, info: NsdServiceInfo, attempt: Int) {
        synchronized(nsdLock) {
            if (discListener == null) return
            // Drop any older queued resolve for the same serviceName.
            pendingResolves.removeAll { it.first.serviceName == info.serviceName }
            pendingResolves.addLast(info to attempt)
            if (!resolveInFlight) {
                drainNextLegacyResolveLocked(manager)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun drainNextLegacyResolveLocked(manager: NsdManager) {
        if (discListener == null) {
            pendingResolves.clear()
            resolveInFlight = false
            return
        }
        val next = pendingResolves.removeFirstOrNull()
        if (next == null) {
            resolveInFlight = false
            return
        }
        resolveInFlight = true
        val (target, attempt) = next
        val freshListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                val transient = errorCode == NsdManager.FAILURE_ALREADY_ACTIVE ||
                    errorCode == NsdManager.FAILURE_INTERNAL_ERROR
                if (transient && attempt < MAX_RESOLVE_RETRIES) {
                    val backoffMs = 250L * (attempt + 1)
                    mainHandler.postDelayed({ enqueueLegacyResolve(manager, info, attempt + 1) }, backoffMs)
                } else {
                    val why = "${info.serviceName}: resolve failed (code $errorCode)"
                    _state.update { st ->
                        st.copy(
                            rejections = (st.rejections + why).distinct().takeLast(8),
                            peers = st.peers.filter { it.serviceName != info.serviceName },
                        )
                    }
                }
                synchronized(nsdLock) { drainNextLegacyResolveLocked(manager) }
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                val primaryHost = info.host
                val primaryAddrs = listOfNotNull(primaryHost)
                if (NsdAddressPicker.pickBestHost(primaryAddrs) != null) {
                    handleResolvedService(info, primaryAddrs)
                    synchronized(nsdLock) { drainNextLegacyResolveLocked(manager) }
                    return
                }
                // Pre-API-34 NsdServiceInfo only returns a single `host`, which can
                // occasionally be an IPv6 link-local `fe80::` or `0.0.0.0` before the
                // IPv4 A record arrives. Drain the queue immediately, then attempt a
                // hostname lookup + delayed re-resolve off the NSD callback thread.
                synchronized(nsdLock) { drainNextLegacyResolveLocked(manager) }
                callbackExecutor.execute {
                    val allAddrs = ArrayList<InetAddress>(primaryAddrs)
                    val hostName = primaryHost?.hostName?.takeIf {
                        it.isNotBlank() && it != primaryHost.hostAddress
                    }
                    if (hostName != null) {
                        runCatching { InetAddress.getAllByName(hostName).toList() }
                            .getOrNull()
                            ?.let { allAddrs.addAll(it) }
                    }
                    val accepted = handleResolvedService(info, allAddrs)
                    if (!accepted && attempt < MAX_RESOLVE_RETRIES) {
                        mainHandler.postDelayed(
                            { enqueueLegacyResolve(manager, target, attempt + 1) },
                            600L * (attempt + 1),
                        )
                    }
                }
            }
        }
        try {
            manager.resolveService(target, freshListener)
        } catch (e: Exception) {
            reject("${target.serviceName}: resolve threw ${e.message}")
            drainNextLegacyResolveLocked(manager)
        }
    }

    private fun handleResolvedService(info: NsdServiceInfo, addresses: List<InetAddress>): Boolean {
        // ---- ENGINE owns the received TXT contract (§18.3 fail-closed) ---
        // ALL attributes go in (foreign keys included); the engine reports
        // what it ignored. A malformed record throws E_PLATFORM_DISCOVERY
        // and the peer is DROPPED, never repaired.
        val svcName = info.serviceName?.takeIf { it.isNotBlank() } ?: return false
        val now = android.os.SystemClock.elapsedRealtime()
        val pairs = NsdTxtPairs.fromAttributes(info.attributes)
        val peer: DiscoveredPeer = try {
            val (txt, ignored) = DiscoveryContract.validate(pairs)
            if (txt.instanceId == instanceId || isSelfServiceName(svcName)) {
                return true // self filtered intentionally; never retry
            }
            if (txt.protocolMajor != abiVersion().major) {
                reject("$svcName: pm=${txt.protocolMajor} != our ${abiVersion().major}")
                return true
            }
            val bestHost = NsdAddressPicker.pickBestHost(addresses)
            if (bestHost == null) {
                // On API 34+, AAAA link-local often arrives before the IPv4 A record;
                // ignore link-local-only snapshots without clobbering a known IPv4 peer.
                reject("$svcName: awaiting routable IPv4 address")
                return false
            }
            val resolvedPort = info.port.takeIf { it in 1..65535 }
                ?: txt.connectionHint.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: 0
            DiscoveredPeer(
                serviceName = svcName,
                instanceId = txt.instanceId,
                protocolMajor = txt.protocolMajor,
                pairingRequired = txt.pairingRequired,
                deviceClass = txt.deviceClass,
                host = bestHost,
                port = resolvedPort,
                validatedAtElapsedMs = now,
                ignoredKeys = ignored,
            )
        } catch (e: CoreException) {
            reject("$svcName: ${Err.name(e.code)} ${e.message}")
            return true
        }

        _state.update { st ->
            val filtered = st.peers.filter { p ->
                val sameService = p.serviceName == peer.serviceName || p.instanceId == peer.instanceId
                // If a peer on the exact same host+class restarted on a NEW ephemeral port
                // with a new random instanceId, drop the old dead-port sighting immediately.
                val staleRestartOnSameHost =
                    peer.port > 0 && p.host == peer.host && p.deviceClass == peer.deviceClass && p.port != peer.port
                val fresh = now - p.validatedAtElapsedMs < PEER_CACHE_TTL_MS
                !sameService && !staleRestartOnSameHost && fresh
            }
            var next = st.copy(peers = (filtered + peer).sortedBy { it.serviceName })
            if (next.firstPeerLatencyMs == null && browseStartedAtElapsedMs != null) {
                next = next.copy(firstPeerLatencyMs = now - browseStartedAtElapsedMs!!)
            }
            next
        }
        return true
    }

    private fun acquireMulticastLockLocked() {
        runCatching {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("carryon-nsd")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        }
    }

    private fun releaseMulticastLockLocked() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }

    private fun reject(why: String) {
        _state.update { st -> st.copy(rejections = (st.rejections + why).distinct().takeLast(8)) }
    }

    @Suppress("DEPRECATION")
    private fun tearDownBrowseLocked(manager: NsdManager) {
        discListener?.let {
            runCatching { manager.stopServiceDiscovery(it) }
            discListener = null
        }
        releaseMulticastLockLocked()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            for (cb in infoCallbacks.values) {
                (cb as? NsdManager.ServiceInfoCallback)?.let {
                    runCatching { manager.unregisterServiceInfoCallback(it) }
                }
            }
            infoCallbacks.clear()
        }
        pendingResolves.clear()
        resolveInFlight = false
        // Clear stale peers so the next browse session discovers only live ports.
        _state.update { it.copy(browsing = false, peers = emptyList()) }
    }

    /** Full teardown of all registration + browsing owners (backward compatible). */
    @Suppress("DEPRECATION")
    fun stop() {
        val manager = nsd ?: return
        synchronized(nsdLock) {
            advertiseOwners.clear()
            browseOwners.clear()
            regListener?.let {
                runCatching { manager.unregisterService(it) }
                regListener = null
                advertisedPort = null
            }
            tearDownBrowseLocked(manager)
            _state.update { DiscoveryState() }
        }
    }

    companion object {
        private const val DEFAULT_OWNER = "default"
        private const val MAX_RESOLVE_RETRIES = 3
    }
}

/**
 * Pure-Kotlin IP address picker & `host:port` formatter for NSD peers (unit-testable
 * on JVM without Android/JNI).
 *
 * Always prefers site-local IPv4 over IPv6 because macOS binds `0.0.0.0:0` (IPv4)
 * and Rust's `ToSocketAddrs` rejects unbracketed IPv6 and `%wlan0` scope suffixes.
 */
object NsdAddressPicker {
    /** Pick the best dialable host string, preferring site-local IPv4, then any
     *  routable IPv4, then non-link-local IPv6. Returns null if only wildcard,
     *  loopback, or link-local IPv6 (`fe80::`) addresses are present. */
    fun pickBestHost(addresses: List<InetAddress>): String? {
        val v4s = addresses.filterIsInstance<Inet4Address>()
            .filter { !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        val siteLocalV4 = v4s.firstOrNull { it.isSiteLocalAddress }
        if (siteLocalV4 != null) return siteLocalV4.hostAddress
        val anyV4 = v4s.firstOrNull()
        if (anyV4 != null) return anyV4.hostAddress

        val v6 = addresses.filterIsInstance<Inet6Address>()
            .firstOrNull { !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        return v6?.hostAddress?.substringBefore('%')
    }

    /** Format `host` + `port` for Rust `TcpStream::connect` (`[ipv6]:port` for IPv6). */
    fun formatHostPort(host: String, port: Int): String {
        val clean = host.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
        if (clean.isEmpty() || port <= 0) return ""
        return if (clean.contains(':')) "[$clean]:$port" else "$clean:$port"
    }
}

/**
 * Pure extraction of DNS-SD TXT attributes into pairs (unit-testable without
 * the engine; the engine does the actual validating). `info.attributes` keys
 * with NULL values are empty-value keys — they pair with "".
 */
object NsdTxtPairs {
    fun fromAttributes(attrs: Map<String, ByteArray?>): List<Pair<String, String>> =
        attrs.entries.map { (k, v) -> k to (v?.toString(Charsets.US_ASCII) ?: "") }

    /** Decode the engine's canonical "[[key,value],...]" pairs JSON. */
    fun decodePairs(pairsJson: String): List<Pair<String, String>> {
        val arr = org.json.JSONArray(pairsJson)
        return List(arr.length()) { i ->
            val pair = arr.getJSONArray(i)
            pair.getString(0) to pair.getString(1)
        }
    }
}
