package com.qgming.zlib.feature.detail

import com.qgming.zlib.core.common.AppDispatchers
import com.qgming.zlib.core.common.AppError
import com.qgming.zlib.core.common.AppResult
import com.qgming.zlib.core.data.library.BookRepository
import com.qgming.zlib.core.data.download.ExistingDownload
import com.qgming.zlib.core.data.session.SessionManager
import com.qgming.zlib.core.data.session.SessionStore
import com.qgming.zlib.core.model.Book
import com.qgming.zlib.core.model.Session
import com.qgming.zlib.core.network.EapiClient
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

@OptIn(ExperimentalCoroutinesApi::class)
class DetailViewModelTest {
    @Test
    fun `queue feedback is a single visible event and is not replayed on return`() = runTest {
        withDetail { server, _, queued, viewModel ->
            loadDetail(server, viewModel)
            viewModel.show()
            val messages = mutableListOf<String>()
            val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { messages += it } }
            viewModel.downloadCurrent()
            viewModel.downloadCurrent()
            advanceUntilIdle()
            assertEquals(listOf("EPUB 已加入下载队列"), messages)
            assertEquals(1, queued.size)
            collector.cancel()
            viewModel.hide()
            viewModel.show()
            val replay = mutableListOf<String>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { replay += it } }
            runCurrent()
            assertTrue(replay.isEmpty())
        }
    }

    @Test
    fun `leaving while enqueue completes suppresses stale feedback even after returning`() = runTest {
        val pending = CompletableDeferred<AppResult<Unit>>()
        withDetail(enqueueResult = { pending.await() }) { server, _, queued, viewModel ->
            loadDetail(server, viewModel)
            viewModel.show()
            val messages = mutableListOf<String>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { messages += it } }
            viewModel.downloadCurrent()
            runCurrent()
            viewModel.hide()
            viewModel.show()
            pending.complete(AppResult.Success(Unit))
            advanceUntilIdle()
            assertEquals(1, queued.size)
            assertFalse(viewModel.state.value.enqueuing)
            assertTrue(messages.isEmpty())
        }
    }

    @Test
    fun `duplicate failure format download and explicit redownload use the same one shot feedback`() = runTest {
        var result: AppResult<Unit> = AppResult.Failure(AppError.Parse("这本书已在下载队列中"))
        var exists = false
        withDetail(
            findExisting = { if (exists) ExistingDownload(it, "content://test/book") else null },
            enqueueResult = { result },
        ) { server, _, _, viewModel ->
            loadDetail(server, viewModel)
            viewModel.show()
            val messages = mutableListOf<String>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { messages += it } }
            viewModel.downloadCurrent()
            advanceUntilIdle()
            assertEquals("这本书已在下载队列中", messages.single())

            result = AppResult.Success(Unit)
            server.enqueue(json("""{"success":1,"books":[{"id":8,"hash":"pdf","extension":"pdf"}]}"""))
            viewModel.showFormats()
            advanceUntilIdle()
            viewModel.selectFormat("8:pdf")
            advanceUntilIdle()
            assertEquals("PDF 已加入下载队列", messages.last())

            exists = true
            viewModel.downloadCurrent()
            advanceUntilIdle()
            assertNotNull(viewModel.state.value.existing)
            assertEquals(2, messages.size)
            viewModel.redownload()
            advanceUntilIdle()
            assertEquals("已重新加入下载队列", messages.last())
            assertEquals(3, messages.size)
        }
    }

    @Test
    fun `missing existing file emits feedback and account switch invalidates pending feedback`() = runTest {
        var exists = true
        val pending = CompletableDeferred<AppResult<Unit>>()
        withDetail(
            findExisting = { if (exists) ExistingDownload(it, "content://test/book") else null },
            enqueueResult = { pending.await() },
        ) { server, sessions, _, viewModel ->
            loadDetail(server, viewModel)
            viewModel.show()
            val messages = mutableListOf<String>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { messages += it } }
            viewModel.downloadCurrent()
            advanceUntilIdle()
            exists = false
            viewModel.openExisting()
            advanceUntilIdle()
            assertEquals("文件已不存在或无法读取，请重试下载", messages.single())
            messages.clear()
            viewModel.downloadCurrent()
            runCurrent()
            val feedbackGeneration = viewModel.feedbackGeneration.value
            sessions.clear()
            runCurrent()
            pending.complete(AppResult.Success(Unit))
            advanceUntilIdle()
            assertTrue(viewModel.feedbackGeneration.value > feedbackGeneration)
            assertTrue(messages.isEmpty())
        }
    }

    @Test
    fun `direct download enqueues the exact current file once without requesting formats`() = runTest {
        withDetail { server, _, queued, viewModel ->
            loadDetail(server, viewModel)
            viewModel.downloadCurrent()
            viewModel.downloadCurrent()
            viewModel.showFormats()
            assertTrue(viewModel.state.value.enqueuing)
            assertNull(viewModel.state.value.formats)
            advanceUntilIdle()
            val file = queued.single()
            assertEquals("7:abc", file.ref)
            assertEquals("epub", file.extension)
            assertEquals(2048L, file.sizeBytes)
            assertEquals("Test title", file.title)
            assertEquals("Author", file.authors)
            assertFalse(viewModel.state.value.enqueuing)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `direct download keeps existing file confirmation and cannot bypass an open format sheet`() = runTest {
        val checked = mutableListOf<String>()
        withDetail(findExisting = { checked += it.ref; ExistingDownload(it, "content://test/tree/books/document/file") }) { server, _, queued, viewModel ->
            loadDetail(server, viewModel)
            viewModel.downloadCurrent()
            advanceUntilIdle()
            assertEquals(listOf("7:abc"), checked)
            assertEquals("7:abc", viewModel.state.value.existingSelection?.ref)
            assertNotNull(viewModel.state.value.existing)
            viewModel.downloadCurrent()
            viewModel.showFormats()
            advanceUntilIdle()
            assertTrue(queued.isEmpty())
            assertEquals(listOf("7:abc"), checked)
            assertEquals(1, server.requestCount)

            viewModel.dismissExisting()
            server.enqueue(json("""{"success":1,"books":[]}"""))
            viewModel.showFormats()
            viewModel.downloadCurrent()
            advanceUntilIdle()
            assertNotNull(viewModel.state.value.formats)
            assertTrue(queued.isEmpty())
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `direct download rejects a stale page click after the active session changes`() = runTest {
        withDetail { server, sessions, queued, viewModel ->
            loadDetail(server, viewModel)
            sessions.clear()
            viewModel.downloadCurrent()
            advanceUntilIdle()
            assertTrue(queued.isEmpty())
            assertNull(viewModel.state.value.book)
            assertFalse(viewModel.state.value.enqueuing)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `switching account during existing file check prevents direct enqueue`() = runTest {
        val check = CompletableDeferred<Unit>()
        withDetail(findExisting = { check.await(); null }) { server, sessions, queued, viewModel ->
            loadDetail(server, viewModel)
            viewModel.downloadCurrent()
            runCurrent()
            sessions.clear()
            check.complete(Unit)
            advanceUntilIdle()
            assertTrue(queued.isEmpty())
            assertNull(viewModel.state.value.existing)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `exact existing file prompts without enqueue and redownload requires explicit choice`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            MockWebServer().use { server ->
                val dispatchers = object : AppDispatchers {
                    override val io = dispatcher; override val default = dispatcher; override val main = dispatcher
                }
                val sessions = SessionManager(MemorySessionStore(), dispatchers)
                sessions.save(Session("7", "key", "z-lib.sk"))
                val api = EapiClient(OkHttpClient(), { server.url("/").toString() }, sessions::current,
                    baseUrlForHost = { server.url("/").toString() }, dispatchers = dispatchers, maxAttempts = 1,
                    isAllowedUrl = { it.host == server.hostName && it.port == server.port })
                val queued = mutableListOf<Book>()
                val forced = mutableListOf<Book>()
                val checked = mutableListOf<String>()
                val viewModel = DetailViewModel(BookRepository(api), sessions,
                    enqueue = { queued.add(it); AppResult.Success(Unit) },
                    findExisting = { checked.add(it.ref); ExistingDownload(it, "content://test/tree/books/document/file") },
                    forceEnqueue = { forced.add(it); AppResult.Success(Unit) },
                )
                loadDetail(server, viewModel)
                server.enqueue(json("""{"success":1,"books":[{"id":8,"hash":"pdf","extension":"pdf"}]}"""))
                viewModel.showFormats(); advanceUntilIdle()
                viewModel.selectFormat("8:pdf"); advanceUntilIdle()
                assertEquals(listOf("8:pdf"), checked)
                assertEquals("8:pdf", viewModel.state.value.existingSelection?.ref)
                assertTrue(queued.isEmpty()); assertTrue(forced.isEmpty())
                viewModel.redownload(); viewModel.redownload(); advanceUntilIdle()
                assertEquals(listOf("8:pdf"), forced.map { it.ref })
                assertTrue(queued.isEmpty())
                assertNull(viewModel.state.value.existing)
                assertEquals(2, server.requestCount)
                sessions.clear(); advanceUntilIdle()
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test
    fun `opening formats never enqueues and selecting a file uses its own reference and size once`() = runTest {
        withDetail { server, _, queued, viewModel ->
            loadDetail(server, viewModel)
            server.enqueue(json("""{"success":1,"books":[
                {"id":8,"hash":"pdfhash","extension":"pdf","filesize":4096},
                {"id":9,"hash":"pdfother","extension":"pdf","filesize":8192},
                {"id":7,"hash":"abc","extension":"epub","filesize":2048}]}"""))
            viewModel.showFormats()
            viewModel.showFormats()
            advanceUntilIdle()
            assertEquals("/eapi/book/7/abc/formats", server.nextPath())
            assertEquals(listOf("7:abc", "8:pdfhash", "9:pdfother"), viewModel.state.value.formats?.options?.map { it.ref })
            assertTrue(queued.isEmpty())
            assertEquals(2, server.requestCount)

            viewModel.selectFormat("not-an-option")
            assertTrue(queued.isEmpty())
            viewModel.selectFormat("8:pdfhash")
            viewModel.selectFormat("8:pdfhash")
            assertTrue(viewModel.state.value.enqueuing)
            assertNull(viewModel.state.value.formats)
            advanceUntilIdle()
            val selected = queued.single()
            assertEquals("8:pdfhash", selected.ref)
            assertEquals("pdf", selected.extension)
            assertEquals(4096L, selected.sizeBytes)
            assertEquals("Test title", selected.title)
            assertEquals("Author", selected.authors)
            assertNull(selected.localUri)
            assertEquals("7:abc", viewModel.state.value.book?.ref)
            assertFalse(viewModel.state.value.enqueuing)
            assertEquals(2, server.requestCount) // No file endpoint is called while choosing.
        }
    }

    @Test
    fun `empty and failed format responses keep the current file but do not auto download`() = runTest {
        withDetail { server, _, queued, viewModel ->
            loadDetail(server, viewModel)
            server.enqueue(json("""{"success":1,"books":[]}"""))
            viewModel.showFormats()
            advanceUntilIdle()
            assertEquals(listOf("7:abc"), viewModel.state.value.formats?.options?.map { it.ref })
            assertNull(viewModel.state.value.formats?.error)
            assertTrue(queued.isEmpty())
            viewModel.dismissFormats()
            assertNull(viewModel.state.value.formats)
            viewModel.selectFormat("7:abc")
            assertTrue(queued.isEmpty())

            server.enqueue(json("""{"success":0,"error":"Cannot read formats"}"""))
            viewModel.showFormats()
            advanceUntilIdle()
            assertNotNull(viewModel.state.value.formats?.error)
            assertEquals(listOf("7:abc"), viewModel.state.value.formats?.options?.map { it.ref })
            assertTrue(queued.isEmpty())

            server.enqueue(json("""{"success":1,"books":[{"id":8,"hash":"pdf","extension":"pdf"}]}"""))
            viewModel.showFormats()
            advanceUntilIdle()
            assertNull(viewModel.state.value.formats?.error)
            assertEquals(listOf("7:abc", "8:pdf"), viewModel.state.value.formats?.options?.map { it.ref })
        }
    }

    @Test
    fun `reopening formats fetches again and keeps other extensions beyond the detail file`() = runTest {
        withDetail { server, _, queued, viewModel ->
            loadDetail(server, viewModel)
            server.enqueue(json("""{"success":1,"books":[]}"""))
            viewModel.showFormats()
            advanceUntilIdle()
            assertEquals("/eapi/book/7/abc/formats", server.nextPath())
            assertEquals(listOf("epub"), viewModel.state.value.formats?.options?.map { it.extension })
            viewModel.dismissFormats()

            server.enqueue(json("""{"success":1,"books":[
                {"id":8,"hash":"pdfhash","extension":"pdf","filesize":4096},
                {"id":9,"hash":"mobihash","extension":"mobi","filesize":8192}]}"""))
            viewModel.showFormats()
            advanceUntilIdle()
            assertEquals("/eapi/book/7/abc/formats", server.nextPath())
            assertEquals(listOf("epub", "pdf", "mobi"), viewModel.state.value.formats?.options?.map { it.extension })
            assertEquals(listOf("7:abc", "8:pdfhash", "9:mobihash"), viewModel.state.value.formats?.options?.map { it.ref })
            assertEquals("epub", viewModel.state.value.book?.extension)
            assertTrue(queued.isEmpty())
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun `closing the sheet or changing account before a request runs drops its selection`() = runTest {
        withDetail { server, sessions, queued, viewModel ->
            loadDetail(server, viewModel)
            viewModel.showFormats()
            viewModel.dismissFormats()
            advanceUntilIdle()
            assertEquals(1, server.requestCount)
            assertNull(viewModel.state.value.formats)

            server.enqueue(json("""{"success":1,"books":[{"id":8,"hash":"pdf","extension":"pdf"}]}"""))
            viewModel.showFormats()
            advanceUntilIdle()
            sessions.clear()
            // The click can arrive before the session collector; it must still reject the old menu.
            viewModel.selectFormat("8:pdf")
            advanceUntilIdle()
            assertNull(viewModel.state.value.book)
            assertNull(viewModel.state.value.formats)
            assertTrue(queued.isEmpty())
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `non downloadable book blocks both direct download and formats fetch`() = runTest {
        withDetail { server, _, queued, viewModel ->
            server.enqueue(json("""{"success":1,"book":{"id":25614638,"hash":"b55cb3","title":"北京的人力车夫","author":"史明正","extension":"epub","filesize":1471204,"active":1,"deleted":0}}"""))
            viewModel.load("25614638", "b55cb3")
            advanceUntilIdle()
            assertEquals("/eapi/book/25614638/b55cb3", server.nextPath())
            assertFalse(assertNotNull(viewModel.state.value.book).downloadable)

            viewModel.downloadCurrent()
            viewModel.showFormats()
            advanceUntilIdle()

            assertTrue(queued.isEmpty())
            assertNull(viewModel.state.value.formats)
            assertFalse(viewModel.state.value.enqueuing)
            assertEquals(1, server.requestCount)
        }
    }

    private fun TestScope.loadDetail(server: MockWebServer, viewModel: DetailViewModel) {
        server.enqueue(json("""{"success":1,"book":{"id":7,"hash":"abc","title":"Test title","author":"Author","extension":"epub","filesize":2048}}"""))
        viewModel.load("7", "abc")
        advanceUntilIdle()
        assertEquals("/eapi/book/7/abc", server.nextPath())
    }

    private suspend fun TestScope.withDetail(
        findExisting: suspend (Book) -> ExistingDownload? = { null },
        enqueueResult: suspend () -> AppResult<Unit> = { AppResult.Success(Unit) },
        block: suspend TestScope.(MockWebServer, SessionManager, MutableList<Book>, DetailViewModel) -> Unit,
    ) {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            MockWebServer().use { server ->
                val dispatchers = object : AppDispatchers {
                    override val io = dispatcher
                    override val default = dispatcher
                    override val main = dispatcher
                }
                val sessions = SessionManager(MemorySessionStore(), dispatchers)
                sessions.save(Session("7", "key", "z-lib.sk"))
                val api = EapiClient(
                    client = OkHttpClient(), baseUrlProvider = { server.url("/").toString() },
                    baseUrlForHost = { server.url("/").toString() }, sessionProvider = sessions::current,
                    dispatchers = dispatchers, maxAttempts = 1,
                    isAllowedUrl = { it.host == server.hostName && it.port == server.port },
                )
                val queued = mutableListOf<Book>()
                val viewModel = DetailViewModel(BookRepository(api), sessions, findExisting = findExisting, enqueue = { book ->
                    queued.add(book)
                    enqueueResult()
                })
                block(server, sessions, queued, viewModel)
                sessions.clear()
                advanceUntilIdle()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class MemorySessionStore : SessionStore {
        private var vault = com.qgming.zlib.core.data.session.SessionVault()
        override suspend fun readVault() = vault
        override suspend fun saveVault(vault: com.qgming.zlib.core.data.session.SessionVault) { this.vault = vault }
        override suspend fun clear() { vault = com.qgming.zlib.core.data.session.SessionVault() }
    }

    private fun MockWebServer.nextPath() = assertNotNull(takeRequest(2, TimeUnit.SECONDS)).path
    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
}
