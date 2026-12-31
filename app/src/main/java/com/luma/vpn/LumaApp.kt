package com.luma.vpn

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.util.Log
import com.luma.vpn.data.AppRepository
import com.luma.vpn.data.RefreshSummary
import com.luma.vpn.update.SubscriptionWorker
import com.luma.vpn.vpn.VpnController
import com.luma.vpn.vpn.VpnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LumaApp : Application() {
    lateinit var repository: AppRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var networkJob: Job? = null
    private var firstNetworkCallback = true

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository(this)
        SubscriptionWorker.schedule(this)
        registerNetworkMonitor()

        // Event 1: app process started. Update subscriptions that are due.
        appScope.launch {
            runCatching { refreshSubscriptionsInBackground() }
                .onFailure { Log.w("LumaApp", "startup refresh failed", it) }
        }
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (firstNetworkCallback) {
                    firstNetworkCallback = false
                    return
                }
                // Event 2: a network became available (Wi-Fi returned, mobile data switched on).
                networkJob?.cancel()
                networkJob = appScope.launch {
                    delay(2_000)
                    runCatching { refreshSubscriptionsInBackground() }
                        .onFailure { Log.w("LumaApp", "network refresh failed", it) }
                }
            }
        }
        runCatching { cm.registerNetworkCallback(request, callback) }
            .onFailure { Log.w("LumaApp", "network monitor failed", it) }
    }

    /** Refreshes due subscriptions and reloads the active VPN if the selected subscription changed. */
    suspend fun refreshSubscriptionsInBackground(): RefreshSummary {
        val summary = repository.refreshStale()
        if (summary.changedSubscriptionIds.isNotEmpty() && VpnController.state.value is VpnState.Connected) {
            val selectedSub = repository.selectedSubscriptionId()
            if (selectedSub != null && selectedSub in summary.changedSubscriptionIds) {
                runCatching { VpnController.reload(this) }
            }
        }
        return summary
    }
}
