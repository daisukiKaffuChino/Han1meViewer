package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import io.github.daisukikaffuchino.han1meviewer.USER_AGENT
import io.github.daisukikaffuchino.han1meviewer.logic.network.DohConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class EchHandshakeStatus {
    Accepted,
    Unverified,
    Rejected,
    Skipped,
}

data class EchDiagnosticReport(
    val host: String,
    val dohEndpoint: String,
    val resolvedAddresses: List<String>,
    val systemDnsAddresses: List<String>,
    val dnsMismatchDetected: Boolean,
    val echConfigBytes: Int,
    val echConfigSource: String?,
    val handshakeStatus: EchHandshakeStatus,
    val handshakeProtocol: String,
    val handshakeElapsedMillis: Long,
    val handshakeDetail: String,
    val plainTlsReachable: Boolean?,
    val httpStatus: Int,
    val httpProtocol: String,
    val httpElapsedMillis: Long,
    val error: String? = null,
) {
    val successful: Boolean
        get() = error == null &&
            resolvedAddresses.isNotEmpty() &&
            echConfigBytes > 0 &&
            handshakeStatus == EchHandshakeStatus.Accepted &&
            httpStatus > 0
}

object EchDiagnostics {

    private const val TAG = "HY-ECH-TEST"
    private const val HANDSHAKE_TIMEOUT_MS = 10_000
    private const val PLAIN_TLS_TIMEOUT_MS = 8_000

