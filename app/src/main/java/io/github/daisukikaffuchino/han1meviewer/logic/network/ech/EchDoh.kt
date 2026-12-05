package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.network.DohConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolves hosts through authoritative DNS-over-HTTPS and obtains validated
 * RFC 9460 ECHConfigList records from HTTPS(65) DNS answers.
 *
 * - Core Hanime domains use Cloudflare's live shared ECH source (`cloudflare-ech.com`)
 *   to avoid stale keys across key rotation.
 * - Other DNS hostnames only use their own HTTPS(65) record (or reachable CNAME chain).
 * - Preserves the user's configured DoH preset (including Cloudflare Gateway) with pure-IP DoH fallback.
 */
object EchDoh {

    private const val TAG = "HY-ECH-DOH"
    internal const val LIVE_SOURCE_HOST = "cloudflare-ech.com"
    private const val FAIL_COOLDOWN_MS = 30_000L
    private const val MIN_TTL_MS = 60_000L
    private const val MAX_TTL_MS = 60 * 60 * 1000L
    private const val DNS_CACHE_TTL_MS = 5 * 60 * 1000L
    private const val SINGLE_QUERY_TIMEOUT_MS = 2_500L
    private const val MAX_CNAME_DEPTH = 16
    private const val TYPE_HTTPS = 65
    private const val TYPE_CNAME = 5
    private const val SVCB_KEY_ECH = 5

