package com.qgming.zlib.core.data.download

import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class DownloadSpeed(val taskId: String, val bytesPerSecond: Long)

/** Only the serial worker's current network copy is measured; rates never survive the transfer. */
@Singleton
class DownloadSpeeds @Inject constructor() {
    private val mutableSpeed = MutableStateFlow<DownloadSpeed?>(null)
    internal val speed = mutableSpeed.asStateFlow()

    internal suspend fun <T> measure(
        taskId: String,
        clockNanos: () -> Long = System::nanoTime,
        transfer: suspend (onBytesWritten: (Long) -> Unit) -> T,
    ): T = coroutineScope {
        // The callback receives bytes copied by this attempt, never the resumed file's base offset.
        val written = AtomicLong(0)
        var previousBytes = 0L
        var previousTime = clockNanos()
        mutableSpeed.value = DownloadSpeed(taskId, 0)
        val sampler = launch {
            while (isActive) {
                delay(1_000)
                val currentBytes = written.get()
                val currentTime = clockNanos()
                val elapsed = currentTime - previousTime
                if (elapsed > 0) {
                    val delta = (currentBytes - previousBytes).coerceAtLeast(0)
                    val rate = (delta / (elapsed / 1_000_000_000.0)).toLong()
                    mutableSpeed.value = DownloadSpeed(taskId, rate)
                    previousBytes = currentBytes
                    previousTime = currentTime
                }
            }
        }
        try {
            transfer(written::set)
        } finally {
            // Join before clearing so an in-flight sample cannot resurrect a completed rate.
            withContext(NonCancellable) {
                sampler.cancelAndJoin()
                mutableSpeed.value = null
            }
        }
    }
}
