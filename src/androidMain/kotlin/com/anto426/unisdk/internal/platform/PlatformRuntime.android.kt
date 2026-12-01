package com.anto426.unisdk.internal.platform

import android.os.Build

internal actual fun currentEpochMillis(): Long = System.currentTimeMillis()

internal actual fun currentDeviceModelName(): String? = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

internal actual fun currentOsVersionLabel(): String? = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
