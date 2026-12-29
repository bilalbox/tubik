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
    private val segment: List<Float> = emptyList(),
    val userID: String? = null,
    val videoDuration: Double,
    val votes: Int,
) {
    @Transient val segmentStartAndEnd = FloatFloatPair(segment[0], segment[1])

    companion object {
        const val TYPE_SKIP = "skip"

        /** A single point in the video that many want to see. */
        const val TYPE_HIGHLIGHT = "poi"

        /** It is about the whole video, and has no start or end. */
        const val TYPE_FULL = "full"
    }
}
