package com.luma.vpn.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class FetchedSubscription(
    val links: List<String>,
    val meta: SubscriptionMeta,
)

class SubscriptionFetcher(
    private val client: OkHttpClient = defaultClient(),
) {
    fun fetch(url: String): FetchedSubscription {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "LumaVPN/1.0 (Android)")
            .header("Accept", "*/*")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Сервер вернул HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val headers = response.headers.toMultimap()
                .entries
                .associate { it.key.lowercase(Locale.US) to it.value.lastOrNull().orEmpty() }
            val meta = SubscriptionCodec.parseHeaders(headers)
            val links = SubscriptionCodec.decodeBody(body)
            return FetchedSubscription(links, meta)
        }
    }

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        fun describeError(error: Throwable): String = when (error) {
            is UnknownHostException -> "Не удалось найти сервер (проверьте интернет и адрес)"
            is SocketTimeoutException -> "Сервер не ответил вовремя"
            is SSLException -> "Ошибка защищённого соединения (TLS)"
            is IOException -> error.message?.ifBlank { "Ошибка сети" } ?: "Ошибка сети"
            else -> error.message?.ifBlank { null } ?: "Ошибка приложения (${error.javaClass.simpleName})"
        }
    }
}
