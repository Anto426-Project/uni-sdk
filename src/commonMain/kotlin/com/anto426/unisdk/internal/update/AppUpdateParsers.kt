package com.anto426.unisdk.internal.update

import com.anto426.unisdk.internal.engine.UniBackendEngine
import com.anto426.unisdk.internal.network.objectOrNull
import com.anto426.unisdk.platform.APP_CHANNEL_STABLE
import com.anto426.unisdk.platform.APP_TRACK_DEBUG
import com.anto426.unisdk.platform.APP_TRACK_RELEASE
import kotlinx.serialization.json.JsonObject

private val NON_DIGIT_SPLIT_REGEX = Regex("[^0-9]+")

internal fun UniBackendEngine.compareSemanticVersion(
    left: String,
    right: String,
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

private fun semanticVersionParts(raw: String): List<Int> {
    val normalized = raw.trim().removePrefix("v").removePrefix("V")
    return normalized.split(NON_DIGIT_SPLIT_REGEX).filter { it.isNotBlank() }.map { part ->
        part.toIntOrNull() ?: 0
    }
}

internal fun UniBackendEngine.isInstalledVersionBelowMinimum(
    installedVersion: String?,
    minSupportedVersion: String?,
): Boolean {
    val installed = installedVersion?.trim()?.takeIf { it.any(Char::isDigit) } ?: return false
    val minimum = minSupportedVersion?.trim()?.takeIf { it.any(Char::isDigit) } ?: return false
    return compareSemanticVersion(installed, minimum) < 0
}

internal fun UniBackendEngine.normalizeUpdateTrack(raw: String?): String =
    if (raw?.trim()?.lowercase() == APP_TRACK_DEBUG) APP_TRACK_DEBUG else APP_TRACK_RELEASE

internal fun UniBackendEngine.resolveScopedUpdatePayload(
    root: JsonObject,
    channel: String,
    track: String,
): JsonObject {
    val channelsNode = root.objectOrNull("channels") ?: root.objectOrNull("channel") ?: return root
    val channelNode = channelsNode.objectOrNull(channel)
        ?: channelsNode.objectOrNull(APP_CHANNEL_STABLE)
        ?: return root
    return channelNode.objectOrNull(track)
        ?: channelNode.objectOrNull(APP_TRACK_RELEASE)
        ?: channelNode
}
