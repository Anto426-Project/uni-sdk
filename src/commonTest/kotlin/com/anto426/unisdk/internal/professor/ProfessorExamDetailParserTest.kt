package com.anto426.unisdk.internal.professor

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.model.*
import com.anto426.unisdk.session.*
import com.anto426.unisdk.transport.*
import com.anto426.unisdk.errors.*
import com.anto426.unisdk.platform.*
import com.anto426.unisdk.internal.engine.*
import com.anto426.unisdk.internal.logging.*
import com.anto426.unisdk.internal.network.*
import com.anto426.unisdk.internal.session.*
import com.anto426.unisdk.internal.academic.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class ProfessorExamDetailParserTest {
    private val backend = UniBackendEngine(HttpClient(MockEngine { respondOk() }))

    @Test
    fun preservesRoundFieldsCommissionAndBookings() {
        val payload =
            buildJsonObject {
                put(
                    "appelli",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("INSEGNAMENTO", "Programmazione mobile")
                                put("DESCRIZIONE", "Appello ordinario")
                                put("COD_AD", "INF-101")
                                put("DES_CDS", "Informatica")
                                put("RUOLO", "Presidente")
                                put("DATA", "12/09/2026")
                                put("ora", "09:30")
                                put("TIPO_APPELLO", "Scritto")
                                put("STATO_DES", "Aperto")
                                put("PRENOTAZIONI", 1)
                                put("NR_VERBALI", 0)
                                put(
                                    "commissione",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("nome", "Ada")
                                                put("cognome", "Lovelace")
                                                put("ruolo", "Presidente")
                                            },
                                        )
                                    },
                                )
                                put(
                                    "prenotazioni",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("MATRICOLA", "012345")
                                                put("COGNOME", "Rossi")
                                                put("NOME", "Mario")
                                                put("VOTO", "28")
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            }

        val item = backend.extractProfessorExamRoundsItemsV2(payload).single()

        assertEquals("INF-101", item.code)
        assertEquals("Ada Lovelace", item.commission.single().displayName)
        assertEquals("Presidente", item.commission.single().role)
        assertEquals("012345", item.bookings.single().matricola)
        assertEquals("Rossi Mario", item.bookings.single().studentName)
        assertEquals("28", item.bookings.single().grade)
        assertEquals(
            listOf(
                "Insegnamento",
                "Descrizione",
                "Codice",
                "CdS",
                "Ruolo",
                "Data",
                "Tipo appello",
                "Stato",
                "Prenotati",
                "Verbali",
            ),
            item.fields.map { it.label },
        )
    }
}
