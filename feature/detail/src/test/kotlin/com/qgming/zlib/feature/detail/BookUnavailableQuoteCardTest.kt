package com.qgming.zlib.feature.detail

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.qgming.zlib.core.designsystem.ZlibBookUnavailableQuoteCard
import com.qgming.zlib.core.designsystem.ZlibTheme
import com.qgming.zlib.core.model.ThemeMode
import java.io.File
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookUnavailableQuoteCardTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `unavailable quote card shows the Chinese quote and attribution`() {
        showCard()
        compose.onNodeWithText("警惕那些阻止你接触信息的人，因为他内心深处想成为你的主人").assertIsDisplayed()
        compose.onNodeWithText("— 普拉文·拉尔").assertIsDisplayed()
        saveScreenshot("unavailable-quote-chinese")
    }

    @Test
    @Config(qualifiers = "en-rUS-w400dp-h800dp")
    fun `unavailable quote card shows the English quote and attribution`() {
        showCard()
        compose.onNodeWithText(
            "Beware of he who would deny you access to information, for in his heart he dreams himself your master",
        ).assertIsDisplayed()
        compose.onNodeWithText("— Pravin Lal").assertIsDisplayed()
        saveScreenshot("unavailable-quote-english")
    }

    private fun showCard() {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ZlibTheme(mode = ThemeMode.LIGHT) {
                    Column(
                        Modifier.width(320.dp)
                            .background(MiuixTheme.colorScheme.background)
                            .padding(12.dp),
                    ) {
                        ZlibBookUnavailableQuoteCard()
                    }
                }
            }
        }
    }

    private fun saveScreenshot(name: String) {
        val file = File("build/reports/detail-ui/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
