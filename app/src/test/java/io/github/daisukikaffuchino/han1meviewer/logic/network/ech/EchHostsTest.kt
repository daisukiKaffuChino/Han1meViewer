package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import io.github.daisukikaffuchino.han1meviewer.logic.network.interceptor.MediaCdnRefererInterceptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EchHostsTest {

    @Test
    fun coreDomainsIncludeExactHostAndSubdomains() {
        assertTrue(EchHosts.isCoreDomain("hanime1.me"))
        assertTrue(EchHosts.isCoreDomain("www.hanime1.me."))
        assertTrue(EchHosts.isCoreDomain("JAVCHU.COM"))
        assertFalse(EchHosts.isCoreDomain("cdn.example.com"))
        assertFalse(EchHosts.isCoreDomain(""))
    }

    @Test
    fun shouldTryEchAllowsDnsHostnamesAndRejectsIpLiterals() {
        assertTrue(EchHosts.shouldTryEch("hanime1.me"))
        assertTrue(EchHosts.shouldTryEch("cdn.example.com"))
        assertFalse(EchHosts.shouldTryEch(""))
        assertFalse(EchHosts.shouldTryEch("   "))
        assertFalse(EchHosts.shouldTryEch("172.64.229.69"))
        assertFalse(EchHosts.shouldTryEch("2606:4700:4700::1111"))
        assertFalse(EchHosts.shouldTryEch("[2606:4700:4700::1111]"))
    }

    @Test
    fun echSourceHostUsesCloudflareLiveSourceOnlyForCoreDomains() {
        assertEquals(EchDoh.LIVE_SOURCE_HOST, EchDoh.echSourceHost("hanime1.me"))
        assertEquals(EchDoh.LIVE_SOURCE_HOST, EchDoh.echSourceHost("www.javchu.com"))
        assertEquals("cdn.example.com", EchDoh.echSourceHost("CDN.EXAMPLE.COM."))
    }

    @Test
    fun mediaCdnRefererMatchesOnlyImageCdnHosts() {
        assertTrue(MediaCdnRefererInterceptor.isImageCdnHost("vdownload.hembed.com"))
        assertTrue(MediaCdnRefererInterceptor.isImageCdnHost("1497203185.rsc.cdn77.org."))
        assertFalse(MediaCdnRefererInterceptor.isImageCdnHost("hanime1.me"))
        assertFalse(MediaCdnRefererInterceptor.isImageCdnHost("www.getchu.com"))
        assertFalse(MediaCdnRefererInterceptor.isImageCdnHost(null))
    }

    @Test
    fun diagnosticsHelpersNormalizeHostAndDetectDnsMismatch() {
        assertEquals("hanime1.me", EchDiagnostics.normalizeHost("https://HANIME1.ME/watch?v=1"))
        assertEquals("javchu.com", EchDiagnostics.normalizeHost("javchu.com:443/"))
        assertTrue(EchDiagnostics.detectDnsMismatch(listOf("104.26.1.1"), listOf("127.0.0.1")))
        assertFalse(EchDiagnostics.detectDnsMismatch(listOf("104.26.1.1", "104.26.1.2"), listOf("104.26.1.2")))
        assertFalse(EchDiagnostics.detectDnsMismatch(listOf("104.26.1.1"), emptyList()))
    }
}
