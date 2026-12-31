package com.luma.vpn.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VpnState {
    data object Stopped : VpnState
    data class Starting(val profileName: String) : VpnState
    data class Connected(val profileName: String, val since: Long = System.currentTimeMillis()) : VpnState
    data class Stopping(val profileName: String = "") : VpnState
    data class Error(val message: String) : VpnState
}

/** Starts/stops the VPN service and exposes its status to the UI. */
object VpnController {
    const val ACTION_START = "com.luma.vpn.action.START"
    const val ACTION_RELOAD = "com.luma.vpn.action.RELOAD"
    const val ACTION_STOP = "com.luma.vpn.action.STOP"

    private val _state = MutableStateFlow<VpnState>(VpnState.Stopped)
    val state: StateFlow<VpnState> = _state.asStateFlow()

    internal fun update(state: VpnState) {
        _state.value = state
    }

    val isActive: Boolean
        get() = _state.value is VpnState.Connected || _state.value is VpnState.Starting

    fun start(context: Context) {
        launch(context, ACTION_START)
    }

    /** Reconnects with the currently selected profile. */
    fun reload(context: Context) {
        if (_state.value !is VpnState.Connected) return
        launch(context, ACTION_RELOAD)
    }

    fun stop(context: Context) {
        try {
            context.startService(Intent(context, LumaVpnService::class.java).setAction(ACTION_STOP))
        } catch (_: Exception) {
            _state.value = VpnState.Stopped
        }
    }

    private fun launch(context: Context, action: String) {
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, LumaVpnService::class.java).setAction(action),
            )
        } catch (e: Exception) {
            _state.value = VpnState.Error(e.message ?: "Не удалось запустить VPN")
        }
    }
}
