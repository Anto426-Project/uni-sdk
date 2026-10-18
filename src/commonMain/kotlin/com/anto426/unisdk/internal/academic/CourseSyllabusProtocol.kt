package com.anto426.unisdk.internal.academic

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
import com.anto426.unisdk.internal.professor.*
import com.anto426.unisdk.internal.profile.*
import com.anto426.unisdk.internal.survey.*
import com.anto426.unisdk.internal.content.*
import com.anto426.unisdk.internal.transport.*
import com.anto426.unisdk.internal.update.*

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private data class CourseProfessorQueryContext(
    val aaOffId: String,
    val cdsOffId: String,
    val adCodeCandidates: List<String>,
)

internal suspend fun UniBackendEngine.loadCourseProfessorNames(
    user: BackendUser,
    adsceId: String,
    fallbackAaOffId: String? = null,
    syllabusItem: JsonObject? = null,
): List<String> {
    val contextsByKey = linkedMapOf<String, CourseProfessorQueryContext>()

    fun addCandidateCode(container: LinkedHashSet<String>, value: String?) {
        val normalized = value?.trim()?.takeIf { it.isNotBlank() } ?: return
        container += normalized
    }

    fun buildAdCodeCandidates(source: JsonObject?): List<String> {
        val candidates = linkedSetOf<String>()
        if (source != null) {
            addCandidateCode(
                candidates,
                source.firstString(
                    "adCod",
                    "AD_COD",
                    "adId",
                    "AD_ID",
                    "adsceId",
                    "ADSCE_ID",
                    "code",
                    "codice",
                ),
            )
            addCandidateCode(
                candidates,
                source.objectOrNull("chiaveADContestualizzata")
                    ?.firstString(
                        "adCod",
                        "AD_COD",
                        "adId",
                        "AD_ID",
                        "adsceId",
                        "ADSCE_ID",
                        "code",
                        "codice",
                    ),
            )
        }
        addCandidateCode(candidates, adsceId)
        return candidates.toList()
    }

    fun addQueryContext(
        aaOffId: String?,
        cdsOffId: String?,
        adCodes: List<String>,
    ) {
        val resolvedAaOffId =
            aaOffId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val resolvedCdsOffId =
            cdsOffId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val resolvedAdCodes =
            adCodes.mapNotNull { it.trim().takeIf(String::isNotBlank) }.distinct()
        val key =
            buildString {
                append(resolvedAaOffId)
                append("|")
                append(resolvedCdsOffId)
                append("|")
                append(resolvedAdCodes.joinToString(","))
            }
        contextsByKey[key] =
            CourseProfessorQueryContext(
                aaOffId = resolvedAaOffId,
                cdsOffId = resolvedCdsOffId,
                adCodeCandidates = resolvedAdCodes,
            )
    }

    val syllabusAaOffId =
        syllabusItem?.firstString("aaOffId", "AA_OFF_ID", "annoOfferta", "aaOff")
            ?: fallbackAaOffId
    val syllabusCdsOffId =
        syllabusItem?.firstString("cdsOffId", "cdsId", "CDS_OFF_ID", "CDS_ID")
            ?: syllabusItem
                ?.objectOrNull("chiaveADContestualizzata")
                ?.firstString("cdsOffId", "cdsId", "CDS_OFF_ID", "CDS_ID")
            ?: user.cdsId
    addQueryContext(
        aaOffId = syllabusAaOffId,
        cdsOffId = syllabusCdsOffId,
        adCodes = buildAdCodeCandidates(syllabusItem),
    )

    val matId = user.matId
    if (!matId.isNullOrBlank()) {
        val linesPayload =
            optionalRemoteValue {
                getAcademicJson(
                    endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
                    user = user,
                    pathParams = mapOf("matId" to matId),
                )
            }
        val matchedItem =
            linesPayload?.let { lines ->
                extractObjects(lines).firstOrNull { row ->
                    val candidateIds =
                        listOfNotNull(
                            row.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                                "idRigaLibretto",
                                "id",
                            ),
                            row.objectOrNull(
                                "chiaveADContestualizzata"
                            )
                                ?.firstString(
                                    "adsceId",
                                    "ADSCE_ID",
                                    "adId",
                                    "AD_ID",
                                    "id",
                                ),
                        )
                    candidateIds.any { candidate ->
                        areEquivalentCourseIds(candidate, adsceId)
                    }
                }
            }

        if (matchedItem != null) {
            val aaOffId =
                matchedItem.firstString(
                    "aaOffId",
                    "AA_OFF_ID",
                    "annoOfferta",
                    "aaOff"
                )
                    ?: matchedItem
                        .objectOrNull("chiaveADContestualizzata")
                        ?.firstString(
                            "aaOffId",
                            "AA_OFF_ID",
                            "annoOfferta",
                            "aaOff",
                        )
                    ?: fallbackAaOffId
            val cdsOffId =
                matchedItem.firstString(
                    "cdsOffId",
                    "cdsId",
                    "CDS_OFF_ID",
                    "CDS_ID",
                )
                    ?: matchedItem
                        .objectOrNull("chiaveADContestualizzata")
                        ?.firstString(
                            "cdsOffId",
                            "cdsId",
                            "CDS_OFF_ID",
                            "CDS_ID",
                        )
                    ?: user.cdsId
            addQueryContext(
                aaOffId = aaOffId,
                cdsOffId = cdsOffId,
                adCodes = buildAdCodeCandidates(matchedItem),
            )
        }
    }

    contextsByKey.values.forEach { context ->
        val names =
            fetchProfessorNamesForCourseContext(
                user = user,
                context = context,
            )
        if (names.isNotEmpty()) {
            return names
        }
    }
    return emptyList()
}