    suspend fun run(rawHost: String): EchDiagnosticReport = withContext(Dispatchers.IO) {
        val host = normalizeHost(rawHost)
        val dohEndpoint = DohConfig.probeUrl()

        if (host.isBlank() || !EchHosts.shouldTryEch(host)) {
            val reason = if (host.isBlank()) "Host is empty" else "Host is not a DNS hostname: $host"
            EchLog.e(TAG, reason)
            return@withContext EchDiagnosticReport(
                host = host,
                dohEndpoint = dohEndpoint,
                resolvedAddresses = emptyList(),
                systemDnsAddresses = emptyList(),
                dnsMismatchDetected = false,
                echConfigBytes = 0,
                echConfigSource = null,
                handshakeStatus = EchHandshakeStatus.Skipped,
                handshakeProtocol = "",
                handshakeElapsedMillis = 0L,
                handshakeDetail = reason,
                plainTlsReachable = null,
                httpStatus = 0,
                httpProtocol = "",
                httpElapsedMillis = 0L,
                error = reason,
            )
        }

        ConscryptEch.install()
        EchLog.i(TAG, "== Starting ECH diagnostics for $host (DoH=$dohEndpoint) ==")

        // 1. Authoritative DoH resolution (forced live refresh, works even if global useDoH is off)
        val resolved = runCatching {
            EchDoh.resolve(host, allowProbeEndpoint = true, forceRefresh = true)
        }.onFailure {
            EchLog.e(TAG, "[1/4] DoH resolution failed: ${it.message}")
        }.getOrDefault(emptyList())
        val addressStrings = resolved.mapNotNull { it.hostAddress }.distinct()
        if (addressStrings.isEmpty()) {
            EchLog.e(TAG, "[1/4] DoH returned no addresses for $host")
        } else {
            EchLog.i(TAG, "[1/4] DoH resolved $host -> ${addressStrings.joinToString()}")
        }

        // System DNS comparison to detect DNS poisoning
        val systemAddresses = runCatching {
            InetAddress.getAllByName(host).mapNotNull { it.hostAddress }.distinct()
        }.onFailure {
            EchLog.d(TAG, "[1/4] System DNS lookup failed: ${it.message}")
        }.getOrDefault(emptyList())
        val dnsMismatch = detectDnsMismatch(addressStrings, systemAddresses)
        if (systemAddresses.isNotEmpty()) {
            EchLog.i(
                TAG,
                "[1/4] System DNS -> ${systemAddresses.joinToString()}" +
                    if (dnsMismatch) " (mismatch: possible DNS poisoning)" else " (matches DoH)",
            )
        }

        // 2. Fetch validated RFC 9460 ECHConfigList
        val echSource = EchDoh.echSourceHost(host)
        val echConfig = runCatching {
            EchDoh.echConfigList(host, allowProbeEndpoint = true, forceRefresh = true)
        }.onFailure {
            EchLog.e(TAG, "[2/4] ECHConfigList query failed: ${it.message}")
        }.getOrNull()
        if (echConfig == null) {
            EchLog.w(TAG, "[2/4] No valid ECHConfigList returned (source=$echSource)")
        } else {
            EchLog.i(TAG, "[2/4] Validated ECHConfigList (${echConfig.size}B, source=$echSource)")
        }

        // 3. Direct Conscrypt ECH handshake probe + BoringSSL SSL_ech_accepted check + plain TLS contrast
        val probeCandidates = selectProbeAddresses(resolved)
        var handshakeStatus = EchHandshakeStatus.Skipped
        var handshakeProtocol = ""
        var handshakeElapsed = 0L
        var handshakeDetail = ""
        var probedIp: String? = probeCandidates.firstOrNull()?.hostAddress

        if (probeCandidates.isEmpty()) {
            handshakeDetail = "Skipped: no resolved address"
            EchLog.w(TAG, "[3/4] $handshakeDetail")
        } else if (echConfig == null) {
            handshakeDetail = "Skipped: no ECHConfigList"
            EchLog.w(TAG, "[3/4] $handshakeDetail")
        } else {
            for ((index, candidate) in probeCandidates.withIndex()) {
                val ip = candidate.hostAddress ?: continue
                probedIp = ip
                val probe = performEchHandshake(ip = ip, sniHost = host, echWire = echConfig)
                handshakeStatus = probe.status
                handshakeProtocol = probe.protocol
                handshakeElapsed = probe.elapsedMillis
                handshakeDetail = probe.detail
                EchLog.i(
                    TAG,
                    "[3/4] ECH handshake ($ip): status=${probe.status}, protocol=${probe.protocol.ifEmpty { "-" }}, ${probe.elapsedMillis}ms — ${probe.detail}",
                )
                if (probe.status == EchHandshakeStatus.Accepted ||
                    probe.status == EchHandshakeStatus.Unverified ||
                    index == probeCandidates.lastIndex
                ) {
                    break
                }
            }
        }

        val plainTlsReachable = probedIp?.let { ip ->
            val ok = performPlainTlsHandshake(ip = ip, sniHost = host)
            EchLog.i(
                TAG,
                "[3/4] Plain TLS contrast ($ip): ${if (ok) "reachable" else "blocked/failed"}",
            )
            ok
        }

        // 4. End-to-end HTTP over Conscrypt ECH request (independent of global useEch / proxy toggle)
        var httpStatus = 0
        var httpProtocol = ""
        var httpElapsed = 0L
        var error: String? = null
        if (resolved.isNotEmpty() && ConscryptEch.ready) {
            try {
                val diagnosticClient = OkHttpClient.Builder()
                    .proxy(Proxy.NO_PROXY)
                    .sslSocketFactory(ConscryptEch.socketFactory, ConscryptEch.trustManager)
                    .dns { hostname ->
                        if (normalizeHost(hostname) == host) resolved else EchDoh.resolve(hostname, allowProbeEndpoint = true)
                    }
                    .cookieJar(CookieJar.NO_COOKIES)
                    .addInterceptor(EchRetryInterceptor())
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()

                val request = Request.Builder()
                    .url("https://$host/")
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()
                val startedAt = System.currentTimeMillis()
                diagnosticClient.newCall(request).execute().use { response ->
                    httpElapsed = System.currentTimeMillis() - startedAt
                    httpStatus = response.code
                    httpProtocol = response.protocol.toString()
                    EchLog.i(
                        TAG,
                        "[4/4] HTTP + ECH response: HTTP $httpStatus, protocol=$httpProtocol, ${httpElapsed}ms",
                    )
                }
            } catch (throwable: Throwable) {
                error = throwable.message ?: throwable.javaClass.simpleName
                EchLog.e(TAG, "[4/4] HTTP + ECH request failed: $error")
            }
        } else if (resolved.isEmpty()) {
            error = "DoH resolution returned no addresses"
        } else {
            error = "Conscrypt ECH is not ready"
        }

        EchDiagnosticReport(
            host = host,
            dohEndpoint = dohEndpoint,
            resolvedAddresses = addressStrings,
            systemDnsAddresses = systemAddresses,
            dnsMismatchDetected = dnsMismatch,
            echConfigBytes = echConfig?.size ?: 0,
            echConfigSource = if (echConfig != null) echSource else null,
            handshakeStatus = handshakeStatus,
            handshakeProtocol = handshakeProtocol,
            handshakeElapsedMillis = handshakeElapsed,
            handshakeDetail = handshakeDetail,
            plainTlsReachable = plainTlsReachable,
            httpStatus = httpStatus,
            httpProtocol = httpProtocol,
            httpElapsedMillis = httpElapsed,
            error = error,
        ).also { report ->
            EchLog.i(
                TAG,
                when {
                    report.successful -> "== ECH diagnostics PASSED (SSL_ech_accepted=true) =="
                    report.httpStatus > 0 -> "== ECH diagnostics PARTIAL (handshake=${report.handshakeStatus}) =="
                    else -> "== ECH diagnostics FAILED =="
                },
            )
        }
    }

