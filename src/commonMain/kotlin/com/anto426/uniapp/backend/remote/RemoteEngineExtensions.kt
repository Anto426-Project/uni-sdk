package com.anto426.uniapp.backend

import com.anto426.uniapp.backend.logging.AppLog
import com.anto426.uniapp.backend.model.AppRoute
import com.anto426.uniapp.backend.model.BackendUser
import com.anto426.uniapp.backend.model.CareerExamData
import com.anto426.uniapp.backend.model.ExamRoundBookingState
import com.anto426.uniapp.backend.model.ExamRoundData
import com.anto426.uniapp.backend.model.FeatureItemData
import com.anto426.uniapp.backend.model.LoginCareerOption
import com.anto426.uniapp.backend.model.SurveyAnswerBodyDto
import com.anto426.uniapp.backend.model.SurveyAnswerOptionData
import com.anto426.uniapp.backend.model.SurveyFirstPageData
import com.anto426.uniapp.backend.model.SurveyPageData
import com.anto426.uniapp.backend.model.SurveyQuestionData
import com.anto426.uniapp.backend.model.SurveySaveRequest
import com.anto426.uniapp.backend.model.TransportBooking
import com.anto426.uniapp.backend.model.resolveExamRoundBookingState
import com.anto426.uniapp.platform.APP_CHANNEL_STABLE
import com.anto426.uniapp.platform.APP_TRACK_DEBUG
import com.anto426.uniapp.platform.APP_TRACK_RELEASE
import com.anto426.uniapp.platform.currentAppVersionName
import com.anto426.uniapp.platform.cachePushSessionToken
import com.anto426.uniapp.platform.currentDeviceAuthorizationUid
import com.anto426.uniapp.platform.currentDeviceModelName
import com.anto426.uniapp.platform.currentEpochMillis
import com.anto426.uniapp.platform.currentOsVersionLabel
import com.anto426.uniapp.platform.currentPushNotificationsToken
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
import uniapp.composeapp.generated.resources.Res
import uniapp.composeapp.generated.resources.StringResource
import uniapp.composeapp.generated.resources.getString
import uniapp.composeapp.generated.resources.backend_content_not_available
import uniapp.composeapp.generated.resources.backend_login_failed_check_credentials
import uniapp.composeapp.generated.resources.backend_login_failed_http
import uniapp.composeapp.generated.resources.backend_moodle_no_data
import uniapp.composeapp.generated.resources.backend_survey_page_not_found
import uniapp.composeapp.generated.resources.backend_sync_error
import uniapp.composeapp.generated.resources.backend_token_session_not_available
import uniapp.composeapp.generated.resources.backend_transport_booking_error_http
import uniapp.composeapp.generated.resources.backend_transport_session_expired_login_again
import uniapp.composeapp.generated.resources.backend_transport_session_expired_retry
import uniapp.composeapp.generated.resources.backend_update_cineca_error
import uniapp.composeapp.generated.resources.backend_update_survey_proxy_error
import kotlin.io.encoding.Base64
import kotlin.math.abs

private const val TRANSPORT_SID_SESSION_PREFIX = "__transport_sid_home__:"

internal fun RemoteUniBackendServiceEngine.buildExamBookingPayloadCandidates(
    token: String,
    password: String,
    matId: String,
    cdsId: String,
    adId: String,
    appId: String,
    adsceId: String,
): List<JsonObject> {
    val exactWebPayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("matId", matId)
        put("cds_id", cdsId)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
    }
    val camelCasePayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("matId", matId)
        put("cdsId", cdsId)
        put("adId", adId)
        put("appId", appId)
        put("adsceId", adsceId)
    }
    val snakeCasePayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("mat_id", matId)
        put("cds_id", cdsId)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
    }
    val legacyIdPayload = buildJsonObject {
        put("token", token)
        put("pass", password)
        put("idMat", matId)
        put("idCds", cdsId)
        put("idAd", adId)
        put("idAppello", appId)
        put("idAdsce", adsceId)
    }
    return listOf(exactWebPayload, camelCasePayload, snakeCasePayload, legacyIdPayload)
}

internal fun RemoteUniBackendServiceEngine.buildExamCancellationPayloadCandidates(
    token: String,
    matId: String,
    cdsId: String,
    adId: String,
    appId: String,
    adsceId: String,
    position: String?,
): List<JsonObject> {
    val exactAppPayload = buildJsonObject {
        put("token", token)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
        put("matId", matId)
    }
    val exactAppPayloadWithCds = buildJsonObject {
        put("token", token)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
        put("cds_id", cdsId)
        put("matId", matId)
    }
    val camelCasePayload = buildJsonObject {
        put("token", token)
        put("adId", adId)
        put("appId", appId)
        put("adsceId", adsceId)
        put("cdsId", cdsId)
        put("matId", matId)
    }
    val snakeCasePayload = buildJsonObject {
        put("token", token)
        put("ad_id", adId)
        put("app_id", appId)
        put("adsce_id", adsceId)
        put("cds_id", cdsId)
        put("mat_id", matId)
    }
    val legacyIdPayload = buildJsonObject {
        put("token", token)
        put("idAd", adId)
        put("idAppello", appId)
        put("idAdsce", adsceId)
        put("idCds", cdsId)
        put("idMat", matId)
    }
    val basePayloads =
        listOf(
            exactAppPayload,
            exactAppPayloadWithCds,
            camelCasePayload,
            snakeCasePayload,
            legacyIdPayload,
        )

    fun JsonObject.withPositionFields(): JsonObject =
        JsonObject(
            toMutableMap().apply {
                position?.takeIf { it.isNotBlank() }?.let { value ->
                    put("posizApp", JsonPrimitive(value))
                    put("position", JsonPrimitive(value))
                }
            }
        )

    return (basePayloads + basePayloads.map { payload -> payload.withPositionFields() })
        .distinctBy { payload -> payload.toString() }
}

internal suspend fun RemoteUniBackendServiceEngine.resolveBookableExamRound(
    user: BackendUser,
    round: ExamRoundData,
): ExamRoundData? {
    val matId = user.matId ?: return null
    val payload =
        runCatching {
            getCinecaJson(
                endpointTemplate = ApiConfig.examRoundsEndpoint,
                user = user,
                pathParams = mapOf("matId" to matId),
                queryParams =
                    mapOf(
                        "q" to
                                "APPELLI_PRENOTABILI_E_FUTURI"
                    ),
            )
        }
            .getOrNull()
            ?: return null

    return extractObjects(payload)
        .mapNotNull { item ->
            toExamRound(
                item = item,
                booked = false,
                fallbackCdsId = user.cdsId,
            )
        }
        .firstOrNull { candidate -> matchesExamRound(candidate, round) }
}

internal fun RemoteUniBackendServiceEngine.matchesExamRound(
    a: ExamRoundData,
    b: ExamRoundData
): Boolean {
    if (!a.appId.isNullOrBlank() && !b.appId.isNullOrBlank()) {
        return a.appId == b.appId
    }
    val normalizedA = a.courseName.trim().lowercase()
    val normalizedB = b.courseName.trim().lowercase()
    if (normalizedA != normalizedB) {
        return false
    }
    return a.dateTime.trim() == b.dateTime.trim()
}

internal fun RemoteUniBackendServiceEngine.isBookingSuccessfulPayload(
    payload: JsonElement?,
    message: String?
): Boolean {
    if (isAlreadyBookedMessage(message)) {
        return true
    }
    val root = payload as? JsonObject
    val explicitSuccess = root?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess != null) {
        return explicitSuccess
    }

    val explicitCode = root?.firstInt("codice", "code", "status")
    if (explicitCode != null && explicitCode < 0) {
        return false
    }

    if (!message.isNullOrBlank()) {
        val normalized = message.lowercase()
        if (normalized.contains("erro")) {
            return false
        }
        if (normalized.contains("impossib")) {
            return false
        }
        if (normalized.contains("mancant")) {
            return false
        }
        if (normalized.contains("invalid")) {
            return false
        }
        if (normalized.contains("non ")) {
            return false
        }
        if (normalized.contains("success") || normalized.contains("effettuat")) {
            return true
        }
    }

    val hasErrorField = root?.firstString("error", "errore")?.isNotBlank() == true
    return !hasErrorField
}

internal fun RemoteUniBackendServiceEngine.isCancellationSuccessfulPayload(
    payload: JsonElement?,
    message: String?
): Boolean {
    val root = payload as? JsonObject
    val explicitSuccess = root?.firstBoolean("success", "ok", "esito")
    if (explicitSuccess != null) {
        return explicitSuccess
    }

    val explicitCode = root?.firstInt("codice", "code", "status")
    if (explicitCode != null && explicitCode < 0) {
        return false
    }

    if (!message.isNullOrBlank()) {
        val normalized = message.lowercase()
        if (normalized.contains("erro") ||
            normalized.contains("impossib") ||
            normalized.contains("mancant") ||
            normalized.contains("invalid") ||
            normalized.contains("fail") ||
            normalized == "ko" ||
            normalized.contains("non ")
        ) {
            return false
        }
        if (normalized.contains("cancell") ||
            normalized.contains("annull") ||
            normalized.contains("elimin") ||
            normalized.contains("success")
        ) {
            return true
        }
        return false
    }

    val hasErrorField = root?.firstString("error", "errore")?.isNotBlank() == true
    return root != null && !hasErrorField
}

internal fun RemoteUniBackendServiceEngine.extractBookingMessage(payload: JsonElement?): String? {
    return when (payload) {
        is JsonObject ->
            payload.firstString(
                "messaggio",
                "message",
                "msg",
                "error",
                "errore",
                "detail",
                "description",
            )

        is JsonPrimitive -> payload.contentOrNull()
        else -> null
    }?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.isAlreadyBookedMessage(message: String?): Boolean {
    if (message.isNullOrBlank()) {
        return false
    }
    val normalized = message.lowercase()
    return (normalized.contains("prenot") && normalized.contains("gia")) ||
            (normalized.contains("already") && normalized.contains("book"))
}

internal fun RemoteUniBackendServiceEngine.isLikelyPayloadMismatch(message: String): Boolean {
    val normalized = message.lowercase()
    return normalized.contains("dato mancante") ||
            normalized.contains("dati mancanti") ||
            normalized.contains("param") ||
            normalized.contains("invalid")
}

internal suspend fun RemoteUniBackendServiceEngine.loadFeaturePayload(
    user: BackendUser,
    route: AppRoute,
): Pair<String, JsonElement?> {
    return when (route) {
        AppRoute.ATTENDANCE -> {
            val attendancePayload = loadAttendancePayload(user)
            if (attendancePayload != null) {
                "APP" to attendancePayload
            } else {
                "APP" to null
            }
        }

        AppRoute.AVERAGES -> {
            val matId = user.matId
            "CINECA" to
                    if (matId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate =
                                ApiConfig.averagesEndpoint,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
        }

        AppRoute.BY_COURSE -> {
            "CINECA" to
                    loadFeatureFromCineca(
                        user = user,
                        endpointTemplate = ApiConfig.offersEndpoint,
                    )
        }

        AppRoute.COURSE_DETAILS -> {
            val matId = user.matId
            "CINECA" to
                    if (matId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate = ApiConfig.linesEndpoint,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
        }

        AppRoute.CREDITS -> {
            "GITHUB" to loadGithubCreditsPayload()
        }

        AppRoute.EXAM_ROUNDS_SECTION -> {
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

        AppRoute.EXAM_STATISTICS -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.EXAM_STATISTICS)
        }

        AppRoute.PROFESSOR_DETAILS -> {
            "SYNC" to
                    loadFeatureFromSync(
                        user,
                        SyncServiceId.TEACHER_COURSES_OF_STUDY
                    )
        }

        AppRoute.PROFESSOR_EXAM_ROUND, AppRoute.PROFESSOR_EXAM_ROUNDS -> {
            "SYNC" to
                    loadFeatureFromSync(user, SyncServiceId.TEACHER_EXAM_ROUNDS)
        }

        AppRoute.REPORTS_SEARCH -> {
            "SYNC" to
                    loadFeatureFromSync(
                        user,
                        SyncServiceId.TEACHER_REPORT_SEARCH
                    )
        }

        AppRoute.SELECT_CAREER -> {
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

        AppRoute.STATISTICS -> {
            val matId = user.matId
            "CINECA" to
                    if (matId == null) {
                        null
                    } else {
                        loadFeatureFromCineca(
                            user = user,
                            endpointTemplate =
                                ApiConfig.averagesEndpoint,
                            pathParams = mapOf("matId" to matId),
                        )
                    }
        }

        AppRoute.SUMMARY -> {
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
                                    ApiConfig.linesEndpoint,
                                pathParams =
                                    mapOf("matId" to matId),
                            )
                        }
            }
        }

        AppRoute.SURVEY_COMPILATION,
        AppRoute.SURVEY_FIRST_QUESTION_PAGE,
        AppRoute.SURVEY_LIST -> {
            "SYNC" to loadSurveyPayload(user)
        }

        AppRoute.TEACHINGS -> {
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

        AppRoute.THESIS, AppRoute.THESIS_DETAILS -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.TEACHER_THESIS)
        }

        AppRoute.TIMETABLE -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.TIMETABLE)
        }

        AppRoute.NEWS -> {
            "SYNC" to loadNewsPayload(user)
        }

        AppRoute.NEWS_ITEM -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.NEWS)
        }

        AppRoute.CONTACT, AppRoute.CONTACTS -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.CONTACTS)
        }

        AppRoute.REMINDER -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.REMINDER)
        }

        AppRoute.ONLINE_SERVICES -> {
            loadMoodlePayload(user)
        }

        AppRoute.TUTORIAL -> {
            "SYNC" to loadFeatureFromSync(user, SyncServiceId.NEWS_UNIVERSITY)
        }

        AppRoute.LOCK, AppRoute.PRIVACY, AppRoute.DISCONNECT -> {
            "STATIC" to null
        }

        AppRoute.CAREER,
        AppRoute.EXAM_ROUNDS,
        AppRoute.TAXES,
        AppRoute.TRANSPORT,
        AppRoute.CONNECTED_DEVICES,
        AppRoute.DETAILS,
        AppRoute.PREFERENCES,
        AppRoute.USER_DETAILS -> {
            "NATIVE" to null
        }
    }
}

private suspend fun RemoteUniBackendServiceEngine.loadAttendancePayload(user: BackendUser): JsonElement? {
    val token = user.token ?: return null
    val password = user.password ?: return null
    val payload = buildJsonObject {
        put("token", token)
        put("pass", password)
    }

    val attendanceResponse =
        runCatching { postJson(ApiConfig.attendanceEndpoint, payload) }.getOrNull()
    val locationResponse =
        runCatching { postJson(ApiConfig.locationEndpoint, payload) }.getOrNull()

    if (attendanceResponse == null && locationResponse == null) {
        return null
    }

    val attendancePayload =
        attendanceResponse?.takeIf { it.statusCode in 200..299 }?.payload
    val locationPayload =
        locationResponse?.takeIf { it.statusCode in 200..299 }?.payload

    if (attendancePayload == null && locationPayload == null) {
        return null
    }

    return buildJsonObject {
        attendancePayload?.let { put("attendancePayload", it) }
        locationPayload?.let { put("locationPayload", it) }
    }
}

private suspend fun RemoteUniBackendServiceEngine.loadMoodlePayload(user: BackendUser): Pair<String, JsonElement?> {
    val password = user.password.orEmpty()
    val usernameCandidates =
        listOfNotNull(
            user.username?.trim(),
            user.email?.trim(),
            user.email?.substringBefore("@")?.trim(),
            user.matricola?.trim(),
            user.id.trim(),
        )
            .filter { it.isNotBlank() }
            .distinct()
    val hasCredentials = usernameCandidates.isNotEmpty() && password.isNotBlank()

    val diagnostics = mutableListOf<String>()
    var lastRestPayload: JsonElement? = null
    val sessionPayload = fetchAppSessionPayload(user)

    val ajaxPayload = loadMoodleAjaxDashboardPayload()
    if (hasMoodleContent(ajaxPayload)) {
        println("UNIAPP_MOODLE ajax_content")
        return "MOODLE_AJAX" to ajaxPayload
    }
    println("UNIAPP_MOODLE ajax_empty payloadNull=${ajaxPayload == null}")
    diagnostics += if (ajaxPayload == null) "ajax=null" else "ajax=empty"

    val sessionCookieCandidates = discoverMoodleSessionCookieCandidates(sessionPayload)
    println(
        "UNIAPP_MOODLE session_cookie_candidates count=${sessionCookieCandidates.size}"
    )
    if (sessionCookieCandidates.isEmpty()) {
        diagnostics += "sessionCookie=none"
    }
    sessionCookieCandidates.forEach { cookieHeader ->
        val maskedCookie = maskDebugCookie(cookieHeader)
        println("UNIAPP_MOODLE session_cookie_attempt cookie=$maskedCookie")
        val ajaxFromSession =
            loadMoodleAjaxDashboardPayload(extraCookieHeader = cookieHeader)
        if (hasMoodleContent(ajaxFromSession)) {
            println("UNIAPP_MOODLE session_cookie_content cookie=$maskedCookie")
            return "MOODLE_AJAX_SESSION" to ajaxFromSession
        }
        diagnostics +=
            if (ajaxFromSession == null) "ajaxSession=null"
            else "ajaxSession=empty"
    }

    val sessionTokenCandidates =
        discoverMoodleSessionTokenCandidates(user, sessionPayload)
    println(
        "UNIAPP_MOODLE session_token_candidates count=${sessionTokenCandidates.size}"
    )
    if (sessionTokenCandidates.isEmpty()) {
        diagnostics += "sessionToken=none"
    }
    sessionTokenCandidates.forEach { sessionToken ->
        val maskedToken = maskDebugToken(sessionToken)
        println("UNIAPP_MOODLE session_token_attempt token=$maskedToken")
        val restPayload = loadMoodleRestDashboardPayload(sessionToken)
        if (restPayload != null) {
            lastRestPayload = restPayload
        }
        if (hasMoodleContent(restPayload)) {
            println("UNIAPP_MOODLE session_token_content token=$maskedToken")
            return "MOODLE_SESSION_TOKEN" to restPayload
        }
        diagnostics +=
            if (restPayload == null) "sessionTokenRest=null"
            else "sessionTokenRest=empty"
    }

    if (!hasCredentials) {
        println(
            "UNIAPP_MOODLE no_credentials usernameCandidates=${usernameCandidates.size} passwordBlank=${password.isBlank()}"
        )
        if (lastRestPayload != null) {
            println("UNIAPP_MOODLE returning_last_rest_without_content")
            return "MOODLE_SESSION_TOKEN" to lastRestPayload
        }
        if (ajaxPayload != null) {
            println("UNIAPP_MOODLE returning_ajax_without_content")
            return "MOODLE_AJAX" to ajaxPayload
        }
        println(
            "UNIAPP_MOODLE empty diagnostics=${diagnostics.joinToString(" | ")}"
        )
        return "MOODLE_NO_CREDENTIALS" to
                buildJsonObject {
                    put("debug", diagnostics.joinToString(" | ").take(450))
                }
    }

    usernameCandidates.forEach { username ->
        val maskedUser = maskDebugUsername(username)
        diagnostics += "user=$maskedUser"
        println("UNIAPP_MOODLE token_attempt user=$maskedUser")
        val moodleToken =
            requestMoodleMobileToken(username = username, password = password)
        if (!moodleToken.isNullOrBlank()) {
            diagnostics += "token=ok"
            println("UNIAPP_MOODLE token_ok user=$maskedUser")
            val restPayload = loadMoodleRestDashboardPayload(moodleToken)
            if (restPayload != null) {
                lastRestPayload = restPayload
            }
            if (hasMoodleContent(restPayload)) {
                println("UNIAPP_MOODLE rest_content user=$maskedUser")
                return "MOODLE_REST" to restPayload
            }
            println(
                "UNIAPP_MOODLE rest_empty user=$maskedUser payloadNull=${restPayload == null}"
            )
            diagnostics +=
                if (restPayload == null) "rest=null" else "rest=empty"
        } else {
            println("UNIAPP_MOODLE token_ko user=$maskedUser")
            diagnostics += "token=ko"
        }
    }

    if (lastRestPayload != null) {
        println("UNIAPP_MOODLE returning_last_rest_without_content")
        return "MOODLE_SESSION_TOKEN" to lastRestPayload
    }
    if (ajaxPayload != null) {
        println("UNIAPP_MOODLE returning_ajax_without_content")
        return "MOODLE_AJAX" to ajaxPayload
    }

    println("UNIAPP_MOODLE empty diagnostics=${diagnostics.joinToString(" | ")}")
    return "MOODLE_EMPTY" to
            buildJsonObject { put("debug", diagnostics.joinToString(" | ").take(450)) }
}

private suspend fun RemoteUniBackendServiceEngine.requestMoodleMobileToken(
    username: String,
    password: String,
): String? {
    val services =
        listOf(
            ApiConfig.moodleMobileService,
        )
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    services.forEach { service ->
        val body =
            "username=${username.encodeURLParameter()}" +
                    "&password=${password.encodeURLParameter()}" +
                    "&service=${service.encodeURLParameter()}"
        val response =
            withTimeoutOrNull(5_000) {
                runCatching {
                    client.post(ApiConfig.moodleTokenEndpoint) {
                        header(
                            HttpHeaders.ContentType,
                            ContentType.Application
                                .FormUrlEncoded
                                .toString(),
                        )
                        header(
                            HttpHeaders.Accept,
                            "application/json, text/plain, */*"
                        )
                        setBody(body)
                    }
                }
                    .getOrNull()
            }
                ?: return@forEach
        if (response.status.value !in 200..299) {
            return@forEach
        }
        val payload =
            parseJson(response.bodyAsText()) as? JsonObject ?: return@forEach
        if (payload.firstString("error", "errorcode", "exception")?.isNotBlank() ==
            true
        ) {
            return@forEach
        }
        val token = payload.firstString("token", "wstoken")
        if (!token.isNullOrBlank()) {
            return token
        }
    }
    return null
}

private suspend fun RemoteUniBackendServiceEngine.fetchAppSessionPayload(user: BackendUser): JsonElement? {
    val payloads = buildSessionPayloadCandidates(user)
    var fallbackPayload: JsonElement? = null
    payloads.forEach { payload ->
        val response =
            runCatching { postJson(ApiConfig.sessionEndpoint, payload) }
                .getOrNull()
                ?: return@forEach
        if (response.statusCode !in 200..299) {
            return@forEach
        }
        val sessionPayload = response.payload ?: return@forEach
        if (isExplicitSessionInvalidPayload(sessionPayload)) {
            return@forEach
        }
        if (extractProfileObject(sessionPayload) != null) {
            return sessionPayload
        }
        if (fallbackPayload == null) {
            fallbackPayload = sessionPayload
        }
    }
    return fallbackPayload
}

internal suspend fun RemoteUniBackendServiceEngine.buildSessionPayloadCandidates(user: BackendUser): List<JsonObject> {
    val token = user.token?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
    val password = user.password?.trim()?.takeIf { it.isNotBlank() }
    val username =
        listOfNotNull(
            user.username?.trim(),
            user.email?.substringBefore("@")?.trim(),
            user.matricola?.trim(),
            user.id.trim(),
        )
            .firstOrNull { it.isNotBlank() }
    val matricola =
        listOfNotNull(
            user.matricola?.trim(),
            user.matId?.trim(),
            user.id.trim(),
        )
            .firstOrNull { it.isNotBlank() }
    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
            ?: "uuid"
    val appVersion = currentAppVersionName()?.trim()?.takeIf { it.isNotBlank() }
    val model = currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() }
    val osVersion = currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() }
    val platform =
        if (osVersion?.startsWith("ios", ignoreCase = true) == true) "ios"
        else "android"
    val notificationsToken =
        currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual"

    val payloads = mutableListOf<JsonObject>()
    val seenPayloads = linkedSetOf<String>()

    fun addPayload(
        builder: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit
    ) {
        val payload = buildJsonObject(builder)
        val fingerprint = payload.toString()
        if (seenPayloads.add(fingerprint)) {
            payloads += payload
        }
    }

    addPayload {
        put("token", token)
    }
    addPayload {
        put("token", token)
        put("uuid", deviceUid)
    }
    addPayload {
        put("token", token)
        put("uuid", deviceUid)
        password?.let {
            put("pass", it)
            put("password", it)
        }
    }
    addPayload {
        put("token", token)
        put("uuid", deviceUid)
        put("platform", platform)
        put("tokenNotifiche", notificationsToken)
        password?.let {
            put("pass", it)
            put("password", it)
        }
        username?.let {
            put("user", it)
            put("username", it)
        }
        matricola?.let {
            put("matricola", it)
            put("mat_id", it)
        }
        user.stuId?.takeIf { it.isNotBlank() }?.let { put("stu_id", it) }
        user.anaId?.takeIf { it.isNotBlank() }?.let { put("ana_id", it) }
        user.cdsId?.takeIf { it.isNotBlank() }?.let { put("cds_id", it) }
        user.dipId?.takeIf { it.isNotBlank() }?.let { put("dip_id", it) }
        appVersion?.let {
            put("appVersion", it)
            put("cordovaVersion", it)
            put("versioneApp", it)
        }
        osVersion?.let { put("osVersion", it) }
        model?.let { put("model", it) }
    }

    return payloads
}

private fun RemoteUniBackendServiceEngine.discoverMoodleSessionTokenCandidates(
    user: BackendUser,
    sessionPayload: JsonElement?,
): List<String> {
    val candidates = linkedSetOf<String>()
    addTokenCandidate(candidates, user.token)
    extractMoodleSessionTokensFromPayload(sessionPayload).forEach { token ->
        candidates += token
    }
    return candidates.toList()
}

private fun RemoteUniBackendServiceEngine.discoverMoodleSessionCookieCandidates(
    sessionPayload: JsonElement?
): List<String> {
    if (sessionPayload == null) {
        return emptyList()
    }
    val candidates = linkedSetOf<String>()
    val cookiePattern = Regex("(?i)\\b(MoodleSession[a-zA-Z0-9_]*)=([^;\\s\"'&,]+)")

    extractStringValuesDeep(sessionPayload).forEach { raw ->
        cookiePattern.findAll(raw).forEach { match ->
            addCookieCandidate(
                candidates,
                "${match.groupValues[1]}=${match.groupValues[2]}"
            )
        }
    }

    extractObjectsDeep(sessionPayload).forEach { item ->
        item.forEach { (key, value) ->
            val primitive = value as? JsonPrimitive ?: return@forEach
            val content = primitive.contentOrNull()?.trim().orEmpty()
            if (content.isBlank()) {
                return@forEach
            }
            val lowerKey = key.lowercase()
            if ("moodlesession" in lowerKey ||
                ("moodle" in lowerKey && "cookie" in lowerKey)
            ) {
                if ("=" in content) {
                    addCookieCandidate(
                        candidates,
                        content.substringBefore(";")
                    )
                } else {
                    addCookieCandidate(
                        candidates,
                        "MoodleSession=$content"
                    )
                }
                return@forEach
            }
            if ("cookie" in lowerKey && "moodle" in content.lowercase()) {
                cookiePattern.findAll(content).forEach { match ->
                    addCookieCandidate(
                        candidates,
                        "${match.groupValues[1]}=${match.groupValues[2]}"
                    )
                }
            }
        }
    }
    return candidates.toList()
}

private fun RemoteUniBackendServiceEngine.extractMoodleSessionTokensFromPayload(payload: JsonElement?): List<String> {
    if (payload == null) {
        return emptyList()
    }
    val tokenKeys =
        listOf(
            "moodleToken",
            "moodle_token",
            "tokenMoodle",
            "token_moodle",
            "moodleWsToken",
            "moodle_ws_token",
            "wstoken",
            "moodleSessionToken",
            "moodle_session_token",
        )
    val tokenPattern = Regex("(?i)(?:wstoken|token)=([A-Za-z0-9._\\-]{8,})")
    val candidates = linkedSetOf<String>()

    extractStringValuesDeep(payload).forEach { raw ->
        tokenPattern.findAll(raw).forEach { match ->
            addTokenCandidate(candidates, match.groupValues[1])
        }
    }

    extractObjectsDeep(payload).forEach { item ->
        item.forEach { (key, value) ->
            val primitive = value as? JsonPrimitive ?: return@forEach
            val content = primitive.contentOrNull()?.trim().orEmpty()
            if (content.isBlank()) {
                return@forEach
            }
            val keyLower = key.lowercase()
            if (keyLower == "wstoken" ||
                (keyLower.contains("moodle") &&
                        keyLower.contains("token")) ||
                keyLower == "sessiontoken" ||
                keyLower == "session_token"
            ) {
                addTokenCandidate(candidates, content)
            }
            tokenPattern.findAll(content).forEach { match ->
                addTokenCandidate(candidates, match.groupValues[1])
            }
        }
        tokenKeys.forEach { key ->
            addTokenCandidate(candidates, item.firstString(key))
        }
    }
    return candidates.toList()
}

private fun RemoteUniBackendServiceEngine.extractStringValuesDeep(payload: JsonElement?): List<String> {
    if (payload == null) {
        return emptyList()
    }
    val values = mutableListOf<String>()
    fun walk(node: JsonElement?) {
        when (node) {
            is JsonObject -> node.values.forEach { walk(it) }
            is JsonArray -> node.forEach { walk(it) }
            is JsonPrimitive -> {
                node.contentOrNull()
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { values += it }
            }

            else -> Unit
        }
    }
    walk(payload)
    return values
}

private fun RemoteUniBackendServiceEngine.addTokenCandidate(
    target: MutableSet<String>,
    rawCandidate: String?,
) {
    val token =
        rawCandidate
            ?.trim()
            ?.trim('"', '\'')
            ?.substringBefore("&")
            ?.substringBefore(";")
            ?.trim()
            ?.takeIf {
                it.isNotBlank() && !it.equals("null", ignoreCase = true)
            }
            ?: return
    if (token.length < 8) {
        return
    }
    target += token
}

private fun RemoteUniBackendServiceEngine.addCookieCandidate(
    target: MutableSet<String>,
    rawCandidate: String?,
) {
    val candidate =
        rawCandidate?.trim()?.trim('"', '\'')?.takeIf {
            it.isNotBlank() && "=" in it
        }
            ?: return
    val name = candidate.substringBefore("=").trim()
    val value = candidate.substringAfter("=").trim()
    if (name.isBlank() || value.isBlank()) {
        return
    }
    if (!name.contains("moodle", ignoreCase = true)) {
        return
    }
    target += "$name=$value"
}

