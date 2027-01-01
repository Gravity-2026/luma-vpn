package com.luma.vpn.core

import com.luma.vpn.data.VpnProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.Base64

class LinkParserTest {
    private val uuid = "11111111-2222-3333-4444-555555555555"
    private val realityKey = "Z84J2IelR9ch3k8VtlVhhs5ycBUlXA7wHBWcBrjqnAw"

    private fun profile(link: String, id: String): VpnProfile =
        LinkParser.parseLink(link, id)

    private fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray())

    private fun b64url(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())

    private fun key32(fill: Int): String = Base64.getEncoder().encodeToString(ByteArray(32) { fill.toByte() })
    private fun key16(fill: Int): String = Base64.getEncoder().encodeToString(ByteArray(16) { fill.toByte() })

    @Test
    fun parsesVlessRealityVisionTcp() {
        val link = "vless://$uuid@example.com:443?type=tcp&security=reality&pbk=$realityKey&fp=chrome&sni=example.com&sid=0123abcd&flow=xtls-rprx-vision&encryption=none#%D0%A1%D0%B5%D1%80%D0%B2%D0%B5%D1%80%20NL"
        val p = profile(link, "1")
        assertEquals("vless", p.protocolKey)
        assertEquals("VLESS", p.protocolLabel)
        assertEquals("example.com", p.server)
        assertEquals(443, p.port)
        assertEquals("Сервер NL", p.name)

        val proxy = LinkParser.buildProxy(link).proxy
        assertEquals("vless", proxy["type"]?.jsonPrimitive?.content)
        assertEquals("xtls-rprx-vision", proxy["flow"]?.jsonPrimitive?.content)
        assertEquals("xudp", proxy["packet_encoding"]?.jsonPrimitive?.content)
        val tls = proxy["tls"]!!.jsonObject
        assertEquals("example.com", tls["server_name"]?.jsonPrimitive?.content)
        assertEquals("chrome", tls["utls"]!!.jsonObject["fingerprint"]?.jsonPrimitive?.content)
        val reality = tls["reality"]!!.jsonObject
        assertEquals(realityKey, reality["public_key"]?.jsonPrimitive?.content)
        assertEquals("0123abcd", reality["short_id"]?.jsonPrimitive?.content)
        assertFalse(proxy.containsKey("transport"))
    }

    @Test
    fun parsesVlessXhttpWithExtra() {
        val extra = java.net.URLEncoder.encode("{\"xmux\":{\"max_concurrency\":\"4-8\"},\"no_grpc_header\":true}", "UTF-8")
        val link = "vless://$uuid@example.com:443?type=xhttp&security=reality&pbk=$realityKey&sni=example.com&mode=auto&path=%2Fxhttp&host=example.com&x_padding_bytes=100-1000&extra=$extra#XHTTP"
        val proxy = LinkParser.buildProxy(link).proxy
        val transport = proxy["transport"]!!.jsonObject
        assertEquals("xhttp", transport["type"]?.jsonPrimitive?.content)
        assertEquals("auto", transport["mode"]?.jsonPrimitive?.content)
        assertEquals("/xhttp", transport["path"]?.jsonPrimitive?.content)
        assertEquals("example.com", transport["host"]?.jsonPrimitive?.content)
        assertEquals("100-1000", transport["x_padding_bytes"]?.jsonPrimitive?.content)
        assertEquals("true", transport["no_grpc_header"]?.jsonPrimitive?.content)
        assertEquals("4-8", transport["xmux"]!!.jsonObject["max_concurrency"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesVlessWebsocketTls() {
        val link = "vless://$uuid@example.com:443?type=ws&security=tls&sni=example.com&path=%2Fws&host=cdn.example.com&alpn=http%2F1.1#WS"
        val proxy = LinkParser.buildProxy(link).proxy
        val transport = proxy["transport"]!!.jsonObject
        assertEquals("ws", transport["type"]?.jsonPrimitive?.content)
        assertEquals("/ws", transport["path"]?.jsonPrimitive?.content)
        assertEquals("cdn.example.com", transport["headers"]!!.jsonObject["Host"]?.jsonPrimitive?.content)
        val tls = proxy["tls"]!!.jsonObject
        assertTrue(tls["alpn"].toString().contains("http/1.1"))
    }

    @Test
    fun parsesVmessWebsocketTls() {
        val obj = """{"v":"2","ps":"VMess WS","add":"vm.example.com","port":"443","id":"$uuid","aid":"0","scy":"auto","net":"ws","type":"none","host":"cdn.example.com","path":"/vm","tls":"tls","sni":"vm.example.com","alpn":"http/1.1","fp":"chrome"}"""
        val link = "vmess://${b64(obj)}"
        val p = profile(link, "2")
        assertEquals("vmess", p.protocolKey)
        assertEquals("VMess WS", p.name)
        val proxy = LinkParser.buildProxy(link).proxy
        assertEquals("vmess", proxy["type"]?.jsonPrimitive?.content)
        assertEquals("auto", proxy["security"]?.jsonPrimitive?.content)
        assertFalse(proxy.containsKey("alter_id"))
        assertEquals("true", proxy["tls"]!!.jsonObject["enabled"]?.jsonPrimitive?.content)
        assertEquals("ws", proxy["transport"]!!.jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("/vm", proxy["transport"]!!.jsonObject["path"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesTrojan() {
        val link = "trojan://p%40ssword@tr.example.com:443?security=tls&sni=tr.example.com&type=tcp&alpn=h2#Trojan%20TLS"
        val p = profile(link, "3")
        assertEquals("trojan", p.protocolKey)
        assertEquals("Trojan TLS", p.name)
        val proxy = LinkParser.buildProxy(link).proxy
        assertEquals("p@ssword", proxy["password"]?.jsonPrimitive?.content)
        assertEquals("tr.example.com", proxy["tls"]!!.jsonObject["server_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesShadowsocks2022AndLegacy() {
        val method = "2022-blake3-aes-128-gcm"
        val pass = key16(7)
        val ui = Base64.getUrlEncoder().withoutPadding().encodeToString("$method:$pass".toByteArray())
        val link = "ss://$ui@ss.example.com:8388#SS%202022"
        val p = profile(link, "4")
        assertEquals("shadowsocks", p.protocolKey)
        assertEquals("SS 2022", p.name)
        val proxy = LinkParser.buildProxy(link).proxy
        assertEquals(method, proxy["method"]?.jsonPrimitive?.content)
        assertEquals(pass, proxy["password"]?.jsonPrimitive?.content)

        val legacy = "ss://${b64("chacha20-ietf-poly1305:pass@ss2.example.com:8388")}#Legacy"
        val p2 = profile(legacy, "5")
        assertEquals("ss2.example.com", p2.server)
        assertEquals(8388, p2.port)
        val proxy2 = LinkParser.buildProxy(legacy).proxy
        assertEquals("chacha20-ietf-poly1305", proxy2["method"]?.jsonPrimitive?.content)
        assertEquals("pass", proxy2["password"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesHysteria2() {
        val link = "hysteria2://secret@hy.example.com:8443?sni=hy.example.com&obfs=salamander&obfs-password=obfs-pass&mport=20000-30000&alpn=h3#Hy2"
        val p = profile(link, "6")
        assertEquals("hysteria2", p.protocolKey)
        val proxy = LinkParser.buildProxy(link).proxy
        assertEquals("secret", proxy["password"]?.jsonPrimitive?.content)
        assertEquals("salamander", proxy["obfs"]!!.jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("obfs-pass", proxy["obfs"]!!.jsonObject["password"]?.jsonPrimitive?.content)
        assertEquals("20000:30000", proxy["server_ports"]!!.let { it.toString().trim('[', ']', '"') })
        assertEquals("hy.example.com", proxy["tls"]!!.jsonObject["server_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesHysteriaV1() {
        val link = "hysteria://authpass@hy1.example.com:443?protocol=udp&peer=hy1.example.com&insecure=1&upmbps=50&downmbps=80&alpn=hysteria&obfs=xplus&obfsParam=obfspass#Hy1"
        val p = profile(link, "h1")
        assertEquals("hysteria", p.protocolKey)
        val proxy = LinkParser.buildProxy(link).proxy
        assertEquals("hysteria", proxy["type"]?.jsonPrimitive?.content)
        assertEquals("authpass", proxy["auth_str"]?.jsonPrimitive?.content)
        assertEquals("50", proxy["up_mbps"]?.jsonPrimitive?.content)
        assertEquals("80", proxy["down_mbps"]?.jsonPrimitive?.content)
        assertEquals("obfspass", proxy["obfs"]?.jsonPrimitive?.content)
        assertEquals("hy1.example.com", proxy["tls"]!!.jsonObject["server_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesTuic() {
        val link = "tuic://$uuid:pa%3Ass@tuic.example.com:443?congestion_control=bbr&alpn=h3&sni=tuic.example.com&udp_relay_mode=native#TUIC"
        val p = profile(link, "7")
        assertEquals("tuic", p.protocolKey)
        val proxy = LinkParser.buildProxy(link).proxy
        assertEquals(uuid, proxy["uuid"]?.jsonPrimitive?.content)
        assertEquals("pa:ss", proxy["password"]?.jsonPrimitive?.content)
        assertEquals("bbr", proxy["congestion_control"]?.jsonPrimitive?.content)
        assertEquals("h3", proxy["tls"]!!.jsonObject["alpn"].toString().trim('[', ']', '"'))
    }

    @Test
    fun parsesMasque3xUiLink() {
        val auth = b64("user@example.com:s3cret")
        val headers = java.net.URLEncoder.encode("""{"Authorization":"Basic $auth","X-Client":"luma"}""", "UTF-8")
            .replace("+", "%20")
        val path = java.net.URLEncoder.encode("/.well-known/masque/ip/*/*/", "UTF-8").replace("+", "%20")
        val link = "masque://masque.example.com:443?type=masque&security=tls&alpn=h3&sni=masque.example.com&path=$path&headers=$headers#MASQUE%20NL"
        val p = profile(link, "m1")
        assertEquals("masque", p.protocolKey)
        assertEquals("MASQUE", p.protocolLabel)
        assertEquals("MASQUE NL", p.name)

        val spec = LinkParser.buildProxy(link)
        assertTrue(spec.isEndpoint)
        val endpoint = spec.proxy
        assertEquals("masque-client", endpoint["type"]?.jsonPrimitive?.content)
        assertEquals("masque.example.com", endpoint["server"]?.jsonPrimitive?.content)
        assertEquals("443", endpoint["server_port"]?.jsonPrimitive?.content)
        assertEquals("/.well-known/masque/ip/*/*/", endpoint["path"]?.jsonPrimitive?.content)
        assertEquals("3", endpoint["version"]?.jsonPrimitive?.content)
        assertEquals("user@example.com", endpoint["username"]?.jsonPrimitive?.content)
        assertEquals("s3cret", endpoint["password"]?.jsonPrimitive?.content)
        assertFalse(endpoint["headers"].toString().contains("Authorization"))
        assertEquals("luma", endpoint["headers"]!!.jsonObject["X-Client"]?.jsonPrimitive?.content)
        assertEquals("masque.example.com", endpoint["tls"]!!.jsonObject["server_name"]?.jsonPrimitive?.content)

        val h2Headers = java.net.URLEncoder.encode("""{"Authorization":"Basic $auth"}""", "UTF-8").replace("+", "%20")
        val h2 = LinkParser.buildProxy("masque://masque.example.com:443?alpn=h2&headers=$h2Headers").proxy
        assertEquals("2", h2["version"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesWireguardLink() {
        val enc = java.net.URLEncoder.encode(key32(1), "UTF-8")
        val pub = java.net.URLEncoder.encode(key32(2), "UTF-8")
        val psk = java.net.URLEncoder.encode(key32(3), "UTF-8")
        val link = "wireguard://$enc@wg.example.com:51820?publickey=$pub&address=10.0.0.2%2F32%2Cfd00%3A%3A2%2F128&mtu=1420&presharedkey=$psk&keepalive=25#WG%20NL"
        val p = profile(link, "8")
        assertEquals("wireguard", p.protocolKey)
        assertEquals("WG NL", p.name)
        val spec = LinkParser.buildProxy(link)
        assertTrue(spec.isEndpoint)
        val endpoint = spec.proxy
        assertEquals("wireguard", endpoint["type"]?.jsonPrimitive?.content)
        assertEquals(key32(1), endpoint["private_key"]?.jsonPrimitive?.content)
        assertEquals("1420", endpoint["mtu"]?.jsonPrimitive?.content)
        val peer = endpoint["peers"]!!.toString()
        assertTrue(peer.contains(key32(2)))
        assertTrue(peer.contains(key32(3)))
        assertTrue(peer.contains("25"))
    }

    @Test
    fun parsesAmneziaVpnConf() {
        val conf = """
            [Interface]
            PrivateKey = ${key32(1)}
            Address = 10.8.0.2/32
            DNS = 1.1.1.1
            MTU = 1280
            Jc = 5
            Jmin = 50
            Jmax = 100
            S1 = 20
            S2 = 20
            S3 = 60
            S4 = 60
            H1 = 43613244-384550127
            H2 = 826869626-2105069164
            H3 = 2124774725-2141151992
            H4 = 2144594503-2146278491
            I1 = <b 0x000100002112a442><r 12>

            # AWG server
            [Peer]
            PublicKey = ${key32(2)}
            PresharedKey = ${key32(3)}
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = awg.example.com:51821
            PersistentKeepalive = 25
        """.trimIndent()
        val link = "vpn://${b64url(conf)}"
        val p = profile(link, "9")
        assertEquals("amneziawg", p.protocolKey)
        assertEquals("AmneziaWG", p.protocolLabel)
        assertEquals("awg.example.com", p.server)
        assertEquals(51821, p.port)

        val endpoint = LinkParser.buildProxy(link).proxy
        assertEquals("wireguard", endpoint["type"]?.jsonPrimitive?.content)
        assertEquals("5", endpoint["jc"]?.jsonPrimitive?.content)
        assertEquals("43613244-384550127", endpoint["h1"]?.jsonPrimitive?.content)
        assertEquals("2144594503-2146278491", endpoint["h4"]?.jsonPrimitive?.content)
        assertNotNull(endpoint["i1"])
        assertEquals("1280", endpoint["mtu"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesRawWireguardConf() {
        val conf = """
            [Interface]
            PrivateKey = ${key32(1)}
            Address = 10.0.0.2/32
            MTU = 1420
            [Peer]
            PublicKey = ${key32(2)}
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = wg.example.com:51820
        """.trimIndent()
        val p = profile(conf, "10")
        assertEquals("wireguard", p.protocolKey)
        val endpoint = LinkParser.buildProxy(conf).proxy
        assertEquals("wireguard", endpoint["type"]?.jsonPrimitive?.content)
        assertFalse(endpoint.containsKey("jc"))
    }

    @Test
    fun decodesBase64SubscriptionBody() {
        val links = "vless://$uuid@a.example.com:443?type=tcp&security=tls&sni=a.example.com#A\n" +
            "trojan://pw@b.example.com:443?sni=b.example.com#B"
        val decoded = LinkParser.extractLinks(base64Wrap(links))
        assertEquals(2, decoded.size)
        assertTrue(decoded[0].startsWith("vless://"))
        assertTrue(decoded[1].startsWith("trojan://"))
    }

    @Test
    fun rejectsUnsupportedSchemesWithClearMessage() {
        try {
            LinkParser.buildProxy("tg://proxy?server=1.2.3.4&port=443&secret=abc")
            fail("tg:// must not parse")
        } catch (e: LinkParseException) {
            assertTrue(e.message!!.contains("MTProto"))
        }
        try {
            LinkParser.buildProxy("vless://$uuid@example.com:443?type=kcp&security=tls#KCP")
            fail("kcp must not parse")
        } catch (e: LinkParseException) {
            assertTrue(e.message!!.contains("mKCP"))
        }
        try {
            LinkParser.extractLinks("{\"outbounds\":[]}")
            fail("JSON must not parse")
        } catch (e: LinkParseException) {
            assertTrue(e.message!!.contains("JSON"))
        }
    }

    @Test
    fun buildsAndWritesConfigsForCliValidation() {
        val links = mapOf(
            "vless-reality-xhttp" to "vless://$uuid@example.com:443?type=xhttp&security=reality&pbk=$realityKey&fp=chrome&sni=example.com&sid=0123abcd&flow=xtls-rprx-vision&mode=auto&path=%2Fxhttp#XHTTP%20Reality",
            "vless-xhttp-3xui" to "vless://9450fe4b-96d1-4249-81fd-e9dc6ebd0f0f@ray.freeborn.top:443?encryption=none&extra=%7B%22mode%22%3A%22auto%22%2C%22xPaddingBytes%22%3A%22100-1000%22%7D&fp=firefox&host=&mode=auto&path=%2F&pbk=zQfdD8YHnJKUlsywwd2D_9ejhBV-YmDvXj4-bDRV-2w&security=reality&sid=b0&sni=yandex.ru&spx=%2F6a59f268d73e656&support-x25519mlkem768=true&type=xhttp&x_padding_bytes=100-1000#%F0%9F%87%A8%F0%9F%87%BF%20%D0%9B%D0%B0%D0%B9%D0%BC%D0%B0-Test",
            "vless-tls-ws" to "vless://$uuid@example.com:443?type=ws&security=tls&sni=example.com&path=%2Fws&host=cdn.example.com#VLESS%20WS",
            "vless-tls-grpc" to "vless://$uuid@example.com:443?type=grpc&security=tls&sni=example.com&serviceName=grpcsvc#VLESS%20gRPC",
            "vmess-ws-tls" to "vmess://" + b64("""{"v":"2","ps":"VMess WS","add":"vm.example.com","port":"443","id":"$uuid","aid":"0","scy":"auto","net":"ws","type":"none","host":"cdn.example.com","path":"/vm","tls":"tls","sni":"vm.example.com","alpn":"http/1.1"}"""),
            "trojan-tls" to "trojan://p%40ssword@tr.example.com:443?security=tls&sni=tr.example.com#Trojan",
            "shadowsocks-2022" to "ss://" + Base64.getUrlEncoder().withoutPadding().encodeToString("2022-blake3-aes-128-gcm:${key16(7)}".toByteArray()) + "@ss.example.com:8388#SS2022",
            "hysteria2" to "hysteria2://secret@hy.example.com:8443?sni=hy.example.com&obfs=salamander&obfs-password=obfs-pass&mport=20000-30000&alpn=h3#Hy2",
            "hysteria-v1" to "hysteria://authpass@hy1.example.com:443?protocol=udp&peer=hy1.example.com&insecure=1&upmbps=50&downmbps=80&alpn=hysteria&obfs=xplus&obfsParam=obfspass#Hy1",
            "tuic" to "tuic://$uuid:secret@tuic.example.com:443?congestion_control=bbr&alpn=h3&sni=tuic.example.com#TUIC",
            "wireguard" to "wireguard://" + java.net.URLEncoder.encode(key32(1), "UTF-8") + "@wg.example.com:51820?publickey=" + java.net.URLEncoder.encode(key32(2), "UTF-8") + "&address=10.0.0.2%2F32%2Cfd00%3A%3A2%2F128&mtu=1420&presharedkey=" + java.net.URLEncoder.encode(key32(3), "UTF-8") + "&keepalive=25#WG",
            "masque" to "masque://masque.example.com:443?type=masque&security=tls&alpn=h3&sni=masque.example.com&path=%2F.well-known%2Fmasque%2Fip%2F*%2F*%2F&headers=" + java.net.URLEncoder.encode("""{"Authorization":"Basic ${b64("user@example.com:s3cret")}"}""", "UTF-8").replace("+", "%20") + "#MASQUE",
            "amneziawg" to "vpn://" + b64url(
                """
                [Interface]
                PrivateKey = ${key32(1)}
                Address = 10.8.0.2/32
                MTU = 1280
                Jc = 5
                Jmin = 50
                Jmax = 100
                S1 = 20
                S2 = 20
                S3 = 60
                S4 = 60
                H1 = 43613244-384550127
                H2 = 826869626-2105069164
                H3 = 2124774725-2141151992
                H4 = 2144594503-2146278491
                I1 = <b 0x000100002112a442><r 12>
                [Peer]
                PublicKey = ${key32(2)}
                PresharedKey = ${key32(3)}
                AllowedIPs = 0.0.0.0/0, ::/0
                Endpoint = awg.example.com:51821
                PersistentKeepalive = 25
                """.trimIndent(),
            ),
        )

        val outDir = File("build/test-configs").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }

        for ((name, link) in links) {
            val p = profile(link, name)
            val config = SingBoxConfig.build(p)
            val root: JsonObject = Json.parseToJsonElement(config).jsonObject
            assertNotNull(root["dns"])
            assertNotNull(root["inbounds"])
            assertNotNull(root["route"])
            assertNotNull(root["outbounds"])
            File(outDir, "$name.json").writeText(config)
        }
    }

    private fun base64Wrap(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())
}
