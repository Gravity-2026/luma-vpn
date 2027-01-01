package com.luma.vpn.data

import kotlinx.serialization.Serializable

@Serializable
data class VpnProfile(
    val id: String,
    val name: String,
    /** Protocol key: vless, vmess, trojan, shadowsocks, hysteria2, hysteria, tuic, wireguard, amneziawg, masque. */
    val protocolKey: String,
    val server: String,
    val port: Int,
    /** Original share link, or vpn://<base64url conf> for WireGuard / AmneziaWG configs. */
    val rawLink: String,
    val subscriptionId: String? = null,
    val subscriptionName: String? = null,
    val sortIndex: Int = 0,
    val createdAt: Long = 0L,
) {
    val protocolLabel: String
        get() = protocolLabels[protocolKey] ?: protocolKey.uppercase()

    companion object {
        val protocolLabels = mapOf(
            "vless" to "VLESS",
            "vmess" to "VMess",
            "trojan" to "Trojan",
            "shadowsocks" to "Shadowsocks",
            "hysteria2" to "Hysteria2",
            "hysteria" to "Hysteria",
            "tuic" to "TUIC v5",
            "wireguard" to "WireGuard",
            "amneziawg" to "AmneziaWG",
            "masque" to "MASQUE",
        )
    }
}

@Serializable
data class Subscription(
    val id: String,
    val name: String,
    val url: String,
    val profileIds: List<String> = emptyList(),
    val lastUpdated: Long = 0L,
    val updateIntervalHours: Int = 12,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireAt: Long = 0L,
    val supportUrl: String = "",
    val webPageUrl: String = "",
    val announce: String = "",
    val lastError: String? = null,
) {
    val isUnlimited: Boolean get() = totalBytes <= 0L
    val isExpired: Boolean get() = expireAt > 0L && expireAt * 1000L < System.currentTimeMillis()
}

@Serializable
enum class ThemeMode { WHITE, BLACK, CUTE }

/** How apps use the VPN. OFF: all apps. EXCLUDE: selected apps go direct. INCLUDE: only selected apps use VPN. */
@Serializable
enum class AppRoutingMode { OFF, EXCLUDE, INCLUDE }

@Serializable
data class AppState(
    val profiles: List<VpnProfile> = emptyList(),
    val subscriptions: List<Subscription> = emptyList(),
    val selectedProfileId: String? = null,
    val theme: ThemeMode = ThemeMode.WHITE,
    val appRoutingMode: AppRoutingMode = AppRoutingMode.OFF,
    val appRoutingPackages: List<String> = emptyList(),
) {
    fun profile(id: String?): VpnProfile? = profiles.firstOrNull { it.id == id }
    fun subscription(id: String?): Subscription? = subscriptions.firstOrNull { it.id == id }
    fun profilesOf(subscriptionId: String): List<VpnProfile> =
        profiles.filter { it.subscriptionId == subscriptionId }.sortedBy { it.sortIndex }
}

data class ImportOutcome(
    val ok: Boolean,
    val message: String,
    val firstProfileId: String? = null,
    val subscriptionId: String? = null,
)

data class RefreshSummary(
    val updated: Int = 0,
    val failed: Int = 0,
    val changedSubscriptionIds: Set<String> = emptySet(),
    val messages: List<String> = emptyList(),
)

data class RefreshOutcome(
    val ok: Boolean,
    val message: String,
    val changed: Boolean = false,
    val subscriptionId: String? = null,
)