private suspend fun RemoteUniBackendServiceEngine.loadMoodleRestDashboardPayload(token: String): JsonElement? {
    val siteInfo = fetchMoodleRestFunction(token, "core_webservice_get_site_info")
    val siteObject = siteInfo as? JsonObject
    val userId = siteObject?.firstString("userid", "user_id", "id")

    val timelineCoursesPayload =
        fetchMoodleRestFunction(
            token = token,
            functionName =
                "core_course_get_enrolled_courses_by_timeline_classification",
            queryParams =
                linkedMapOf(
                    "offset" to "0",
                    "limit" to "24",
                    "classification" to "all",
                    "sort" to "fullname",
                ),
        )
    val enrolledCoursesPayload =
        userId?.takeIf { it.isNotBlank() }?.let { resolvedUserId ->
            fetchMoodleRestFunction(
                token = token,
                functionName = "core_enrol_get_users_courses",
                queryParams =
                    mapOf(
                        "userid" to resolvedUserId,
                    ),
            )
        }
    val coursesPayload = timelineCoursesPayload ?: enrolledCoursesPayload

    val recentPayload =
        userId?.takeIf { it.isNotBlank() }?.let { resolvedUserId ->
            fetchMoodleRestFunction(
                token = token,
                functionName = "core_course_get_recent_courses",
                queryParams =
                    mapOf(
                        "userid" to resolvedUserId,
                        "limit" to "10",
                    ),
            )
        }
    val courseContentsPayload =
        loadMoodleCourseContentsPayload(
            token = token,
            coursesPayload = timelineCoursesPayload,
            recentPayload = recentPayload,
            enrolledPayload = enrolledCoursesPayload,
        )

    val nowEpochSeconds = kotlin.time.Clock.System.now().epochSeconds
    val windowTo = nowEpochSeconds + 14L * 24L * 60L * 60L
    val calendarPayload =
        fetchMoodleRestFunction(
            token = token,
            functionName = "core_calendar_get_action_events_by_timesort",
            queryParams =
                mapOf(
                    "limitnum" to "8",
                    "timesortfrom" to nowEpochSeconds.toString(),
                    "timesortto" to windowTo.toString(),
                    "limittononsuspendedevents" to "1",
                ),
        )
            ?: fetchMoodleRestFunction(
                token = token,
                functionName = "core_calendar_get_calendar_upcoming_view",
                queryParams = mapOf("limit" to "8"),
            )

    if (coursesPayload == null &&
        enrolledCoursesPayload == null &&
        recentPayload == null &&
        calendarPayload == null
    ) {
        return null
    }

    return buildJsonObject {
        timelineCoursesPayload?.let { put("coursesPayload", it) }
        enrolledCoursesPayload?.let { put("enrolledCoursesPayload", it) }
        recentPayload?.let { put("recentCoursesPayload", it) }
        courseContentsPayload?.let { put("courseContentsPayload", it) }
        calendarPayload?.let { put("calendarPayload", it) }
        siteInfo?.let { put("siteInfoPayload", it) }
    }
}

private suspend fun RemoteUniBackendServiceEngine.loadMoodleCourseContentsPayload(
    token: String,
    coursesPayload: JsonElement?,
    recentPayload: JsonElement?,
    enrolledPayload: JsonElement?,
): JsonElement? {
    val courseCandidates =
        extractMoodleCourseObjects(
            coursesPayload = coursesPayload,
            recentPayload = recentPayload,
            enrolledPayload = enrolledPayload,
        )

    if (courseCandidates.isEmpty()) {
        return null
    }

    val contentEntries =
        coroutineScope {
            courseCandidates
                .mapNotNull { course ->
                    val courseId = course.firstInt("id") ?: return@mapNotNull null
                    Triple(courseId, extractMoodleCourseTitle(course), course)
                }
                .distinctBy { it.first }
                .take(4)
                .map { (courseId, courseTitle, course) ->
                    async {
                        val contentsPayload =
                            fetchMoodleRestFunction(
                                token = token,
                                functionName = "core_course_get_contents",
                                queryParams = mapOf("courseid" to courseId.toString()),
                            ) as? JsonArray
                                ?: return@async null
                        if (contentsPayload.isEmpty()) {
                            return@async null
                        }
                        buildJsonObject {
                            put("courseid", courseId)
                            courseTitle?.let { put("coursetitle", it) }
                            course.firstString("shortname")?.let { put("courseshortname", it) }
                            course.firstString("viewurl", "courseurl", "url", "link")
                                ?.let { put("courseurl", it) }
                            put("contents", contentsPayload)
                        }
                    }
                }
                .mapNotNull { deferred -> deferred.await() }
        }

    return contentEntries.takeIf { it.isNotEmpty() }?.let(::JsonArray)
}

private suspend fun RemoteUniBackendServiceEngine.fetchMoodleRestFunction(
    token: String,
    functionName: String,
    queryParams: Map<String, String> = emptyMap(),
): JsonElement? {
    val url =
        URLBuilder(ApiConfig.moodleRestEndpoint)
            .apply {
                parameters.append("wstoken", token)
                parameters.append("wsfunction", functionName)
                parameters.append("moodlewsrestformat", "json")
                queryParams.forEach { (key, value) ->
                    if (key.isNotBlank() && value.isNotBlank()) {
                        parameters.append(key, value)
                    }
                }
            }
            .buildString()
    val response =
        runCatching {
            client.get(url) {
                header(
                    HttpHeaders.Accept,
                    "application/json, text/plain, */*"
                )
            }
        }
            .getOrNull()
            ?: return null
    if (response.status.value !in 200..299) {
        return null
    }
    val payload = parseJson(response.bodyAsText()) ?: return null
    if (moodlePayloadHasError(payload)) {
        return null
    }
    return payload
}

private suspend fun RemoteUniBackendServiceEngine.loadMoodleAjaxDashboardPayload(
    extraCookieHeader: String? = null,
): JsonElement? {
    val myPageResponse =
        runCatching {
            client.get(ApiConfig.moodleMyEndpoint) {
                header(
                    HttpHeaders.Accept,
                    "text/html,application/xhtml+xml,*/*"
                )
                extraCookieHeader?.takeIf { it.isNotBlank() }?.let {
                    header(HttpHeaders.Cookie, it)
                }
            }
        }
            .getOrNull()
            ?: return null
    if (myPageResponse.status.value !in 200..299) {
        return null
    }
    val html = myPageResponse.bodyAsText()
    val htmlLower = html.lowercase()
    if ("name=\"username\"" in htmlLower && "name=\"password\"" in htmlLower) {
        return null
    }
    val sesskey = discoverMoodleSesskeyFromHtml(html) ?: return null
    val userId = discoverMoodleUserIdFromHtml(html)

    val coursesPayload =
        callMoodleAjaxFunction(
            sesskey = sesskey,
            methodName =
                "core_course_get_enrolled_courses_by_timeline_classification",
            extraCookieHeader = extraCookieHeader,
            args =
                buildJsonObject {
                    put("offset", 0)
                    put("limit", 24)
                    put("classification", "all")
                    put("sort", "fullname")
                    put(
                        "requiredfields",
                        buildJsonArray {
                            add(JsonPrimitive("id"))
                            add(JsonPrimitive("fullname"))
                            add(JsonPrimitive("shortname"))
                            add(
                                JsonPrimitive(
                                    "showcoursecategory"
                                )
                            )
                            add(JsonPrimitive("visible"))
                            add(JsonPrimitive("enddate"))
                        },
                    )
                },
        )
    val recentPayload =
        userId?.let { resolvedUserId ->
            callMoodleAjaxFunction(
                sesskey = sesskey,
                methodName = "core_course_get_recent_courses",
                extraCookieHeader = extraCookieHeader,
                args =
                    buildJsonObject {
                        put("userid", resolvedUserId)
                        put("limit", 10)
                    },
            )
        }
    val courseStatePayload =
        loadMoodleAjaxCourseStatePayload(
            sesskey = sesskey,
            extraCookieHeader = extraCookieHeader,
            coursesPayload = coursesPayload,
            recentPayload = recentPayload,
        )
    val nowEpochSeconds = kotlin.time.Clock.System.now().epochSeconds
    val windowTo = nowEpochSeconds + 14L * 24L * 60L * 60L
    val calendarPayload =
        callMoodleAjaxFunction(
            sesskey = sesskey,
            methodName = "core_calendar_get_action_events_by_timesort",
            extraCookieHeader = extraCookieHeader,
            args =
                buildJsonObject {
                    put("limitnum", 8)
                    put("timesortfrom", nowEpochSeconds)
                    put("timesortto", windowTo)
                    put("limittononsuspendedevents", true)
                },
        )

    if (coursesPayload == null &&
        recentPayload == null &&
        courseStatePayload == null &&
        calendarPayload == null
    ) {
        return null
    }

    return buildJsonObject {
        coursesPayload?.let { put("coursesPayload", it) }
        recentPayload?.let { put("recentCoursesPayload", it) }
        courseStatePayload?.let { put("courseStatePayload", it) }
        calendarPayload?.let { put("calendarPayload", it) }
        put("sesskey", sesskey)
    }
}

private suspend fun RemoteUniBackendServiceEngine.loadMoodleAjaxCourseStatePayload(
    sesskey: String,
    extraCookieHeader: String?,
    coursesPayload: JsonElement?,
    recentPayload: JsonElement?,
): JsonElement? {
    val courseCandidates =
        extractMoodleCourseObjects(
            coursesPayload = coursesPayload,
            recentPayload = recentPayload,
        )

    if (courseCandidates.isEmpty()) {
        return null
    }

    val courseStates =
        coroutineScope {
            courseCandidates
                .mapNotNull { course ->
                    val courseId = course.firstInt("id") ?: return@mapNotNull null
                    Triple(courseId, extractMoodleCourseTitle(course), course)
                }
                .distinctBy { it.first }
                .take(4)
                .map { (courseId, courseTitle, course) ->
                    async {
                        val statePayload =
                            callMoodleAjaxFunction(
                                sesskey = sesskey,
                                methodName = "core_courseformat_get_state",
                                extraCookieHeader = extraCookieHeader,
                                args =
                                    buildJsonObject {
                                        put("courseid", courseId)
                                    },
                            ) ?: return@async null

                        buildJsonObject {
                            put("courseid", courseId)
                            courseTitle?.let { put("coursetitle", it) }
                            course.firstString("shortname")?.let { put("courseshortname", it) }
                            course.firstString("viewurl", "courseurl", "url", "link")
                                ?.let { put("courseurl", it) }
                            put("state", statePayload)
                        }
                    }
                }
                .mapNotNull { deferred -> deferred.await() }
        }

    return courseStates.takeIf { it.isNotEmpty() }?.let(::JsonArray)
}

private suspend fun RemoteUniBackendServiceEngine.callMoodleAjaxFunction(
    sesskey: String,
    methodName: String,
    extraCookieHeader: String? = null,
    args: JsonObject,
): JsonElement? {
    val url =
        URLBuilder(ApiConfig.moodleAjaxEndpoint)
            .apply {
                parameters.append("sesskey", sesskey)
                parameters.append("info", methodName)
            }
            .buildString()
    val requestPayload = buildJsonArray {
        add(
            buildJsonObject {
                put("index", 0)
                put("methodname", methodName)
                put("args", args)
            },
        )
    }
    val response =
        runCatching {
            client.post(url) {
                header(
                    HttpHeaders.ContentType,
                    ContentType.Application.Json.toString()
                )
                header(
                    HttpHeaders.Accept,
                    "application/json, text/plain, */*"
                )
                header("X-Requested-With", "XMLHttpRequest")
                header(HttpHeaders.Origin, ApiConfig.moodleBase)
                header("Referer", ApiConfig.moodleMyEndpoint)
                extraCookieHeader?.takeIf { it.isNotBlank() }?.let {
                    header(HttpHeaders.Cookie, it)
                }
                setBody(requestPayload.toString())
            }
        }
            .getOrNull()
            ?: return null
    if (response.status.value !in 200..299) {
        return null
    }
    val payload = parseJson(response.bodyAsText()) ?: return null
    return extractMoodleAjaxData(payload)
}

private fun RemoteUniBackendServiceEngine.extractMoodleAjaxData(payload: JsonElement): JsonElement? {
    return when (payload) {
        is JsonArray -> {
            val first = payload.firstOrNull() as? JsonObject ?: return null
            val hasError =
                first.firstBoolean("error") == true ||
                        first["exception"] != null ||
                        first["errorcode"] != null
            if (hasError) {
                return null
            }
            first["data"] ?: first
        }

        is JsonObject -> {
            if (moodlePayloadHasError(payload)) {
                null
            } else {
                payload["data"] ?: payload
            }
        }

        else -> null
    }
}

private fun RemoteUniBackendServiceEngine.moodlePayloadHasError(payload: JsonElement): Boolean {
    val root = payload as? JsonObject ?: return false
    if (root.firstBoolean("error") == true) {
        return true
    }
    if (root["exception"] != null || root["errorcode"] != null) {
        return true
    }
    val message = root.firstString("message", "error", "errore", "debuginfo")
    if (message != null && message.isNotBlank()) {
        val normalized = message.lowercase()
        if ("invalidtoken" in normalized || "accessexception" in normalized) {
            return true
        }
    }
    return false
}

private fun RemoteUniBackendServiceEngine.discoverMoodleSesskeyFromHtml(html: String): String? {
    val regexes =
        listOf(
            Regex(
                "(?is)name\\s*=\\s*[\"']sesskey[\"'][^>]*value\\s*=\\s*[\"']([^\"']+)[\"']"
            ),
            Regex(
                "(?is)\\b(?:sesskey|sess_key)\\b\\s*[:=]\\s*[\"']([^\"']+)[\"']"
            ),
            Regex("(?is)[?&]sesskey=([A-Za-z0-9]+)"),
        )
    return regexes.firstNotNullOfOrNull { regex ->
        regex.find(html)?.groupValues?.getOrNull(1)?.trim()?.takeIf {
            it.isNotBlank()
        }
    }
}

private fun RemoteUniBackendServiceEngine.discoverMoodleUserIdFromHtml(html: String): String? {
    val regexes =
        listOf(
            Regex("(?is)\\buserid\\b\\s*[:=]\\s*[\"']?(\\d+)"),
            Regex("(?is)\\buserId\\b\\s*[:=]\\s*[\"']?(\\d+)"),
            Regex("(?is)[\"'](?:userid|userId)[\"']\\s*:\\s*[\"']?(\\d+)"),
            Regex("(?is)data-userid\\s*=\\s*[\"'](\\d+)[\"']"),
            Regex(
                "(?is)name\\s*=\\s*[\"']userid[\"'][^>]*value\\s*=\\s*[\"'](\\d+)[\"']"
            ),
        )
    return regexes.firstNotNullOfOrNull { regex ->
        regex.find(html)?.groupValues?.getOrNull(1)?.trim()?.takeIf {
            it.isNotBlank()
        }
    }
}

private suspend fun RemoteUniBackendServiceEngine.loadStudyPlanSummaryPayload(user: BackendUser): JsonElement? {
    val librettoItems =
        user.matId
            ?.let { matId ->
                loadFeatureFromCineca(
                    user = user,
                    endpointTemplate = ApiConfig.linesEndpoint,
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
            endpointTemplate = ApiConfig.pianoCompletoEndpoint,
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

internal suspend fun RemoteUniBackendServiceEngine.getPublicJson(url: String): JsonElement? {
    val response =
        client.get(url) {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, "UniApp")
            header("X-GitHub-Api-Version", "2022-11-28")
        }

    if (response.status.value !in 200..299) {
        return null
    }
    return parseJson(response.bodyAsText())
}

private suspend fun RemoteUniBackendServiceEngine.loadSurveyPayload(user: BackendUser): JsonElement? {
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
    route: AppRoute
): List<FeatureItemData> {
    return when (route) {
        AppRoute.ATTENDANCE -> extractAttendanceItems(payload)
        AppRoute.CONTACT, AppRoute.CONTACTS -> extractContactItems(payload)
        AppRoute.NEWS, AppRoute.NEWS_ITEM -> extractNewsItems(payload)
        AppRoute.SURVEY_COMPILATION,
        AppRoute.SURVEY_FIRST_QUESTION_PAGE,
        AppRoute.SURVEY_LIST -> extractSurveyItems(payload)

        AppRoute.AVERAGES, AppRoute.STATISTICS -> extractAveragesItems(payload)
        AppRoute.CREDITS -> extractCreditsItems(payload)
        AppRoute.ONLINE_SERVICES -> extractMoodleItems(payload)
        AppRoute.TEACHINGS -> extractProfessorTeachingsItems(payload)
        AppRoute.THESIS, AppRoute.THESIS_DETAILS -> extractProfessorThesisItems(payload)
        AppRoute.REPORTS_SEARCH -> extractProfessorReportsItems(payload)
        AppRoute.PROFESSOR_EXAM_ROUND, AppRoute.PROFESSOR_EXAM_ROUNDS ->
            extractProfessorExamRoundsItemsV2(payload)
        AppRoute.SUMMARY, AppRoute.SELECT_CAREER, AppRoute.EXAM_STATISTICS ->
            extractStudyPlanItems(payload)

        else -> extractGenericFeatureItems(payload)
    }
}

private fun RemoteUniBackendServiceEngine.extractAttendanceItems(payload: JsonElement?): List<FeatureItemData> {
    val root = payload as? JsonObject
    val attendancePayload = root?.get("attendancePayload") ?: payload
    val items =
        extractAttendanceObjects(attendancePayload).mapIndexedNotNull { _, item ->
            val info = item.objectOrNull("info")
            val teaching =
                info?.objectOrNull("insegnamento")
                    ?: item.objectOrNull("insegnamento")
                    ?: item.objectOrNull("teaching")
                    ?: item.objectOrNull("course")
                    ?: item.objectOrNull("corso")
            val lesson =
                info?.objectOrNull("lezione")
                    ?: item.objectOrNull("lezione")
                    ?: item.objectOrNull("lesson")
            val teacher =
                info?.objectOrNull("docente")
                    ?: item.objectOrNull("docente")
                    ?: item.objectOrNull("teacher")

            val title =
                teaching?.firstString(
                    "adDes",
                    "ad_des",
                    "description",
                    "des",
                    "nome",
                    "name",
                    "insegnamento",
                    "materia",
                )
                    ?: info?.firstString(
                        "insegnamento",
                        "materia",
                        "adDes",
                        "ad_des",
                        "description",
                        "nome",
                        "name",
                        "modulo",
                        "des",
                    )
                    ?: item.firstString(
                        "insegnamento",
                        "materia",
                        "adDes",
                        "ad_des",
                        "description",
                        "nome",
                        "name",
                        "modulo",
                        "des",
                    )
                    ?: item.objectOrNull(
                        "chiaveADContestualizzata"
                    )
                        ?.firstString("adDes", "des")
            if (title.isNullOrBlank()) {
                return@mapIndexedNotNull null
            }

            val locationStatus =
                resolveAttendanceLocationStatus(item)
                    ?: info?.let { resolveAttendanceLocationStatus(it) }
            val status =
                item.firstString("stato", "status", "esito", "result")
                    ?: info?.firstString(
                        "stato",
                        "status",
                        "esito",
                        "result",
                    )
                    ?: locationStatus

            val date =
                normalizeDateTime(
                    item.firstString(
                        "attendanceDateTime",
                        "dataPresenza",
                        "data_presenza",
                        "data",
                        "date",
                        "timestamp",
                    )
                        ?: info?.firstString(
                            "attendanceDateTime",
                            "dataPresenza",
                            "data_presenza",
                            "data",
                            "date",
                            "timestamp",
                        )
                        ?: lesson?.firstString(
                            "dataLezione",
                            "data_lezione",
                            "data",
                            "date",
                            "dataInizio",
                            "data_inizio",
                            "inizio",
                        ),
                )
            val timeRange = buildAttendanceTimeRange(lesson)
            val teacherName = buildTeacherName(teacher)

            val subtitle =
                listOfNotNull(
                    status,
                    date,
                    timeRange,
                    teacherName?.let { "Docente: $it" },
                )
                    .filter { it.isNotBlank() }
                    .joinToString(" - ")
                    .ifBlank { null }

            val room =
                lesson?.firstString(
                    "aula",
                    "aula_nome",
                    "nomeAula",
                    "room",
                    "luogo",
                    "sede",
                    "edificio",
                    "location"
                )
                    ?: info?.firstString(
                        "aula",
                        "aula_nome",
                        "nomeAula",
                        "room",
                        "luogo",
                        "sede",
                        "edificio",
                        "location",
                    )
                    ?: item.firstString(
                        "aula",
                        "aula_nome",
                        "nomeAula",
                        "room",
                        "luogo",
                        "sede",
                        "edificio",
                        "location"
                    )
            val note =
                item.firstString("note", "messaggio", "message")
                    ?: info?.firstString(
                        "note",
                        "messaggio",
                        "message",
                    )
            val attendanceId =
                item.firstString(
                    "id",
                    "idPresenza",
                    "id_presenza",
                    "attendanceId",
                )
            val durationHours =
                parseDecimalHours(
                    lesson?.firstString(
                        "durata_ore",
                        "durataOre",
                        "durata",
                        "duration"
                    ),
                )
            val courseTotalHours =
                parseDecimalHours(
                    teaching?.firstString(
                        "ore",
                        "oreTotali",
                        "ore_totali",
                        "hours"
                    )
                        ?: item.firstString(
                            "ore",
                            "oreTotali",
                            "ore_totali",
                            "hours"
                        ),
                )
            val detail =
                listOfNotNull(
                    room,
                    durationHours?.let {
                        "Durata ${formatHours(it)}h"
                    },
                    courseTotalHours?.let {
                        "Ore corso ${formatHours(it)}h"
                    },
                    locationStatus?.takeIf { it != status },
                    note,
                    attendanceId?.let { "ID $it" },
                )
                    .filter { it.isNotBlank() }
                    .joinToString(" | ")
                    .ifBlank { null }

            FeatureItemData(
                title = title,
                subtitle = subtitle,
                detail = detail,
                adsceId =
                    item.firstString(
                        "adsceId",
                        "ADSCE_ID",
                        "adId",
                        "AD_ID"
                    )
                        ?: teaching?.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adId",
                            "AD_ID",
                        )
                        ?: item.objectOrNull(
                            "chiaveADContestualizzata"
                        )
                            ?.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                            ),
            )
        }
    // Do not fallback to generic feature parsing here, otherwise UI shows
    // placeholder titles like "Elemento 1" for invalid/raw survey payloads.
    return items
}

