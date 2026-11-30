package com.anto426.unisdk.platform

import android.os.Build

actual fun currentEpochMillis(): Long = System.currentTimeMillis()

actual fun currentDeviceModelName(): String? = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

actual fun currentOsVersionLabel(): String? = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

actual fun resolvePreferredApkDownloadUrl(defaultUrl: String?, downloadUrlsByAbi: Map<String, String>): String? =
    Build.SUPPORTED_ABIS.orEmpty().firstNotNullOfOrNull { downloadUrlsByAbi[it] }
        ?: downloadUrlsByAbi["universal"] ?: defaultUrl
