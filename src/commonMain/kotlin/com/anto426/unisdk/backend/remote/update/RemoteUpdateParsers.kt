package com.anto426.unisdk.backend.remote.update

import com.anto426.unisdk.backend.*
import com.anto426.unisdk.backend.remote.cineca.*
import com.anto426.unisdk.backend.remote.auth.*
import com.anto426.unisdk.backend.remote.common.*
import com.anto426.unisdk.backend.remote.professor.*
import com.anto426.unisdk.backend.remote.legacy.*
import com.anto426.unisdk.backend.remote.moodle.*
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
