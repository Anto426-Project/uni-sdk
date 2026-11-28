package com.anto426.unisdk.library

import kotlinx.coroutines.runBlocking
import com.anto426.unisdk.UniClient
import com.anto426.unisdk.UniClientConfig
import com.anto426.unisdk.errors.uniSdkErrorCode
import com.anto426.unisdk.internal.library.createLibraryHttpClient
import com.anto426.unisdk.session.UniCredentials
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.HttpMethod
import kotlin.test.*

/** Optional anonymous smoke check. It never authenticates or creates/cancels reservations. */
class LibraryLiveSmokeTest {
    @Test fun anonymousCasPreparationNeverSubmitsCredentials() = runBlocking {
        if (System.getenv("UNISDK_LIBRARY_LIVE_SMOKE") != "1") return@runBlocking
        class Prepared : kotlinx.coroutines.CancellationException("CAS preparation completed without submitting credentials")
        val client = UniClient(
            UniClientConfig(
                libraryHttpClientFactory = {
                    createLibraryHttpClient().also { httpClient ->
                        httpClient.plugin(HttpSend).intercept { request ->
                            if (request.method == HttpMethod.Post && request.url.build().encodedPath == "/cas/login") throw Prepared()
                            execute(request)
                        }
                    }
                },
            ),
        )
        try {
            try {
                client.library.openSession(UniCredentials("not-submitted", "not-submitted"))
                fail("CAS credential submission interceptor was not reached")
            } catch (_: Prepared) {
                println("Anonymous CAS preflight: login form and fresh ticket prepared; credentials were not submitted")
            } catch (error: Exception) {
                val frames = generateSequence(error as Throwable?) { it.cause }.flatMap { it.stackTrace.asSequence() }
                    .filter { it.className.startsWith("com.anto426.unisdk") }.take(8).joinToString { "${it.className}:${it.lineNumber}" }
                throw AssertionError("CAS preflight failed: ${error.uniSdkErrorCode()} at $frames")
            }
        } finally { client.close() }
    }
    @Test fun anonymousCatalogueAndBookActions() = runBlocking {
        if (System.getenv("UNISDK_LIBRARY_LIVE_SMOKE") != "1") return@runBlocking
        val client = UniClient()
        try {
            val session = client.library.openGuestSession()
            val page = client.library.searchBooks(session, "informatica")
            assertTrue(page.total > 0)
            assertTrue(page.books.isNotEmpty())
            val book = client.library.loadBook(session, "MOL00065117")
            assertTrue(book.title.contains("Informatica"))
            assertTrue(book.actions.any { it.libraryCode in listOf("MOLBA", "MOLBU", "MOLBT") })
            println("Anonymous library smoke: ${page.total} results, ${page.books.size} on page, ${book.actions.size} book actions")
            client.library.closeSession(session)
        } finally { client.close() }
    }
}
