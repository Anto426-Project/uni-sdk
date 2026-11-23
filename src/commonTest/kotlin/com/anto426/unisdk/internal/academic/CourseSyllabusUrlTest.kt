package com.anto426.unisdk.internal.academic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CourseSyllabusUrlTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun buildsFullTeachingCourseCatalogueUrlFromContextualKey() {
        val syllabus = json.parseToJsonElement(
            """{"adsceId":"123","aaOffId":"2024","adDes":"Calcolo Numerico"}""",
        ).jsonObject
        val matchedLine = json.parseToJsonElement(
            """
            {
              "adsceId": "123",
              "chiaveADContestualizzata": {
                "aaOffId": 2024,
                "cdsId": 10018,
                "adId": 31305170,
                "aaOrdId": 2023,
                "pdsId": 10001
              }
            }
            """.trimIndent(),
        ).jsonObject

        val url = resolveCourseSyllabusUrl(syllabusItem = syllabus, matchedLine = matchedLine)
        assertEquals(
            "https://unimol.coursecatalogue.cineca.it/corsi/2024/10018/insegnamenti/2024/31305170/2023/10001",
            url,
        )
    }

    @Test
    fun fallsBackToDegreeCourseCatalogueUrlWhenTeachingIdsArePartial() {
        val syllabus = json.parseToJsonElement(
            """{"adsceId":"123","aaOffId":"2025","aaOrdId":"2023"}""",
        ).jsonObject

        val url = resolveCourseSyllabusUrl(
            syllabusItem = syllabus,
            fallbackCdsId = "10018",
        )
        assertEquals(
            "https://unimol.coursecatalogue.cineca.it/corsi/2025/10018?annoOrdinamento=2023",
            url,
        )
    }

    @Test
    fun prefersExplicitHttpsUrlWhenPresent() {
        val syllabus = json.parseToJsonElement(
            """{"urlSitoWeb":"https://learn.unimol.it/course/view.php?id=42","aaOffId":"2025"}""",
        ).jsonObject

        assertEquals(
            "https://learn.unimol.it/course/view.php?id=42",
            resolveCourseSyllabusUrl(syllabusItem = syllabus, fallbackCdsId = "10018"),
        )
    }

    @Test
    fun returnsNullWhenRequiredIdsAreMissing() {
        val syllabus = json.parseToJsonElement("""{"adsceId":"123"}""").jsonObject
        assertNull(resolveCourseSyllabusUrl(syllabusItem = syllabus))
    }

    @Test
    fun resolvesCourseTitleFromContextualKeyOrMatchedRecordLineWhenMissingOnSyllabusRoot() {
        val syllabus = json.parseToJsonElement("""{"adsceId":"123","contenuti":"Programma"}""").jsonObject
        val matchedLine = json.parseToJsonElement(
            """
            {
              "adsceId": "123",
              "chiaveADContestualizzata": {
                "adDes": "Basi di dati e sistemi informativi"
              }
            }
            """.trimIndent(),
        ).jsonObject

        assertEquals(
            "Basi di dati e sistemi informativi",
            resolveCourseSyllabusTitle(syllabusItem = syllabus, matchedLine = matchedLine),
        )
    }
}
