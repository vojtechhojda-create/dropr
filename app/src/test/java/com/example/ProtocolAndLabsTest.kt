package com.example

import com.example.core.labs.DroprRoomCode
import com.example.core.p2p.SignalingConfig
import com.example.core.p2p.SignalingMessage
import com.example.core.p2p.SignalingProtocol
import com.example.core.protocol.DroprProtocol
import com.example.core.protocol.ParallelChunkPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProtocolAndLabsTest {

    @Test
    fun capabilities_roundTripSorted() {
        val raw = DroprProtocol.serializeCapabilities()
        val parsed = DroprProtocol.parseCapabilities(raw)
        assertEquals(DroprProtocol.CAPABILITIES, parsed)
        assertTrue(parsed.contains("resume"))
        assertTrue(parsed.contains("parallel"))
        assertTrue(parsed.contains("room"))
    }

    @Test
    fun chunkPlanner_smallFileUsesSingleStream() {
        val ranges = ParallelChunkPlanner.plan(totalBytes = 1024L * 1024L)
        assertEquals(1, ranges.size)
        assertEquals(0L, ranges.first().startOffset)
        assertEquals(1024L * 1024L, ranges.first().length)
    }

    @Test
    fun chunkPlanner_largeFileSplitsContiguouslyUpToFourStreams() {
        val total = 10L * 1024L * 1024L + 13L
        val ranges = ParallelChunkPlanner.plan(totalBytes = total)
        assertEquals(4, ranges.size)
        assertEquals(0L, ranges.first().startOffset)
        assertEquals(total, ranges.last().endExclusive)
        for (i in 1 until ranges.size) {
            assertEquals(ranges[i - 1].endExclusive, ranges[i].startOffset)
        }
        assertEquals(total, ranges.sumOf { it.length })
    }

    @Test
    fun safeResumeOffset_alignsDownToChunkBoundary() {
        val chunk = DroprProtocol.DEFAULT_CHUNK_BYTES.toLong()
        val offset = ParallelChunkPlanner.safeResumeOffset(
            existingPartBytes = chunk * 3 + 12345L,
            totalBytes = chunk * 10,
        )
        assertEquals(chunk * 3, offset)
        assertEquals(0L, ParallelChunkPlanner.safeResumeOffset(chunk * 10, chunk * 10))
        assertEquals(0L, ParallelChunkPlanner.safeResumeOffset(-5L, chunk * 10))
    }

    @Test
    fun roomCode_generatesValidAndNormalizes() {
        val code = DroprRoomCode.generate()
        assertTrue(DroprRoomCode.isValid(code))
        assertEquals(code, DroprRoomCode.normalize(code.lowercase().replace("-", "")))
        assertNull(DroprRoomCode.normalize("123"))
        assertFalse(DroprRoomCode.isValid("OOO-111")) // Ambiguous chars rejected
    }

    @Test
    fun signalingProtocol_encodesAndDecodesValidMessages() {
        val offer = SignalingMessage.Offer("DRP-1234", "DRP-5678", "v=0\r\no=- 1 1 IN IP4 0.0.0.0")
        val decodedOffer = SignalingProtocol.decode(SignalingProtocol.encode(offer))
        assertEquals(offer, decodedOffer)

        val ice = SignalingMessage.IceCandidate("DRP-1234", "DRP-5678", "candidate:1 1 udp", "0", 0)
        assertEquals(ice, SignalingProtocol.decode(SignalingProtocol.encode(ice)))

        assertNotNull(SignalingProtocol.decode(SignalingProtocol.encode(SignalingMessage.Register("DRP-1234"))))
        assertNull(SignalingProtocol.decode("""{"type":"offer","from":"bad","to":"x","sdp":""}"""))
        assertNull(SignalingProtocol.decode("not-json"))
        assertFalse(SignalingConfig("").isConfigured())
        assertTrue(SignalingConfig("wss://example.invalid/ws").isConfigured())
    }

    @Test
    fun wifiQrFormatter_escapesSpecialCharsAndFormats() {
        val formatted = com.example.core.labs.WifiQrFormatter.format(
            ssid = "Home;Net:1",
            password = "a\\b,c\"d",
            security = com.example.core.labs.WifiSecurityType.WPA,
            hidden = true,
        )
        assertEquals("WIFI:T:WPA;S:Home\\;Net\\:1;P:a\\\\b\\,c\\\"d;H:true;;", formatted)

        val open = com.example.core.labs.WifiQrFormatter.format(
            ssid = "Guest",
            password = "ignored",
            security = com.example.core.labs.WifiSecurityType.OPEN,
        )
        assertEquals("WIFI:T:nopass;S:Guest;;", open)
        assertEquals("", com.example.core.labs.WifiQrFormatter.format("   ", "", com.example.core.labs.WifiSecurityType.WPA))
    }

    @Test
    fun lanSpeedTest_measuresRealLoopbackThroughput() = kotlinx.coroutines.runBlocking {
        val result = com.example.core.labs.LanSpeedTest.runLocalLoopback()
        assertEquals(8, result.samples.size)
        assertTrue(result.averageMbPerSec > 0f)
        assertTrue(result.peakMbPerSec >= result.averageMbPerSec)
        assertTrue(result.totalBytes > 0L)
    }
}
