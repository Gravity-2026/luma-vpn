package com.luma.vpn.vpn

import android.net.DnsResolver
import android.net.Network
import android.os.Build
import android.os.CancellationSignal
import android.system.ErrnoException
import androidx.annotation.RequiresApi
import io.nekohasekai.libbox.LocalDNSExchangeResult
import io.nekohasekai.libbox.LocalDNSLookupResult
import io.nekohasekai.libbox.LocalDNSTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Resolves domains with the Android system resolver on the current non-VPN network.
 * The core uses it for the "local" DNS server, including resolving the proxy server address.
 */
object LocalResolver : LocalDNSTransport {
    @Volatile
    var defaultNetwork: Network? = null

    override fun raw(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    @RequiresApi(Build.VERSION_CODES.Q)
    override suspend fun exchange(message: ByteArray): LocalDNSExchangeResult {
        val network = defaultNetwork ?: error("missing default interface")
        return suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            val callback = object : DnsResolver.Callback<ByteArray> {
                override fun onAnswer(answer: ByteArray, rcode: Int) {
                    if (!continuation.isActive) return
                    if (rcode == 0) {
                        continuation.resume(LocalDNSExchangeResult(answer, 0, 0))
                    } else {
                        continuation.resume(LocalDNSExchangeResult(ByteArray(0), rcode, 0))
                    }
                }

                override fun onError(error: DnsResolver.DnsException) {
                    if (!continuation.isActive) return
                    val cause = error.cause
                    if (cause is ErrnoException) {
                        continuation.resume(LocalDNSExchangeResult(ByteArray(0), 0, cause.errno))
                    } else {
                        continuation.resumeWithException(error)
                    }
                }
            }
            DnsResolver.getInstance().rawQuery(
                network,
                message,
                DnsResolver.FLAG_NO_RETRY,
                Dispatchers.IO.asExecutor(),
                signal,
                callback,
            )
        }
    }

    override suspend fun lookup(network: String, domain: String): LocalDNSLookupResult {
        val net = defaultNetwork ?: error("missing default interface")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                val callback = object : DnsResolver.Callback<List<InetAddress>> {
                    override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                        if (!continuation.isActive) return
                        if (rcode == 0) {
                            val addresses = answer.mapNotNull { it.hostAddress?.substringBefore('%') }
                            continuation.resume(LocalDNSLookupResult(addresses, 0, 0))
                        } else {
                            continuation.resume(LocalDNSLookupResult(emptyList(), rcode, 0))
                        }
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        if (!continuation.isActive) return
                        val cause = error.cause
                        if (cause is ErrnoException) {
                            continuation.resume(LocalDNSLookupResult(emptyList(), 0, cause.errno))
                        } else {
                            continuation.resumeWithException(error)
                        }
                    }
                }
                val resolver = DnsResolver.getInstance()
                val executor = Dispatchers.IO.asExecutor()
                when {
                    network.endsWith("4") -> resolver.query(
                        net, domain, DnsResolver.TYPE_A, DnsResolver.FLAG_NO_RETRY, executor, signal, callback,
                    )
                    network.endsWith("6") -> resolver.query(
                        net, domain, DnsResolver.TYPE_AAAA, DnsResolver.FLAG_NO_RETRY, executor, signal, callback,
                    )
                    else -> resolver.query(
                        net, domain, DnsResolver.FLAG_NO_RETRY, executor, signal, callback,
                    )
                }
            }
        }
        return suspendCancellableCoroutine { continuation ->
            Dispatchers.IO.asExecutor().execute {
                if (!continuation.isActive) return@execute
                try {
                    val answer = net.getAllByName(domain)
                    if (continuation.isActive) {
                        continuation.resume(LocalDNSLookupResult(answer.mapNotNull { it.hostAddress }, 0, 0))
                    }
                } catch (_: UnknownHostException) {
                    if (continuation.isActive) {
                        continuation.resume(LocalDNSLookupResult(emptyList(), RCODE_NXDOMAIN, 0))
                    }
                } catch (e: Throwable) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        }
    }

    private const val RCODE_NXDOMAIN = 3
}
