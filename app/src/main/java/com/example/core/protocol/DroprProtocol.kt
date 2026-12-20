package com.example.core.protocol

/**
 * Dropr Protocol v1 specification shared between Android, future ProxyLink compatibility (Step 11),
 * and the future standalone PC client (Step 12).
 *
 * Frame transport:
 * - Mutual TLS 1.3 with SHA-256 leaf-certificate fingerprint pinning.
 * - Initial pairing exchanges public keys + one-time token and confirms a 6-digit SAS code.
 * - File transfer uses 256 KB chunks, optional resumable `.droprpart` offsets, and full-file
 *   SHA-256 verification before committing to MediaStore / SAF.
 */
object DroprProtocol {
    const val VERSION: Int = 1
    const val SERVICE_TYPE: String = "_dropr._tcp."
    const val MIN_PARALLEL_BYTES: Long = 4L * 1024L * 1024L // 4 MB
    const val MAX_PARALLEL_STREAMS: Int = 4
    const val DEFAULT_CHUNK_BYTES: Int = 256 * 1024 // 256 KB

    val CAPABILITIES: Set<String> = setOf(
        "single",
        "resume",
        "parallel",
        "room",
        "zip",
    )

    fun serializeCapabilities(caps: Set<String> = CAPABILITIES): String =
        caps.sorted().joinToString(",")

    fun parseCapabilities(raw: String?): Set<String> =
        raw.orEmpty()
            .split(',')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
}

data class ChunkRange(
    val index: Int,
    val startOffset: Long,
    val length: Long,
) {
    val endExclusive: Long get() = startOffset + length
}

/**
 * Deterministic planner for parallel chunked streams and resumable `.droprpart` transfers (Step 7).
 */
object ParallelChunkPlanner {

    /**
     * Clamps a peer-reported resume offset into `[0, totalBytes]` and aligns down to
     * [chunkSize] boundaries when partial corruption risk exists.
     */
    fun safeResumeOffset(
        existingPartBytes: Long,
        totalBytes: Long,
        chunkSize: Int = DroprProtocol.DEFAULT_CHUNK_BYTES,
    ): Long {
        if (totalBytes <= 0L || existingPartBytes <= 0L) return 0L
        if (existingPartBytes >= totalBytes) return 0L
        val step = chunkSize.coerceAtLeast(1).toLong()
        return (existingPartBytes / step) * step
    }

    /**
     * Computes contiguous byte ranges starting at [startOffset] up to [totalBytes].
     * Uses a single stream for small files (< 4 MB) and up to 4 balanced streams for larger files.
     */
    fun plan(
        totalBytes: Long,
        startOffset: Long = 0L,
        maxStreams: Int = DroprProtocol.MAX_PARALLEL_STREAMS,
    ): List<ChunkRange> {
        if (totalBytes <= 0L) return emptyList()
        val safeStart = startOffset.coerceIn(0L, totalBytes)
        val remaining = totalBytes - safeStart
        if (remaining <= 0L) return emptyList()

        val desiredStreams = if (remaining >= DroprProtocol.MIN_PARALLEL_BYTES) {
            maxStreams.coerceIn(1, DroprProtocol.MAX_PARALLEL_STREAMS)
        } else {
            1
        }
        if (desiredStreams == 1) {
            return listOf(ChunkRange(index = 0, startOffset = safeStart, length = remaining))
        }

        val baseLen = remaining / desiredStreams
        val remainder = remaining % desiredStreams
        val ranges = ArrayList<ChunkRange>(desiredStreams)
        var cursor = safeStart
        for (i in 0 until desiredStreams) {
            val len = baseLen + if (i < remainder) 1L else 0L
            ranges.add(ChunkRange(index = i, startOffset = cursor, length = len))
            cursor += len
        }
        return ranges
    }
}
