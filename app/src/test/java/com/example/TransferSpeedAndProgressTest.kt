package com.example

import com.example.core.transfer.TransferPhase
import com.example.core.transfer.TransferSpeedTracker
import com.example.core.transfer.formatEta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferSpeedAndProgressTest {

    @Test
    fun formatEta_handlesNullSecondsMinutesAndHours() {
        assertEquals("—", formatEta(null))
        assertEquals("—", formatEta(-5L))
        assertEquals("0 s", formatEta(0L))
        assertEquals("42 s", formatEta(42L))
        assertEquals("1:05", formatEta(65L))
        assertEquals("1:02:03", formatEta(3723L))
    }

    @Test
    fun speedTracker_smoothsSpeedAndComputesEta() {
        val total = 10L * 1024L * 1024L // 10 MB
        val tracker = TransferSpeedTracker(totalBytes = total, startMs = 1_000L)

        // First sample after 1 s: 2 MB copied -> ~2 MB/s, ETA ~4 s
        val r1 = tracker.update(
            bytesCopiedThisRun = 2L * 1024L * 1024L,
            totalTransferred = 2L * 1024L * 1024L,
            nowMs = 2_000L,
        )
        assertEquals(2L * 1024L * 1024L, r1.speedBytesPerSec)
        assertEquals(4L, r1.etaSeconds)

        // Second sample after another 1 s: burst to 6 MB/s -> EMA smooths between 2 MB/s and 6 MB/s
        val r2 = tracker.update(
            bytesCopiedThisRun = 8L * 1024L * 1024L,
            totalTransferred = 8L * 1024L * 1024L,
            nowMs = 3_000L,
        )
        assertTrue("Expected smoothed speed > 2 MB/s, got ${r2.speedBytesPerSec}", r2.speedBytesPerSec > 2L * 1024L * 1024L)
        assertTrue("Expected smoothed speed < 6 MB/s, got ${r2.speedBytesPerSec}", r2.speedBytesPerSec < 6L * 1024L * 1024L)
        assertEquals(1L, r2.etaSeconds)

        // Complete transfer -> ETA null
        val rDone = tracker.update(
            bytesCopiedThisRun = total,
            totalTransferred = total,
            nowMs = 4_000L,
        )
        assertNull(rDone.etaSeconds)
    }

    @Test
    fun transferringPhase_computesSingleAndMultiFileProgress() {
        val single = TransferPhase.Transferring(
            peerName = "Pixel",
            fileName = "photo.jpg",
            bytesTransferred = 500L,
            totalBytes = 1000L,
            speedBytesPerSec = 100L,
            isIncoming = false,
        )
        assertEquals(0.5f, single.progress, 0.001f)
        assertEquals(50, single.percent)
        assertEquals(0.5f, single.overallProgress, 0.001f)

        val multi = single.copy(itemIndex = 2, itemCount = 4)
        assertEquals(0.375f, multi.overallProgress, 0.001f) // (1 + 0.5) / 4

        val zeroTotal = single.copy(totalBytes = 0L, bytesTransferred = 250L)
        assertEquals(0f, zeroTotal.progress, 0.001f)
        assertEquals(0, zeroTotal.percent)
    }
}
