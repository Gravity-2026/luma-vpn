package com.luma.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luma.vpn.LumaApp
import com.luma.vpn.data.AppRoutingMode
import com.luma.vpn.data.AppState
import com.luma.vpn.data.ImportOutcome
import com.luma.vpn.data.RefreshSummary
import com.luma.vpn.data.ThemeMode
import com.luma.vpn.vpn.VpnController
import com.luma.vpn.vpn.VpnState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LumaApp
    val repository = app.repository

    val state: StateFlow<AppState> = repository.state
    val vpnState: StateFlow<VpnState> = VpnController.state

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())
    val refreshing: StateFlow<Set<String>> = _refreshing.asStateFlow()

    private val messagesChannel = Channel<String>(Channel.BUFFERED)
    val messages = messagesChannel.receiveAsFlow()

    private val foregroundRefreshRunning = AtomicBoolean(false)

    fun emitMessage(text: String) {
        messagesChannel.trySend(text)
    }

    fun setTheme(theme: ThemeMode) {
        viewModelScope.launch { repository.setTheme(theme) }
    }

    fun setAppRouting(mode: AppRoutingMode, packages: List<String>) {
        viewModelScope.launch {
            repository.setAppRouting(mode, packages)
            if (VpnController.state.value is VpnState.Connected) {
                VpnController.reload(app)
            }
        }
    }

    fun importText(text: String, onResult: ((ImportOutcome) -> Unit)? = null) {
        if (_busy.value) {
            onResult?.invoke(ImportOutcome(false, "Дождитесь окончания загрузки"))
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val outcome = try {
                repository.importText(text)
            } catch (e: Exception) {
                ImportOutcome(false, e.message?.ifBlank { "Не удалось добавить" } ?: "Не удалось добавить")
            } finally {
                _busy.value = false
            }
            emitMessage(outcome.message)
            if (outcome.ok && VpnController.state.value is VpnState.Connected) {
                VpnController.reload(app)
            }
            onResult?.invoke(outcome)
        }
    }

    fun refreshSubscription(id: String, announce: Boolean = true) {
        if (id in _refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = _refreshing.value + id
            val outcome = try {
                repository.refreshSubscription(id, force = true)
            } catch (e: Exception) {
                com.luma.vpn.data.RefreshOutcome(false, com.luma.vpn.data.SubscriptionFetcher.describeError(e), subscriptionId = id)
            } finally {
                _refreshing.value = _refreshing.value - id
            }
            if (announce || !outcome.ok) emitMessage(outcome.message)
            reloadIfSelectedChanged(outcome.changed, id)
        }
    }

    fun refreshSelected() {
        val subId = repository.selectedSubscriptionId()
        if (subId == null) {
            emitMessage("Выбранный профиль не относится к подписке")
            return
        }
        refreshSubscription(subId, announce = true)
    }

    /** Event: app came to foreground. Refreshes due / failed subscriptions silently. */
    fun onAppForeground() {
        if (repository.state.value.subscriptions.isEmpty()) return
        if (!foregroundRefreshRunning.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val summary: RefreshSummary = repository.refreshStale()
                if (summary.failed > 0) {
                    emitMessage("Не удалось обновить подписок: ${summary.failed}")
                }
                summary.changedSubscriptionIds.forEach { subId -> reloadIfSelectedChanged(true, subId) }
            } catch (_: Exception) {
                // Silent background refresh.
            } finally {
                foregroundRefreshRunning.set(false)
            }
        }
    }

    private fun reloadIfSelectedChanged(changed: Boolean, subId: String) {
        if (!changed) return
        if (VpnController.state.value !is VpnState.Connected) return
        if (repository.selectedSubscriptionId() == subId) {
            VpnController.reload(app)
        }
    }

    fun selectProfile(id: String, onDone: () -> Unit) {
        // Tapping the already selected profile must not reconnect the VPN.
        if (repository.state.value.selectedProfileId == id) {
            onDone()
            return
        }
        viewModelScope.launch {
            repository.selectProfile(id)
            if (VpnController.state.value is VpnState.Connected) {
                VpnController.reload(app)
            }
            onDone()
        }
    }

    fun deleteProfile(id: String) {
        viewModelScope.launch {
            val wasConnected = VpnController.state.value is VpnState.Connected
            val wasSelected = repository.state.value.selectedProfileId == id
            repository.deleteProfile(id)
            reloadAfterRemoval(wasConnected, wasSelected)
            emitMessage("Профиль удалён")
        }
    }

    fun deleteSubscription(id: String) {
        viewModelScope.launch {
            val wasConnected = VpnController.state.value is VpnState.Connected
            val selectedWasInSub = repository.selectedSubscriptionId() == id
            repository.deleteSubscription(id)
            reloadAfterRemoval(wasConnected, selectedWasInSub)
            emitMessage("Подписка удалена")
        }
    }

    private fun reloadAfterRemoval(wasConnected: Boolean, selectedWasRemoved: Boolean) {
        if (!wasConnected || !selectedWasRemoved) return
        if (repository.state.value.selectedProfileId != null) VpnController.reload(app)
        else VpnController.stop(app)
    }
}
