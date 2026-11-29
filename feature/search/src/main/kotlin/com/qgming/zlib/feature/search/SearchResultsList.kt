package com.qgming.zlib.feature.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qgming.zlib.core.common.R as TextR
import com.qgming.zlib.core.designsystem.ZlibAutoPagination
import com.qgming.zlib.core.designsystem.ZlibBookListItem
import com.qgming.zlib.core.designsystem.ZlibBookOpenRequest
import com.qgming.zlib.core.designsystem.ZlibCardList
import com.qgming.zlib.core.designsystem.ZlibLoading
import com.qgming.zlib.core.designsystem.ZlibRecentSearches
import com.qgming.zlib.core.designsystem.ZlibStateCard
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SearchResultsList(
    state: SearchUiState,
    listState: LazyListState,
    padding: PaddingValues,
    recentQueries: List<String>,
    onOpenBook: (ZlibBookOpenRequest) -> Unit,
    onSearch: () -> Unit,
    onLoadMore: () -> Unit,
    onSearchRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
) {
    ZlibAutoPagination(
        state = listState,
        enabled = state.hasMore && !state.loading && !state.loadingMore && state.error == null && state.appendError == null,
        pageKey = state.page,
        onLoadMore = onLoadMore,
        itemCount = state.books.size,
        trailingItemCount = 1,
    )
    ZlibCardList(padding = padding, state = listState) {
        when {
            !state.searched && !state.loading -> item("search-recents", contentType = "recents") {
                ZlibRecentSearches(recentQueries, onSearchRecent, onRemoveRecent, onClearRecent)
            }
            state.loading -> item("search-loading", contentType = "loading") { ZlibLoading() }
            state.error != null -> item("search-error", contentType = "error") {
                ZlibStateCard(
                    title = stringResource(TextR.string.text_cannot_search),
                    message = state.error,
                    onAction = if (state.searched) onSearch else null,
                )
            }
            state.searched && state.books.isEmpty() -> item("search-empty", contentType = "empty") {
                ZlibStateCard(
                    title = stringResource(TextR.string.text_no_books_found),
                    message = stringResource(TextR.string.text_try_other_keywords_or_fewer_filters),
                )
            }
            else -> {
                itemsIndexed(state.books, key = { _, book -> "result-${book.ref}" }, contentType = { _, _ -> "book" }) { index, book ->
                    ZlibBookListItem(book = book, onClick = onOpenBook, ordinal = index + 1)
                }
                if (state.books.isNotEmpty()) {
                    // A shared footer key would move a footer-anchored viewport past the appended page.
                    item("search-footer-${state.books.size}", contentType = "footer") {
                        Box(Modifier.fillMaxWidth().heightIn(min = 88.dp), contentAlignment = Alignment.Center) {
                            when {
                                state.loadingMore -> ZlibLoading()
                                state.appendError != null -> ZlibStateCard(
                                    title = stringResource(TextR.string.text_cannot_load_more_books),
                                    message = state.appendError,
                                    onAction = onLoadMore,
                                )
                                !state.hasMore -> Text(
                                    stringResource(TextR.string.text_all_results_shown),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
