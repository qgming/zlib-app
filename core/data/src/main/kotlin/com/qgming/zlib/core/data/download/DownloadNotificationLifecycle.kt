package com.qgming.zlib.core.data.download

import java.util.UUID

/** Serial-task notification identity. A dismissed activity stays dismissed through automatic retry. */
internal class DownloadNotificationLifecycle {
    var taskId: String? = null
        private set
    var generation: String? = null
        private set
    private var dismissed = false
    private var lastState: String? = null
    private var lastPostNanos: Long? = null

    fun begin(id: String) {
        // A stale delete intent must not match a new run, even after process recreation.
        generation = UUID.randomUUID().toString()
        taskId = id
        dismissed = false
        lastState = null
        lastPostNanos = null
    }

    fun dismiss(id: String?, generation: String?) {
        if (id != null && generation != null && id == taskId && generation == this.generation) dismissed = true
    }

    fun shouldPost(id: String, state: String, nowNanos: Long): Boolean {
        if (id != taskId || dismissed) return false
        val previous = lastPostNanos
        if (state == lastState && previous != null && nowNanos - previous < 1_000_000_000L) return false
        lastState = state
        lastPostNanos = nowNanos
        return true
    }

    fun finish(id: String) {
        if (id == taskId) {
            taskId = null
            generation = null
        }
    }
}

internal fun downloadPercent(written: Long, total: Long?): Int? {
    if (total == null || total <= 0) return null
    // Avoid overflow for large files; byte counts may briefly exceed display-only metadata sizes.
    return (written.coerceIn(0, total).toDouble() / total * 100).toInt().coerceIn(0, 100)
}
