package com.luma.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.luma.vpn.BuildConfig
import com.luma.vpn.LumaApp
import com.luma.vpn.MainActivity
import com.luma.vpn.R
import io.nekohasekai.libbox.AutoRedirectHandlerRef
import io.nekohasekai.libbox.AutoRedirectSession
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceTypeCellular
import io.nekohasekai.libbox.InterfaceTypeEthernet
import io.nekohasekai.libbox.InterfaceTypeOther
import io.nekohasekai.libbox.InterfaceTypeWIFI
import io.nekohasekai.libbox.InterfaceUpdateListenerRef
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListenerRef
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import io.nekohasekai.libbox.Notification as LibboxNotification
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import io.nekohasekai.libbox.newCommandServer
import io.nekohasekai.libbox.setup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.InetAddress

/**
 * Android VPN service backed by the sing-box-lx core (libbox 1.15).
 * The core runs a TUN inbound; openTun() hands it an established VpnService interface.
 */
class LumaVpnService : VpnService(), PlatformInterface, CommandServerHandler {
    companion object {
        private const val TAG = "LumaVpnService"
        private const val CHANNEL_ID = "luma_vpn_status"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_STOP = VpnController.ACTION_STOP

        @Volatile
        private var libboxReady = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startMutex = Mutex()

    @Volatile
    private var commandServer: CommandServer? = null
    @Volatile
    private var tunFd: ParcelFileDescriptor? = null
    @Volatile
    private var stopping = false

    private var monitorCallback: ConnectivityManager.NetworkCallback? = null
    private var interfaceListener: InterfaceUpdateListenerRef? = null
    private var defaultNetwork: Network? = null
    private var monitorThread: HandlerThread? = null
    @Volatile
    private var myInterfaceName: String? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: VpnController.ACTION_START) {
            ACTION_STOP -> {
                scope.launch { stopInternal() }
                return START_NOT_STICKY
            }

            VpnController.ACTION_START, VpnController.ACTION_RELOAD -> {
                stopping = false
                startInForeground("Подключение…")
                scope.launch { startOrReload() }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun startOrReload() {
        startMutex.withLock {
            if (stopping) return
            val app = application as LumaApp
            val profile = app.repository.selectedProfile()
            if (profile == null) {
                fail("Сначала добавьте профиль или подписку")
                return
            }

            VpnController.update(VpnState.Starting(profile.name))
            updateNotification("Подключение: ${profile.name}")

            val config = try {
                app.repository.configFor(profile)
            } catch (e: Exception) {
                fail(e.message ?: "Не удалось собрать конфигурацию")
                return
            }

            try {
                ensureLibboxSetup()
                val server = commandServer ?: newCommandServer(this, this)?.also {
                    it.start()
                    commandServer = it
                } ?: error("Не удалось запустить ядро VPN")
                server.startOrReloadService(config, OverrideOptions(false, emptyList(), emptyList()))

                if (tunFd == null) {
                    fail("Не удалось создать VPN-интерфейс. Проверьте разрешение VPN.")
                    return
                }
                VpnController.update(VpnState.Connected(profile.name, System.currentTimeMillis()))
                updateNotification("Подключено: ${profile.name}")
            } catch (e: Exception) {
                Log.e(TAG, "VPN start failed", e)
                fail(e.message ?: "Ошибка запуска VPN")
            }
        }
    }

    private fun ensureLibboxSetup() {
        if (libboxReady) return
        val workDir = File(filesDir, "libbox-work").apply { mkdirs() }
        val tempDir = File(cacheDir, "libbox-temp").apply { mkdirs() }
        setup(
            SetupOptions(
                basePath = filesDir.path,
                workingPath = workDir.path,
                tempPath = tempDir.path,
                fixAndroidStack = false,
                commandServerListenPort = 0,
                commandServerSecret = "",
                logMaxLines = 1000L,
                debug = BuildConfig.DEBUG,
                crashReportSource = "",
                appVersion = BuildConfig.VERSION_CODE.toString(),
                appMarketingVersion = BuildConfig.VERSION_NAME,
                oomKillerEnabled = false,
                oomKillerDisabled = true,
                oomMemoryLimit = 0L,
                oomMemoryLimitHeap = false,
                powerReportEnabled = false,
                platformMetadata = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            ),
        )
        libboxReady = true
    }

    private fun closeCore() {
        val server = commandServer ?: return
        commandServer = null
        runCatching { server.closeService() }
        runCatching { server.close() }
    }

    private fun closeTun() {
        val fd = tunFd
        tunFd = null
        runCatching { fd?.close() }
    }

    private fun fail(message: String) {
        Log.e(TAG, "VPN failure: $message")
        stopping = true
        closeTun()
        closeCore()
        VpnController.update(VpnState.Error(message))
        stopForegroundCompat()
        stopSelf()
    }

    private suspend fun stopInternal() {
        startMutex.withLock {
            if (stopping && commandServer == null && tunFd == null) return
            stopping = true
            val state = VpnController.state.value
            val name = (state as? VpnState.Connected)?.profileName
                ?: (state as? VpnState.Starting)?.profileName
                ?: ""
            VpnController.update(VpnState.Stopping(name))
            closeTun()
            closeCore()
            stopForegroundCompat()
            VpnController.update(VpnState.Stopped)
            stopSelf()
        }
    }

    override fun onRevoke() {
        scope.launch { stopInternal() }
    }

    override fun onDestroy() {
        stopping = true
        closeTun()
        closeCore()
        closeMonitor()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // PlatformInterface (called by libbox from Go threads)
    // ------------------------------------------------------------------

    override fun autoDetectInterfaceControl(fd: Int) {
        protect(fd)
    }

    override fun openTun(options: TunOptions): Int {
        synchronized(this) {
            if (prepare(this) != null) error("Нет разрешения Android на VPN")
            closeTun()

            val builder = Builder()
                .setSession("Luma VPN")
                .setMtu(options.mtu)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            for (address in options.inet4Address + options.inet6Address) {
                builder.addAddress(address.address, address.prefix)
            }

            if (options.autoRoute) {
                for (dns in options.dnsServerAddress) builder.addDnsServer(dns)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    addRoutes(builder, options.inet4RouteAddress, options.inet4Address, "0.0.0.0")
                    addRoutes(builder, options.inet6RouteAddress, options.inet6Address, "::")
                    for (route in options.inet4RouteExcludeAddress + options.inet6RouteExcludeAddress) {
                        builder.excludeRoute(IpPrefix(InetAddress.getByName(route.address), route.prefix))
                    }
                } else {
                    for (route in options.inet4RouteRange + options.inet6RouteRange) {
                        builder.addRoute(route.address, route.prefix)
                    }
                }

                for (pkg in options.includePackage) runCatching { builder.addAllowedApplication(pkg) }
                for (pkg in options.excludePackage) runCatching { builder.addDisallowedApplication(pkg) }
            }

            val pfd = builder.establish() ?: error("Android не выдал VPN-интерфейс")
            tunFd = pfd
            return pfd.fd
        }
    }

    private fun addRoutes(builder: Builder, routes: List<RoutePrefix>, addresses: List<RoutePrefix>, defaultRoute: String) {
        if (routes.isNotEmpty()) {
            for (route in routes) builder.addRoute(route.address, route.prefix)
        } else if (addresses.isNotEmpty()) {
            builder.addRoute(defaultRoute, 0)
        }
    }

    override fun getInterfaces(): List<LibboxNetworkInterface> {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val javaInterfaces = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        }.getOrDefault(emptyList())
        val networks = runCatching { cm.allNetworks }.getOrDefault(emptyArray())
        val result = ArrayList<LibboxNetworkInterface>()

        for (network in networks) {
            val props = runCatching { cm.getLinkProperties(network) }.getOrNull() ?: continue
            val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val name = props.interfaceName ?: continue
            if (name == myInterfaceName) continue
            val javaInterface = javaInterfaces.firstOrNull { it.name == name } ?: continue

            val type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> InterfaceTypeWIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> InterfaceTypeCellular
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> InterfaceTypeEthernet
                else -> InterfaceTypeOther
            }

            val addresses = javaInterface.interfaceAddresses.mapNotNull { addr ->
                val host = addr.address.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                "$host/${addr.networkPrefixLength}"
            }
            val dnsServers = props.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') }
            val gateways = props.routes
                .filter { it.destination.prefixLength == 0 }
                .mapNotNull { it.gateway }
                .filterNot { it.isAnyLocalAddress || it.isLinkLocalAddress }
                .mapNotNull { it.hostAddress?.substringBefore('%') }

            var flags = 0
            if (javaInterface.isUp) flags = flags or android.system.OsConstants.IFF_UP or android.system.OsConstants.IFF_RUNNING
            if (javaInterface.isLoopback) flags = flags or android.system.OsConstants.IFF_LOOPBACK
            if (javaInterface.isPointToPoint) flags = flags or android.system.OsConstants.IFF_POINTOPOINT
            if (javaInterface.supportsMulticast()) flags = flags or android.system.OsConstants.IFF_MULTICAST

            result.add(
                LibboxNetworkInterface(
                    javaInterface.index,
                    javaInterface.mtu,
                    name,
                    addresses,
                    flags,
                    type,
                    dnsServers,
                    emptyList(),
                    gateways,
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                ),
            )
        }
        return result
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListenerRef?) {
        closeMonitor()
        interfaceListener = listener
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = notifyDefaultInterface(cm, network)

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (defaultNetwork == network) notifyDefaultInterface(cm, network)
            }

