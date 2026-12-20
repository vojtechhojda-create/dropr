package com.example

import com.example.core.identity.DroprIdGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class DroprIdGeneratorTest {

    @Test
    fun `format is stable and matches 4x4 base32 pattern`() {
        val sampleKey = "dropr-test-public-key-1".toByteArray(Charsets.UTF_8)
        val first = DroprIdGenerator.formatIdFromPublicKey(sampleKey)
        val second = DroprIdGenerator.formatIdFromPublicKey(sampleKey)
        assertEquals(first, second)
        assertTrue("Expected XXXX-XXXX-XXXX-XXXX, got $first", DroprIdGenerator.isValidIdFormat(first))
        assertEquals(64, DroprIdGenerator.fullFingerprintHex(sampleKey).length)
    }

    @Test
    fun `no collisions across 20000 distinct public keys`() {
        val seen = HashSet<String>(25_000)
        for (i in 0 until 20_000) {
            val bytes = ByteBuffer.allocate(8).putLong(i.toLong()).array()
            val id = DroprIdGenerator.formatIdFromPublicKey(bytes)
            assertTrue("Invalid format: $id", DroprIdGenerator.isValidIdFormat(id))
            assertTrue("Collision detected at $i: $id", seen.add(id))
        }
        assertEquals(20_000, seen.size)
    }
}
