package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkFailure
import com.anto426.unisdk.internal.engine.ApiConfig
import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.network.optionalRemoteValue
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.StudyPlanCourse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private data class StudyPlanCandidateItem(
    val course: StudyPlanCourse,
    val subtitle: String?,
    val detail: String?,
)

internal suspend fun UniBackendEngine.loadStudyPlanSummaryPayload(
    user: BackendUser,
): JsonElement? {
    var firstError: Throwable? = null
    var librettoLoaded = false
    val librettoItems =
        user.matId
            ?.let { matId ->
                try {
                    getAcademicJson(
                        endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
                        user = user,
                        pathParams = mapOf("matId" to matId),
                    ).also { librettoLoaded = true }
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    if (error is UniSdkFailure && error.errorCode in setOf(
                            UniSdkErrorCode.SESSION_INVALID,
                            UniSdkErrorCode.PASSWORD_INVALID,
                            UniSdkErrorCode.AUTH_INVALID_CREDENTIALS,
                            UniSdkErrorCode.SESSION_EXPIRED_LOGIN_AGAIN,
                        )) throw error
                    firstError = error
                    null
                }
            }
            ?.let { payload -> extractObjects(payload) }
            .orEmpty()

    val stuId = user.stuId
    if (stuId == null) {
        if (!librettoLoaded && firstError != null) throw firstError
        return librettoItems.takeIf { it.isNotEmpty() }?.let { JsonArray(it) }
    }

    val plansPayload =
        try {
            getAcademicJson(
                endpointTemplate = ApiConfig.studyPlanMetadataEndpoint,
                user = user,
                pathParams = mapOf("stuId" to stuId),
            )
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (error is UniSdkFailure && error.errorCode in setOf(
                    UniSdkErrorCode.SESSION_INVALID,
                    UniSdkErrorCode.PASSWORD_INVALID,
                    UniSdkErrorCode.AUTH_INVALID_CREDENTIALS,
                    UniSdkErrorCode.SESSION_EXPIRED_LOGIN_AGAIN,
                )) throw error
            if (firstError == null) firstError = error
            null
        }
            ?: run {
                val errorToThrow = firstError
                if (!librettoLoaded && errorToThrow != null) throw errorToThrow
                return librettoItems.takeIf { it.isNotEmpty() }?.let {
                    JsonArray(it)
                }
            }

    val plans = extractObjects(plansPayload)
    val selectedPlan =
        selectPreferredStudyPlan(plans)
            ?: return librettoItems.takeIf { it.isNotEmpty() }?.let {
                JsonArray(it)
            }
                ?: plansPayload

    val pianoId =
        selectedPlan.firstString("id", "pianoId")
            ?: return librettoItems.takeIf { it.isNotEmpty() }?.let {
                JsonArray(it)
            }
                ?: plansPayload

    val planPayload =
        loadOptionalAcademicFeature(
            user = user,
            endpointTemplate = ApiConfig.completeStudyPlanEndpoint,
            pathParams =
                mapOf(
                    "stuId" to stuId,
                    "pianoId" to pianoId,
                ),
        )
            ?: return librettoItems.takeIf { it.isNotEmpty() }?.let {
                JsonArray(it)
            }
                ?: plansPayload

    val planItems = extractStudyPlanActivityItems(planPayload)

    if (planItems.isEmpty()) {
        return librettoItems.takeIf { it.isNotEmpty() }?.let { JsonArray(it) }
            ?: planPayload
    }
    if (librettoItems.isEmpty()) {
        return JsonArray(planItems)
    }
    return JsonArray(mergeStudyPlanItems(librettoItems, planItems))
}

