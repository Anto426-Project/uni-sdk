package com.anto426.unisdk.backend.remote.cineca

import com.anto426.unisdk.backend.*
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
import kotlin.math.roundToInt

internal suspend fun RemoteUniBackendServiceEngine.loadBookedExamRoundFromInfo(
    user: BackendUser,
    params: BookedExamRoundParams,
): ExamRoundData? {
    val infoPayload =
        getCinecaJson(
            endpointTemplate = ApiConfig.bookedExamDetailsEndpoint,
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
            endpointTemplate = ApiConfig.courseCreditRequirementsEndpoint,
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
            endpointTemplate = ApiConfig.completeStudyPlanEndpoint,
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
            endpointTemplate = ApiConfig.completeStudyPlanEndpoint,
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

internal fun RemoteUniBackendServiceEngine.toCareerExam(item: JsonObject): CareerExamData? {
    val esito = item.objectOrNull("esito") ?: item.objectOrNull("ESITO")
    val description =
        item.firstString("adDes", "description", "des", "nome", "name", "insegnamento")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adDes", "des")
            ?: return null
    val cfu = extractActivityCfu(item)?.takeIf { it > 0 }
    val rating = esito?.firstInt("voto", "rating", "VOTO") ?: item.firstInt("rating", "voto", "VOTO")
    val lode = esito?.firstInt("lodeFlg", "lode", "LODE_FLG", "LODE") ?: item.firstInt("lodeFlg", "lode", "LODE_FLG", "LODE")
    val rawJudgement =
        esito?.firstString(
            "tipoGiudDes",
            "tipoGiudCod",
            "tipoGiudizio",
            "giudizio",
            "TIPO_GIUD_DES",
            "TIPO_GIUD_COD",
            "esitoDes",
            "ESITO_DES",
            "judgement",
        )
            ?: item.firstString(
                "tipoGiudDes",
                "tipoGiudCod",
                "tipoGiudizio",
                "giudizio",
                "TIPO_GIUD_DES",
                "TIPO_GIUD_COD",
                "esitoDes",
                "ESITO_DES",
                "judgement",
            )

    val date =
        normalizeDate(
            esito?.firstString("dataEsa", "DATA_ESA")
                ?: item.firstString("formattedDate", "dataEsa", "date", "DATA_ESA"),
        )
            ?: "-"

    val isPassed = isPassedActivity(item)
    val modVal =
        item.firstString("modValCod", "MOD_VAL_COD")
            ?: esito?.firstString("modValCod", "MOD_VAL_COD")

    val grade =
        when {
            rating != null && rating in 18..30 && lode == 1 -> "${rating}L"
            rating != null && rating in 18..30 -> rating.toString()
            isPositiveJudgement(rawJudgement) -> normalizeJudgementLabel(rawJudgement)
            isPassed || (date != "-" && (rawJudgement != null || modVal == "I")) -> "Idoneo"
            !rawJudgement.isNullOrBlank() -> rawJudgement.trim()
            else -> "-"
        }

    return CareerExamData(
        name = description,
        grade = grade,
        date = date,
        cfu = cfu,
        adsceId = item.firstString("adsceId", "ADSCE_ID", "adId", "AD_ID", "idRigaLibretto", "adCod")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString(
                    "adsceId",
                    "ADSCE_ID",
                    "adId",
                    "AD_ID"
                ),
    )
}

internal fun normalizeJudgementLabel(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    val upper = trimmed.uppercase()
    return when {
        upper in setOf("ID", "IDO", "IDON", "I") || upper.contains("IDON") -> "Idoneo"
        upper in setOf("SUP", "S") || upper.contains("SUPER") -> "Superato"
        upper in setOf("APP") || upper.contains("APPROV") -> "Approvato"
        trimmed.isNotBlank() -> trimmed
        else -> "Idoneo"
    }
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
            "mediaPond",
            "media_pond",
            "mediaAritmetica",
            "media_aritmetica",
            "mediaArit",
            "media_arit",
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
            "base110",
            "base_110",
            "base30",
            "base_30",
            "degreeBase",
            "graduationBase",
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

internal fun RemoteUniBackendServiceEngine.resolveCareerDegreeBase(
    averageObject: JsonObject?,
    fallbackAverage: String? = null,
): String? {
    val source = averageObject
    val baseOn110 =
        source?.firstString(
            "base110",
            "base_110",
            "baseVotoLaurea",
            "base_voto_laurea",
            "baseLaurea",
            "degreeBase",
            "graduationBase",
            "votoLaurea",
            "voto_laurea",
        )
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "-" }
    val baseOn30 =
        source?.firstString("base30", "base_30")
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "-" }
    val maxBase =
        source?.firstInt(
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

    val explicitBase = baseOn110 ?: baseOn30
    val explicitValue = explicitBase.academicDecimalOrNull()
    val inlineScale = explicitBase
        ?.substringAfter('/', missingDelimiterValue = "")
        .academicDecimalOrNull()
    val explicitScale = inlineScale ?: when {
        baseOn30 != null -> 30.0
        maxBase != null -> maxBase.toDouble()
        else -> 110.0
    }

    if (explicitValue != null && explicitValue > 0.0 && explicitScale > 0.0) {
        return (explicitValue / explicitScale * 110.0).toCareerDisplayNumber()
    }

    val average = fallbackAverage.academicDecimalOrNull()
    return average
        ?.takeIf { it in 18.0..30.0 }
        ?.let { (it / 30.0 * 110.0).toCareerDisplayNumber() }
}

internal fun RemoteUniBackendServiceEngine.resolveCareerAverage(
    averageObject: JsonObject?,
    lines: List<JsonObject>,
): String? {
    val raw =
        averageObject?.firstString(
            "mediaPonderata",
            "media_ponderata",
            "mediaPond",
            "media_pond",
            "mediaAritmetica",
            "media_aritmetica",
            "mediaArit",
            "media_arit",
            "averageWeighted",
            "averageArithmetic",
            "average",
            "votoMedio",
            "media",
        )
    val parsedValue = raw.academicDecimalOrNull() ?: computeCareerAverageFromLines(lines)
    return parsedValue?.toCareerDisplayNumber() ?: raw
}

private fun String?.academicDecimalOrNull(): Double? =
    this
        ?.let { Regex("""\d+(?:[.,]\d+)?""").find(it)?.value }
        ?.replace(",", ".")
        ?.toDoubleOrNull()

private fun Double.toCareerDisplayNumber(): String =
    ((this * 100.0).roundToInt() / 100.0).toString().removeSuffix(".0")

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
            item.firstString(
                "DATA_INIZIO_ISCR",
                "data_inizio_iscr",
                "registrationStartingDate",
                "dataInizioPrenotazioni",
                "dataInizioIscr",
                "bookingStartDate",
            )?.trim()?.takeIf(String::isNotBlank)
    val registrationEndingDate =
            item.firstString(
                "DATA_FINE_ISCR",
                "data_fine_iscr",
                "registrationEndingDate",
                "dataFinePrenotazioni",
                "dataFineIscr",
                "bookingEndDate",
            )?.trim()?.takeIf(String::isNotBlank)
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
            normalizedStatus?.contains("aprir") == true ||
            normalizedStatus?.contains("non prenotabil") == true
    val explicitlyBookable = item.firstBoolean("prenotabile", "flgPrenotabile", "FLG_PRENOTABILE", "isBookable", "bookingOpen", "open")
    val open = forcedOpen ?: (explicitlyBookable ?: !statusSuggestsClosed)
    val adId =
        item.firstString(
            "adId",
            "AD_ID",
            "ad_id",
        )
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adId", "AD_ID", "ad_id")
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

internal fun RemoteUniBackendServiceEngine.isPassedActivity(item: JsonObject): Boolean {
    val outcome = item.objectOrNull("esito") ?: item.objectOrNull("ESITO")
    val rating = item.firstInt("rating", "voto", "VOTO") ?: outcome?.firstInt("voto", "rating", "VOTO")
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
        item.firstString("tipoGiudDes", "tipoGiudCod", "tipoGiudizio", "giudizio", "esitoDes", "judgement")
            ?: outcome?.firstString("tipoGiudDes", "tipoGiudCod", "tipoGiudizio", "giudizio", "esitoDes", "judgement")
    if (isPositiveJudgement(judgement)) {
        return normalizedEvaluation == null ||
                normalizedEvaluation == "G" ||
                normalizedEvaluation == "I" ||
                normalizedState == "S" ||
                isPositiveOutcomeState(state)
    }
    return isPositiveOutcomeState(state)
}

internal fun isPositiveJudgement(raw: String?): Boolean {
    val normalized = raw?.trim()?.lowercase() ?: return false
    if (normalized.isBlank()) {
        return false
    }
    if (normalized in setOf("id", "ido", "idon", "sup", "s", "i", "app", "g", "pass")) {
        return true
    }
    if (
        listOf(
            "non super",
            "non idone",
            "non approv",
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
    return normalized.contains("super") ||
            normalized.contains("idone") ||
            normalized.contains("approv") ||
            normalized.contains("posit") ||
            normalized.contains("pass")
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

internal fun RemoteUniBackendServiceEngine.extractActivityCfu(item: JsonObject): Int? {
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
