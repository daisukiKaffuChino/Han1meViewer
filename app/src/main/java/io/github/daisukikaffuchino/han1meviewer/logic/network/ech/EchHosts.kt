package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import io.github.daisukikaffuchino.han1meviewer.HanimeConstants.HANIME_HOSTNAME
import java.util.Locale

/**
 * ECH hostname policy.
 *
 * Any valid DNS hostname (excluding IPv4/IPv6 literals) may look up its own
 * HTTPS/SVCB ECHConfig. Core Hanime site domains share the official Cloudflare
 * live ECH source and fail closed on direct routes (see [EchTransportPolicy]).
 */
object EchHosts {

    private val IPV4_LITERAL = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")

    /** Whether [host] is a DNS hostname eligible for ECH config lookup. */
    fun shouldTryEch(host: String): Boolean {
        val normalized = host.trim().trim('[', ']').trimEnd('.').lowercase(Locale.ROOT)
        return normalized.isNotEmpty() && ':' !in normalized && !IPV4_LITERAL.matches(normalized)
    }

    /** Whether [host] is a core Hanime site domain or one of its subdomains. */
    fun isCoreDomain(host: String): Boolean {
        val normalized = host.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return false
        return HANIME_HOSTNAME.any { domain ->
            normalized == domain || normalized.endsWith(".$domain")
        }
    }

    /** Compatibility alias: only core site domains are statically ECH-protected. */
    fun isProtected(host: String): Boolean = isCoreDomain(host)
}