private suspend fun UniBackendEngine.fetchProfessorNamesForCourseContext(
    user: BackendUser,
    context: CourseProfessorQueryContext,
): List<String> {
    val queryAttempts =
        buildList<Map<String, String?>> {
            context.adCodeCandidates.forEach { value ->
                add(mapOf("adCod" to value))
            }
        }
            .distinctBy { attempt ->
                attempt.entries.sortedBy { it.key }.joinToString("|") {
                    "${it.key}=${it.value.orEmpty()}"
                }
            }

    queryAttempts.forEach { queryParams ->
        val payload =
            optionalRemoteValue {
                getAcademicJson(
                    endpointTemplate =
                        ApiConfig.courseTeachingStaffEndpoint,
                    user = user,
                    pathParams =
                        mapOf(
                            "aaOffId" to context.aaOffId,
                            "cdsOffId" to context.cdsOffId,
                        ),
                    queryParams = queryParams,
                )
            }
                ?: return@forEach

        val names =
            extractProfessorNamesFromSyllabusAssets(
                payload = payload,
                expectedCourseIds = context.adCodeCandidates.toSet(),
            )
        if (names.isNotEmpty()) {
            return names
        }
    }

    return emptyList()
}

internal fun UniBackendEngine.extractProfessorNamesFromSyllabusAssets(
    payload: JsonElement?,
    expectedCourseIds: Set<String> = emptySet(),
): List<String> {
    val names = linkedSetOf<String>()
    val normalizedExpectedCourseIds =
        expectedCourseIds.mapNotNull { raw ->
            raw.trim().takeIf { it.isNotBlank() }
        }.toSet()

    fun addRawName(value: String?) {
        val normalized = normalizeProfessorName(value) ?: return
        names += normalized
    }

    fun addFromTeacherObject(teacher: JsonObject?) {
        if (teacher == null) {
            return
        }
        val nome =
            teacher.firstString(
                "nome",
                "name",
                "firstName",
                "docenteNome",
                "teacherName",
            )
        val cognome =
            teacher.firstString(
                "cognome",
                "surname",
                "lastName",
                "docenteCognome",
                "teacherSurname",
            )
        val joined =
            listOfNotNull(cognome?.trim(), nome?.trim())
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .takeIf { it.isNotBlank() }
        addRawName(joined)
        addRawName(
            teacher.firstString(
                "docente",
                "teacher",
                "professor",
                "professore",
                "nominativo",
                "displayName",
                "fullName",
            ),
        )
    }

    fun inspectObject(item: JsonObject) {
        if (!shouldInspectProfessorObject(item, normalizedExpectedCourseIds)) {
            return
        }
        addFromTeacherObject(item.objectOrNull("docente"))
        addFromTeacherObject(item.objectOrNull("teacher"))
        val nome =
            item.firstString(
                "docenteNome",
                "nomeDocente",
                "teacherName",
                "firstName",
            )
        val cognome =
            item.firstString(
                "docenteCognome",
                "cognomeDocente",
                "teacherSurname",
                "lastName",
            )
        val joined =
            listOfNotNull(cognome?.trim(), nome?.trim())
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .takeIf { it.isNotBlank() }
        addRawName(joined)
        addRawName(
            item.firstString(
                "docente",
                "teacher",
                "professor",
                "professore",
                "nomeDocente",
                "docenteDes",
                "nominativoDocente",
                "nominativo",
            ),
        )

        listOf("docenti", "professori", "teachers").forEach { key ->
            val array = item.arrayOrNull(key) ?: return@forEach
            array.forEach { element ->
                when (element) {
                    is JsonObject -> addFromTeacherObject(element)
                    is JsonPrimitive -> addRawName(element.contentOrNull())
                    else -> Unit
                }
            }
        }
    }

    extractObjectsDeep(payload).forEach(::inspectObject)
    return names.toList()
}

