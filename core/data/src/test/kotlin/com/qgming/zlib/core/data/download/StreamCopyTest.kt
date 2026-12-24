package com.qgming.zlib.core.data.download

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Arrays
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class StreamCopyTest {
    @Test
    fun `copies every byte and reports the exact count`() = runBlocking {
        val data = ByteArray(150_000) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()

        val written = StreamCopy.copy(ByteArrayInputStream(data), output, data.size.toLong())

        assertEquals(data.size.toLong(), written)
        assertContentEquals(data, output.toByteArray())
    }

    @Test
    fun `a short body is rejected instead of being treated as complete`() = runBlocking {
        val failure = assertFailsWith<DownloadIncompleteException> {
            StreamCopy.copy(ByteArrayInputStream(ByteArray(10)), ByteArrayOutputStream(), 20)
        }
        assertEquals(20L, failure.expected)
        assertEquals(10L, failure.actual)
    }

    @Test
    fun `a body longer than declared is rejected`() = runBlocking {
        val failure = assertFailsWith<DownloadIncompleteException> {
            StreamCopy.copy(ByteArrayInputStream(ByteArray(30)), ByteArrayOutputStream(), 20)
        }
        assertEquals(20L, failure.expected)
        assertEquals(30L, failure.actual)
    }

    @Test
    fun `an empty body is rejected`(): Unit = runBlocking {
        assertFailsWith<DownloadEmptyException> {
            StreamCopy.copy(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), null)
        }
    }

    @Test
    fun `null streams fail cleanly`(): Unit = runBlocking {
        assertFailsWith<IOException> {
            StreamCopy.copy(null, ByteArrayOutputStream(), 1)
        }
        assertFailsWith<IOException> {
            StreamCopy.copy(ByteArrayInputStream(byteArrayOf(1)), null, 1)
        }
    }

    @Test
    fun `read failures and write failures keep their category`(): Unit = runBlocking {
        val unreadable = object : InputStream() {
            override fun read(): Int = throw IOException("network")
        }
        assertFailsWith<DownloadReadException> {
            StreamCopy.copy(unreadable, ByteArrayOutputStream(), 1)
        }

        val unwritable = object : OutputStream() {
            override fun write(b: Int) {
                throw IOException("disk")
            }
        }
        assertFailsWith<DownloadWriteException> {
            StreamCopy.copy(ByteArrayInputStream(byteArrayOf(1)), unwritable, 1)
        }
    }

    @Test
    fun `copy is cancellable and does not report success`() = runBlocking {
        val total = 1_000_000
        val output = ByteArrayOutputStream()
        val job = launch(Dispatchers.Default) {
            StreamCopy.copy(
                SlowInputStream(total = total, chunk = 4_096, delayMillis = 2),
                output,
                total.toLong(),
            )
        }
        delay(40)
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertTrue(output.size() < total, "copied=${output.size()}")
    }

    @Test
    fun `computes incremental sha256 digest matching the full payload`() = runBlocking {
        val data = ByteArray(300_000) { (it * 13 % 251).toByte() }
        val output = ByteArrayOutputStream()
        val incremental = MessageDigest.getInstance("SHA-256")

        val written = StreamCopy.copy(
            input = ByteArrayInputStream(data),
            output = output,
            expectedBytes = data.size.toLong(),
            digest = incremental,
        )

        assertEquals(data.size.toLong(), written)
        assertContentEquals(data, output.toByteArray())
        assertContentEquals(MessageDigest.getInstance("SHA-256").digest(data), incremental.digest())
    }

    @Test
    fun `stall timeout invokes callback and fails with DownloadReadException`() = runBlocking {
        val stalled = AtomicBoolean(false)
        val released = CountDownLatch(1)
        val hangingStream = object : InputStream() {
            override fun read(): Int = read(ByteArray(1), 0, 1)
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                released.await()
                throw IOException("socket closed on stall")
            }
        }

        assertFailsWith<DownloadReadException> {
            StreamCopy.copy(
                input = hangingStream,
                output = ByteArrayOutputStream(),
                expectedBytes = 1024L,
                stallTimeoutMillis = 80L,
                onStall = {
                    stalled.set(true)
                    released.countDown()
                },
            )
        }
        assertTrue(stalled.get())
    }

    @Test
    fun `sustained slow transfer triggers SlowTransferException after warmup when enough bytes remain`() = runBlocking {
        val aborted = AtomicBoolean(false)
        var nowNanos = 0L
        val chunk = ByteArray(1024) { 1 }
        val trickling = object : InputStream() {
            private var emitted = 0
            override fun read(): Int = read(ByteArray(1), 0, 1)
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (aborted.get()) throw IOException("aborted")
                if (emitted >= 1024 * 1024) return -1
                val count = minOf(chunk.size, length)
                System.arraycopy(chunk, 0, buffer, offset, count)
                emitted += count
                // Advance simulated clock by 500ms per 1 KiB -> ~2 KiB/s.
                nowNanos += 500_000_000L
                return count
            }
        }

        val failure = assertFailsWith<SlowTransferException> {
            StreamCopy.copy(
                input = trickling,
                output = ByteArrayOutputStream(),
                expectedBytes = 1024L * 1024L,
                onStall = { aborted.set(true) },
                slowPolicy = SlowTransferPolicy(
                    warmupMillis = 2_000L,
                    windowMillis = 2_000L,
                    minBytesPerSecond = 24L * 1024L,
                    minTotalBytes = 512L * 1024L,
                    minRemainingBytes = 256L * 1024L,
                ),
                clockNanos = { nowNanos },
            )
        }
        assertTrue(aborted.get())
        assertTrue(failure.bytesPerSecond < 24L * 1024L)
    }

    @Test
    fun `slow transfer policy does not abort when remaining bytes are below threshold`() = runBlocking {
        val aborted = AtomicBoolean(false)
        var nowNanos = 0L
        val total = 600 * 1024
        val data = ByteArray(total) { 7 }
        val stream = object : InputStream() {
            private var pos = 0
            override fun read(): Int = if (pos >= total) -1 else data[pos++].toInt() and 0xff
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pos >= total) return -1
                // First burst delivers 500 KiB quickly; final 100 KiB trickles slowly.
                val count = if (pos < 500 * 1024) {
                    minOf(64 * 1024, length, 500 * 1024 - pos)
                } else {
                    nowNanos += 1_000_000_000L
                    minOf(1024, length, total - pos)
                }
                System.arraycopy(data, pos, buffer, offset, count)
                pos += count
                return count
            }
        }
        val output = ByteArrayOutputStream()

        val written = StreamCopy.copy(
            input = stream,
            output = output,
            expectedBytes = total.toLong(),
            onStall = { aborted.set(true) },
            slowPolicy = SlowTransferPolicy(
                warmupMillis = 1_000L,
                windowMillis = 1_000L,
                minBytesPerSecond = 24L * 1024L,
                minTotalBytes = 512L * 1024L,
                minRemainingBytes = 256L * 1024L,
            ),
            clockNanos = { nowNanos },
        )

        assertEquals(total.toLong(), written)
        assertTrue(!aborted.get())
    }

    private class SlowInputStream(
        private val total: Int,
        private val chunk: Int,
        private val delayMillis: Long,
    ) : InputStream() {
        private var position = 0

        override fun read(): Int {
            val single = ByteArray(1)
            return if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xff
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= total) return -1
            Thread.sleep(delayMillis)
            val count = minOf(chunk, length, total - position)
            Arrays.fill(buffer, offset, offset + count, 1.toByte())
            position += count
            return count
        }
    }
}
