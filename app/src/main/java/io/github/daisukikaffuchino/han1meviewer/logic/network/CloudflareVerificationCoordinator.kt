package io.github.daisukikaffuchino.han1meviewer.logic.network

import android.content.Context
import android.content.Intent
import io.github.daisukikaffuchino.han1meviewer.ui.activity.MainActivity
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.ACTION_OPEN_CLOUDFLARE_VERIFICATION
import io.github.daisukikaffuchino.han1meviewer.ui.navigation.main.EXTRA_CLOUDFLARE_TOKEN
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Coalesces simultaneous challenges for the same host and gives every waiting request a
 * definitive result. Pending launch targets are stored in-process and referenced only by a
 * single-use random token so external apps cannot force the Cloudflare WebView to load
 * arbitrary URLs.
 */
object CloudflareVerificationCoordinator {

    private const val VERIFICATION_TIMEOUT_MINUTES = 5L

    data class LaunchRequest(
        val url: String,
        val host: String,
    )

    private class Verification(
        val token: String,
    ) {
        val completed = CountDownLatch(1)

        @Volatile
        var succeeded = false
    }

    private val lock = Any()
    private val verifications = mutableMapOf<String, Verification>()
    private val pendingLaunches = mutableMapOf<String, LaunchRequest>()

    fun verify(context: Context, url: String): Boolean {
        val normalized = normalizeChallengeUrl(url) ?: return false
        val host = normalized.host
        val (verification, shouldLaunch) = acquireVerification(normalized)

        if (shouldLaunch) {
            try {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .setAction(ACTION_OPEN_CLOUDFLARE_VERIFICATION)
                        .putExtra(EXTRA_CLOUDFLARE_TOKEN, verification.token)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            } catch (_: Exception) {
                complete(host, succeeded = false)
            }
        }

        val succeeded = try {
            verification.completed.await(
                VERIFICATION_TIMEOUT_MINUTES,
                TimeUnit.MINUTES,
            ) && verification.succeeded
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!succeeded) {
            synchronized(lock) {
                if (verifications[host] === verification) {
                    verifications.remove(host)
                    pendingLaunches.remove(verification.token)
                }
            }
        }
        return succeeded
    }

    /**
     * 消费由本进程 [verify] 生成的一次性挑战令牌；外部伪造或过期令牌一律返回 `null`。
     */
    fun consumeLaunchRequest(token: String?): LaunchRequest? {
        if (token.isNullOrBlank()) return null
        return synchronized(lock) { pendingLaunches.remove(token) }
    }

    fun complete(host: String, succeeded: Boolean) {
        val verification = synchronized(lock) {
            verifications.remove(host.lowercase(Locale.ROOT))?.also {
                pendingLaunches.remove(it.token)
            }
        } ?: return
        verification.succeeded = succeeded
        verification.completed.countDown()
    }

    internal fun normalizeChallengeUrl(url: String): LaunchRequest? = runCatching {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: return null
        LaunchRequest(url = url, host = host)
    }.getOrNull()

    private fun acquireVerification(request: LaunchRequest): Pair<Verification, Boolean> {
        synchronized(lock) {
            val existing = verifications[request.host]
            if (existing != null) {
                return existing to false
            }
            val token = UUID.randomUUID().toString()
            val created = Verification(token)
            verifications[request.host] = created
            pendingLaunches[token] = request
            return created to true
        }
    }

    internal fun registerPendingLaunchForTest(url: String): String? {
        val request = normalizeChallengeUrl(url) ?: return null
        return acquireVerification(request).first.token
    }

    internal fun clearForTest() {
        synchronized(lock) {
            verifications.values.forEach { it.completed.countDown() }
            verifications.clear()
            pendingLaunches.clear()
        }
    }
}