private fun RemoteUniBackendServiceEngine.extractAttendanceObjects(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()
    val seen = mutableSetOf<String>()

    fun addCandidate(item: JsonObject) {
        val info = item.objectOrNull("info")
        val teaching = item.objectOrNull("insegnamento")
        val lesson = item.objectOrNull("lezione")
        val teacher = item.objectOrNull("docente")
        val infoTeaching = info?.objectOrNull("insegnamento")
        val infoLesson = info?.objectOrNull("lezione")
        val infoTeacher = info?.objectOrNull("docente")
        val hasNestedAttendance =
            teaching != null ||
                    lesson != null ||
                    teacher != null ||
                    infoTeaching != null ||
                    infoLesson != null ||
                    infoTeacher != null
        val hasFlatTitle =
            item.firstString(
                "insegnamento",
                "materia",
                "adDes",
                "ad_des",
                "description",
                "nome",
                "name",
                "modulo",
                "des",
            ) != null ||
                    info?.firstString(
                        "insegnamento",
                        "materia",
                        "adDes",
                        "ad_des",
                        "description",
                        "nome",
                        "name",
                        "modulo",
                        "des",
                    ) != null ||
                    infoTeaching?.firstString(
                        "adDes",
                        "ad_des",
                        "description",
                        "des",
                        "nome",
                        "name",
                        "insegnamento",
                        "materia",
                    ) != null ||
                    item.objectOrNull("chiaveADContestualizzata")
                        ?.firstString("adDes", "des") != null
        val hasDate =
            item.firstString(
                "attendanceDateTime",
                "dataPresenza",
                "data_presenza",
                "data",
                "date",
                "timestamp",
            ) != null ||
                    info?.firstString(
                        "attendanceDateTime",
                        "dataPresenza",
                        "data_presenza",
                        "data",
                        "date",
                        "timestamp",
                    ) != null ||
                    lesson?.firstString(
                        "dataLezione",
                        "data_lezione",
                        "data",
                        "date",
                        "dataInizio",
                        "data_inizio",
                        "inizio",
                    ) != null ||
                    infoLesson?.firstString(
                        "dataLezione",
                        "data_lezione",
                        "data",
                        "date",
                        "dataInizio",
                        "data_inizio",
                        "inizio",
                    ) != null
        val hasStatus =
            item.firstString(
                "stato",
                "status",
                "esito",
                "result",
                "locationCode",
                "location_code",
            ) != null ||
                    info?.firstString(
                        "stato",
                        "status",
                        "esito",
                        "result",
                        "locationCode",
                        "location_code",
                    ) != null ||
                    item.firstBoolean(
                        "locationVerified",
                        "isLocationVerified",
                        "verifiedLocation"
                    ) != null ||
                    info?.firstBoolean(
                        "locationVerified",
                        "isLocationVerified",
                        "verifiedLocation",
                    ) != null

        if (!hasNestedAttendance && !(hasFlatTitle && (hasDate || hasStatus))) {
            return
        }

        val dedupeDate =
            item.firstString(
                "attendanceDateTime",
                "dataPresenza",
                "data_presenza",
                "data",
                "date",
                "timestamp",
            )
                ?: info?.firstString(
                    "attendanceDateTime",
                    "dataPresenza",
                    "data_presenza",
                    "data",
                    "date",
                    "timestamp",
                )
                ?: lesson?.firstString(
                    "dataLezione",
                    "data_lezione",
                    "data",
                    "date",
                    "dataInizio",
                    "data_inizio",
                    "inizio",
                )
                ?: infoLesson?.firstString(
                    "dataLezione",
                    "data_lezione",
                    "data",
                    "date",
                    "dataInizio",
                    "data_inizio",
                    "inizio",
                )
        val dedupeCourse =
            infoTeaching?.firstString(
                "adCod",
                "ad_cod",
                "adDes",
                "ad_des",
                "des",
            )
                ?: teaching?.firstString(
                    "adCod",
                    "ad_cod",
                    "adDes",
                    "ad_des",
                    "des",
                )
                ?: item.firstString(
                    "adCod",
                    "ad_cod",
                    "adDes",
                    "ad_des",
                    "insegnamento",
                    "materia",
                )
        val dedupeStart =
            lesson?.firstString(
                "oraInizio",
                "ora_inizio",
                "orarioInizio",
                "inizio",
                "startTime",
            )
                ?: infoLesson?.firstString(
                    "oraInizio",
                    "ora_inizio",
                    "orarioInizio",
                    "inizio",
                    "startTime",
                )
        val dedupeEnd =
            lesson?.firstString(
                "oraFine",
                "ora_fine",
                "orarioFine",
                "fine",
                "endTime",
            )
                ?: infoLesson?.firstString(
                    "oraFine",
                    "ora_fine",
                    "orarioFine",
                    "fine",
                    "endTime",
                )
        val dedupeKey =
            listOfNotNull(
                dedupeDate,
                dedupeCourse,
                dedupeStart,
                dedupeEnd,
                item.firstString(
                    "id",
                    "idPresenza",
                    "id_presenza",
                    "attendanceId"
                ),
            )
                .joinToString("|")
                .ifBlank { item.toString() }
        if (seen.add(dedupeKey)) {
            collected += item
        }
    }

    fun walk(element: JsonElement?) {
        when (element) {
            is JsonObject -> {
                addCandidate(element)
                element.values.forEach(::walk)
            }

            is JsonArray -> element.forEach(::walk)
            is JsonPrimitive -> {
                val content = element.contentOrNull()?.trim() ?: return
                if (content.startsWith("{") || content.startsWith("[")) {
                    walk(parseJson(content))
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return if (collected.isNotEmpty()) {
        collected
    } else {
        extractObjects(payload)
    }
}

private fun RemoteUniBackendServiceEngine.resolveAttendanceLocationStatus(item: JsonObject): String? {
    val verified =
        item.firstBoolean(
            "locationVerified",
            "isLocationVerified",
            "verifiedLocation"
        )
    val locationCode =
        item.firstString("locationCode", "codicePosizione", "locationStatus")
    if (verified == false || locationCode == "0") {
        return "Posizione non verificata"
    }
    if (verified == true || !locationCode.isNullOrBlank()) {
        return if (locationCode == "2") {
            "Posizione validata in aula"
        } else {
            "Posizione verificata"
        }
    }
    return null
}

private fun RemoteUniBackendServiceEngine.buildAttendanceTimeRange(lesson: JsonObject?): String? {
    val start =
        normalizeClockValue(
            lesson?.firstString(
                "oraInizio",
                "ora_inizio",
                "orarioInizio",
                "inizio",
                "startTime",
            ),
        )
    val end =
        normalizeClockValue(
            lesson?.firstString(
                "oraFine",
                "ora_fine",
                "orarioFine",
                "fine",
                "endTime",
            ),
        )

    return when {
        start != null && end != null -> "$start-$end"
        start != null -> start
        end != null -> end
        else -> null
    }
}

private fun RemoteUniBackendServiceEngine.buildTeacherName(teacher: JsonObject?): String? {
    if (teacher == null) {
        return null
    }
    return listOfNotNull(
        teacher.firstString("nome", "name"),
        teacher.firstString("cognome", "surname"),
    )
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .ifBlank { null }
}

private fun RemoteUniBackendServiceEngine.parseDecimalHours(raw: String?): Double? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return value.replace(",", ".").toDoubleOrNull()?.takeIf { it > 0.0 }
}

private fun RemoteUniBackendServiceEngine.formatHours(value: Double): String {
    val intValue = value.toInt().toDouble()
    return if (abs(value - intValue) < 0.0001) {
        intValue.toInt().toString()
    } else {
        value.toString()
    }
}

private fun RemoteUniBackendServiceEngine.extractMoodleItems(payload: JsonElement?): List<FeatureItemData> {
    val root = payload as? JsonObject ?: return emptyList()
    val courses =
        extractMoodleCourseObjects(
            root["coursesPayload"],
            root["recentCoursesPayload"],
            root["enrolledCoursesPayload"],
        )
    val events = extractMoodleEventObjects(root["calendarPayload"])
    val resources =
        extractMoodleResourceItems(root["courseContentsPayload"]) +
                extractMoodleStateResourceItems(root["courseStatePayload"])
    if (courses.isEmpty() && events.isEmpty() && resources.isEmpty()) {
        val debug = root.firstString("debug")?.takeIf { it.isNotBlank() }
        if (debug != null) {
            return listOf(
                FeatureItemData(
                    title = localized(Res.string.backend_moodle_no_data),
                    subtitle = "Diagnostica integrazione",
                    detail = debug,
                ),
            )
        }
        return emptyList()
    }

    val result = mutableListOf<FeatureItemData>()
    courses.take(18).forEach { course ->
        val title = extractMoodleCourseTitle(course) ?: return@forEach
        val shortName = course.firstString("shortname")?.takeIf { it.isNotBlank() }
        val courseCategory =
            course.firstString("coursecategory", "categoryname", "category")
                ?.takeIf { it.isNotBlank() }
        val progress = course.firstInt("progress")
        val endDate =
            course.firstInt("enddate")
                ?.takeIf { it > 0 }
                ?.toLong()
                ?.let(::formatMoodleEpochSeconds)
        val courseUrl =
            course.firstString("viewurl", "courseurl", "url", "link")?.takeIf {
                it.isNotBlank()
            }
        val subtitle = "Corso Moodle"
        val detailParts = mutableListOf<String>()
        courseCategory?.let { detailParts += "Categoria: $it" }
        shortName?.let { detailParts += "Codice: $it" }
        progress?.let { detailParts += "Avanzamento: $it%" }
        endDate?.let { detailParts += "Termine: $it" }
        courseUrl?.let { detailParts += "URL: $it" }
        result +=
            FeatureItemData(
                title = title,
                subtitle = subtitle,
                detail = detailParts.joinToString(" | ").ifBlank { null },
            )
    }

    events.take(10).forEach { event ->
        val title =
            event.firstString("name", "title", "eventname")?.takeIf {
                it.isNotBlank()
            }
                ?: return@forEach
        val timestamp =
            event.firstInt("timestart", "timesortfrom", "timesort", "time")
                ?.toLong()
        val whenLabel = timestamp?.let(::formatMoodleEpochSeconds)
        val eventUrl = extractMoodleEventUrl(event)
        val courseName = extractMoodleEventCourseLabel(event)
        val eventDescription =
            normalizeMoodleHtmlText(
                event.firstString("description", "formatteddescription", "summary", "content")
            )
        val subtitle = whenLabel?.let { "Evento Moodle - $it" } ?: "Evento Moodle"
        val detailParts = mutableListOf<String>()
        courseName?.let { detailParts += "Corso: $it" }
        eventDescription
            ?.takeIf { !it.equals(title, ignoreCase = true) }
            ?.let { detailParts += it.take(180) }
        eventUrl?.let { detailParts += "URL: $it" }
        result +=
            FeatureItemData(
                title = title,
                subtitle = subtitle,
                detail = detailParts.joinToString(" | ").ifBlank { null },
            )
    }

    resources.take(14).forEach { resource ->
        result += resource
    }

    return result.distinctBy { item ->
        listOf(item.title.trim(), item.subtitle?.trim(), item.detail?.trim())
            .joinToString("|")
    }
}

private fun RemoteUniBackendServiceEngine.extractMoodleCourseTitle(course: JsonObject): String? {
    return course.firstString("fullname", "fullnamedisplay", "displayname", "shortname")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.extractMoodleCourseObjects(
    coursesPayload: JsonElement?,
    recentPayload: JsonElement?,
    enrolledPayload: JsonElement? = null,
): List<JsonObject> {
    val primary =
        when (coursesPayload) {
            is JsonObject -> {
                val directCourses = coursesPayload["courses"] as? JsonArray
                if (directCourses != null) {
                    directCourses.mapNotNull { it as? JsonObject }
                } else {
                    extractObjects(coursesPayload)
                }
            }

            is JsonArray -> coursesPayload.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
    val recent =
        when (recentPayload) {
            is JsonArray -> recentPayload.mapNotNull { it as? JsonObject }
            is JsonObject -> extractObjects(recentPayload)
            else -> emptyList()
        }
    val enrolled =
        when (enrolledPayload) {
            is JsonArray -> enrolledPayload.mapNotNull { it as? JsonObject }
            is JsonObject -> extractObjects(enrolledPayload)
            else -> emptyList()
        }
    return (primary + recent + enrolled)
        .filter { course ->
            extractMoodleCourseTitle(course) !=
                    null &&
                    (course.firstInt("id") != null ||
                            course.firstString("viewurl", "courseurl", "url") !=
                            null)
        }
        .distinctBy { course ->
            listOf(
                course.firstInt("id")?.toString().orEmpty(),
                extractMoodleCourseTitle(course).orEmpty(),
            )
                .joinToString("|")
        }
}

private fun RemoteUniBackendServiceEngine.hasMoodleContent(payload: JsonElement?): Boolean {
    val root = payload as? JsonObject ?: return false
    val courses =
        extractMoodleCourseObjects(
            root["coursesPayload"],
            root["recentCoursesPayload"],
            root["enrolledCoursesPayload"],
        )
    val events = extractMoodleEventObjects(root["calendarPayload"])
    val resources =
        extractMoodleResourceItems(root["courseContentsPayload"]) +
                extractMoodleStateResourceItems(root["courseStatePayload"])
    return courses.isNotEmpty() || events.isNotEmpty() || resources.isNotEmpty()
}

private fun RemoteUniBackendServiceEngine.maskDebugUsername(value: String): String {
    val raw = value.trim()
    if (raw.length <= 3) {
        return "***"
    }
    return raw.take(2) + "***" + raw.takeLast(1)
}

private fun RemoteUniBackendServiceEngine.maskDebugToken(value: String): String {
    val raw = value.trim()
    if (raw.length <= 8) {
        return "***"
    }
    return raw.take(4) + "***" + raw.takeLast(2)
}

private fun RemoteUniBackendServiceEngine.maskDebugCookie(value: String): String {
    val normalized = value.trim().substringBefore(";").trim()
    if ("=" !in normalized) {
        return maskDebugToken(normalized)
    }
    val name = normalized.substringBefore("=").trim()
    val rawValue = normalized.substringAfter("=").trim()
    return "$name=${maskDebugToken(rawValue)}"
}

private fun RemoteUniBackendServiceEngine.extractMoodleEventObjects(calendarPayload: JsonElement?): List<JsonObject> {
    if (calendarPayload == null) {
        return emptyList()
    }
    val directEvents =
        when (calendarPayload) {
            is JsonObject -> {
                val eventArray =
                    listOf("events", "items", "actionevents")
                        .firstNotNullOfOrNull { key ->
                            calendarPayload[key] as? JsonArray
                        }
                if (eventArray != null) {
                    eventArray.mapNotNull { it as? JsonObject }
                } else {
                    emptyList()
                }
            }

            is JsonArray -> calendarPayload.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
    val groupedEvents =
        extractObjectsDeep(calendarPayload).flatMap { node ->
            (node["events"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject }
                .orEmpty()
        }
    return (directEvents + groupedEvents)
        .filter { event -> event.firstString("name", "title", "eventname") != null }
        .distinctBy { event ->
            listOf(
                event.firstInt("id")?.toString().orEmpty(),
                event.firstString("name", "title", "eventname")
                    .orEmpty(),
                event.firstInt(
                    "timestart",
                    "timesortfrom",
                    "timesort",
                    "time"
                )
                    ?.toString()
                    .orEmpty(),
            )
                .joinToString("|")
        }
}

private fun RemoteUniBackendServiceEngine.extractMoodleResourceItems(
    courseContentsPayload: JsonElement?
): List<FeatureItemData> {
    val courseEntries =
        when (courseContentsPayload) {
            is JsonArray -> courseContentsPayload.mapNotNull { it as? JsonObject }
            is JsonObject -> extractObjects(courseContentsPayload)
            else -> emptyList()
        }

    if (courseEntries.isEmpty()) {
        return emptyList()
    }

    val result = mutableListOf<FeatureItemData>()
    courseEntries.forEach { courseEntry ->
        val courseTitle =
            courseEntry.firstString("coursetitle", "courseTitle", "fullname", "fullnamedisplay")
                ?.takeIf { it.isNotBlank() }
        val courseShortName =
            courseEntry.firstString("courseshortname", "courseShortname", "shortname")
                ?.takeIf { it.isNotBlank() }
        val sections =
            when (val contents = courseEntry["contents"] ?: courseEntry["sections"]) {
                is JsonArray -> contents.mapNotNull { it as? JsonObject }
                is JsonObject -> extractObjects(contents)
                else -> emptyList()
            }

        sections.forEach { section ->
            val sectionName = normalizeMoodleHtmlText(section.firstString("name", "sectionname"))
            val modules =
                (section["modules"] as? JsonArray)
                    ?.mapNotNull { it as? JsonObject }
                    .orEmpty()
            modules.forEach { module ->
                val title =
                    normalizeMoodleHtmlText(
                        module.firstString("name", "displayname", "title")
                    ) ?: return@forEach
                val moduleUrl = extractMoodleModuleUrl(module)
                val moduleDescription =
                    normalizeMoodleHtmlText(
                        module.firstString("description", "intro", "contentsummary", "summary")
                    )
                if (moduleUrl == null && moduleDescription.isNullOrBlank()) {
                    return@forEach
                }

                val detailParts = mutableListOf<String>()
                courseTitle?.let { detailParts += "Corso: $it" }
                courseShortName
                    ?.takeIf { it != courseTitle }
                    ?.let { detailParts += "Codice: $it" }
                sectionName?.let { detailParts += "Sezione: $it" }
                module.firstString("modname", "purpose", "type")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { detailParts += "Tipo: ${it.replaceFirstChar(Char::uppercaseChar)}" }
                moduleDescription
                    ?.takeIf { !it.equals(title, ignoreCase = true) }
                    ?.let { detailParts += it.take(180) }
                moduleUrl?.let { detailParts += "URL: $it" }

                result +=
                    FeatureItemData(
                        title = title,
                        subtitle =
                            courseTitle?.let { "Risorsa Moodle - $it" } ?: "Risorsa Moodle",
                        detail = detailParts.joinToString(" | ").ifBlank { null },
                    )
            }
        }
    }

    return result.distinctBy { item ->
        listOf(item.title.trim(), item.subtitle?.trim(), item.detail?.trim())
            .joinToString("|")
    }
}

private fun RemoteUniBackendServiceEngine.extractMoodleStateResourceItems(
    courseStatePayload: JsonElement?
): List<FeatureItemData> {
    val courseEntries =
        when (courseStatePayload) {
            is JsonArray -> courseStatePayload.mapNotNull { it as? JsonObject }
            is JsonObject -> extractObjects(courseStatePayload)
            else -> emptyList()
        }

    if (courseEntries.isEmpty()) {
        return emptyList()
    }

    val result = mutableListOf<FeatureItemData>()
    val seenModuleKeys = linkedSetOf<String>()
    courseEntries.forEach { courseEntry ->
        val courseTitle =
            courseEntry.firstString("coursetitle", "courseTitle", "fullname", "fullnamedisplay")
                ?.takeIf { it.isNotBlank() }
        val courseShortName =
            courseEntry.firstString("courseshortname", "courseShortname", "shortname")
                ?.takeIf { it.isNotBlank() }
        collectMoodleStateResourceItems(
            node = courseEntry["state"] ?: courseEntry["data"] ?: courseEntry,
            courseTitle = courseTitle,
            courseShortName = courseShortName,
            currentSectionName = null,
            target = result,
            seenModuleKeys = seenModuleKeys,
        )
    }

    return result.distinctBy { item ->
        listOf(item.title.trim(), item.subtitle?.trim(), item.detail?.trim())
            .joinToString("|")
    }
}

private fun RemoteUniBackendServiceEngine.collectMoodleStateResourceItems(
    node: JsonElement?,
    courseTitle: String?,
    courseShortName: String?,
    currentSectionName: String?,
    target: MutableList<FeatureItemData>,
    seenModuleKeys: MutableSet<String>,
) {
    when (node) {
        is JsonArray -> node.forEach { child ->
            collectMoodleStateResourceItems(
                node = child,
                courseTitle = courseTitle,
                courseShortName = courseShortName,
                currentSectionName = currentSectionName,
                target = target,
                seenModuleKeys = seenModuleKeys,
            )
        }

        is JsonObject -> {
            val nextSectionName =
                if (isLikelyMoodleStateSectionNode(node)) {
                    normalizeMoodleHtmlText(node.firstString("name", "sectionname", "title"))
                        ?: currentSectionName
                } else {
                    currentSectionName
                }

            if (isLikelyMoodleStateModuleNode(node)) {
                val title =
                    normalizeMoodleHtmlText(node.firstString("name", "displayname", "title"))
                val url = extractMoodleStateModuleUrl(node)
                val description =
                    normalizeMoodleHtmlText(
                        node.firstString("description", "summary", "intro", "content")
                    )
                if (!title.isNullOrBlank() && (url != null || !description.isNullOrBlank())) {
                    val moduleKey =
                        buildMoodleStateModuleKey(
                            node = node,
                            title = title,
                            url = url,
                            courseTitle = courseTitle,
                            currentSectionName = nextSectionName,
                        )
                    if (seenModuleKeys.add(moduleKey)) {
                        val detailParts = mutableListOf<String>()
                        courseTitle?.let { detailParts += "Corso: $it" }
                        courseShortName
                            ?.takeIf { it != courseTitle }
                            ?.let { detailParts += "Codice: $it" }
                        nextSectionName?.let { detailParts += "Sezione: $it" }
                        node.firstString("modname", "module", "modulename", "type")
                            ?.takeIf { it.isNotBlank() }
                            ?.let { detailParts += "Tipo: ${it.replaceFirstChar(Char::uppercaseChar)}" }
                        description
                            ?.takeIf { !it.equals(title, ignoreCase = true) }
                            ?.let { detailParts += it.take(180) }
                        url?.let { detailParts += "URL: $it" }

                        target +=
                            FeatureItemData(
                                title = title,
                                subtitle =
                                    courseTitle?.let { "Risorsa Moodle - $it" } ?: "Risorsa Moodle",
                                detail = detailParts.joinToString(" | ").ifBlank { null },
                            )
                    }
                }
            }

            node.values.forEach { child ->
                collectMoodleStateResourceItems(
                    node = child,
                    courseTitle = courseTitle,
                    courseShortName = courseShortName,
                    currentSectionName = nextSectionName,
                    target = target,
                    seenModuleKeys = seenModuleKeys,
                )
            }
        }

        else -> Unit
    }
}

private fun RemoteUniBackendServiceEngine.buildMoodleStateModuleKey(
    node: JsonObject,
    title: String,
    url: String?,
    courseTitle: String?,
    currentSectionName: String?,
): String {
    val moduleId =
        node.firstInt("cmid", "coursemoduleid", "instance")
            ?.toString()
            ?.takeIf { it.isNotBlank() }
    return listOf(
        moduleId.orEmpty(),
        title.trim(),
        url?.trim().orEmpty(),
        courseTitle?.trim().orEmpty(),
        currentSectionName?.trim().orEmpty(),
    )
        .joinToString("|")
}

private fun RemoteUniBackendServiceEngine.isLikelyMoodleStateSectionNode(node: JsonObject): Boolean {
    val hasSectionContainer =
        listOf("cms", "modules", "cmlist", "cmitems", "activities")
            .any { key -> node[key] != null }
    val title = node.firstString("name", "sectionname", "title")
    return hasSectionContainer && !title.isNullOrBlank()
}

private fun RemoteUniBackendServiceEngine.isLikelyMoodleStateContainerNode(node: JsonObject): Boolean {
    return listOf("sections", "cms", "modules", "cmlist", "cmitems", "activities")
        .any { key -> node[key] != null }
}

private fun RemoteUniBackendServiceEngine.isLikelyMoodleStateModuleNode(node: JsonObject): Boolean {
    if (isLikelyMoodleStateContainerNode(node)) {
        return false
    }

    node.firstString("name", "displayname", "title")?.takeIf { it.isNotBlank() }
        ?: return false
    val url = extractMoodleStateModuleUrl(node)
    if (url != null &&
        ("/mod/" in url || "/pluginfile.php" in url || "/course/view.php" in url)
    ) {
        return true
    }
    val hasModuleName = !node.firstString("modname", "module", "modulename").isNullOrBlank()
    val hasModuleId =
        node.firstInt("cmid", "coursemoduleid", "instance") != null
    return hasModuleName || hasModuleId
}

private fun RemoteUniBackendServiceEngine.extractMoodleStateModuleUrl(node: JsonObject): String? {
    node.firstString("url", "viewurl", "link", "activityurl", "fileurl")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let { return it }

    val moduleContents =
        (node["contents"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
    moduleContents.firstNotNullOfOrNull { content ->
        content.firstString("fileurl", "url", "viewurl", "link")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }?.let { return it }

    if (isLikelyMoodleStateContainerNode(node)) {
        return null
    }

    return extractStringValuesDeep(node).firstOrNull { candidate ->
        candidate.startsWith("http://") || candidate.startsWith("https://")
    }
}

private fun RemoteUniBackendServiceEngine.extractMoodleEventCourseLabel(event: JsonObject): String? {
    return event.firstString(
        "course",
        "coursename",
        "coursefullname",
        "shortname",
    )
        ?.takeIf { it.isNotBlank() }
        ?: event.objectOrNull("course")
            ?.firstString("fullname", "fullnamedisplay", "shortname", "displayname", "name")
            ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.extractMoodleEventUrl(event: JsonObject): String? {
    return event.firstString("url", "viewurl", "link")
        ?.takeIf { it.isNotBlank() }
        ?: event.objectOrNull("action")
            ?.firstString("url", "viewurl", "link")
            ?.takeIf { it.isNotBlank() }
        ?: event.objectOrNull("course")
            ?.firstString("viewurl", "url")
            ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.extractMoodleModuleUrl(module: JsonObject): String? {
    module.firstString("url", "viewurl", "link", "externalurl")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let { return it }

    val moduleContents =
        (module["contents"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
    return moduleContents.firstNotNullOfOrNull { content ->
        content.firstString("fileurl", "url", "viewurl")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }
}

private fun RemoteUniBackendServiceEngine.normalizeMoodleHtmlText(raw: String?): String? {
    val content = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return content
        .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
        .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&#39;", "'", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace(Regex("\\s+"), " ")
        .trim()
        .takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.formatMoodleEpochSeconds(seconds: Long): String {
    val dateTime =
        kotlin.time.Instant.fromEpochSeconds(seconds)
            .toLocalDateTime(TimeZone.currentSystemDefault())
    val day = dateTime.day.toString().padStart(2, '0')
    val month = dateTime.month.number.toString().padStart(2, '0')
    val year = dateTime.year
    val hour = dateTime.hour.toString().padStart(2, '0')
    val minute = dateTime.minute.toString().padStart(2, '0')
    return "$day/$month/$year $hour:$minute"
}

private fun RemoteUniBackendServiceEngine.extractContactItems(payload: JsonElement?): List<FeatureItemData> {
    val contactObjects = extractContactObjects(payload)
    val items =
        contactObjects.mapIndexed { index, item ->
            val fullName =
                listOf(
                    item.firstString("cognome", "surname"),
                    item.firstString("nome", "name"),
                )
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" ")
                    .trim()

            val title =
                if (fullName.isNotBlank()) {
                    fullName
                } else {
                    item.firstString(
                        "struttura",
                        "structure",
                        "email_utente",
                        "email"
                    )
                        ?: "Contatto ${index + 1}"
                }

            val subtitle =
                item.firstString("email_utente", "email")
                    ?: listOfNotNull(
                        item.firstString(
                            "tel1",
                            "tel2",
                            "tel3",
                            "tel4",
                            "telefono",
                            "phone",
                            "mobile",
                        ),
                        item.firstString(
                            "edificio",
                            "building"
                        ),
                        item.firstString("citta", "city"),
                    )
                        .filter { it.isNotBlank() }
                        .joinToString(" - ")
                        .ifBlank { null }

            val phones =
                listOfNotNull(
                    item.firstString("tel1"),
                    item.firstString("tel2"),
                    item.firstString("tel3"),
                    item.firstString("tel4"),
                    item.firstString("telefono"),
                    item.firstString("phone"),
                    item.firstString("mobile"),
                )
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()

            val phoneDetail =
                phones
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(separator = " | ", prefix = "Tel: ")

            val detail =
                listOfNotNull(
                    item.firstString("struttura", "structure"),
                    item.firstString("indirizzo", "address"),
                    phoneDetail,
                )
                    .filter { it.isNotBlank() }
                    .joinToString(" | ")
                    .ifBlank { null }

            FeatureItemData(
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
    return items
}

private fun RemoteUniBackendServiceEngine.extractContactObjects(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()
    val seen = mutableSetOf<String>()

    fun addContactCandidate(item: JsonObject) {
        val hasContactFields =
            item.firstString(
                "nome",
                "cognome",
                "email_utente",
                "email",
                "tel1",
                "tel2",
                "tel3",
                "tel4",
                "struttura",
                "indirizzo",
                "citta",
            ) != null
        if (!hasContactFields) {
            return
        }
        val key =
            listOf(
                item.firstString("nome", "name"),
                item.firstString("cognome", "surname"),
                item.firstString("email_utente", "email"),
                item.firstString("tel1"),
                item.firstString("tel2"),
                item.firstString("struttura", "structure"),
                item.firstString("indirizzo", "address"),
                item.firstString("citta", "city"),
            )
                .joinToString("|") { it?.trim().orEmpty() }
                .ifBlank { item.toString() }
        if (seen.add(key)) {
            collected += item
        }
    }

    fun walk(node: JsonElement?) {
        when (node) {
            is JsonArray -> node.forEach { child -> walk(child) }
            is JsonObject -> {
                addContactCandidate(node)
                node.values.forEach { child -> walk(child) }
            }

            is JsonPrimitive -> {
                val content = node.contentOrNull()?.trim() ?: return
                if (content.startsWith("{") || content.startsWith("[")) {
                    val nested = parseJson(content)
                    walk(nested)
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return collected
}

private fun RemoteUniBackendServiceEngine.extractNewsItems(payload: JsonElement?): List<FeatureItemData> {
    val seen = mutableSetOf<String>()
    val items =
        extractObjectsDeep(payload)
            .mapNotNull { item ->
                val normalizedTitle =
                    normalizeNewsText(
                        item.firstString(
                            "title",
                            "titolo",
                            "newsTitle",
                        )
                    )
                val normalizedMessage =
                    normalizeNewsText(
                        item.firstString(
                            "messaggio",
                            "message",
                        )
                    )
                val normalizedContent =
                    normalizeNewsText(
                        item.firstString(
                            "contenuto",
                            "content",
                        )
                    )
                val summary =
                    normalizeNewsText(
                        item.firstString(
                            "descrizione",
                            "description",
                        )
                    )

                // Legacy app preview extraction: title -> message ->
                // content,
                // but skip URL-only values that would render as broken
                // preview text.
                val previewSource =
                    firstNonLinkNewsText(
                        normalizedTitle,
                        normalizedMessage,
                        normalizedContent,
                        summary,
                    )
                        ?: return@mapNotNull null
                val previewText = previewSource.take(120)

                val dateRaw =
                    item.firstString(
                        "data",
                        "date",
                        "dataPubblicazione"
                    )
                val date = normalizeDateTime(dateRaw)
                val typeLabel =
                    newsTypeLabel(
                        item.firstString(
                            "tipo",
                            "type",
                            "__newsSourceType",
                            "categoria",
                            "newsType",
                        ),
                    )
                val subtitle =
                    listOfNotNull(typeLabel, date)
                        .filter { it.isNotBlank() }
                        .joinToString(" - ")
                        .ifBlank { null }

                val link = item.firstString("link", "url")
                val fullSource =
                    firstNonLinkNewsText(
                        normalizedContent,
                        normalizedMessage,
                        normalizedTitle,
                        summary,
                    )
                val fullText = formatNewsText(fullSource)
                val detail =
                    buildString {
                        if (!summary.isNullOrBlank() &&
                            summary != fullText
                        ) {
                            append(summary)
                            append("\n\n")
                        }
                        append(fullText)
                        if (!link.isNullOrBlank()) {
                            append("\n\nFonte: ")
                            append(link)
                        }
                    }
                        .trim()
                        .ifBlank { null }

                val dedupeKey =
                    listOf(
                        item.firstString("id")
                            ?.trim()
                            .orEmpty(),
                        typeLabel.orEmpty(),
                        date.orEmpty(),
                        previewText,
                    )
                        .joinToString("|")
                if (!seen.add(dedupeKey)) {
                    return@mapNotNull null
                }

                val sortKey = parseDateTimeForSort(dateRaw)
                sortKey to
                        FeatureItemData(
                            title = previewText,
                            subtitle = subtitle,
                            detail = detail,
                        )
            }
            .sortedByDescending { it.first }
            .map { it.second }
    return if (items.isNotEmpty()) items else extractGenericFeatureItems(payload)
}

private suspend fun RemoteUniBackendServiceEngine.loadNewsPayload(user: BackendUser): JsonElement? =
    coroutineScope {
        val ateneoDeferred = async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS) }
        val departmentDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_DEPARTMENT) }
        val courseDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_COURSE) }
        val ateneoArchiveDeferred =
            async {
                loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_UNIVERSITY)
            }
        val departmentArchiveDeferred =
            async {
                loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_DEPARTMENT)
            }
        val courseArchiveDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.NEWS_ARCHIVE_COURSE) }
        val latestDeferred =
            async { loadNewsPayloadFromSync(user, SyncServiceId.LATEST_NEWS) }

        val ateneo = ateneoDeferred.await()
        val department = departmentDeferred.await()
        val course = courseDeferred.await()
        val ateneoArchive = ateneoArchiveDeferred.await()
        val departmentArchive = departmentArchiveDeferred.await()
        val courseArchive = courseArchiveDeferred.await()
        val latest = latestDeferred.await()

        val allNewsObjects =
            (collectNewsObjects(ateneo, "Ateneo") +
                    collectNewsObjects(department, "Dipartimento") +
                    collectNewsObjects(course, "Corso di studi") +
                    collectNewsObjects(ateneoArchive, "Ateneo") +
                    collectNewsObjects(departmentArchive, "Dipartimento") +
                    collectNewsObjects(courseArchive, "Corso di studi") +
                    collectNewsObjects(latest, null))
                .distinctBy { item ->
                    listOf(
                        item.firstString("id")?.trim().orEmpty(),
                        item.firstString(
                            "title",
                            "titolo",
                            "newsTitle"
                        )
                            ?.trim()
                            .orEmpty(),
                        item.firstString(
                            "data",
                            "date",
                            "dataPubblicazione"
                        )
                            ?.trim()
                            .orEmpty(),
                        item.firstString(
                            "tipo",
                            "type",
                            "__newsSourceType",
                        )
                            ?.trim()
                            .orEmpty(),
                    )
                        .joinToString("|")
                }

        if (allNewsObjects.isEmpty()) {
            return@coroutineScope null
        }
        return@coroutineScope JsonArray(allNewsObjects)
    }

private suspend fun RemoteUniBackendServiceEngine.loadNewsPayloadFromSync(
    user: BackendUser,
    serviceId: Int,
): JsonElement? {
    // Asset legacy: sync NEWS requests are sent with `params: null`.
    return withTimeoutOrNull(8_000) {
        runCatching { loadFeatureFromSyncWithNullParams(user, serviceId) }.getOrNull()
    }
}

private suspend fun RemoteUniBackendServiceEngine.loadFeatureFromSyncWithNullParams(
    user: BackendUser,
    serviceId: Int,
): JsonElement? {
    val token =
        user.token ?: throw IllegalStateException("Token mancante nella sessione.")
    val password =
        user.password
            ?: throw IllegalStateException("Password mancante nella sessione.")
    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
            ?: "uuid"
    val payload = buildJsonObject {
        put("token", token)
        put("uuid", deviceUid)
        put("id_servizio", serviceId)
        put("pass", password)
        put("params", JsonNull)
    }

    val response = postJson(ApiConfig.syncServiceEndpoint, payload)
    if (response.statusCode !in 200..299) {
        return null
    }
    return response.payload
}

private fun RemoteUniBackendServiceEngine.collectNewsObjects(
    payload: JsonElement?,
    fallbackType: String?,
): List<JsonObject> {
    return extractObjectsDeep(payload).map { item ->
        val explicitType =
            item.firstString(
                "tipo",
                "type",
                "__newsSourceType",
                "categoria",
                "newsType",
            )
        if (newsTypeLabel(explicitType) != null || fallbackType.isNullOrBlank()) {
            return@map item
        }
        val mutable = item.toMutableMap()
        mutable["__newsSourceType"] = JsonPrimitive(fallbackType)
        JsonObject(mutable)
    }
}

internal suspend fun RemoteUniBackendServiceEngine.loginTransportAndExtractSessionCookie(user: BackendUser): String {
    val username =
        user.username
            ?: throw IllegalStateException("Username mancante nella sessione.")
    val password =
        user.password
            ?: throw IllegalStateException("Password mancante nella sessione.")
    val formBody =
        "username=${username.encodeURLParameter()}&password=${password.encodeURLParameter()}"

    val response =
        client.post(ApiConfig.transportLoginEndpoint) {
            header(
                HttpHeaders.ContentType,
                ContentType.Application.FormUrlEncoded.toString(),
            )
            header(HttpHeaders.Origin, ApiConfig.transportBase)
            header("Referer", ApiConfig.transportHomeEndpoint)
            setBody(formBody)
        }

    if (response.status.value !in 200..399) {
        throw IllegalStateException(
            "Login trasporti fallito (HTTP ${response.status.value})."
        )
    }

    val responseBody = runCatching { response.bodyAsText() }.getOrDefault("")
    val linkedHomeUrl =
        listOfNotNull(
            normalizeTransportSessionHomeUrl(response.headers[HttpHeaders.Location]),
            extractTransportLinkedUrl(html = responseBody, scriptName = "home.php")
                ?.let(::normalizeTransportSessionHomeUrl),
        )
            .firstOrNull()

    val redirectCookie =
        linkedHomeUrl?.let { redirectUrl ->
                runCatching {
                    client.get(redirectUrl)
                }
                    .getOrNull()
                    ?.let { extractPhpSessionCookie(it.headers) }
        }

    val sessionHandle =
        buildTransportSessionHandle(
            cookieHeader =
                extractPhpSessionCookie(response.headers)
                    ?: redirectCookie
                    ?: extractPhpSessionCookieFromClientJar(),
            homeUrl = linkedHomeUrl,
        )
    if (sessionHandle != null) {
        return sessionHandle
    }

    val recoveredCookie =
        extractPhpSessionCookie(response.headers)
            ?: redirectCookie
            ?: runCatching { client.get(ApiConfig.transportHomeEndpoint) }
                .getOrNull()
                ?.let { extractPhpSessionCookie(it.headers) }
            ?: extractPhpSessionCookieFromClientJar()

    return buildTransportSessionHandle(
        cookieHeader = recoveredCookie,
        homeUrl = linkedHomeUrl,
    )
        ?: throw IllegalStateException(
            "Login trasporti fallito: sessione non recuperabile (status=${response.status.value})."
        )
}

private fun RemoteUniBackendServiceEngine.extractPhpSessionCookie(headers: Headers): String? {
    val phpSessionValue =
        headers.getAll(HttpHeaders.SetCookie)?.firstNotNullOfOrNull { setCookie ->
            Regex("(?i)(?:^|;\\s*)PHPSESSID=([^;\\s]+)")
                .find(setCookie)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }
    return phpSessionValue?.let { "PHPSESSID=$it" }
}

private suspend fun RemoteUniBackendServiceEngine.extractPhpSessionCookieFromClientJar(): String? {
    val cookie =
        runCatching { client.cookies(Url(ApiConfig.transportBase)) }
            .getOrNull()
            ?.firstOrNull {
                it.name.equals("PHPSESSID", ignoreCase = true) &&
                        it.value.isNotBlank()
            }
            ?: return null
    return "PHPSESSID=${cookie.value}"
}

internal fun RemoteUniBackendServiceEngine.buildTransportSessionHandle(
    cookieHeader: String?,
    homeUrl: String?,
): String? {
    val normalizedHomeUrl = normalizeTransportSessionHomeUrl(homeUrl)
    val normalizedCookie = transportHttpCookieHeaderOrNull(cookieHeader.orEmpty())
    if (normalizedHomeUrl != null) {
        if (normalizedCookie != null) {
            transportCookieByHomeUrl[normalizedHomeUrl] = normalizedCookie
            return "$TRANSPORT_SID_SESSION_PREFIX$normalizedHomeUrl|cookie:$normalizedCookie"
        }
        return "$TRANSPORT_SID_SESSION_PREFIX$normalizedHomeUrl"
    }
    return normalizedCookie
}

internal fun RemoteUniBackendServiceEngine.transportSessionCookieHeader(
    sessionHandle: String
): String? {
    val directCookie = transportHttpCookieHeaderOrNull(sessionHandle)
    if (directCookie != null) {
        return directCookie
    }
    val homeUrl = transportSessionLinkedHomeUrl(sessionHandle) ?: return null
    return transportCookieByHomeUrl[homeUrl]
}

internal fun RemoteUniBackendServiceEngine.transportSessionLinkedHomeUrl(
    sessionHandle: String
): String? {
    val trimmed = sessionHandle.trim()
    val handleWithoutCookie = if (trimmed.contains("|cookie:")) {
        trimmed.substringBefore("|cookie:")
    } else {
        trimmed
    }
    if (!handleWithoutCookie.startsWith(TRANSPORT_SID_SESSION_PREFIX)) {
        return null
    }
    return normalizeTransportSessionHomeUrl(
        handleWithoutCookie.removePrefix(TRANSPORT_SID_SESSION_PREFIX)
    )
}

private fun RemoteUniBackendServiceEngine.normalizeTransportSessionHomeUrl(rawUrl: String?): String? {
    val candidate =
        rawUrl
            ?.let(::decodeTransportHtmlText)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
    val absoluteUrl =
        when {
            candidate.startsWith("http://", ignoreCase = true) ||
                    candidate.startsWith("https://", ignoreCase = true) -> candidate

            candidate.startsWith("/") -> "${ApiConfig.transportBase}$candidate"
            candidate.contains("home.php", ignoreCase = true) ->
                "${ApiConfig.transportBase}/${candidate.trimStart('/')}"

            else -> return null
        }
    if (!absoluteUrl.substringBefore('?').contains("home.php", ignoreCase = true)) {
        return null
    }
    val parsed = runCatching { Url(absoluteUrl) }.getOrNull() ?: return null
    val sid =
        parsed.parameters["sid"]
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
    val username =
        parsed.parameters["username"]
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    return buildString {
        append(ApiConfig.transportPortalHomeEndpoint)
        append("?sid=")
        append(sid.encodeURLParameter())
        if (!username.isNullOrBlank()) {
            append("&username=")
            append(username.encodeURLParameter())
        }
    }
}

private fun RemoteUniBackendServiceEngine.transportSessionLinkedUrl(
    sessionHandle: String,
    scriptName: String,
): String? {
    val homeUrl = transportSessionLinkedHomeUrl(sessionHandle) ?: return null
    val homeBaseUrl = homeUrl.substringBefore('?')
    if (!homeBaseUrl.endsWith("home.php", ignoreCase = true)) {
        return null
    }
    val query = homeUrl.substringAfter('?', "")
    val targetBaseUrl = homeBaseUrl.removeSuffix("home.php") + scriptName
    return if (query.isBlank()) {
        targetBaseUrl
    } else {
        "$targetBaseUrl?$query"
    }
}

private fun RemoteUniBackendServiceEngine.transportSessionQueryValue(
    sessionHandle: String,
    name: String,
): String? {
    val homeUrl = transportSessionLinkedHomeUrl(sessionHandle) ?: return null
    return runCatching { Url(homeUrl) }
        .getOrNull()
        ?.parameters
        ?.get(name)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

internal suspend fun RemoteUniBackendServiceEngine.fetchTransportBookingsPayload(
    routeCode: String,
    sessionCookie: String,
): JsonElement? {
    val url =
        URLBuilder(ApiConfig.transportBookingsEndpoint)
            .apply {
                parameters.append("id", routeCode)
                parameters.append("order", "desc")
                parameters.append("offset", "0")
                parameters.append("limit", "50")
            }
            .buildString()
    val requestUrl = transportFormUrl(url)
    val referer = transportFormUrl(ApiConfig.transportBookingsPageEndpoint)

    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/plain, */*")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header("Referer", referer)
            header("X-Requested-With", "XMLHttpRequest")
        }
    if (response.status.value !in 200..299) {
        throw IllegalStateException(
            localized(Res.string.backend_transport_booking_error_http, response.status.value)
        )
    }
    return parseJson(response.bodyAsText())
}

internal suspend fun RemoteUniBackendServiceEngine.submitTransportFormPost(
    endpoint: String,
    sessionCookie: String,
    fields: Map<String, String>,
    referer: String = ApiConfig.transportBookingsPageEndpoint,
    isAjaxRequest: Boolean = false,
): TransportHttpResponse {
    val formBody =
        fields.entries
            .filter { (name, _) -> name.trim().isNotBlank() }
            .joinToString("&") { (name, value) ->
                "${name.encodeURLParameter()}=${value.encodeURLParameter()}"
            }
    if (formBody.isBlank()) {
        throw IllegalArgumentException("Parametri richiesta trasporti mancanti.")
    }
    val requestEndpoint = transportFormUrl(endpoint)
    val requestReferer = transportFormUrl(referer)

    val response =
        client.post(requestEndpoint) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(
                HttpHeaders.ContentType,
                ContentType.Application.FormUrlEncoded.toString(),
            )
            header(
                HttpHeaders.Accept,
                if (isAjaxRequest) {
                    "*/*"
                } else {
                    "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                },
            )
            header(HttpHeaders.Origin, ApiConfig.transportBase)
            header("Referer", requestReferer)
            if (isAjaxRequest) {
                header("X-Requested-With", "XMLHttpRequest")
            }
            setBody(formBody)
        }
    return TransportHttpResponse(
        statusCode = response.status.value,
        body = response.bodyAsText(),
    )
}

internal fun RemoteUniBackendServiceEngine.buildTransportDateVariants(input: String): TransportDateVariants {
    val trimmed = input.trim()
    val slashMatch = Regex("^(\\d{2})/(\\d{2})/(\\d{4})$").find(trimmed)
    if (slashMatch != null) {
        val day = slashMatch.groupValues[1]
        val month = slashMatch.groupValues[2]
        val year = slashMatch.groupValues[3]
        return TransportDateVariants(
            primary = "$day/$month/$year",
            alternate = "$year-$month-$day",
        )
    }

    val isoMatch = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(trimmed)
    if (isoMatch != null) {
        val year = isoMatch.groupValues[1]
        val month = isoMatch.groupValues[2]
        val day = isoMatch.groupValues[3]
        return TransportDateVariants(
            primary = "$day/$month/$year",
            alternate = "$year-$month-$day",
        )
    }

    return TransportDateVariants(primary = trimmed, alternate = trimmed)
}

internal fun RemoteUniBackendServiceEngine.normalizedTransportSessionCookie(sessionCookie: String): String {
    return sessionCookie.trim().substringBefore(";").trim()
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportSessionBookingContext(
    user: BackendUser?,
    sessionCookie: String,
    routeCandidates: List<TransportRouteOption>,
): TransportSessionBookingContext {
    val htmlPages = loadTransportDiscoveryHtmlPages(sessionCookie)

    val discoveredFromHtml =
        htmlPages.flatMap { html -> parseTransportRouteOptionsFromHtml(html) }

    val mergedRouteByCode = mutableMapOf<String, TransportRouteOption>()
    (routeCandidates + discoveredFromHtml).forEach { option ->
        val key = option.code.transportRouteLookupKey()
        val existing = mergedRouteByCode[key]
        mergedRouteByCode[key] =
            mergeTransportRouteOptionDetails(existing, option)
    }

    if (mergedRouteByCode.isNotEmpty()) {
        val enriched =
            mergedRouteByCode.mapValues { (_, option) ->
                var current = option
                htmlPages.forEach { html ->
                    current =
                        mergeTransportRouteOptionDetails(
                            current,
                            parseTransportRouteContextFromHtml(
                                html = html,
                                routeCode = current.code,
                                fallbackLabel =
                                    current.label,
                            ),
                        )
                }
                current
            }
        mergedRouteByCode.clear()
        mergedRouteByCode.putAll(enriched)
    }

    val deleteEndpoint =
        htmlPages.firstNotNullOfOrNull { html ->
            discoverTransportDeleteEndpointFromHtmlJavascript(html)
        }

    val matricola =
        user?.matricola?.takeIf { it.isNotBlank() }
            ?: user?.matId?.takeIf { it.isNotBlank() }
            ?: htmlPages.firstNotNullOfOrNull { html ->
                extractTransportInputValue(
                    html = html,
                    "matr",
                    "matricola",
                    "mat_id",
                    "mat",
                )
            }
    val username =
        user?.username?.takeIf { it.isNotBlank() }
            ?: htmlPages.firstNotNullOfOrNull { html ->
                extractTransportInputValue(
                    html = html,
                    "username",
                    "user",
                    "utente",
                    "usr",
                )
            }
            ?: transportSessionQueryValue(sessionCookie, "username")
    val sid =
        htmlPages.firstNotNullOfOrNull { html ->
            extractTransportInputValue(
                html = html,
                "sid",
                "sessionid",
                "session_id",
                "php_sid",
            )
        }
            ?: transportSessionQueryValue(sessionCookie, "sid")

    return TransportSessionBookingContext(
        matricola = matricola,
        username = username,
        sid = sid,
        routesByCode = mergedRouteByCode.toMap(),
        discoveredDeleteEndpoint = deleteEndpoint,
    )
}

private suspend fun RemoteUniBackendServiceEngine.fetchTransportPageHtml(
    endpoint: String,
    sessionCookie: String,
): String? {
    val requestEndpoint = transportSessionAwareUrl(sessionCookie, endpoint)
    val response =
        runCatching {
            client.get(requestEndpoint) {
                transportSessionCookieHeader(sessionCookie)?.let {
                    header(HttpHeaders.Cookie, it)
                }
                header(HttpHeaders.Accept, "text/html, */*")
            }
        }
            .getOrNull()
            ?: return null
    if (response.status.value !in 200..299) {
        return null
    }
    return response.bodyAsText()
}

private suspend fun RemoteUniBackendServiceEngine.loadTransportDiscoveryHtmlPages(
    sessionCookie: String,
): List<String> {
    val htmlByEndpoint = linkedMapOf<String, String>()

    suspend fun collectHtml(endpoint: String?) {
        val normalizedEndpoint =
            endpoint
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return
        if (htmlByEndpoint.containsKey(normalizedEndpoint)) {
            return
        }
        fetchTransportPageHtml(
            endpoint = normalizedEndpoint,
            sessionCookie = sessionCookie,
        )?.takeIf { it.isNotBlank() }
            ?.let { htmlByEndpoint[normalizedEndpoint] = it }
    }

    listOf(
        transportSessionLinkedHomeUrl(sessionCookie),
        transportSessionLinkedUrl(sessionCookie, "richieste.php"),
        ApiConfig.transportHomeEndpoint,
        ApiConfig.transportPortalHomeEndpoint,
        ApiConfig.transportRequestsEndpoint,
    ).forEach { endpoint ->
        collectHtml(endpoint)
    }

    htmlByEndpoint.values
        .flatMap { html ->
            listOfNotNull(
                extractTransportLinkedUrl(html = html, scriptName = "home.php"),
                extractTransportLinkedUrl(html = html, scriptName = "richieste.php"),
            )
        }
        .distinct()
        .forEach { linkedEndpoint ->
            collectHtml(linkedEndpoint)
        }

    return htmlByEndpoint.values.distinct()
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportSid(sessionCookie: String): String? {
    transportSessionQueryValue(sessionCookie, "sid")?.let { return it }
    return discoverTransportInputValue(
        sessionCookie = sessionCookie,
        "sid",
        "sessionid",
        "session_id",
    )
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportMatricola(sessionCookie: String): String? {
    return discoverTransportInputValue(
        sessionCookie = sessionCookie,
        "matr",
        "matricola",
        "mat_id",
        "mat",
    )
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportUsername(sessionCookie: String): String? {
    transportSessionQueryValue(sessionCookie, "username")?.let { return it }
    return discoverTransportInputValue(
        sessionCookie = sessionCookie,
        "username",
        "user",
        "utente",
        "usr",
    )
}

internal suspend fun RemoteUniBackendServiceEngine.primeTransportBookingSelection(
    sessionCookie: String,
    date: String,
    direction: String,
): String? {
    // Flusso HAR reale: reset=1, aggiunta iniziale come Andata e successivo change=<data>&tipo=<finale>.
    val normalizedDirection =
        when (direction.trim()) {
            "2", "3" -> direction.trim()
            else -> "1"
        }

    ensureTransportBookingStepAccepted(
        stepName = "aj_tmp_crea_prenotazioni.reset",
        response =
            submitTransportFormPost(
                endpoint = ApiConfig.transportTempCreateBookingEndpoint,
                sessionCookie = sessionCookie,
                fields = linkedMapOf("reset" to "1"),
                referer = ApiConfig.transportCreateBookingEndpoint,
                isAjaxRequest = true,
            ),
    )
    var draftSnapshot =
        runCatching {
            fetchTransportTemporaryBookingDraft(sessionCookie = sessionCookie)
        }
            .getOrNull()
    draftSnapshot
        ?.takeIf { it.isNotBlank() }
        ?.let { ensureTransportBookingBodyAccepted("aj_tmp_crea_prenotazioni.read", it) }
    ensureTransportBookingStepAccepted(
        stepName = "aj_tmp_crea_prenotazioni.add_date",
        response =
            submitTransportFormPost(
                endpoint = ApiConfig.transportTempCreateBookingEndpoint,
                sessionCookie = sessionCookie,
                fields =
                    linkedMapOf(
                        "dates" to date,
                        "tipi" to "1",
                    ),
                referer = ApiConfig.transportCreateBookingEndpoint,
                isAjaxRequest = true,
            ),
    )
    draftSnapshot =
        runCatching {
            fetchTransportTemporaryBookingDraft(sessionCookie = sessionCookie)
        }
            .getOrNull()
    draftSnapshot
        ?.takeIf { it.isNotBlank() }
        ?.let { ensureTransportBookingBodyAccepted("aj_tmp_crea_prenotazioni.read", it) }
    if (normalizedDirection != "1") {
        ensureTransportBookingStepAccepted(
            stepName = "aj_tmp_crea_prenotazioni.change_type",
            response =
                submitTransportFormPost(
                    endpoint = ApiConfig.transportTempCreateBookingEndpoint,
                    sessionCookie = sessionCookie,
                    fields =
                        linkedMapOf(
                            "change" to date,
                            "tipo" to normalizedDirection,
                        ),
                    referer = ApiConfig.transportCreateBookingEndpoint,
                    isAjaxRequest = true,
                ),
        )
        draftSnapshot =
            runCatching {
                fetchTransportTemporaryBookingDraft(sessionCookie = sessionCookie)
            }
                .getOrNull()
        draftSnapshot
            ?.takeIf { it.isNotBlank() }
            ?.let { ensureTransportBookingBodyAccepted("aj_tmp_crea_prenotazioni.read", it) }
    }
    return draftSnapshot
}

private suspend fun RemoteUniBackendServiceEngine.fetchTransportTemporaryBookingDraft(
    sessionCookie: String,
): String {
    val requestUrl =
        transportFormUrl(
            "${ApiConfig.transportTempCreateBookingEndpoint}?order=desc",
        )
    val referer = transportFormUrl(ApiConfig.transportCreateBookingEndpoint)
    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/javascript, */*; q=0.01")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header("Referer", referer)
            header("X-Requested-With", "XMLHttpRequest")
        }
    return response.bodyAsText()
}

private suspend fun RemoteUniBackendServiceEngine.discoverTransportDeleteEndpointFromJavascript(
    sessionCookie: String,
): String? {
    val html =
        fetchTransportPageHtml(
            endpoint = ApiConfig.transportBookingsPageEndpoint,
            sessionCookie = sessionCookie,
        )
            ?: return null
    return discoverTransportDeleteEndpointFromHtmlJavascript(html)
}

private fun RemoteUniBackendServiceEngine.discoverTransportDeleteEndpointFromHtmlJavascript(html: String): String? {
    val cancellaFunctionBody =
        Regex("(?is)function\\s+canc\\s*\\([^)]*\\)\\s*\\{.*?\\}").find(html)?.value
    val source = cancellaFunctionBody ?: html
    val patterns =
        listOf(
            Regex("(?is)url\\s*:\\s*['\"]([^'\"]+)['\"]"),
            Regex("(?is)\\$\\.get\\s*\\(\\s*['\"]([^'\"]+)['\"]"),
            Regex("(?is)\\$\\.post\\s*\\(\\s*['\"]([^'\"]+)['\"]"),
            Regex(
                "(?is)(?:window\\.)?location(?:\\.href)?\\s*=\\s*['\"]([^'\"]+)['\"]"
            ),
        )
    patterns.forEach { regex ->
        regex.find(source)?.groupValues?.getOrNull(1)?.let { candidate ->
            val normalized = normalizeTransportActionUrl(candidate)
            if (!normalized.isNullOrBlank()) {
                return normalized
            }
        }
    }
    if ("cancella.php" in source.lowercase()) {
        return ApiConfig.transportCancelBookingEndpoint
    }
    return null
}

internal fun RemoteUniBackendServiceEngine.parseTransportRouteOptionsFromHtml(html: String): List<TransportRouteOption> {
    val optionRegex =
        Regex(
            "<option([^>]*)>(.*?)</option>",
            RegexOption.IGNORE_CASE,
        )
    val optionsFromSelect =
        optionRegex
            .findAll(html)
            .mapNotNull { match ->
                val attrs = match.groupValues.getOrNull(1).orEmpty()
                val value = extractHtmlAttributeValue(attrs, "value").orEmpty()
                val explicitRouteCode =
                    listOf(
                        extractHtmlAttributeValue(
                            attrs,
                            "codicecorsa"
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-codicecorsa",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "routeCode"
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-routecode"
                        ),
                    )
                        .firstOrNull { !it.isNullOrBlank() }
                        ?.trim()
                val code =
                    normalizeTransportRouteCodeCandidate(explicitRouteCode)
                        ?: normalizeTransportRouteCodeCandidate(value)
                        ?: return@mapNotNull null
                val labelRaw =
                    match.groupValues
                        .getOrNull(2)
                        .orEmpty()
                        .replace(Regex("<[^>]+>"), " ")
                val label =
                    decodeTransportHtmlText(labelRaw).ifBlank {
                        routeCodeToLabel(code)
                    }
                val internalRouteId =
                    listOf(
                        extractHtmlAttributeValue(
                            attrs,
                            "iid",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-iid",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "idtratta",
                        ),
                        extractHtmlAttributeValue(
                            attrs,
                            "data-idtratta",
                        ),
                    )
                        .firstOrNull {
                            !it.isNullOrBlank() &&
                                    it.all { ch ->
                                        ch.isDigit()
                                    }
                        }
                val trattaDescription =
                    extractHtmlAttributeValue(
                        attrs,
                        "tratta_des"
                    )
                        ?: extractHtmlAttributeValue(
                            attrs,
                            "data-tratta-des",
                        )
                        ?: extractHtmlAttributeValue(
                            attrs,
                            "tratta",
                        )
                        ?: extractHtmlAttributeValue(
                            attrs,
                            "data-tratta",
                        )
                TransportRouteOption(
                    code = code,
                    label = label,
                    internalRouteId = internalRouteId,
                    trattaDescription = trattaDescription,
                    companyDescription =
                        extractHtmlAttributeValue(attrs, "ditta")
                            ?: extractHtmlAttributeValue(
                                attrs,
                                "data-ditta",
                            ),
                    routeDescription =
                        extractHtmlAttributeValue(
                            attrs,
                            "navetta_des",
                        )
                            ?: extractHtmlAttributeValue(
                                attrs,
                                "data-navetta-des",
                            ),
                )
            }
            .toList()
    val optionsFromForms =
        extractTransportFormBlocks(html)
            .mapNotNull { formHtml ->
                extractTransportRouteOptionFromForm(
                    formHtml = formHtml,
                    fullHtml = html,
                )
            }
            .toList()
    return (optionsFromSelect + optionsFromForms)
        .map { option ->
            mergeTransportRouteOptionDetails(
                option,
                parseTransportRouteContextFromHtml(
                    html = html,
                    routeCode = option.code,
                    fallbackLabel = option.label,
                ),
            )
        }
        .distinctBy { it.code }
        .toList()
}

private fun RemoteUniBackendServiceEngine.parseTransportRouteContextFromHtml(
    html: String,
    routeCode: String,
    fallbackLabel: String,
): TransportRouteOption {
    extractTransportFormBlocks(html)
        .firstOrNull { formHtml ->
            formHtml.contains(routeCode, ignoreCase = true)
        }
        ?.let { formHtml ->
            extractTransportRouteOptionFromForm(formHtml = formHtml, fullHtml = html)
        }
        ?.let { routeFromForm ->
            return mergeTransportRouteOptionDetails(
                TransportRouteOption(code = routeCode, label = fallbackLabel),
                routeFromForm,
            )
        }

    val index = html.indexOf(routeCode, ignoreCase = true)
    if (index < 0) {
        return TransportRouteOption(code = routeCode, label = fallbackLabel)
    }
    val start = (index - 420).coerceAtLeast(0)
    val end = (index + 420).coerceAtMost(html.length)
    val snippet = html.substring(start, end)
    val internalRouteId =
        Regex("(?is)(?:\\biid\\b|id_tratta|idcorsa)\\s*[:=]\\s*[\"']?(\\d+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
    val trattaDescription =
        Regex("(?is)(?:tratta_des|trattaDes|tratta)\\s*[:=]\\s*[\"']([^\"']+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::decodeTransportHtmlText)
    val companyDescription =
        Regex("(?is)(?:ditta|company)\\s*[:=]\\s*[\"']([^\"']+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::decodeTransportHtmlText)
    val routeDescription =
        Regex("(?is)(?:navetta_des|navettaDes|navetta)\\s*[:=]\\s*[\"']([^\"']+)")
            .find(snippet)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::decodeTransportHtmlText)

    return TransportRouteOption(
        code = routeCode,
        label = fallbackLabel,
        internalRouteId = internalRouteId,
        trattaDescription = trattaDescription,
        companyDescription = companyDescription,
        routeDescription = routeDescription,
    )
}

private fun RemoteUniBackendServiceEngine.mergeTransportRouteOptionDetails(
    base: TransportRouteOption?,
    incoming: TransportRouteOption,
): TransportRouteOption {
    if (base == null) {
        return incoming
    }
    val mergedSelectionFormFields =
        linkedMapOf<String, String>().apply {
            putAll(base.selectionFormFields)
            putAll(incoming.selectionFormFields)
        }
    return base.copy(
        label = incoming.label.takeIf { it.isNotBlank() } ?: base.label,
        internalRouteId = incoming.internalRouteId?.takeIf { it.isNotBlank() }
            ?: base.internalRouteId,
        trattaDescription = incoming.trattaDescription?.takeIf { it.isNotBlank() }
            ?: base.trattaDescription,
        companyDescription = incoming.companyDescription?.takeIf { it.isNotBlank() }
            ?: base.companyDescription,
        routeDescription = incoming.routeDescription?.takeIf { it.isNotBlank() }
            ?: base.routeDescription,
        selectionFormFields = mergedSelectionFormFields,
    )
}

private suspend fun RemoteUniBackendServiceEngine.discoverTransportInputValue(
    sessionCookie: String,
    vararg names: String,
): String? {
    loadTransportDiscoveryHtmlPages(sessionCookie).forEach { html ->
        val value = extractTransportInputValue(html = html, *names)
        if (!value.isNullOrBlank()) {
            return value
        }
    }
    return null
}

private fun RemoteUniBackendServiceEngine.extractTransportFormBlocks(html: String): Sequence<String> {
    return Regex("(?is)<form\\b[^>]*>.*?</form>")
        .findAll(html)
        .map { it.value }
}

private fun RemoteUniBackendServiceEngine.extractTransportRouteOptionFromForm(
    formHtml: String,
    fullHtml: String,
): TransportRouteOption? {
    val inputs = extractTransportInputMap(formHtml)
    val code =
        normalizeTransportRouteCodeCandidate(
            listOf(
                inputs["codicecorsa"],
                inputs["routecode"],
                inputs["data-routecode"],
            )
                .firstOrNull { !it.isNullOrBlank() }
        ) ?: return null
    val internalRouteId =
        listOf(
            inputs["iid"],
            inputs["id_tratta"],
            inputs["idcorsa"],
        )
            .firstOrNull { value ->
                !value.isNullOrBlank() &&
                        value.all { it.isDigit() }
            }
    val navettaDescription =
        listOf(
            inputs["navetta_des"],
            inputs["navetta"],
        )
            .firstOrNull { !it.isNullOrBlank() }
    val trattaDescription =
        listOf(
            inputs["tratta_des"],
            inputs["tratta"],
        )
            .firstOrNull { !it.isNullOrBlank() }
    val companyDescription =
        listOf(
            inputs["ditta"],
            inputs["company"],
        )
            .firstOrNull { !it.isNullOrBlank() }
    val label =
        listOf(
            extractTransportRouteMenuLabel(
                html = fullHtml,
                internalRouteId = internalRouteId,
            ),
            navettaDescription,
            trattaDescription,
        )
            .firstOrNull { !it.isNullOrBlank() }
            ?.trim()
            ?: routeCodeToLabel(code)
    return TransportRouteOption(
        code = code,
        label = label,
        internalRouteId = internalRouteId,
        trattaDescription = trattaDescription,
        companyDescription = companyDescription,
        routeDescription = navettaDescription,
        selectionFormFields =
            inputs
                .mapNotNull { (name, value) ->
                    val normalizedName = name.trim()
                    val normalizedValue = value.trim()
                    if (normalizedName.isBlank() || normalizedValue.isBlank()) {
                        null
                    } else {
                        normalizedName to normalizedValue
                    }
                }
                .toMap(),
    )
}

private fun RemoteUniBackendServiceEngine.extractTransportRouteMenuLabel(
    html: String,
    internalRouteId: String?,
): String? {
    val normalizedId = internalRouteId?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return Regex(
        "(?is)<a\\b[^>]*onclick\\s*=\\s*['\"][^'\"]*chiamaAbbonamenti\\s*\\(\\s*${Regex.escape(normalizedId)}\\s*\\)[^'\"]*['\"][^>]*>(.*?)</a>"
    )
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let(::decodeTransportHtmlText)
        ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.extractTransportInputValue(
    html: String,
    vararg names: String,
): String? {
    if (names.isEmpty()) {
        return null
    }
    val normalizedNames = names.map { it.trim().lowercase() }.toSet()
    val inputTags = Regex("(?is)<input\\b[^>]*>")
    inputTags.findAll(html).forEach { match ->
        val tag = match.value
        val name =
            extractHtmlAttributeValue(tag, "name")?.trim()?.lowercase()
                ?: return@forEach
        if (name !in normalizedNames) {
            return@forEach
        }
        val value =
            extractHtmlAttributeValue(tag, "value")
                ?.let(::decodeTransportHtmlText)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        if (value != null) {
            return value
        }
    }
    return null
}

private fun RemoteUniBackendServiceEngine.extractTransportInputMap(html: String): Map<String, String> {
    val values = linkedMapOf<String, String>()
    val inputTags = Regex("(?is)<input\\b[^>]*>")
    inputTags.findAll(html).forEach { match ->
        val tag = match.value
        val name =
            extractHtmlAttributeValue(tag, "name")
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.isNotBlank() }
                ?: return@forEach
        val value =
            extractHtmlAttributeValue(tag, "value")
                ?.let(::decodeTransportHtmlText)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return@forEach
        if (!values.containsKey(name)) {
            values[name] = value
        }
    }
    return values
}

internal fun RemoteUniBackendServiceEngine.extractTransportLinkedUrl(
    html: String,
    scriptName: String,
): String? {
    val escapedScriptName = Regex.escape(scriptName.trim())
    val pattern =
        Regex(
            "(?is)(?:href|location(?:\\.href)?)\\s*=\\s*[\"']([^\"']*$escapedScriptName(?:\\?[^\"']*)?)[\"']"
        )
    return pattern.findAll(html)
        .mapNotNull { match ->
            match.groupValues
                .getOrNull(1)
                ?.let(::decodeTransportHtmlText)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }
        .map { rawUrl ->
            if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                rawUrl
            } else {
                "${ApiConfig.transportBase}/${rawUrl.trimStart('/')}"
            }
        }
        .firstOrNull()
}

private fun RemoteUniBackendServiceEngine.extractHtmlAttributeValue(
    source: String,
    attributeName: String,
): String? {
    val escapedName = Regex.escape(attributeName)
    val pattern =
        Regex("(?is)\\b$escapedName\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
    val match = pattern.find(source) ?: return null
    return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
        ?: match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
        ?: match.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.normalizeTransportRouteCodeCandidate(raw: String?): String? {
    val candidate =
        raw
            ?.let(::decodeTransportHtmlText)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
    val normalized = candidate.lowercase()
    if (normalized == "0" ||
        normalized == "#" ||
        normalized == "seleziona" ||
        normalized == "select"
    ) {
        return null
    }
    if (candidate.contains(" ")) {
        return null
    }
    if (candidate.all { it.isDigit() }) {
        return null
    }
    if (!candidate.any { it.isLetter() }) {
        return null
    }
    val hasStructuralSeparator =
        candidate.contains("/") || candidate.contains("-") || candidate.contains("_")
    return candidate.takeIf { hasStructuralSeparator }
}

private fun RemoteUniBackendServiceEngine.decodeTransportHtmlText(raw: String): String {
    return raw.replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&#39;", "'", ignoreCase = true)
        .replace("&#x27;", "'", ignoreCase = true)
        .replace(Regex("\\s+"), " ")
        .trim()
}

private suspend fun RemoteUniBackendServiceEngine.submitTransportDeleteGet(
    endpoint: String,
    sessionCookie: String,
    bookingId: String,
): TransportHttpResponse {
    val url =
        URLBuilder(endpoint)
            .apply {
                parameters.append("id", bookingId)
                parameters.append("idpren", bookingId)
                parameters.append("idprenotazione", bookingId)
                parameters.append("azione", "elimina")
            }
            .buildString()
    val requestUrl = transportFormUrl(url)
    val referer = transportFormUrl(ApiConfig.transportBookingsPageEndpoint)
    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/plain, */*")
            header("Referer", referer)
        }
    return TransportHttpResponse(
        statusCode = response.status.value,
        body = response.bodyAsText(),
    )
}

private suspend fun RemoteUniBackendServiceEngine.submitTransportDirectGet(
    url: String,
    sessionCookie: String,
): TransportHttpResponse {
    val requestUrl = transportFormUrl(url)
    val referer = transportFormUrl(ApiConfig.transportBookingsPageEndpoint)
    val response =
        client.get(requestUrl) {
            transportSessionCookieHeader(sessionCookie)?.let {
                header(HttpHeaders.Cookie, it)
            }
            header(HttpHeaders.Accept, "application/json, text/plain, */*")
            header("Referer", referer)
        }
    return TransportHttpResponse(
        statusCode = response.status.value,
        body = response.bodyAsText(),
    )
}

internal fun RemoteUniBackendServiceEngine.parseTransportOperationResponse(
    statusCode: Int,
    responseBody: String,
    successFallback: String,
    errorFallback: String,
    requireSuccessEvidence: Boolean = false,
): Result<String> {
    if (statusCode !in 200..399) {
        return Result.failure(
            IllegalStateException("$errorFallback (HTTP $statusCode).")
        )
    }

    val payload = parseJson(responseBody)
    val root = payload as? JsonObject
    val explicitSuccess =
        root?.firstBoolean("success", "ok")
            ?: root?.firstString("esito", "status", "result", "outcome")
                ?.trim()
                ?.lowercase()
                ?.let { status ->
                    when (status) {
                        "success", "ok", "1", "true", "200" -> true
                        "error",
                        "errore",
                        "ko",
                        "0",
                        "false",
                        "fail",
                        "failed" -> false

                        else -> null
                    }
                }

    val errorMessage = extractTransportOperationError(payload, responseBody)
    if (explicitSuccess == false || (errorMessage != null && explicitSuccess != true)) {
        return Result.failure(IllegalStateException(errorMessage ?: errorFallback))
    }

    val message = extractTransportOperationMessage(payload, responseBody)
    if (message == null && requireSuccessEvidence && explicitSuccess != true) {
        return Result.failure(IllegalStateException(errorFallback))
    }
    return Result.success(message ?: successFallback)
}

private fun RemoteUniBackendServiceEngine.extractTransportOperationMessage(
    payload: JsonElement?,
    responseBody: String,
): String? {
    val root = payload as? JsonObject
    val directMessage =
        root?.firstString("messaggio", "message", "detail", "descrizione")
            ?.trim()
            ?.takeIf { it.isNotBlank() && !containsTransportErrorTerm(it) }
    if (directMessage != null) {
        return directMessage
    }

    val htmlText = normalizeTransportHtmlText(responseBody)
    if (htmlText.isBlank()) {
        return null
    }
    val successMatch =
        Regex(
            "(?i)prenotazione\\s+(effettuata|inserita|creata|eliminata|cancellata)[^\\n\\r.!?]*"
        )
            .find(htmlText)
            ?.value
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    if (successMatch != null) {
        return successMatch
    }
    if (!containsTransportErrorTerm(htmlText) && htmlText.length <= 120) {
        return htmlText
    }
    return null
}

internal fun RemoteUniBackendServiceEngine.extractTransportOperationError(
    payload: JsonElement?,
    responseBody: String,
): String? {
    val root = payload as? JsonObject
    val directError =
        root?.firstString("errore", "error", "errors", "exception", "detail")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    if (directError != null) {
        return directError
    }

    val explicitMessage =
        root?.firstString("messaggio", "message", "description", "descrizione")
            ?.trim()
            ?.takeIf { it.isNotBlank() && containsTransportErrorTerm(it) }
    if (explicitMessage != null) {
        return explicitMessage
    }

    val rawLower = responseBody.lowercase()
    if ("sessione errata o scaduta" in rawLower) {
        return localized(Res.string.backend_transport_session_expired_retry)
    }
    if ("name=\"username\"" in rawLower && "name=\"password\"" in rawLower) {
        return localized(Res.string.backend_transport_session_expired_login_again)
    }

    val htmlText = normalizeTransportHtmlText(responseBody)
    if (htmlText.isBlank()) {
        return null
    }
    return if (containsTransportErrorTerm(htmlText)) {
        htmlText.take(220)
    } else {
        null
    }
}

internal fun RemoteUniBackendServiceEngine.normalizeTransportHtmlText(raw: String): String {
    return raw.replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
        .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace(Regex("\\s+"), " ")
        .trim()
}

internal fun RemoteUniBackendServiceEngine.summarizeTransportHtmlForLog(raw: String): String {
    val normalized = normalizeTransportHtmlText(raw)
    return normalized.take(220).ifBlank { "-" }
}

internal fun RemoteUniBackendServiceEngine.ensureTransportBookingBodyAccepted(
    stepName: String,
    responseBody: String,
) {
    val errorMessage = extractTransportOperationError(payload = null, responseBody = responseBody)
    if (errorMessage == null) {
        return
    }
    val error = IllegalStateException(errorMessage)
    AppLog.e(
        "TransportBookingRemote",
        "transport booking step body rejected",
        mapOf(
            "step" to stepName,
            "summary" to summarizeTransportHtmlForLog(responseBody),
        ),
        error = error,
    )
    throw error
}

internal fun RemoteUniBackendServiceEngine.ensureTransportBookingStepAccepted(
    stepName: String,
    response: TransportHttpResponse,
) {
    if (response.statusCode !in 200..399) {
        val error =
            IllegalStateException(
                localized(Res.string.backend_transport_booking_error_http, response.statusCode)
            )
        AppLog.e(
            "TransportBookingRemote",
            "transport booking step failed",
            mapOf(
                "step" to stepName,
                "statusCode" to response.statusCode,
                "summary" to summarizeTransportHtmlForLog(response.body),
            ),
            error = error,
        )
        throw error
    }
    ensureTransportBookingBodyAccepted(stepName = stepName, responseBody = response.body)
}

private fun RemoteUniBackendServiceEngine.containsTransportErrorTerm(text: String): Boolean {
    val normalized = text.trim().lowercase()
    if (normalized.isBlank()) {
        return false
    }
    return listOf(
        "errore",
        "error",
        "impossibile",
        "fallit",
        "non disponibile",
        "non consent",
        "invalid",
        "scadut",
        "riprova",
    )
        .any { marker -> marker in normalized }
}

internal suspend fun RemoteUniBackendServiceEngine.discoverTransportRouteOptions(
    sessionCookie: String
): List<TransportRouteOption> {
    val htmlPages = loadTransportDiscoveryHtmlPages(sessionCookie)
    return htmlPages
        .flatMap { html -> parseTransportRouteOptionsFromHtml(html) }
        .distinctBy { it.code }
}

internal fun RemoteUniBackendServiceEngine.parseTransportBookings(payload: JsonElement?): List<TransportBooking> {
    if (payload == null) {
        return emptyList()
    }

    val explicitRows =
        when (payload) {
            is JsonArray -> payload.mapNotNull { it as? JsonObject }
            is JsonObject -> {
                val rows = payload["rows"] as? JsonArray
                when {
                    rows != null ->
                        rows.mapNotNull { it as? JsonObject }

                    payload["idpren"] != null -> listOf(payload)
                    else -> emptyList()
                }
            }

            else -> emptyList()
        }

    val candidateRows =
        (explicitRows + extractObjectsDeep(payload))
            .filter { row ->
                !row.firstString("idpren", "idPren", "idprenotazione")
                    .isNullOrBlank()
            }
            .distinctBy { row ->
                row.firstString("idpren", "idPren", "idprenotazione")
                    ?.trim()
                    .orEmpty()
            }

    return candidateRows
        .mapNotNull { row ->
            val id =
                row.firstString("idpren", "idPren", "idprenotazione")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
            val routeCode =
                row.firstString("codicecorsa", "routeCode")
                    ?.trim()
                    .orEmpty()
            val typeCode = row.firstString("tipo")?.trim()
            val ar = row.firstString("AR", "direzione")?.trim()
            val isReturn =
                typeCode == "2" || ar.equals("ritorno", ignoreCase = true)
            val direction = ar ?: if (isReturn) "Ritorno" else "Andata"
            val date = row.firstString("dataf", "date")?.trim().orEmpty()
            val deleteUrl = extractTransportDeleteActionUrl(row, id)
            if (!deleteUrl.isNullOrBlank()) {
                transportDeleteUrlByBookingId[id] = deleteUrl
            }
            val ticketUrl =
                extractTransportTicketUrl(row, id)
                    ?: "${ApiConfig.transportTicketEndpoint}?id=$id"
            val ticketId =
                extractTransportTicketId(ticketUrl)
            val number =
                ticketId
                    ?: row.firstString(
                        "numero",
                        "number",
                        "npren",
                        "numpren",
                        "numPren",
                        "numeroPrenotazione",
                        "codice",
                        "codiceprenotazione",
                        "codicePrenotazione",
                        "bookingNumber",
                        "idpren",
                        "idPren",
                        "idprenotazione",
                    )
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: id
            TransportBooking(
                id = id,
                number = number,
                routeCode = routeCode,
                date = date,
                direction = direction,
                isReturn = isReturn,
                ticketUrl = ticketUrl,
            )
        }
        .sortedWith(
            compareByDescending<TransportBooking> {
                parseTransportDateSortKey(it.date)
            }
                .thenByDescending { it.isReturn }
                .thenByDescending { it.number.toLongOrNull() ?: 0L }
        )
}

private fun RemoteUniBackendServiceEngine.extractTransportTicketUrl(
    row: JsonObject,
    bookingId: String
): String? {
    val links = extractTransportLinks(row)
    val byTicketPath =
        links.firstOrNull { link ->
            val normalized = link.lowercase()
            "vis_prenot.php" in normalized &&
                    (normalized.contains("id=$bookingId") ||
                            normalized.contains("idpren=$bookingId") ||
                            normalized.contains("idprenotazione=$bookingId"))
        }
    if (!byTicketPath.isNullOrBlank()) {
        return byTicketPath
    }
    return links.firstOrNull { link ->
        val normalized = link.lowercase()
        normalized.contains("vis_prenot.php") &&
                !Regex("(?i)(?:[?&]|^)(?:id|idpren|idprenotazione)=")
                    .containsMatchIn(normalized)
    }
}

internal fun String.transportRouteLookupKey(): String = trim().lowercase()

private fun extractTransportTicketId(ticketUrl: String): String? {
    return Regex("""(?:[?&]|^)(?:id|idpren|idprenotazione)=([^&#]+)""", RegexOption.IGNORE_CASE)
        .find(ticketUrl.trim())
        ?.groupValues
        ?.getOrNull(1)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.extractTransportDeleteActionUrl(
    row: JsonObject,
    bookingId: String
): String? {
    val deleteMarkers =
        listOf(
            "elimina",
            "cancella",
            "delete",
            "rimuovi",
            "annulla",
            "op=del",
            "azione=elimina",
            "action=delete",
        )
    return extractTransportLinks(row).firstOrNull { link ->
        val normalized = link.lowercase()
        !("vis_prenot.php" in normalized) &&
                ("id=$bookingId" in normalized ||
                        "idpren=$bookingId" in normalized ||
                        "idprenotazione=$bookingId" in normalized ||
                        "id%3d$bookingId" in normalized ||
                        "idpren%3d$bookingId" in normalized) &&
                deleteMarkers.any { marker -> marker in normalized }
    }
        ?: extractTransportCancelFromOnclick(row = row, bookingId = bookingId)
}

private fun RemoteUniBackendServiceEngine.extractTransportCancelFromOnclick(
    row: JsonObject,
    bookingId: String,
): String? {
    val rowText =
        row.values.joinToString(" ") { value ->
            (value as? JsonPrimitive)?.content.orEmpty()
        }
    val hasCancelCall =
        Regex(
            "(?i)onclick\\s*=\\s*['\"][^'\"]*canc\\s*\\(\\s*${Regex.escape(bookingId)}\\s*\\)"
        )
            .containsMatchIn(rowText) ||
                Regex("(?i)\\bcanc\\s*\\(\\s*${Regex.escape(bookingId)}\\s*\\)")
                    .containsMatchIn(rowText)
    if (!hasCancelCall) {
        return null
    }
    return "${ApiConfig.transportCancelBookingEndpoint}?id=$bookingId"
}

private fun RemoteUniBackendServiceEngine.extractTransportLinks(row: JsonObject): List<String> {
    val hrefRegex = Regex("(?i)href\\s*=\\s*[\"']([^\"'#]+)[\"']")
    val rawValues =
        row.values.mapNotNull { element ->
            (element as? JsonPrimitive)?.content?.trim()?.takeIf {
                it.isNotBlank()
            }
        }

    return rawValues
        .flatMap { raw ->
            val decoded = raw.replace("&amp;", "&", ignoreCase = true).trim()
            val hrefMatches =
                hrefRegex
                    .findAll(decoded)
                    .map { it.groupValues[1] }
                    .toList()
            val directCandidate =
                normalizeTransportActionUrl(decoded)?.let { listOf(it) }
                    ?: emptyList()
            (hrefMatches + directCandidate).mapNotNull { candidate ->
                normalizeTransportActionUrl(candidate)
            }
        }
        .distinct()
}

private fun RemoteUniBackendServiceEngine.normalizeTransportActionUrl(raw: String): String? {
    val candidate = raw.trim()
    if (candidate.isBlank()) {
        return null
    }
    if (candidate.startsWith("javascript:", ignoreCase = true)) {
        return null
    }
    if (candidate.startsWith("#")) {
        return null
    }
    val withoutQuotes = candidate.trim('\"', '\'')
    if (withoutQuotes.contains('<') ||
        withoutQuotes.contains('>') ||
        withoutQuotes.any { it.isWhitespace() }
    ) {
        return null
    }
    return when {
        withoutQuotes.startsWith("http://", ignoreCase = true) ||
                withoutQuotes.startsWith("https://", ignoreCase = true) -> {
            withoutQuotes
        }

        withoutQuotes.startsWith("/") -> "${ApiConfig.transportBase}$withoutQuotes"
        withoutQuotes.contains(".php", ignoreCase = true) ||
                withoutQuotes.contains("id=", ignoreCase = true) ||
                withoutQuotes.contains("idpren", ignoreCase = true) -> {
            "${ApiConfig.transportBase}/${withoutQuotes.trimStart('/')}"
        }

        else -> null
    }
}

internal fun RemoteUniBackendServiceEngine.buildTransportConfirmationPayloadFromHtml(
    html: String,
    fallbackBasePayload: Map<String, String>,
    routeCode: String,
): Map<String, String>? {
    val hasConfirmationForm =
        Regex("(?is)<form[^>]+action\\s*=\\s*['\"][^'\"]*prenotazioni\\.php")
            .containsMatchIn(html)
    if (!hasConfirmationForm) {
        return null
    }
    val merged = linkedMapOf<String, String>()
    merged.putAll(fallbackBasePayload)

    extractTransportInputValue(html, "matr", "matricola", "mat_id")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["matr"] = it }
    extractTransportInputValue(html, "username", "user", "utente")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["username"] = it }
    extractTransportInputValue(html, "sid", "sessionid", "session_id")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["sid"] = it }
    extractTransportInputValue(html, "iid", "id_tratta", "idcorsa")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["iid"] = it }
    extractTransportInputValue(html, "tratta_des", "tratta")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["tratta_des"] = it }
    extractTransportInputValue(html, "ditta", "company")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["ditta"] = it }
    extractTransportInputValue(html, "navetta_des", "navetta", "route")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["navetta_des"] = it }
    extractTransportInputValue(html, "codicecorsa", "routeCode")
        ?.takeIf { it.isNotBlank() }
        ?.let { merged["codicecorsa"] = it }

    if (merged["codicecorsa"].isNullOrBlank()) {
        merged["codicecorsa"] = routeCode
    }
    merged["ok"] = "1"
    return merged
}

private fun RemoteUniBackendServiceEngine.parseTransportDateSortKey(raw: String): Long {
    val cleaned = raw.substringAfter(',').trim().ifBlank { raw.trim() }
    val match =
        Regex("(\\d{2})/(\\d{2})/(\\d{4})").find(cleaned) ?: return Long.MIN_VALUE
    val day = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return Long.MIN_VALUE
    val month = match.groupValues.getOrNull(2)?.toLongOrNull() ?: return Long.MIN_VALUE
    val year = match.groupValues.getOrNull(3)?.toLongOrNull() ?: return Long.MIN_VALUE
    return (year * 100 + month) * 100 + day
}

internal fun RemoteUniBackendServiceEngine.containsTransportTargetBooking(
    bookings: List<TransportBooking>,
    routeCode: String,
    dateVariants: TransportDateVariants,
    direction: String,
): Boolean {
    val normalizedRoute = routeCode.trim()
    val normalizedPrimaryDate = dateVariants.primary.trim()
    val normalizedAlternateDate = dateVariants.alternate.trim()
    val requiredDirections =
        when (direction.trim()) {
            "2" -> setOf(true)
            "3" -> setOf(false, true)
            else -> setOf(false)
        }
    val foundDirections = mutableSetOf<Boolean>()
    bookings.forEach { booking ->
        val bookingRoute = booking.routeCode.trim()
        val routeMatches =
            bookingRoute.isBlank() ||
                    bookingRoute.equals(normalizedRoute, ignoreCase = true)
        if (!routeMatches) {
            return@forEach
        }
        val bookingDateRaw = booking.date.trim()
        val bookingDateToken = extractTransportDateToken(bookingDateRaw)
        val dateMatches =
            bookingDateRaw.contains(normalizedPrimaryDate) ||
                    bookingDateRaw.contains(normalizedAlternateDate) ||
                    bookingDateToken == normalizedPrimaryDate ||
                    bookingDateToken == normalizedAlternateDate
        if (!dateMatches) {
            return@forEach
        }
        val bookingIsReturn =
            booking.isReturn ||
                    booking.direction.trim() == "2" ||
                    booking.direction.contains("ritorno", ignoreCase = true)
        if (bookingIsReturn in requiredDirections) {
            foundDirections += bookingIsReturn
        }
    }
    return requiredDirections.all { it in foundDirections }
}

private fun RemoteUniBackendServiceEngine.extractTransportDateToken(raw: String): String? {
    val normalized = raw.trim()
    if (normalized.isBlank()) {
        return null
    }
    Regex("\\d{2}/\\d{2}/\\d{4}").find(normalized)?.let {
        return it.value
    }
    Regex("\\d{4}-\\d{2}-\\d{2}").find(normalized)?.let {
        return it.value
    }
    return null
}

internal fun RemoteUniBackendServiceEngine.routeCodeToLabel(routeCode: String): String {
    val trimmed = routeCode.trim()
    val firstDashIndex = trimmed.indexOf('-')
    val cleaned =
        if (firstDashIndex > 2 &&
            trimmed.drop(firstDashIndex + 1).any { it == '/' || it == '_' || it == '-' }
        ) {
            trimmed.substring(firstDashIndex + 1)
        } else {
            trimmed.removePrefix("unimol-")
        }
    if (cleaned.isBlank()) {
        return "Navetta Unimol"
    }
    val tokens = cleaned.split("/", "-", "_").filter { it.isNotBlank() }
    if (tokens.isEmpty()) {
        return "Navetta Unimol"
    }
    val from = expandRouteToken(tokens.first())
    val to = tokens.getOrNull(1)?.let(::expandRouteToken)
    return if (to != null) "$from/$to A/R" else "$from A/R"
}

private fun RemoteUniBackendServiceEngine.expandRouteToken(raw: String): String {
    return when (raw.trim().uppercase()) {
        "CB" -> "Campobasso"
        "PE" -> "Pesche"
        "IS" -> "Isernia"
        "TE" -> "Termoli"
        else -> raw.trim().replaceFirstChar { it.uppercaseChar() }
    }
}

private fun RemoteUniBackendServiceEngine.extractSurveyItems(payload: JsonElement?): List<FeatureItemData> {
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

            FeatureItemData(
                title = title,
                subtitle = status,
                detail = detail,
                adsceId = courseId,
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

internal fun RemoteUniBackendServiceEngine.parseSurveyFirstPage(
    payload: JsonElement,
    fallbackUserCompId: String? = null,
    fallbackQuestCompId: String? = null,
): SurveyFirstPageData {
    val root = payload as? JsonObject
    val result = root?.get("result") ?: payload

    val userCompId =
        extractFirstSurveyString(result, "userCompId")
            ?: root?.firstString("userCompId")
            ?: fallbackUserCompId
    val questCompId =
        extractFirstSurveyString(result, "questCompId")
            ?: root?.firstString("questCompId")
            ?: fallbackQuestCompId
    val pages =
        extractSurveyPages(result).ifEmpty {
            throw IllegalStateException(
                localized(Res.string.backend_survey_page_not_found)
            )
        }

    return SurveyFirstPageData(
        userCompId = userCompId,
        questCompId = questCompId,
        pages = pages,
    )
}

private fun RemoteUniBackendServiceEngine.extractFirstSurveyString(
    element: JsonElement?,
    key: String,
): String? {
    when (element) {
        is JsonObject -> {
            element.firstString(key)?.let { value -> return value }
            element.values.forEach { child ->
                extractFirstSurveyString(child, key)?.let { value -> return value }
            }
        }

        is JsonArray -> {
            element.forEach { child ->
                extractFirstSurveyString(child, key)?.let { value -> return value }
            }
        }

        else -> Unit
    }
    return null
}

private fun RemoteUniBackendServiceEngine.extractSurveyPages(element: JsonElement?): List<SurveyPageData> {
    return when (element) {
        is JsonArray -> element.flatMap { node -> extractSurveyPages(node) }
        is JsonObject -> {
            val paragraphArray =
                (element["paragraph"] as? JsonArray)
                    ?: (element["paragraphs"] as? JsonArray)
            if (paragraphArray != null) {
                parseSurveyParagraphs(paragraphArray)
            } else {
                listOfNotNull(
                    element["result"],
                    element["data"],
                    element["pages"],
                )
                    .flatMap { child -> extractSurveyPages(child) }
            }
        }

        else -> emptyList()
    }
}

private fun RemoteUniBackendServiceEngine.parseSurveyParagraphs(
    paragraphArray: JsonArray,
): List<SurveyPageData> {
    return paragraphArray.mapIndexedNotNull { index, node ->
        val paragraph = node as? JsonObject ?: return@mapIndexedNotNull null
        val pageId =
            paragraph.firstString("pageId", "id", "paragraphId")
                ?: (index + 1).toString()
        val questionsArray =
            paragraph["questions"] as? JsonArray ?: JsonArray(emptyList())
        val questions =
            questionsArray.mapNotNull { questionNode ->
                val question =
                    questionNode as? JsonObject
                        ?: return@mapNotNull null
                val questionId =
                    question.firstString("questionId", "id")
                        ?: return@mapNotNull null
                val questionText =
                    question.firstString(
                        "questionText",
                        "question",
                        "text",
                        "title"
                    )
                        ?: ""
                val questionFormat =
                    question.firstString(
                        "questionFormat",
                        "format",
                        "type",
                    )
                        ?.uppercase()
                        .orEmpty()
                val explicitRequired =
                    question.firstBoolean(
                        "required",
                        "mandatory",
                        "obbligatorio",
                        "isRequired",
                        "isMandatory",
                        "requiredFlg",
                        "mandatoryFlg",
                        "obbligatorioFlg",
                    )
                val explicitOptional =
                    question.firstBoolean(
                        "optional",
                        "opzionale",
                        "facoltativo",
                        "isOptional",
                        "optionalFlg",
                        "opzionaleFlg",
                    )
                val answersArray =
                    question["answers"] as? JsonArray
                        ?: JsonArray(emptyList())
                val answers =
                    answersArray.mapNotNull { answerNode ->
                        val answer =
                            answerNode as? JsonObject
                                ?: return@mapNotNull null
                        val answerId =
                            answer.firstString("answerId", "id")
                                ?: return@mapNotNull null
                        val answerText =
                            answer.firstString(
                                "answerText",
                                "text",
                                "value"
                            )
                                ?: ""
                        SurveyAnswerOptionData(
                            answerId = answerId,
                            answerText = answerText,
                            freeText = answerText.isSurveyFreeTextLabel(),
                        )
                    }

                SurveyQuestionData(
                    questionId = questionId,
                    questionText = questionText,
                    answers = answers,
                    pageId = pageId,
                    multipleChoice = questionFormat == "MULTIPLE_CHOICE",
                    freeTextEnabled =
                        questionFormat.contains("HYBRID") ||
                                answers.any { answer -> answer.freeText },
                    required =
                        explicitRequired
                            ?: explicitOptional?.let { optional -> !optional }
                            ?: !questionText.isSurveyOptionalQuestionLabel(),
                    requiredFromPayload =
                        explicitRequired != null || explicitOptional != null,
                )
            }

        SurveyPageData(pageId = pageId, questions = questions)
    }
}

private fun String.isSurveyFreeTextLabel(): Boolean {
    val normalized = trim().lowercase()
    return normalized == "altro" ||
            normalized == "ulteriori suggerimenti" ||
            normalized.contains("suggeriment")
}

private fun String.isSurveyOptionalQuestionLabel(): Boolean {
    val normalized = trim().lowercase()
    return normalized.contains("suggeriment") ||
            normalized.contains("comment") ||
            normalized.contains("osservazion")
}

internal fun RemoteUniBackendServiceEngine.parseSurveyCompilationStatus(payload: JsonElement?): Boolean {
    val root = payload as? JsonObject ?: return false
    root.firstBoolean("result", "compiled", "surveyCompilationStatus", "status")?.let {
        return it
    }
    root.firstInt("result", "status", "statoLink")?.let {
        return it == 1
    }
    root.objectOrNull("result")?.let { resultObj ->
        resultObj.firstBoolean("compiled", "status")?.let {
            return it
        }
        resultObj.firstInt("statoLink", "status")?.let {
            return it == 1
        }
    }
    return false
}

internal fun RemoteUniBackendServiceEngine.buildSurveySaveBody(request: SurveySaveRequest): JsonObject {
    return buildJsonObject {
        put("studentId", request.studentId)
        put("userCompId", request.userCompId)
        put("questCompId", request.questCompId)
        put(
            "surveyPageDtos",
            buildJsonArray {
                request.surveyPageDtos.forEach { page ->
                    add(
                        buildJsonObject {
                            put("pageId", page.pageId)
                            put(
                                "ansBodyDto",
                                buildJsonArray {
                                    page.ansBodyDto
                                        .forEach { answer
                                            ->
                                            add(
                                                buildSurveyAnswerBody(
                                                    answer
                                                )
                                            )
                                        }
                                },
                            )
                        }
                    )
                }
            },
        )
    }
}

internal fun RemoteUniBackendServiceEngine.buildSurveyCompiledBody(
    request: SurveySaveRequest,
): JsonObject =
    buildJsonObject {
        put("compiledSurveyDto", buildSurveySaveBody(request))
    }

private fun RemoteUniBackendServiceEngine.buildSurveyAnswerBody(answer: SurveyAnswerBodyDto): JsonObject {
    return buildJsonObject {
        put("questionId", answer.questionId)
        put("answerId", answer.answerId)
        put("answerBody", answer.answerBody)
    }
}

private fun RemoteUniBackendServiceEngine.extractAveragesItems(payload: JsonElement?): List<FeatureItemData> {
    val source = extractObjects(payload).firstOrNull() ?: (payload as? JsonObject)
    if (source != null) {
        val items = mutableListOf<FeatureItemData>()
        fun addMetric(label: String, vararg keys: String) {
            val value = source.firstString(*keys) ?: return
            items +=
                FeatureItemData(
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

private fun RemoteUniBackendServiceEngine.extractCreditsItems(payload: JsonElement?): List<FeatureItemData> {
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

            FeatureItemData(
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

private fun RemoteUniBackendServiceEngine.extractGithubCreditsItems(payload: JsonElement?): List<FeatureItemData>? {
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

    val items = mutableListOf<FeatureItemData>()
    items +=
        FeatureItemData(
            title = name,
            subtitle = "@$login",
            detail = creatorDetail.ifBlank { null },
        )
    items +=
        FeatureItemData(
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
            FeatureItemData(
                title = repoName,
                subtitle = repoSubtitleParts.joinToString(" - "),
                detail = repoDetail,
            )
    }

    return items
}

private fun RemoteUniBackendServiceEngine.extractStudyPlanItems(payload: JsonElement?): List<FeatureItemData> {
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

            FeatureItemData(
                title = title,
                subtitle = subtitle,
                detail = detail,
                adsceId = syllabusRefId,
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

private fun RemoteUniBackendServiceEngine.studyPlanFeatureItemKey(item: FeatureItemData): String {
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

private fun RemoteUniBackendServiceEngine.chooseBestStudyPlanFeatureItem(items: List<FeatureItemData>): FeatureItemData {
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

private fun RemoteUniBackendServiceEngine.extractProfessorTeachingsItems(payload: JsonElement?): List<FeatureItemData> {
    val items =
        extractLegacyProfessorObjects(
            payload = payload,
            predicate = ::isLegacyProfessorTeachingObject,
        )
            .mapNotNull { item ->
                val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
                val title =
                    (
                        item.firstString("DES_AD", "AD_DES", "ad_des", "adDes", "des")
                            ?: contextualizedKey?.firstString("AD_DES", "adDes", "ad_des", "DES_AD")
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null

                val courseOfStudy =
                    (
                        item.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
                            ?: contextualizedKey?.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val academicYear =
                    normalizeProfessorAcademicYear(
                        item.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId")
                            ?: contextualizedKey?.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId"),
                    )
                val code =
                    (
                        item.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
                            ?: contextualizedKey?.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val adId =
                    (
                        item.firstString(
                            "AD_ID",
                            "ad_id",
                            "adId",
                            "id_insegnamento",
                            "ID_INSEGNAMENTO",
                            "idInsegnamento",
                        )
                        ?: contextualizedKey?.firstString(
                            "AD_ID",
                            "ad_id",
                            "adId",
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                        )
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val type =
                    normalizeProfessorTeachingTypeLabel(
                        item.firstString(
                            "TIPO_CRE_COD",
                            "TYPE_CRE_CODE",
                            "typeCreCode",
                            "TIPO_CRE_DES",
                            "typeCreDes",
                            "TIPO",
                            "type",
                        ),
                    )
                val typeCode =
                    item.firstString(
                        "TIPO_CRE_COD",
                        "TYPE_CRE_CODE",
                        "typeCreCode",
                    )?.trim()?.takeIf { it.isNotBlank() }
                val hours =
                    normalizeProfessorHours(
                        item.firstString("ORE", "ore", "hours")
                            ?: contextualizedKey?.firstString("ORE", "ore", "hours"),
                    )
                val syllabusId =
                    (
                        contextualizedKey?.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                            "idAdsce",
                            "ID_ADSCE",
                        )
                        ?: item.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                            "idAdsce",
                            "ID_ADSCE",
                        )
                        ?: adId
                        ?: code
                        )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val hasIdentity =
                    !code.isNullOrBlank() ||
                        !adId.isNullOrBlank() ||
                        !syllabusId.isNullOrBlank()
                val hasLegacyShape =
                    !courseOfStudy.isNullOrBlank() ||
                        !academicYear.isNullOrBlank() ||
                        !type.isNullOrBlank() ||
                        !hours.isNullOrBlank()
                if (!hasIdentity || !hasLegacyShape) {
                    return@mapNotNull null
                }
                val subtitle =
                    listOfNotNull(
                        courseOfStudy?.trim()?.takeIf { it.isNotBlank() },
                        academicYear?.trim()?.takeIf { it.isNotBlank() }?.let { "AA $it" },
                    )
                        .joinToString(" | ")
                        .ifBlank { null }
                val detail =
                    buildProfessorDetailText(
                        "Insegnamento" to title,
                        "AD ID" to adId,
                        "Codice" to code,
                        "CdS" to courseOfStudy,
                        "Anno accademico" to academicYear,
                        "Tipo codice" to typeCode,
                        "Tipologia" to type,
                        "Ore" to hours,
                    )

                FeatureItemData(
                    title = title,
                    subtitle = subtitle,
                    detail = detail,
                    adsceId = syllabusId,
                )
            }
            .sortedWith(
                compareBy<FeatureItemData>(
                    { it.detail.orEmpty().substringAfter("CdS:", "").substringBefore('\n').trim().lowercase() },
                    {
                        parseAcademicYearForProfessorSort(
                            it.detail.orEmpty().substringAfter("Anno accademico:", "").substringBefore('\n').trim(),
                        )
                    },
                    { it.title.lowercase() },
                ),
            )

    return resolveProfessorLegacyItemsOrFallback(payload, items)
}

private fun RemoteUniBackendServiceEngine.extractProfessorThesisItems(payload: JsonElement?): List<FeatureItemData> {
    val items =
        extractObjectsDeep(payload)
            .mapNotNull { item ->
                val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
                val surname =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "COGNOME",
                            "cognome",
                            "surname",
                            "studentSurname",
                            "tesistaCognome",
                        ),
                    )
                val name =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "NOME",
                            "nome",
                            "name",
                            "studentName",
                            "tesistaNome",
                        ),
                    )
                val studentName =
                    listOfNotNull(
                        surname,
                        name,
                    )
                        .joinToString(" ")
                        .ifBlank { null }
                val thesisTitle =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "TITOLO_TESI",
                            "titoloTesi",
                            "thesisTitle",
                            "title",
                            "titolo",
                            "thesis",
                        ),
                    )
                val serialCode =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "MATRICOLA",
                            "matricola",
                            "serialCode",
                            "studentSerialCode",
                            "tesistaMatricola",
                        ),
                    )
                val courseType =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "PERCORSO",
                            "percorso",
                            "courseType",
                            "tipoPercorso",
                            "tipoCorso",
                        ),
                    )
                val course =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "DES_CDS",
                            "CDS",
                            "cds",
                            "course",
                            "corso",
                            "degreeCourse",
                            "cdsDes",
                            "corsoDiStudi",
                        ),
                    )
                val subject =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "ARGOMENTO",
                            "argomento",
                            "subject",
                            "topic",
                        ),
                    )
                val thesisDate =
                    normalizeDate(
                        item.firstString(
                            "DATA_TESI",
                            "thesisDate",
                            "dataTesi",
                            "dataDiscussione",
                            "date",
                            "discussionDate",
                        ),
                    )
                val rating =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "VOTO",
                            "voto",
                            "rating",
                            "vote",
                            "finalVote",
                        ),
                    )
                val degreeBase =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "BASE",
                            "base",
                            "degreeBase",
                            "graduationBase",
                            "baseLaurea",
                        ),
                    )
                val honors =
                    normalizeProfessorThesisHonors(
                        item.firstString(
                            "LODE",
                            "lode",
                            "honors",
                            "conLode",
                        ),
                    )
                val advisor =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "RELATORE",
                            "advisor",
                            "relatore",
                            "supervisor",
                            "docente",
                        ),
                    )
                val coAdvisor =
                    normalizeProfessorThesisValue(
                        item.firstString(
                            "CORRELATORE",
                            "coAdvisor",
                            "correlatore",
                            "coRelatore",
                            "coSupervisor",
                        ),
                    )
                val thesisSignals =
                    listOfNotNull(
                        studentName,
                        thesisTitle,
                        serialCode,
                        course,
                        thesisDate,
                        subject,
                        rating,
                        advisor,
                    ).size
                if (thesisSignals < 2) {
                    return@mapNotNull null
                }
                val title = studentName ?: thesisTitle ?: return@mapNotNull null
                val subtitle =
                    listOfNotNull(
                        course,
                        thesisDate?.let { "Discussione: $it" },
                    )
                        .joinToString(" | ")
                        .ifBlank { null }
                val detail =
                    buildProfessorDetailText(
                        "Cognome" to surname,
                        "Nome" to name,
                        "Matricola" to serialCode,
                        "Percorso" to courseType,
                        "CdS" to course,
                        "Argomento" to subject,
                        "Titolo tesi" to thesisTitle,
                        "Discussione" to thesisDate,
                        "Voto" to rating,
                        "Base di laurea" to degreeBase,
                        "Lode" to honors,
                        "Relatore" to advisor,
                        "Correlatore" to coAdvisor,
                    )

                FeatureItemData(
                    title = title,
                    subtitle = subtitle,
                    detail = detail,
                    adsceId =
                        contextualizedKey?.firstString(
                            "adsceId",
                            "ADSCE_ID",
                            "adsce_id",
                            "idAdsce",
                            "ID_ADSCE",
                        )
                            ?: item.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                                "adCod",
                                "AD_COD",
                            ),
                )
            }
            .sortedWith(
                compareByDescending<FeatureItemData> {
                    parseDateForProfessorSort(
                        it.subtitle
                            ?.substringAfter("Discussione:", "")
                            ?.trim(),
                    )
                }.thenBy { it.title.lowercase() },
            )

    return items.ifEmpty { extractGenericFeatureItems(payload) }
}