    private val DNS_LABEL = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val ECH_PARAM_REGEX = Regex(
        """(?:^|\s)ech=(?:"([A-Za-z0-9+/_=-]+)"|([A-Za-z0-9+/_=-]+))(?=\s|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val pureDohIps = listOf(
        "223.5.5.5",
        "223.6.6.6",
        "1.12.12.12",
        "120.53.53.53",
        "101.198.193.29",
        "101.198.192.33",
    )

    private val resolverCache = ConcurrentHashMap<String, Dns>()
    private val dnsCache = ConcurrentHashMap<String, DnsEntry>()
    private val echCache = ConcurrentHashMap<String, EchEntry>()
    private val echFailed = ConcurrentHashMap<String, Long>()

    private data class DohEndpoint(val url: String, val pins: List<InetAddress>)
    private data class DnsEntry(val addresses: List<InetAddress>, val expireAt: Long)
    private data class EchEntry(val wire: ByteArray, val expireAt: Long)

    private fun configuredEndpoint(allowProbeEndpoint: Boolean = false): DohEndpoint? {
        if (!allowProbeEndpoint && !SettingsRepository.useDoH) return null
        val preset = DohConfig.selectedPreset()
        val url = if (allowProbeEndpoint) {
            DohConfig.probeUrl()
        } else if (SettingsRepository.dohPreset == "custom") {
            DohConfig.customUrl().takeIf { it.isNotBlank() }
        } else {
            preset.url
        } ?: return null

        val pins = if (SettingsRepository.dohPreset == "custom") {
            DohConfig.bootstrapIps()
        } else {
            DohConfig.bootstrapIps().ifEmpty { preset.bootstrapIps }
        }.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        return DohEndpoint(url, pins)
    }

    private fun endpoints(allowProbeEndpoint: Boolean = false): List<DohEndpoint> {
        val configured = configuredEndpoint(allowProbeEndpoint)
        val pure = pureDohIps.map { DohEndpoint("https://$it/dns-query", emptyList()) }
        return (listOfNotNull(configured) + pure).distinctBy { it.url }
    }

    private fun resolver(endpoint: DohEndpoint): Dns = resolverCache.getOrPut(endpoint.url) {
        val timeout = DohConfig.timeoutSeconds().toLong()
        val client = OkHttpClient.Builder()
            .connectTimeout(timeout, TimeUnit.SECONDS)
            .readTimeout(timeout, TimeUnit.SECONDS)
            .build()
        DnsOverHttps.Builder()
            .client(client)
            .url(endpoint.url.toHttpUrl())
            .includeIPv6(true)
            .post(false)
            .resolvePrivateAddresses(true)
            .resolvePublicAddresses(true)
            .apply {
                if (endpoint.pins.isNotEmpty()) {
                    bootstrapDnsHosts(*endpoint.pins.toTypedArray())
                }
            }
            .build()
    }

    internal fun echSourceHost(host: String): String {
        val name = normalizeDnsName(host)
        return if (EchHosts.isCoreDomain(name)) LIVE_SOURCE_HOST else name
    }

    fun resolve(
        host: String,
        allowProbeEndpoint: Boolean = false,
        forceRefresh: Boolean = false,
    ): List<InetAddress> {
        val name = normalizeDnsName(host)
        if (name.isEmpty()) return emptyList()

        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            dnsCache[name]?.let { if (it.expireAt > now) return it.addresses }
        }

        endpoints(allowProbeEndpoint).forEach { endpoint ->
            val addresses = runCatching { resolver(endpoint).lookup(name) }
                .getOrElse {
                    EchLog.w(
                        TAG,
                        "DoH resolution failed for $name via ${endpoint.url}: ${it.message}",
                    )
                    null
                }
            if (!addresses.isNullOrEmpty()) {
                dnsCache[name] = DnsEntry(addresses, now + DNS_CACHE_TTL_MS)
                EchLog.d(
                    TAG,
                    "Resolved $name via ${endpoint.url}: ${addresses.joinToString { it.hostAddress ?: "?" }}",
                )
                return addresses
            }
        }
        return emptyList()
    }

    fun echConfigList(
        host: String,
        allowProbeEndpoint: Boolean = false,
        forceRefresh: Boolean = false,
    ): ByteArray? {
        val name = normalizeDnsName(host)
        if (!EchHosts.shouldTryEch(name)) return null

        val sourceName = echSourceHost(name)
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            echCache[sourceName]?.let {
                if (it.expireAt > now) return it.wire
                echCache.remove(sourceName, it)
            }
            val failedAt = echFailed[sourceName]
            if (failedAt != null && now - failedAt < FAIL_COOLDOWN_MS) return null
        }

        val endpoint = configuredEndpoint(allowProbeEndpoint)
        val hit = endpoint?.let { fetchEchJson(sourceName, it) } ?: fetchLiveEchWire(sourceName)

        if (hit == null) {
            EchLog.w(TAG, "No valid ECHConfigList available for host=$name source=$sourceName")
            echFailed[sourceName] = now
            return null
        }

        val (wire, ttlMs) = hit
        if (ttlMs > 0L) {
            echCache[sourceName] = EchEntry(wire, now + ttlMs)
        }
        echFailed.remove(sourceName)
        EchLog.i(
            TAG,
            "Loaded validated ECHConfigList for host=$name source=$sourceName (${wire.size}B, ttl=${ttlMs}ms)",
        )
        return wire
    }

    private fun fetchLiveEchWire(sourceName: String): Pair<ByteArray, Long>? {
        for (ip in pureDohIps.shuffled()) {
            val message = runCatching { queryWire(ip, sourceName, TYPE_HTTPS) }.getOrNull()
                ?: continue
            val parsed = parseSvcbEch(message) ?: continue
            val ttl = parsed.second.coerceIn(MIN_TTL_MS, MAX_TTL_MS)
            EchLog.d(TAG, "Fetched wire ECHConfigList for $sourceName via $ip (${parsed.first.size}B)")
            return parsed.first to ttl
        }
        return null
    }

    private fun fetchEchJson(sourceName: String, endpoint: DohEndpoint): Pair<ByteArray, Long>? {
        val body = runCatching { queryJson(endpoint, sourceName, "HTTPS") }.getOrNull()
            ?: return null
        return parseJsonHttpsEch(sourceName, body)
    }

    /**
     * Parses a DoH JSON response by walking only CNAMEs reachable from [name]
     * (with cycle and depth guards), then extracting and validating the `ech=`
     * parameter from the owner's `HTTPS(65)` record.
     */
    internal fun parseJsonHttpsEch(name: String, jsonBody: String): Pair<ByteArray, Long>? {
        val answers = runCatching {
            Json.parseToJsonElement(jsonBody).jsonObject["Answer"]?.jsonArray
        }.getOrNull() ?: return null
        var owner = normalizeDnsName(name)
        if (!isValidDnsName(owner)) return null

        var cnameTtlSeconds = Long.MAX_VALUE
        val visited = HashSet<String>()
        repeat(MAX_CNAME_DEPTH + 1) {
            if (!visited.add(owner)) return null

            for (element in answers) {
                val answer = runCatching { element.jsonObject }.getOrNull() ?: continue
                val recordType = answer["type"]?.jsonPrimitive?.intOrNull ?: -1
                if (recordType != TYPE_HTTPS) continue
                val answerName = answer["name"]?.jsonPrimitive?.content.orEmpty()
                if (normalizeDnsName(answerName) != owner) continue

                val data = answer["data"]?.jsonPrimitive?.content.orEmpty()
                val b64 = extractEchParam(data) ?: continue
                val wire = decodeBase64(b64)
                if (wire == null || !isValidEchConfigList(wire)) {
                    EchLog.w(TAG, "Rejected invalid ECHConfigList in HTTPS record for host=$owner")
                    continue
                }

                val recordTtlSeconds = (answer["TTL"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L)
                val ttlSeconds = minOf(cnameTtlSeconds, recordTtlSeconds)
                val ttlMs = if (ttlSeconds > 0L) {
                    (ttlSeconds * 1000L).coerceIn(MIN_TTL_MS, MAX_TTL_MS)
                } else {
                    0L
                }
                return wire to ttlMs
            }

            val cnameRecords = answers.mapNotNull { element ->
                val answer = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
                val recordType = answer["type"]?.jsonPrimitive?.intOrNull ?: -1
                val answerName = answer["name"]?.jsonPrimitive?.content.orEmpty()
                if (recordType != TYPE_CNAME || normalizeDnsName(answerName) != owner) {
                    return@mapNotNull null
                }
                val target = normalizeDnsName(answer["data"]?.jsonPrimitive?.content.orEmpty())
                if (!isValidDnsName(target)) return@mapNotNull null
                val ttl = (answer["TTL"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L)
                target to ttl
            }
            val targets = cnameRecords.map { it.first }.distinct()
            if (targets.size != 1) return null
            owner = targets.single()
            cnameTtlSeconds = minOf(cnameTtlSeconds, cnameRecords.minOf { it.second })
        }
        return null
    }

    /**
     * Validates an RFC 9460 wire-encoded `ECHConfigList`:
     * 2-byte total length prefix followed by one or more `(version: uint16, length: uint16, contents)` entries.
     */
    internal fun isValidEchConfigList(wire: ByteArray): Boolean {
        if (wire.size < 7) return false
        val listLength = ((wire[0].toInt() and 0xFF) shl 8) or (wire[1].toInt() and 0xFF)
        if (listLength != wire.size - 2) return false

        var offset = 2
        var configCount = 0
        while (offset < wire.size) {
            if (wire.size - offset < 4) return false
            val configLength = ((wire[offset + 2].toInt() and 0xFF) shl 8) or
                (wire[offset + 3].toInt() and 0xFF)
            if (configLength == 0 || configLength > wire.size - offset - 4) return false
            offset += 4 + configLength
            configCount++
        }
        return configCount > 0 && offset == wire.size
    }

    private fun extractEchParam(data: String): String? {
        val match = ECH_PARAM_REGEX.find(data) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2] }.takeIf { it.isNotEmpty() }
    }

    private fun decodeBase64(encoded: String): ByteArray? = runCatching {
        val cleaned = encoded.trim()
        val decoder = if ('-' in cleaned || '_' in cleaned) {
            Base64.getUrlDecoder()
        } else {
            Base64.getDecoder()
        }
        decoder.decode(cleaned)
    }.getOrNull()

    private fun isValidDnsName(name: String): Boolean =
        name.length in 1..253 && name.split('.').all { it.matches(DNS_LABEL) }

    private fun normalizeDnsName(host: String): String =
        host.trim().trimEnd('.').lowercase(Locale.ROOT)

    fun invalidateEch(host: String) {
        val name = normalizeDnsName(host)
        val sourceName = echSourceHost(name)
        echCache.remove(sourceName)
        echFailed.remove(sourceName)
        ConscryptEch.clearConfiguredEchHost(name)
        EchLog.d(TAG, "Invalidated ECH cache for host=$name source=$sourceName")
    }

    fun invalidateAll() {
        resolverCache.clear()
        dnsCache.clear()
        echCache.clear()
        echFailed.clear()
        ConscryptEch.clearConfiguredEchHosts()
        ConscryptEch.clearEchRequiredNonCore()
        ConscryptEch.clearEchUnavailable()
    }

    private fun queryWire(ip: String, name: String, type: Int): ByteArray? {
        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(buildQuery(name, type))
        val request = Request.Builder()
            .url("https://$ip/dns-query?dns=$encoded")
            .header("Accept", "application/dns-message")
            .build()
        return shortClient().newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body.bytes()
        }
    }

    private fun queryJson(endpoint: DohEndpoint, name: String, type: String): String? {
        val base = endpoint.url.toHttpUrl()
        val url = base.newBuilder()
            .addQueryParameter("name", name)
            .addQueryParameter("type", type)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-json")
            .build()
        return shortClient(endpoint).newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body.string()
        }
    }

    private fun shortClient(endpoint: DohEndpoint? = null): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(SINGLE_QUERY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(SINGLE_QUERY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(SINGLE_QUERY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (endpoint != null && endpoint.pins.isNotEmpty()) {
            builder.dns { endpoint.pins }
        }
        return builder.build()
    }

    private fun buildQuery(name: String, type: Int): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
        name.split('.').forEach { label ->
            output.write(label.length)
            output.write(label.toByteArray(Charsets.US_ASCII))
        }
        output.write(0)
        output.write((type ushr 8) and 0xFF)
        output.write(type and 0xFF)
        output.write(0)
        output.write(1)
        return output.toByteArray()
    }

    private fun skipName(message: ByteArray, start: Int): Int {
        var index = start
        while (index < message.size) {
            val length = message[index].toInt() and 0xFF
            if (length == 0) return index + 1
            if ((length and 0xC0) == 0xC0) return (index + 2).coerceAtMost(message.size)
            index += length + 1
        }
        return message.size
    }

    internal fun parseSvcbEch(message: ByteArray): Pair<ByteArray, Long>? {
        if (message.size < 12) return null
        val answerCount = ((message[6].toInt() and 0xFF) shl 8) or (message[7].toInt() and 0xFF)
        var index = skipName(message, 12) + 4
        repeat(answerCount) {
            index = skipName(message, index)
            if (index + 10 > message.size) return null
            val type =
                ((message[index].toInt() and 0xFF) shl 8) or (message[index + 1].toInt() and 0xFF)
            val ttl = (((message[index + 4].toInt() and 0xFF).toLong() shl 24) or
                ((message[index + 5].toInt() and 0xFF).toLong() shl 16) or
                ((message[index + 6].toInt() and 0xFF).toLong() shl 8) or
                (message[index + 7].toInt() and 0xFF).toLong())
            val dataLength = ((message[index + 8].toInt() and 0xFF) shl 8) or
                (message[index + 9].toInt() and 0xFF)
            val dataStart = index + 10
            val dataEnd = dataStart + dataLength
            if (dataEnd > message.size) return null

            if (type == TYPE_HTTPS && dataLength > 4) {
                var cursor = skipName(message, dataStart + 2)
                while (cursor + 4 <= dataEnd) {
                    val key = ((message[cursor].toInt() and 0xFF) shl 8) or
                        (message[cursor + 1].toInt() and 0xFF)
                    val length = ((message[cursor + 2].toInt() and 0xFF) shl 8) or
                        (message[cursor + 3].toInt() and 0xFF)
                    val valueStart = cursor + 4
                    val valueEnd = valueStart + length
                    if (valueEnd > dataEnd) return null
                    if (key == SVCB_KEY_ECH && length > 0) {
                        val wire = message.copyOfRange(valueStart, valueEnd)
                        if (isValidEchConfigList(wire)) {
                            return wire to (ttl * 1000L)
                        }
                        EchLog.w(TAG, "Rejected invalid wire ECHConfigList (${wire.size}B)")
                    }
                    cursor = valueEnd
                }
            }
            index = dataEnd
        }
        return null
    }
}

/**
 * All hosts use the ECH resolver first. Core hosts fail closed on a direct
 * route; proxy routes may fall back to their previous resolver.
 */
class EchDns(private val fallback: Dns = Dns.SYSTEM) : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = runCatching { EchDoh.resolve(hostname) }.getOrNull()
        if (!addresses.isNullOrEmpty()) return addresses

        if (EchTransportPolicy.shouldFailClosed(hostname)) {
            throw UnknownHostException("DoH resolution failed for protected host $hostname")
        }
        return fallback.lookup(hostname)
    }
}
