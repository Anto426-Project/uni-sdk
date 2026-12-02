package com.anto426.unisdk.internal.academic

import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.extractObjects
import com.anto426.unisdk.internal.network.extractObjectsDeep
import com.anto426.unisdk.internal.network.firstBoolean
import com.anto426.unisdk.internal.network.firstInt
import com.anto426.unisdk.internal.network.firstString
import com.anto426.unisdk.internal.network.normalizeDate
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.internal.session.BackendUser
import com.anto426.unisdk.model.CareerExam
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.math.roundToInt

private val ACADEMIC_DECIMAL_REGEX = Regex("""\d+(?:[.,]\d+)?""")
private val ACADEMIC_CFU_NUMBER_REGEX = Regex("""\d+(\.\d+)?""")

internal suspend fun UniBackendEngine.extractCfuTarget(user: BackendUser): Int? {
    val cdsId = user.cdsId ?: return null
    val cfuJson =
        getAcademicJson(
            endpointTemplate = endpoints.courseCreditRequirementsEndpoint,
            user = user,
            pathParams = mapOf("cdsId" to cdsId),
        )
    val items = extractObjects(cfuJson)
    val explicitTotals =
        items
            .mapNotNull { item ->
                item.firstInt(
                    "maxCfu",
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

    val minCandidates =
        items
            .mapNotNull { item ->
                item.firstInt("valoreMin", "minCfu")
            }
            .filter { it > 0 }
    if (minCandidates.isNotEmpty()) {
        return minCandidates.maxOrNull()
    }

    val maxCandidates =
        items
            .mapNotNull { item ->
                item.firstInt(
                    "valoreMax",
                    "crediti",
                    "cfu",
                )
            }
            .filter { it > 0 }
    return maxCandidates.maxOrNull()
}

private suspend fun UniBackendEngine.loadCompleteStudyPlanActivities(
    user: BackendUser,
): List<JsonObject>? {
    val stuId = user.stuId ?: return null
    val plansJson =
        getAcademicJson(
            endpointTemplate = endpoints.studyPlanMetadataEndpoint,
            user = user,
            pathParams = mapOf("stuId" to stuId),
        )
    val selectedPlan = selectPreferredStudyPlan(extractObjects(plansJson)) ?: return null
    val pianoId = selectedPlan.firstString("id", "pianoId") ?: return null
    val fullPlanJson =
        getAcademicJson(
            endpointTemplate = endpoints.completeStudyPlanEndpoint,
            user = user,
            pathParams =
                mapOf(
                    "stuId" to stuId,
                    "pianoId" to pianoId,
                ),
        )
    return extractStudyPlanActivityItems(fullPlanJson)
}

internal suspend fun UniBackendEngine.extractAcquiredCfuFromStudyPlan(user: BackendUser): Int? {
    val activityItems = loadCompleteStudyPlanActivities(user) ?: return null
    return sumLegacyAcquiredCfu(activityItems)
}

internal suspend fun UniBackendEngine.extractCfuTargetFromStudyPlan(user: BackendUser): Int? {
    val activityItems = loadCompleteStudyPlanActivities(user) ?: return null
    val sum =
        activityItems.sumOf { item ->
            extractActivityCfu(item)?.takeIf { it > 0 } ?: 0
        }
    return sum.takeIf { it > 0 }
}


internal fun UniBackendEngine.toCareerExam(item: JsonObject): CareerExam? {
    val esito = item.objectOrNull("esito") ?: item.objectOrNull("ESITO")
    val description =
        item.firstString("adDes", "description", "des", "nome", "name", "insegnamento")
            ?: item.objectOrNull("chiaveADContestualizzata")
                ?.firstString("adDes", "des")
            ?: return null
    val cfu = extractActivityCfu(item)?.takeIf { it > 0 }
    val rating = esito?.firstInt("voto", "rating", "VOTO") ?: item.firstInt("rating", "voto", "VOTO")
    val hasLode = (item.firstBoolean("lode", "lodeFlg") == true) ||
        (esito?.firstBoolean("lode", "lodeFlg") == true) ||
        (esito?.firstInt("lodeFlg", "lode", "LODE_FLG", "LODE") == 1) ||
        (item.firstInt("lodeFlg", "lode", "LODE_FLG", "LODE") == 1)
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
                "judgement",
                "tipoGiudDes",
                "tipoGiudCod",
                "tipoGiudizio",
                "giudizio",
                "TIPO_GIUD_DES",
                "TIPO_GIUD_COD",
                "esitoDes",
                "ESITO_DES",
            )

    val date =
        normalizeDate(
            item.firstString("examDate", "formattedDate", "dataEsa", "date", "DATA_ESA")
                ?: esito?.firstString("dataEsa", "DATA_ESA"),
        )
            ?: "-"

    val isPassed = isPassedActivity(item)
    val modVal =
        item.firstString("evaluation", "modValCod", "MOD_VAL_COD")
            ?: esito?.firstString("modValCod", "MOD_VAL_COD")

    val grade =
        when {
            rating != null && rating in 18..30 && hasLode -> "${rating}L"
            rating != null && rating in 18..30 -> rating.toString()
            isPositiveJudgement(rawJudgement) -> normalizeJudgementLabel(rawJudgement)
            isPassed || (date != "-" && (rawJudgement != null || modVal == "I")) -> "Idoneo"
            !rawJudgement.isNullOrBlank() -> rawJudgement.trim()
            else -> "-"
        }

    return CareerExam(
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

internal fun UniBackendEngine.selectCareerAveragesObject(payload: JsonElement?): JsonObject? {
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

private fun UniBackendEngine.scoreCareerAveragesObject(item: JsonObject): Int {
    var score = 0
    if (item.firstString(
            "weightedAverage",
            "arithmeticAverage",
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

internal fun UniBackendEngine.resolveCareerDegreeBase(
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

internal fun UniBackendEngine.resolveCareerAverage(
    averageObject: JsonObject?,
    lines: List<JsonObject>,
): String? {
    val raw =
        averageObject?.firstString(
            "weightedAverage",
            "arithmeticAverage",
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
        ?.let { ACADEMIC_DECIMAL_REGEX.find(it)?.value }
        ?.replace(",", ".")
        ?.toDoubleOrNull()

private fun Double.toCareerDisplayNumber(): String =
    ((this * 100.0).roundToInt() / 100.0).toString().removeSuffix(".0")

internal fun UniBackendEngine.extractCareerYearFromLines(lines: List<JsonObject>): String? {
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

internal fun UniBackendEngine.computeCareerAverageFromLines(lines: List<JsonObject>): Double? {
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


internal fun UniBackendEngine.extractAcquiredCfu(lines: List<JsonObject>): Int? {
    val sum = sumLegacyAcquiredCfu(lines)
    return sum
}

private fun UniBackendEngine.sumLegacyAcquiredCfu(items: List<JsonObject>): Int? {
    val sum =
        items.sumOf { item ->
            if (!isPassedActivity(item)) {
                return@sumOf 0
            }
            extractActivityCfu(item)?.takeIf { it > 0 } ?: 0
        }
    return sum.takeIf { it > 0 }
}

internal fun UniBackendEngine.isPassedActivity(item: JsonObject): Boolean {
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
    if (normalized == "s") {
        return true
    }
    if (
        listOf(
            "non super",
            "da sosten",
            "pianific",
            "frequent",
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

internal fun UniBackendEngine.extractActivityCfu(item: JsonObject): Int? {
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

internal fun UniBackendEngine.parseLikelyCfu(raw: String?, cfuTarget: Int?): Int? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val normalized = value.replace(",", ".")
    val numeric =
        ACADEMIC_CFU_NUMBER_REGEX.find(normalized)?.value?.toDoubleOrNull()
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
