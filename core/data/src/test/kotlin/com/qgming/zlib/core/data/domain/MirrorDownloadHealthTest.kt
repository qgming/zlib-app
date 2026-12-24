package com.qgming.zlib.core.data.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MirrorDownloadHealthTest {
    @Test
    fun `hosts without download history keep raw probe latency unchanged`() {
        val health = MirrorDownloadHealth { 1_000L }

        assertEquals(120L, health.effectiveLatencyMs("zlib.bz", 120L))
        assertNull(health.effectiveLatencyMs("zlib.bz", null))
        assertFalse(health.isPenalized("zlib.bz"))
    }

    @Test
    fun `fast download throughput boosts effective latency and slow or blocked mirrors are penalized`() {
        var now = 10_000L
        val health = MirrorDownloadHealth { now }

        health.recordSuccess("zlib.bz", bytesPerSecond = 2L * 1024 * 1024)
        health.recordSlowTransfer("bookroom.lifestyle", bytesPerSecond = 8L * 1024)
        health.recordDownloadFailure("z-lib.sk", blocked = true)

        assertTrue(health.effectiveLatencyMs("zlib.bz", 200L)!! < 200L)
        assertTrue(health.isPenalized("bookroom.lifestyle"))
        assertTrue(health.isPenalized("z-lib.sk"))
        assertTrue(health.effectiveLatencyMs("bookroom.lifestyle", 50L)!! > 5_000L)
        assertTrue(health.effectiveLatencyMs("z-lib.sk", 50L)!! > health.effectiveLatencyMs("bookroom.lifestyle", 50L)!!)

        // After the 15-minute cooldown expires, penalties clear automatically.
        now += MirrorDownloadHealth.PENALTY_TTL_MS + 1L
        assertFalse(health.isPenalized("bookroom.lifestyle"))
        assertFalse(health.isPenalized("z-lib.sk"))
    }

    @Test
    fun `successful download clears prior penalty and clear wipes all state on network change`() {
        val health = MirrorDownloadHealth { 1_000L }

        health.recordSlowTransfer("zlib.re", bytesPerSecond = 4L * 1024)
        assertTrue(health.isPenalized("zlib.re"))

        health.recordSuccess("zlib.re", bytesPerSecond = 1024L * 1024)
        assertFalse(health.isPenalized("zlib.re"))
        assertTrue(health.effectiveLatencyMs("zlib.re", 200L)!! < 200L)

        health.clear()
        assertEquals(200L, health.effectiveLatencyMs("zlib.re", 200L))
    }
}