            override fun onLost(network: Network) {
                if (defaultNetwork == network) {
                    defaultNetwork = null
                    LocalResolver.defaultNetwork = null
                    runCatching { interfaceListener?.updateDefaultInterface("", -1, false, false) }
                }
            }
        }
        monitorCallback = callback

        runCatching {
            cm.activeNetwork?.let { active ->
                val caps = cm.getNetworkCapabilities(active)
                if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    defaultNetwork = active
                    LocalResolver.defaultNetwork = active
                }
            }
        }

        // registerDefaultNetworkCallback returns the VPN interface on Android 9+.
        // Ask for the best matching non-VPN network instead (same approach as sing-box for Android).
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
        val thread = HandlerThread("luma-network").apply { start() }
        monitorThread = thread
        val handler = Handler(thread.looper)
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    cm.registerBestMatchingNetworkCallback(request, callback, handler)

                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                    cm.requestNetwork(request, callback, handler)

                else ->
                    cm.registerDefaultNetworkCallback(callback, handler)
            }
        } catch (e: Exception) {
            Log.e(TAG, "default network monitor failed", e)
            closeMonitor()
        }
        defaultNetwork?.let { active -> runCatching { notifyDefaultInterface(cm, active) } }
    }

    private fun notifyDefaultInterface(cm: ConnectivityManager, network: Network) {
        val caps = cm.getNetworkCapabilities(network) ?: return
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
        defaultNetwork = network

        var name: String? = null
        var index = -1
        // Link properties can appear a few milliseconds after onAvailable.
        for (attempt in 0 until 10) {
            if (interfaceListener == null) return
            val props = runCatching { cm.getLinkProperties(network) }.getOrNull()
            val candidate = props?.interfaceName
            if (candidate != null) {
                val candidateIndex = runCatching { java.net.NetworkInterface.getByName(candidate)?.index ?: -1 }.getOrDefault(-1)
                if (candidateIndex >= 0) {
                    name = candidate
                    index = candidateIndex
                    break
                }
            }
            runCatching { Thread.sleep(100) }
        }
        val resolvedName = name ?: return
        LocalResolver.defaultNetwork = network
        val freshCaps = cm.getNetworkCapabilities(network) ?: caps
        val expensive = !freshCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val constrained = !freshCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
        runCatching { interfaceListener?.updateDefaultInterface(resolvedName, index, expensive, constrained) }
    }

    private fun closeMonitor() {
        monitorCallback?.let { callback ->
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback) }
        }
        monitorCallback = null
        interfaceListener = null
        defaultNetwork = null
        LocalResolver.defaultNetwork = null
        monitorThread?.let { runCatching { it.quitSafely() } }
        monitorThread = null
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListenerRef?) {
        closeMonitor()
    }

    override fun registerMyInterface(name: String) {
        myInterfaceName = name
    }

    override fun sendNotification(notification: LibboxNotification) {
        Log.d(TAG, "core notification: ${notification.title}")
    }

    override fun cancelNotification(identifier: String, typeID: Int) {}

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner = throw Exception("findConnectionOwner is not used")

    override fun underNetworkExtension(): Boolean = false
    override fun underAppStore(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun clearDNSCache() {}
    override fun readWIFIState(): WIFIState = WIFIState("", "")
    override fun localDNSTransport(): LocalDNSTransport? = LocalResolver
    override fun startNeighborMonitor(listener: NeighborUpdateListenerRef?) {}
    override fun closeNeighborMonitor(listener: NeighborUpdateListenerRef?) {}
    override fun usePlatformShell(): Boolean = false
    override fun checkPlatformShell() {}
    override fun deviceHostname(): String = "localhost"

    override fun openShellSession(
        user: PlatformUser,
        command: String,
        environ: List<String>,
        term: String,
        rows: Int,
        cols: Int,
    ): ShellSession = throw Exception("shell is not supported")

    override fun readSystemSSHHostKey(): String = throw Exception("SSH is not supported")
    override fun lookupSFTPServer(): String = throw Exception("SFTP is not supported")
    override fun lookupUser(username: String): PlatformUser = throw Exception("users are not supported")
    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true
    override fun usePlatformAutoRedirect(): Boolean = false
    override fun usePlatformBridge(): Boolean = false
    override fun createBridge(options: BridgeOptions): BridgeSession = throw Exception("bridge is not supported")
    override fun createAutoRedirect(content: ByteArray, handler: AutoRedirectHandlerRef?): AutoRedirectSession? = null

    // ------------------------------------------------------------------
    // CommandServerHandler
    // ------------------------------------------------------------------

    override fun serviceStop() {
        scope.launch { stopInternal() }
    }

    override fun serviceReload() {
        scope.launch { startOrReload() }
    }

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus(false, false)
    override fun setSystemProxyEnabled(enabled: Boolean) {}
    override fun triggerNativeCrash() {
        throw RuntimeException("debug crash")
    }

    override fun writeDebugMessage(message: String) {
        Log.d("sing-box", message)
    }

    override fun connectSSHAgent(): Int = -1

    // ------------------------------------------------------------------
    // Foreground notification
    // ------------------------------------------------------------------

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Статус VPN",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Показывает состояние VPN-подключения"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LumaVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentTitle("Luma VPN")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "Отключить", stopIntent)
            .build()
    }

    private fun startInForeground(text: String) {
        val notification = buildNotification(text)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(text)) }
    }

    private fun stopForegroundCompat() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }
}