internal fun selectPreferredStudyPlan(plans: List<JsonObject>): JsonObject? {
    val sorted = plans.sortedByDescending { it.firstInt("id", "pianoId") ?: 0 }
    return sorted.firstOrNull { plan ->
        val rawStatus =
            plan.objectOrNull("stato")?.firstString("value", "description", "label")
                ?: plan.firstString("statoPiano", "status", "stato")
        rawStatus
            ?.trim()
            ?.lowercase()
            ?.let { status ->
                status == "a" ||
                    status.contains("approv") ||
                    status.contains("attiv") ||
                    status.contains("definit")
            } == true
    }
        ?: sorted.firstOrNull()
}

internal fun UniBackendEngine.extractStudyPlanActivityItems(
    planPayload: JsonElement?,
): List<JsonObject> {
    val activityKeys = listOf(
        "attivita",
        "attivitaDidattiche",
        "righe",
        "items",
        "elenco",
    )
    fun extractFromObject(obj: JsonObject): List<JsonObject> {
        val activityArray = activityKeys.firstNotNullOfOrNull { key ->
            obj[key] as? JsonArray
        }
        if (activityArray != null) {
            return activityArray.mapNotNull { it as? JsonObject }
        }
        // If this is a root study-plan metadata/header object (has pianoId/statoPiano but no course keys),
        // do not treat the header object itself as a course activity.
        val hasCourseIdentity = obj.firstString(
            "adDes",
            "adsceId",
            "ADSCE_ID",
            "adId",
            "AD_ID",
            "adCod",
            "idRigaLibretto",
            "insegnamento",
        ) != null || obj.objectOrNull("chiaveADContestualizzata") != null
        val isPlanHeader = obj.firstString("pianoId", "statoPiano", "dataApprovazione") != null && !hasCourseIdentity
        return if (isPlanHeader) emptyList() else listOf(obj)
    }

    return when (planPayload) {
        is JsonObject -> extractFromObject(planPayload)
        is JsonArray -> planPayload.mapNotNull { it as? JsonObject }.flatMap(::extractFromObject)
        else -> extractObjects(planPayload)
    }
}

