package io.github.daisukikaffuchino.han1meviewer.logic.network

import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.AppSettings
import io.github.daisukikaffuchino.han1meviewer.logic.model.ProxyType
import io.github.daisukikaffuchino.han1meviewer.logic.model.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

class HProxySelectorTest {

    @Test
    fun explicitProxyAppliesToCoreDomain() = runBlocking {
        SettingsRepository.update {
            it.copy(
                proxyType = ProxyType.Http,
                proxyIp = "127.0.0.1",
                proxyPort = 8080,
            )
        }

        val proxies = HProxySelector().select(URI("https://hanime1.me/"))

        assertEquals(1, proxies.size)
        assertEquals(Proxy.Type.HTTP, proxies.single().type())
        assertEquals(
            InetSocketAddress("127.0.0.1", 8080),
            proxies.single().address(),
        )
    }

    @Test
    fun directRouteUsesNoProxyForCoreDomain() = runBlocking {
        SettingsRepository.update { it.copy(proxyType = ProxyType.Direct) }

        val proxies = HProxySelector().select(URI("https://hanime1.me/"))

        assertEquals(listOf(Proxy.NO_PROXY), proxies)
    }

    @Test
    fun runtimeSwitchBetweenSystemAndDirectUpdatesSameSelectorInstance() = runBlocking {
        val systemProxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("10.0.0.2", 8888))
        val fakeSystemSelector = RecordingProxySelector(mutableListOf(systemProxy))
        val selector = HProxySelector(systemFallback = fakeSystemSelector)

        SettingsRepository.update { it.copy(proxyType = ProxyType.System) }
        assertEquals(listOf(systemProxy), selector.select(URI("https://hanime1.me/")))

        SettingsRepository.update { it.copy(proxyType = ProxyType.Direct) }
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI("https://hanime1.me/")))

        SettingsRepository.update { it.copy(proxyType = ProxyType.System) }
        assertEquals(listOf(systemProxy), selector.select(URI("https://hanime1.me/")))
    }

    @Test
    fun installAsDefaultInDirectModeStillRestoresOriginalSystemProxyWhenSwitchedToSystem() = runBlocking {
        val previousDefault = ProxySelector.getDefault()
        val systemProxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("10.0.0.9", 7890))
        val fakeSystemSelector = RecordingProxySelector(mutableListOf(systemProxy))
        try {
            SettingsRepository.update { it.copy(proxyType = ProxyType.Direct) }
            ProxySelector.setDefault(fakeSystemSelector)

            HProxySelector.installAsDefault()
            assertEquals(listOf(Proxy.NO_PROXY), ProxySelector.getDefault().select(URI("https://hanime1.me/")))

            SettingsRepository.update { it.copy(proxyType = ProxyType.System) }
            // 既有默认实例与新建实例均应正确委托至原始系统选择器，绝不自指递归或滞留 Direct
            assertEquals(listOf(systemProxy), ProxySelector.getDefault().select(URI("https://hanime1.me/")))
            assertEquals(listOf(systemProxy), HProxySelector().select(URI("https://hanime1.me/")))
        } finally {
            ProxySelector.setDefault(previousDefault)
        }
    }

    @Test
    fun connectFailedForwardsToSystemSelectorWithoutCallingSelect() = runBlocking {
        val systemProxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("10.0.0.5", 8080))
        val fakeSystemSelector = RecordingProxySelector(mutableListOf(systemProxy))
        val selector = HProxySelector(systemFallback = fakeSystemSelector)

        SettingsRepository.update { it.copy(proxyType = ProxyType.System) }
        val uri = URI("https://hanime1.me/")
        val addr = InetSocketAddress.createUnresolved("10.0.0.5", 8080)
        selector.connectFailed(uri, addr, IOException("boom"))

        assertEquals(0, fakeSystemSelector.selectCalls)
        assertEquals(1, fakeSystemSelector.connectFailedCalls)
    }

    private class RecordingProxySelector(
        private val proxies: MutableList<Proxy>,
    ) : ProxySelector() {
        var selectCalls = 0
        var connectFailedCalls = 0

        override fun select(uri: URI?): MutableList<Proxy> {
            selectCalls++
            return proxies.toMutableList()
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            connectFailedCalls++
        }
    }

    private class FakeSettingsStore(initial: AppSettings) : SettingsStore {
        override val settings = MutableStateFlow(initial)

        override suspend fun update(transform: (AppSettings) -> AppSettings) {
            settings.value = transform(settings.value)
        }
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun installSettingsRepository() {
            try {
                SettingsRepository.install(FakeSettingsStore(AppSettings()))
            } catch (_: Throwable) {
            }
        }
    }
}
