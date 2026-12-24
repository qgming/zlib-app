package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.common.appText
import com.qgming.zlib.core.common.R as TextR

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A failure while reading the network body (retryable as a network error). */
internal class DownloadReadException(cause: IOException) : IOException(cause.message, cause)

/** A failure while writing to the SAF document (storage, never auto-retried). */
internal class DownloadWriteException(cause: IOException) : IOException(cause.message, cause)

internal class DownloadIncompleteException(
    val expected: Long,
    val actual: Long,
) : IOException(appText(TextR.string.text_download_incomplete_expected_bytes_received_bytes, expected, actual))

internal class DownloadEmptyException : IOException(appText(TextR.string.text_the_download_is_empty))

/** Sustained transfer throughput fell below the acceptable floor while enough bytes remain to rotate mirrors. */
internal class SlowTransferException(
    val bytesPerSecond: Long,
) : IOException("Download transfer too slow ($bytesPerSecond B/s)")

internal data class SlowTransferPolicy(
    val warmupMillis: Long = 10_000L,
    val windowMillis: Long = 10_000L,
    val minBytesPerSecond: Long = 24L * 1024L,
    val minTotalBytes: Long = 512L * 1024L,
    val minRemainingBytes: Long = 256L * 1024L,
)

/**
 * Copies exactly one response body (or one SAF document) with cooperative cancellation,
 * overlapping read/write buffering, optional incremental digesting, optional stall & sustained
 * slow-transfer detection, and an exact length check. Deliberately never swallows [CancellationException].
 */
internal object StreamCopy {
    private const val READ_BUFFER_SIZE = 128 * 1024
    private const val WRITE_BUFFER_SIZE = 256 * 1024
    private const val CHANNEL_CAPACITY = 4
    private const val NANOS_PER_MILLI = 1_000_000L
    private const val NANOS_PER_SEC = 1_000_000_000L
    private const val MAX_SLOW_POLL_MILLIS = 5_000L
    internal const val DEFAULT_STALL_TIMEOUT_MILLIS = 30_000L

    private class Chunk(val bytes: ByteArray, val size: Int)