private suspend fun UniBackendEngine.loadOptionalAcademicFeature(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? =
    optionalRemoteValue {
        getAcademicJson(
            endpointTemplate = endpointTemplate,
            user = user,
            pathParams = pathParams,
            queryParams = queryParams,
        )
    }

private fun UniBackendEngine.mergeStudyPlanItems(
    librettoItems: List<JsonObject>,
    planItems: List<JsonObject>,
): List<JsonObject> {
    val merged = mutableListOf<JsonObject>()
    val seenKeys = mutableSetOf<String>()

    librettoItems.forEachIndexed { index, item ->
        val key = studyPlanItemKey(item, index)
        if (seenKeys.add(key)) {
            merged += item
        }
    }
    planItems.forEachIndexed { index, item ->
        val key = studyPlanItemKey(item, index + librettoItems.size)
        if (seenKeys.add(key)) {
            merged += item
        }
    }
    return merged
}

private fun UniBackendEngine.studyPlanItemKey(item: JsonObject, index: Int): String {
    val canonicalTitle =
        item.firstString(
            "adDes",
            "description",
            "des",
            "nome",
            "name",
            "insegnamento",
        )
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adDes", "des", "name")
    if (!canonicalTitle.isNullOrBlank()) {
        val normalizedTitle =
            canonicalTitle.trim().lowercase().replace("\\s+".toRegex(), " ")
        val cfu = extractActivityCfu(item)
        val year =
            item.firstString("annoCorso", "year")?.trim()?.takeIf {
                it.isNotBlank()
            }
                ?: "-"
        val category =
            item.firstString(
                "ambitoDes",
                "ambito",
                "tipoAttivitaDes",
                "tipoAttivita",
                "tafDes",
                "taf",
                "gruppoDes",
                "gruppo",
                "settore",
            )
                ?: item.objectOrNull("chiaveADContestualizzata")
                    ?.firstString(
                        "ambitoDes",
                        "ambito",
                        "tipoAttivitaDes",
                        "tipoAttivita",
                        "tafDes",
                        "taf",
                        "gruppoDes",
                        "gruppo",
                        "settore",
                    )
        val normalizedCategory =
            category?.trim()?.lowercase()?.replace("\\s+".toRegex(), " ") ?: "-"
        return "study:$normalizedTitle|cfu:${cfu ?: -1}|year:$year|cat:$normalizedCategory"
    }

    return item.firstString("adId", "adCod", "adsceId", "code", "id")
        ?: item.objectOrNull("chiaveADContestualizzata")
            ?.firstString("adId", "adCod", "adsceId", "code", "id")
        ?: "idx:$index"
}

internal fun UniBackendEngine.extractStudyPlanCourses(
    payload: JsonElement?,
): List<StudyPlanCourse> {
    val rawItems =
        extractObjects(payload).mapIndexedNotNull { _, item ->
            val title =
                item.firstString(
                    "adDes",
                    "description",
                    "des",
                    "nome",
                    "name",
                    "insegnamento",
                )
                    ?: item.objectOrNull("chiaveADContestualizzata")
                        ?.firstString("adDes", "des")
            if (title.isNullOrBlank()) {
                return@mapIndexedNotNull null
            }

            val esito = item.objectOrNull("esito") ?: item.objectOrNull("ESITO")
            val voto =
                item.firstInt("rating", "voto", "VOTO")
                    ?: esito?.firstInt("voto", "rating", "VOTO")
            val hasLode =
                (item.firstBoolean("lode", "lodeFlg") == true) ||
                    (esito?.firstBoolean("lode", "lodeFlg") == true) ||
                    (item.firstInt("lode", "lodeFlg", "LODE", "LODE_FLG") == 1) ||
                    (esito?.firstInt("lodeFlg", "lode", "LODE_FLG", "LODE") == 1)
            val giudizioRaw =
                item.firstString(
                    "judgement",
                    "tipoGiudCod",
                    "tipoGiudizio",
                    "giudizio",
                    "TIPO_GIUD_COD",
                )
                    ?: esito?.firstString(
                        "tipoGiudCod",
                        "tipoGiudizio",
                        "giudizio",
                        "TIPO_GIUD_COD",
                    )
            val giudizio = giudizioRaw?.trim()?.takeIf { it.isNotBlank() }
            val stato =
                item.firstString(
                    "state",
                    "statoDes",
                    "stato",
                    "status",
                    "desStatus",
                    "desStato",
                    "STATO",
                    "DES_STATO",
                )
                    ?: item.objectOrNull("stato")
                        ?.firstString(
                            "value",
                            "description",
                            "label",
                        )
                    ?: item.objectOrNull("statoAdsce")
                        ?.firstString(
                            "value",
                            "description",
                            "label",
                        )
            val valutazione =
                item.firstString("evaluation")
                    ?: esito?.objectOrNull("modValCod")
                        ?.firstString(
                            "value",
                            "description",
                            "label",
                        )
                    ?: esito?.firstString(
                        "modValCod",
                        "modValDes",
                        "MOD_VAL_COD",
                    )

            val normalizedState = stato?.trim()?.uppercase()
            val normalizedEvaluation = valutazione?.trim()?.uppercase()
            val normalizedJudgement = giudizio?.trim()?.uppercase()
            val judgementLabel =
                when (normalizedJudgement) {
                    "SUP", "IDO" -> "Idoneo"
                    else -> giudizio
                }
            val passedWithRating =
                voto != null &&
                    voto in 18..30 &&
                    (normalizedEvaluation == null ||
                        normalizedEvaluation == "V" ||
                        normalizedState == "S")
            val passedWithJudgement =
                isPositiveJudgement(giudizio) &&
                    (normalizedEvaluation == null ||
                        normalizedEvaluation == "G" ||
                        normalizedState == "S")
            val passedWithState = isPassedActivity(item)
            val subtitle =
                when {
                    passedWithRating && hasLode ->
                        "Superato $voto/30 e lode"

                    passedWithRating -> "Superato $voto/30"
                    passedWithJudgement -> judgementLabel ?: "Superato"
                    passedWithState -> "Superato"
                    else -> "Da sostenere"
                }

            val syllabusRefId =
                item.firstString(
                    "adsceId",
                    "ADSCE_ID",
                    "adId",
                    "AD_ID",
                    "idRigaLibretto",
                    "adCod",
                )
                    ?: item.objectOrNull("chiaveADContestualizzata")
                        ?.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adId",
                            "AD_ID",
                            "adCod",
                            "id",
                        )

            val cfu = extractActivityCfu(item)
            val year = item.firstString("annoCorso", "year")
            val category =
                item.firstString(
                    "ambitoDes",
                    "ambito",
                    "tipoAttivitaDes",
                    "tipoAttivita",
                    "tafDes",
                    "taf",
                    "gruppoDes",
                    "gruppo",
                    "settore",
                )
                    ?: item.objectOrNull("chiaveADContestualizzata")
                        ?.firstString(
                            "ambitoDes",
                            "ambito",
                            "tipoAttivitaDes",
                            "tipoAttivita",
                            "tafDes",
                            "taf",
                            "gruppoDes",
                            "gruppo",
                            "settore",
                        )
            val date =
                normalizeDate(
                    item.firstString("examDate", "formattedDate", "date")
                        ?: esito?.firstString("dataEsa"),
                )
            val detail =
                listOfNotNull(
                    category?.takeIf { it.isNotBlank() }?.let {
                        "Categoria $it"
                    },
                    cfu?.takeIf { it > 0 }?.let { "CFU $it" },
                    year?.takeIf { it.isNotBlank() }?.let {
                        "Anno $it"
                    },
                    date?.takeIf { it.isNotBlank() },
                )
                    .joinToString(" | ")
                    .ifBlank { null }

            val adId =
                item.firstString("adId", "AD_ID", "ad_id")
                    ?: item.objectOrNull("chiaveADContestualizzata")
                        ?.firstString("adId", "AD_ID", "ad_id")
            val courseCode =
                item.firstString("code", "adCod", "AD_COD", "ad_cod", "codice")
                    ?: item.objectOrNull("chiaveADContestualizzata")
                        ?.firstString("code", "adCod", "AD_COD", "ad_cod", "codice")

            StudyPlanCandidateItem(
                course =
                    StudyPlanCourse(
                        title = title,
                        cfu = cfu,
                        year = year?.filter(Char::isDigit)?.toIntOrNull(),
                        completed = passedWithRating || passedWithJudgement || passedWithState,
                        adsceId = syllabusRefId,
                        category = category,
                        completionDate = date,
                        adId = adId,
                        code = courseCode,
                    ),
                subtitle = subtitle,
                detail = detail,
            )
        }
    if (rawItems.isEmpty()) {
        return extractFallbackStudyPlanCourses(payload)
    }

    return rawItems
        .groupBy { studyPlanCandidateKey(it) }
        .values
        .map { group -> mergeStudyPlanCandidateGroup(group) }
        .sortedBy { it.title.lowercase() }
}

