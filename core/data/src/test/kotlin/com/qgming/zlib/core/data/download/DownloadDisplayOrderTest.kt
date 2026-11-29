package com.qgming.zlib.core.data.download

import com.qgming.zlib.core.database.DownloadEntity
import com.qgming.zlib.core.database.DownloadStates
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

    private fun row(id: String, created: Long, updated: Long, state: String = DownloadStates.COMPLETED) = DownloadEntity(
        id = id, bookId = id, hash = "hash", title = id, authors = "", extension = "epub", coverUrl = "",
        fileName = "$id.epub", state = state, bytesWritten = 10, totalBytes = 10, error = null,
        createdAt = created, updatedAt = updated,
    )
}
