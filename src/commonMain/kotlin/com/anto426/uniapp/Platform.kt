package com.anto426.uniapp

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
