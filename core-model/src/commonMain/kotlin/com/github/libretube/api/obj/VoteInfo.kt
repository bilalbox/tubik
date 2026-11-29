package com.github.libretube.api.obj

import kotlinx.serialization.Serializable

@Serializable
data class VoteInfo(
    val likes: Long,
    val rawDislikes: Long,
    val rawLikes: Long,
    val dislikes: Long,
    val rating: Float,
    val viewCount: Long,
    val deleted: Boolean,
)
