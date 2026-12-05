package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import android.annotation.SuppressLint
import okhttp3.Interceptor
import okhttp3.Response
import org.conscrypt.Conscrypt
import org.conscrypt.DomainEncryptionMode
import org.conscrypt.NetworkSecurityPolicy
import org.conscrypt.metrics.CertificateTransparencyVerificationReason
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * In-process ECH transport backed by Conscrypt (BoringSSL).
 *
 * Conscrypt locates the network policy via reflection on
 * [PolicyTrustManager.getNetworkSecurityPolicy]. Keep that method public and
 * keep the class un-obfuscated in ProGuard, otherwise ECH silently falls back
 * to DISABLED.
 */
object ConscryptEch {

    private const val TAG = "HY-ECH"

    @Volatile
    var ready = false
        private set

    private val provider: java.security.Provider by lazy { Conscrypt.newProvider() }

    private val systemTrustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw IllegalStateException("System X509TrustManager is unavailable")
    }

    val trustManager: X509TrustManager by lazy { PolicyTrustManager(systemTrustManager) }

    private val sslContext: SSLContext by lazy {
        SSLContext.getInstance("TLSv1.3", provider).apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
    }

    val socketFactory: SSLSocketFactory by lazy { EchSocketFactory(sslContext.socketFactory) }

    private val echRequiredHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val configuredEchHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val echUnavailable: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun install(): Boolean {
        if (ready) return true
        return runCatching {
            provider
            sslContext
            socketFactory
            ready = true
            EchLog.i(TAG, "Conscrypt ECH ready, version=${Conscrypt.version()}")
            true
        }.getOrElse { throwable ->
            EchLog.e(TAG, "Conscrypt ECH initialization failed: ${throwable.message}")
            false
        }
    }

    fun versionString(): String = runCatching {
        Conscrypt.version()?.toString()
    }.getOrNull() ?: "unknown"

    @SuppressLint("CustomX509TrustManager")
    class PolicyTrustManager(private val delegate: X509TrustManager) : X509TrustManager {

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            delegate.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            delegate.checkServerTrusted(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

        @Suppress("unused")
        fun getNetworkSecurityPolicy(): NetworkSecurityPolicy = POLICY
    }

    private val POLICY = object : NetworkSecurityPolicy {
        override fun isCertificateTransparencyVerificationRequired(hostname: String?): Boolean =
            false

        override fun getCertificateTransparencyVerificationReason(hostname: String?):
            CertificateTransparencyVerificationReason =
            CertificateTransparencyVerificationReason.UNKNOWN

        override fun getDomainEncryptionMode(hostname: String?): DomainEncryptionMode =
            when {
                hostname == null -> DomainEncryptionMode.DISABLED
                isEchRequired(hostname) -> DomainEncryptionMode.REQUIRED
                hasConfiguredEchHost(hostname) -> DomainEncryptionMode.OPPORTUNISTIC
                else -> DomainEncryptionMode.DISABLED
            }
    }

    private fun normalizeHost(host: String): String =
        host.trim().trimEnd('.').lowercase(Locale.ROOT)

    /**
     * Core Hanime hosts require ECH on direct routes. Non-core hosts are upgraded to
     * required only after an actual `ECH_REJECTED` response on a direct route.
     */
    fun isEchRequired(host: String): Boolean =
        EchTransportPolicy.shouldFailClosed(host) ||
            (!EchTransportPolicy.isProxyRoute() && normalizeHost(host) in echRequiredHosts)

    fun markEchRequired(host: String) {
        val normalized = normalizeHost(host)
        if (echRequiredHosts.add(normalized)) {
            EchLog.i(TAG, "ECH_REQUIRED evidence recorded for host=$normalized")
        }
    }

    fun clearEchRequiredNonCore() {
        echRequiredHosts.clear()
    }

    private fun markConfiguredEchHost(host: String) {
        configuredEchHosts.add(normalizeHost(host))
    }

    private fun hasConfiguredEchHost(host: String): Boolean =
        normalizeHost(host) in configuredEchHosts

    fun clearConfiguredEchHost(host: String) {
        configuredEchHosts.remove(normalizeHost(host))
    }

    fun clearConfiguredEchHosts() {
        configuredEchHosts.clear()
    }

    fun markEchUnavailable(host: String) {
        val normalized = normalizeHost(host)
        if (echUnavailable.add(normalized)) {
            EchLog.d(TAG, "Direct-TLS fallback observed for host=$normalized")
        }
    }

    fun echUnavailableHosts(): List<String> = echUnavailable.sorted()

    fun clearEchUnavailable() {
        echUnavailable.clear()
    }

    /**
     * Diagnostic socket factory for [EchDiagnostics]: injects the supplied validated
     * [echWire] on sockets targeting [host] without mutating regular OkHttp clients.
     */
    fun testSocketFactoryWithEch(host: String, echWire: ByteArray): SSLSocketFactory? {
        if (!install()) return null
        return runCatching {
            val base = sslContext.socketFactory
            object : SSLSocketFactory() {
                override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites

                override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites

                private fun prepare(socket: Socket): Socket {
                    if (socket is SSLSocket) {
                        markConfiguredEchHost(host)
                        try {
                            Conscrypt.setEchConfigList(socket, echWire)
                        } catch (throwable: Throwable) {
                            clearConfiguredEchHost(host)
                            throw IOException(
                                "setEchConfigList failed during diagnostic probe: ${throwable.message}",
                                throwable,
                            )
                        }
                    }
                    return socket
                }

                override fun createSocket(
                    s: Socket,
                    h: String,
                    p: Int,
                    autoClose: Boolean,
                ): Socket = prepare(base.createSocket(s, h, p, autoClose))

                override fun createSocket(h: String, p: Int): Socket =
                    prepare(base.createSocket(h, p))

                override fun createSocket(
                    h: String,
                    p: Int,
                    localHost: InetAddress,
                    localPort: Int,
                ): Socket = prepare(base.createSocket(h, p, localHost, localPort))

                override fun createSocket(address: InetAddress, p: Int): Socket =
                    prepare(base.createSocket(address, p))

                override fun createSocket(
                    address: InetAddress,
                    p: Int,
                    localAddress: InetAddress,
                    localPort: Int,
                ): Socket = prepare(base.createSocket(address, p, localAddress, localPort))
            }
        }.onFailure {
            EchLog.w(TAG, "testSocketFactoryWithEch failed: ${it.message}")
        }.getOrNull()
    }

    /**
     * Checks whether BoringSSL confirmed ECH acceptance on a completed [SSLSocket] handshake.
     *
     * Returns `true` if ECH was accepted (`SSL_ech_accepted == true`), `false` if not accepted,
     * or `null` when the Conscrypt build does not expose an inspection hook.
     */
    fun inspectEchAccepted(socket: SSLSocket): Boolean? {
        // 1. Public/future getEchAccepted() on socket or session
        try {
            val method = socket.javaClass.getMethod("getEchAccepted")
            (method.invoke(socket) as? Boolean)?.let { return it }
        } catch (_: Throwable) {
        }
        try {
            val session = socket.session
            val method = session.javaClass.getMethod("getEchAccepted")
            (method.invoke(session) as? Boolean)?.let { return it }
        } catch (_: Throwable) {
        }

        // 2. Conscrypt 2.10.0 BoringSSL hook: ConscryptEngineSocket -> engine -> ssl -> NativeCrypto.SSL_ech_accepted
        return runCatching {
            val engineField = findField(socket.javaClass, "engine") ?: return null
            engineField.isAccessible = true
            val engine = engineField.get(socket) ?: return null

            val nativeSslField = findField(engine.javaClass, "ssl") ?: return null
            nativeSslField.isAccessible = true
            val nativeSsl = nativeSslField.get(engine) ?: return null

            val sslPtrField = findField(nativeSsl.javaClass, "ssl") ?: return null
            sslPtrField.isAccessible = true
            val sslPtr = sslPtrField.getLong(nativeSsl)
            if (sslPtr == 0L) return null

            val nativeCryptoClass = Class.forName(
                "org.conscrypt.NativeCrypto",
                false,
                socket.javaClass.classLoader,
            )
            val method = nativeCryptoClass.getDeclaredMethod(
                "SSL_ech_accepted",
                Long::class.javaPrimitiveType,
                nativeSsl.javaClass,
            )
            method.isAccessible = true
            method.invoke(null, sslPtr, nativeSsl) as? Boolean
        }.onFailure {
            EchLog.d(TAG, "Unable to inspect NativeCrypto.SSL_ech_accepted: ${it.message}")
        }.getOrNull()
    }

    private fun findField(clazz: Class<*>, name: String): java.lang.reflect.Field? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            try {
                return current.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private class EchSocketFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        private fun prepare(socket: Socket, host: String?): Socket {
            if (host == null || socket !is SSLSocket || !EchHosts.shouldTryEch(host)) {
                return socket
            }

            val normalized = normalizeHost(host)
            val required = isEchRequired(normalized)
            val config = EchDoh.echConfigList(normalized)
            if (config == null) {
                clearConfiguredEchHost(normalized)
                if (required) {
                    throw IOException("ECH is required for host=$normalized, but no valid ECHConfigList is available")
                }
                EchLog.d(TAG, "No target-host ECHConfigList for host=$normalized; using verified TLS")
                return socket
            }

            markConfiguredEchHost(normalized)
            return try {
                Conscrypt.setEchConfigList(socket, config)
                EchLog.d(TAG, "Injected validated ECH host=$normalized bytes=${config.size} required=$required")
                socket
            } catch (throwable: Throwable) {
                clearConfiguredEchHost(normalized)
                if (required) {
                    throw IOException("Failed to inject ECHConfigList for $normalized", throwable)
                }
                EchLog.w(TAG, "Failed to inject ECH for $normalized: ${throwable.message}")
                socket
            }
        }

        override fun createSocket(
            socket: Socket,
            host: String,
            port: Int,
            autoClose: Boolean,
        ): Socket = prepare(delegate.createSocket(socket, host, port, autoClose), host)

        override fun createSocket(host: String, port: Int): Socket =
            prepare(delegate.createSocket(host, port), host)

        override fun createSocket(
            host: String,
            port: Int,
            localHost: InetAddress,
            localPort: Int,
        ): Socket = prepare(delegate.createSocket(host, port, localHost, localPort), host)

        override fun createSocket(host: InetAddress, port: Int): Socket =
            delegate.createSocket(host, port)

        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int,
        ): Socket = delegate.createSocket(address, port, localAddress, localPort)
    }
}

class EchRetryInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        return try {
            chain.proceed(request)
        } catch (throwable: Throwable) {
            if (!isEchRejected(throwable)) throw throwable

            if (!EchTransportPolicy.isProxyRoute()) {
                ConscryptEch.markEchRequired(host)
                EchLog.i("HY-ECH", "ECH_REJECTED for host=$host; refreshing ECHConfigList and retrying once")
            } else {
                EchLog.i("HY-ECH", "ECH_REJECTED for host=$host on proxy route; refreshing config")
            }
            EchDoh.invalidateEch(host)
            chain.proceed(request)
        }
    }

    private fun isEchRejected(throwable: Throwable): Boolean =
        generateSequence(throwable) { it.cause }.any { cause ->
            cause.javaClass.simpleName.contains("EchRejected", ignoreCase = true) ||
                cause.message?.contains("ECH_REJECTED", ignoreCase = true) == true
        }
}
