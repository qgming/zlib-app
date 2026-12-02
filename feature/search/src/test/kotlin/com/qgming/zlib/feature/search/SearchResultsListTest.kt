package com.qgming.zlib.feature.search

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.qgming.zlib.core.designsystem.ZlibTheme
import com.qgming.zlib.core.model.Book
import com.qgming.zlib.core.model.ThemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchResultsListTest {
    @get:Rule val compose = createComposeRule()
    private var state by mutableStateOf(page(50, 1))
    private lateinit var scroll: LazyListState
    private var requests = 0

    @Test
    fun `slow append and retry keep the visible book and offset across two page boundaries`() {
        showList()
        seek(45, 17)
        compose.runOnIdle {
            assertEquals(1, requests)
            assertTrue(state.loadingMore)
        }
        val before = position()
        compose.runOnIdle { state = page(100, 2) }
        compose.runOnIdle {
            assertEquals(before, position())
            assertEquals(1, requests, "A stale layout must not request page three")
        }
        seek(95, 23)
        compose.runOnIdle { assertEquals(2, requests) }
        val beforeFailure = position()
        compose.runOnIdle { state = state.copy(loadingMore = false, appendError = "Temporary failure") }
        compose.runOnIdle {
            assertEquals(beforeFailure, position())
            assertEquals(2, requests)
        }
        compose.runOnIdle { state = state.copy(loadingMore = true, appendError = null) }
        compose.runOnIdle { state = page(150, 3) }
        compose.runOnIdle {
            assertEquals(beforeFailure, position())
            assertEquals(2, requests)
        }
        seek(100, 0)
        compose.onNodeWithContentDescription("搜索结果第 101 项", useUnmergedTree = true).assertIsDisplayed()
        saveScreenshot("numbered-search-101")
    }

    @Test
    fun `footer at top of a short viewport does not follow its key to the next page end`() {
        showList(height = 64)
        seek(50, 0)
        compose.runOnIdle {
            assertEquals(50, scroll.firstVisibleItemIndex)
            assertEquals("search-footer-50", position().first)
        }
        compose.runOnIdle { state = page(100, 2) }
        compose.runOnIdle {
            assertEquals("result-51:hash", position().first)
            assertEquals(50, scroll.firstVisibleItemIndex)
            assertEquals(1, requests)
        }
    }

    @Test
    fun `numbered cards render at narrow width with large text in both themes`() {
        var dark by mutableStateOf(false)
        state = page(150, 3).copy(totalPages = 3)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalInspectionMode provides true, LocalDensity provides Density(density, 1.5f)) {
                ZlibTheme(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                    scroll = rememberLazyListState()
                    TestList(320, 740)
                }
            }
        }
        compose.waitForIdle()
        saveScreenshot("numbered-search-light")
        val firstBounds = numberBounds(1)
        assertTrue(firstBounds.width > 0f && firstBounds.left > 76f)
        seek(9, 0)
        val tenthBounds = numberBounds(10)
        assertEquals(firstBounds.right, tenthBounds.right, absoluteTolerance = 1f)
        seek(100, 0)
        val hundredFirstBounds = numberBounds(101)
        assertEquals(firstBounds.right, hundredFirstBounds.right, absoluteTolerance = 1f)
        saveScreenshot("numbered-search-light-large-101")
        compose.runOnIdle {
            assertEquals(151, scroll.layoutInfo.totalItemsCount)
            assertTrue(scroll.layoutInfo.visibleItemsInfo.all { it.size > 0 })
            dark = true
        }
        compose.waitForIdle()
        assertEquals(firstBounds.right, numberBounds(101).right, absoluteTolerance = 1f)
        saveScreenshot("numbered-search-dark-large-101")
        seek(0, 0)
        assertEquals(firstBounds.right, numberBounds(1).right, absoluteTolerance = 1f)
        saveScreenshot("numbered-search-dark")
    }

    @Test
    fun `unavailable books show the copyright restricted chip in search results`() {
        state = SearchUiState(
            searched = true,
            page = 1,
            totalPages = 1,
            books = listOf(
                Book(
                    id = "25614638",
                    hash = "b55cb3",
                    title = "北京的人力车夫:1920年代的市民与政治",
                    authors = "史明正",
                    publisher = "江苏人民出版社",
                    year = "2021",
                    language = "chinese",
                    extension = "epub",
                    sizeBytes = 1_471_204,
                    downloadable = false,
                ),
            ),
        )
        showList()
        compose.onNodeWithContentDescription("版权受限，暂不可下载", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("搜索结果第 1 项", useUnmergedTree = true).assertIsDisplayed()
        saveScreenshot("unavailable-search-light")
    }

    private fun numberBounds(ordinal: Int) = compose
        .onNodeWithContentDescription("搜索结果第 $ordinal 项", useUnmergedTree = true)
        .assertIsDisplayed()
        .fetchSemanticsNode().boundsInRoot

    private fun showList(height: Int = 600) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ZlibTheme(mode = ThemeMode.LIGHT) {
                    scroll = rememberLazyListState()
                    TestList(360, height)
                }
            }
        }
        compose.waitForIdle()
    }

    @androidx.compose.runtime.Composable
    private fun TestList(width: Int, height: Int) {
        Box(Modifier.width(width.dp).height(height.dp).background(MiuixTheme.colorScheme.background)) {
            SearchResultsList(
                state, scroll, PaddingValues(12.dp), emptyList(), {}, {},
                onLoadMore = { requests++; state = state.copy(loadingMore = true) },
                onSearchRecent = {}, onRemoveRecent = {}, onClearRecent = {},
            )
        }
    }

    private fun seek(index: Int, offset: Int) {
        compose.runOnIdle { runBlocking { scroll.scrollToItem(index, offset) } }
        compose.waitForIdle()
    }

    private fun position(): Pair<Any?, Int> =
        scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == scroll.firstVisibleItemIndex }?.key to
            scroll.firstVisibleItemScrollOffset

    private fun saveScreenshot(name: String) {
        val target = File("build/reports/search-ui/$name.png").apply { parentFile?.mkdirs() }
        target.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun page(count: Int, page: Int) = SearchUiState(
        searched = true, page = page, totalPages = 4,
        books = (1..count).map { index ->
            Book(
                id = index.toString(), hash = "hash", title = "同名图书：搜索结果 $index", authors = "作者姓名",
                publisher = "示例出版社", year = "2025", language = "chinese", extension = "epub",
                sizeBytes = 1_048_576, interestScore = 4.5, qualityScore = 4.2,
            )
        },
    )
}
