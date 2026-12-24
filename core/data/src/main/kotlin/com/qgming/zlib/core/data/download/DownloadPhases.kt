package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.model.DownloadPhase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class TaskDownloadPhase(val taskId: String, val phase: DownloadPhase)

/**
 * In-memory transient execution phase for the serial download worker's current task.
 * Mirrors [DownloadSpeeds]: never persisted to Room, always cleared once transfer starts or finishes.
 */
@Singleton
class DownloadPhases @Inject constructor() {
    private val mutablePhase = MutableStateFlow<TaskDownloadPhase?>(null)
    internal val phase = mutablePhase.asStateFlow()

    internal fun set(taskId: String, phase: DownloadPhase) {
        mutablePhase.value = TaskDownloadPhase(taskId, phase)
    }

    internal fun clear(taskId: String) {
        if (mutablePhase.value?.taskId == taskId) {
            mutablePhase.value = null
        }
    }

    internal fun clearAll() {
        mutablePhase.value = null
    }
}
