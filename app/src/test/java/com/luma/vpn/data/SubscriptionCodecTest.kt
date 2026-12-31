package com.luma.vpn.data

import com.luma.vpn.core.LinkParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class SubscriptionCodecTest {
    private fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))

    @Test
    fun decodesBase64AndPlainBodies() {
        val link = "vless://11111111-2222-3333-4444-555555555555@example.com:443?type=tcp&security=tls#A"
        assertEquals(listOf(link), SubscriptionCodec.decodeBody(b64("$link\n")))
        assertEquals(listOf(link), SubscriptionCodec.decodeBody(link))
        assertEquals(listOf(link), SubscriptionCodec.decodeBody(b64(link).replace("+", "-").replace("/", "_").trimEnd('=')))
    }

    @Test
    fun rejectsHtmlAndJsonBodies() {
        try {
            SubscriptionCodec.decodeBody("<!DOCTYPE html><html></html>")
            fail("HTML body must be rejected")
        } catch (e: LinkParseException) {
            assertTrue(e.message!!.contains("HTML"))
        }
        try {
            SubscriptionCodec.decodeBody("[{\"remarks\":\"x\"}]")
            fail("JSON body must be rejected")
        } catch (e: LinkParseException) {
            assertTrue(e.message!!.contains("JSON"))
        }
    }

    @Test
    fun parsesThreeXUiHeaders() {
        val headers = mapOf(
            "Subscription-Userinfo" to "upload=1048576; download=2097152; total=10737418240; expire=1893456000",
            "Profile-Update-Interval" to "12",
            "Profile-Title" to "base64:" + b64("Моя подписка"),
            "Support-Url" to "https://t.me/support",
            "Profile-Web-Page-Url" to "https://panel.example.com/sub/abc",
            "Announce" to b64("Скидка 20% до конца месяца"),
        )
        val meta = SubscriptionCodec.parseHeaders(headers)
        assertEquals(1048576L, meta.uploadBytes)
        assertEquals(2097152L, meta.downloadBytes)
        assertEquals(10737418240L, meta.totalBytes)
        assertEquals(1893456000L, meta.expireAt)
        assertEquals(12, meta.updateIntervalHours)
        assertEquals("Моя подписка", meta.title)
        assertEquals("https://t.me/support", meta.supportUrl)
        assertEquals("https://panel.example.com/sub/abc", meta.webPageUrl)
        assertEquals("Скидка 20% до конца месяца", meta.announce)
    }

    @Test
    fun parsesRfc2047TitleAndPlainTitle() {
        assertEquals("Luma", SubscriptionCodec.decodeProfileTitle("=?utf-8?B?${b64("Luma")}?="))
        assertEquals("My VPN", SubscriptionCodec.decodeProfileTitle("My VPN"))
        assertEquals("", "".trim())
        assertNull(SubscriptionCodec.decodeProfileTitle("  "))
    }

    @Test
    fun normalizesSubscriptionUrl() {
        assertEquals("https://sub.example.com:2096/path/id", SubscriptionCodec.normalizeSubscriptionUrl("  https://sub.example.com:2096/path/id  "))
        assertEquals("sub.example.com", SubscriptionCodec.initialSubscriptionName("https://www.sub.example.com:2096/x"))
        try {
            SubscriptionCodec.normalizeSubscriptionUrl("vless://uuid@host:443")
            fail("share link must not be a subscription URL")
        } catch (_: LinkParseException) {
        }
    }
}
