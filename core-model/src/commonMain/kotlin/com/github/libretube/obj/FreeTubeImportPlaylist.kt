package com.github.libretube.obj

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FreeTubeImportPlaylist(
    @SerialName("playlistName") val name: String = "",
    var videos: List<FreeTubeVideo> = emptyList(),
    var protected: Boolean = true,
)
