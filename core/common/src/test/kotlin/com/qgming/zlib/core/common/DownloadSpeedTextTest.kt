package com.qgming.zlib.core.common

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadSpeedTextTest {
    @Test
    fun `zero and sub kilobyte rates always use KB per second`() {
        assertEquals("0.0\u00a0KB/s", downloadSpeedText(0))
        assertEquals("0.0\u00a0KB/s", downloadSpeedText(-1))
        assertEquals("0.5\u00a0KB/s", downloadSpeedText(512))
        assertEquals("1.0\u00a0KB/s", downloadSpeedText(1024))
        assertEquals("256.0\u00a0KB/s", downloadSpeedText(256 * 1024))
    }

    @Test
    fun `unit changes at one binary megabyte per second and never adds a third unit`() {
        assertEquals("1024.0\u00a0KB/s", downloadSpeedText(1024 * 1024 - 1))
        assertEquals("1.0\u00a0MB/s", downloadSpeedText(1024 * 1024))
        assertEquals("1.5\u00a0MB/s", downloadSpeedText(1536 * 1024))
        assertEquals("1024.0\u00a0MB/s", downloadSpeedText(1024 * 1024 * 1024))
    }

    @Test
    fun `status formats the speed and decimal notation stays stable across device locales`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val speed = downloadSpeedText(1536 * 1024)
            assertEquals("1.5\u00a0MB/s", speed)
            assertEquals("下载中 · 1.5\u00a0MB/s", appText(R.string.text_downloading_with_speed, speed))
        } finally {
            Locale.setDefault(original)
        }
    }
}
