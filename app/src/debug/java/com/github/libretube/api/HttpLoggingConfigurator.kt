package com.github.libretube.api

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor

object HttpLoggingConfigurator {
    fun configure(builder: OkHttpClient.Builder, verboseBody: Boolean) {
        val loggingInterceptor =
            HttpLoggingInterceptor().apply {
                level =
                    if (verboseBody) {
                        HttpLoggingInterceptor.Level.BODY
                    } else {
                        HttpLoggingInterceptor.Level.BASIC
                    }
            }
        builder.addInterceptor(loggingInterceptor)
    }
}