private fun studyPlanCandidateKey(item: StudyPlanCandidateItem): String {
    val normalizedTitle = item.course.title.trim().lowercase().replace("\\s+".toRegex(), " ")
    return normalizedTitle.ifBlank {
        item.course.adsceId?.trim()?.lowercase().orEmpty()
    }
}

private fun mergeStudyPlanCandidateGroup(items: List<StudyPlanCandidateItem>): StudyPlanCourse {
    val best = chooseBestStudyPlanCandidate(items).course
    val cfu = best.cfu?.takeIf { it > 0 }
        ?: items.firstNotNullOfOrNull { it.course.cfu?.takeIf { value -> value > 0 } }
    val year = best.year?.takeIf { it > 0 }
        ?: items.firstNotNullOfOrNull { it.course.year?.takeIf { value -> value > 0 } }
    val completed = items.any { it.course.completed }
    val adsceId = best.adsceId?.trim()?.takeIf(String::isNotBlank)
        ?: items.firstNotNullOfOrNull { it.course.adsceId?.trim()?.takeIf(String::isNotBlank) }
    val category = best.category?.trim()?.takeIf(String::isNotBlank)
        ?: items.firstNotNullOfOrNull { it.course.category?.trim()?.takeIf(String::isNotBlank) }
    val completionDate = best.completionDate?.trim()?.takeIf { it.isNotBlank() && it != "-" }
        ?: items.firstNotNullOfOrNull {
            it.course.completionDate?.trim()?.takeIf { date -> date.isNotBlank() && date != "-" }
        }
    val adId = best.adId?.trim()?.takeIf(String::isNotBlank)
        ?: items.firstNotNullOfOrNull { it.course.adId?.trim()?.takeIf(String::isNotBlank) }
    val code = best.code?.trim()?.takeIf(String::isNotBlank)
        ?: items.firstNotNullOfOrNull { it.course.code?.trim()?.takeIf(String::isNotBlank) }
    return StudyPlanCourse(
        title = best.title,
        cfu = cfu,
        year = year,
        completed = completed,
        adsceId = adsceId,
        category = category,
        completionDate = completionDate,
        adId = adId,
        code = code,
    )
}

