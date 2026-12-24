package com.qgming.zlib.core.data.download

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class DownloadDiamwallTest {
    private fun response(
        code: Int,
        url: String = "https://zlib.bz/eapi/book/1/abc/file",
        headers: Map<String, String> = emptyMap(),
    ): Response {
        val request = Request.Builder().url(url).build()
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("test")
            .body("{}".toResponseBody())
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        return builder.build()
    }

    @Test
    fun `cross-host cdn redirect and 200 json with diamwall cookie are not false positives`() {
        val cdnRedirect = response(
            code = 302,
            headers = mapOf(
                "Server" to "DiamWall",
                "Set-Cookie" to "__diamwall=pass123; Path=/",
                "Location" to "https://d1.cdn-zlib.example/books/123.epub",
            ),
        )
        assertFalse(DownloadEngine.isDiamwallChallenge(cdnRedirect))

        val jsonOk = response(
            code = 200,
            headers = mapOf(
                "Server" to "DiamWall",
                "Set-Cookie" to "__diamwall=pass123; Path=/",
                "Content-Type" to "application/json",
            ),
        )
        assertFalse(DownloadEngine.isDiamwallChallenge(jsonOk))
    }

    @Test
    fun `same-host redirect html challenge and 513 or 517 are detected as diamwall`() {
        val selfRedirect = response(
            code = 307,
            headers = mapOf(
                "Server" to "DiamWall",
                "Set-Cookie" to "__diamwall=challenge; Path=/",
                "Location" to "https://zlib.bz/eapi/book/1/abc/file",
            ),
        )
        assertTrue(DownloadEngine.isDiamwallChallenge(selfRedirect))

        val htmlChallenge = response(
            code = 200,
            headers = mapOf(
                "Server" to "DiamWall",
                "Content-Type" to "text/html; charset=utf-8",
            ),
        )
        assertTrue(DownloadEngine.isDiamwallChallenge(htmlChallenge))

        assertTrue(DownloadEngine.isDiamwallChallenge(response(code = 513)))
        assertTrue(DownloadEngine.isDiamwallChallenge(response(code = 517)))
        assertTrue(
            DownloadEngine.isDiamwallChallenge(
                response(code = 403, headers = mapOf("Server" to "DiamWall")),
            ),
        )
    }
}
