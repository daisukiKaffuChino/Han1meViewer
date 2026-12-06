package io.github.daisukikaffuchino.han1meviewer.logic.network

import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import okhttp3.internal.proxy.NullProxySelector
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 受 [EhViewer_CN_SXJ 中 EhProxySelector](https://github.com/xiaojieonly/Ehviewer_CN_SXJ/blob/BiLi_PC_Gamer/app/src/main/java/com/hippo/ehviewer/EhProxySelector.java)
 * 的启发，Han1meViewer 也将使用 [HProxySelector] 来实现代理功能。
 *
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2023/10/07 007 17:32
 */
class HProxySelector(
    private val systemFallback: ProxySelector? = null,
) : ProxySelector() {

    companion object {
        const val TYPE_DIRECT = 0
        const val TYPE_SYSTEM = 1
        const val TYPE_HTTP = 2
        const val TYPE_SOCKS = 3

        private val ipv4Regex =
            Regex("^(([01]?\\d\\d?|2[0-4]\\d|25[0-5])\\.){3}([01]?\\d\\d?|2[0-4]\\d|25[0-5])$")

        /**
         * 安装全局 [HProxySelector] 之前捕获的系统原始 [ProxySelector]。
         * 仅在初始非 [HProxySelector] 实例时记录，避免递归捕获自身导致死循环或系统代理失效。
         */
        @Volatile
        private var systemDefault: ProxySelector = captureSystemDefault()

        private fun captureSystemDefault(): ProxySelector {
            val current = getDefault()
            return if (current != null && current !is HProxySelector) current else NullProxySelector
        }

        /**
         * 安装为 JVM 默认 [ProxySelector]，安装前先固化原始系统选择器。
         */
        fun installAsDefault() {
            val current = getDefault()
            if (current != null && current !is HProxySelector) {
                systemDefault = current
            }
            setDefault(HProxySelector())
        }

        fun validateIp(ip: String): Boolean {
            return ipv4Regex.matches(ip)
        }

        fun validatePort(port: Int): Boolean {
            return port in 0..65535
        }

        // #issue-39: 代理沒有應用到 WebView 上，只能通過此種方式來全局代理。
        fun rebuildNetwork() {
            val properties = System.getProperties()
            when (SettingsRepository.proxyType) {
                TYPE_HTTP, TYPE_SOCKS -> {
                    properties["proxySet"] = true.toString()
                    properties["proxyHost"] = SettingsRepository.proxyIp
                    properties["proxyPort"] = SettingsRepository.proxyPort.toString()
                }

                else -> {
                    properties["proxySet"] = false.toString()
                    properties["proxyHost"] = ""
                    properties["proxyPort"] = ""
                }
            }
        }
    }

    private fun resolveSystemSelector(): ProxySelector {
        if (systemFallback != null) return systemFallback
        val currentDefault = getDefault()
        if (currentDefault != null && currentDefault !is HProxySelector) {
            return currentDefault
        }
        return systemDefault
    }

    override fun select(uri: URI?): MutableList<Proxy> {
        return when (val type = SettingsRepository.proxyType) {
            TYPE_DIRECT -> mutableListOf(Proxy.NO_PROXY)
            TYPE_SYSTEM -> resolveSystemSelector().select(uri)?.toMutableList()
                ?: mutableListOf(Proxy.NO_PROXY)
            TYPE_HTTP, TYPE_SOCKS -> {
                val ip = SettingsRepository.proxyIp
                val port = SettingsRepository.proxyPort
                if (ip.isNotBlank() && validatePort(port)) {
                    val inetAddress = runCatching { InetAddress.getByName(ip) }.getOrNull()
                    if (inetAddress != null) {
                        val socketAddress = InetSocketAddress(inetAddress, port)
                        return mutableListOf(
                            Proxy(
                                if (type == TYPE_HTTP) Proxy.Type.HTTP else Proxy.Type.SOCKS,
                                socketAddress,
                            ),
                        )
                    }
                }
                resolveSystemSelector().select(uri)?.toMutableList()
                    ?: mutableListOf(Proxy.NO_PROXY)
            }

            else -> mutableListOf(Proxy.NO_PROXY)
        }
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        if (SettingsRepository.proxyType == TYPE_SYSTEM) {
            resolveSystemSelector().connectFailed(uri, sa, ioe)
        }
    }
}
