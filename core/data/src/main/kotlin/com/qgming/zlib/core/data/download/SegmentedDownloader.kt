package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.common.SafeLog
import com.qgming.zlib.core.network.DomainPolicy
import com.qgming.zlib.core.network.EapiHeaders
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Parallel Range downloader for anonymous CDN responses that advertise `Accept-Ranges: bytes`
 * and a strong ETag.
 *
 * Segment 0 reuses the already-open HTTP 200 response while Segment 1 probes Range support.
 * If the CDN declines Range, returns a mismatched ETag, or rate-limits the probe, Segment 0
 * transparently finishes the full body as a single stream without wasting the connection.
 *
 * Security invariant: only ever called for anonymous CDN URLs (`!eapi`), with zero cookies or
 * account headers and strict standard-HTTPS validation.
 */
internal object SegmentedDownloader {
    internal const val DEFAULT_MIN_FILE_BYTES = 1024L * 1024L
    internal const val DEFAULT_MAX_SEGMENTS = 4
    internal const val DEFAULT_MIN_SEGMENT_BYTES = 512L * 1024L
    private const val MIN_FREE_SPACE_MARGIN = 64L * 1024 * 1024
    private const val IO_BUFFER_SIZE = 128 * 1024
    private const val REPORT_STEP_BYTES = 64 * 1024L
    private const val MAX_SEGMENT_ATTEMPTS = 3

    fun canAttempt(
        eapi: Boolean,
        response: Response,
        totalBytes: Long?,
        stagingParent: File,
        minFileBytes: Long = DEFAULT_MIN_FILE_BYTES,
    ): DownloadRepresentation? {
        if (eapi || response.code != 200) return null
        val total = totalBytes?.takeIf { it >= minFileBytes } ?: return null
        val acceptRanges = response.header("Accept-Ranges").orEmpty()
        if (!acceptRanges.contains("bytes", ignoreCase = true)) return null
        val representation = DownloadRepresentation.from(response.request.url, response.header("ETag"))
            ?: return null
        val usable = stagingParent.usableSpace
        if (usable > 0L && usable < total + MIN_FREE_SPACE_MARGIN) return null
        return representation
    }

