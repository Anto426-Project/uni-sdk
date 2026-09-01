package com.anto426.unisdk.backend.remote.professor

import com.anto426.unisdk.backend.RemoteUniBackendServiceEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class RemoteProfessorExamDetailParserTest {
    private val backend = RemoteUniBackendServiceEngine(HttpClient(MockEngine { respondOk() }))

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
        assertEquals("Ada Lovelace", item.professorCommission.single().displayName)
        assertEquals("Presidente", item.professorCommission.single().role)
        assertEquals("012345", item.professorBookings.single().matricola)
        assertEquals("Rossi Mario", item.professorBookings.single().studentName)
        assertEquals("28", item.professorBookings.single().grade)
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
            item.professorFields.map { it.label },
        )
    }
}
