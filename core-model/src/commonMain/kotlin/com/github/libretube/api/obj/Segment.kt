package com.github.libretube.api.obj

import androidx.collection.FloatFloatPair
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

// see https://wiki.sponsor.ajay.app/w/API_Docs#GET_/api/skipSegments
@Serializable
data class Segment(
    @SerialName("UUID") val uuid: String,
    val actionType: String,
    val category: String,
    val description: String? = null,
    val locked: Int,
    private val segment: List<Float> = listOf(),
    val userID: String? = null,
    val videoDuration: Double,
    val votes: Int,
    var skipped: Boolean = false,
) {
    @Transient val segmentStartAndEnd = FloatFloatPair(segment[0], segment[1])

    companion object {
        const val TYPE_FULL = "full"
    }
}
