package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.database.DownloadEntity
import com.qgming.zlib.core.database.DownloadStates
import com.qgming.zlib.core.model.DownloadItem

private val LIVE_PHASE_STATES = setOf(
    DownloadStates.QUEUED,
    DownloadStates.RESOLVING,
    DownloadStates.DOWNLOADING,
)

/** Presentation only; the worker continues to choose the oldest active task through nextActive. */
internal fun downloadDisplayItems(
    rows: List<DownloadEntity>,
    speed: DownloadSpeed? = null,
    phase: TaskDownloadPhase? = null,
): List<DownloadItem> {
    val (completed, tasks) = rows.partition { it.state == DownloadStates.COMPLETED }
    // Completion writes updatedAt, and completed rows are not touched by pause/resume/open.
    val newestFirst = completed.sortedWith(
        compareByDescending<DownloadEntity> { it.updatedAt }
            .thenByDescending { it.createdAt }
            .thenBy { it.id },
    )
    return (tasks + newestFirst).map { row ->
        row.toItem().copy(
            bytesPerSecond = speed?.takeIf {
                row.state == DownloadStates.DOWNLOADING && row.id == it.taskId
            }?.bytesPerSecond,
            livePhase = phase?.takeIf {
                row.state in LIVE_PHASE_STATES && row.id == it.taskId
            }?.phase,
        )
    }
}
