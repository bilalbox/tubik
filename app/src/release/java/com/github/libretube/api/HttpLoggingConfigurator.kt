package com.github.libretube.api

import okhttp3.OkHttpClient

object HttpLoggingConfigurator {
    @Suppress("UNUSED_PARAMETER")
    fun configure(builder: OkHttpClient.Builder, verboseBody: Boolean) = Unit
}
