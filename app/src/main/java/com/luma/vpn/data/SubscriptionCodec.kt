package com.luma.vpn.data

import com.luma.vpn.core.LinkParser
import com.luma.vpn.core.LinkParseException
import java.util.Locale

data class SubscriptionMeta(
    val title: String? = null,
    val updateIntervalHours: Int? = null,
    val uploadBytes: Long? = null,
    val downloadBytes: Long? = null,
    val totalBytes: Long? = null,
    val expireAt: Long? = null,
    val supportUrl: String? = null,
    val webPageUrl: String? = null,
    val announce: String? = null,
)

/** Pure parsing of 3x-ui subscription bodies and headers. Used by the app and by unit tests. */
object SubscriptionCodec {
    private val pairRegex = Regex("([A-Za-z_]+)\\s*=\\s*([^;,\\s]+)")
    private val rfc2047Regex = Regex("=\\?[^?]+\\?[Bb]\\?(.*?)\\?=")

    fun normalizeSubscriptionUrl(input: String): String {
        val token = input.trim().lineSequence().map { it.trim() }.firstOrNull { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?: throw LinkParseException("Нужна ссылка http:// или https://")
        return token.trim()
    }

    fun initialSubscriptionName(url: String): String {
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':')
        return host.removePrefix("www.").ifBlank { "Подписка" }
    }

    /** Returns share links from a raw, Base64-encoded or config-based subscription body. */
    fun decodeBody(body: String): List<String> {
        val trimmed = body.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) throw LinkParseException("Сервер вернул пустой ответ")
        if (trimmed.startsWith("<")) {
            throw LinkParseException("Сервер вернул HTML-страницу. Нужна ссылка на подписку (Base64), а не веб-страница.")
        }
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            throw LinkParseException("Это JSON-подписка Xray. Используйте Base64-ссылку подписки (путь subPath в 3x-ui).")
        }
        return LinkParser.extractLinks(trimmed)
    }

    fun parseHeaders(headers: Map<String, String>): SubscriptionMeta {
        val h = headers.entries.associate { it.key.lowercase(Locale.US) to it.value.trim() }

        var upload: Long? = null
        var download: Long? = null
        var total: Long? = null
        var expire: Long? = null
        h["subscription-userinfo"]?.let { raw ->
            for (match in pairRegex.findAll(raw)) {
                val key = match.groupValues[1].lowercase(Locale.US)
                val value = match.groupValues[2].toLongOrNull() ?: continue
                when (key) {
                    "upload" -> upload = value.coerceAtLeast(0)
                    "download" -> download = value.coerceAtLeast(0)
                    "total" -> total = value.coerceAtLeast(0)
                    "expire" -> expire = value.coerceAtLeast(0)
                }
            }
        }

        val interval = h["profile-update-interval"]?.toDoubleOrNull()?.let { hours ->
            Math.round(hours).toInt().coerceIn(1, 168)
        }

        return SubscriptionMeta(
            title = decodeProfileTitle(h["profile-title"]),
            updateIntervalHours = interval,
            uploadBytes = upload,
            downloadBytes = download,
            totalBytes = total,
            expireAt = expire,
            supportUrl = h["support-url"]?.ifBlank { null },
            webPageUrl = h["profile-web-page-url"]?.ifBlank { null },
            announce = decodeProfileTitle(h["announce"]),
        )
    }

    /** 3x-ui encodes Profile-Title / Announce as plain base64 or RFC 2047 base64. */
    fun decodeProfileTitle(raw: String?): String? {
        val value = raw?.trim()?.ifBlank { null } ?: return null
        val rfc = rfc2047Regex.matchEntire(value)
        if (rfc != null) {
            return LinkParser.decodeBase64Text(rfc.groupValues[1])?.trim()?.ifBlank { null } ?: value
        }
        val withoutPrefix = if (value.startsWith("base64:", true)) value.substringAfter(':') else value
        val decoded = LinkParser.decodeBase64Text(withoutPrefix)
        if (decoded != null) {
            val clean = decoded.trim()
            if (clean.isNotEmpty() && clean.all { it == '\n' || it == '\r' || it == '\t' || it.code >= 0x20 }) {
                return clean
            }
        }
        return withoutPrefix.trim()
    }
}
