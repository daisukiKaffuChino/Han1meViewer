package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import io.github.daisukikaffuchino.han1meviewer.logic.model.AppSettings
import io.github.daisukikaffuchino.han1meviewer.logic.model.ProxyType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EchTransportPolicyTest {

    @Test
    fun echDefaultsToOff() {
        assertFalse(AppSettings().useEch)
    }

    @Test
    fun directRouteAllowsFailClosedForCoreDomains() {
        val direct = ProxyType.Direct.id

        assertFalse(EchTransportPolicy.isProxyRoute(direct))
        assertTrue(EchTransportPolicy.shouldFailClosed("hanime1.me", direct))
    }

    @Test
    fun everyProxyModeDisablesFailClosed() {
        val proxyTypes = listOf(
            ProxyType.System.id,
            ProxyType.Http.id,
            ProxyType.Socks.id,
        )

        proxyTypes.forEach { proxyType ->
            assertTrue(EchTransportPolicy.isProxyRoute(proxyType))
            assertFalse(EchTransportPolicy.shouldFailClosed("hanime1.me", proxyType))
        }
    }

    @Test
    fun nonCoreHostsNeverFailClosed() {
        assertFalse(EchTransportPolicy.shouldFailClosed("cdn.example.com", ProxyType.Direct.id))
    }
}
