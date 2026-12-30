package io.github.daisukikaffuchino.han1meviewer.logic.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SiteRotationMonitorTest {

    @Before
    fun setUp() {
        SiteRotationMonitor.resetForTest()
    }

    @After
    fun tearDown() {
        SiteRotationMonitor.resetForTest()
    }

    @Test
    fun detectRotation_replacesHostAndPreservesCustomMirrorPath() {
        val proposed = SiteRotationMonitor.detectRotation(
            requestUrl = "https://www.hanime163.com/watch?v=123".toHttpUrl(),
            finalUrl = "https://www.hanime166.com/watch?v=123".toHttpUrl(),
            configuredBaseUrl = "https://www.hanime163.com/",
            userConfiguredSiteUrl = "https://www.hanime163.com/enter",
        )
        assertEquals("https://www.hanime166.com/enter", proposed)
    }

    @Test
    fun detectRotation_preservesTrailingSlashAndNonDefaultPort() {
        val standard = SiteRotationMonitor.detectRotation(
            requestUrl = "https://hanime1.com/".toHttpUrl(),
            finalUrl = "https://hanimeone.me/".toHttpUrl(),
            configuredBaseUrl = "https://hanime1.com/",
            userConfiguredSiteUrl = "https://hanime1.com/",
        )
        assertEquals("https://hanimeone.me/", standard)

        val customPort = SiteRotationMonitor.detectRotation(
            requestUrl = "https://old.example/".toHttpUrl(),
            finalUrl = "https://new.example:8443/home".toHttpUrl(),
            configuredBaseUrl = "https://old.example/",
            userConfiguredSiteUrl = "https://old.example/app",
        )
        assertEquals("https://new.example:8443/app", customPort)
    }

    @Test
    fun detectRotation_ignoresOtherOriginsAndSameOriginRedirects() {
        val otherOrigin = SiteRotationMonitor.detectRotation(
            requestUrl = "https://probe.example/".toHttpUrl(),
            finalUrl = "https://redirected.example/".toHttpUrl(),
            configuredBaseUrl = "https://hanime1.me/",
            userConfiguredSiteUrl = "https://hanime1.me/",
        )
        assertNull(otherOrigin)

        val sameOrigin = SiteRotationMonitor.detectRotation(
            requestUrl = "https://www.hanime163.com/enter".toHttpUrl(),
            finalUrl = "https://www.hanime163.com/".toHttpUrl(),
            configuredBaseUrl = "https://www.hanime163.com/",
            userConfiguredSiteUrl = "https://www.hanime163.com/enter",
        )
        assertNull(sameOrigin)
    }

    @Test
    fun checkAndDismiss_emitsOncePerProcess() {
        SiteRotationMonitor.check(
            requestUrl = "https://www.hanime163.com/".toHttpUrl(),
            finalUrl = "https://www.hanime166.com/".toHttpUrl(),
            configuredBaseUrl = "https://www.hanime163.com/",
            userConfiguredSiteUrl = "https://www.hanime163.com/enter",
        )
        assertEquals("https://www.hanime166.com/enter", SiteRotationMonitor.proposedSite.value)

        SiteRotationMonitor.dismiss()
        assertNull(SiteRotationMonitor.proposedSite.value)

        // 同一进程已处理后不再重复弹窗
        SiteRotationMonitor.check(
            requestUrl = "https://www.hanime163.com/".toHttpUrl(),
            finalUrl = "https://www.hanime168.com/".toHttpUrl(),
            configuredBaseUrl = "https://www.hanime163.com/",
            userConfiguredSiteUrl = "https://www.hanime163.com/enter",
        )
        assertNull(SiteRotationMonitor.proposedSite.value)
    }
}
