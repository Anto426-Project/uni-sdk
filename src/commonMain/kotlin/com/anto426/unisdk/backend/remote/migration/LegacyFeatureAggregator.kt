package com.anto426.unisdk.backend.remote.migration

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.backend.remote.cineca.*
import com.anto426.unisdk.backend.remote.auth.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.remote.professor.*
import com.anto426.unisdk.backend.remote.legacy.*
import com.anto426.unisdk.backend.logging.AppLog
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.CareerExamData
import com.anto426.unisdk.backend.model.ExamRoundBookingState
import com.anto426.unisdk.backend.model.ExamRoundData
import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.SurveyAnswerBodyDto
import com.anto426.unisdk.backend.model.SurveyAnswerOptionData
import com.anto426.unisdk.backend.model.SurveyFirstPageData
import com.anto426.unisdk.backend.model.SurveyPageData
import com.anto426.unisdk.backend.model.SurveyQuestionData
import com.anto426.unisdk.backend.model.SurveySaveRequest
import com.anto426.unisdk.transport.TransportBooking
import com.anto426.unisdk.backend.model.resolveExamRoundBookingState
import com.anto426.unisdk.platform.APP_CHANNEL_STABLE
import com.anto426.unisdk.platform.APP_TRACK_DEBUG
import com.anto426.unisdk.platform.APP_TRACK_RELEASE
import com.anto426.unisdk.platform.currentAppVersionName
import com.anto426.unisdk.platform.cachePushSessionToken
import com.anto426.unisdk.platform.currentDeviceAuthorizationUid
import com.anto426.unisdk.platform.currentDeviceModelName
import com.anto426.unisdk.platform.currentEpochMillis
import com.anto426.unisdk.platform.currentOsVersionLabel
import com.anto426.unisdk.platform.currentPushNotificationsToken
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.cookies.cookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.math.abs

