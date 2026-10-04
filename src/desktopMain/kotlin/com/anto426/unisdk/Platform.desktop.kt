package com.anto426.unisdk
actual fun getPlatform(): Platform = object : Platform {
    override val name = "${System.getProperty("os.name")} ${System.getProperty("os.version")}" 
}
