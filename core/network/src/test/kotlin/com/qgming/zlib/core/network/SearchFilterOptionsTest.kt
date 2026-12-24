package com.qgming.zlib.core.network

import com.qgming.zlib.core.common.AppResult
import com.qgming.zlib.core.model.Session
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

class SearchFilterOptionsTest {
    @Test fun `dynamic options preserve service codes and never send credentials`() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = filterDispatcher(
                languagesBody = """{"success":1,"languages":{"japanese":"日语","chinese":"中文","old english":"古英语"}}""",
                extensionsBody = """{"success":1,"extensions":["epub","TXT","cbz"]}""",
            )
            val client = EapiClient(
                OkHttpClient(), { server.url("/").toString() }, { Session("7", "secret", "z-lib.sk") }, maxAttempts = 1,
                isAllowedUrl = { it.host == server.hostName && it.port == server.port },
            )
            val result = assertIs<AppResult.Success<com.qgming.zlib.core.model.SearchFilterOptions>>(client.searchFilterOptions()).value
            assertEquals(listOf("japanese", "chinese", "old english"), result.languages.map { it.code })
            assertEquals(listOf("epub", "txt", "cbz"), result.extensions)
            val paths = mutableSetOf<String>()
            repeat(2) {
                val request = server.takeRequest()
                paths.add(request.path.orEmpty())
                assertNull(request.getHeader("Cookie"))
                assertNull(request.getHeader("remix-userid"))
                assertNull(request.getHeader("remix-userkey"))
            }
            assertEquals(setOf("/eapi/info/languages", "/eapi/info/extensions"), paths)
        }
    }

    @Test fun `malformed and empty candidate lists fail rather than replace fallback`() = runBlocking {
        MockWebServer().use { server ->
            val client = EapiClient(
                OkHttpClient(), { server.url("/").toString() }, { null }, maxAttempts = 1,
                isAllowedUrl = { it.host == server.hostName && it.port == server.port },
            )
            for (body in listOf("""{"success":1,"languages":[]}""", """{"success":1,"languages":{}}""")) {
                server.dispatcher = filterDispatcher(
                    languagesBody = body,
                    extensionsBody = """{"success":1,"extensions":["epub"]}""",
                )
                assertIs<AppResult.Failure>(client.searchFilterOptions())
            }
        }
    }

    private fun filterDispatcher(languagesBody: String, extensionsBody: String) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
            "/eapi/info/languages" -> json(languagesBody)
            "/eapi/info/extensions" -> json(extensionsBody)
            else -> MockResponse().setResponseCode(404)
        }
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
}
