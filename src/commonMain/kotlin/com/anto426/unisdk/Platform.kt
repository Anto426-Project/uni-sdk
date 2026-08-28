package com.anto426.unisdk

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
