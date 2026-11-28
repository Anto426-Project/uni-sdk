package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import com.anto426.unisdk.internal.content.searchUniversityDocuments
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.PagoPaInfo
import com.anto426.unisdk.model.UniversityDocumentSort
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PagoPaAndDocumentsV1Test {
    private val headers = headersOf(HttpHeaders.ContentType, "application/json")
    private val user = BackendUser(
        id = "u1",
        displayName = "Anna Rossi",
        degreeName = "Informatica",
        isGuest = false,
        token = "v1-bearer-token",
        username = "anna",
        password = "secret",
        anaId = "9901",
    )

    @Test
    fun taxDetailAndReceiptUrlParsePagoPaQrCodesAndValidateTrustedOrigin() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer v1-bearer-token", request.headers[HttpHeaders.Authorization])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertNull(body["token"])
            when (request.url.encodedPath) {
                "/api/v1/tasse/dettaglio" -> {
                    val rawId = body["invoiceId"]?.jsonPrimitive
                    assertNotNull(rawId)
                    assertFalse(rawId.isString, "numeric invoiceId must serialize as a JSON integer")
                    assertEquals("1358509", rawId.content)
                    respond(
                        """{
                            "data": {
                                "invoiceId": 1358509,
                                "description": "Prima rata iscrizione",
                                "amount": 156.0,
                                "academicYear": 2026,
                                "debitDate": "2026-09-01",
                                "expirationDate": "2026-10-31",
                                "paid": false,
                                "notes": "Tassa regionale + bollo",
                                "additionalInfo": "Pagamento tramite pagoPA",
                                "receiptAvailable": false,
                                "pagoPa": {
                                    "reason": "Iscrizione A.A. 2026/2027",
                                    "amount": 156.0,
                                    "noticeCode": "301000000001234567",
                                    "creditorTaxCode": "92008370709",
                                    "iuv": "01000000001234567",
                                    "qrCode": "PAGOPA|002|301000000001234567|92008370709|15600",
                                    "loadedDate": "2026-09-02"
                                },
                                "items": [
                                    {"tax": "Tassa regionale", "item": "ADISU", "installment": "Rata 1", "dueDate": "2026-10-31", "amount": 140.0},
                                    {"tax": "Bollo virtuale", "item": "Imposta di bollo", "amount": 16.0}
                                ]
                            }
                        }""",
                        headers = headers,
                    )
                }

                "/api/v1/tasse/quietanza" -> {
                    val rawId = body["invoiceId"]?.jsonPrimitive
                    assertNotNull(rawId)
                    assertFalse(rawId.isString, "numeric invoiceId must serialize as a JSON integer")
                    assertEquals("1358509", rawId.content)
                    assertEquals("it", body["lang"]?.jsonPrimitive?.content)
                    respond(
                        """{"data": {"url": "https://app.unimol.it/api/v1/tasse/download/quietanza-42.pdf"}}""",
                        headers = headers,
                    )
                }

                else -> error("Unexpected path: ${request.url.encodedPath}")
            }
        })
        try {
            val engine = UniBackendEngine(client)
            val detail = engine.fetchTaxDetail(user, "1358509")
            assertEquals("1358509", detail.invoiceId)
            assertEquals("EUR 156.00", detail.amount)
            assertEquals(2026, detail.academicYear)
            assertFalse(detail.paid)
            assertEquals("301000000001234567", detail.pagoPa?.noticeCode)
            assertEquals("92008370709", detail.pagoPa?.creditorTaxCode)
            assertEquals("PAGOPA|002|301000000001234567|92008370709|15600", detail.pagoPa?.qrCode)
            assertEquals(PagoPaInfo.PAGOPA_CHECKOUT_URL, detail.pagoPa?.checkoutUrl)
            assertEquals(2, detail.items.size)
            assertEquals("EUR 140.00", detail.items[0].amount)

            val receiptUrl = engine.fetchTaxReceiptUrl(user, "1358509", "it")
            assertEquals("https://app.unimol.it/api/v1/tasse/download/quietanza-42.pdf", receiptUrl)
        } finally {
            client.close()
        }
    }

    @Test
    fun taxReceiptRejectsUntrustedNonUnimolUrl() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"data": {"url": "https://evil.example/steal.pdf"}}""", headers = headers)
        })
        try {
            val err = assertFailsWith<UniSdkException> {
                UniBackendEngine(client).fetchTaxReceiptUrl(user, "INV-42")
            }
            assertEquals(UniSdkErrorCode.CONTENT_NOT_AVAILABLE, err.errorCode)
        } finally {
            client.close()
        }
    }

    @Test
    fun documentsSearchNormalizesEmptyRelevanceToTitleAndParsesTrustedLinks() = runTest {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/documenti/elenco", request.url.encodedPath)
            assertEquals("Bearer v1-bearer-token", request.headers[HttpHeaders.Authorization])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals(30, body["limit"]?.jsonPrimitive?.int)
            assertEquals(0, body["offset"]?.jsonPrimitive?.int)
            assertEquals("title", body["sort"]?.jsonPrimitive?.content)
            assertNull(body["q"])
            respond(
                """{
                    "data": {
                        "total": 42,
                        "items": [
                            {
                                "id": "doc-1",
                                "title": "Regolamento tasse e contributi",
                                "description": "Norme per l'anno accademico 2026/2027",
                                "excerpt": "...esonero totale per ISEE...",
                                "page": 4,
                                "format": "pdf",
                                "date": "2026-09-15",
                                "url": "https://www3.unimol.it/uploads/regolamento.pdf",
                                "sourcePage": "https://www3.unimol.it/tasse",
                                "category": {"name": "Regolamenti", "group": "normative"},
                                "courses": ["Informatica"],
                                "departments": ["Bioscienze e Territorio"]
                            },
                            {
                                "id": "doc-2",
                                "title": "Documento esterno",
                                "url": "https://untrusted.example/file.pdf"
                            }
                        ]
                    }
                }""",
                headers = headers,
            )
        })
        try {
            val page = UniBackendEngine(client).searchUniversityDocuments(user)
            assertEquals(42, page.total)
            assertTrue(page.hasMore)
            assertEquals(2, page.items.size)
            val first = page.items[0]
            assertEquals("Regolamento tasse e contributi", first.title)
            assertEquals("pdf", first.format)
            assertEquals(4, first.page)
            assertEquals("15/09/2026", first.date)
            assertEquals("https://www3.unimol.it/uploads/regolamento.pdf", first.url)
            assertEquals("Regolamenti", first.category?.name)
            assertEquals(listOf("Informatica"), first.courses)
            // Untrusted non-unimol URL must be stripped
            assertNull(page.items[1].url)
        } finally {
            client.close()
        }
    }
}
