package com.luma.vpn.core

import com.luma.vpn.data.VpnProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLDecoder
import java.util.Base64
import java.util.Locale

class LinkParseException(message: String) : Exception(message)

/** A parsed proxy, ready to be inserted into a sing-box config. */
data class ProxySpec(
    val proxy: JsonObject,
    val isEndpoint: Boolean,
    val protocolKey: String,
    val name: String,
    val server: String,
    val port: Int,
)

/**
 * Converts 3x-ui share links (vless, vmess, trojan, ss, hysteria2/hy2, hysteria,
 * tuic, wireguard, masque, vpn://awg-conf) into sing-box / sing-box-lx outbounds.
 */
object LinkParser {
    private val SUPPORTED = listOf(
        "vless", "vmess", "trojan", "ss", "hysteria2", "hy2", "hysteria",
        "tuic", "wireguard", "wg", "masque", "vpn",
    )

    fun isSubscriptionUrl(text: String): Boolean {
        val t = text.trim()
        return t.startsWith("http://", true) || t.startsWith("https://", true)
    }

    /**
     * Turns clipboard / QR / subscription body into a flat list of share links.
     * Accepts plain links, a base64-encoded link list, or a raw WireGuard/AmneziaWG config.
     */
    fun extractLinks(text: String): List<String> {
        val trimmed = text.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) throw LinkParseException("Текст пустой")

