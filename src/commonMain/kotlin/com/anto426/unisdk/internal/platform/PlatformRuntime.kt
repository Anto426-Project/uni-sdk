package com.anto426.unisdk.internal.platform

internal expect fun currentEpochMillis(): Long
internal expect fun currentDeviceModelName(): String?
internal expect fun currentOsVersionLabel(): String?
