// Discovers Valetudo robots on the local network via mDNS/DNS-SD (NsdManager, the Android counterpart of
// Bonjour) and resolves their addresses.
// iOS counterpart: Main/RobotDiscovery.swift.

package de.moritzclauss.kyklop.main

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.InetAddress
import java.text.Collator
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A Valetudo robot announced on the network. Valetudo publishes `_valetudo._tcp` with a TXT record containing
 * ID, manufacturer, model and version.
 */
@Serializable
data class DiscoveredRobot(
    /** Service name; unique within a domain. */
    val id: String,
    /** Stable system ID assigned by Valetudo (TXT `id`). */
    val valetudoID: String? = null,
    val friendlyName: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
    val version: String? = null,
    /** Resolved address in the setup format, e.g. `http://192.168.1.50`. */
    val address: String? = null,
) {
    /**
     * Display name: custom name from Valetudo, otherwise manufacturer and model, otherwise the service name.
     */
    val title: String
        get() {
            friendlyName?.let { return it }
            val modelName = listOfNotNull(manufacturer, model).joinToString(" ")
            return modelName.ifEmpty { id }
        }

    /** Model name as a suggestion for the robot name. */
    val modelName: String? get() = model ?: friendlyName

    /** Host part of the resolved address, e.g. for display in the list. */
    val host: String? get() = address?.toHttpUrlOrNull()?.host
}

/**
 * Difference from iOS: Android does not ask for local network access on the first search but through the
 * runtime permission `ACCESS_LOCAL_NETWORK` (Android 17 and later). The UI starts the request; the search
 * only reports [Status.Denied] while the permission is missing.
 */
class RobotDiscovery(context: Context, private val scope: CoroutineScope) {
    /** Overall state of the search. */
    sealed interface Status {
        /** The search has not been started yet. */
        data object Idle : Status
        /** The search is running. */
        data object Searching : Status

        /** Access to the local network was denied. */
        data object Denied : Status

        /** The device is not connected to Wi-Fi or Ethernet. */
        data object NoLocalNetwork : Status
        /** The search failed with the given error. */
        data class Failed(val message: UiText) : Status
    }

