package com.luma.vpn.core

import com.luma.vpn.data.AppRoutingMode
import com.luma.vpn.data.VpnProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Builds a full sing-box configuration with a TUN inbound for Android VPN service. */
object SingBoxConfig {
    private val json = Json { prettyPrint = true }

    private const val LOCAL_DNS_TAG = "dns-local"
    private const val REMOTE_DNS_TAG = "dns-remote"

    fun build(
        profile: VpnProfile,
        routingMode: AppRoutingMode = AppRoutingMode.OFF,
        routingPackages: List<String> = emptyList(),
    ): String {
        val spec = LinkParser.buildProxy(profile.rawLink)
        return json.encodeToString(
            kotlinx.serialization.json.JsonElement.serializer(),
            buildConfig(spec, routingMode, routingPackages),
        )
    }

    fun buildFromLink(link: String): String = json.encodeToString(
        kotlinx.serialization.json.JsonElement.serializer(),
        buildConfig(LinkParser.buildProxy(link), AppRoutingMode.OFF, emptyList()),
    )

    private fun buildConfig(
        spec: ProxySpec,
        routingMode: AppRoutingMode,
        routingPackages: List<String>,
    ) = buildJsonObject {
        putJsonObject("log") {
            put("level", "warn")
            put("timestamp", true)
        }

        putJsonObject("dns") {
            put("servers", buildJsonArray {
                add(buildJsonObject {
                    put("type", "https")
                    put("tag", REMOTE_DNS_TAG)
                    put("server", "1.1.1.1")
                    put("detour", "proxy")
                    put("domain_resolver", LOCAL_DNS_TAG)
                })
                add(buildJsonObject {
                    put("type", "local")
                    put("tag", LOCAL_DNS_TAG)
                })
            })
            put("final", REMOTE_DNS_TAG)
            put("strategy", "prefer_ipv4")
        }

        put("inbounds", buildJsonArray {
            add(buildJsonObject {
                put("type", "tun")
                put("tag", "tun-in")
                put("interface_name", "tun0")
                put("address", buildJsonArray {
                    add(JsonPrimitive("172.19.0.1/30"))
                    add(JsonPrimitive("fdfe:dcba:9876::1/126"))
                })
                put("mtu", 9000)
                put("auto_route", true)
                put("strict_route", true)
                // Per-app routing. Empty lists mean no restriction.
                val packages = routingPackages.distinct()
                if (packages.isNotEmpty()) {
                    if (routingMode == AppRoutingMode.INCLUDE) {
                        put("include_package", buildJsonArray { packages.forEach { add(JsonPrimitive(it)) } })
                    } else if (routingMode == AppRoutingMode.EXCLUDE) {
                        put("exclude_package", buildJsonArray { packages.forEach { add(JsonPrimitive(it)) } })
                    }
                }
                // Keep LAN and link-local networks reachable directly.
                put("route_exclude_address", buildJsonArray {
                    add(JsonPrimitive("10.0.0.0/8"))
                    add(JsonPrimitive("172.16.0.0/12"))
                    add(JsonPrimitive("192.168.0.0/16"))
                    add(JsonPrimitive("169.254.0.0/16"))
                    add(JsonPrimitive("fc00::/7"))
                    add(JsonPrimitive("fe80::/10"))
                })
            })
        })

        if (spec.isEndpoint) {
            put("endpoints", buildJsonArray { add(spec.proxy) })
        }

        put("outbounds", buildJsonArray {
            if (!spec.isEndpoint) add(spec.proxy)
            add(buildJsonObject {
                put("type", "direct")
                put("tag", "direct")
            })
        })

        putJsonObject("route") {
            put("auto_detect_interface", true)
            put("final", "proxy")
            put("default_domain_resolver", LOCAL_DNS_TAG)
            put("rules", buildJsonArray {
                add(buildJsonObject { put("action", "sniff") })
                add(buildJsonObject {
                    put("protocol", "dns")
                    put("action", "hijack-dns")
                })
            })
        }
    }
}
