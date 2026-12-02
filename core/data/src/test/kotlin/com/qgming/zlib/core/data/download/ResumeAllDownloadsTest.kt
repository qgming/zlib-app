package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.common.AppError
import com.qgming.zlib.core.common.AppResult
import com.qgming.zlib.core.database.DownloadEntity
import com.qgming.zlib.core.database.DownloadStates
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest

class ResumeAllDownloadsTest {
    @Test
    fun `missing download folder fails without touching tasks or starting the service`() = runTest {
        val fixture = Fixture(tree = null, initial = listOf(task("1:a", DownloadStates.PAUSED, DownloadCodes.QUOTA)))
        val result = fixture.run()
        assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
        assertEquals(0, fixture.serviceStarts)
        assertEquals(DownloadStates.PAUSED, fixture.rows["1:a"]?.state)
    }

    @Test
    fun `requeues paused quota failed range invalid and cancelled tasks while skipping unavailable and completed`() = runTest {
        val fixture = Fixture(
            initial = listOf(
                task("1:a", DownloadStates.FAILED, DownloadCodes.QUOTA, bytesWritten = 0, createdAt = 1L),
                task("2:b", DownloadStates.PAUSED, DownloadCodes.QUOTA, bytesWritten = 512, createdAt = 2L),
                task("3:c", DownloadStates.FAILED, DownloadCodes.RANGE, bytesWritten = 256, createdAt = 3L),
                task("4:d", DownloadStates.FAILED, DownloadCodes.INVALID, bytesWritten = 128, createdAt = 4L),
                task("5:e", DownloadStates.CANCELLED, null, bytesWritten = 64, createdAt = 5L),
                task("6:f", DownloadStates.FAILED, DownloadCodes.UNAVAILABLE, bytesWritten = 0, createdAt = 6L),
                task("7:g", DownloadStates.QUEUED, null, bytesWritten = 0, createdAt = 7L),
                task("8:h", DownloadStates.COMPLETED, null, bytesWritten = 1024, createdAt = 8L),
            ),
        )
        val result = assertIs<AppResult.Success<Int>>(fixture.run())
        assertEquals(5, result.value)
        assertEquals(1, fixture.serviceStarts)
        assertEquals(listOf("3:c", "4:d"), fixture.clearedParts)
        assertEquals(listOf("3:c", "4:d"), fixture.resetProgressIds)
        assertEquals(listOf("1:a", "2:b", "3:c", "4:d", "5:e"), fixture.queuedIds)
        assertEquals(DownloadStates.QUEUED, fixture.rows["1:a"]?.state)
        assertEquals(null, fixture.rows["1:a"]?.error)
        assertEquals(512L, fixture.rows["2:b"]?.bytesWritten)
        assertEquals(0L, fixture.rows["3:c"]?.bytesWritten)
        assertEquals(0L, fixture.rows["4:d"]?.bytesWritten)
        assertEquals(DownloadStates.FAILED, fixture.rows["6:f"]?.state)
        assertEquals(DownloadCodes.UNAVAILABLE, fixture.rows["6:f"]?.error)
        assertEquals(DownloadStates.COMPLETED, fixture.rows["8:h"]?.state)
    }

    @Test
    fun `no restartable tasks only starts the service when an active task already exists`() = runTest {
        val idle = Fixture(initial = listOf(task("1:a", DownloadStates.COMPLETED, null)))
        assertEquals(0, assertIs<AppResult.Success<Int>>(idle.run()).value)
        assertEquals(0, idle.serviceStarts)

        val active = Fixture(initial = listOf(task("1:a", DownloadStates.QUEUED, null)))
        assertEquals(0, assertIs<AppResult.Success<Int>>(active.run()).value)
        assertEquals(1, active.serviceStarts)
    }

    @Test
    fun `service launch failure propagates after re-queueing`() = runTest {
        val failure = AppResult.Failure(AppError.Parse("foreground unavailable"))
        val fixture = Fixture(
            initial = listOf(task("1:a", DownloadStates.PAUSED, DownloadCodes.QUOTA)),
            startResult = failure,
        )
        assertEquals(failure, fixture.run())
        assertEquals(1, fixture.serviceStarts)
    }

    private fun task(
        id: String,
        state: String,
        error: String?,
        bytesWritten: Long = 0L,
        createdAt: Long = 1L,
    ) = DownloadEntity(
        id = id,
        bookId = id.substringBefore(':'),
        hash = id.substringAfter(':'),
        title = id,
        authors = "",
        extension = "epub",
        coverUrl = "",
        fileName = "$id.epub",
        state = state,
        bytesWritten = bytesWritten,
        totalBytes = 1024L,
        error = error,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private class Fixture(
        private val tree: String? = "content://documents/tree/downloads",
        initial: List<DownloadEntity>,
        private val startResult: AppResult<Unit> = AppResult.Success(Unit),
    ) {
        val rows = linkedMapOf<String, DownloadEntity>().apply { initial.forEach { put(it.id, it) } }
        val clearedParts = mutableListOf<String>()
        val resetProgressIds = mutableListOf<String>()
        val queuedIds = mutableListOf<String>()
        var serviceStarts = 0

        suspend fun run(): AppResult<Int> = resumeAllDownloads(
            currentTree = { tree },
            allRestartable = {
                rows.values
                    .filter { it.state in setOf(DownloadStates.PAUSED, DownloadStates.FAILED, DownloadStates.CANCELLED) }
                    .filter { it.error != DownloadCodes.UNAVAILABLE }
                    .sortedBy { it.createdAt }
            },
            hasActive = { rows.values.any { it.state in DownloadStates.active } },
            clearContinuationAndPart = { _, id -> clearedParts += id },
            runTransaction = { block -> block() },
            lookup = { id -> rows[id] },
            resetProgress = { id ->
                resetProgressIds += id
                rows[id]?.let { rows[id] = it.copy(bytesWritten = 0L) }
            },
            markQueued = { id, now ->
                queuedIds += id
                rows[id]?.let { rows[id] = it.copy(state = DownloadStates.QUEUED, error = null, updatedAt = now) }
            },
            startService = {
                serviceStarts++
                startResult
            },
            clock = { 999L },
        )
    }
}
