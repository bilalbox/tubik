package com.github.libretube.util

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal object YoutubeiFallbackPayloads {
    private val SAFE_CLIENT_KEYS = listOf("hl", "gl", "timeZone", "utcOffsetMinutes")

    fun buildIosClientPayload(payload: JsonObject, visitorData: String?): JsonObject? {
        val context = payload["context"]?.jsonObject
        val clientObj = context?.get("client")?.jsonObject
        return if (context == null || clientObj == null) {
            null
        } else {
            val updatedClient = buildJsonObject {
                for (key in SAFE_CLIENT_KEYS) {
                    clientObj[key]?.let { put(key, it) }
                }
                put("clientName", JsonPrimitive(NewPipeDownloaderImpl.IOS_CLIENT_NAME))
                put("clientVersion", JsonPrimitive(NewPipeDownloaderImpl.IOS_CLIENT_VERSION))
                put("deviceMake", JsonPrimitive("Apple"))
                put("deviceModel", JsonPrimitive(NewPipeDownloaderImpl.IOS_DEVICE_MODEL))
                put("osName", JsonPrimitive("iOS"))
                put("osVersion", JsonPrimitive(NewPipeDownloaderImpl.IOS_OS_VERSION))
                if (!visitorData.isNullOrBlank()) {
                    put("visitorData", JsonPrimitive(visitorData))
                }
            }
            buildFallbackPayload(payload, context, updatedClient)
        }
    }

    fun buildAndroidKidsClientPayload(payload: JsonObject): JsonObject? {
        val context = payload["context"]?.jsonObject
        val clientObj = context?.get("client")?.jsonObject
        return if (context == null || clientObj == null) {
            null
        } else {
            val updatedClient = buildJsonObject {
                for (key in SAFE_CLIENT_KEYS) {
                    clientObj[key]?.let { put(key, it) }
                }
                put("clientName", JsonPrimitive(NewPipeDownloaderImpl.ANDROID_KIDS_CLIENT_NAME))
                put(
                    "clientVersion",
                    JsonPrimitive(NewPipeDownloaderImpl.ANDROID_KIDS_CLIENT_VERSION),
                )
                put("osName", JsonPrimitive("Android"))
                put("osVersion", JsonPrimitive("15"))
                put("androidSdkVersion", JsonPrimitive(35))
            }
            buildFallbackPayload(payload, context, updatedClient)
        }
    }

    fun buildAndroidVrClientPayload(payload: JsonObject): JsonObject? {
        val context = payload["context"]?.jsonObject
        val clientObj = context?.get("client")?.jsonObject
        return if (context == null || clientObj == null) {
            null
        } else {
            val updatedClient = buildJsonObject {
                for (key in SAFE_CLIENT_KEYS) {
                    clientObj[key]?.let { put(key, it) }
                }
                put("clientName", JsonPrimitive(NewPipeDownloaderImpl.ANDROID_VR_CLIENT_NAME))
                put("clientVersion", JsonPrimitive(NewPipeDownloaderImpl.ANDROID_VR_CLIENT_VERSION))
                put("deviceMake", JsonPrimitive("Oculus"))
                put("deviceModel", JsonPrimitive("Quest 3"))
                put("osName", JsonPrimitive("Android"))
                put("osVersion", JsonPrimitive("12L"))
                put("androidSdkVersion", JsonPrimitive(32))
            }
            buildFallbackPayload(payload, context, updatedClient)
        }
    }

    private fun buildFallbackPayload(
        payload: JsonObject,
        context: JsonObject,
        updatedClient: JsonObject,
    ): JsonObject {
        val updatedContext = buildJsonObject {
            for ((k, v) in context) put(k, v)
            put("client", updatedClient)
        }
        return buildJsonObject {
            for ((k, v) in payload) {
                if (k != "serviceIntegrityDimensions") put(k, v)
            }
            put("context", updatedContext)
        }
    }
}