private fun shouldInspectProfessorObject(
    item: JsonObject,
    expectedCourseIds: Set<String>,
): Boolean {
    if (expectedCourseIds.isEmpty()) {
        return true
    }
    val candidates = item.extractProfessorCourseCandidates()
    if (candidates.isEmpty()) {
        return false
    }
    return candidates.any { candidate ->
        expectedCourseIds.any { expected ->
            areEquivalentCourseIds(candidate, expected)
        }
    }
}

internal fun buildProfessorExpectedCourseIds(
    source: JsonObject?,
    fallbackCourseId: String? = null,
): Set<String> {
    val candidates = linkedSetOf<String>()
    source?.extractProfessorCourseCandidates()?.forEach { candidates += it }
    fallbackCourseId?.trim()?.takeIf { it.isNotBlank() }?.let { candidates += it }
    return candidates
}

private fun JsonObject.extractProfessorCourseCandidates(): Set<String> {
    val candidates = linkedSetOf<String>()

    fun addCandidate(raw: String?) {
        raw?.trim()?.takeIf { it.isNotBlank() }?.let { candidates += it }
    }

    fun collectFrom(source: JsonObject?) {
        if (source == null) {
            return
        }
        addCandidate(
            source.firstString(
                "adCod",
                "AD_COD",
                "adId",
                "AD_ID",
                "adsceId",
                "ADSCE_ID",
                "code",
                "codice",
            ),
        )
    }

    collectFrom(this)
    collectFrom(objectOrNull("chiaveADContestualizzata"))
    collectFrom(objectOrNull("chiaveAdContestualizzata"))
    objectOrNull("chiaveUdContestualizzata")?.let { ud ->
        collectFrom(ud)
        collectFrom(ud.objectOrNull("chiaveADContestualizzata"))
        collectFrom(ud.objectOrNull("chiaveAdContestualizzata"))
    }

    return candidates
}

private fun normalizeProfessorName(raw: String?): String? {
    val cleaned =
        raw?.replace("\\s+".toRegex(), " ")
            ?.replace("|", " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
    val lower = cleaned.lowercase()
    if (lower == "-" ||
        lower == "n/d" ||
        lower == "nd" ||
        lower.contains("da definire") ||
        lower.contains("assegnare")
    ) {
        return null
    }
    return cleaned.uppercase()
}

private fun areEquivalentCourseIds(left: String?, right: String?): Boolean {
    val a = left?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
    val b = right?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
    if (a == b) {
        return true
    }

    val onlyDigitsA = a.filter { it.isDigit() }
    val onlyDigitsB = b.filter { it.isDigit() }
    return onlyDigitsA.isNotBlank() && onlyDigitsA == onlyDigitsB
}