        if (trimmed.contains("[Interface]", ignoreCase = true)) return listOf(trimmed)

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            throw LinkParseException("JSON-конфиги не поддерживаются. Нужна ссылка или Base64-подписка.")
        }

        val direct = splitLines(trimmed)
        if (direct.any { looksLikeLink(it) }) {
            val links = direct.filter { it.isNotBlank() }
            if (links.any { !looksLikeLink(it) && !it.startsWith("#") }) {
                // Keep lines that look like links; other lines can be comments or garbage.
                return links.filter { looksLikeLink(it) }
            }
            return links
        }

        val decoded = decodeBase64Text(trimmed)
        if (decoded != null) {
            val decodedTrim = decoded.trim().removePrefix("\uFEFF")
            if (decodedTrim.contains("[Interface]", ignoreCase = true)) return listOf(decodedTrim)
            val lines = splitLines(decodedTrim).filter { it.isNotBlank() }
            if (lines.any { looksLikeLink(it) }) return lines
        }

        throw LinkParseException("Это не ссылка на профиль и не подписка")
    }

    fun parseLink(
        link: String,
        id: String,
        subscriptionId: String? = null,
        subscriptionName: String? = null,
        sortIndex: Int = 0,
        fallbackName: String? = null,
    ): VpnProfile {
        val spec = buildProxy(link)
        return VpnProfile(
            id = id,
            name = spec.name.ifBlank { fallbackName ?: "${labelOf(spec.protocolKey)} ${spec.server}:${spec.port}" },
            protocolKey = spec.protocolKey,
            server = spec.server,
            port = spec.port,
            rawLink = link.trim(),
            subscriptionId = subscriptionId,
            subscriptionName = subscriptionName,
            sortIndex = sortIndex,
            createdAt = System.currentTimeMillis(),
        )
    }

    fun parseRawConfig(rawConf: String, id: String): VpnProfile {
        val spec = buildProxy(rawConf)
        return VpnProfile(
            id = id,
            name = spec.name.ifBlank { "${labelOf(spec.protocolKey)} ${spec.server}:${spec.port}" },
            protocolKey = spec.protocolKey,
            server = spec.server,
            port = spec.port,
            rawLink = "vpn://" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(rawConf.trim().toByteArray(Charsets.UTF_8)),
            createdAt = System.currentTimeMillis(),
        )
    }

    fun buildProxy(rawInput: String): ProxySpec {
        val raw = rawInput.trim().removePrefix("\uFEFF")
        if (raw.isEmpty()) throw LinkParseException("Пустая ссылка")

        if (raw.contains("[Interface]", ignoreCase = true)) {
            return buildFromWgConf(raw)
        }

        val scheme = raw.substringBefore("://", "").lowercase(Locale.US)
        if (scheme.isEmpty()) throw LinkParseException("Не удалось распознать ссылку")
        if (scheme !in SUPPORTED) {
            throw LinkParseException(unsupportedSchemeMessage(scheme))
        }

        return when (scheme) {
            "vless" -> buildVless(raw)
            "vmess" -> buildVmess(raw)
            "trojan" -> buildTrojan(raw)
            "ss" -> buildShadowsocks(raw)
            "hysteria2", "hy2" -> buildHysteria2(raw)
            "hysteria" -> buildHysteria1(raw)
            "tuic" -> buildTuic(raw)
            "wireguard", "wg" -> buildWireguardLink(raw)
            "masque" -> buildMasque(raw)
            "vpn" -> buildAmneziaVpnLink(raw)
            else -> throw LinkParseException(unsupportedSchemeMessage(scheme))
        }
    }

    private fun unsupportedSchemeMessage(scheme: String): String = when (scheme) {
        "tg" -> "MTProto — это прокси для Telegram, а не VPN. Он не поддерживается."
        "http", "https" -> "HTTP-ссылки открываются как подписки, а не как профили."
        "socks", "socks5" -> "SOCKS-профили не входят в подписки 3x-ui и пока не поддерживаются."
        else -> "Протокол «$scheme» не поддерживается"
    }

    fun labelOf(key: String): String = VpnProfile.protocolLabels[key] ?: key.uppercase()

    // ---------------------------------------------------------------------
    // VLESS / Trojan
    // ---------------------------------------------------------------------

    private fun buildVless(link: String): ProxySpec {
        val u = parseUserInfoLink(link)
        val q = u.query
        if (u.credential.isBlank()) throw LinkParseException("Во VLESS-ссылке нет UUID")

        val network = q["type"]?.ifBlank { null } ?: q["net"]?.ifBlank { null } ?: "tcp"
        val security = q["security"]?.lowercase(Locale.US)?.ifBlank { null } ?: "none"
        val transport = buildTransport(
            TransportInput(
                network = network,
                host = q["host"],
                path = q["path"],
                serviceName = q["serviceName"],
                mode = q["mode"],
                headerType = q["headerType"],
                earlyData = q["ed"],
                earlyDataHeader = q["eh"],
                extra = q["extra"],
                xPadding = q["x_padding_bytes"],
            ),
            protocol = "VLESS",
        )
        val tls = buildTls(security, q, defaultSni = u.host, hostFallback = q["host"])

        val proxy = buildJsonObject {
            put("type", "vless")
            put("tag", "proxy")
            put("server", u.host)
            put("server_port", u.port)
            put("uuid", u.credential)
            val flow = q["flow"]?.ifBlank { null }
            if (flow != null) put("flow", flow)
            val encryption = q["encryption"]?.ifBlank { null }
            if (encryption != null && encryption != "none") put("encryption", encryption)
            put("packet_encoding", "xudp")
            if (tls != null) put("tls", tls)
            if (transport != null) put("transport", transport)
        }
        return ProxySpec(proxy, false, "vless", u.name, u.host, u.port)
    }

    private fun buildTrojan(link: String): ProxySpec {
        val u = parseUserInfoLink(link)
        val q = u.query
        if (u.credential.isBlank()) throw LinkParseException("В Trojan-ссылке нет пароля")

        val network = q["type"]?.ifBlank { null } ?: q["net"]?.ifBlank { null } ?: "tcp"
        val security = q["security"]?.lowercase(Locale.US)?.ifBlank { null } ?: "tls"
        val transport = buildTransport(
            TransportInput(
                network = network,
                host = q["host"],
                path = q["path"],
                serviceName = q["serviceName"],
                mode = q["mode"],
                headerType = q["headerType"],
                earlyData = q["ed"],
                earlyDataHeader = q["eh"],
                extra = q["extra"],
                xPadding = q["x_padding_bytes"],
            ),
            protocol = "Trojan",
        )
        val tls = buildTls(
            security = security,
            q = q,
            defaultSni = u.host,
            hostFallback = q["host"],
            forceEnabled = security != "none",
        )

        val proxy = buildJsonObject {
            put("type", "trojan")
            put("tag", "proxy")
            put("server", u.host)
            put("server_port", u.port)
            put("password", u.credential)
            if (tls != null) put("tls", tls)
            if (transport != null) put("transport", transport)
        }
        return ProxySpec(proxy, false, "trojan", u.name, u.host, u.port)
    }

    // ---------------------------------------------------------------------
    // VMess
    // ---------------------------------------------------------------------

    private fun buildVmess(link: String): ProxySpec {
        val payload = link.substringAfter("://").substringBefore("#").trim()
        val decoded = decodeBase64Text(payload)
            ?: throw LinkParseException("VMess-ссылка повреждена: нет Base64")
        val obj = runCatching { Json.parseToJsonElement(decoded).jsonObject }
            .getOrElse { throw LinkParseException("VMess-ссылка повреждена: нет JSON") }

        fun str(key: String): String = obj[key].let { el ->
            if (el == null || el is JsonNull) "" else (el as? JsonPrimitive)?.contentOrNull ?: ""
        }

        val host = str("add").ifBlank { throw LinkParseException("В VMess-ссылке нет адреса") }
        val port = str("port").toIntOrNull() ?: throw LinkParseException("В VMess-ссылке нет порта")
        val uuid = str("id").ifBlank { throw LinkParseException("В VMess-ссылке нет UUID") }
        val name = str("ps")
        val network = str("net").ifBlank { "tcp" }
        val headerType = str("type").ifBlank { null }
        val tlsMode = str("tls").lowercase(Locale.US)
        val security = str("security").ifBlank { str("scy") }
        val hostHeader = str("host").ifBlank { null }
        val path = str("path").ifBlank { null }

        val transport = buildTransport(
            TransportInput(
                network = network,
                host = hostHeader,
                path = path,
                serviceName = if (network == "grpc") path else null,
                mode = str("mode").ifBlank { if (network == "xhttp") headerType else null },
                headerType = if (network == "tcp") headerType else null,
                extra = obj["extra"]?.let { el -> if (el is JsonPrimitive) el.contentOrNull else el?.toString() },
                xPadding = str("x_padding_bytes").ifBlank { null },
            ),
            protocol = "VMess",
        )

        val tlsQuery = mutableMapOf<String, String>()
        if (tlsMode == "tls") tlsQuery["security"] = "tls"
        str("sni").ifBlank { null }?.let { tlsQuery["sni"] = it }
        str("alpn").ifBlank { null }?.let { tlsQuery["alpn"] = it }
        str("fp").ifBlank { null }?.let { tlsQuery["fp"] = it }
        if (str("allowInsecure") == "1" || str("insecure") == "1") tlsQuery["allowInsecure"] = "1"
        val tls = if (tlsMode == "tls") {
            buildTls("tls", tlsQuery, defaultSni = host, hostFallback = hostHeader, forceEnabled = true)
        } else null

        val proxy = buildJsonObject {
            put("type", "vmess")
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)
            put("uuid", uuid)
            put("security", security.ifBlank { "auto" })
            val alterId = str("aid").toIntOrNull() ?: 0
            if (alterId > 0) put("alter_id", alterId)
            put("packet_encoding", "xudp")
            if (tls != null) put("tls", tls)
            if (transport != null) put("transport", transport)
        }
        return ProxySpec(proxy, false, "vmess", name, host, port)
    }

    // ---------------------------------------------------------------------
    // Shadowsocks
    // ---------------------------------------------------------------------

    private fun buildShadowsocks(link: String): ProxySpec {
        val afterScheme = link.substringAfter("://")
        val rawName = afterScheme.substringAfter('#', "")
        val name = pctDecode(rawName)
        val noFragment = afterScheme.substringBefore('#')
        val queryIndex = noFragment.indexOf('?')
        val queryStr = if (queryIndex >= 0) noFragment.substring(queryIndex + 1) else ""
        val beforeQuery = if (queryIndex >= 0) noFragment.substring(0, queryIndex) else noFragment
        val q = parseQuery(queryStr)

        val at = beforeQuery.lastIndexOf('@')
        val credential: String
        val hostPort: String
        if (at >= 0) {
            val userinfo = beforeQuery.substring(0, at).trimEnd('/')
            hostPort = beforeQuery.substring(at + 1).trimEnd('/')
            credential = if (userinfo.contains(':')) pctDecode(userinfo) else {
                decodeBase64Text(userinfo) ?: throw LinkParseException("Shadowsocks: повреждён логин")
            }
        } else {
            val decoded = decodeBase64Text(beforeQuery.trimEnd('/'))
                ?: throw LinkParseException("Shadowsocks: повреждённая ссылка (нужен Base64)")
            val dAt = decoded.lastIndexOf('@')
            if (dAt < 0) throw LinkParseException("Shadowsocks: нет адреса сервера")
            credential = decoded.substring(0, dAt)
            hostPort = decoded.substring(dAt + 1)
        }

        val colon = credential.indexOf(':')
        if (colon <= 0) throw LinkParseException("Shadowsocks: нет метода шифрования")
        val method = credential.substring(0, colon)
        val password = credential.substring(colon + 1)
        val (host, port) = parseHostPort(hostPort)

        val pluginRaw = q["plugin"]?.ifBlank { null }
        var pluginName: String? = null
        var pluginOpts: String? = null
        if (pluginRaw != null) {
            val parts = pluginRaw.split(';').filter { it.isNotBlank() }
            pluginName = parts.firstOrNull()?.let { p ->
                when (p) {
                    "simple-obfs" -> "obfs-local"
                    else -> p
                }
            }
            pluginOpts = parts.drop(1).joinToString(";").ifBlank { null }
        }

        val proxy = buildJsonObject {
            put("type", "shadowsocks")
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)
            put("method", method)
            put("password", password)
            if (pluginName != null) {
                put("plugin", pluginName)
                if (pluginOpts != null) put("plugin_opts", pluginOpts)
            }
        }
        return ProxySpec(proxy, false, "shadowsocks", name, host, port)
    }

    // ---------------------------------------------------------------------
    // Hysteria2 / Hysteria v1
    // ---------------------------------------------------------------------

    private fun buildHysteria2(link: String): ProxySpec {
        val u = parseUserInfoLink(link)
        val q = u.query
        val auth = u.credential

        val tls = buildJsonObject {
            put("enabled", true)
            put("server_name", q["sni"]?.ifBlank { null } ?: q["peer"]?.ifBlank { null } ?: u.host)
            if (isTrue(q["insecure"]) || isTrue(q["allowInsecure"])) put("insecure", true)
            val alpn = splitCsv(q["alpn"])
            if (alpn.isNotEmpty()) put("alpn", JsonArray(alpn.map { JsonPrimitive(it) }))
            val pins = splitCsv(q["pinSHA256"])
            if (pins.isNotEmpty()) {
                put("certificate_public_key_sha256", JsonArray(pins.map { JsonPrimitive(it) }))
            }
        }

        val proxy = buildJsonObject {
            put("type", "hysteria2")
            put("tag", "proxy")
            put("server", u.host)
            put("server_port", u.port)
            if (auth.isNotBlank()) put("password", auth)

            val obfs = q["obfs"]?.lowercase(Locale.US)?.ifBlank { null }
            if (obfs != null) {
                if (obfs != "salamander") {
                    throw LinkParseException("Hysteria2: тип маскировки «$obfs» не поддерживается (нужен salamander)")
                }
                val pw = q["obfs-password"].orEmpty()
                if (pw.isBlank()) throw LinkParseException("Hysteria2: нет пароля obfs")
                put("obfs", buildJsonObject {
                    put("type", "salamander")
                    put("password", pw)
                })
            }

            val ports = parsePortHopping(q["mport"])
            if (ports.isNotEmpty()) {
                put("server_ports", JsonArray(ports.map { JsonPrimitive(it) }))
            }
            put("tls", tls)
        }
        return ProxySpec(proxy, false, "hysteria2", u.name, u.host, u.port)
    }

    private fun buildHysteria1(link: String): ProxySpec {
        val u = parseUserInfoLink(link)
        val q = u.query
        val auth = u.credential.ifBlank { q["auth"].orEmpty() }

        val tls = buildJsonObject {
            put("enabled", true)
            put("server_name", q["peer"]?.ifBlank { null } ?: q["sni"]?.ifBlank { null } ?: u.host)
            if (isTrue(q["insecure"]) || isTrue(q["allowInsecure"])) put("insecure", true)
            val alpn = splitCsv(q["alpn"])
            if (alpn.isNotEmpty()) put("alpn", JsonArray(alpn.map { JsonPrimitive(it) }))
        }

        val proxy = buildJsonObject {
            put("type", "hysteria")
            put("tag", "proxy")
            put("server", u.host)
            put("server_port", u.port)
            put("up_mbps", q["upmbps"]?.toIntOrNull() ?: 100)
            put("down_mbps", q["downmbps"]?.toIntOrNull() ?: 100)
            if (auth.isNotBlank()) put("auth_str", auth)
            // Hysteria v1 "obfs" in sing-box is the obfuscation password, not its type name.
            val obfsParam = q["obfsParam"]?.ifBlank { null }
                ?: q["obfs-password"]?.ifBlank { null }
                ?: q["obfs"]?.ifBlank { null }?.takeIf { it != "xplus" && it != "salamander" }
            if (obfsParam != null) put("obfs", obfsParam)
            val ports = parsePortHopping(q["mport"])
            if (ports.isNotEmpty()) put("server_ports", JsonArray(ports.map { JsonPrimitive(it) }))
            put("tls", tls)
        }
        return ProxySpec(proxy, false, "hysteria", u.name, u.host, u.port)
    }

    // ---------------------------------------------------------------------
    // TUIC v5
    // ---------------------------------------------------------------------

    private fun buildTuic(link: String): ProxySpec {
        val u = parseUserInfoLink(link)
        val q = u.query
        val ui = u.credential
        val separator = ui.indexOf(':')
        if (separator <= 0) throw LinkParseException("TUIC: нужен формат uuid:password")
        val uuid = ui.substring(0, separator)
        val password = ui.substring(separator + 1)
        if (password.isEmpty()) throw LinkParseException("TUIC: нет пароля")

        val tls = buildJsonObject {
            put("enabled", true)
            put("server_name", q["sni"]?.ifBlank { null } ?: u.host)
            val alpn = splitCsv(q["alpn"]).ifEmpty { listOf("h3") }
            put("alpn", JsonArray(alpn.map { JsonPrimitive(it) }))
            if (isTrue(q["allow_insecure"]) || isTrue(q["allowInsecure"]) || isTrue(q["insecure"])) {
                put("insecure", true)
            }
        }

        val proxy = buildJsonObject {
            put("type", "tuic")
            put("tag", "proxy")
            put("server", u.host)
            put("server_port", u.port)
            put("uuid", uuid)
            put("password", password)
            put("congestion_control", q["congestion_control"]?.ifBlank { null } ?: "bbr")
            put("udp_relay_mode", q["udp_relay_mode"]?.ifBlank { null } ?: "native")
            if (isTrue(q["zero_rtt_handshake"])) put("zero_rtt_handshake", true)
            put("tls", tls)
        }
        return ProxySpec(proxy, false, "tuic", u.name, u.host, u.port)
    }

    // ---------------------------------------------------------------------
    // MASQUE (3x-ui / v2rayNG masque:// form)
    // ---------------------------------------------------------------------

    private fun buildMasque(link: String): ProxySpec {
        val u = parseUserInfoLink(link, allowEmptyUserInfo = true)
        val q = u.query
        val headers = parseMasqueHeaders(q["headers"])

        var username = q["username"]?.ifBlank { null }
        var password = q["password"]?.ifBlank { null }
        val authorization = headers.entries.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }?.value
        if (authorization != null) {
            if (!authorization.startsWith("Basic ", ignoreCase = true)) {
                throw LinkParseException("MASQUE: заголовок Authorization должен использовать Basic")
            }
            val decoded = decodeBase64Text(authorization.substring(6))
                ?: throw LinkParseException("MASQUE: не удалось декодировать логин и пароль")
            val separator = decoded.indexOf(':')
            if (separator <= 0) throw LinkParseException("MASQUE: в заголовке Authorization нет логина и пароля")
            username = decoded.substring(0, separator)
            password = decoded.substring(separator + 1)
        }

        val alpn = splitCsv(q["alpn"]).map { it.lowercase(Locale.US) }
        val useH2 = "h2" in alpn && "h3" !in alpn

        val endpoint = buildJsonObject {
            put("type", "masque-client")
            put("tag", "proxy")
            put("server", u.host)
            put("server_port", u.port)
            put("path", q["path"]?.ifBlank { null } ?: "/.well-known/masque/ip/*/*/")
            if (useH2) {
                put("version", 2)
            } else if ("h3" in alpn) {
                put("version", 3)
            }
            if (username != null) put("username", username)
            if (password != null) put("password", password)

            val extraHeaders = headers.filterKeys { !it.equals("Authorization", ignoreCase = true) }
            if (extraHeaders.isNotEmpty()) {
                put("headers", buildJsonObject { for ((k, v) in extraHeaders) put(k, v) })
            }

            val tls = buildJsonObject {
                put("enabled", true)
                put("server_name", q["sni"]?.ifBlank { null } ?: q["peer"]?.ifBlank { null } ?: u.host)
                if (isTrue(q["allowInsecure"]) || isTrue(q["insecure"]) || isTrue(q["allow_insecure"])) {
                    put("insecure", true)
                }
            }
            put("tls", tls)
        }
        return ProxySpec(endpoint, true, "masque", u.name, u.host, u.port)
    }

    private fun parseMasqueHeaders(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw LinkParseException("MASQUE: поле headers должно быть JSON-объектом")
        return buildMap {
            for ((key, value) in obj) {
                val text = (value as? JsonPrimitive)?.contentOrNull ?: continue
                put(key, text)
            }
        }
    }

    // ---------------------------------------------------------------------
    // WireGuard link and AmneziaWG vpn://
    // ---------------------------------------------------------------------

    private fun buildWireguardLink(link: String): ProxySpec {
        val u = parseUserInfoLink(link)
        val q = u.query
        val privateKey = u.credential
        if (privateKey.isBlank()) throw LinkParseException("WireGuard: нет приватного ключа")
        val publicKey = q["publickey"]?.ifBlank { null } ?: q["public_key"]?.ifBlank { null }
            ?: throw LinkParseException("WireGuard: нет публичного ключа сервера (publickey)")
        val address = splitCsv(q["address"] ?: q["addresses"] ?: q["allowedips"])
        if (address.isEmpty()) throw LinkParseException("WireGuard: нет адреса клиента (address)")

        val proxy = buildJsonObject {
            put("type", "wireguard")
            put("tag", "proxy")
            put("system", false)
            put("mtu", q["mtu"]?.toIntOrNull() ?: 1400)
            put("address", JsonArray(address.map { JsonPrimitive(withPrefix(it)) }))
            put("private_key", privateKey)
            put("domain_resolver", "dns-local")
            put("peers", buildJsonArray {
                add(buildJsonObject {
                    put("address", u.host)
                    put("port", u.port)
                    put("public_key", publicKey)
                    val psk = q["presharedkey"]?.ifBlank { null } ?: q["pre_shared_key"]?.ifBlank { null }
                    if (psk != null) put("pre_shared_key", psk)
                    put("allowed_ips", buildJsonArray {
                        add(JsonPrimitive("0.0.0.0/0"))
                        add(JsonPrimitive("::/0"))
                    })
                    val keepalive = q["keepalive"]?.toIntOrNull()
                    if (keepalive != null && keepalive > 0) put("persistent_keepalive_interval", keepalive)
                })
            })
        }
        return ProxySpec(proxy, true, "wireguard", u.name, u.host, u.port)
    }

    private fun buildAmneziaVpnLink(link: String): ProxySpec {
        val payload = link.substringAfter("://").substringBefore("#").trim()
        val decoded = decodeBase64Text(payload)
            ?: throw LinkParseException("vpn://: повреждённая Base64-строка")
        val text = decoded.trim().removePrefix("\uFEFF")
        if (text.contains("[Interface]", ignoreCase = true)) {
            return buildFromWgConf(text)
        }
        // AmneziaVPN JSON export: find the embedded .conf text.
        val conf = runCatching {
            fun find(node: JsonElement): String? = when (node) {
                is JsonObject -> {
                    val direct = (node["config"] as? JsonPrimitive)?.contentOrNull
                    if (direct != null && direct.contains("[Interface]")) direct
                    else node.values.firstNotNullOfOrNull { find(it) }
                }
                is JsonArray -> node.firstNotNullOfOrNull { find(it) }
                else -> null
            }
            find(Json.parseToJsonElement(text))
        }.getOrNull()
        if (conf != null) return buildFromWgConf(conf)
        throw LinkParseException("vpn://: внутри нет конфигурации WireGuard/AmneziaWG")
    }

    private fun buildFromWgConf(rawConf: String): ProxySpec {
        val iface = mutableMapOf<String, String>()
        val peer = mutableMapOf<String, String>()
        var section = ""
        var remark = ""
        for (rawLine in rawConf.lines()) {
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) continue
            if (line.startsWith("#") || line.startsWith(";")) {
                if (remark.isEmpty()) remark = line.drop(1).trim()
                continue
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase(Locale.US)
                continue
            }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim().lowercase(Locale.US)
            val value = line.substring(eq + 1).trim()
            when (section) {
                "interface" -> iface[key] = value
                "peer" -> if (!peer.containsKey(key)) peer[key] = value
            }
        }

        val privateKey = iface["privatekey"]?.ifBlank { null }
            ?: throw LinkParseException("WireGuard: в [Interface] нет PrivateKey")
        val address = splitCsv(iface["address"])
        if (address.isEmpty()) throw LinkParseException("WireGuard: в [Interface] нет Address")
        val publicKey = peer["publickey"]?.ifBlank { null }
            ?: throw LinkParseException("WireGuard: в [Peer] нет PublicKey")
        val endpoint = peer["endpoint"]?.ifBlank { null }
            ?: throw LinkParseException("WireGuard: в [Peer] нет Endpoint")
        val (host, port) = parseHostPort(endpoint)

        val awgKeys = listOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i5")
        val isAwg = awgKeys.any { iface.containsKey(it) }

        val allowedIPs = splitCsv(peer["allowedips"]).ifEmpty { listOf("0.0.0.0/0", "::/0") }
            .map { withPrefix(it) }
        val psk = peer["presharedkey"]?.ifBlank { null }
        val keepalive = peer["persistentkeepalive"]?.let { parseKeepAlive(it) }

        val defaultMtu = if (isAwg) 1280 else 1400
        val mtu = iface["mtu"]?.toIntOrNull() ?: defaultMtu

        val proxy = buildJsonObject {
            put("type", "wireguard")
            put("tag", "proxy")
            put("system", false)
            put("mtu", mtu)
            put("address", JsonArray(address.map { JsonPrimitive(withPrefix(it)) }))
            put("private_key", privateKey)
            put("domain_resolver", "dns-local")

            if (isAwg) {
                copyInt(iface, "jc", this)
                copyInt(iface, "jmin", this)
                copyInt(iface, "jmax", this)
                copyInt(iface, "s1", this)
                copyInt(iface, "s2", this)
                copyInt(iface, "s3", this)
                copyInt(iface, "s4", this)
                for (h in listOf("h1", "h2", "h3", "h4")) {
                    val value = iface[h]?.trim()?.ifBlank { null } ?: continue
                    val numeric = value.toLongOrNull()
                    if (numeric != null) put(h, numeric) else put(h, value)
                }
                for (i in 1..5) {
                    iface["i$i"]?.trim()?.ifBlank { null }?.let { put("i$i", it) }
                }
                iface["headerprotectionkey"]?.ifBlank { null }?.let { put("header_protection_key", it) }
                for (k in listOf(
                    "contentpaddingaddition", "rekeyaftertime", "rekeytimeout",
                    "rejectaftertime", "keepalivetimeout", "maxhandshakeattempts",
                )) {
                    val value = iface[k]?.trim()?.ifBlank { null } ?: continue
                    val numeric = value.toLongOrNull()
                    if (numeric != null) put(snake(k), numeric) else put(snake(k), value)
                }
                if (isTrue(iface["randomtrailers"])) put("random_trailers", true)
                if (isTrue(iface["disablecookies"])) put("disable_cookies", true)
            }

            put("peers", buildJsonArray {
                add(buildJsonObject {
                    put("address", host)
                    put("port", port)
                    put("public_key", publicKey)
                    if (psk != null) put("pre_shared_key", psk)
                    put("allowed_ips", JsonArray(allowedIPs.map { JsonPrimitive(it) }))
                    if (keepalive != null) put("persistent_keepalive_interval", keepalive)
                })
            })
        }
        val protocolKey = if (isAwg) "amneziawg" else "wireguard"
        val name = remark.ifBlank { "" }
        return ProxySpec(proxy, true, protocolKey, name, host, port)
    }

    private fun copyInt(src: Map<String, String>, key: String, dst: JsonObjectBuilder) {
        val v = src[key]?.trim()?.toIntOrNull() ?: return
        dst.put(key, v)
    }

    private fun snake(key: String): String = when (key) {
        "contentpaddingaddition" -> "content_padding_addition"
        "rekeyaftertime" -> "rekey_after_time"
        "rekeytimeout" -> "rekey_timeout"
        "rejectaftertime" -> "reject_after_time"
        "keepalivetimeout" -> "keepalive_timeout"
        "maxhandshakeattempts" -> "max_handshake_attempts"
        else -> key
    }

    private fun parseKeepAlive(value: String): JsonElement? {
        val v = value.trim()
        if (v.isEmpty()) return null
        v.toIntOrNull()?.let { return JsonPrimitive(it) }
        if (v.contains('-') && v.split('-').size == 2) return JsonPrimitive(v)
        return null
    }

    // ---------------------------------------------------------------------
    // TLS and transports
    // ---------------------------------------------------------------------

    private fun buildTls(
        security: String,
        q: Map<String, String>,
        defaultSni: String,
        hostFallback: String? = null,
        forceEnabled: Boolean = false,
    ): JsonObject? {
        val sec = security.lowercase(Locale.US)
        val isReality = sec == "reality"
        val isTls = sec == "tls"
        if (!isReality && !isTls && !forceEnabled) return null

        val sni = q["sni"]?.ifBlank { null }
            ?: q["peer"]?.ifBlank { null }
            ?: hostFallback?.ifBlank { null }
            ?: defaultSni
        val insecure = isTrue(q["allowInsecure"]) || isTrue(q["insecure"]) || isTrue(q["allow_insecure"])
        val alpn = splitCsv(q["alpn"])
        val fp = q["fp"]?.ifBlank { null }

        return buildJsonObject {
            put("enabled", true)
            put("server_name", sni)
            if (insecure) put("insecure", true)
            if (alpn.isNotEmpty()) put("alpn", JsonArray(alpn.map { JsonPrimitive(it) }))

            if (isReality) {
                val pbk = q["pbk"]?.ifBlank { null }
                    ?: throw LinkParseException("REALITY: нет публичного ключа (pbk)")
                put("utls", buildJsonObject {
                    put("enabled", true)
                    put("fingerprint", fp ?: "chrome")
                })
                put("reality", buildJsonObject {
                    put("enabled", true)
                    put("public_key", pbk)
                    put("short_id", q["sid"].orEmpty())
                })
            } else if (!fp.isNullOrBlank()) {
                put("utls", buildJsonObject {
                    put("enabled", true)
                    put("fingerprint", fp)
                })
            }
        }
    }

    private data class TransportInput(
        val network: String,
        val host: String?,
        val path: String?,
        val serviceName: String?,
        val mode: String?,
        val headerType: String?,
        val earlyData: String? = null,
        val earlyDataHeader: String? = null,
        val extra: String? = null,
        val xPadding: String? = null,
    )

    private fun buildTransport(t: TransportInput, protocol: String): JsonObject? {
        return when (val net = t.network.lowercase(Locale.US)) {
            "", "tcp", "raw" -> {
                if (t.headerType.equals("http", ignoreCase = true)) {
                    throw LinkParseException("$protocol: TCP-маскировка HTTP (headerType=http) не поддерживается")
                }
                null
            }

            "ws", "websocket" -> buildJsonObject {
                put("type", "ws")
                put("path", t.path?.ifBlank { null } ?: "/")
                t.host?.ifBlank { null }?.let { host ->
                    put("headers", buildJsonObject { put("Host", host) })
                }
                t.earlyData?.toIntOrNull()?.let { if (it > 0) put("max_early_data", it) }
                t.earlyDataHeader?.ifBlank { null }?.let { put("early_data_header_name", it) }
            }

            "grpc" -> buildJsonObject {
                put("type", "grpc")
                put("service_name", t.serviceName?.ifBlank { null } ?: t.path?.ifBlank { null } ?: "")
            }

            "http", "h2" -> buildJsonObject {
                put("type", "http")
                val host = t.host?.ifBlank { null }
                if (host != null) {
                    put("host", JsonArray(splitCsv(host).map { JsonPrimitive(it) }))
                }
                put("path", t.path?.ifBlank { null } ?: "/")
            }

            "httpupgrade" -> buildJsonObject {
                put("type", "httpupgrade")
                val host = t.host?.ifBlank { null }
                if (host != null) put("host", host)
                put("path", t.path?.ifBlank { null } ?: "/")
            }

            "quic" -> buildJsonObject { put("type", "quic") }

            "xhttp", "splithttp" -> buildJsonObject {
                put("type", "xhttp")
                put("mode", t.mode?.ifBlank { null } ?: "auto")
                t.host?.ifBlank { null }?.let { put("host", it) }
                t.path?.ifBlank { null }?.let { put("path", it) }
                t.xPadding?.ifBlank { null }?.let { put("x_padding_bytes", it) }
                copyXhttpExtra(t.extra, this)
            }

            "kcp" -> throw LinkParseException("$protocol: транспорт mKCP не поддерживается ядром")

            else -> throw LinkParseException("$protocol: транспорт «$net» не поддерживается")
        }
    }

    private fun copyXhttpExtra(extraRaw: String?, target: JsonObjectBuilder) {
        if (extraRaw.isNullOrBlank()) return
        val extra = runCatching { Json.parseToJsonElement(extraRaw) as? JsonObject }.getOrNull() ?: return

        val primitiveKeys = listOf(
            "no_grpc_header", "x_padding_obfs_mode", "x_padding_placement", "x_padding_key",
            "x_padding_header", "x_padding_method", "session_placement", "session_key",
            "seq_placement", "seq_key", "session_table", "session_length",
            "uplink_data_placement", "uplink_data_key", "uplink_chunk_size", "uplink_http_method",
            "sc_max_each_post_bytes", "sc_min_posts_interval_ms",
        )
        for (key in primitiveKeys) {
            val v = extra[key]
            if (v is JsonPrimitive) target.put(key, v)
        }
        val xmux = extra["xmux"] as? JsonObject
        if (xmux != null) {
            val allowed = listOf(
                "max_concurrency", "max_connections", "c_max_reuse_times",
                "h_max_request_times", "h_max_reusable_secs", "h_keep_alive_period",
            )
            val filtered = buildJsonObject {
                for (key in allowed) {
                    val v = xmux[key]
                    if (v is JsonPrimitive) put(key, v)
                }
            }
            if (filtered.isNotEmpty()) target.put("xmux", filtered)
        }
    }

    // ---------------------------------------------------------------------
    // Low-level link helpers
    // ---------------------------------------------------------------------

    private data class UserInfoLink(
        val credential: String,
        val host: String,
        val port: Int,
        val query: Map<String, String>,
        val name: String,
    )

    private fun parseUserInfoLink(link: String, allowEmptyUserInfo: Boolean = false): UserInfoLink {
        val afterScheme = link.substringAfter("://")
        val hash = afterScheme.indexOf('#')
        val beforeFragment = if (hash >= 0) afterScheme.substring(0, hash) else afterScheme
        val name = if (hash >= 0) pctDecode(afterScheme.substring(hash + 1)) else ""
        val qIndex = beforeFragment.indexOf('?')
        val queryStr = if (qIndex >= 0) beforeFragment.substring(qIndex + 1) else ""
        val main = if (qIndex >= 0) beforeFragment.substring(0, qIndex) else beforeFragment
        val at = main.lastIndexOf('@')
        val credential: String
        val hostPort: String
        if (at < 0) {
            if (!allowEmptyUserInfo) throw LinkParseException("В ссылке нет логина или пароля (userinfo@host:port)")
            credential = ""
            hostPort = main.trimEnd('/')
        } else {
            credential = pctDecode(main.substring(0, at))
            hostPort = main.substring(at + 1).trimEnd('/')
        }
        val (host, port) = parseHostPort(hostPort)
        return UserInfoLink(credential, host, port, parseQuery(queryStr), name)
    }

    private fun parseHostPort(input: String): Pair<String, Int> {
        val s = input.trim().trimEnd('/')
        if (s.isEmpty()) throw LinkParseException("В ссылке нет адреса сервера")
        val host: String
        val portStr: String
        if (s.startsWith("[")) {
            val close = s.indexOf(']')
            if (close < 0 || close + 1 >= s.length || s[close + 1] != ':') {
                throw LinkParseException("Некорректный IPv6-адрес или порт: $s")
            }
            host = s.substring(1, close)
            portStr = s.substring(close + 2)
        } else {
            val colon = s.lastIndexOf(':')
            if (colon <= 0) throw LinkParseException("В ссылке нет порта: $s")
            host = s.substring(0, colon)
            portStr = s.substring(colon + 1)
        }
        val port = portStr.trim().toIntOrNull()
            ?: throw LinkParseException("Некорректный порт: $portStr")
        if (port !in 1..65535) throw LinkParseException("Порт вне диапазона: $port")
        if (host.isBlank()) throw LinkParseException("Пустой адрес сервера")
        return host to port
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val key = if (eq >= 0) part.substring(0, eq) else part
            val value = if (eq >= 0) part.substring(eq + 1) else ""
            result[qDecode(key)] = qDecode(value)
        }
        return result
    }

    private fun qDecode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        s
    }

    private fun pctDecode(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (_: Exception) {
        s
    }

    private fun splitLines(text: String): List<String> =
        text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { it.trim() }.filter { it.isNotBlank() }

    private fun looksLikeLink(line: String): Boolean {
        val l = line.trim()
        if (l.contains("[Interface]", ignoreCase = true)) return true
        val scheme = l.substringBefore("://", "")
        return scheme.isNotEmpty() && scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }
    }

    private fun splitCsv(value: String?): List<String> =
        value?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    private fun isTrue(value: String?): Boolean {
        val v = value?.trim()?.lowercase(Locale.US) ?: return false
        return v == "1" || v == "true" || v == "yes" || v == "on"
    }

    private fun withPrefix(cidr: String): String {
        val v = cidr.trim()
        if (v.contains('/')) return v
        return if (v.contains(':')) "$v/128" else "$v/32"
    }

    private fun parsePortHopping(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        val parts = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<String>()
        for (part in parts) {
            val p = part.replace('-', ':')
            val pieces = p.split(':')
            if (pieces.size == 2) {
                val a = pieces[0].toIntOrNull()
                val b = pieces[1].toIntOrNull()
                if (a != null && b != null && a in 1..65535 && b in a..65535) {
                    result.add("$a:$b")
                }
            } else {
                val single = p.toIntOrNull()
                if (single != null && single in 1..65535) result.add("$single:$single")
            }
        }
        return result
    }

    /** Base64 decoder that tolerates URL-safe alphabet, missing padding and whitespace. */
    fun decodeBase64Text(input: String): String? {
        val cleaned = input.trim().replace(Regex("\\s+"), "")
        if (cleaned.isEmpty()) return null
        val normalized = cleaned.replace('-', '+').replace('_', '/').trimEnd('=')
        val pad = (4 - normalized.length % 4) % 4
        return try {
            val bytes = Base64.getDecoder().decode(normalized + "=".repeat(pad))
            val text = String(bytes, Charsets.UTF_8)
            if (text.any { it == '\uFFFD' }) null else text
        } catch (_: Exception) {
            null
        }
    }
}
