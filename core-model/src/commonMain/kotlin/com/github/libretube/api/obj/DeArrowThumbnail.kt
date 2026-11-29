package com.github.libretube.api.obj

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DeArrowThumbnail(
    val thumbnail: String? = null,
    val original: Boolean,
    val timestamp: Float? = null,
    @SerialName("UUID") val uuid: String,
    val locked: Boolean,
    val votes: Int,
)