    suspend fun download(
        client: OkHttpClient,
        initialResponse: Response,
        representation: DownloadRepresentation,
        totalBytes: Long,
        stagingFile: File,
        registerCall: (Call) -> () -> Unit,
        cancelInitialCall: () -> Unit,
        onNetworkBytes: suspend (totalCopied: Long) -> Unit,
        maxSegments: Int = DEFAULT_MAX_SEGMENTS,
        minSegmentBytes: Long = DEFAULT_MIN_SEGMENT_BYTES,
        slowPolicy: SlowTransferPolicy? = null,
        isAllowedUrl: (HttpUrl) -> Boolean = DomainPolicy::isStandardHttps,
    ): Boolean {
        val url = initialResponse.request.url
        if (!isAllowedUrl(url) || !representation.matchesUrl(url)) return false
        val ranges = DownloadRange.segmentRanges(totalBytes, maxSegments, minSegmentBytes)
        if (ranges.size < 2) return false

        RandomAccessFile(stagingFile, "rw").use { raf ->
            try {
                raf.setLength(totalBytes)
            } catch (io: IOException) {
                throw DownloadWriteException(io)
            }
            val channel = raf.channel
            val totalCopied = AtomicLong(0L)
            val lastReported = AtomicLong(0L)

            suspend fun recordBytes(delta: Int) {
                if (delta <= 0) return
                val current = totalCopied.addAndGet(delta.toLong())
                val previous = lastReported.get()
                if (current - previous >= REPORT_STEP_BYTES && lastReported.compareAndSet(previous, current)) {
                    onNetworkBytes(current)
                }
            }

            val rangeConfirmed = CompletableDeferred<Boolean>()
            SafeLog.d("Download", "segmented start segments=${ranges.size} total=$totalBytes")

            coroutineScope {
                val activePolicy = slowPolicy?.takeIf {
                    it.windowMillis > 0L && it.minBytesPerSecond > 0L && totalBytes >= it.minTotalBytes
                }
                val watchdog = activePolicy?.let { policy ->
                    launch(Dispatchers.Default) {
                        if (policy.warmupMillis > 0L) delay(policy.warmupMillis)
                        while (isActive) {
                            val before = totalCopied.get()
                            if (totalBytes - before < policy.minRemainingBytes) break
                            delay(policy.windowMillis)
                            val after = totalCopied.get()
                            if (totalBytes - after < policy.minRemainingBytes) break
                            val bps = ((after - before).coerceAtLeast(0L) * 1_000L) / policy.windowMillis
                            if (bps < policy.minBytesPerSecond) {
                                cancelInitialCall()
                                throw SlowTransferException(bps)
                            }
                        }
                    }
                }
                val workerJobs = mutableListOf<Job>()
                val probeJob = launch(Dispatchers.IO) {
                    val probeRange = ranges[1]
                    val confirmed = runProbeSegment(
                        client = client,
                        url = url,
                        representation = representation,
                        range = probeRange,
                        totalBytes = totalBytes,
                        channel = channel,
                        registerCall = registerCall,
                        onRangeConfirmed = { rangeConfirmed.complete(true) },
                        onBytes = ::recordBytes,
                    )
                    if (!confirmed) {
                        rangeConfirmed.complete(false)
                    }
                }
                workerJobs += probeJob

                for (index in 2 until ranges.size) {
                    val segmentRange = ranges[index]
                    workerJobs += launch(Dispatchers.IO) {
                        if (!rangeConfirmed.await()) return@launch
                        downloadSegmentWithRetries(
                            client = client,
                            url = url,
                            representation = representation,
                            range = segmentRange,
                            totalBytes = totalBytes,
                            channel = channel,
                            registerCall = registerCall,
                            onBytes = ::recordBytes,
                        )
                    }
                }

                // Segment 0 reuses the open HTTP 200 stream.
                val initialHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                    if (cause != null) cancelInitialCall()
                }
                try {
                    val seg0Length = ranges[0].last - ranges[0].first + 1L
                    var offset = 0L
                    val input = initialResponse.body.byteStream()
                    val buffer = ByteArray(IO_BUFFER_SIZE)
                    var targetLength = seg0Length
                    var checkedConfirmation = false

                    while (offset < targetLength) {
                        coroutineContext.ensureActive()
                        val remaining = targetLength - offset
                        val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                        val read = try {
                            input.read(buffer, 0, toRead)
                        } catch (io: IOException) {
                            throw DownloadReadException(io)
                        }
                        if (read < 0) {
                            throw DownloadIncompleteException(targetLength, offset)
                        }
                        if (read == 0) continue
                        writeFully(channel, buffer, read, offset)
                        offset += read
                        recordBytes(read)

                        if (offset == seg0Length && !checkedConfirmation) {
                            checkedConfirmation = true
                            val confirmed = rangeConfirmed.await()
                            if (confirmed) {
                                // Stop the initial stream cleanly now that S1..Sn cover the rest.
                                cancelInitialCall()
                                runCatching { initialResponse.close() }
                                break
                            } else {
                                // CDN declined Range; continue reading the full body on S0.
                                targetLength = totalBytes
                            }
                        }
                    }
                    if (!checkedConfirmation) {
                        rangeConfirmed.await()
                    }
                } finally {
                    initialHandle?.dispose()
                }
                workerJobs.forEach { it.join() }
                watchdog?.cancel()
            }

            val finalCopied = totalCopied.get()
            onNetworkBytes(finalCopied)
            if (finalCopied != totalBytes) {
                throw DownloadIncompleteException(totalBytes, finalCopied)
            }
        }
        return true
    }

    /**
     * Runs Segment 1 as both the Range capability probe and a real worker.
     * Returns `false` (without throwing) when the server declines Range or rate-limits the probe,
     * allowing Segment 0 to seamlessly finish single-stream.
     */
    private suspend fun runProbeSegment(
        client: OkHttpClient,
        url: HttpUrl,
        representation: DownloadRepresentation,
        range: LongRange,
        totalBytes: Long,
        channel: FileChannel,
        registerCall: (Call) -> () -> Unit,
        onRangeConfirmed: () -> Unit,
        onBytes: suspend (Int) -> Unit,
    ): Boolean {
        val request = segmentRequest(url, representation.etag, range.first, range.last)
        val call = client.newCall(request)
        val unregister = registerCall(call)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        val expectedLength = range.last - range.first + 1L
        var written = 0L
        var confirmed = false
        try {
            val response = try {
                coroutineContext.ensureActive()
                call.execute()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                // Probe could not establish a second connection; fall back to S0 cleanly.
                SafeLog.d("Download", "segmented probe network fallback")
                return false
            }
            confirmed = response.use { resp ->
                if (!isValidSegmentResponse(resp, representation, range.first, range.last, totalBytes)) {
                    SafeLog.d("Download", "segmented probe declined code=${resp.code}")
                    return@use false
                }
                onRangeConfirmed()
                written = copySegmentBody(resp, channel, range.first, expectedLength, onBytes)
                true
            }
        } finally {
            cancelHandle?.dispose()
            unregister()
        }
        if (confirmed && written < expectedLength) {
            // Probe was confirmed and partially transferred; finish the remainder with retries.
            downloadSegmentWithRetries(
                client = client,
                url = url,
                representation = representation,
                range = (range.first + written)..range.last,
                totalBytes = totalBytes,
                channel = channel,
                registerCall = registerCall,
                onBytes = onBytes,
            )
        }
        return confirmed
    }

    private suspend fun downloadSegmentWithRetries(
        client: OkHttpClient,
        url: HttpUrl,
        representation: DownloadRepresentation,
        range: LongRange,
        totalBytes: Long,
        channel: FileChannel,
        registerCall: (Call) -> () -> Unit,
        onBytes: suspend (Int) -> Unit,
    ) {
        var cursor = range.first
        val end = range.last
        var lastError: IOException? = null

        for (attempt in 1..MAX_SEGMENT_ATTEMPTS) {
            coroutineContext.ensureActive()
            val request = segmentRequest(url, representation.etag, cursor, end)
            val call = client.newCall(request)
            val unregister = registerCall(call)
            val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) call.cancel()
            }
            try {
                val response = try {
                    coroutineContext.ensureActive()
                    call.execute()
                } catch (io: IOException) {
                    throw DownloadReadException(io)
                }
                response.use { resp ->
                    if (!isValidSegmentResponse(resp, representation, cursor, end, totalBytes)) {
                        throw DownloadReadException(IOException("Segment range rejected (HTTP ${resp.code})"))
                    }
                    val expectedLength = end - cursor + 1L
                    val written = copySegmentBody(resp, channel, cursor, expectedLength, onBytes)
                    cursor += written
                    if (cursor > end) return
                    lastError = DownloadIncompleteException(expectedLength, written)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (write: DownloadWriteException) {
                throw write
            } catch (read: DownloadReadException) {
                coroutineContext.ensureActive()
                lastError = read
            } finally {
                cancelHandle?.dispose()
                unregister()
            }
        }
        throw lastError ?: DownloadReadException(IOException("Segment download failed"))
    }

    private suspend fun copySegmentBody(
        response: Response,
        channel: FileChannel,
        startOffset: Long,
        expectedLength: Long,
        onBytes: suspend (Int) -> Unit,
    ): Long {
        val input = response.body.byteStream()
        val buffer = ByteArray(IO_BUFFER_SIZE)
        var written = 0L
        while (written < expectedLength) {
            coroutineContext.ensureActive()
            val toRead = minOf(buffer.size.toLong(), expectedLength - written).toInt()
            val read = try {
                input.read(buffer, 0, toRead)
            } catch (io: IOException) {
                coroutineContext.ensureActive()
                if (written > 0L) return written
                throw DownloadReadException(io)
            }
            if (read < 0) break
            if (read == 0) continue
            writeFully(channel, buffer, read, startOffset + written)
            written += read
            onBytes(read)
        }
        return written
    }

    private fun writeFully(channel: FileChannel, bytes: ByteArray, length: Int, fileOffset: Long) {
        val buf = ByteBuffer.wrap(bytes, 0, length)
        var pos = fileOffset
        try {
            while (buf.hasRemaining()) {
                val written = channel.write(buf, pos)
                if (written <= 0) throw IOException("FileChannel wrote 0 bytes")
                pos += written
            }
        } catch (io: IOException) {
            throw DownloadWriteException(io)
        }
    }

    private fun isValidSegmentResponse(
        response: Response,
        representation: DownloadRepresentation,
        start: Long,
        end: Long,
        totalBytes: Long,
    ): Boolean {
        if (response.code != 206) return false
        if (response.header("Content-Encoding")?.equals("identity", ignoreCase = true) == false) return false
        val contentType = response.header("Content-Type").orEmpty().lowercase()
        if (contentType.contains("multipart/byteranges") || contentType.contains("text/html") || contentType.contains("json")) {
            return false
        }
        if (!representation.matchesResponse(response.request.url, response.header("ETag"))) return false
        val contentRange = DownloadRange.parseContentRange(response.header("Content-Range")) ?: return false
        if (contentRange.start != start || contentRange.end != end || contentRange.total != totalBytes) return false
        val contentLength = response.body.contentLength()
        if (contentLength >= 0 && contentLength != contentRange.length) return false
        return true
    }

    private fun segmentRequest(url: HttpUrl, etag: String, start: Long, end: Long): Request = Request.Builder()
        .url(url)
        .get()
        .header("User-Agent", EapiHeaders.USER_AGENT)
        .header("Accept", "*/*")
        .header("Accept-Encoding", "identity")
        .header("Range", DownloadRange.rangeHeader(start, end))
        .header("If-Range", etag)
        .build()
}
