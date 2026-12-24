package com.qgming.zlib.core.model

/** Search filters accepted by `/eapi/book/search`. Page is supplied separately. */
data class SearchQuery(
    val message: String,
    val languages: List<String> = emptyList(),
    val extensions: List<String> = emptyList(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val exact: Boolean = false,
    val order: String? = null,
) {
    val canSearch: Boolean get() = message.isNotBlank()
}

enum class DownloadState {
    QUEUED,
    RESOLVING,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    PAUSED,
    CANCELLED,
}

/**
 * Transient in-memory status phase for the active download task.
 * Never persisted to Room; cleared automatically once normal transfer begins or the task stops.
 */
sealed interface DownloadPhase {
    /** Resolving download URL on the active mirror (bare host only, never URL/tokens). */
    data class Resolving(val host: String? = null) : DownloadPhase

    /** Current transfer was persistently slow; probing for a faster healthy mirror. */
    data class SwitchingSlowMirror(val fromHost: String? = null) : DownloadPhase

    /** Current mirror failed or was blocked; probing for another healthy mirror. */
    data class SwitchingUnavailableMirror(val fromHost: String? = null) : DownloadPhase

    /** Switched to a new mirror and re-resolving the download URL on it. */
    data class ResolvingAfterSwitch(val host: String, val slowFallback: Boolean = false) : DownloadPhase

    /** Waiting before automatically retrying after a transient network/server error. */
    data class Retrying(val attempt: Int, val maxAttempts: Int, val delaySeconds: Int) : DownloadPhase

    /** Daily quota exhausted; switching to another account with remaining quota. */
    data object SwitchingAccount : DownloadPhase

    /** Re-verifying the active session once before failing. */
    data object VerifyingSession : DownloadPhase
}

data class DownloadItem(
    val id: String,
    val bookId: String,
    val hash: String,
    val fileName: String,
    val state: DownloadState,
    val bytesWritten: Long,
    val totalBytes: Long?,
    val error: String? = null,
    val title: String = "",
    val authors: String = "",
    val coverUrl: String = "",
    val extension: String = "",
    /** Current transfer only; null outside an active network copy and never persisted. */
    val bytesPerSecond: Long? = null,
    /** Active worker phase hint only; null outside active resolution/failover/retry and never persisted. */
    val livePhase: DownloadPhase? = null,
) {
    val progress: Float?
        get() {
            val total = totalBytes ?: return null
            if (total <= 0) return null
            return (bytesWritten.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
}
