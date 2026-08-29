package com.anto426.unisdk.backend.remote.moodle

import com.anto426.unisdk.backend.remote.migration.LegacyFeatureItem
import com.anto426.unisdk.backend.remote.auth.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.*
import com.anto426.unisdk.backend.logging.AppLog
import com.anto426.unisdk.backend.model.BackendUser
import com.anto426.unisdk.backend.model.CareerExamData
import com.anto426.unisdk.backend.model.ExamRoundBookingState
import com.anto426.unisdk.backend.model.ExamRoundData
import com.anto426.unisdk.backend.model.LoginCareerOption
import com.anto426.unisdk.backend.model.MoodleCourse
import com.anto426.unisdk.backend.model.MoodleEvent
import com.anto426.unisdk.backend.model.MoodleOverview
import com.anto426.unisdk.backend.model.MoodleResource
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

internal suspend fun RemoteUniBackendServiceEngine.loadMoodleOverviewByCategory(
    user: BackendUser,
): MoodleOverview {
    val (source, payload) = loadMoodlePayload(user)
    return parseMoodleOverview(source, payload)
}

internal fun RemoteUniBackendServiceEngine.parseMoodleOverview(
    source: String,
    payload: JsonElement?,
): MoodleOverview {
    val root = payload as? JsonObject
        ?: return MoodleOverview(source, emptyList(), emptyList(), emptyList())
    val courses =
        extractMoodleCourseObjects(
            root["coursesPayload"],
            root["recentCoursesPayload"],
            root["enrolledCoursesPayload"],
        ).mapNotNull { course ->
            val fullName = extractMoodleCourseTitle(course) ?: return@mapNotNull null
            MoodleCourse(
                id = course.firstString("id", "courseid", "courseId"),
                fullName = fullName,
                shortName = course.firstString("shortname"),
                category = course.firstString("coursecategory", "categoryname", "category"),
                progressPercentage = course.firstInt("progress"),
                endEpochSeconds = course.firstInt("enddate")?.toLong()?.takeIf { it > 0L },
                url = course.firstString("viewurl", "courseurl", "url", "link"),
            )
        }.distinctBy { it.id ?: listOf(it.fullName, it.shortName).joinToString("|") }
    val events =
        extractMoodleEventObjects(root["calendarPayload"]).mapNotNull { event ->
            val title = event.firstString("name", "title", "eventname")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            MoodleEvent(
                id = event.firstString("id", "eventid", "eventId"),
                title = title,
                description =
                    normalizeMoodleHtmlText(
                        event.firstString("description", "formatteddescription", "summary", "content"),
                    ),
                startEpochSeconds =
                    event.firstInt("timestart", "timesortfrom", "timesort", "time")?.toLong(),
                courseName = extractMoodleEventCourseLabel(event),
                url = extractMoodleEventUrl(event),
            )
        }.distinctBy { it.id ?: listOf(it.title, it.startEpochSeconds).joinToString("|") }
    val directResources = extractTypedMoodleResources(root["courseContentsPayload"])
    val resources =
        if (directResources.isNotEmpty()) {
            directResources
        } else {
            extractMoodleStateResourceItems(root["courseStatePayload"]).map { item ->
                MoodleResource(
                    id = null,
                    name = item.title,
                    courseName = null,
                    courseShortName = null,
                    sectionName = null,
                    type = null,
                    description = item.detail,
                    url = null,
                )
            }
        }
    return MoodleOverview(source, courses, events, resources)
}

private fun RemoteUniBackendServiceEngine.extractTypedMoodleResources(
    payload: JsonElement?,
): List<MoodleResource> {
    val courseEntries =
        when (payload) {
            is JsonArray -> payload.mapNotNull { it as? JsonObject }
            is JsonObject -> extractObjects(payload)
            else -> emptyList()
        }
    return courseEntries.flatMap { course ->
        val courseName = course.firstString("coursetitle", "courseTitle", "fullname", "fullnamedisplay")
        val courseShortName = course.firstString("courseshortname", "courseShortname", "shortname")
        val sections =
            when (val value = course["contents"] ?: course["sections"]) {
                is JsonArray -> value.mapNotNull { it as? JsonObject }
                is JsonObject -> extractObjects(value)
                else -> emptyList()
            }
        sections.flatMap { section ->
            val sectionName = normalizeMoodleHtmlText(section.firstString("name", "sectionname"))
            (section["modules"] as? JsonArray).orEmpty().mapNotNull { element ->
                val module = element as? JsonObject ?: return@mapNotNull null
                val name =
                    normalizeMoodleHtmlText(module.firstString("name", "displayname", "title"))
                        ?: return@mapNotNull null
                MoodleResource(
                    id = module.firstString("id", "cmid", "instance"),
                    name = name,
                    courseName = courseName,
                    courseShortName = courseShortName,
                    sectionName = sectionName,
                    type = module.firstString("modname", "purpose", "type"),
                    description =
                        normalizeMoodleHtmlText(
                            module.firstString("description", "intro", "contentsummary", "summary"),
                        ),
                    url = extractMoodleModuleUrl(module),
                )
            }
        }
    }.distinctBy { it.id ?: listOf(it.name, it.courseName, it.sectionName).joinToString("|") }
}

