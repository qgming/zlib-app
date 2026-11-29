package com.qgming.zlib.feature.downloads

import android.widget.Toast
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.qgming.zlib.core.designsystem.ZlibToastHost
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ZlibToastTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `download notices use short system toasts and cancel on replacement stop scope change and exit`() {
        val messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle = registry
        }
        var visible by mutableStateOf(true)
        var generation by mutableStateOf(0)
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                if (visible) ZlibToastHost(messages, generation)
            }
        }
        fun emit(message: String): Toast {
            compose.runOnIdle { assertTrue(messages.tryEmit(message)) }
            compose.waitForIdle()
            assertEquals(message, ShadowToast.getTextOfLatestToast())
            return assertNotNull(ShadowToast.getLatestToast())
        }

        val first = emit("EPUB 已加入下载队列")
        assertEquals(Toast.LENGTH_SHORT, first.duration)
        val replacement = emit("这本书已在下载队列中")
        assertTrue(shadowOf(first).isCancelled)
        assertFalse(shadowOf(replacement).isCancelled)

        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.CREATED }
        compose.waitForIdle()
        assertTrue(shadowOf(replacement).isCancelled)
        compose.runOnIdle { messages.tryEmit("Hidden feedback") }
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
        assertEquals(2, ShadowToast.shownToastCount())

        val scoped = emit("已重新加入下载队列")
        compose.runOnIdle { generation++ }
        compose.waitForIdle()
        assertTrue(shadowOf(scoped).isCancelled)
        val last = emit("文件已不存在或无法读取，请重试下载")
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        assertTrue(shadowOf(last).isCancelled)
    }
}
