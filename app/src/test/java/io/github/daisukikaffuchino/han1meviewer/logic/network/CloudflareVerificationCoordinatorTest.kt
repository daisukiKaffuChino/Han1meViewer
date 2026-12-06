package io.github.daisukikaffuchino.han1meviewer.logic.network

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CloudflareVerificationCoordinatorTest {

    @AfterTest
    fun tearDown() {
        CloudflareVerificationCoordinator.clearForTest()
    }

    @Test
    fun `pending launch token is single-use and forged tokens are rejected`() {
        val token = CloudflareVerificationCoordinator.registerPendingLaunchForTest(
            "https://Hanime1.me/watch?v=123",
        )
        assertNotNull(token)

        // 外部伪造或空令牌一律拒绝
        assertNull(CloudflareVerificationCoordinator.consumeLaunchRequest(null))
        assertNull(CloudflareVerificationCoordinator.consumeLaunchRequest(""))
        assertNull(CloudflareVerificationCoordinator.consumeLaunchRequest("forged-token"))

        // 合法令牌仅可消费一次
        val launch = CloudflareVerificationCoordinator.consumeLaunchRequest(token)
        assertEquals(
            CloudflareVerificationCoordinator.LaunchRequest(
                url = "https://Hanime1.me/watch?v=123",
                host = "hanime1.me",
            ),
            launch,
        )
        assertNull(CloudflareVerificationCoordinator.consumeLaunchRequest(token))
    }

    @Test
    fun `completing verification revokes unconsumed launch token`() {
        val token = CloudflareVerificationCoordinator.registerPendingLaunchForTest(
            "https://hanime1.me/search",
        )
        assertNotNull(token)

        CloudflareVerificationCoordinator.complete("hanime1.me", succeeded = false)

        assertNull(CloudflareVerificationCoordinator.consumeLaunchRequest(token))
    }

    @Test
    fun `normalizeChallengeUrl rejects non-http schemes and malformed urls`() {
        assertNull(CloudflareVerificationCoordinator.normalizeChallengeUrl("file:///etc/hosts"))
        assertNull(CloudflareVerificationCoordinator.normalizeChallengeUrl("javascript:alert(1)"))
        assertNull(CloudflareVerificationCoordinator.normalizeChallengeUrl("not a url"))
        assertEquals(
            CloudflareVerificationCoordinator.LaunchRequest("https://hanime1.me/", "hanime1.me"),
            CloudflareVerificationCoordinator.normalizeChallengeUrl("https://hanime1.me/"),
        )
    }
}
