package com.qgming.zlib.core.data.library

import com.qgming.zlib.core.common.AppResult
import com.qgming.zlib.core.model.Book
import com.qgming.zlib.core.model.BookPage
import com.qgming.zlib.core.network.EapiClient

class LibraryRepository private constructor(
    private val api: EapiClient,
    private val cachedCoverLookup: suspend (id: String, hash: String) -> String?,
) {
    constructor(api: EapiClient) : this(api, cachedCoverLookup = { _, _ -> null })

    suspend fun saved(page: Int): AppResult<BookPage> = api.savedBooks(page)

    suspend fun history(page: Int): AppResult<BookPage> = api.downloadHistory(page)

    suspend fun deleteHistory(id: String): AppResult<Unit> = api.deleteDownloadHistory(id)

    suspend fun cachedCover(book: Book): String? = cachedCoverLookup(book.id, book.hash)

    suspend fun detail(book: Book): AppResult<Book> = api.bookDetail(book.id, book.hash)

    companion object {
        fun withCoverCache(
            api: EapiClient,
            cachedCoverLookup: suspend (id: String, hash: String) -> String?,
        ): LibraryRepository = LibraryRepository(api, cachedCoverLookup)
    }
}
