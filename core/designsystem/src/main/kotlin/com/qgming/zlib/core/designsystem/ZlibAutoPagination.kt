package com.qgming.zlib.core.designsystem

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** An error disables this effect until the user explicitly retries. */
@Composable
fun ZlibAutoPagination(
    state: LazyGridState,
    enabled: Boolean,
    pageKey: Any,
    onLoadMore: () -> Unit,
    threshold: Int = 6,
) {
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(state, enabled, pageKey, threshold) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow {
            val info = state.layoutInfo
            info.visibleItemsInfo.isNotEmpty() &&
                info.visibleItemsInfo.last().index >= info.totalItemsCount - (threshold + 1)
        }.distinctUntilChanged().collect { nearEnd -> if (nearEnd) loadMore() }
    }
}

/** An error disables this effect until the user explicitly retries. */
@Composable
fun ZlibAutoPagination(
    state: LazyListState,
    enabled: Boolean,
    pageKey: Any,
    onLoadMore: () -> Unit,
    itemCount: Int,
    trailingItemCount: Int = 0,
    threshold: Int = 6,
) {
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(state, enabled, pageKey, itemCount, trailingItemCount, threshold) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow {
            val info = state.layoutInfo
            isPaginationReady(
                itemCount = itemCount,
                layoutItemCount = info.totalItemsCount,
                lastVisibleIndex = info.visibleItemsInfo.lastOrNull()?.index ?: -1,
                trailingItemCount = trailingItemCount,
                threshold = threshold,
            )
        }.first { it }
        // One request per enabled page. The next page must be laid out before rearming.
        loadMore()
    }
}

internal fun isPaginationReady(
    itemCount: Int,
    layoutItemCount: Int,
    lastVisibleIndex: Int,
    trailingItemCount: Int = 0,
    threshold: Int = 6,
): Boolean = itemCount > 0 && layoutItemCount == itemCount + trailingItemCount &&
    lastVisibleIndex in 0 until layoutItemCount &&
    lastVisibleIndex >= (itemCount - threshold - 1).coerceAtLeast(0)