    suspend fun copy(
        input: InputStream?,
        output: OutputStream?,
        expectedBytes: Long?,
        digest: MessageDigest? = null,
        onStall: (() -> Unit)? = null,
        stallTimeoutMillis: Long = DEFAULT_STALL_TIMEOUT_MILLIS,
        slowPolicy: SlowTransferPolicy? = null,
        clockNanos: () -> Long = System::nanoTime,
        onProgress: suspend (written: Long) -> Unit = {},
    ): Long {
        if (input == null) throw IOException(appText(TextR.string.text_cannot_read_the_download))
        if (output == null) throw IOException(appText(TextR.string.text_cannot_write_the_destination_file))

        val expected = expectedBytes?.takeIf { it >= 0 }
        val activeSlowPolicy = slowPolicy?.takeIf { policy ->
            onStall != null &&
                policy.windowMillis > 0L &&
                policy.minBytesPerSecond > 0L &&
                (expected == null || expected >= policy.minTotalBytes)
        }
        val buffered = if (output is BufferedOutputStream) output else BufferedOutputStream(output, WRITE_BUFFER_SIZE)
        var written = 0L
        val startedAtNanos = clockNanos()
        var lastDataNanos = startedAtNanos
        var warmedUp = activeSlowPolicy != null && activeSlowPolicy.warmupMillis <= 0L
        var windowStartNanos = startedAtNanos
        var windowStartBytes = 0L

        fun checkSlowTransfer(nowNanos: Long) {
            val policy = activeSlowPolicy ?: return
            if (expected != null && expected - written < policy.minRemainingBytes) return
            if (!warmedUp) {
                if (nowNanos - startedAtNanos >= policy.warmupMillis * NANOS_PER_MILLI) {
                    warmedUp = true
                    windowStartNanos = nowNanos
                    windowStartBytes = written
                }
                return
            }
            val windowElapsedNanos = nowNanos - windowStartNanos
            if (windowElapsedNanos >= policy.windowMillis * NANOS_PER_MILLI) {
                val deltaBytes = (written - windowStartBytes).coerceAtLeast(0L)
                val bytesPerSecond = if (windowElapsedNanos > 0L) {
                    (deltaBytes * NANOS_PER_SEC) / windowElapsedNanos
                } else {
                    Long.MAX_VALUE
                }
                if (bytesPerSecond < policy.minBytesPerSecond) {
                    onStall?.invoke()
                    throw SlowTransferException(bytesPerSecond)
                }
                windowStartNanos = nowNanos
                windowStartBytes = written
            }
        }

        coroutineScope {
            val channel = Channel<Chunk>(CHANNEL_CAPACITY)
            val pool = Channel<ByteArray>(CHANNEL_CAPACITY + 2)
            val producer = launch(Dispatchers.IO) {
                try {
                    while (isActive) {
                        val buffer = pool.tryReceive().getOrNull() ?: ByteArray(READ_BUFFER_SIZE)
                        val read = try {
                            input.read(buffer)
                        } catch (io: IOException) {
                            channel.close(DownloadReadException(io))
                            return@launch
                        }
                        if (read < 0) {
                            channel.close()
                            return@launch
                        }
                        if (read == 0) {
                            pool.trySend(buffer)
                            continue
                        }
                        channel.send(Chunk(buffer, read))
                    }
                } catch (cancelled: CancellationException) {
                    channel.close(cancelled)
                    throw cancelled
                } catch (t: Throwable) {
                    channel.close(t)
                }
            }

            try {
                val hasStallGuard = onStall != null && stallTimeoutMillis > 0L
                val pollMillis = when {
                    activeSlowPolicy != null && hasStallGuard ->
                        minOf(stallTimeoutMillis, (activeSlowPolicy.windowMillis / 2L).coerceAtLeast(50L), MAX_SLOW_POLL_MILLIS)
                    activeSlowPolicy != null ->
                        minOf((activeSlowPolicy.windowMillis / 2L).coerceAtLeast(50L), MAX_SLOW_POLL_MILLIS)
                    else -> stallTimeoutMillis
                }
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val received = if (hasStallGuard || activeSlowPolicy != null) {
                        withTimeoutOrNull(pollMillis) { channel.receiveCatching() }
                    } else {
                        channel.receiveCatching()
                    }
                    if (received == null) {
                        val nowNanos = clockNanos()
                        if (hasStallGuard && nowNanos - lastDataNanos >= stallTimeoutMillis * NANOS_PER_MILLI) {
                            onStall.invoke()
                            throw DownloadReadException(SocketTimeoutException("Download stalled"))
                        }
                        checkSlowTransfer(nowNanos)
                        continue
                    }
                    if (received.isClosed) {
                        received.exceptionOrNull()?.let { throw it }
                        break
                    }
                    val chunk = received.getOrThrow()
                    currentCoroutineContext().ensureActive()
                    if (expected != null && chunk.size > expected - written) {
                        throw DownloadIncompleteException(expected, written + chunk.size)
                    }
                    digest?.update(chunk.bytes, 0, chunk.size)
                    try {
                        buffered.write(chunk.bytes, 0, chunk.size)
                    } catch (io: IOException) {
                        throw DownloadWriteException(io)
                    }
                    pool.trySend(chunk.bytes)
                    written += chunk.size
                    val nowNanos = clockNanos()
                    lastDataNanos = nowNanos
                    onProgress(written)
                    checkSlowTransfer(nowNanos)
                }
            } finally {
                producer.cancel()
                channel.close()
                pool.close()
            }
        }

        try {
            buffered.flush()
        } catch (io: IOException) {
            throw DownloadWriteException(io)
        }
        if (written == 0L) throw DownloadEmptyException()
        if (expected != null && written != expected) {
            throw DownloadIncompleteException(expected, written)
        }
        return written
    }
}
