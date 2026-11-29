package com.qgming.zlib.core.designsystem

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaginationTest {
    @Test
    fun `new page cannot use the previous end-of-list layout`() {
        assertTrue(isPaginationReady(50, 51, 48, trailingItemCount = 1))
        assertFalse(isPaginationReady(100, 51, 48, trailingItemCount = 1))
        assertFalse(isPaginationReady(100, 101, 48, trailingItemCount = 1))
        assertTrue(isPaginationReady(100, 101, 93, trailingItemCount = 1))
    }

    @Test
    fun `first search waits for results instead of the old loading layout`() {
        assertFalse(isPaginationReady(50, 1, 0, trailingItemCount = 1))
        assertFalse(isPaginationReady(0, 1, 0, trailingItemCount = 1))
        assertFalse(isPaginationReady(50, 51, -1, trailingItemCount = 1))
        assertFalse(isPaginationReady(50, 51, 51, trailingItemCount = 1))
    }

    @Test
    fun `footer does not delay prefetch and partially duplicate pages require a new layout`() {
        assertTrue(isPaginationReady(50, 51, 43, trailingItemCount = 1))
        assertFalse(isPaginationReady(51, 51, 49, trailingItemCount = 1))
        assertTrue(isPaginationReady(51, 52, 49, trailingItemCount = 1))
        assertTrue(isPaginationReady(3, 4, 2, trailingItemCount = 1))
    }
}
