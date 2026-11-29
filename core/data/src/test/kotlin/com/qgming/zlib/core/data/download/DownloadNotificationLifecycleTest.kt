package com.qgming.zlib.core.data.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadNotificationLifecycleTest {
    @Test
    fun `progress is throttled but state changes are immediate`() {
        val lifecycle = DownloadNotificationLifecycle()
        lifecycle.begin("book")
        assertTrue(lifecycle.shouldPost("book", "RESOLVING", 0))
        assertFalse(lifecycle.shouldPost("book", "RESOLVING", 999_999_999))
        assertTrue(lifecycle.shouldPost("book", "RESOLVING", 1_000_000_000))
        assertTrue(lifecycle.shouldPost("book", "DOWNLOADING", 1_000_000_001))
        assertTrue(lifecycle.shouldPost("book", "QUEUED", 1_000_000_002))
        assertFalse(lifecycle.shouldPost("other", "DOWNLOADING", 5_000_000_000))
    }

    @Test
    fun `dismissed task stays hidden through automatic retries until an explicit new run`() {
        val lifecycle = DownloadNotificationLifecycle()
        lifecycle.begin("book")
        val dismissedRun = lifecycle.generation
        lifecycle.dismiss("book", dismissedRun)
        listOf("DOWNLOADING", "QUEUED", "RESOLVING", "DOWNLOADING", "FINISHED").forEach { state ->
            assertFalse(lifecycle.shouldPost("book", state, 10_000_000_000))
        }
        lifecycle.begin("book")
        assertNotEquals(dismissedRun, lifecycle.generation)
        lifecycle.dismiss("book", dismissedRun)
        assertTrue(lifecycle.shouldPost("book", "RESOLVING", 0))
    }

    @Test
    fun `old notifications and process instances cannot dismiss a different run`() {
        val old = DownloadNotificationLifecycle().apply { begin("book") }
        val restored = DownloadNotificationLifecycle().apply { begin("book") }
        assertNotEquals(old.generation, restored.generation)
        restored.dismiss("book", old.generation)
        restored.dismiss("other", restored.generation)
        restored.dismiss("book", null)
        assertTrue(restored.shouldPost("book", "DOWNLOADING", 0))
    }

    @Test
    fun `finished tasks no longer refresh and old cleanup cannot stop the next task`() {
        val lifecycle = DownloadNotificationLifecycle()
        lifecycle.begin("first")
        lifecycle.finish("first")
        assertNull(lifecycle.taskId)
        assertFalse(lifecycle.shouldPost("first", "DOWNLOADING", 0))
        lifecycle.begin("second")
        lifecycle.finish("first")
        assertTrue(lifecycle.shouldPost("second", "RESOLVING", 0))
    }

    @Test
    fun `percent handles unknown totals resumed offsets and large byte counts`() {
        assertNull(downloadPercent(512, null))
        assertNull(downloadPercent(512, 0))
        assertNull(downloadPercent(512, -1))
        assertEquals(0, downloadPercent(-1, 100))
        assertEquals(75, downloadPercent(750, 1_000))
        assertEquals(100, downloadPercent(1_001, 1_000))
        assertEquals(50, downloadPercent(Long.MAX_VALUE / 2, Long.MAX_VALUE))
        assertEquals(100, downloadPercent(Long.MAX_VALUE, Long.MAX_VALUE))
    }
}
