package com.anto426.unisdk.backend.model

import com.anto426.unisdk.platform.APP_CHANNEL_BETA
import com.anto426.unisdk.platform.APP_CHANNEL_STABLE

fun shouldRecommendStableRelease(
        betaInfo: AppUpdateInfo?,
        stableInfo: AppUpdateInfo?,
): Boolean {
        if (betaInfo?.channel != APP_CHANNEL_BETA || stableInfo?.channel != APP_CHANNEL_STABLE) {
                return false
        }
        if (!stableInfo.isUpdateAvailable) {
                return false
        }

        val betaVersionCode =
                betaInfo.latestVersionCode?.takeIf { it > 0 }
                        ?: betaInfo.currentVersionCode?.takeIf { it > 0 }
                        ?: return false
        val stableVersionCode = stableInfo.latestVersionCode?.takeIf { it > 0 } ?: return false

        return stableVersionCode > betaVersionCode
}
