package com.qgming.zlib.core.data.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadRangeTest {
    @Test
    fun `unknown and negative stat sizes never produce a range offset`() {
        assertEquals(0L, DownloadRange.resumeOffset(null))
        assertEquals(0L, DownloadRange.resumeOffset(-1))
        assertEquals(0L, DownloadRange.resumeOffset(0))
        assertEquals(42L, DownloadRange.resumeOffset(42))
        assertNull(DownloadRange.requestHeader(0))
        assertNull(DownloadRange.requestHeader(-5))
        assertEquals("bytes=42-", DownloadRange.requestHeader(42))
    }

    @Test
    fun `content range parsing accepts a single segment with or without total`() {
        assertEquals(ContentRange(0, 99, 100), DownloadRange.parseContentRange("bytes 0-99/100"))
        assertEquals(ContentRange(100, 199, null), DownloadRange.parseContentRange("bytes 100-199/*"))
        assertEquals(ContentRange(5, 5, 6), DownloadRange.parseContentRange("BYTES 5-5/6"))
    }

    @Test
    fun `content range parsing rejects malformed or inconsistent segments`() {
        assertNull(DownloadRange.parseContentRange(null))
        assertNull(DownloadRange.parseContentRange(""))
        assertNull(DownloadRange.parseContentRange("bytes 100-199"))
        assertNull(DownloadRange.parseContentRange("items 0-99/100"))
        assertNull(DownloadRange.parseContentRange("bytes 100-99/200"))
        assertNull(DownloadRange.parseContentRange("bytes 0-99/99"))
        assertNull(DownloadRange.parseContentRange("bytes -1-99/100"))
        assertNull(DownloadRange.parseContentRange("bytes 0-99/abc"))
    }

    @Test
    fun `a 200 response always restarts from the beginning`() {
        val check = DownloadRange.evaluate(200, null, contentLength = 1234, requestedOffset = 800)
        assertEquals(DownloadCheck.Restart(1234), check)
        assertEquals(DownloadCheck.Restart(null), DownloadRange.evaluate(200, null, -1, 800))
    }

    @Test
    fun `a matching 206 continues at the requested offset`() {
        val check = DownloadRange.evaluate(
            status = 206,
            contentRangeHeader = "bytes 800-999/1234",
            contentLength = 200,
            requestedOffset = 800,
        )
        val append = assertIs<DownloadCheck.Append>(check)
        assertEquals(ContentRange(800, 999, 1234), append.range)
    }

    @Test
    fun `a 206 starting anywhere else is rejected`() {
        val check = DownloadRange.evaluate(
            status = 206,
            contentRangeHeader = "bytes 700-999/1234",
            contentLength = 300,
            requestedOffset = 800,
        )
        assertIs<DownloadCheck.Invalid>(check)
    }

    @Test
    fun `a 206 without a usable content range is rejected`() {
        assertIs<DownloadCheck.Invalid>(
            DownloadRange.evaluate(206, null, contentLength = 100, requestedOffset = 100),
        )
        assertIs<DownloadCheck.Invalid>(
            DownloadRange.evaluate(206, "bytes */1000", contentLength = 0, requestedOffset = 100),
        )
    }

    @Test
    fun `a 206 whose response length disagrees with content range is rejected`() {
        val check = DownloadRange.evaluate(
            status = 206,
            contentRangeHeader = "bytes 100-199/1000",
            contentLength = 50,
            requestedOffset = 100,
        )
        assertIs<DownloadCheck.Invalid>(check)
    }

    @Test
    fun `multipart and unsupported statuses are rejected`() {
        assertIs<DownloadCheck.Invalid>(
            DownloadRange.evaluate(
                status = 206,
                contentRangeHeader = "bytes 0-9/10",
                contentLength = 10,
                requestedOffset = 0,
                contentType = "multipart/byteranges; boundary=x",
            ),
        )
        assertIs<DownloadCheck.Invalid>(DownloadRange.evaluate(418, null, 0, 0))
    }

    @Test
    fun `completion requires the exact append segment and the declared total`() {
        val append = DownloadCheck.Append(ContentRange(100, 199, 200))
        assertEquals(CompletionCheck.Complete, DownloadRange.completion(append, 100, 100))
        assertEquals(CompletionCheck.Short(100, 50), DownloadRange.completion(append, 100, 50))
        assertEquals(CompletionCheck.Mismatch(100, 120), DownloadRange.completion(append, 100, 120))
    }

    @Test
    fun `an append that ends before the declared total is not complete`() {
        val partial = DownloadCheck.Append(ContentRange(100, 149, 200))
        assertEquals(CompletionCheck.Short(200, 150), DownloadRange.completion(partial, 100, 50))
    }

    @Test
    fun `an append with an unknown total cannot be declared complete`() {
        val append = DownloadCheck.Append(ContentRange(100, 199, null))
        assertEquals(CompletionCheck.UnknownTotal(200), DownloadRange.completion(append, 100, 100))
    }

    @Test
    fun `a 200 body must match its declared length to complete`() {
        assertEquals(CompletionCheck.Complete, DownloadRange.completion(DownloadCheck.Restart(100), 50, 100))
        assertEquals(CompletionCheck.Short(100, 40), DownloadRange.completion(DownloadCheck.Restart(100), 50, 40))
        assertEquals(
            CompletionCheck.UnknownTotal(40),
            DownloadRange.completion(DownloadCheck.Restart(null), 0, 40),
        )
    }

    @Test
    fun `parseUnsatisfiableTotal parses valid 416 headers and rejects malformed values`() {
        assertEquals(12345L, DownloadRange.parseUnsatisfiableTotal("bytes */12345"))
        assertEquals(1L, DownloadRange.parseUnsatisfiableTotal("BYTES */1"))
        assertNull(DownloadRange.parseUnsatisfiableTotal(null))
        assertNull(DownloadRange.parseUnsatisfiableTotal("bytes */0"))
        assertNull(DownloadRange.parseUnsatisfiableTotal("bytes */*"))
        assertNull(DownloadRange.parseUnsatisfiableTotal("bytes 0-99/100"))
    }

    @Test
    fun `segmentRanges splits large totals contiguously and returns empty for small files`() {
        assertEquals("bytes=0-1023", DownloadRange.rangeHeader(0, 1023))
        assertEquals(emptyList(), DownloadRange.segmentRanges(totalBytes = 1024L, maxSegments = 4, minSegmentBytes = 1024L))

        val ranges = DownloadRange.segmentRanges(totalBytes = 10_000_000L, maxSegments = 4, minSegmentBytes = 1024L * 1024L)
        assertEquals(4, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(9_999_999L, ranges.last().last)
        for (i in 1 until ranges.size) {
            assertEquals(ranges[i - 1].last + 1L, ranges[i].first)
        }
    }

    @Test
    fun `looksLikeBook rejects html error pages for non-html formats and accepts valid headers`() {
        val htmlPage = "  \n<!DOCTYPE html><html><body>Error</body></html>".toByteArray()
        val bomHtml = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "<html lang=\"en\">".toByteArray()

        assertFalse(DownloadEngine.looksLikeBook(htmlPage, "mobi"))
        assertFalse(DownloadEngine.looksLikeBook(htmlPage, "txt"))
        assertFalse(DownloadEngine.looksLikeBook(htmlPage, "azw3"))
        assertFalse(DownloadEngine.looksLikeBook(bomHtml, "epub"))
        assertFalse(DownloadEngine.looksLikeBook(htmlPage, "fb2"))
        assertTrue(DownloadEngine.looksLikeBook(htmlPage, "html"))

        assertTrue(DownloadEngine.looksLikeBook("PK\u0003\u0004book".toByteArray(), "epub"))
        assertTrue(DownloadEngine.looksLikeBook("%PDF-1.7\n".toByteArray(), "pdf"))
        assertTrue(DownloadEngine.looksLikeBook("<?xml version=\"1.0\"?><FictionBook>".toByteArray(), "fb2"))
        assertTrue(DownloadEngine.looksLikeBook("AT&TFORM".toByteArray(), "djvu"))
        assertFalse(DownloadEngine.looksLikeBook("not-djvu".toByteArray(), "djvu"))
    }
}