    internal fun normalizeHost(rawHost: String): String =
        rawHost.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore(':')
            .trimEnd('.')
            .lowercase(Locale.ROOT)

    internal fun detectDnsMismatch(
        dohAddresses: List<String>,
        systemAddresses: List<String>,
    ): Boolean = dohAddresses.isNotEmpty() &&
        systemAddresses.isNotEmpty() &&
        systemAddresses.none { it in dohAddresses }

    private fun selectProbeAddresses(addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.isEmpty()) return emptyList()
        val firstV4 = addresses.firstOrNull { it is Inet4Address }
        val firstOther = addresses.firstOrNull { it !is Inet4Address }
        return listOfNotNull(firstV4, firstOther).ifEmpty { listOf(addresses.first()) }
    }

    private data class HandshakeProbe(
        val status: EchHandshakeStatus,
        val protocol: String,
        val elapsedMillis: Long,
        val detail: String,
    )

    private fun performEchHandshake(
        ip: String,
        sniHost: String,
        echWire: ByteArray,
    ): HandshakeProbe {
        val factory = ConscryptEch.testSocketFactoryWithEch(sniHost, echWire)
            ?: return HandshakeProbe(
                status = EchHandshakeStatus.Rejected,
                protocol = "",
                elapsedMillis = 0L,
                detail = "Conscrypt ECH factory unavailable",
            )
        val startedAt = System.currentTimeMillis()
        val rawSocket = Socket()
        return try {
            rawSocket.connect(InetSocketAddress(ip, 443), HANDSHAKE_TIMEOUT_MS)
            (factory.createSocket(rawSocket, sniHost, 443, true) as SSLSocket).use { sslSocket ->
                sslSocket.soTimeout = HANDSHAKE_TIMEOUT_MS
                try {
                    val params = sslSocket.sslParameters
                    params.serverNames = listOf(SNIHostName(sniHost))
                    sslSocket.sslParameters = params
                } catch (_: Throwable) {
                }
                sslSocket.startHandshake()
                val elapsed = System.currentTimeMillis() - startedAt
                val protocol = sslSocket.session.protocol.orEmpty()
                when (ConscryptEch.inspectEchAccepted(sslSocket)) {
                    true -> HandshakeProbe(
                        status = EchHandshakeStatus.Accepted,
                        protocol = protocol,
                        elapsedMillis = elapsed,
                        detail = "SSL_ech_accepted=true (sni=encrypted)",
                    )

                    false -> HandshakeProbe(
                        status = EchHandshakeStatus.Rejected,
                        protocol = protocol,
                        elapsedMillis = elapsed,
                        detail = "SSL_ech_accepted=false (server did not accept ECH)",
                    )

                    null -> HandshakeProbe(
                        status = EchHandshakeStatus.Unverified,
                        protocol = protocol,
                        elapsedMillis = elapsed,
                        detail = "Handshake OK, ECH acceptance hook unavailable",
                    )
                }
            }
        } catch (throwable: Throwable) {
            try {
                rawSocket.close()
            } catch (_: Throwable) {
            }
            val elapsed = System.currentTimeMillis() - startedAt
            val msg = (throwable.message ?: throwable.javaClass.simpleName).take(140)
            HandshakeProbe(
                status = EchHandshakeStatus.Rejected,
                protocol = "",
                elapsedMillis = elapsed,
                detail = msg,
            )
        }
    }

    private fun performPlainTlsHandshake(ip: String, sniHost: String): Boolean {
        val rawSocket = Socket()
        return try {
            rawSocket.connect(InetSocketAddress(ip, 443), PLAIN_TLS_TIMEOUT_MS)
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            (factory.createSocket(rawSocket, sniHost, 443, true) as SSLSocket).use { sslSocket ->
                sslSocket.soTimeout = PLAIN_TLS_TIMEOUT_MS
                try {
                    val params = sslSocket.sslParameters
                    params.serverNames = listOf(SNIHostName(sniHost))
                    sslSocket.sslParameters = params
                } catch (_: Throwable) {
                }
                sslSocket.startHandshake()
                true
            }
        } catch (_: Throwable) {
            try {
                rawSocket.close()
            } catch (_: Throwable) {
            }
            false
        }
    }
}