internal suspend fun RemoteUniBackendServiceEngine.loadMoodlePayload(user: BackendUser): Pair<String, JsonElement?> {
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

    var lastRestPayload: JsonElement? = null
    val sessionPayload = fetchAppSessionPayload(user)

    val ajaxPayload = loadMoodleAjaxDashboardPayload()
    if (hasMoodleContent(ajaxPayload)) {
        return "MOODLE_AJAX" to ajaxPayload
    }

    val sessionCookieCandidates = discoverMoodleSessionCookieCandidates(sessionPayload)
    sessionCookieCandidates.forEach { cookieHeader ->
        val ajaxFromSession =
            loadMoodleAjaxDashboardPayload(extraCookieHeader = cookieHeader)
        if (hasMoodleContent(ajaxFromSession)) {
            return "MOODLE_AJAX_SESSION" to ajaxFromSession
        }
    }

    val sessionTokenCandidates =
        discoverMoodleSessionTokenCandidates(user, sessionPayload)
    sessionTokenCandidates.forEach { sessionToken ->
        val restPayload = loadMoodleRestDashboardPayload(sessionToken)
        if (restPayload != null) {
            lastRestPayload = restPayload
        }
        if (hasMoodleContent(restPayload)) {
            return "MOODLE_SESSION_TOKEN" to restPayload
        }
    }

    if (!hasCredentials) {
        if (lastRestPayload != null) {
            return "MOODLE_SESSION_TOKEN" to lastRestPayload
        }
        if (ajaxPayload != null) {
            return "MOODLE_AJAX" to ajaxPayload
        }
        return "MOODLE_NO_CREDENTIALS" to null
    }

    usernameCandidates.forEach { username ->
        val moodleToken =
            requestMoodleMobileToken(username = username, password = password)
        if (!moodleToken.isNullOrBlank()) {
            val restPayload = loadMoodleRestDashboardPayload(moodleToken)
            if (restPayload != null) {
                lastRestPayload = restPayload
            }
            if (hasMoodleContent(restPayload)) {
                return "MOODLE_REST" to restPayload
            }
        }
    }

    if (lastRestPayload != null) {
        return "MOODLE_SESSION_TOKEN" to lastRestPayload
    }
    if (ajaxPayload != null) {
        return "MOODLE_AJAX" to ajaxPayload
    }

    return "MOODLE_EMPTY" to null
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

internal suspend fun RemoteUniBackendServiceEngine.fetchAppSessionPayload(user: BackendUser): JsonElement? {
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
    val appVersion = currentAppVersionName().trim().takeIf { it.isNotBlank() }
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

internal fun RemoteUniBackendServiceEngine.extractMoodleItems(payload: JsonElement?): List<LegacyFeatureItem> {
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
                LegacyFeatureItem(
                    title = backendString(Res.string.backend_moodle_no_data),
                    subtitle = "Diagnostica integrazione",
                    detail = debug,
                ),
            )
        }
        return emptyList()
    }

    val result = mutableListOf<LegacyFeatureItem>()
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
            LegacyFeatureItem(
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
            LegacyFeatureItem(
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
): List<LegacyFeatureItem> {
    val courseEntries =
        when (courseContentsPayload) {
            is JsonArray -> courseContentsPayload.mapNotNull { it as? JsonObject }
            is JsonObject -> extractObjects(courseContentsPayload)
            else -> emptyList()
        }

    if (courseEntries.isEmpty()) {
        return emptyList()
    }

    val result = mutableListOf<LegacyFeatureItem>()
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
                    LegacyFeatureItem(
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
): List<LegacyFeatureItem> {
    val courseEntries =
        when (courseStatePayload) {
            is JsonArray -> courseStatePayload.mapNotNull { it as? JsonObject }
            is JsonObject -> extractObjects(courseStatePayload)
            else -> emptyList()
        }

    if (courseEntries.isEmpty()) {
        return emptyList()
    }

    val result = mutableListOf<LegacyFeatureItem>()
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
    target: MutableList<LegacyFeatureItem>,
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
                            LegacyFeatureItem(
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
