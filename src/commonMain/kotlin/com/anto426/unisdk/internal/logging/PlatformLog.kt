package com.anto426.unisdk.internal.logging

internal expect fun writePlatformLog(level: String, tag: String, line: String)