private fun RemoteUniBackendServiceEngine.extractProfessorReportsItems(payload: JsonElement?): List<FeatureItemData> {
    val items =
        extractLegacyProfessorObjects(
            payload = payload,
            predicate = ::isLegacyProfessorReportObject,
        )
            .mapNotNull { item ->
                val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
                val surname = item.firstString("COGNOME", "cognome", "surname")
                val name = item.firstString("NOME", "nome", "name")
                val fullName =
                    listOfNotNull(
                        surname?.trim()?.takeIf { it.isNotBlank() },
                        name?.trim()?.takeIf { it.isNotBlank() },
                    )
                        .joinToString(" ")
                        .ifBlank { null }
                val teaching =
                    item.firstString(
                        "AD_STU",
                        "INSEGNAMENTO",
                        "AD_DES",
                        "DES_AD",
                        "ad_des",
                        "adStu",
                        "adDes",
                        "insegnamento",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: contextualizedKey
                            ?.firstString("adDes", "AD_DES", "ad_des", "description", "des")
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                val examDate =
                    normalizeDateTime(
                        item.firstString(
                            "DATA_APP",
                            "DATA_APPELLO",
                            "data_app",
                            "dataApp",
                            "dataAppello",
                            "DATA_INIZIO_APP",
                            "dataInizioApp",
                            "date",
                            "examDate",
                        ),
                    )
                val registrationDate =
                    normalizeDateTime(
                        item.firstString(
                            "DATA_ESA",
                            "dataEsa",
                            "registrationDate",
                            "dataRegistrazione",
                            "registrationAt",
                        ),
                    )
                val matricola =
                    item.firstString("MATRICOLA", "matricola")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val cfu =
                    item.firstString("CFU", "cfu")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val role =
                    item.firstString("RUOLO", "ruolo", "role")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val rawStatusCode =
                    item.firstString("STATO", "stato")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val rawBatchStatusCode =
                    item.firstString("STATO_LOTTO", "statoLotto")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val reportStatus = resolveProfessorReportStatusLabel(item)
                val batchStatus = resolveProfessorBatchStatusLabel(item)
                val grade =
                    resolveProfessorReportGradeLabel(
                        rawVote =
                            item.firstString(
                                "VOTO",
                                "ESITO_VOTO",
                                "TIPO_GIUD_COD",
                                "voto",
                                "esitoVoto",
                                "tipoGiudCod",
                                "rating",
                            ),
                        causale = item.firstString("CAUSALE", "causale"),
                        causaleCode = item.firstString("CAUSALE_COD", "causaleCod"),
                    )
                val reportSignals =
                    listOfNotNull(
                        teaching,
                        fullName?.takeIf { it.isNotBlank() },
                        matricola,
                        examDate,
                        registrationDate,
                        grade,
                        reportStatus,
                        rawStatusCode,
                        rawBatchStatusCode,
                    ).distinct()
                if (reportSignals.size < 2) {
                    return@mapNotNull null
                }
                val studentName = fullName?.trim()?.takeIf { it.isNotBlank() }
                val title =
                    teaching
                        ?: studentName
                        ?: matricola
                        ?: return@mapNotNull null
                val subtitle =
                    listOfNotNull(
                        studentName?.takeIf { !it.equals(title, ignoreCase = true) },
                        examDate?.let { "Appello: $it" },
                    )
                        .joinToString(" | ")
                        .ifBlank { null }
                val detail =
                    buildProfessorDetailText(
                        "Insegnamento" to teaching,
                        "Studente" to studentName,
                        "Cognome" to surname,
                        "Nome" to name,
                        "Matricola" to matricola,
                        "CFU" to cfu,
                        "Data appello" to examDate,
                        "Registrazione" to registrationDate,
                        "Voto" to grade,
                        "Ruolo" to role,
                        "Stato verbale" to reportStatus,
                        "Stato lotto" to batchStatus,
                        "Causale" to item.firstString("CAUSALE", "causale"),
                    )

                FeatureItemData(
                    title = title,
                    subtitle = subtitle,
                    detail = detail,
                    adsceId =
                        contextualizedKey?.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID", "adCod", "AD_COD")
                            ?: item.firstString("ADSCE_ID", "adsceId", "AD_ID", "adId", "adCod", "AD_COD"),
                )
            }
            .sortedWith(
                compareByDescending<FeatureItemData> {
                    parseDateForProfessorSort(
                        it.subtitle
                            ?.substringAfter("Appello:", "")
                            ?.trim(),
                    )
                }.thenBy { it.title.lowercase() },
            )

    return resolveProfessorLegacyItemsOrFallback(payload, items)
}

private fun RemoteUniBackendServiceEngine.extractProfessorExamRoundsItems(payload: JsonElement?): List<FeatureItemData> {
    val rounds =
        extractObjectsDeep(payload)
            .mapNotNull { item -> toExamRound(item = item) }
            .sortedBy { round ->
                val sortKey = parseDateTimeForSort(round.dateTime)
                if (sortKey == Long.MIN_VALUE) Long.MAX_VALUE else sortKey
            }

    if (rounds.isEmpty()) {
        return extractGenericFeatureItems(payload)
    }

    return rounds.map { round ->
        FeatureItemData(
            title = round.courseName,
            subtitle = round.dateTime.takeIf { it.isNotBlank() },
            detail =
                buildProfessorDetailText(
                    "Aula" to round.room.takeIf { it.isNotBlank() && it != "-" },
                    "Disponibilita" to round.availableSlots.takeIf { it > 0 }?.toString(),
                    "Registrazioni" to round.totalRegistrations?.toString(),
                    "Presidente" to round.presidentFullName,
                    "Apertura iscrizioni" to normalizeDate(round.registrationStartingDate),
                    "Chiusura iscrizioni" to normalizeDate(round.registrationEndingDate),
                    "Tipologia" to resolveProfessorExamRoundTypeLabel(round.typeCode),
                    "Note" to round.notes,
                ),
            adsceId = round.adsceId ?: round.adId,
        )
    }
}

private fun RemoteUniBackendServiceEngine.extractProfessorExamRoundsItemsV2(payload: JsonElement?): List<FeatureItemData> {
    val items =
        extractObjectsDeep(payload)
            .mapNotNull { item ->
                val teachingTitle =
                    item.firstString(
                        "INSEGNAMENTO",
                        "DES_AD",
                        "ad_des",
                        "adDes",
                        "insegnamento",
                        "teaching",
                        "des",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val description =
                    item.firstString(
                        "description",
                        "DESCRIZIONE",
                        "adDescr",
                        "insegnamentoDes",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val title = teachingTitle ?: description ?: return@mapNotNull null
                val courseOfStudy =
                    item.firstString(
                        "DES_CDS",
                        "CORSO",
                        "cdsDes",
                        "CDS_DES",
                        "cds",
                        "corso",
                        "course",
                        "courseOfStudy",
                        "degreeCourse",
                        "cdsDescription",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                val date =
                    item.firstString(
                        "dataInizioApp",
                        "data_inizio_app",
                        "date",
                        "dataApp",
                        "data",
                        "startingDate",
                        "DATA_INIZIO_APP",
                        "DATA",
                    )
                val time =
                    item.firstString(
                        "oraEsa",
                        "ora_esa",
                        "examTime",
                        "ora",
                        "hour",
                        "ORA",
                    )
                val dateTime =
                    mergeDateAndTime(date, time)
                        .trim()
                        .takeIf { it.isNotBlank() }
                val registrationStart =
                    normalizeDate(
                        item.firstString(
                            "DATA_INIZIO_ISCR",
                            "registrationStartingDate",
                            "dataInizioPrenotazioni",
                            "dataInizioIscr",
                            "bookingStartDate",
                        ),
                    )
                val registrationEnd =
                    normalizeDate(
                        item.firstString(
                            "DATA_FINE_ISCR",
                            "registrationEndingDate",
                            "dataFinePrenotazioni",
                            "dataFineIscr",
                            "bookingEndDate",
                        ),
                    )
                val bookableWindow =
                    listOfNotNull(registrationStart, registrationEnd)
                        .joinToString(" - ")
                        .ifBlank { null }
                val code =
                    item.firstString(
                        "COD_AD",
                        "COD",
                        "adCod",
                        "AD_COD",
                        "code",
                        "codice",
                        "courseCode",
                        "adId",
                        "AD_ID",
                    )
                        ?: item.objectOrNull("chiaveADContestualizzata")
                            ?.firstString(
                                "adCod",
                                "AD_COD",
                                "code",
                                "codice",
                                "adId",
                                "AD_ID",
                            )
                val role =
                    item.firstString(
                        "RUOLO",
                        "ruolo",
                        "roleDes",
                        "roleDescription",
                        "role",
                    )
                val verbalization =
                    item.firstString(
                        "TIPO_GESTIONE",
                        "verbalizzazione",
                        "verbalizzazioneDes",
                        "verbalization",
                        "verbalizationDes",
                        "verbalizationType",
                        "verbalizationTypeDes",
                        "tipoVerbalizzazione",
                        "tipoVerbalizzazioneDes",
                        "managementType",
                        "modalitaVerbalizzazione",
                    )
                val examType =
                    item.firstString(
                        "TIPO_APPELLO",
                        "TIPO_ESAME",
                        "tipoAppelloDes",
                        "tipoAppello",
                        "examType",
                        "examTypeDes",
                        "typeDescription",
                        "registrationTypeDes",
                    )
                        ?: resolveProfessorExamRoundTypeLabel(
                            item.firstString(
                                "typeCode",
                                "TYPE_CODE",
                                "type",
                            ),
                        )
                val status =
                    item.objectOrNull("statoAdsce")
                        ?.firstString("value", "description", "label")
                        ?: item.firstString(
                            "DES_STATO",
                            "STATO_DES",
                            "statoDes",
                            "statusDescription",
                            "status",
                            "stato",
                            "state",
                        )
                val totalRegistrations =
                    item.firstInt(
                        "totalRegistrations",
                        "registrazioni",
                        "PRENOTAZIONI",
                        "numRegistrazioni",
                        "numeroRegistrazioni",
                        "prenotati",
                        "numeroPrenotati",
                        "booked",
                        "bookingsCount",
                        "reservations",
                    ) ?: 0
                val totalReports =
                    item.firstInt(
                        "totalReports",
                        "verbali",
                        "NR_VERBALI",
                        "numVerbali",
                        "numeroVerbali",
                        "verbalized",
                        "verbalizzati",
                        "reportCount",
                        "reportsCount",
                    ) ?: 0
                val commission =
                    item.firstDelimitedString(
                        "commissione",
                        "commissioneDes",
                        "commissionDes",
                        "commission",
                        "commissionMembers",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: "Nessuna Commissione"
                val bookingDetail =
                    item.firstString(
                        "prenotazione",
                        "prenotazioni",
                        "booking",
                        "bookingDescription",
                        "reservation",
                    )
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: if (totalRegistrations > 0) {
                            "$totalRegistrations prenotazioni"
                        } else {
                            "Nessuna Prenotazione"
                        }
                val notes = item.firstString("notes", "note", "NOTES")
                val adsceId =
                    item.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID", "adCod", "AD_COD")
                        ?: item.objectOrNull("chiaveADContestualizzata")
                            ?.firstString(
                                "adsceId",
                                "ADSCE_ID",
                                "adId",
                                "AD_ID",
                                "adCod",
                                "AD_COD",
                            )
                val sortKey =
                    parseDateTimeForSort(dateTime)
                        .let { if (it == Long.MIN_VALUE) Long.MAX_VALUE else it }

                Triple(
                    courseOfStudy.orEmpty(),
                    sortKey,
                    FeatureItemData(
                        title = title,
                        subtitle = courseOfStudy,
                        detail =
                            buildProfessorDetailText(
                                "Insegnamento" to title,
                                "Descrizione" to
                                    description?.takeUnless {
                                        it.equals(title, ignoreCase = true)
                                    },
                                "Codice" to code,
                                "CDS" to courseOfStudy,
                                "Ruolo" to role,
                                "Data" to dateTime,
                                "Prenotabile" to bookableWindow,
                                "Verbalizzazione" to verbalization,
                                "Tipo appello" to examType,
                                "Stato" to status,
                                "Prenotati" to totalRegistrations.toString(),
                                "Verbali" to totalReports.toString(),
                                "Commissione" to commission,
                                "Prenotazione" to bookingDetail,
                                "Note" to notes,
                            ),
                        adsceId = adsceId,
                    ),
                )
            }
            .sortedWith(
                compareBy<Triple<String, Long, FeatureItemData>>(
                    { it.first.lowercase() },
                    { it.second },
                    { it.third.title.lowercase() },
                ),
            )
            .map { it.third }

    return items.ifEmpty { extractGenericFeatureItems(payload) }
}

private fun RemoteUniBackendServiceEngine.buildProfessorDetailText(vararg fields: Pair<String, String?>): String? {
    return fields
        .mapNotNull { (label, value) ->
            value
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { "$label: $it" }
        }
        .joinToString("\n")
        .ifBlank { null }
}

private fun RemoteUniBackendServiceEngine.normalizeProfessorAcademicYear(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val startYear = value.take(4).toIntOrNull()
    if (value.length == 4 && startYear != null && startYear in 1900..2999) {
        return "$startYear/${startYear + 1}"
    }
    return value
}

private fun RemoteUniBackendServiceEngine.normalizeProfessorHours(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val normalized = value.removeSuffix(".0")
    return if (normalized.any { it.isDigit() } && !normalized.contains("ore", ignoreCase = true)) {
        "$normalized ore"
    } else {
        normalized
    }
}

private fun RemoteUniBackendServiceEngine.parseAcademicYearForProfessorSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    return value.take(4).toLongOrNull() ?: Long.MIN_VALUE
}

private fun RemoteUniBackendServiceEngine.parseDateForProfessorSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    if (value.length >= 10 && value[2] == '/' && value[5] == '/') {
        val day = value.substring(0, 2).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(3, 5).toLongOrNull() ?: return Long.MIN_VALUE
        val year = value.substring(6, 10).toLongOrNull() ?: return Long.MIN_VALUE
        return (year * 10_000L) + (month * 100L) + day
    }
    return parseDateTimeForSort(value)
}

private fun RemoteUniBackendServiceEngine.normalizeProfessorTeachingTypeLabel(raw: String?): String? {
    return when (raw?.trim()?.uppercase()) {
        "LEZ" -> "Lezione"
        "LAB" -> "Laboratorio"
        "SEM" -> "Seminario"
        else -> raw?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun RemoteUniBackendServiceEngine.normalizeProfessorThesisValue(raw: String?): String? {
    return raw
        ?.trim()
        ?.removeSuffix(".0")
        ?.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.normalizeProfessorThesisHonors(raw: String?): String? {
    return when (raw?.trim()?.uppercase()) {
        "1", "S", "SI", "Y", "YES", "TRUE", "L", "LODE" -> "e lode"
        "0", "N", "NO", "FALSE" -> null
        else -> raw?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun RemoteUniBackendServiceEngine.resolveProfessorReportGradeLabel(
    rawVote: String?,
    causale: String?,
    causaleCode: String?,
): String? {
    val normalizedVote =
        rawVote
            ?.trim()
            ?.removeSuffix(".0")
            ?.takeIf { it.isNotBlank() }

    return when (normalizedVote) {
        "31" -> "30L"
        "999", "IDO" -> "IDO"
        "SUP" -> "Superato"
        "994" -> "INS"
        "0" ->
            when (causaleCode?.trim()) {
                "1" -> "RIT"
                "2" -> "ASS"
                else ->
                    causale
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.take(3)
                        ?.uppercase()
                        ?: "ASS"
            }

        else -> normalizedVote
    }
}

private fun RemoteUniBackendServiceEngine.resolveProfessorReportStatusLabel(item: JsonObject): String? {
    item.firstString("DES_STATO", "STATO_DES", "statoDes", "statusDescription")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let { return it }

    return when (item.firstString("STATO", "stato")?.trim()) {
        "4" -> "Caricato"
        "5" -> "Annullato"
        "2" -> "Importato"
        else -> item.firstString("STATO", "stato")?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun RemoteUniBackendServiceEngine.resolveProfessorBatchStatusLabel(item: JsonObject): String? {
    return when (item.firstString("STATO_LOTTO", "statoLotto")?.trim()?.uppercase()) {
        "A" -> "Archiviato"
        "G" -> "Generato"
        "S" -> "Sospeso"
        "X" -> "Annullato"
        else -> item.firstString("STATO_LOTTO", "statoLotto")?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun RemoteUniBackendServiceEngine.resolveProfessorExamRoundTypeLabel(raw: String?): String? {
    return when (raw?.trim()?.uppercase()) {
        "S" -> "Scritto"
        "O" -> "Orale"
        "SO", "OS" -> "Scritto e orale"
        else -> null
    }
}

private fun RemoteUniBackendServiceEngine.normalizeExamRoundTypeCode(raw: String?): String? {
    val normalized = raw?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
    return when (normalized) {
        "S", "SCRITTO" -> "S"
        "O", "ORALE" -> "O"
        "SO", "OS", "SCRITTO E ORALE", "ORALE E SCRITTO" -> "SO"
        "PP", "PROVA PARZIALE", "PARZIALE" -> "PP"
        else -> normalized
    }
}

private fun RemoteUniBackendServiceEngine.newsTypeLabel(raw: String?): String? {
    val normalized = raw?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
    val numeric = normalized.toDoubleOrNull()?.toInt()
    return when {
        numeric in setOf(1, 6, 16, 28) ||
                normalized in
                setOf(
                    "1",
                    "6",
                    "16",
                    "28",
                    "ateneo",
                    "university",
                    "uni",
                ) -> "Ateneo"

        numeric in setOf(2, 14, 26) ||
                normalized in
                setOf(
                    "2",
                    "14",
                    "26",
                    "dip",
                    "dipartimento",
                    "department",
                    "dept",
                ) -> "Dipartimento"

        numeric in setOf(3, 15, 27) ||
                normalized in
                setOf(
                    "3",
                    "15",
                    "27",
                    "cds",
                    "corso",
                    "corso di studi",
                    "course",
                ) -> "Corso di studi"

        else -> null
    }
}

private fun RemoteUniBackendServiceEngine.firstNonLinkNewsText(vararg candidates: String?): String? {
    return candidates
        .asSequence()
        .mapNotNull { it?.trim()?.takeIf { value -> value.isNotBlank() } }
        .firstOrNull { candidate -> !isLikelyUrlOnly(candidate) }
        ?: candidates
            .asSequence()
            .mapNotNull { it?.trim()?.takeIf { value -> value.isNotBlank() } }
            .firstOrNull()
}

private fun RemoteUniBackendServiceEngine.isLikelyUrlOnly(value: String): Boolean {
    val compact = value.trim()
    if (compact.contains(' ')) {
        return false
    }
    return compact.startsWith("http://", ignoreCase = true) ||
            compact.startsWith("https://", ignoreCase = true) ||
            compact.startsWith("www.", ignoreCase = true)
}

private fun RemoteUniBackendServiceEngine.normalizeNewsText(raw: String?): String? {
    val input = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val withLines =
        input.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\r\n", "\n")
    val withoutTags = withLines.replace(Regex("<[^>]+>"), " ")
    val normalized =
        withoutTags
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'", ignoreCase = true)
            .replace(Regex("[\\t ]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    return normalized.takeIf { it.isNotBlank() }
}

private fun RemoteUniBackendServiceEngine.formatNewsText(raw: String?): String {
    val normalized = normalizeNewsText(raw)
    return normalized?.takeIf { it.isNotBlank() }
        ?: localized(Res.string.backend_content_not_available)
}

private fun RemoteUniBackendServiceEngine.extractGenericFeatureItems(payload: JsonElement?): List<FeatureItemData> {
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
                                FeatureItemData(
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
                ?.let { value -> listOf(FeatureItemData(title = value)) }
                .orEmpty()

        else -> emptyList()
    }
}

private fun RemoteUniBackendServiceEngine.buildFeatureItem(
    item: JsonObject,
    index: Int
): FeatureItemData {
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

    return FeatureItemData(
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

internal suspend fun RemoteUniBackendServiceEngine.authenticateProfile(
    username: String,
    password: String,
    selectedCareer: LoginCareerOption? = null,
): RemoteAuthenticationOutcome {
    val appVersion = currentAppVersionName()?.trim()?.takeIf { it.isNotBlank() }
    val model = currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() }
    val osVersion = currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() }
    val platform =
        if (osVersion?.startsWith("ios", ignoreCase = true) == true) "ios"
        else "android"
    val uuid = currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
    val notificationsToken =
        currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual"
    val loginPayload = buildJsonObject {
        put("user", username)
        put("pass", password)
        put("password", password)
        put("matricola", selectedCareer?.matricola.orEmpty())
        put("cds_id", selectedCareer?.cdsId.orEmpty())
        put("dip_id", selectedCareer?.dipId.orEmpty())
        put("tokenNotifiche", notificationsToken)
        put("platform", platform)
        uuid?.let { put("uuid", it) }
        appVersion?.let {
            put("appVersion", it)
            put("cordovaVersion", it)
            put("versioneApp", it)
        }
        osVersion?.let { put("osVersion", it) }
        model?.let { put("model", it) }
    }

    val registrationResponse = postJson(ApiConfig.registrationEndpoint, loginPayload)
    resolveAuthenticationOutcome(registrationResponse.payload, username)?.let {
        return it
    }

    val loginCheckResponse = postJson(ApiConfig.loginCheckEndpoint, loginPayload)
    resolveAuthenticationOutcome(loginCheckResponse.payload, username)?.let {
        return it
    }

    val message =
        extractErrorMessage(registrationResponse.payload)
            ?: extractErrorMessage(loginCheckResponse.payload)
            ?: defaultLoginErrorMessage(
                registrationStatus = registrationResponse.statusCode,
                loginCheckStatus = loginCheckResponse.statusCode,
            )
    throw IllegalStateException(message)
}

private fun RemoteUniBackendServiceEngine.resolveAuthenticationOutcome(
    payload: JsonElement?,
    fallbackUsername: String,
): RemoteAuthenticationOutcome? {
    val careers = extractCareerOptions(payload, fallbackUsername)
    if (careers.size > 1) {
        return RemoteAuthenticationOutcome.CareerSelectionRequired(careers)
    }
    extractProfileObject(payload)?.let { profile ->
        return RemoteAuthenticationOutcome.Profile(profile)
    }
    return null
}

internal suspend fun RemoteUniBackendServiceEngine.postJson(
    url: String,
    payload: JsonObject
): HttpJsonResponse {
    val response =
        client.post(url) {
            header(
                HttpHeaders.ContentType,
                ContentType.Application.Json.toString()
            )
            setBody(payload.toString())
        }
    val body = response.bodyAsText()
    return HttpJsonResponse(
        statusCode = response.status.value,
        payload = parseJson(body),
        rawBody = body,
    )
}

private suspend fun RemoteUniBackendServiceEngine.putJson(
    url: String,
    payload: JsonObject,
    headers: Map<String, String> = emptyMap(),
): HttpJsonResponse {
    val response =
        client.put(url) {
            header(
                HttpHeaders.ContentType,
                ContentType.Application.Json.toString()
            )
            headers.forEach { (key, value) -> header(key, value) }
            setBody(payload.toString())
        }
    val body = response.bodyAsText()
    return HttpJsonResponse(
        statusCode = response.status.value,
        payload = parseJson(body),
        rawBody = body,
    )
}

internal suspend fun RemoteUniBackendServiceEngine.resolvePhotoUrl(
    user: BackendUser,
    profile: JsonObject? = null,
): String? {
    val direct =
        profile?.firstString(
            "photoId",
            "photo_id",
            "foto",
            "fototessera",
            "immagine",
            "image",
            "img",
            "avatar",
        )
            ?: findImageCandidate(profile)
    if (!direct.isNullOrBlank()) {
        return ensureImageUrl(direct)
    }

    val payload =
        runCatching {
            getSyncJson(
                user = user,
                serviceId = SyncServiceId.FOTOTESSERA,
            )
        }
            .getOrNull()

    val fromSync = findImageCandidate(payload)
    if (!fromSync.isNullOrBlank()) {
        return ensureImageUrl(fromSync)
    }

    val fromSession =
        runCatching { fetchAppSessionPayload(user) }
            .getOrNull()
            ?.let { sessionPayload -> findImageCandidate(sessionPayload) }
    return ensureImageUrl(fromSession)
}

internal suspend fun RemoteUniBackendServiceEngine.getSyncJson(
    user: BackendUser,
    serviceId: Int,
    params: JsonElement = JsonNull,
): JsonElement? {
    runCatching { updateDeviceInfoIfNeeded(user) }
    val token =
        user.token ?: throw IllegalStateException("Token mancante nella sessione.")
    val password =
        user.password
            ?: throw IllegalStateException("Password mancante nella sessione.")
    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
            ?: "uuid"
    val payload = buildJsonObject {
        put("token", token)
        put("uuid", deviceUid)
        put("id_servizio", serviceId)
        put("pass", password)
        put("params", params)
    }

    val response = postJson(ApiConfig.syncServiceEndpoint, payload)
    if (response.statusCode !in 200..299) {
        val message =
            extractErrorMessage(response.payload)
                ?: localized(Res.string.backend_sync_error, response.statusCode)
        throw IllegalStateException(message)
    }
    return response.payload
}

internal suspend fun RemoteUniBackendServiceEngine.loadBookedExamRoundFromInfo(
    user: BackendUser,
    params: BookedExamRoundParams,
): ExamRoundData? {
    val infoPayload =
        getCinecaJson(
            endpointTemplate = ApiConfig.appelliInfoPrenotatiEndpoint,
            user = user,
            pathParams =
                mapOf(
                    "cdsId" to params.cdsId,
                    "adId" to params.adId,
                    "appId" to params.appId,
                ),
        )
    val infoObjects = extractObjectsDeep(infoPayload)
    if (infoObjects.isEmpty()) {
        return null
    }

    val roundFromInfo =
        infoObjects
            .mapNotNull { infoItem ->
                val merged =
                    JsonObject(
                        infoItem.toMutableMap().apply {
                            put(
                                "cdsId",
                                JsonPrimitive(params.cdsId)
                            )
                            put(
                                "adId",
                                JsonPrimitive(params.adId)
                            )
                            put(
                                "appId",
                                JsonPrimitive(params.appId)
                            )
                            params.adsceId?.let { value ->
                                put(
                                    "adsceId",
                                    JsonPrimitive(value)
                                )
                            }
                            params.position?.let { value ->
                                put(
                                    "position",
                                    JsonPrimitive(value)
                                )
                            }
                        }
                    )
                toExamRound(
                    item = merged,
                    forcedOpen = false,
                    booked = true,
                    fallbackCdsId = user.cdsId,
                )
            }
            .firstOrNull()
    if (roundFromInfo != null) {
        return roundFromInfo
    }

    val fallbackItem = buildJsonObject {
        put("cdsId", params.cdsId)
        put("adId", params.adId)
        put("appId", params.appId)
        params.adsceId?.let { put("adsceId", it) }
    }
    return toExamRound(
        item = fallbackItem,
        forcedOpen = false,
        booked = true,
        fallbackCdsId = user.cdsId,
    )
}

internal suspend fun RemoteUniBackendServiceEngine.extractCfuTarget(user: BackendUser): Int? {
    val cdsId = user.cdsId ?: return null
    val cfuJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.cfuEndpoint,
            user = user,
            pathParams = mapOf("cdsId" to cdsId),
        )
    val items = extractObjects(cfuJson)
    val explicitTotals =
        items
            .mapNotNull { item ->
                item.firstInt(
                    "cfuTotali",
                    "totCfu",
                    "creditiTotali",
                    "numCreditiTotali",
                    "totaleCfu",
                    "totaleCrediti",
                )
            }
            .filter { it > 0 }
    if (explicitTotals.isNotEmpty()) {
        return explicitTotals.maxOrNull()
    }

    val maxCandidates =
        items
            .mapNotNull { item ->
                item.firstInt(
                    "valoreMax",
                    "maxCfu",
                    "crediti",
                    "cfu",
                )
            }
            .filter { it > 0 }
    if (maxCandidates.isNotEmpty()) {
        return maxCandidates.maxOrNull()
    }

    val minCandidates =
        items
            .mapNotNull { item ->
                item.firstInt("valoreMin", "minCfu")
            }
            .filter { it > 0 }
    return minCandidates.maxOrNull()
}

internal suspend fun RemoteUniBackendServiceEngine.extractAcquiredCfuFromStudyPlan(user: BackendUser): Int? {
    val stuId = user.stuId ?: return null
    val plansJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.studyPlanMetadataEndpoint,
            user = user,
            pathParams = mapOf("stuId" to stuId),
            queryParams = mapOf("order" to "-pianoId"),
        )
    val plans = extractObjects(plansJson)
    val selectedPlan =
        plans
            .sortedByDescending { it.firstInt("id", "pianoId") ?: 0 }
            .firstOrNull { plan ->
                plan.firstString("status", "statoPiano", "stato")
                    ?.lowercase()
                    ?.contains("approv") == true
            }
            ?: plans.firstOrNull() ?: return null

    val pianoId = selectedPlan.firstString("id", "pianoId") ?: return null
    val fullPlanJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.pianoCompletoEndpoint,
            user = user,
            pathParams =
                mapOf(
                    "stuId" to stuId,
                    "pianoId" to pianoId,
                ),
        )

    val activityItems =
        when (fullPlanJson) {
            is JsonObject -> {
                val activityArray = fullPlanJson["attivita"] as? JsonArray
                if (activityArray != null) {
                    activityArray.mapNotNull { it as? JsonObject }
                } else {
                    extractObjects(fullPlanJson)
                }
            }

            else -> extractObjects(fullPlanJson)
        }

    return sumLegacyAcquiredCfu(activityItems)
}

internal suspend fun RemoteUniBackendServiceEngine.extractCfuTargetFromStudyPlan(user: BackendUser): Int? {
    val stuId = user.stuId ?: return null
    val plansJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.studyPlanMetadataEndpoint,
            user = user,
            pathParams = mapOf("stuId" to stuId),
            queryParams = mapOf("order" to "-pianoId"),
        )
    val plans = extractObjects(plansJson)
    val selectedPlan =
        plans
            .sortedByDescending { it.firstInt("id", "pianoId") ?: 0 }
            .firstOrNull { plan ->
                plan.firstString("status", "statoPiano", "stato")
                    ?.lowercase()
                    ?.contains("approv") == true
            }
            ?: plans.firstOrNull() ?: return null

    val pianoId = selectedPlan.firstString("id", "pianoId") ?: return null
    val fullPlanJson =
        getCinecaJson(
            endpointTemplate = ApiConfig.pianoCompletoEndpoint,
            user = user,
            pathParams =
                mapOf(
                    "stuId" to stuId,
                    "pianoId" to pianoId,
                ),
        )

    val activityItems =
        when (fullPlanJson) {
            is JsonObject -> {
                val activityArray =
                    listOf("attivita", "attivitaDidattiche", "items", "elenco")
                        .firstNotNullOfOrNull { key -> fullPlanJson[key] as? JsonArray }
                if (activityArray != null) {
                    activityArray.mapNotNull { it as? JsonObject }
                } else {
                    extractObjects(fullPlanJson)
                }
            }

            else -> extractObjects(fullPlanJson)
        }

    val sum =
        activityItems.sumOf { item ->
            extractActivityCfu(item)?.takeIf { it > 0 } ?: 0
        }
    return sum.takeIf { it > 0 }
}

private fun RemoteUniBackendServiceEngine.ensureImageUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.startsWith("http://", ignoreCase = true) ||
        value.startsWith("https://", ignoreCase = true) ||
        value.startsWith("data:", ignoreCase = true)
    ) {
        return value
    }
    if (value.startsWith("base64,", ignoreCase = true)) {
        return "data:image/jpeg;$value"
    }
    if (looksLikeRawBase64(value)) {
        val clean = value.replace("\n", "").replace("\r", "").trim()
        return "data:image/jpeg;base64,$clean"
    }
    val normalized = value.removePrefix("/")
    if (normalized.isBlank()) {
        return null
    }
    return ApiConfig.imagesBaseUrl + normalized
}

private fun RemoteUniBackendServiceEngine.looksLikeRawBase64(value: String): Boolean {
    if (value.length < 120) {
        return false
    }
    val clean = value.replace("\n", "").replace("\r", "").trim()
    if (clean.length < 120 || clean.any { it.isWhitespace() }) {
        return false
    }
    return clean.all { ch ->
        ch.isLetterOrDigit() || ch == '+' || ch == '/' || ch == '='
    }
}

private fun RemoteUniBackendServiceEngine.findImageCandidate(
    element: JsonElement?,
    hinted: Boolean = false,
): String? {
    return when (element) {
        is JsonPrimitive -> {
            val content = element.contentOrNull()?.trim()
            if (content.isNullOrBlank() || content == "null") {
                null
            } else if (hinted || looksLikeImageContent(content)) {
                content
            } else {
                null
            }
        }

        is JsonObject -> {
            val direct =
                element.firstString(
                    "photoId",
                    "photo_id",
                    "photoUrl",
                    "foto",
                    "fototessera",
                    "immagine",
                    "image",
                    "img",
                    "avatar",
                    "url",
                    "path",
                )
            if (!direct.isNullOrBlank()) {
                return direct
            }

            element.entries.forEach { (key, value) ->
                val nextHinted = hinted || key.isImageHintKey()
                val nested = findImageCandidate(value, hinted = nextHinted)
                if (!nested.isNullOrBlank()) {
                    return nested
                }
            }
            null
        }

        is JsonArray -> {
            element.forEach { item ->
                val nested = findImageCandidate(item, hinted = hinted)
                if (!nested.isNullOrBlank()) {
                    return nested
                }
            }
            null
        }

        else -> null
    }
}

private fun String.isImageHintKey(): Boolean {
    val normalized = lowercase()
    return normalized.contains("photo") ||
            normalized.contains("foto") ||
            normalized.contains("image") ||
            normalized.contains("img") ||
            normalized.contains("avatar")
}

private fun RemoteUniBackendServiceEngine.looksLikeImageContent(raw: String): Boolean {
    val value = raw.trim()
    if (value.startsWith("http://", ignoreCase = true) ||
        value.startsWith("https://", ignoreCase = true) ||
        value.startsWith("data:", ignoreCase = true) ||
        value.startsWith("base64,", ignoreCase = true)
    ) {
        return true
    }
    val lower = value.lowercase()
    if (lower.endsWith(".jpg") ||
        lower.endsWith(".jpeg") ||
        lower.endsWith(".png") ||
        lower.endsWith(".webp") ||
        lower.endsWith(".gif")
    ) {
        return true
    }
    return looksLikeRawBase64(value)
}

internal fun RemoteUniBackendServiceEngine.normalizeDateTime(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 16 && value[2] == '/' && value[5] == '/') {
        return value.take(16)
    }
    if (value.length >= 16 && value[4] == '-' && value[7] == '-') {
        val date =
            "${value.substring(8, 10)}/${value.substring(5, 7)}/${value.substring(0, 4)}"
        val time = value.substring(11, 16)
        return "$date $time"
    }
    return normalizeDate(value)
}

internal fun RemoteUniBackendServiceEngine.parseDateTimeForSort(raw: String?): Long {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return Long.MIN_VALUE
    if (value.length >= 16 && value[2] == '/' && value[5] == '/') {
        val day = value.substring(0, 2).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(3, 5).toLongOrNull() ?: return Long.MIN_VALUE
        val year = value.substring(6, 10).toLongOrNull() ?: return Long.MIN_VALUE
        val hour = value.substring(11, 13).toLongOrNull() ?: 0L
        val minute = value.substring(14, 16).toLongOrNull() ?: 0L
        return (((year * 100 + month) * 100 + day) * 100 + hour) * 100 + minute
    }
    if (value.length >= 10 && value[4] == '-' && value[7] == '-') {
        val year = value.substring(0, 4).toLongOrNull() ?: return Long.MIN_VALUE
        val month = value.substring(5, 7).toLongOrNull() ?: return Long.MIN_VALUE
        val day = value.substring(8, 10).toLongOrNull() ?: return Long.MIN_VALUE
        val hour = value.drop(11).take(2).toLongOrNull() ?: 0L
        val minute = value.drop(14).take(2).toLongOrNull() ?: 0L
        return (((year * 100 + month) * 100 + day) * 100 + hour) * 100 + minute
    }
    return Long.MIN_VALUE
}

private fun RemoteUniBackendServiceEngine.defaultLoginErrorMessage(
    registrationStatus: Int,
    loginCheckStatus: Int
): String {
    val firstErrorStatus =
        listOf(registrationStatus, loginCheckStatus).firstOrNull { it !in 200..299 }
    return when (firstErrorStatus) {
        400 -> "Dati non validi. Verifica username e password."
        401, 403 -> "Credenziali non valide."
        null -> localized(Res.string.backend_login_failed_check_credentials)
        else -> localized(Res.string.backend_login_failed_http, firstErrorStatus)
    }
}

internal suspend fun RemoteUniBackendServiceEngine.getCinecaJson(
    endpointTemplate: String,
    user: BackendUser,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? {
    runCatching { updateDeviceInfoIfNeeded(user) }
    val username =
        user.cinecaUsername?.trim()?.takeIf { it.isNotBlank() }
            ?: user.username
            ?: throw IllegalStateException("Username mancante nella sessione.")
    val password =
        user.password
            ?: throw IllegalStateException("Password mancante nella sessione.")
    val basic =
        "Basic ${Base64.encode("$username:$password".encodeToByteArray())}"
    val endpoint = expandEndpoint(endpointTemplate, pathParams)
    val url =
        URLBuilder(endpoint)
            .apply {
                queryParams.forEach { (key, value) ->
                    if (!value.isNullOrBlank()) {
                        parameters.append(key, value)
                    }
                }
            }
            .buildString()

    val (statusCode, payload) = requestCinecaJsonWithRetry(url = url, basic = basic)
    if (statusCode !in 200..299) {
        val message =
            extractErrorMessage(payload)
                ?: localized(Res.string.backend_update_cineca_error, statusCode)
        throw IllegalStateException(message)
    }
    return payload
}

private suspend fun RemoteUniBackendServiceEngine.requestCinecaJsonWithRetry(
    url: String,
    basic: String,
): Pair<Int, JsonElement?> {
    var attempt = 0
    while (attempt < CINECA_REQUEST_MAX_ATTEMPTS) {
        try {
            val response =
                client.get(url) {
                    header(HttpHeaders.Accept, "application/json")
                    header(HttpHeaders.Authorization, basic)
                    header("X-Esse3-permit-invalid-jsessionid", "true")
                }
            val statusCode = response.status.value
            val payload = parseJson(response.bodyAsText())

            val hasRetry = attempt + 1 < CINECA_REQUEST_MAX_ATTEMPTS
            if (statusCode in 500..599 && hasRetry) {
                attempt += 1
                delay(CINECA_REQUEST_RETRY_DELAY_MILLIS * attempt)
                continue
            }
            return statusCode to payload
        } catch (error: Throwable) {
            val hasRetry = attempt + 1 < CINECA_REQUEST_MAX_ATTEMPTS
            if (!isTransientCinecaFailure(error) || !hasRetry) {
                throw error
            }
            attempt += 1
            delay(CINECA_REQUEST_RETRY_DELAY_MILLIS * attempt)
        }
    }

    throw IllegalStateException("Richiesta CINECA non riuscita.")
}

private fun isTransientCinecaFailure(error: Throwable): Boolean {
    if (error is HttpRequestTimeoutException) {
        return true
    }
    val message = error.message?.trim()?.lowercase().orEmpty()
    if (message.isBlank()) {
        return false
    }
    return message.contains("timeout") ||
            message.contains("temporarily unavailable") ||
            message.contains("connection reset") ||
            message.contains("failed to connect")
}

internal suspend fun RemoteUniBackendServiceEngine.getSurveyProxyJson(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String> = emptyMap(),
    queryParams: Map<String, String?> = emptyMap(),
): JsonElement? {
    runCatching { updateDeviceInfoIfNeeded(user) }
    val endpoint = expandEndpoint(endpointTemplate, pathParams)
    val url =
        URLBuilder(endpoint)
            .apply {
                queryParams.forEach { (key, value) ->
                    if (!value.isNullOrBlank()) {
                        parameters.append(key, value)
                    }
                }
            }
            .buildString()

    val response =
        client.get(url) {
            header(HttpHeaders.Accept, "application/json")
            buildSurveyProxyHeaders(user).forEach { (k, v) -> header(k, v) }
        }

    val body = response.bodyAsText()
    val payload = parseJson(body)
    if (response.status.value !in 200..299) {
        val message =
            extractErrorMessage(payload)
                ?: localized(Res.string.backend_update_survey_proxy_error, response.status.value)
        throw IllegalStateException(message)
    }
    return payload
}

internal suspend fun RemoteUniBackendServiceEngine.putSurveyProxyJson(
    user: BackendUser,
    endpointTemplate: String,
    pathParams: Map<String, String>,
    payload: JsonObject,
): HttpJsonResponse {
    runCatching { updateDeviceInfoIfNeeded(user) }
    val endpoint = expandEndpoint(endpointTemplate, pathParams)
    return putJson(endpoint, payload, headers = buildSurveyProxyHeaders(user))
}

private fun RemoteUniBackendServiceEngine.buildSurveyProxyHeaders(user: BackendUser): Map<String, String> {
    val username =
        user.username?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Username mancante nella sessione.")
    val password =
        user.password?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Password mancante nella sessione.")
    val basic =
        "Basic ${Base64.encode("$username:$password".encodeToByteArray())}"
    return mapOf(HttpHeaders.Authorization to basic)
}

internal fun RemoteUniBackendServiceEngine.parseJson(raw: String): JsonElement? {
    if (raw.isBlank()) {
        return null
    }
    return runCatching { json.parseToJsonElement(raw) }.getOrNull()
}

internal fun RemoteUniBackendServiceEngine.extractObjectsDeep(payload: JsonElement?): List<JsonObject> {
    val collected = mutableListOf<JsonObject>()
    val seen = mutableSetOf<String>()

    fun add(item: JsonObject) {
        val key = item.toString()
        if (seen.add(key)) {
            collected += item
        }
    }

    fun walk(node: JsonElement?) {
        when (node) {
            is JsonObject -> {
                add(node)
                node.values.forEach { child -> walk(child) }
            }

            is JsonArray -> node.forEach { child -> walk(child) }
            is JsonPrimitive -> {
                val content = node.contentOrNull()?.trim() ?: return
                if ((content.startsWith("{") && content.endsWith("}")) ||
                    (content.startsWith("[") &&
                            content.endsWith("]"))
                ) {
                    walk(parseJson(content))
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return if (collected.isNotEmpty()) {
        collected
    } else {
        extractObjects(payload)
    }
}

private fun RemoteUniBackendServiceEngine.extractLegacyProfessorObjects(
    payload: JsonElement?,
    predicate: (JsonObject) -> Boolean,
): List<JsonObject> {
    val directCandidates = extractObjects(payload).filter(predicate)
    if (directCandidates.isNotEmpty() || hasExplicitProfessorLegacyCollection(payload)) {
        return directCandidates
    }
    return extractObjectsDeep(payload).filter(predicate)
}

private fun RemoteUniBackendServiceEngine.resolveProfessorLegacyItemsOrFallback(
    payload: JsonElement?,
    items: List<FeatureItemData>,
): List<FeatureItemData> {
    if (items.isNotEmpty()) {
        return items
    }
    if (hasExplicitProfessorLegacyCollection(payload)) {
        return emptyList()
    }
    return extractGenericFeatureItems(payload)
}

private fun hasExplicitProfessorLegacyCollection(payload: JsonElement?): Boolean {
    return when (payload) {
        is JsonArray -> true
        is JsonObject ->
            listOf("items", "data", "result", "results", "list", "elenco", "output")
                .any { key -> payload[key] is JsonArray }

        else -> false
    }
}

private fun isLegacyProfessorTeachingObject(item: JsonObject): Boolean {
    val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
    val title =
        (
            item.firstString("DES_AD", "AD_DES", "ad_des", "adDes", "des")
                ?: contextualizedKey?.firstString("DES_AD", "AD_DES", "ad_des", "adDes", "des")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val courseOfStudy =
        (
            item.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
                ?: contextualizedKey?.firstString("DES_CDS", "cds_des", "CDS_DES", "cdsDes")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val academicYear =
        (
            item.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId")
                ?: contextualizedKey?.firstString("AA_OFF_ID", "aa_off_id", "aaOffId", "offId")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val code =
        (
            item.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
                ?: contextualizedKey?.firstString("COD_AD", "AD_COD", "ad_cod", "adCod", "code")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val adId =
        (
            item.firstString("AD_ID", "ad_id", "adId", "id_insegnamento", "ID_INSEGNAMENTO", "idInsegnamento")
                ?: contextualizedKey?.firstString("AD_ID", "ad_id", "adId", "adsceId", "ADSCE_ID", "adsce_id")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val typeCode =
        (
            item.firstString("TIPO_CRE_COD", "TYPE_CRE_CODE", "typeCreCode")
                ?: contextualizedKey?.firstString("TIPO_CRE_COD", "TYPE_CRE_CODE", "typeCreCode")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    return !title.isNullOrBlank() &&
        (
            !courseOfStudy.isNullOrBlank() ||
                !academicYear.isNullOrBlank() ||
                !code.isNullOrBlank() ||
                !adId.isNullOrBlank() ||
                !typeCode.isNullOrBlank()
        )
}

private fun isLegacyProfessorReportObject(item: JsonObject): Boolean {
    val contextualizedKey = item.objectOrNull("chiaveADContestualizzata")
    val teaching =
        (
            item.firstString(
                "AD_STU",
                "INSEGNAMENTO",
                "AD_DES",
                "DES_AD",
                "ad_des",
                "adStu",
                "adDes",
                "insegnamento",
            )
                ?: contextualizedKey?.firstString("adDes", "AD_DES", "ad_des", "description", "des")
            )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val matricola =
        item.firstString("MATRICOLA", "matricola")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val surname =
        item.firstString("COGNOME", "cognome", "surname")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val name =
        item.firstString("NOME", "nome", "name")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val examDate =
        item.firstString(
            "DATA_APP",
            "DATA_APPELLO",
            "data_app",
            "dataApp",
            "dataAppello",
            "DATA_INIZIO_APP",
            "dataInizioApp",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val registrationDate =
        item.firstString(
            "DATA_ESA",
            "dataEsa",
            "registrationDate",
            "dataRegistrazione",
            "registrationAt",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val status =
        item.firstString("STATO", "stato", "STATO_DES", "statoDes", "STATO_LOTTO", "statoLotto")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val vote =
        item.firstString("VOTO", "ESITO_VOTO", "TIPO_GIUD_COD", "voto", "esitoVoto", "tipoGiudCod", "rating")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val causale =
        item.firstString("CAUSALE", "causale")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val hasStudentIdentity = !matricola.isNullOrBlank() || !surname.isNullOrBlank() || !name.isNullOrBlank()
    val hasReportPayload =
        !examDate.isNullOrBlank() ||
            !registrationDate.isNullOrBlank() ||
            !status.isNullOrBlank() ||
            !vote.isNullOrBlank() ||
            !causale.isNullOrBlank()

    return !teaching.isNullOrBlank() && hasStudentIdentity && hasReportPayload
}

internal fun RemoteUniBackendServiceEngine.extractBookedExamRoundParams(
    payload: JsonElement?
): List<BookedExamRoundParams> {
    val paramsByKey = linkedMapOf<String, BookedExamRoundParams>()

    fun addCandidate(item: JsonObject) {
        val params = toBookedExamRoundParams(item) ?: return
        val key = "${params.cdsId}|${params.adId}|${params.appId}"
        if (!paramsByKey.containsKey(key)) {
            paramsByKey[key] = params
        }
    }

    fun walk(node: JsonElement?) {
        when (node) {
            is JsonObject -> {
                addCandidate(node)
                node.values.forEach { child -> walk(child) }
            }

            is JsonArray -> node.forEach { child -> walk(child) }
            is JsonPrimitive -> {
                val content = node.contentOrNull()?.trim() ?: return
                if ((content.startsWith("{") && content.endsWith("}")) ||
                    (content.startsWith("[") &&
                            content.endsWith("]"))
                ) {
                    walk(parseJson(content))
                }
            }

            else -> Unit
        }
    }

    walk(payload)
    return paramsByKey.values.toList()
}

internal fun RemoteUniBackendServiceEngine.toBookedExamRoundParams(item: JsonObject): BookedExamRoundParams? {
    val cdsId = item.firstString("cdsId", "CDS_ID", "cds_id", "idCds", "ID_CDS")
    val adId =
        item.firstString("adId", "AD_ID", "ad_id", "idAd", "ID_AD")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adId", "AD_ID", "ad_id")
    val appId =
        item.firstString(
            "appId",
            "APP_ID",
            "app_id",
            "idApp",
            "ID_APP",
            "idAppello",
            "ID_APPELLO",
            "id_appello",
        )
    if (cdsId.isNullOrBlank() || adId.isNullOrBlank() || appId.isNullOrBlank()) {
        return null
    }

    val status =
        item.objectOrNull("statoAdsce")?.firstString("value", "description")
            ?: item.firstString("status", "stato", "STATO", "stato_adsce")
    val position = item.firstString("posizApp", "position", "POSIZ_APP", "posiz_app")
    val adsceId =
        item.firstString("adsceId", "ADSCE_ID", "adsce_id", "idAdsce", "ID_ADSCE")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adsceId", "ADSCE_ID", "adsce_id")

    return BookedExamRoundParams(
        cdsId = cdsId,
        adId = adId,
        appId = appId,
        status = status,
        position = position,
        adsceId = adsceId,
    )
}

internal fun RemoteUniBackendServiceEngine.isBookedStatusConfirmed(status: String?): Boolean {
    val normalized = status?.trim()?.uppercase() ?: return false
    return normalized == "F" ||
            normalized.contains("CONFER") ||
            normalized.contains("PRENOT")
}

internal fun RemoteUniBackendServiceEngine.extractProfileObject(payload: JsonElement?): JsonObject? {
    val root = payload as? JsonObject ?: return null

    val directProfile = root.objectOrNull("profilo") ?: root.objectOrNull("profile")
    if (directProfile != null && hasProfileIdentity(directProfile)) {
        return directProfile
    }
    if (hasProfileIdentity(root)) {
        return root
    }

    for (value in root.values) {
        val candidate = value as? JsonObject ?: continue
        if (hasProfileIdentity(candidate)) {
            return candidate
        }
    }
    return null
}

internal fun RemoteUniBackendServiceEngine.extractCareerOptions(
    payload: JsonElement?,
    fallbackUsername: String,
): List<LoginCareerOption> {
    val root = payload as? JsonObject ?: return emptyList()
    val careersArray =
        root.arrayOrNull("carriere")
            ?: root.arrayOrNull("careers")
            ?: root.objectOrNull("result")?.arrayOrNull("carriere")
            ?: root.objectOrNull("result")?.arrayOrNull("careers")
            ?: return emptyList()

    return careersArray
        .mapNotNull { it as? JsonObject }
        .map { candidate -> toLoginCareerOption(candidate, fallbackUsername) }
        .distinctBy { candidate ->
            listOf(
                candidate.type.name,
                candidate.teacherId.orEmpty(),
                candidate.matricola.orEmpty(),
                candidate.matId.orEmpty(),
                candidate.stuId.orEmpty(),
                candidate.cdsId.orEmpty(),
                candidate.dipId.orEmpty(),
            ).joinToString("|")
        }
}

internal fun RemoteUniBackendServiceEngine.isExplicitSessionInvalidPayload(payload: JsonElement?): Boolean {
    val root = payload as? JsonObject ?: return false
    val normalizedStatus =
        root.firstString("esito", "status", "result", "outcome")
            ?.trim()
            ?.lowercase()
    if (normalizedStatus in
        setOf(
            "ko",
            "error",
            "errore",
            "invalid",
            "unauthorized",
            "forbidden",
            "0",
            "false",
        )
    ) {
        return true
    }
    if (!root.firstString("error", "errorcode", "exception").isNullOrBlank()) {
        return true
    }

    val message =
        root.firstString(
            "messaggio",
            "message",
            "detail",
            "errore",
            "error_description",
        )
    return containsSessionInvalidMarker(message)
}

internal suspend fun RemoteUniBackendServiceEngine.validateSessionWithLegacySyncAccounts(user: BackendUser): Boolean? {
    val payload =
        runCatching { getSyncJson(user = user, serviceId = SyncServiceId.ACCOUNTS) }
            .getOrNull()
            ?: return null

    if (isLegacySyncSessionInvalidPayload(payload) ||
        isExplicitSessionInvalidPayload(payload)
    ) {
        return false
    }

    val root = payload as? JsonObject
    val normalizedStatus =
        root?.firstString("esito", "status", "result", "outcome")
            ?.trim()
            ?.lowercase()
    if (normalizedStatus in setOf("ok", "success", "1", "true", "200")) {
        return true
    }

    if (root != null && isLikelyConnectedDeviceObject(root)) {
        return true
    }

    val hasDeviceEntries =
        (extractObjects(payload) + extractObjectsDeep(payload))
            .distinctBy { item -> item.toString() }
            .any { item -> isLikelyConnectedDeviceObject(item) }
    if (hasDeviceEntries) {
        return true
    }

    return null
}

internal fun RemoteUniBackendServiceEngine.hasLegacySessionCredentials(user: BackendUser): Boolean {
    val token = user.token?.trim().orEmpty()
    val password = user.password?.trim().orEmpty()
    if (token.isBlank() || password.isBlank()) {
        return false
    }

    return listOf(
        user.username,
        user.email?.substringBefore("@"),
        user.matricola,
        user.matId,
        user.stuId,
        user.anaId,
    )
        .mapNotNull { value -> value?.trim() }
        .any { value -> value.isNotBlank() }
}

internal fun RemoteUniBackendServiceEngine.isLegacySyncSessionInvalidPayload(payload: JsonElement?): Boolean {
    val root = payload as? JsonObject
    val candidates = linkedSetOf<JsonObject>()
    if (root != null) {
        candidates += root
    }
    extractObjects(payload).forEach { item -> candidates += item }
    extractObjectsDeep(payload).forEach { item -> candidates += item }

    return candidates.any { item ->
        val code = item.firstInt("codice", "code", "status")
        if (code in setOf(-9, -2, 401, 403)) {
            return@any true
        }

        val status =
            item.firstString("esito", "status", "result", "outcome")
                ?.trim()
                ?.lowercase()
        if (status in
            setOf(
                "ko",
                "error",
                "errore",
                "invalid",
                "unauthorized",
                "forbidden",
                "-9",
                "-2",
                "0",
                "false",
            )
        ) {
            return@any true
        }

        val nestedError = item["error"] as? JsonObject
        val nestedCode = nestedError?.firstInt("codice", "code", "status")
        if (nestedCode in setOf(-9, -2, 401, 403)) {
            return@any true
        }

        val message =
            listOf(
                item.firstString(
                    "messaggio",
                    "message",
                    "detail",
                    "errore",
                    "error_description",
                ),
                item.firstString(
                    "error",
                    "errorcode",
                    "exception",
                ),
                nestedError?.firstString(
                    "messaggio",
                    "message",
                    "detail",
                    "errore",
                    "error_description",
                    "error",
                ),
            )
                .firstOrNull { value -> !value.isNullOrBlank() }

        containsSessionInvalidMarker(message)
    }
}

private fun RemoteUniBackendServiceEngine.containsSessionInvalidMarker(rawMessage: String?): Boolean {
    val message = rawMessage?.trim()?.lowercase() ?: return false
    if (message.isBlank()) {
        return false
    }
    return listOf(
        "sessione",
        "token",
        "scadut",
        "expired",
        "invalid",
        "non autorizz",
        "unauthorized",
        "access denied",
        "forbidden",
        "not authorized",
        "autentic",
    )
        .any { marker -> marker in message }
}

internal fun RemoteUniBackendServiceEngine.isLikelyConnectedDeviceObject(item: JsonObject): Boolean {
    return item.firstString(
        "token",
        "sessionToken",
        "session_token",
        "logoutToken",
        "model",
        "modello",
        "os_version",
        "osVersion",
        "app_version",
        "appVersion",
        "verApp",
        "versioneApp",
        "platform",
        "manufacturer",
        "matricola",
        "serialCode",
        "ultimo_accesso",
        "lastLogin",
        "last_login",
        "virtual",
    ) != null
}

private fun RemoteUniBackendServiceEngine.hasProfileIdentity(profile: JsonObject): Boolean {
    return profile.firstString(
        "matricola",
        "mat_id",
        "ana_id",
        "stu_id",
        "username",
        "nome"
    ) != null
}

internal fun RemoteUniBackendServiceEngine.extractObjects(payload: JsonElement?): List<JsonObject> {
    return when (payload) {
        is JsonArray -> payload.mapNotNull { it as? JsonObject }
        is JsonObject -> {
            val preferredKeys =
                listOf(
                    "items",
                    "data",
                    "result",
                    "results",
                    "list",
                    "elenco",
                    "output"
                )
            preferredKeys.forEach { key ->
                val array = payload[key] as? JsonArray
                if (array != null) {
                    return array.mapNotNull { it as? JsonObject }
                }
            }
            val firstNestedArray =
                payload.values.firstNotNullOfOrNull { it as? JsonArray }
            if (firstNestedArray != null) {
                firstNestedArray.mapNotNull { it as? JsonObject }
            } else {
                listOf(payload)
            }
        }

        else -> emptyList()
    }
}

internal fun RemoteUniBackendServiceEngine.toCareerExam(item: JsonObject): CareerExamData? {
    val esito = item.objectOrNull("esito")
    val description =
        item.firstString("adDes", "description")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adDes")
            ?: return null
    val cfu = extractActivityCfu(item)?.takeIf { it > 0 }
    val rating = esito?.firstInt("voto") ?: item.firstInt("rating")
    val lode = esito?.firstInt("lodeFlg") ?: item.firstInt("lode")
    val judgement = esito?.firstString("tipoGiudCod") ?: item.firstString("judgement")

    val grade =
        when {
            rating != null && lode == 1 -> "${rating}L"
            rating != null -> rating.toString()
            !judgement.isNullOrBlank() -> judgement
            else -> "-"
        }

    val date =
        normalizeDate(
            esito?.firstString("dataEsa")
                ?: item.firstString("formattedDate", "date"),
        )
            ?: "-"

    return CareerExamData(
        name = description,
        grade = grade,
        date = date,
        cfu = cfu,
        adsceId = item.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString(
                    "adsceId",
                    "ADSCE_ID",
                    "adId",
                    "AD_ID"
                ),
    )
}

internal fun RemoteUniBackendServiceEngine.selectCareerAveragesObject(payload: JsonElement?): JsonObject? {
    val candidates = extractObjectsDeep(payload)
    if (candidates.isEmpty()) {
        return null
    }
    return candidates
        .map { candidate -> candidate to scoreCareerAveragesObject(candidate) }
        .sortedByDescending { it.second }
        .firstOrNull { it.second > 0 }
        ?.first
        ?: candidates.firstOrNull()
}

private fun RemoteUniBackendServiceEngine.scoreCareerAveragesObject(item: JsonObject): Int {
    var score = 0
    if (item.firstString(
            "mediaPonderata",
            "media_ponderata",
            "mediaAritmetica",
            "media_aritmetica",
            "averageWeighted",
            "averageArithmetic",
            "average",
            "votoMedio",
            "media",
        ) != null
    ) {
        score += 8
    }
    if (item.firstString(
            "annoCorso",
            "anno_corso",
            "year",
            "currentYear",
            "anno",
        ) != null
    ) {
        score += 4
    }
    if (item.firstString(
            "statoCarriera",
            "stato_carriera",
            "stato",
            "careerStatus",
        ) != null
    ) {
        score += 3
    }
    if (item.firstString(
            "cfuAcquisiti",
            "cfu_acquisiti",
            "cfu",
            "totCfu",
            "tot_cfu",
            "crediti",
        ) != null
    ) {
        score += 2
    }
    if (item.firstString(
            "baseVotoLaurea",
            "base_voto_laurea",
            "baseLaurea",
            "votoLaurea",
            "voto_laurea",
        ) != null
    ) {
        score += 4
    }
    if (item.firstString("adDes", "description", "insegnamento") != null) {
        score -= 2
    }
    if (item.objectOrNull("chiaveADContestualizzata") != null) {
        score -= 2
    }
    return score
}

internal fun RemoteUniBackendServiceEngine.resolveCareerDegreeBase(averageObject: JsonObject?): String? {
    val source = averageObject ?: return null
    val rawBase =
        source.firstString(
            "baseVotoLaurea",
            "base_voto_laurea",
            "baseLaurea",
            "votoLaurea",
            "voto_laurea",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "-" }
    val maxBase =
        source.firstInt(
            "baseVotoLaureaMax",
            "base_voto_laurea_max",
            "maxVotoLaurea",
            "max_voto_laurea",
            "votoLaureaMax",
            "voto_laurea_max",
            "scalaVotoLaurea",
            "scala_voto_laurea",
        )
            ?.takeIf { it > 0 }

    if (rawBase == null) {
        return null
    }
    if (rawBase.contains("/")) {
        return rawBase
    }
    val numericToken =
        Regex("""\d+(?:[.,]\d+)?""").find(rawBase)?.value?.replace(",", ".")
    if (numericToken != null && maxBase != null) {
        return "$numericToken/$maxBase"
    }
    return rawBase
}

internal fun RemoteUniBackendServiceEngine.extractCareerYearFromLines(lines: List<JsonObject>): String? {
    val maxYear =
        lines.mapNotNull { line ->
            line.firstInt(
                "annoCorso",
                "anno_corso",
                "year",
                "currentYear",
                "anno",
            )
                ?: line.objectOrNull("chiaveADContestualizzata")
                    ?.firstInt(
                        "annoCorso",
                        "anno_corso",
                        "year",
                        "currentYear",
                        "anno",
                    )
        }
            .filter { it in 1..10 }
            .maxOrNull()
    return maxYear?.toString()
}

internal fun RemoteUniBackendServiceEngine.computeCareerAverageFromLines(lines: List<JsonObject>): Double? {
    val graded =
        lines.mapNotNull { line ->
            val outcome = line.objectOrNull("esito")
            val grade =
                line.firstInt("rating", "voto", "VOTO")
                    ?: outcome?.firstInt("voto", "rating", "VOTO")
            val normalizedGrade = grade?.takeIf { it in 18..30 }
            if (normalizedGrade == null) {
                return@mapNotNull null
            }
            val cfu = extractActivityCfu(line)?.takeIf { it > 0 } ?: 1
            normalizedGrade.toDouble() to cfu
        }
    if (graded.isEmpty()) {
        return null
    }
    val weightedSum = graded.sumOf { (grade, cfu) -> grade * cfu.toDouble() }
    val cfuSum = graded.sumOf { (_, cfu) -> cfu }
    return if (cfuSum > 0) weightedSum / cfuSum else null
}

internal fun RemoteUniBackendServiceEngine.extractErrorMessage(payload: JsonElement?): String? {
    return when (payload) {
        is JsonObject ->
            payload.firstString(
                "message",
                "messaggio",
                "error",
                "errore",
                "detail",
                "description",
            )

        is JsonPrimitive -> payload.contentOrNull()?.takeIf { it.isNotBlank() }
        else -> null
    }
}

internal fun RemoteUniBackendServiceEngine.toExamRound(
    item: JsonObject,
    forcedOpen: Boolean? = null,
    booked: Boolean = false,
    fallbackCdsId: String? = null,
): ExamRoundData? {
    val name =
        item.firstString(
            "adDes",
            "description",
            "DESCRIZIONE",
            "des",
            "adDescr",
            "insegnamentoDes",
            "teaching",
            "INSEGNAMENTO",
        )
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adDes", "des")
    if (name.isNullOrBlank()) {
        return null
    }

    val date =
        item.firstString(
            "dataInizioApp",
            "data_inizio_app",
            "date",
            "dataApp",
            "data",
            "startingDate",
            "DATA_INIZIO_APP",
            "DATA",
        )
    val time = item.firstString("oraEsa", "ora_esa", "examTime", "ora", "hour", "ORA")
    val statusValue =
        item.objectOrNull("statoAdsce")?.firstString("value", "description")
            ?: item.firstString(
                "status",
                "stato",
                "statoDes",
                "desStatus",
                "DES_STATO"
            )
    val registrationStartingDate =
        normalizeDate(
            item.firstString(
                "DATA_INIZIO_ISCR",
                "registrationStartingDate",
                "dataInizioPrenotazioni",
                "dataInizioIscr",
                "bookingStartDate",
            ),
        )
    val registrationEndingDate =
        normalizeDate(
            item.firstString(
                "DATA_FINE_ISCR",
                "registrationEndingDate",
                "dataFinePrenotazioni",
                "dataFineIscr",
                "bookingEndDate",
            ),
        )
    val typeCode =
        normalizeExamRoundTypeCode(
            item.firstString(
                "typeCode",
                "TYPE_CODE",
                "type",
                "TIPO_APPELLO",
                "TIPO_ESAME",
                "tipoAppello",
                "tipoAppelloDes",
                "examType",
                "examTypeDes",
                "typeDescription",
                "registrationTypeDes",
            )
        )
    val teacher =
        item.objectOrNull("docente")
            ?: item.objectOrNull("teacher")
            ?: item.objectOrNull("presidente")
    val presidentName =
        teacher?.firstString("nome", "name", "firstName")
            ?: item.firstString(
                "presidenteNome",
                "presidentName",
                "nomePresidente",
                "PRESIDENTE_NOME",
            )
    val presidentSurname =
        teacher?.firstString("cognome", "surname", "lastName")
            ?: item.firstString(
                "presidenteCognome",
                "presidentSurname",
                "cognomePresidente",
                "PRESIDENTE_COGNOME",
            )
    val totalRegistrations =
        item.firstInt(
            "totalRegistrations",
            "registrazioni",
            "numRegistrazioni",
            "numeroRegistrazioni",
            "prenotati",
            "numeroPrenotati",
            "booked",
            "bookingsCount",
            "reservations",
            "PRENOTAZIONI",
            "numIscritti",
        )
    val notes =
        item.firstString(
            "notes",
            "note",
            "NOTES",
            "NOTE",
            "nota",
            "messaggio",
            "message",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    val normalizedStatus = statusValue?.trim()?.lowercase()
    val statusSuggestsClosed =
        normalizedStatus?.contains("chius") == true ||
            normalizedStatus?.contains("scad") == true ||
            normalizedStatus?.contains("futur") == true ||
            normalizedStatus?.contains("aprir") == true
    val inferredOpen =
        if (registrationStartingDate != null || registrationEndingDate != null) {
            resolveExamRoundBookingState(
                registrationStartingDate = registrationStartingDate,
                registrationEndingDate = registrationEndingDate,
                fallbackOpen = !statusSuggestsClosed,
            ) == ExamRoundBookingState.BOOKABLE
        } else {
            !statusSuggestsClosed
        }
    val open = forcedOpen ?: inferredOpen
    val adId =
        item.firstString(
            "adId",
            "AD_ID",
            "ad_id",
            "adsceId",
            "ADSCE_ID",
            "adsce_id"
        )
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adId", "AD_ID", "ad_id")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adsceId", "ADSCE_ID", "adsce_id")
    val appId =
        item.firstString(
            "appId",
            "APP_ID",
            "app_id",
            "idAppello",
            "ID_APPELLO",
            "id_appello",
            "idApp",
            "appelloId",
            "id",
            "ID",
        )
    val cdsId = item.firstString("cdsId", "CDS_ID", "cds_id") ?: fallbackCdsId
    val adsceId =
        item.firstString("adsceId", "ADSCE_ID", "adsce_id")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adsceId", "ADSCE_ID", "adsce_id")

    return ExamRoundData(
        courseName = name,
        dateTime = mergeDateAndTime(date, time),
        room =
            item.firstString(
                "aula",
                "aulaDes",
                "room",
                "sede",
                "aulaCod",
                "AULA"
            )
                ?: "Aula da definire",
        availableSlots =
            item.firstInt(
                "postiDisponibili",
                "availableSlots",
                "numPosti",
                "postiLiberi",
                "postiPrenotabili",
                "reservations",
                "PRENOTAZIONI",
            )
                ?: item.firstInt("numIscritti") ?: 0,
        open = open,
        booked = booked,
        adId = adId,
        appId = appId,
        cdsId = cdsId,
        adsceId = adsceId,
        presidentName = presidentName,
        presidentSurname = presidentSurname,
        registrationStartingDate = registrationStartingDate,
        registrationEndingDate = registrationEndingDate,
        typeCode = typeCode,
        notes = notes,
        totalRegistrations = totalRegistrations,
    )
}

internal fun RemoteUniBackendServiceEngine.extractAcquiredCfu(lines: List<JsonObject>): Int? {
    val sum = sumLegacyAcquiredCfu(lines)
    return sum
}

private fun RemoteUniBackendServiceEngine.sumLegacyAcquiredCfu(items: List<JsonObject>): Int? {
    val sum =
        items.sumOf { item ->
            if (!isPassedActivity(item)) {
                return@sumOf 0
            }
            extractActivityCfu(item)?.takeIf { it > 0 } ?: 0
        }
    return sum.takeIf { it > 0 }
}

private fun RemoteUniBackendServiceEngine.isPassedActivity(item: JsonObject): Boolean {
    val outcome = item.objectOrNull("esito")
    val rating = item.firstInt("rating", "voto") ?: outcome?.firstInt("voto", "rating")
    val state =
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
            ?: outcome?.firstString(
                "state",
                "stato",
                "status",
                "desStatus",
                "desStato",
                "STATO",
                "DES_STATO",
            )
    val evaluation =
        item.firstString("evaluation", "modValCod", "modValDes", "MOD_VAL_COD")
            ?: outcome?.firstString("modValCod", "modValDes", "MOD_VAL_COD")
            ?: outcome?.objectOrNull("modValCod")
                ?.firstString("value", "description", "label")
    val normalizedState = state?.trim()?.uppercase()
    val normalizedEvaluation = evaluation?.trim()?.uppercase()
    if (rating != null && rating in 18..30) {
        return normalizedEvaluation == null || normalizedEvaluation == "V" || normalizedState == "S"
    }
    val judgement =
        item.firstString("judgement", "tipoGiudCod", "tipoGiudizio", "giudizio")
            ?: outcome?.firstString("tipoGiudCod", "tipoGiudizio", "giudizio")
    if (isPositiveJudgement(judgement)) {
        return normalizedEvaluation == null ||
                normalizedEvaluation == "G" ||
                normalizedState == "S" ||
                isPositiveOutcomeState(state)
    }
    return isPositiveOutcomeState(state)
}

private fun isPositiveJudgement(raw: String?): Boolean {
    val normalized = raw?.trim()?.lowercase() ?: return false
    if (normalized.isBlank()) {
        return false
    }
    if (normalized in setOf("sup", "ido", "s", "i")) {
        return true
    }
    if (
        listOf(
            "non super",
            "non idone",
            "insuff",
            "respint",
            "bocci",
            "ritirat",
            "assent",
            "negat",
            "fail",
        ).any { marker -> normalized.contains(marker) }
    ) {
        return false
    }
    return normalized.contains("superat") ||
            normalized.contains("idone") ||
            normalized.contains("posit")
}

private fun isPositiveOutcomeState(raw: String?): Boolean {
    val normalized = raw?.trim()?.lowercase() ?: return false
    if (normalized.isBlank()) {
        return false
    }
    if (normalized == "s" || normalized == "p") {
        return true
    }
    if (
        listOf(
            "non super",
            "da sosten",
            "insuff",
            "respint",
            "bocci",
            "annull",
            "ritirat",
            "assent",
            "negat",
            "fail",
        ).any { marker -> normalized.contains(marker) }
    ) {
        return false
    }
    return normalized.contains("super") ||
            normalized.contains("posit") ||
            normalized.contains("idone")
}

private fun RemoteUniBackendServiceEngine.extractActivityCfu(item: JsonObject): Int? {
    return item.firstInt(
        "peso",
        "pesoAd",
        "pesoAD",
        "cfu",
        "numCrediti",
        "num_crediti",
        "crediti",
        "creditiFormativi",
    )
        ?: item.objectOrNull("chiaveADContestualizzata")
            ?.firstInt(
                "peso",
                "pesoAd",
                "pesoAD",
                "cfu",
                "numCrediti",
                "num_crediti",
                "crediti",
                "creditiFormativi",
            )
}

internal fun RemoteUniBackendServiceEngine.parseLikelyCfu(raw: String?, cfuTarget: Int?): Int? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val normalized = value.replace(",", ".")
    val numeric =
        Regex("""\d+(\.\d+)?""").find(normalized)?.value?.toDoubleOrNull()
            ?: return null
    if (numeric <= 0.0) {
        return null
    }
    val rounded = numeric.toInt()
    val hasFraction = abs(numeric - rounded.toDouble()) > 0.001
    if (hasFraction) {
        return null
    }
    if (cfuTarget != null && rounded > cfuTarget * 2) {
        return null
    }
    return rounded
}

private fun RemoteUniBackendServiceEngine.expandEndpoint(
    endpointTemplate: String,
    pathParams: Map<String, String>
): String {
    var endpoint = endpointTemplate
    pathParams.forEach { (key, value) -> endpoint = endpoint.replace("{$key}", value) }
    return endpoint
}

internal fun RemoteUniBackendServiceEngine.buildDisplayName(
    profile: JsonObject,
    fallback: String
): String {
    val name = profile.firstString("nome", "name").orEmpty()
    val surname = profile.firstString("cognome", "surname").orEmpty()
    val fullName =
        listOf(name, surname).filter { it.isNotBlank() }.joinToString(" ").trim()

    return if (fullName.isBlank()) {
        fallback.substringBefore("@")
    } else {
        fullName
    }
}

internal fun RemoteUniBackendServiceEngine.normalizeDate(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 10 && value[4] == '-' && value[7] == '-') {
        return "${value.substring(8, 10)}/${value.substring(5, 7)}/${value.substring(0, 4)}"
    }
    if (value.length >= 10 && value[2] == '/' && value[5] == '/') {
        return value.substring(0, 10)
    }
    return value.take(16)
}

private fun RemoteUniBackendServiceEngine.mergeDateAndTime(date: String?, time: String?): String {
    val normalizedDate = normalizeDate(date) ?: "-"
    val cleanTime =
        time?.takeIf { it.isNotBlank() }?.let {
            if (it.length >= 5) it.takeLast(8).take(5) else it
        }
    return if (cleanTime.isNullOrBlank()) normalizedDate
    else "$normalizedDate $cleanTime"
}

private fun RemoteUniBackendServiceEngine.normalizeClockValue(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value.length >= 5 && value[2] == ':') {
        return value.take(5)
    }
    val timeToken =
        Regex("""\d{1,2}:\d{2}""").find(value)?.value ?: return value.take(5)
    return timeToken.padStart(5, '0')
}

internal fun RemoteUniBackendServiceEngine.normalizeDeviceField(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (value == "-" || value.equals("unknown", ignoreCase = true)) {
        return null
    }
    return if (value.equals("null", ignoreCase = true)) null else value
}

internal fun RemoteUniBackendServiceEngine.todayIsoDate(): String {
    return kotlin.time.Clock.System.now()
        .toLocalDateTime(TimeZone.currentSystemDefault())
        .date
        .toString()
}

internal suspend fun RemoteUniBackendServiceEngine.updateDeviceInfoIfNeeded(user: BackendUser) {
    val token =
        user.token?.trim()?.takeIf { it.isNotBlank() }
            ?: run {
                AppLog.w(PUSH_BACKEND_LOG_TAG, "device info sync skipped (missing session token)")
                return
            }
    val now = currentEpochMillis()
    val elapsedSinceLastAttempt = now - lastDeviceInfoSyncAttemptEpochMillis
    if (lastDeviceInfoSyncToken == token && elapsedSinceLastAttempt in 0 until DEVICE_INFO_SYNC_DEBOUNCE_MILLIS) {
        AppLog.d(
            PUSH_BACKEND_LOG_TAG,
            "device info sync skipped (debounced)",
            mapOf("elapsedMillis" to elapsedSinceLastAttempt),
        )
        return
    }
    lastDeviceInfoSyncToken = token
    lastDeviceInfoSyncAttemptEpochMillis = now
    cachePushSessionToken(token)
    val appVersion =
        currentAppVersionName()?.trim()?.takeIf { it.isNotBlank() } ?: "app"
    val deviceUid =
        currentDeviceAuthorizationUid()?.trim()?.takeIf { it.isNotBlank() }
            ?: "uniapp-device"
    val model =
        currentDeviceModelName()?.trim()?.takeIf { it.isNotBlank() }
            ?: "UniApp Device"
    val osLabel =
        currentOsVersionLabel()?.trim()?.takeIf { it.isNotBlank() } ?: "Android"
    val platform =
        if (osLabel.startsWith("ios", ignoreCase = true)) "ios" else "android"
    val notificationsToken =
        currentPushNotificationsToken()?.trim()?.takeIf { it.isNotBlank() } ?: "virtual"
    AppLog.d(
        PUSH_BACKEND_LOG_TAG,
        "updating device info",
        mapOf(
            "platform" to platform,
            "appVersion" to appVersion,
            "notificationsToken" to AppLog.mask(notificationsToken),
        ),
    )

    val payload = buildJsonObject {
        put("token", token)
        put("uuid", deviceUid)
        put("platform", platform)
        put("osVersion", osLabel)
        put("model", model)
        put("appVersion", appVersion)
        put("cordovaVersion", appVersion)
        put("tokenNotifiche", notificationsToken)
    }

    val response = postJson(ApiConfig.updateDeviceInfoEndpoint, payload)
    if (response.statusCode !in 200..299) {
        AppLog.w(
            PUSH_BACKEND_LOG_TAG,
            "device info sync failed",
            mapOf("statusCode" to response.statusCode),
        )
        return
    }
    AppLog.i(
        PUSH_BACKEND_LOG_TAG,
        "device info sync completed",
        mapOf("statusCode" to response.statusCode),
    )
    if (notificationsToken != "virtual") {
        val tokenSynced =
            runCatching {
                updateNotificationsTokenIfNeeded(
                    sessionToken = token,
                    notificationsToken = notificationsToken,
                )
            }
                .onFailure { error ->
                    AppLog.e(
                        PUSH_BACKEND_LOG_TAG,
                        "notification token sync failed",
                        mapOf(
                            "sessionToken" to AppLog.mask(token),
                            "notificationsToken" to AppLog.mask(notificationsToken),
                        ),
                        error,
                    )
                }
                .getOrDefault(false)
        if (!tokenSynced) {
            AppLog.w(
                PUSH_BACKEND_LOG_TAG,
                "notification token sync not acknowledged",
                mapOf(
                    "sessionToken" to AppLog.mask(token),
                    "notificationsToken" to AppLog.mask(notificationsToken),
                ),
            )
        }
    } else {
        AppLog.d(PUSH_BACKEND_LOG_TAG, "notification token sync skipped (virtual token)")
    }
}

private suspend fun RemoteUniBackendServiceEngine.updateNotificationsTokenIfNeeded(
    sessionToken: String,
    notificationsToken: String,
): Boolean {
    val cleanedSessionToken =
        sessionToken.trim().takeIf { it.isNotBlank() }
            ?: run {
                AppLog.w(PUSH_BACKEND_LOG_TAG, "notification token sync skipped (blank session token)")
                return false
            }
    val cleanedToken =
        notificationsToken.trim().takeIf { it.isNotBlank() }
            ?: run {
                AppLog.w(PUSH_BACKEND_LOG_TAG, "notification token sync skipped (blank token)")
                return false
            }
    val successfulEndpoints = mutableSetOf<String>()
    val attempts =
        buildPushNotificationTokenSyncAttempts(
            sessionToken = cleanedSessionToken,
            notificationsToken = cleanedToken,
        )
    attempts.forEachIndexed { index, attempt ->
        if (attempt.endpoint in successfulEndpoints) return@forEachIndexed
        AppLog.d(
            PUSH_BACKEND_LOG_TAG,
            "notification token sync attempt",
            mapOf(
                "attempt" to (index + 1),
                "endpoint" to attempt.endpoint,
                "endpointLabel" to attempt.endpointLabel,
                "field" to attempt.payloadLabel,
                "notificationsToken" to AppLog.mask(cleanedToken),
            ),
        )
        val response =
            runCatching { postJson(attempt.endpoint, attempt.payload) }
                .onFailure { error ->
                    AppLog.e(
                        PUSH_BACKEND_LOG_TAG,
                        "notification token sync request failed",
                        mapOf(
                            "attempt" to (index + 1),
                            "endpoint" to attempt.endpoint,
                            "endpointLabel" to attempt.endpointLabel,
                            "field" to attempt.payloadLabel,
                        ),
                        error,
                    )
                }
                .getOrNull()
                ?: return@forEachIndexed
        if (response.statusCode in 200..299) {
            successfulEndpoints += attempt.endpoint
            AppLog.i(
                PUSH_BACKEND_LOG_TAG,
                "notification token sync succeeded",
                mapOf(
                    "attempt" to (index + 1),
                    "endpoint" to attempt.endpoint,
                    "endpointLabel" to attempt.endpointLabel,
                    "field" to attempt.payloadLabel,
                    "statusCode" to response.statusCode,
                ),
            )
            return@forEachIndexed
        }
        AppLog.w(
            PUSH_BACKEND_LOG_TAG,
            "notification token sync rejected",
            mapOf(
                "attempt" to (index + 1),
                "endpoint" to attempt.endpoint,
                "endpointLabel" to attempt.endpointLabel,
                "field" to attempt.payloadLabel,
                "statusCode" to response.statusCode,
            ),
        )
    }
    if (successfulEndpoints.isEmpty()) {
        AppLog.w(PUSH_BACKEND_LOG_TAG, "notification token sync exhausted candidates")
        return false
    }
    val expectedEndpoints = attempts.map { it.endpoint }.distinct().size
    if (successfulEndpoints.size < expectedEndpoints) {
        AppLog.w(
            PUSH_BACKEND_LOG_TAG,
            "notification token sync partially acknowledged",
            mapOf(
                "successfulEndpoints" to successfulEndpoints.size,
                "expectedEndpoints" to expectedEndpoints,
            ),
        )
    }
    return true
}

internal suspend fun RemoteUniBackendServiceEngine.performDeviceDisconnect(
    user: BackendUser,
    targetToken: String
) {
    val localToken =
        user.token?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(localized(Res.string.backend_token_session_not_available))
    val payload = buildJsonObject {
        // Legacy endpoint commonly consumes `token` as target session token.
        put("token", targetToken)
        put("logoutToken", targetToken)
        put("tokenLogout", targetToken)
        put("targetToken", targetToken)
        put("localToken", localToken)
        put("sessionToken", localToken)
        user.password?.takeIf { it.isNotBlank() }?.let {
            put("pass", it)
            put("password", it)
        }
    }

    val response = postJson(ApiConfig.logoutInfoEndpoint, payload)
    val root = response.payload as? JsonObject
    val status = root?.firstString("esito", "status", "result")?.trim()?.lowercase()
    val success =
        status == null || status == "ok" || status == "success" || status == "1"

    if (response.statusCode !in 200..299 || !success) {
        val message =
            root?.firstString(
                "messaggio",
                "message",
                "errore",
                "error",
                "detail"
            )
                ?: "Disconnessione dispositivo non riuscita."
        throw IllegalStateException(message)
    }
}

internal fun RemoteUniBackendServiceEngine.sha256Hex(input: String): String {
    return sha256(input.encodeToByteArray()).joinToString(separator = "") { byte ->
        byte.toUByte().toString(16).padStart(2, '0')
    }
}

internal fun RemoteUniBackendServiceEngine.compareSemanticVersion(
    left: String,
    right: String
): Int {
    val leftParts = semanticVersionParts(left)
    val rightParts = semanticVersionParts(right)
    val maxSize = kotlin.math.max(leftParts.size, rightParts.size)
    for (index in 0 until maxSize) {
        val leftValue = leftParts.getOrElse(index) { 0 }
        val rightValue = rightParts.getOrElse(index) { 0 }
        if (leftValue != rightValue) {
            return if (leftValue < rightValue) -1 else 1
        }
    }
    return 0
}

private fun RemoteUniBackendServiceEngine.semanticVersionParts(raw: String): List<Int> {
    val normalized = raw.trim().removePrefix("v").removePrefix("V")
    return normalized.split(Regex("[^0-9]+")).filter { it.isNotBlank() }.map { part ->
        part.toIntOrNull() ?: 0
    }
}

internal fun RemoteUniBackendServiceEngine.isInstalledVersionBelowMinimum(
    installedVersion: String?,
    minSupportedVersion: String?,
): Boolean {
    val installed = versionTopThreeDigitsAsFloat(installedVersion) ?: return false
    val minimum = versionTopThreeDigitsAsFloat(minSupportedVersion) ?: return false
    return minimum > installed
}

private fun RemoteUniBackendServiceEngine.versionTopThreeDigitsAsFloat(raw: String?): Float? {
    val digits =
        raw?.trim()
            ?.filter { it.isDigit() }
            ?.take(3)
            ?.padEnd(3, '0')
            ?.takeIf { it.isNotBlank() }
            ?: return null
    return digits.toFloatOrNull()
}

internal fun RemoteUniBackendServiceEngine.normalizeUpdateTrack(raw: String?): String {
    return if (raw?.trim()?.lowercase() == APP_TRACK_DEBUG) APP_TRACK_DEBUG
    else APP_TRACK_RELEASE
}

internal fun RemoteUniBackendServiceEngine.resolveScopedUpdatePayload(
    root: JsonObject,
    channel: String,
    track: String,
): JsonObject {
    val channelsNode = root.objectOrNull("channels") ?: root.objectOrNull("channel")
    if (channelsNode == null) {
        return root
    }

    val channelNode =
        channelsNode.objectOrNull(channel)
            ?: channelsNode.objectOrNull(APP_CHANNEL_STABLE) ?: return root

    val trackNode =
        channelNode.objectOrNull(track)
            ?: channelNode.objectOrNull(APP_TRACK_RELEASE) ?: channelNode

    return trackNode
}

private fun RemoteUniBackendServiceEngine.sha256(input: ByteArray): ByteArray {
    val k =
        intArrayOf(
            0x428a2f98,
            0x71374491,
            0xb5c0fbcf.toInt(),
            0xe9b5dba5.toInt(),
            0x3956c25b,
            0x59f111f1,
            0x923f82a4.toInt(),
            0xab1c5ed5.toInt(),
            0xd807aa98.toInt(),
            0x12835b01,
            0x243185be,
            0x550c7dc3,
            0x72be5d74,
            0x80deb1fe.toInt(),
            0x9bdc06a7.toInt(),
            0xc19bf174.toInt(),
            0xe49b69c1.toInt(),
            0xefbe4786.toInt(),
            0x0fc19dc6,
            0x240ca1cc,
            0x2de92c6f,
            0x4a7484aa,
            0x5cb0a9dc,
            0x76f988da,
            0x983e5152.toInt(),
            0xa831c66d.toInt(),
            0xb00327c8.toInt(),
            0xbf597fc7.toInt(),
            0xc6e00bf3.toInt(),
            0xd5a79147.toInt(),
            0x06ca6351,
            0x14292967,
            0x27b70a85,
            0x2e1b2138,
            0x4d2c6dfc,
            0x53380d13,
            0x650a7354,
            0x766a0abb,
            0x81c2c92e.toInt(),
            0x92722c85.toInt(),
            0xa2bfe8a1.toInt(),
            0xa81a664b.toInt(),
            0xc24b8b70.toInt(),
            0xc76c51a3.toInt(),
            0xd192e819.toInt(),
            0xd6990624.toInt(),
            0xf40e3585.toInt(),
            0x106aa070,
            0x19a4c116,
            0x1e376c08,
            0x2748774c,
            0x34b0bcb5,
            0x391c0cb3,
            0x4ed8aa4a,
            0x5b9cca4f,
            0x682e6ff3,
            0x748f82ee,
            0x78a5636f,
            0x84c87814.toInt(),
            0x8cc70208.toInt(),
            0x90befffa.toInt(),
            0xa4506ceb.toInt(),
            0xbef9a3f7.toInt(),
            0xc67178f2.toInt(),
        )

    val hash =
        intArrayOf(
            0x6a09e667,
            0xbb67ae85.toInt(),
            0x3c6ef372,
            0xa54ff53a.toInt(),
            0x510e527f,
            0x9b05688c.toInt(),
            0x1f83d9ab,
            0x5be0cd19,
        )

    val messageLengthBits = input.size.toLong() * 8L
    val paddedLength = ((input.size + 9 + 63) / 64) * 64
    val padded = ByteArray(paddedLength)
    input.copyInto(padded)
    padded[input.size] = 0x80.toByte()
    for (i in 0 until 8) {
        padded[paddedLength - 1 - i] =
            ((messageLengthBits ushr (i * 8)) and 0xFF).toByte()
    }

    val words = IntArray(64)
    var offset = 0
    while (offset < padded.size) {
        for (i in 0 until 16) {
            val j = offset + i * 4
            words[i] =
                ((padded[j].toInt() and 0xFF) shl 24) or
                        ((padded[j + 1].toInt() and 0xFF) shl 16) or
                        ((padded[j + 2].toInt() and 0xFF) shl 8) or
                        (padded[j + 3].toInt() and 0xFF)
        }
        for (i in 16 until 64) {
            val s0 =
                words[i - 15].rotateRight(7) xor
                        words[i - 15].rotateRight(18) xor
                        (words[i - 15] ushr 3)
            val s1 =
                words[i - 2].rotateRight(17) xor
                        words[i - 2].rotateRight(19) xor
                        (words[i - 2] ushr 10)
            words[i] = words[i - 16] + s0 + words[i - 7] + s1
        }

        var a = hash[0]
        var b = hash[1]
        var c = hash[2]
        var d = hash[3]
        var e = hash[4]
        var f = hash[5]
        var g = hash[6]
        var h = hash[7]

        for (i in 0 until 64) {
            val s1 =
                e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
            val ch = (e and f) xor (e.inv() and g)
            val temp1 = h + s1 + ch + k[i] + words[i]
            val s0 =
                a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
            val maj = (a and b) xor (a and c) xor (b and c)
            val temp2 = s0 + maj

            h = g
            g = f
            f = e
            e = d + temp1
            d = c
            c = b
            b = a
            a = temp1 + temp2
        }

        hash[0] += a
        hash[1] += b
        hash[2] += c
        hash[3] += d
        hash[4] += e
        hash[5] += f
        hash[6] += g
        hash[7] += h
        offset += 64
    }

    val result = ByteArray(32)
    for (i in hash.indices) {
        val value = hash[i]
        val index = i * 4
        result[index] = (value ushr 24).toByte()
        result[index + 1] = (value ushr 16).toByte()
        result[index + 2] = (value ushr 8).toByte()
        result[index + 3] = value.toByte()
    }
    return result
}

internal fun RemoteUniBackendServiceEngine.normalizeMoney(raw: String?): String? {
    val cents = parseMoneyToCents(raw) ?: return null
    return formatMoneyFromCents(cents)
}

internal fun RemoteUniBackendServiceEngine.parseMoneyToCents(raw: String?): Long? {
    val original = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val cleaned =
        original.replace("EUR", "", ignoreCase = true)
            .replace("\u20AC", "")
            .replace(" ", "")
    if (cleaned.isBlank()) {
        return null
    }

    val normalized =
        when {
            cleaned.contains('.') && cleaned.contains(',') -> {
                cleaned.replace(".", "").replace(",", ".")
            }

            cleaned.contains(',') -> cleaned.replace(",", ".")
            else -> cleaned
        }

    val value = normalized.toDoubleOrNull() ?: return null
    return (value * 100).toLong()
}

internal fun RemoteUniBackendServiceEngine.formatMoneyFromCents(cents: Long): String {
    val absolute = abs(cents)
    val units = absolute / 100
    val decimals = (absolute % 100).toString().padStart(2, '0')
    val sign = if (cents < 0) "-" else ""
    return "EUR $sign$units.$decimals"
}

private fun localized(resource: StringResource, vararg args: Any): String {
    return getString(resource, *args)
}

private const val CINECA_REQUEST_MAX_ATTEMPTS = 2
private const val CINECA_REQUEST_RETRY_DELAY_MILLIS = 350L
private const val PUSH_BACKEND_LOG_TAG = "PushBackendSync"
private const val DEVICE_INFO_SYNC_DEBOUNCE_MILLIS = 1_500L
private var lastDeviceInfoSyncAttemptEpochMillis: Long = 0L
private var lastDeviceInfoSyncToken: String? = null
