package com.anto426.unisdk.internal.platform

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIDevice

internal actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

internal actual fun currentDeviceModelName(): String? = UIDevice.currentDevice.model

internal actual fun currentOsVersionLabel(): String? =
    "${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}"