internal suspend fun RemoteUniBackendServiceEngine.loadFeaturePayload(
    user: BackendUser,
    route: LegacyFeatureRoute,
): Pair<String, JsonElement?> {
    return when (route) {
        LegacyFeatureRoute.ATTENDANCE -> {
            val attendancePayload = loadAttendancePayload(user)
            if (attendancePayload != null) {
                "APP" to attendancePayload
            } else {
                "APP" to null
            }
        }

        LegacyFeatureRoute.AVERAGES -> {
            val matId = user.matId
            "CINECA" to
                    if (matId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate =
                                ApiConfig.gradeAveragesEndpoint,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
        }

        LegacyFeatureRoute.BY_COURSE -> {
            "CINECA" to
                    loadFeatureFromCineca(
                        user = user,
                        endpointTemplate = ApiConfig.offersEndpoint,
                    )
        }

        LegacyFeatureRoute.COURSE_DETAILS -> {
            val matId = user.matId
            "CINECA" to
                    if (matId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
        }

        LegacyFeatureRoute.CREDITS -> {
            "GITHUB" to loadGithubCreditsPayload()
        }

        LegacyFeatureRoute.EXAM_ROUNDS_SECTION -> {
            val matId = user.matId
            "CINECA" to
                    if (matId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate =
                                ApiConfig.examRoundsEndpoint,
                            pathParams = mapOf("matId" to matId),
                            queryParams =
                                mapOf(
                                    "q" to
                                            "APPELLI_PRENOTABILI_E_FUTURI"
                                ),
                        )
                    }
        }

        LegacyFeatureRoute.EXAM_STATISTICS -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.EXAM_STATISTICS)
        }

        LegacyFeatureRoute.PROFESSOR_DETAILS -> {
            "SYNC" to
                    loadFeatureFromSync(
                        user,
                        SyncServiceId.TEACHER_COURSES_OF_STUDY
                    )
        }

        LegacyFeatureRoute.PROFESSOR_EXAM_ROUND, LegacyFeatureRoute.PROFESSOR_EXAM_ROUNDS -> {
            "SYNC" to
                    loadFeatureFromSync(user, SyncServiceId.TEACHER_EXAM_ROUNDS)
        }

        LegacyFeatureRoute.REPORTS_SEARCH -> {
            "SYNC" to
                    loadFeatureFromSync(
                        user,
                        SyncServiceId.TEACHER_REPORT_SEARCH
                    )
        }

        LegacyFeatureRoute.SELECT_CAREER -> {
            val stuId = user.stuId
            "CINECA" to
                    if (stuId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate =
                                ApiConfig.studyPlanMetadataEndpoint,
                            pathParams = mapOf("stuId" to stuId),
                            queryParams = mapOf("order" to "-pianoId"),
                        )
                    }
        }

        LegacyFeatureRoute.STATISTICS -> {
            val matId = user.matId
            "CINECA" to
                    if (matId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate =
                                ApiConfig.gradeAveragesEndpoint,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
        }

        LegacyFeatureRoute.SUMMARY -> {
            val studyPlanPayload = loadStudyPlanSummaryPayload(user)
            if (studyPlanPayload != null) {
                "CINECA" to studyPlanPayload
            } else {
                val matId = user.matId
                "CINECA" to
                        if (matId == null) {
                            null
                        } else {
                            loadFeatureFromCineca(
                                user = user,
                                endpointTemplate =
                                    ApiConfig.academicRecordLinesEndpoint,
                                pathParams =
                                    mapOf("matId" to matId),
                            )
                        }
            }
        }

        LegacyFeatureRoute.SURVEY_COMPILATION,
        LegacyFeatureRoute.SURVEY_FIRST_QUESTION_PAGE,
        LegacyFeatureRoute.SURVEY_LIST -> {
            "SYNC" to loadSurveyPayload(user)
        }

        LegacyFeatureRoute.TEACHINGS -> {
            "SYNC" to
                    loadFeatureFromSync(
                        user,
                        if (user.currentCareerSession().isProfessor) {
                            SyncServiceId.TEACHER_TEACHINGS
                        } else {
                            SyncServiceId.TEACHING_MATERIAL
                        },
                    )
        }

        LegacyFeatureRoute.THESIS, LegacyFeatureRoute.THESIS_DETAILS -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.TEACHER_THESIS)
        }

        LegacyFeatureRoute.TIMETABLE -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.TIMETABLE)
        }

        LegacyFeatureRoute.NEWS -> {
            "SYNC" to loadNewsPayload(user)
        }

        LegacyFeatureRoute.NEWS_ITEM -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.NEWS)
        }

        LegacyFeatureRoute.CONTACT, LegacyFeatureRoute.CONTACTS -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.CONTACTS)
        }

        LegacyFeatureRoute.REMINDER -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.REMINDER)
        }

        LegacyFeatureRoute.TUTORIAL -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.NEWS_UNIVERSITY)
        }

        LegacyFeatureRoute.LOCK, LegacyFeatureRoute.PRIVACY, LegacyFeatureRoute.DISCONNECT -> {
            "STATIC" to null
        }

        LegacyFeatureRoute.CAREER,
        LegacyFeatureRoute.EXAM_ROUNDS,
        LegacyFeatureRoute.TAXES,
        LegacyFeatureRoute.TRANSPORT,
        LegacyFeatureRoute.CONNECTED_DEVICES,
        LegacyFeatureRoute.DETAILS,
        LegacyFeatureRoute.PREFERENCES,
        LegacyFeatureRoute.USER_DETAILS -> {
            "NATIVE" to null
        }
    }
}

