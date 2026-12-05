package io.github.daisukikaffuchino.han1meviewer.logic.network.ech

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64

class EchDohParserTest {

    @Test
    fun parsesValidEchConfigListFromWireHttpsRecord() {
        val ech = validEchConfigList(byteArrayOf(0x01, 0x02, 0x03, 0x04))
        val message = dnsResponseWithHttpsEch("cloudflare-ech.com", ech, ttlSeconds = 300)

        val parsed = EchDoh.parseSvcbEch(message)

        assertNotNull(parsed)
        assertArrayEquals(ech, parsed!!.first)
        assertEquals(300_000L, parsed.second)
    }

    @Test
    fun rejectsMalformedEchConfigListInWireHttpsRecord() {
        // Length prefix claims 3 bytes, too short for version(2) + configLen(2) + content(>=1)
        val malformed = byteArrayOf(0x00, 0x03, 0x01, 0x02, 0x03)
        val message = dnsResponseWithHttpsEch("cloudflare-ech.com", malformed, ttlSeconds = 300)

        assertNull(EchDoh.parseSvcbEch(message))
    }

    @Test
    fun ignoresHttpsRecordWithoutEchParameter() {
        val message = dnsResponseWithHttpsEch("cloudflare-ech.com", null, ttlSeconds = 60)

        assertNull(EchDoh.parseSvcbEch(message))
    }

    @Test
    fun validatesRfc9460EchConfigListStructure() {
        assertTrue(EchDoh.isValidEchConfigList(validEchConfigList(byteArrayOf(0x11, 0x22, 0x33))))
        // Truncated total length
        assertFalse(EchDoh.isValidEchConfigList(byteArrayOf(0x00, 0x06, 0xFE.toByte(), 0x0D, 0x00, 0x02, 0xAA.toByte())))
        // Zero-length ECHConfig entry
        assertFalse(EchDoh.isValidEchConfigList(byteArrayOf(0x00, 0x04, 0xFE.toByte(), 0x0D, 0x00, 0x00)))
        // Trailing garbage past declared configLength
        assertFalse(EchDoh.isValidEchConfigList(byteArrayOf(0x00, 0x06, 0xFE.toByte(), 0x0D, 0x00, 0x01, 0xAA.toByte(), 0xBB.toByte())))
    }

    @Test
    fun parsesJsonHttpsRecordFollowingReachableCnameAndTakesMinTtl() {
        val ech = validEchConfigList(byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D))
        val echB64 = Base64.getEncoder().encodeToString(ech)
        val json = """
            {
              "Answer": [
                {"name": "unrelated.example.com.", "type": 65, "TTL": 999, "data": "1 . ech=AAAA"},
                {"name": "app.example.com.", "type": 5, "TTL": 120, "data": "edge.example.net."},
                {"name": "edge.example.net.", "type": 65, "TTL": 300, "data": "1 . alpn=\"h2\" ech=\"$echB64\""}
              ]
            }
        """.trimIndent()

        val parsed = EchDoh.parseJsonHttpsEch("app.example.com", json)

        assertNotNull(parsed)
        assertArrayEquals(ech, parsed!!.first)
        assertEquals(120_000L, parsed.second)
    }

    @Test
    fun rejectsUnreachableOwnerOrCnameLoopInJsonResponse() {
        val ech = validEchConfigList(byteArrayOf(0x0A, 0x0B, 0x0C))
        val echB64 = Base64.getEncoder().encodeToString(ech)

        val unreachableJson = """
            {
              "Answer": [
                {"name": "other.example.com.", "type": 65, "TTL": 300, "data": "1 . ech=$echB64"}
              ]
            }
        """.trimIndent()
        assertNull(EchDoh.parseJsonHttpsEch("app.example.com", unreachableJson))

        val loopJson = """
            {
              "Answer": [
                {"name": "a.example.com.", "type": 5, "TTL": 60, "data": "b.example.com."},
                {"name": "b.example.com.", "type": 5, "TTL": 60, "data": "a.example.com."}
              ]
            }
        """.trimIndent()
        assertNull(EchDoh.parseJsonHttpsEch("a.example.com", loopJson))
    }

    private fun validEchConfigList(payload: ByteArray): ByteArray {
        val configLen = payload.size
        val listLen = 4 + configLen
        val out = ByteArrayOutputStream()
        out.write((listLen ushr 8) and 0xFF)
        out.write(listLen and 0xFF)
        out.write(0xFE) // ECHConfig version 0xfe0d
        out.write(0x0D)
        out.write((configLen ushr 8) and 0xFF)
        out.write(configLen and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    private fun dnsResponseWithHttpsEch(
        host: String,
        ech: ByteArray?,
        ttlSeconds: Long,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(
            byteArrayOf(
                0x12, 0x34, 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 1, 0, 0, 0, 0,
            ),
        )
        writeName(output, host)
        output.write(byteArrayOf(0x00, 65, 0x00, 1))
        output.write(byteArrayOf(0xC0.toByte(), 0x0C))
        output.write(byteArrayOf(0x00, 65, 0x00, 1))
        writeInt(output, ttlSeconds)

        val rdata = ByteArrayOutputStream()
        rdata.write(0)
        rdata.write(0)
        rdata.write(0)
        if (ech != null) {
            rdata.write(0)
            rdata.write(5) // SvcParamKey=ech
            rdata.write((ech.size ushr 8) and 0xFF)
            rdata.write(ech.size and 0xFF)
            rdata.write(ech)
        }
        val data = rdata.toByteArray()
        output.write((data.size ushr 8) and 0xFF)
        output.write(data.size and 0xFF)
        output.write(data)
        return output.toByteArray()
    }

    private fun writeName(output: ByteArrayOutputStream, host: String) {
        host.split('.').forEach { label ->
            output.write(label.length)
            output.write(label.toByteArray(Charsets.US_ASCII))
        }
        output.write(0)
    }

    private fun writeInt(output: ByteArrayOutputStream, value: Long) {
        output.write(((value ushr 24) and 0xFF).toInt())
        output.write(((value ushr 16) and 0xFF).toInt())
        output.write(((value ushr 8) and 0xFF).toInt())
        output.write((value and 0xFF).toInt())
    }
}