private fun chooseBestStudyPlanCandidate(items: List<StudyPlanCandidateItem>): StudyPlanCandidateItem =
    items.maxByOrNull { item ->
        var score = 0
        if (!item.course.adsceId.isNullOrBlank()) {
            score += 25
        }
        val subtitle = item.subtitle.orEmpty().lowercase()
        if (subtitle.contains("superato") ||
            subtitle.contains("idone") ||
            subtitle.contains("sup") ||
            subtitle.contains("ido")
        ) {
            score += 100
        }
        if (Regex("\\b(3[0]|[12]\\d)\\b").containsMatchIn(item.subtitle.orEmpty())) {
            score += 30
        }
        if (!item.detail.isNullOrBlank()) {
            score += 10
            score += item.detail.length.coerceAtMost(30)
        }
        score
    }
        ?: items.first()

private fun UniBackendEngine.extractFallbackStudyPlanCourses(
    payload: JsonElement?,
): List<StudyPlanCourse> {
    val objects = extractObjects(payload)
    if (objects.isNotEmpty()) {
        return objects.mapIndexed { index, item ->
            StudyPlanCourse(title = extractFallbackCourseTitle(item, index))
        }
    }

    return when (payload) {
        is JsonArray ->
            payload.mapIndexedNotNull { index, item ->
                when (item) {
                    is JsonObject -> StudyPlanCourse(title = extractFallbackCourseTitle(item, index))
                    is JsonPrimitive ->
                        item.contentOrNull
                            ?.takeIf { it.isNotBlank() }
                            ?.let { value -> StudyPlanCourse(title = value) }

                    else -> null
                }
            }

        is JsonObject -> listOf(StudyPlanCourse(title = extractFallbackCourseTitle(payload, 0)))
        is JsonPrimitive ->
            payload.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { value -> listOf(StudyPlanCourse(title = value)) }
                .orEmpty()

        else -> emptyList()
    }
}

private fun extractFallbackCourseTitle(item: JsonObject, index: Int): String =
    item.firstString(
        "titolo",
        "title",
        "des",
        "description",
        "adDes",
        "nome",
        "name",
        "insegnamento",
        "materia",
        "subject",
        "course",
        "newsTitle",
        "oggetto",
        "messaggio",
        "message",
        "contenuto",
        "content",
        "descrizione",
        "desApp",
    )
        ?: "Elemento ${index + 1}"
