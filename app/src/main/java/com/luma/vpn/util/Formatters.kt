package com.luma.vpn.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.luma.vpn.data.Subscription
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 Б"
    val units = arrayOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    val text = if (index == 0) value.toLong().toString() else String.format(Locale.US, "%.1f", value).replace('.', ',')
    return "$text ${units[index]}"
}

private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.getDefault())

fun formatExpiry(expireAtSeconds: Long): String? {
    if (expireAtSeconds <= 0L) return null
    return try {
        Instant.ofEpochSecond(expireAtSeconds).atZone(ZoneId.systemDefault()).format(dateFormatter)
    } catch (_: Exception) {
        null
    }
}

fun trafficSummary(sub: Subscription): String {
    val used = sub.uploadBytes + sub.downloadBytes
    val expires = formatExpiry(sub.expireAt)
    return buildString {
        if (sub.isUnlimited) {
            append("Без лимита")
            if (used > 0) append(" · использовано ${formatBytes(used)}")
        } else {
            append("${formatBytes(used)} из ${formatBytes(sub.totalBytes)}")
        }
        if (expires != null) {
            append(" · ")
            append(if (sub.isExpired) "истекла $expires" else "до $expires")
        }
    }
}

fun trafficFraction(sub: Subscription): Float {
    if (sub.totalBytes <= 0L) return 0f
    return ((sub.uploadBytes + sub.downloadBytes).toDouble() / sub.totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
}

fun formatLastUpdated(timestamp: Long): String {
    if (timestamp <= 0L) return "Ещё не обновлялась"
    val diff = System.currentTimeMillis() - timestamp
    if (diff < 60_000) return "Обновлено только что"
    val minutes = diff / 60_000
    if (minutes < 60) return "Обновлено ${minutes} ${pluralRu(minutes.toInt(), "минуту", "минуты", "минут")} назад"
    val hours = minutes / 60
    if (hours < 24) return "Обновлено ${hours} ${pluralRu(hours.toInt(), "час", "часа", "часов")} назад"
    val days = hours / 24
    if (days == 1L) return "Обновлено вчера"
    if (days < 7) return "Обновлено ${days} ${pluralRu(days.toInt(), "день", "дня", "дней")} назад"
    return "Обновлено " + try {
        Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).format(dateFormatter)
    } catch (_: Exception) {
        "давно"
    }
}

private fun pluralRu(n: Int, one: String, few: String, many: String): String {
    val a = abs(n) % 100
    val b = a % 10
    return when {
        a in 11..19 -> many
        b == 1 -> one
        b in 2..4 -> few
        else -> many
    }
}

fun readClipboardText(context: Context): String? {
    val manager = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip: ClipData = manager.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.trim()?.ifBlank { null }
}
