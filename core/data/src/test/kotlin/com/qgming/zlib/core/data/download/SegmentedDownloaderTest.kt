package com.qgming.zlib.core.data.download

import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer

class SegmentedDownloaderTest {
    private val etag = "\"strong-book-etag\""

    @Test
    fun `downloads four segments in parallel and assembles byte-identical file with zero credentials`() = runBlocking {
        val payload = ByteArray(128 * 1024) { index -> ((index * 31 + 7) % 251).toByte() }
        val seenRequests = CopyOnWriteArrayList<RecordedRequest>()
        val rangeRegex = Regex("""bytes=(\d+)-(\d+)""")

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    seenRequests += request
                    val rangeHeader = request.getHeader("Range")
                    if (rangeHeader == null) {
                        return MockResponse()
                            .setResponseCode(200)
                            .setHeader("Accept-Ranges", "bytes")
                            .setHeader("ETag", etag)
                            .setHeader("Content-Length", payload.size)
                            .setBody(Buffer().write(payload))
                    }
                    val match = rangeRegex.matchEntire(rangeHeader)
                        ?: return MockResponse().setResponseCode(400)
                    val start = match.groupValues[1].toInt()
                    val end = match.groupValues[2].toInt()
                    val slice = payload.copyOfRange(start, end + 1)
                    return MockResponse()
                        .setResponseCode(206)
                        .setHeader("ETag", etag)
                        .setHeader("Content-Range", "bytes $start-$end/${payload.size}")
                        .setHeader("Content-Length", slice.size)
                        .setBody(Buffer().write(slice))
                }
            }
            server.start()

            val client = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES).build()
            val stagingDir = Files.createTempDirectory("seg-dl-test").toFile()
            val stagingFile = stagingDir.resolve("book.stage")
            try {
                val url = server.url("/cdn/book.epub")
                val initialCall = client.newCall(Request.Builder().url(url).build())
                initialCall.execute().use { initialResponse ->
                    val rep = assertNotNull(
                        SegmentedDownloader.canAttempt(
                            eapi = false,
                            response = initialResponse,
                            totalBytes = payload.size.toLong(),
                            stagingParent = stagingDir,
                            minFileBytes = 64 * 1024L,
                        ),
                    )
                    var lastReported = 0L
                    val used = SegmentedDownloader.download(
                        client = client,
                        initialResponse = initialResponse,
                        representation = rep,
                        totalBytes = payload.size.toLong(),
                        stagingFile = stagingFile,
                        registerCall = { {} },
                        cancelInitialCall = { initialCall.cancel() },
                        onNetworkBytes = { lastReported = it },
                        maxSegments = 4,
                        minSegmentBytes = 16 * 1024L,
                        isAllowedUrl = { it.host == server.hostName && it.port == server.port },
                    )
                    assertTrue(used)
                    assertEquals(payload.size.toLong(), lastReported)
                }

                assertContentEquals(payload, stagingFile.readBytes())
                // 1 initial GET + 3 ranged GETs (segments 1..3).
                assertEquals(4, seenRequests.size)
                assertTrue(seenRequests.drop(1).all { it.getHeader("If-Range") == etag })
                assertTrue(seenRequests.all { it.getHeader("Cookie") == null })
                assertTrue(seenRequests.all { it.getHeader("remix-userid") == null })
                assertTrue(seenRequests.all { it.getHeader("remix-userkey") == null })
            } finally {
                stagingFile.delete()
                stagingDir.delete()
            }
        }
    }

    @Test
    fun `falls back seamlessly to single stream when range probe is declined with 429`() = runBlocking {
        val payload = ByteArray(96 * 1024) { index -> ((index * 17 + 3) % 241).toByte() }
        val seenRanges = CopyOnWriteArrayList<String>()

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val rangeHeader = request.getHeader("Range")
                    if (rangeHeader != null) {
                        seenRanges += rangeHeader
                        return MockResponse().setResponseCode(429)
                    }
                    return MockResponse()
                        .setResponseCode(200)
                        .setHeader("Accept-Ranges", "bytes")
                        .setHeader("ETag", etag)
                        .setHeader("Content-Length", payload.size)
                        .setBody(Buffer().write(payload))
                }
            }
            server.start()

            val client = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES).build()
            val stagingDir = Files.createTempDirectory("seg-dl-fallback").toFile()
            val stagingFile = stagingDir.resolve("book.stage")
            try {
                val url = server.url("/cdn/book.epub")
                val initialCall = client.newCall(Request.Builder().url(url).build())
                initialCall.execute().use { initialResponse ->
                    val rep = assertNotNull(
                        SegmentedDownloader.canAttempt(
                            eapi = false,
                            response = initialResponse,
                            totalBytes = payload.size.toLong(),
                            stagingParent = stagingDir,
                            minFileBytes = 64 * 1024L,
                        ),
                    )
                    val used = SegmentedDownloader.download(
                        client = client,
                        initialResponse = initialResponse,
                        representation = rep,
                        totalBytes = payload.size.toLong(),
                        stagingFile = stagingFile,
                        registerCall = { {} },
                        cancelInitialCall = { initialCall.cancel() },
                        onNetworkBytes = {},
                        maxSegments = 4,
                        minSegmentBytes = 16 * 1024L,
                        isAllowedUrl = { it.host == server.hostName && it.port == server.port },
                    )
                    assertTrue(used)
                }
                assertContentEquals(payload, stagingFile.readBytes())
                // Only the probe segment attempted Range; S2/S3 never fired after probe returned false.
                assertEquals(1, seenRanges.size)
            } finally {
                stagingFile.delete()
                stagingDir.delete()
            }
        }
    }

    @Test
    fun `falls back seamlessly to single stream when probe returns mismatched etag`() = runBlocking {
        val payload = ByteArray(80 * 1024) { index -> (index % 199).toByte() }

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val rangeHeader = request.getHeader("Range")
                    if (rangeHeader != null) {
                        return MockResponse()
                            .setResponseCode(206)
                            .setHeader("ETag", "\"different-etag\"")
                            .setHeader("Content-Range", "bytes 20480-40959/${payload.size}")
                            .setBody(Buffer().write(ByteArray(20480)))
                    }
                    return MockResponse()
                        .setResponseCode(200)
                        .setHeader("Accept-Ranges", "bytes")
                        .setHeader("ETag", etag)
                        .setHeader("Content-Length", payload.size)
                        .setBody(Buffer().write(payload))
                }
            }
            server.start()

            val client = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES).build()
            val stagingDir = Files.createTempDirectory("seg-dl-etag").toFile()
            val stagingFile = stagingDir.resolve("book.stage")
            try {
                val url = server.url("/cdn/book.epub")
                val initialCall = client.newCall(Request.Builder().url(url).build())
                initialCall.execute().use { initialResponse ->
                    val rep = assertNotNull(
                        SegmentedDownloader.canAttempt(
                            eapi = false,
                            response = initialResponse,
                            totalBytes = payload.size.toLong(),
                            stagingParent = stagingDir,
                            minFileBytes = 64 * 1024L,
                        ),
                    )
                    val used = SegmentedDownloader.download(
                        client = client,
                        initialResponse = initialResponse,
                        representation = rep,
                        totalBytes = payload.size.toLong(),
                        stagingFile = stagingFile,
                        registerCall = { {} },
                        cancelInitialCall = { initialCall.cancel() },
                        onNetworkBytes = {},
                        maxSegments = 4,
                        minSegmentBytes = 16 * 1024L,
                        isAllowedUrl = { it.host == server.hostName && it.port == server.port },
                    )
                    assertTrue(used)
                }
                assertContentEquals(payload, stagingFile.readBytes())
            } finally {
                stagingFile.delete()
                stagingDir.delete()
            }
        }
    }

    @Test
    fun `canAttempt rejects eapi responses weak etags missing accept-ranges and small files`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Accept-Ranges", "bytes")
                    .setHeader("ETag", etag)
                    .setBody("hello"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Accept-Ranges", "bytes")
                    .setHeader("ETag", "W/\"weak\"")
                    .setBody("hello"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("ETag", etag)
                    .setBody("hello"),
            )
            server.start()

            val client = OkHttpClient()
            val stagingDir = Files.createTempDirectory("seg-dl-guard").toFile()
            try {
                client.newCall(Request.Builder().url(server.url("/1")).build()).execute().use { resp ->
                    assertNull(SegmentedDownloader.canAttempt(eapi = true, resp, 10L * 1024 * 1024, stagingDir))
                    assertNull(SegmentedDownloader.canAttempt(eapi = false, resp, 1024L, stagingDir))
                    assertNotNull(SegmentedDownloader.canAttempt(eapi = false, resp, 10L * 1024 * 1024, stagingDir))
                }
                client.newCall(Request.Builder().url(server.url("/2")).build()).execute().use { resp ->
                    assertNull(SegmentedDownloader.canAttempt(eapi = false, resp, 10L * 1024 * 1024, stagingDir))
                }
                client.newCall(Request.Builder().url(server.url("/3")).build()).execute().use { resp ->
                    assertNull(SegmentedDownloader.canAttempt(eapi = false, resp, 10L * 1024 * 1024, stagingDir))
                }
            } finally {
                stagingDir.delete()
            }
        }
    }
}