internal suspend fun RemoteUniBackendServiceEngine.loadStudyPlanSummaryPayload(user: BackendUser): JsonElement? {
    val librettoItems =
        user.matId
            ?.let { matId ->
                loadFeatureFromCineca(
                    user = user,
                    endpointTemplate = ApiConfig.academicRecordLinesEndpoint,
                    pathParams = mapOf("matId" to matId),
                )
            }
            ?.let { payload -> extractObjects(payload) }
            .orEmpty()

    val stuId = user.stuId
    if (stuId == null) {
        return librettoItems.takeIf { it.isNotEmpty() }?.let { JsonArray(it) }
    }

    val plansPayload =
        loadFeatureFromCineca(
            user = user,
            endpointTemplate = ApiConfig.studyPlanMetadataEndpoint,
            pathParams = mapOf("stuId" to stuId),
            queryParams = mapOf("order" to "-pianoId"),
        )
            ?: return librettoItems.takeIf { it.isNotEmpty() }?.let {
                JsonArray(it)
            }

    val plans = extractObjects(plansPayload)
    val selectedPlan =
        plans
            .sortedByDescending { it.firstInt("id", "pianoId") ?: 0 }
            .firstOrNull { plan ->
                plan.firstString("statoPiano", "status", "stato")
                    ?.lowercase()
                    ?.let { status ->
                        status.contains("approv") ||
                                status.contains("attiv") ||
                                status.contains("definit")
                    } == true
            }
            ?: plans.firstOrNull()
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
        loadFeatureFromCineca(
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

    val planItems =
        when (planPayload) {
            is JsonObject -> {
                val activityArray =
                    listOf(
                        "attivita",
                        "attivitaDidattiche",
                        "items",
                        "elenco"
                    )
                        .firstNotNullOfOrNull { key ->
                            planPayload[key] as? JsonArray
                        }
                if (activityArray != null) {
                    activityArray.mapNotNull { it as? JsonObject }
                } else {
                    extractObjects(planPayload)
                }
            }

            else -> extractObjects(planPayload)
        }

    if (planItems.isEmpty()) {
        return librettoItems.takeIf { it.isNotEmpty() }?.let { JsonArray(it) }
            ?: planPayload
    }
    if (librettoItems.isEmpty()) {
        return JsonArray(planItems)
    }
    return JsonArray(mergeStudyPlanItems(librettoItems, planItems))
}

private fun RemoteUniBackendServiceEngine.mergeStudyPlanItems(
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

private fun RemoteUniBackendServiceEngine.studyPlanItemKey(item: JsonObject, index: Int): String {
    val canonicalTitle =
        item.firstString(
            "adDes",
            "description",
            "des",
            "nome",
            "name",
            "insegnamento"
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

private suspend fun RemoteUniBackendServiceEngine.loadFeatureFromSync(
    user: BackendUser,
    serviceId: Int,
    params: JsonElement = JsonNull,
): JsonElement? {
    return runCatching {
        getSyncJson(user = user, serviceId = serviceId, params = params)
    }
        .getOrNull()
}

private suspend fun RemoteUniBackendServiceEngine.loadFeatureFromCineca(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? {
    return runCatching {
        getCinecaJson(
            endpointTemplate = endpointTemplate,
            user = user,
            pathParams = pathParams,
            queryParams = queryParams,
        )
    }
        .getOrNull()
}

private suspend fun RemoteUniBackendServiceEngine.loadGithubCreditsPayload(): JsonElement? {
    val username = ApiConfig.creditsCreatorUsername
    val profile =
        getPublicJson("${ApiConfig.githubApiBase}/users/$username") ?: return null
    val repositories =
        getPublicJson(
            "${ApiConfig.githubApiBase}/users/$username/repos?sort=updated&per_page=6",
        )
            ?: JsonArray(emptyList())

    return buildJsonObject {
        put("profile", profile)
        put("repositories", repositories)
    }
}

internal suspend fun RemoteUniBackendServiceEngine.loadSurveyPayload(user: BackendUser): JsonElement? {
    val syncPayload =
        runCatching { loadFeatureFromSync(user, SyncServiceId.SURVEYS) }.getOrNull()

    val matId = user.matId
    val proxyListPayload =
        if (matId.isNullOrBlank()) {
            null
        } else {
            runCatching {
                getSurveyProxyJson(
                    user = user,
                    endpointTemplate =
                        ApiConfig.surveyListProxyEndpoint,
                    queryParams = mapOf("matId" to matId),
                )
            }
                .getOrNull()
        }
    val statusPayload =
        if (matId.isNullOrBlank()) {
            null
        } else {
            runCatching {
                loadFeatureFromCineca(
                    user = user,
                    endpointTemplate =
                        ApiConfig.surveyStatusEndpoint,
                    pathParams = mapOf("matId" to matId),
                    queryParams =
                        mapOf(
                            "questFilter" to "A",
                            "optionalFields" to
                                    "statoLink",
                            "fields" to
                                    "adsceId,statoLink",
                        ),
                )
            }
                .getOrNull()
        }

    if (syncPayload == null && proxyListPayload == null && statusPayload == null) {
        return null
    }

    return buildJsonObject {
        syncPayload?.let { put("syncSurveyPayload", it) }
        proxyListPayload?.let { put("proxySurveyPayload", it) }
        statusPayload?.let { put("surveyStatusPayload", it) }
    }
}

internal fun RemoteUniBackendServiceEngine.extractFeatureItems(
    payload: JsonElement?,
    route: LegacyFeatureRoute
): List<LegacyFeatureItem> {
    return when (route) {
        LegacyFeatureRoute.ATTENDANCE -> extractAttendanceItems(payload)
        LegacyFeatureRoute.CONTACT, LegacyFeatureRoute.CONTACTS -> extractContactItems(payload)
        LegacyFeatureRoute.NEWS, LegacyFeatureRoute.NEWS_ITEM -> extractNewsItems(payload)
        LegacyFeatureRoute.SURVEY_COMPILATION,
        LegacyFeatureRoute.SURVEY_FIRST_QUESTION_PAGE,
        LegacyFeatureRoute.SURVEY_LIST -> extractSurveyItems(payload)

        LegacyFeatureRoute.AVERAGES, LegacyFeatureRoute.STATISTICS -> extractAveragesItems(payload)
        LegacyFeatureRoute.CREDITS -> extractCreditsItems(payload)
        LegacyFeatureRoute.TEACHINGS -> extractProfessorTeachingsItems(payload)
        LegacyFeatureRoute.THESIS, LegacyFeatureRoute.THESIS_DETAILS -> extractProfessorThesisItems(payload)
        LegacyFeatureRoute.REPORTS_SEARCH -> extractProfessorReportsItems(payload)
        LegacyFeatureRoute.PROFESSOR_EXAM_ROUND, LegacyFeatureRoute.PROFESSOR_EXAM_ROUNDS ->
            extractProfessorExamRoundsItemsV2(payload)
        LegacyFeatureRoute.SUMMARY, LegacyFeatureRoute.SELECT_CAREER, LegacyFeatureRoute.EXAM_STATISTICS ->
            extractStudyPlanItems(payload)

        else -> extractGenericFeatureItems(payload)
    }
}

private fun RemoteUniBackendServiceEngine.extractSurveyItems(payload: JsonElement?): List<LegacyFeatureItem> {
    val root = payload as? JsonObject
    val surveyPayloads =
        if (root != null) {
            listOfNotNull(
                root.get("proxySurveyPayload"),
                root.get("syncSurveyPayload"),
            )
        } else {
            listOfNotNull(payload)
        }
    val statusPayload = root?.get("surveyStatusPayload")

    val statusByCourseId = mutableMapOf<String, JsonObject>()
    extractObjectsDeep(statusPayload).forEach { item ->
        val key =
            item.firstString("adsceId", "courseId", "adCod", "adId")
                ?: return@forEach
        statusByCourseId[key] = item
    }

    val candidates = mutableListOf<JsonObject>()

    surveyPayloads.forEach { surveyPayload ->
        extractObjectsDeep(surveyPayload).forEach { item ->
            val modules = item["modules"] as? JsonArray
            if (modules != null) {
                modules.mapNotNull { it as? JsonObject }.forEach { module ->
                    val merged =
                        JsonObject(
                            item.toMutableMap().apply {
                                putAll(module)
                                remove("modules")
                            }
                        )
                    candidates += merged
                }
            }

            val splitCourses = item["splitCourses"] as? JsonArray
            if (splitCourses != null) {
                splitCourses.mapNotNull { it as? JsonObject }.forEach { splitCourse ->
                    val merged =
                        JsonObject(
                            item.toMutableMap().apply {
                                putAll(splitCourse)
                                remove("splitCourses")
                            }
                        )
                    candidates += merged
                }
            }

            if (looksLikeSurveyItem(item)) {
                candidates += item
            }
        }
    }

    val items =
        candidates.distinctBy { surveyIdentityKey(it) }.mapIndexedNotNull { index,
                                                                            item ->
            val courseId =
                item.firstString("courseId", "adsceId", "adCod", "adId")
            val statusItem = courseId?.let { statusByCourseId[it] }

            // Keep only entries that can be matched against status endpoint
            // (legacy app
            // flow).
            if (statusItem == null) {
                return@mapIndexedNotNull null
            }

            val title =
                item.firstString(
                    "courseTitle",
                    "titolo",
                    "title",
                    "des",
                    "description",
                    "nome",
                    "name",
                    "questionario",
                    "survey",
                )
                    ?: "Questionario ${index + 1}"

            val tags = item.firstDelimitedString("tags", "tagList", "tag_list")
            if (tags.isNullOrBlank()) {
                return@mapIndexedNotNull null
            }

            val statoLink =
                statusItem.firstInt(
                    "statoLink",
                    "statusLink",
                    "stato_link"
                )
                    ?: item.firstInt(
                        "statoLink",
                        "statusLink",
                        "stato_link"
                    )
            val compiled =
                statusItem.firstBoolean("compiled", "compilato")
                    ?: statoLink?.let { it == 1 }
            val enabled =
                statusItem.firstBoolean("enabled", "abilitato")
                    ?: statoLink?.let { it != 0 } ?: false
            val isEnabled = enabled
            val isCompiled = compiled == true

            // Legacy app sorting rules:
            // available: tags && !compiled && enabled
            // filled: tags && compiled && enabled
            // locked: tags && !enabled
            val status =
                when {
                    !isEnabled -> "Bloccato"
                    isCompiled -> "Compilato"
                    else -> "Da compilare"
                }

            val studentId = item.firstString("studentId", "stuId", "idStudente")
            val userCompId = item.firstString("userCompId")
            val questCompId = item.firstString("questCompId")

            val module = item.firstString("module", "modulo", "moduleTitle", "moduloDes")
            val moduleNumber =
                item.firstString("moduleNumber", "moduleNo", "numeroModulo", "numModulo")
            val moduleDisplay =
                when {
                    !module.isNullOrBlank() && !moduleNumber.isNullOrBlank() &&
                        !module.contains(moduleNumber, ignoreCase = true) ->
                        "$module ($moduleNumber)"

                    !module.isNullOrBlank() -> module
                    !moduleNumber.isNullOrBlank() -> moduleNumber
                    else -> null
                }
            val professor = item.firstString("professor", "docente")
            val academicYear = item.firstString("academicYear", "aaId", "anno")

            val detail =
                listOfNotNull(
                    courseId.takeIf { it.isNotBlank() }?.let {
                        "Corso: $it"
                    },
                    moduleDisplay?.takeIf { it.isNotBlank() }?.let {
                        "Modulo: $it"
                    },
                    professor?.takeIf { it.isNotBlank() }?.let {
                        "Docente: $it"
                    },
                    academicYear
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "AA: $it" },
                    tags.takeIf { it.isNotBlank() }?.let {
                        "Tag: $it"
                    },
                    studentId?.takeIf { it.isNotBlank() }?.let {
                        "Studente: $it"
                    },
                    userCompId
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "UserComp: $it" },
                    questCompId
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "QuestComp: $it" },
                    item.firstString(
                        "descrizione",
                        "description",
                        "messaggio",
                        "message",
                    ),
                )
                    .joinToString(" | ")
                    .ifBlank { null }

            LegacyFeatureItem(
                title = title,
                subtitle = status,
                detail = detail,
                adsceId = courseId,
                code = item.firstString("adCod", "courseCode", "codice") ?: courseId,
                completed = isCompiled,
                enabled = isEnabled,
                tagList = tags,
                professor = professor,
            )
        }
    return if (items.isNotEmpty()) items else extractGenericFeatureItems(payload)
}

private fun RemoteUniBackendServiceEngine.looksLikeSurveyItem(item: JsonObject): Boolean {
    return item.firstString(
        "courseTitle",
        "questionario",
        "survey",
        "titolo",
        "title",
        "module",
        "modulo",
        "tagList",
    ) != null ||
            item.firstInt("statoLink", "statusLink", "stato_link") != null ||
            item.firstString("courseId", "adsceId", "adCod", "adId") != null
}

private fun RemoteUniBackendServiceEngine.surveyIdentityKey(item: JsonObject): String {
    return listOfNotNull(
        item.firstString("courseId", "adsceId", "id", "questionnaireId"),
        item.firstString("module", "modulo"),
        item.firstString("moduleNumber", "moduleNo", "numeroModulo", "numModulo"),
        item.firstString("professor", "docente"),
        item.firstString("tags"),
        item.firstDelimitedString("tagList", "tag_list"),
        item.firstString("userCompId"),
        item.firstString("questCompId"),
        item.firstString(
            "courseTitle",
            "title",
            "titolo",
            "questionario",
            "survey"
        ),
    )
        .joinToString("|")
        .ifBlank { item.toString() }
}

private fun RemoteUniBackendServiceEngine.extractAveragesItems(payload: JsonElement?): List<LegacyFeatureItem> {
    val source = extractObjects(payload).firstOrNull() ?: (payload as? JsonObject)
    if (source != null) {
        val items = mutableListOf<LegacyFeatureItem>()
        fun addMetric(label: String, vararg keys: String) {
            val value = source.firstString(*keys) ?: return
            items +=
                LegacyFeatureItem(
                    title = label,
                    subtitle = value,
                )
        }

        addMetric("Media ponderata", "mediaPonderata", "averageWeighted", "average")
        addMetric("Media aritmetica", "mediaAritmetica", "averageArithmetic")
        addMetric("CFU acquisiti", "cfuAcquisiti", "cfu", "totCfu", "crediti")
        addMetric("Base di laurea", "baseVotoLaurea", "baseLaurea", "votoLaurea")
        addMetric("Anno di corso", "annoCorso", "year", "currentYear")
        addMetric("Stato carriera", "statoCarriera", "stato", "careerStatus")

        if (items.isNotEmpty()) {
            return items
        }
    }
    return extractGenericFeatureItems(payload)
}

private fun RemoteUniBackendServiceEngine.extractCreditsItems(payload: JsonElement?): List<LegacyFeatureItem> {
    extractGithubCreditsItems(payload)?.let { githubItems ->
        if (githubItems.isNotEmpty()) {
            return githubItems
        }
    }

    val items =
        extractObjects(payload).mapIndexed { index, item ->
            val title =
                item.firstString(
                    "des",
                    "description",
                    "nome",
                    "name",
                    "tipo",
                    "TIPO",
                )
                    ?: "Ordinamento ${index + 1}"

            val cfuMin = item.firstInt("valoreMin", "minCfu")
            val cfuMax =
                item.firstInt(
                    "valoreMax",
                    "cfuTotali",
                    "totCfu",
                    "crediti",
                    "cfu"
                )
            val subtitle =
                when {
                    cfuMin != null &&
                            cfuMax != null &&
                            cfuMin != cfuMax -> "CFU $cfuMin-$cfuMax"

                    cfuMax != null -> "CFU $cfuMax"
                    cfuMin != null -> "CFU $cfuMin"
                    else -> null
                }
            val detail =
                item.firstString(
                    "ambito",
                    "tipoCreCode",
                    "aaOrd",
                    "annoRegolamento"
                )
                    ?: summarizeObject(item)

            LegacyFeatureItem(
                title = title,
                subtitle = subtitle,
                detail = detail,
                adsceId =
                    item.firstString(
                        "adsceId",
                        "ADSCE_ID",
                        "adId",
                        "AD_ID",
                        "idRigaLibretto",
                        "adCod",
                    )
                        ?: item.objectOrNull(
                            "chiaveADContestualizzata"
                        )
                            ?.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                                "adCod",
                                "id",
                            ),
            )
        }
    return if (items.isNotEmpty()) items else extractGenericFeatureItems(payload)
}

private fun RemoteUniBackendServiceEngine.extractGithubCreditsItems(payload: JsonElement?): List<LegacyFeatureItem>? {
    val root = payload as? JsonObject ?: return null
    val profile = root.objectOrNull("profile") ?: return null
    val repositories =
        (root["repositories"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()

    val name =
        profile.firstString("name")
            ?: profile.firstString("login") ?: ApiConfig.creditsCreatorUsername
    val login = profile.firstString("login") ?: ApiConfig.creditsCreatorUsername
    val bio = profile.firstString("bio")
    val avatarUrl = profile.firstString("avatar_url")
    val profileUrl = profile.firstString("html_url")
    val location = profile.firstString("location")
    val company = profile.firstString("company")
    val blog = profile.firstString("blog")

    val followerCount = profile.firstInt("followers") ?: 0
    val followingCount = profile.firstInt("following") ?: 0
    val publicRepoCount = profile.firstInt("public_repos") ?: repositories.size
    val publicGistCount = profile.firstInt("public_gists") ?: 0

    val creatorDetail =
        buildList {
            if (!avatarUrl.isNullOrBlank()) add("avatarUrl=$avatarUrl")
            if (!profileUrl.isNullOrBlank())
                add("profileUrl=$profileUrl")
            if (!bio.isNullOrBlank()) add("bio=$bio")
            if (!location.isNullOrBlank()) add("location=$location")
            if (!company.isNullOrBlank()) add("company=$company")
            if (!blog.isNullOrBlank()) add("blog=$blog")
        }
            .joinToString("\n")

    val items = mutableListOf<LegacyFeatureItem>()
    items +=
        LegacyFeatureItem(
            title = name,
            subtitle = "@$login",
            detail = creatorDetail.ifBlank { null },
        )
    items +=
        LegacyFeatureItem(
            title = "Attivita GitHub",
            subtitle = "$followerCount follower - $followingCount following",
            detail =
                "Repository pubblici: $publicRepoCount\nGist pubblici: $publicGistCount",
        )

    repositories.take(4).forEach { repo ->
        val repoName = repo.firstString("name") ?: return@forEach
        val language = repo.firstString("language")
        val stars = repo.firstInt("stargazers_count") ?: 0
        val forks = repo.firstInt("forks_count") ?: 0
        val repoSubtitleParts = buildList {
            if (!language.isNullOrBlank()) add(language)
            add("Star $stars")
            add("Fork $forks")
        }
        val repoDescription = repo.firstString("description")
        val repoUrl = repo.firstString("html_url")
        val repoDetail =
            listOfNotNull(
                repoDescription,
                repoUrl?.takeIf { it.isNotBlank() }?.let {
                    "repoUrl=$it"
                },
            )
                .joinToString("\n")
                .ifBlank { null }

        items +=
            LegacyFeatureItem(
                title = repoName,
                subtitle = repoSubtitleParts.joinToString(" - "),
                detail = repoDetail,
            )
    }

    return items
}

private fun RemoteUniBackendServiceEngine.extractStudyPlanItems(payload: JsonElement?): List<LegacyFeatureItem> {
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
            val lode =
                item.firstInt("lode", "lodeFlg", "LODE", "LODE_FLG")
                    ?: esito?.firstInt(
                        "lodeFlg",
                        "lode",
                        "LODE_FLG",
                        "LODE"
                    )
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
                            "label"
                        )
                    ?: item.objectOrNull("statoAdsce")
                        ?.firstString(
                            "value",
                            "description",
                            "label"
                        )
            val valutazione =
                item.firstString("evaluation")
                    ?: esito?.objectOrNull("modValCod")
                        ?.firstString(
                            "value",
                            "description",
                            "label"
                        )
                    ?: esito?.firstString(
                        "modValCod",
                        "modValDes",
                        "MOD_VAL_COD"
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
                    passedWithRating && lode == 1 ->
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
                    esito?.firstString("dataEsa")
                        ?: item.firstString("formattedDate", "date")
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

            LegacyFeatureItem(
                title = title,
                subtitle = subtitle,
                detail = detail,
                adsceId = syllabusRefId,
                cfu = cfu,
                year = year?.filter(Char::isDigit)?.toIntOrNull(),
                completed = passedWithRating || passedWithJudgement || passedWithState,
                category = category,
                date = date,
            )
        }
    if (rawItems.isEmpty()) {
        return extractGenericFeatureItems(payload)
    }

    return rawItems
        .groupBy { studyPlanFeatureItemKey(it) }
        .values
        .map { group -> chooseBestStudyPlanFeatureItem(group) }
        .sortedBy { it.title.lowercase() }
}

private fun RemoteUniBackendServiceEngine.studyPlanFeatureItemKey(item: LegacyFeatureItem): String {
    val normalizedTitle = item.title.trim().lowercase().replace("\\s+".toRegex(), " ")
    val cfu =
        Regex("CFU\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(item.detail.orEmpty())
            ?.groupValues
            ?.getOrNull(1)
            ?: "-"
    val year =
        Regex("Anno\\s*([^|]+)", RegexOption.IGNORE_CASE)
            .find(item.detail.orEmpty())
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "-"
    return "$normalizedTitle|cfu:$cfu|year:$year"
}

private fun RemoteUniBackendServiceEngine.chooseBestStudyPlanFeatureItem(items: List<LegacyFeatureItem>): LegacyFeatureItem {
    return items.maxByOrNull { item ->
        var score = 0
        if (!item.adsceId.isNullOrBlank()) {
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
        if (Regex("\\b(3[0]|[12]\\d)\\b").containsMatchIn(item.subtitle.orEmpty())
        ) {
            score += 30
        }
        if (!item.detail.isNullOrBlank()) {
            score += 10
            score += item.detail.length.coerceAtMost(30)
        }
        score
    }
        ?: items.first()
}

internal fun RemoteUniBackendServiceEngine.extractGenericFeatureItems(payload: JsonElement?): List<LegacyFeatureItem> {
    val objects = extractObjects(payload)
    if (objects.isNotEmpty()) {
        return objects.mapIndexed { index, item -> buildFeatureItem(item, index) }
    }

    return when (payload) {
        is JsonArray ->
            payload.mapIndexedNotNull { index, item ->
                when (item) {
                    is JsonObject -> buildFeatureItem(item, index)
                    is JsonPrimitive ->
                        item.contentOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { value ->
                                LegacyFeatureItem(
                                    title = value
                                )
                            }

                    else -> null
                }
            }

        is JsonObject -> listOf(buildFeatureItem(payload, 0))
        is JsonPrimitive ->
            payload.contentOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { value -> listOf(LegacyFeatureItem(title = value)) }
                .orEmpty()

        else -> emptyList()
    }
}

private fun RemoteUniBackendServiceEngine.buildFeatureItem(
    item: JsonObject,
    index: Int
): LegacyFeatureItem {
    val title =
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

    val subtitle =
        item.firstString(
            "sottotitolo",
            "subtitle",
            "stato",
            "status",
            "desStatus",
            "data",
            "date",
            "dataPubblicazione",
            "dataInizioApp",
            "oraEsa",
            "formattedDate",
            "ultimo_accesso",
            "lastLogin",
            "email_utente",
        )

    val detail =
        item.firstString(
            "testo",
            "text",
            "contenuto",
            "content",
            "message",
            "messaggio",
            "detail",
            "email",
            "email_utente",
            "indirizzo",
            "address",
            "struttura",
            "structure",
            "tel1",
            "tel2",
            "tel3",
            "tel4",
            "aula",
            "room",
            "model",
            "device",
        )
            ?: summarizeObject(item)

    return LegacyFeatureItem(
        title = title,
        subtitle = subtitle,
        detail = detail,
    )
}

private fun RemoteUniBackendServiceEngine.summarizeObject(item: JsonObject): String? {
    val ignoredKeys = setOf("id", "ids", "uuid", "token", "password", "pass")
    val preview =
        item.entries
            .asSequence()
            .filter { (key, _) -> key !in ignoredKeys }
            .mapNotNull { (key, value) ->
                val rendered =
                    when (value) {
                        is JsonPrimitive ->
                            value.contentOrNull()

                        is JsonObject ->
                            value.firstString(
                                "value",
                                "description",
                                "label",
                                "name"
                            )

                        else -> null
                    }
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && it != "null" }
                if (rendered == null) null else "$key: $rendered"
            }
            .take(3)
            .toList()
            .joinToString(" | ")
    return preview.takeIf { it.isNotBlank() }
}
