package com.anto426.unisdk.internal.logging

import android.util.Log

internal actual fun writePlatformLog(level: String, tag: String, line: String) {
    try {
        when (level) {
            "E" -> Log.e(tag, line)
            "W" -> Log.w(tag, line)
            "I" -> Log.i(tag, line)
            else -> Log.d(tag, line)
        }
    } catch (_: Throwable) {
        println(line)
    }
}
