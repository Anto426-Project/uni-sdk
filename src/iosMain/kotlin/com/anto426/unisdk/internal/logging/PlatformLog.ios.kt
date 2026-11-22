package com.anto426.unisdk.internal.logging

internal actual fun writePlatformLog(level: String, tag: String, line: String) {
    println(line)
}
