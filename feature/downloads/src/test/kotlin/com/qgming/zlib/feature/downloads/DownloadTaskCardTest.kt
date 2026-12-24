package com.qgming.zlib.feature.downloads

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.qgming.zlib.core.designsystem.ZlibDownloadAction
import com.qgming.zlib.core.designsystem.ZlibTheme
import com.qgming.zlib.core.model.DownloadItem
import com.qgming.zlib.core.model.DownloadPhase
import com.qgming.zlib.core.model.DownloadState
import com.qgming.zlib.core.model.ThemeMode
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DownloadTaskCardTest {
    @get:Rule val compose = createComposeRule()
    private var item by mutableStateOf(
        DownloadItem(
            id = "1:hash", bookId = "1", hash = "hash", fileName = "示例图书.epub", title = "示例图书",
            state = DownloadState.DOWNLOADING, bytesWritten = 2 * 1024 * 1024, totalBytes = 10 * 1024 * 1024,
            bytesPerSecond = 256 * 1024,
        ),
    )
    private val actions = mutableListOf<ZlibDownloadAction>()

    @Test
    fun `speed changes units without clipping large text or disturbing task actions`() {
        showCard(dark = false, fontScale = 1.5f)
        assertCompleteStatus("下载中 · 256.0 KB/s")
        compose.runOnIdle { item = item.copy(bytesPerSecond = 1536 * 1024) }
        assertCompleteStatus("下载中 · 1.5 MB/s")
        saveScreenshot("download-speed-light-large")
        compose.onNodeWithContentDescription("暂停下载").assertIsDisplayed().performClick()
        assertEquals(listOf(ZlibDownloadAction.Pause), actions)
        compose.runOnIdle { item = item.copy(state = DownloadState.PAUSED) }
        compose.onNodeWithText("下载中 · 1.5\u00a0MB/s").assertDoesNotExist()
        compose.onNodeWithText("已暂停").assertIsDisplayed()
    }

    @Test
    fun `unknown total still shows speed and no incoming bytes show zero`() {
        item = item.copy(totalBytes = null)
        showCard(dark = true, fontScale = 1.5f)
        assertCompleteStatus("下载中 · 256.0 KB/s")
        saveScreenshot("download-speed-unknown-dark-large")
        compose.runOnIdle { item = item.copy(bytesPerSecond = 0) }
        assertCompleteStatus("下载中 · 0.0 KB/s")
        compose.runOnIdle { item = item.copy(state = DownloadState.COMPLETED) }
        compose.onNodeWithText("下载中 · 0.0\u00a0KB/s").assertDoesNotExist()
        compose.onNodeWithText("已完成").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w400dp-h800dp")
    fun `English active status keeps both speed units readable`() {
        showCard(dark = false, fontScale = 1f)
        assertCompleteStatus("Downloading · 256.0 KB/s")
        compose.runOnIdle { item = item.copy(bytesPerSecond = 1536 * 1024) }
        assertCompleteStatus("Downloading · 1.5 MB/s")
        saveScreenshot("download-speed-english")
    }

    @Test
    fun `quota failure allows retry while unavailable failure stays non retryable`() {
        item = item.copy(state = DownloadState.FAILED, error = "quota")
        assertTrue(item.isRestartable())
        showCard(dark = false, fontScale = 1f)
        compose.onNodeWithContentDescription("重试下载").assertIsDisplayed().performClick()
        assertEquals(listOf(ZlibDownloadAction.Retry), actions)

        compose.runOnIdle { item = item.copy(state = DownloadState.FAILED, error = "unavailable") }
        assertFalse(item.isRestartable())
        compose.onNodeWithText("失败 · 版权受限，暂不可下载").assertIsDisplayed()
        compose.onNodeWithContentDescription("重试下载").assertDoesNotExist()
    }

    @Test
    fun `download tasks header shows download all only when restartable tasks exist`() {
        var showAll by mutableStateOf(false)
        var clicked = 0
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ZlibTheme(mode = ThemeMode.LIGHT) {
                    Column(Modifier.width(320.dp).background(MiuixTheme.colorScheme.background).padding(12.dp)) {
                        DownloadTasksHeader(showDownloadAll = showAll, onDownloadAll = { clicked++ })
                    }
                }
            }
        }
        compose.onNodeWithText("全部下载").assertDoesNotExist()
        compose.runOnIdle { showAll = true }
        compose.onNodeWithText("全部下载").assertIsDisplayed().performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun `mirror switching and re-resolving phases render explicit status banners without overflow`() {
        item = item.copy(
            state = DownloadState.RESOLVING,
            livePhase = DownloadPhase.SwitchingSlowMirror("zlib.bz"),
        )
        showCard(dark = false, fontScale = 1.5f)
        assertCompleteStatus("当前线路下载较慢，正在切换更快的镜像…")
        saveScreenshot("download-phase-switching-zh")

        compose.runOnIdle {
            item = item.copy(livePhase = DownloadPhase.ResolvingAfterSwitch("zlib.re", slowFallback = true))
        }
        assertCompleteStatus("已切换至 zlib.re，正在重新解析下载地址…")
        saveScreenshot("download-phase-reresolving-zh")

        compose.runOnIdle {
            item = item.copy(
                state = DownloadState.QUEUED,
                livePhase = DownloadPhase.Retrying(attempt = 1, maxAttempts = 3, delaySeconds = 2),
            )
        }
        assertCompleteStatus("网络波动，2 秒后自动重试（1/3）…")
    }

    @Test
    @Config(qualifiers = "en-rUS-w400dp-h800dp")
    fun `English mirror switching and re-resolving phases stay readable`() {
        item = item.copy(
            state = DownloadState.RESOLVING,
            livePhase = DownloadPhase.SwitchingSlowMirror("zlib.bz"),
        )
        showCard(dark = true, fontScale = 1f)
        assertCompleteStatus("Slow download, switching to a faster mirror…")
        compose.runOnIdle {
            item = item.copy(livePhase = DownloadPhase.ResolvingAfterSwitch("zlib.re", slowFallback = true))
        }
        assertCompleteStatus("Switched to zlib.re, resolving download link…")
    }

    private fun showCard(dark: Boolean, fontScale: Float) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalInspectionMode provides true, LocalDensity provides Density(density, fontScale)) {
                ZlibTheme(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                    Column(Modifier.width(320.dp).background(MiuixTheme.colorScheme.background).padding(12.dp)) {
                        DownloadTaskCard(item, onOpenCompleted = {}, onAction = actions::add, onShowFailure = {})
                    }
                }
            }
        }
    }

    private fun assertCompleteStatus(text: String) {
        val status = text.replace(" KB/s", "\u00a0KB/s").replace(" MB/s", "\u00a0MB/s")
        val node = compose.onNodeWithText(status, useUnmergedTree = true).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.size)
        val layout = layouts.single()
        if (layout.hasVisualOverflow) saveScreenshot("download-speed-overflow-${text.first()}")
        assertFalse(
            layout.hasVisualOverflow,
            "text=$text width=${layout.didOverflowWidth} height=${layout.didOverflowHeight} " +
                "size=${layout.size} lines=${layout.lineCount} constraints=${layout.layoutInput.constraints} " +
                "maxLines=${layout.layoutInput.maxLines} softWrap=${layout.layoutInput.softWrap}",
        )
    }

    private fun saveScreenshot(name: String) {
        val file = File("build/reports/download-ui/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
