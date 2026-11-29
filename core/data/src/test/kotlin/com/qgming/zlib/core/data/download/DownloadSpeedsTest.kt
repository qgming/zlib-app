package com.qgming.zlib.core.data.download

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadSpeedsTest {
    @Test
    fun `slow transfer reports below the persisted progress threshold and stalls become zero`() = runTest {
        val speeds = DownloadSpeeds()
        lateinit var report: (Long) -> Unit
        val job = launch {
            speeds.measure("book", { testScheduler.currentTime * 1_000_000 }) {
                report = it
                awaitCancellation()
            }
        }
        runCurrent()
        assertEquals(DownloadSpeed("book", 0), speeds.speed.value)
        report(1_024)
        advanceTimeBy(999)
        runCurrent()
        assertEquals(0L, speeds.speed.value?.bytesPerSecond)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1_024L, speeds.speed.value?.bytesPerSecond)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(0L, speeds.speed.value?.bytesPerSecond)
        report(3_072)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2_048L, speeds.speed.value?.bytesPerSecond)
        job.cancelAndJoin()
    }

    @Test
    fun `sampling uses actual monotonic elapsed time and skips zero intervals`() = runTest {
        val speeds = DownloadSpeeds()
        var nanos = 50_000_000_000L
        lateinit var report: (Long) -> Unit
        val job = launch {
            speeds.measure("book", { nanos }) {
                report = it
                awaitCancellation()
            }
        }
        runCurrent()
        report(3_072)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(0L, speeds.speed.value?.bytesPerSecond)
        nanos += 1_500_000_000
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2_048L, speeds.speed.value?.bytesPerSecond)
        job.cancelAndJoin()
    }

    @Test
    fun `cancellation clears the rate and a resumed attempt measures only its new bytes`() = runTest {
        val speeds = DownloadSpeeds()
        lateinit var report: (Long) -> Unit
        fun start(id: String) = launch {
            speeds.measure(id, { testScheduler.currentTime * 1_000_000 }) {
                report = it
                awaitCancellation()
            }
        }
        val first = start("book")
        runCurrent()
        report(8 * 1024 * 1024L)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(8 * 1024 * 1024L, speeds.speed.value?.bytesPerSecond)
        first.cancelAndJoin()
        assertNull(speeds.speed.value)
        advanceTimeBy(10_000)
        runCurrent()
        assertNull(speeds.speed.value, "The old timer must not republish a rate")

        // StreamCopy starts each response at zero, including a resumed response appended to .part.
        val resumed = start("book")
        runCurrent()
        assertEquals(DownloadSpeed("book", 0), speeds.speed.value)
        report(512)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(DownloadSpeed("book", 512), speeds.speed.value)
        resumed.cancelAndJoin()
        val next = start("another-book")
        runCurrent()
        assertEquals(DownloadSpeed("another-book", 0), speeds.speed.value)
        next.cancelAndJoin()
        assertNull(speeds.speed.value)
    }

    @Test
    fun `completed and short transfers leave no sampler or cached speed`() = runTest {
        val speeds = DownloadSpeeds()
        val completed = speeds.measure("book", { testScheduler.currentTime * 1_000_000 }) { report ->
            report(1_024)
            delay(1_001)
            assertEquals(1_024L, speeds.speed.value?.bytesPerSecond)
            "finished"
        }
        assertEquals("finished", completed)
        assertNull(speeds.speed.value)
        speeds.measure("small", { testScheduler.currentTime * 1_000_000 }) { report -> report(512) }
        assertNull(speeds.speed.value)
        advanceTimeBy(5_000)
        runCurrent()
        assertNull(speeds.speed.value)
    }

    @Test
    fun `network or storage failure clears measurement before retry`() = runTest {
        val speeds = DownloadSpeeds()
        val failure = assertFailsWith<IOException> {
            speeds.measure("book", { testScheduler.currentTime * 1_000_000 }) { report ->
                report(4_096)
                delay(1_001)
                assertEquals(4_096L, speeds.speed.value?.bytesPerSecond)
                throw IOException("transfer failed")
            }
        }
        assertEquals("transfer failed", failure.message)
        assertNull(speeds.speed.value)
        speeds.measure("book", { testScheduler.currentTime * 1_000_000 }) { report ->
            assertEquals(0L, speeds.speed.value?.bytesPerSecond)
            report(1_024)
            delay(1_001)
            assertEquals(1_024L, speeds.speed.value?.bytesPerSecond)
        }
        assertNull(speeds.speed.value)
    }

    @Test
    fun `stream copy measures new response bytes with known and unknown total lengths`() = runTest {
        for (total in listOf(1_024L, null)) {
            val speeds = DownloadSpeeds()
            val output = ByteArrayOutputStream().apply { write(ByteArray(8_192)) }
            val result = speeds.measure("book", { testScheduler.currentTime * 1_000_000 }) { report ->
                StreamCopy.copy(ByteArrayInputStream(ByteArray(1_024)), output, total) { copied ->
                    report(copied)
                    delay(1_001)
                    assertEquals(1_024L, speeds.speed.value?.bytesPerSecond)
                }
            }
            assertEquals(1_024L, result)
            assertEquals(9_216, output.size())
            assertNull(speeds.speed.value)
        }
    }
}
