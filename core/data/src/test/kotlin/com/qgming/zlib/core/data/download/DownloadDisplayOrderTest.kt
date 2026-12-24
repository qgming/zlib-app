package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.database.DownloadEntity
import com.qgming.zlib.core.database.DownloadStates
import com.qgming.zlib.core.model.DownloadPhase
import com.qgming.zlib.core.model.DownloadState
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadDisplayOrderTest {
    @Test
    fun `older task completed after resume comes before newer tasks`() {
        val rows = listOf(row("old", 1, 30), row("new", 2, 20), row("newest", 3, 25))
        assertEquals(listOf("old", "newest", "new"), downloadDisplayItems(rows).map { it.id })
        assertEquals(listOf("old", "new", "newest"), rows.map { it.id })
    }

    @Test
    fun `progress and failures preserve unfinished queue order`() {
        val rows = listOf(
            row("paused", 1, 70, DownloadStates.PAUSED),
            row("done", 2, 20),
            row("active", 3, 90, DownloadStates.DOWNLOADING),
            row("failed", 4, 80, DownloadStates.FAILED),
            row("queued", 5, 5, DownloadStates.QUEUED),
            row("completed", 6, 100),
        )
        val result = downloadDisplayItems(rows)
        assertEquals(listOf("paused", "active", "failed", "queued"), result.filter { it.state != DownloadState.COMPLETED }.map { it.id })
        assertEquals(listOf("completed", "done"), result.filter { it.state == DownloadState.COMPLETED }.map { it.id })
    }

    @Test
    fun `equal completion times are stable across database emissions`() {
        val rows = listOf(row("c", 1, 50), row("b", 2, 50), row("a", 2, 50))
        assertEquals(listOf("a", "b", "c"), downloadDisplayItems(rows).map { it.id })
        assertEquals(downloadDisplayItems(rows), downloadDisplayItems(rows.reversed()))
        assertEquals(emptyList(), downloadDisplayItems(emptyList()))
    }

    @Test
    fun `live speed belongs only to the active matching task and is never recovered from Room`() {
        val current = row("active", 1, 10, DownloadStates.DOWNLOADING).copy(totalBytes = null)
        val another = row("another", 2, 20, DownloadStates.DOWNLOADING)
        val speed = DownloadSpeed("active", 1_536)
        val items = downloadDisplayItems(listOf(current, another), speed)
        assertEquals(1_536L, items[0].bytesPerSecond)
        assertEquals(null, items[0].progress)
        assertEquals(null, items[1].bytesPerSecond)
        assertEquals(null, downloadDisplayItems(listOf(current)).single().bytesPerSecond)
        DownloadState.entries.filter { it != DownloadState.DOWNLOADING }.forEach { state ->
            assertEquals(null, downloadDisplayItems(listOf(current.copy(state = state.name)), speed).single().bytesPerSecond)
        }
    }

    @Test
    fun `live phase belongs only to the active matching task and clears on terminal or paused states`() {
        val active = row("active", 1, 10, DownloadStates.RESOLVING)
        val other = row("other", 2, 20, DownloadStates.RESOLVING)
        val switching = TaskDownloadPhase("active", DownloadPhase.SwitchingSlowMirror("zlib.bz"))
        val items = downloadDisplayItems(listOf(active, other), speed = null, phase = switching)
        assertEquals(DownloadPhase.SwitchingSlowMirror("zlib.bz"), items[0].livePhase)
        assertEquals(null, items[1].livePhase)
        listOf(DownloadStates.PAUSED, DownloadStates.FAILED, DownloadStates.CANCELLED, DownloadStates.COMPLETED).forEach { state ->
            assertEquals(null, downloadDisplayItems(listOf(active.copy(state = state)), phase = switching).single().livePhase)
        }
    }

    private fun row(id: String, created: Long, updated: Long, state: String = DownloadStates.COMPLETED) = DownloadEntity(
        id = id, bookId = id, hash = "hash", title = id, authors = "", extension = "epub", coverUrl = "",
        fileName = "$id.epub", state = state, bytesWritten = 10, totalBytes = 10, error = null,
        createdAt = created, updatedAt = updated,
    )
}
