package com.anto426.unisdk.library

import kotlinx.coroutines.runBlocking
import kotlin.test.*

/** Optional anonymous smoke check. It never authenticates or creates/cancels reservations. */
class LibraryLiveSmokeTest {
    @Test fun anonymousCatalogueAndBookActions() = runBlocking {
        if (System.getenv("UNISDK_LIBRARY_LIVE_SMOKE") != "1") return@runBlocking
        val service = RemoteLibraryService()
        try {
            val session = service.openGuestSession()
            val page = service.searchBooks(session, "informatica")
            assertTrue(page.total > 0)
            assertTrue(page.books.isNotEmpty())
            val book = service.loadBook(session, "MOL00065117")
            assertTrue(book.title.contains("Informatica"))
            assertTrue(book.actions.any { it.libraryCode in listOf("MOLBA", "MOLBU", "MOLBT") })
            println("Anonymous library smoke: ${page.total} results, ${page.books.size} on page, ${book.actions.size} book actions")
            service.closeSession(session)
        } finally { service.close() }
    }
}
