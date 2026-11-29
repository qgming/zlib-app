package com.qgming.zlib.core.common

import java.util.Locale

/** Uses the same binary size convention as download progress, with exactly the two UI units. */
fun downloadSpeedText(bytesPerSecond: Long): String {
    val rate = bytesPerSecond.coerceAtLeast(0)
    return if (rate >= 1024L * 1024L) {
        String.format(Locale.ROOT, "%.1f\u00a0MB/s", rate / (1024.0 * 1024.0))
    } else {
        String.format(Locale.ROOT, "%.1f\u00a0KB/s", rate / 1024.0)
    }
}