    private val appContext = context.applicationContext
    // Fetched lazily so previews work without network services.
    private val nsdManager by lazy { appContext.getSystemService(NsdManager::class.java) }
    private val connectivityManager by lazy { appContext.getSystemService(ConnectivityManager::class.java) }
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)

    /** Current state of the search. */
    var status by mutableStateOf<Status>(Status.Idle); private set
    /** Found robots, sorted by name. */
    var robots by mutableStateOf<List<DiscoveredRobot>>(emptyList()); private set

    /**
     * Set after a few seconds without results so the interface shows "No robots found" instead of an endless
     * search.
     */
    var hasSearchedLongEnough by mutableStateOf(false); private set

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val serviceInfoCallbacks = mutableMapOf<String, NsdManager.ServiceInfoCallback>()
    /** Before Android 14, NsdManager resolves only one service at a time. */
    private val pendingResolves = ArrayDeque<NsdServiceInfo>()
    private var isResolving = false
    private var hasLocalNetwork = true
    private var discoveryError: UiText? = null
    private var searchTimeoutJob: Job? = null
    /** Pending restart after a failed search. */
    private var restartJob: Job? = null

    /** Starts the search. Repeated calls are harmless. */
    fun start() {
        if (discoveryListener != null) return
        discoveryError = null
        startNetworkMonitor()
        startDiscovery()
        restartSearchTimeout()
        updateStatus()
    }

    /** Stops the search. Found robots remain visible until the search restarts. */
    fun stop() {
        stopDiscovery()
        networkCallback?.let { runCatching { connectivityManager.unregisterNetworkCallback(it) } }
        networkCallback = null
        searchTimeoutJob?.cancel()
        restartJob?.cancel()
        status = Status.Idle
    }

    /** Restarts the search and discards all previous results. */
    fun restart() {
        stop()
        robots = emptyList()
        start()
    }

    // Discovery

    private fun startDiscovery() {
        if (!LocalNetworkAccess.isGranted(appContext)) {
            // Without the permission, NsdManager reports no services; the search waits for a restart.
            discoveryListener = IdleListener
            return
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = mainExecutor.execute {
                if (discoveryListener !== this) return@execute
                discoveryListener = null
                discoveryError = UiText.Raw("NsdManager error $errorCode")
                updateStatus()
                scheduleRestart()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) = mainExecutor.execute {
                if (discoveryListener !== this) return@execute
                handleFound(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) = mainExecutor.execute {
                if (discoveryListener !== this) return@execute
                handleLost(serviceInfo.serviceName)
            }
        }
        discoveryListener = listener
        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    /** Stops NsdManager discovery and all running resolutions. */
    private fun stopDiscovery() {
        discoveryListener?.takeIf { it !== IdleListener }?.let { runCatching { nsdManager.stopServiceDiscovery(it) } }
        discoveryListener = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            serviceInfoCallbacks.values.forEach { runCatching { nsdManager.unregisterServiceInfoCallback(it) } }
        }
        serviceInfoCallbacks.clear()
        pendingResolves.clear()
    }

    /** Adds a newly announced service and queues it for resolution. */
    private fun handleFound(serviceInfo: NsdServiceInfo) {
        val name = serviceInfo.serviceName
        if (robots.none { it.id == name }) {
            updateRobots(robots + DiscoveredRobot(id = name))
            searchTimeoutJob?.cancel()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            watch(serviceInfo)
        } else if (pendingResolves.none { it.serviceName == name }) {
            pendingResolves.addLast(serviceInfo)
            resolveNext()
        }
    }

    /** Removes a service that is no longer announced. */
    private fun handleLost(name: String) {
        // Stop resolving services that have disappeared.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            serviceInfoCallbacks.remove(name)?.let { runCatching { nsdManager.unregisterServiceInfoCallback(it) } }
        }
        pendingResolves.removeAll { it.serviceName == name }
        updateRobots(robots.filterNot { it.id == name })
    }

    // Resolution

    /**
     * Starting with Android 14, NsdManager reports address and TXT record continuously, including changes.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun watch(serviceInfo: NsdServiceInfo) {
        val name = serviceInfo.serviceName
        if (serviceInfoCallbacks.containsKey(name)) return
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) = mainExecutor.execute {
                if (serviceInfoCallbacks[name] !== this) return@execute
                apply(serviceInfo, serviceInfo.hostAddresses)
            }
            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        serviceInfoCallbacks[name] = callback
        nsdManager.registerServiceInfoCallback(serviceInfo, mainExecutor, callback)
    }

    /** Resolves the next queued service; the legacy API handles only one at a time. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (isResolving) return
        val next = pendingResolves.removeFirstOrNull() ?: return
        isResolving = true
        nsdManager.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = mainExecutor.execute {
                isResolving = false
                resolveNext()
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) = mainExecutor.execute {
                isResolving = false
                if (discoveryListener != null) apply(serviceInfo, listOfNotNull(serviceInfo.host))
                resolveNext()
            }
        })
    }

    /** Applies the resolved address and TXT record to the matching robot. */
    private fun apply(serviceInfo: NsdServiceInfo, hosts: List<InetAddress>) {
        val name = serviceInfo.serviceName
        if (robots.none { it.id == name }) return
        val txt = serviceInfo.attributes
        fun value(key: String): String? =
            txt[key]?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
        val address = valetudoAddress(hosts, serviceInfo.port)
        updateRobots(
            robots.map { robot ->
                if (robot.id != name) {
                    robot
                } else {
                    DiscoveredRobot(
                        id = name,
                        valetudoID = value("id"),
                        friendlyName = value("name"),
                        manufacturer = value("manufacturer"),
                        model = value("model"),
                        version = value("version"),
                        address = address ?: robot.address,
                    )
                }
            },
        )
    }

    /** Publishes the robot list sorted by display name. */
    private fun updateRobots(updated: List<DiscoveredRobot>) {
        val collator = Collator.getInstance()
        robots = updated.sortedWith { first, second -> collator.compare(first.title, second.title) }
    }

    // Network status

    private fun startNetworkMonitor() {
        if (networkCallback != null) return
        hasLocalNetwork = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork).isLocalNetwork
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
                mainExecutor.execute { updateLocalNetwork(networkCapabilities.isLocalNetwork) }

            override fun onLost(network: Network) = mainExecutor.execute { updateLocalNetwork(false) }
        }
        networkCallback = callback
        connectivityManager.registerDefaultNetworkCallback(callback)
    }

    /** Records whether a Wi-Fi or Ethernet connection exists. */
    private fun updateLocalNetwork(value: Boolean) {
        if (networkCallback == null) return
        val hadLocalNetwork = hasLocalNetwork
        hasLocalNetwork = value
        if (hasLocalNetwork && !hadLocalNetwork) restartSearchTimeout()
        updateStatus()
    }

    private val NetworkCapabilities?.isLocalNetwork: Boolean
        get() = this != null && (
            hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            )

    /** Derives the overall status; a missing permission or network takes precedence over search errors. */
    private fun updateStatus() {
        status = when {
            discoveryListener == null && discoveryError == null -> Status.Idle
            !LocalNetworkAccess.isGranted(appContext) -> Status.Denied
            !hasLocalNetwork -> Status.NoLocalNetwork
            discoveryError != null -> Status.Failed(discoveryError!!)
            else -> Status.Searching
        }
    }

    /** Restarts the timer after which an empty search counts as finished. */
    private fun restartSearchTimeout() {
        searchTimeoutJob?.cancel()
        hasSearchedLongEnough = false
        searchTimeoutJob = scope.launch {
            delay(6.seconds)
            hasSearchedLongEnough = true
        }
    }

    /** A failed search does not recover by itself; restart after a short pause. */
    private fun scheduleRestart() {
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(3.seconds)
            stopDiscovery()
            discoveryError = null
            startDiscovery()
            updateStatus()
        }
    }

    /** Placeholder while the search waits for a restart without the permission. */
    private object IdleListener : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) = Unit
        override fun onDiscoveryStopped(serviceType: String) = Unit
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onServiceFound(serviceInfo: NsdServiceInfo) = Unit
        override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
    }

    companion object {
        private const val SERVICE_TYPE = "_valetudo._tcp"

        /**
         * Address in the setup format; port 80 is omitted as in manual entry. Unlike IPv6 link-local
         * addresses, an IPv4 address stays valid without an interface scope and is readable for users.
         */
        internal fun valetudoAddress(hosts: List<InetAddress>, port: Int): String? {
            val host = hosts.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress ?: return null
            return if (port == 80) "http://$host" else "http://$host:$port"
        }
    }
}
