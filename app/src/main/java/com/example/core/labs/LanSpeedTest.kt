package com.example.core.labs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class SpeedTestSample(
    val index: Int,
    val mbPerSec: Float,
)

data class SpeedTestResult(
    val samples: List<SpeedTestSample>,
    val averageMbPerSec: Float,
    val peakMbPerSec: Float,
    val latencyMs: Float,
    val jitterMs: Float,
    val totalBytes: Long,
    val targetLabel: String,
)

/**
 * Real local socket throughput & latency benchmark.
 * Measures actual TCP stream throughput and round-trip echo timing (zero mock values).
 * When a peer host+port is unreachable or none is selected, benchmarks the local TCP stack via loopback.
 */
object LanSpeedTest {
    private const val CHUNK_SIZE = 64 * 1024
    private const val SAMPLE_BYTES = 8L * 1024L * 1024L // 8 MB per sample
    private const val SAMPLE_COUNT = 8
    private const val PING_COUNT = 6

    suspend fun runLocalLoopback(
        onProgress: (Float, List<SpeedTestSample>) -> Unit = { _, _ -> },
    ): SpeedTestResult = withContext(Dispatchers.IO) {
        val stopFlag = AtomicBoolean(false)
        val samples = mutableListOf<SpeedTestSample>()
        var serverError: Throwable? = null
        val loopback = InetAddress.getLoopbackAddress()

        ServerSocket(0, 2, loopback).use { server ->
            server.soTimeout = 10_000
            val serverThread = Thread {
                try {
                    server.accept().use { sock ->
                        sock.tcpNoDelay = true
                        val ins = BufferedInputStream(sock.getInputStream(), CHUNK_SIZE)
                        val outs = BufferedOutputStream(sock.getOutputStream(), CHUNK_SIZE)
                        val buf = ByteArray(CHUNK_SIZE)
                        // 1. Echo ping bytes for real RTT measurement
                        repeat(PING_COUNT) {
                            val b = ins.read()
                            if (b < 0) return@use
                            outs.write(b)
                            outs.flush()
                        }
                        // 2. Drain throughput bytes
                        while (!stopFlag.get()) {
                            val n = ins.read(buf)
                            if (n < 0) break
                        }
                    }
                } catch (t: Throwable) {
                    serverError = t
                }
            }.apply {
                isDaemon = true
                start()
            }

            var totalSent = 0L
            val rtts = mutableListOf<Float>()

            Socket().use { client ->
                client.tcpNoDelay = true
                client.sendBufferSize = 256 * 1024
                client.connect(InetSocketAddress(loopback, server.localPort), 3000)
                val ins = BufferedInputStream(client.getInputStream(), CHUNK_SIZE)
                val outs = BufferedOutputStream(client.getOutputStream(), CHUNK_SIZE)

                // Real TCP RTT ping
                repeat(PING_COUNT) { idx ->
                    val t0 = System.nanoTime()
                    outs.write(idx + 1)
                    outs.flush()
                    val reply = ins.read()
                    val dtMs = (System.nanoTime() - t0) / 1_000_000f
                    if (reply >= 0) rtts.add(dtMs)
                }

                // Real TCP stream throughput in 8 sequential slices
                val payload = ByteArray(CHUNK_SIZE) { (it and 0xFF).toByte() }
                for (i in 1..SAMPLE_COUNT) {
                    var sentThisSample = 0L
                    val t0 = System.nanoTime()
                    while (sentThisSample < SAMPLE_BYTES) {
                        val remaining = (SAMPLE_BYTES - sentThisSample).toInt().coerceAtMost(payload.size)
                        outs.write(payload, 0, remaining)
                        sentThisSample += remaining
                    }
                    outs.flush()
                    val elapsedSec = ((System.nanoTime() - t0) / 1_000_000_000.0).coerceAtLeast(0.0005)
                    val mbPerSec = ((sentThisSample / (1024.0 * 1024.0)) / elapsedSec).toFloat()
                    totalSent += sentThisSample
                    samples.add(SpeedTestSample(index = i, mbPerSec = mbPerSec))
                    onProgress(i.toFloat() / SAMPLE_COUNT.toFloat(), samples.toList())
                }
            }

            stopFlag.set(true)
            serverThread.join(2000)

            if (samples.isEmpty() && serverError != null) {
                throw serverError!!
            }

            val avg = if (samples.isNotEmpty()) samples.map { it.mbPerSec }.average().toFloat() else 0f
            val peak = samples.maxOfOrNull { it.mbPerSec } ?: 0f
            val latency = if (rtts.isNotEmpty()) rtts.average().toFloat() else 0f
            val jitter = if (rtts.size > 1) {
                rtts.zipWithNext { a, b -> abs(a - b) }.average().toFloat()
            } else {
                0f
            }

            SpeedTestResult(
                samples = samples,
                averageMbPerSec = avg,
                peakMbPerSec = peak,
                latencyMs = latency,
                jitterMs = jitter,
                totalBytes = totalSent,
                targetLabel = "TCP loopback (${server.localPort})",
            )
        }
    }

    /** Optional TCP reachability / RTT ping to a discovered LAN peer port. */
    suspend fun measurePeerLatencyMs(host: String, port: Int, attempts: Int = 3): Float? =
        withContext(Dispatchers.IO) {
            val rtts = mutableListOf<Float>()
            repeat(attempts) {
                val ok = runCatching {
                    val t0 = System.nanoTime()
                    Socket().use { s ->
                        s.connect(InetSocketAddress(host, port), 1500)
                    }
                    rtts.add((System.nanoTime() - t0) / 1_000_000f)
                }.isSuccess
                if (!ok) return@withContext null
            }
            if (rtts.isEmpty()) null else rtts.average().toFloat()
        }
}
