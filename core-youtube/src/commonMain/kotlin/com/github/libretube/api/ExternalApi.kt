package com.github.libretube.api

import com.github.libretube.api.obj.SegmentData
import com.github.libretube.api.obj.VideoLabelData
import com.github.libretube.api.obj.VoteInfo
import kotlinx.serialization.json.JsonElement
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

// Legacy SponsorBlock/RYD/BotGuard API constants and Retrofit interface.
@Suppress("TopLevelPropertyNaming") private const val SB_API_URL = "https://sponsor.ajay.app"
@Suppress("TopLevelPropertyNaming") private const val RYD_API_URL = "https://ryd-proxy.kavin.rocks"
@Suppress("TopLevelPropertyNaming")
private const val GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
@Suppress("TopLevelPropertyNaming")
const val USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.3"

interface ExternalApi {
    @GET("$RYD_API_URL/votes") suspend fun getVotes(@Query("videoId") videoId: String): VoteInfo

    @GET("$SB_API_URL/api/skipSegments/{videoId}")
    suspend fun getSegments(
        @Path("videoId") videoId: String,
        @Query("category") category: List<String>,
        @Query("actionType") actionType: List<String>? = null,
    ): List<SegmentData>

    @GET("$SB_API_URL/api/videoLabels/{videoId}")
    suspend fun getVideoLabels(
        @Path("videoId") videoId: String,
    ): List<VideoLabelData>

    @Headers(
        "User-Agent: $USER_AGENT",
        "Accept: application/json",
        "Content-Type: application/json+protobuf",
        "x-goog-api-key: $GOOGLE_API_KEY",
        "x-user-agent: grpc-web-javascript/0.1",
    )
    @POST
    suspend fun botguardRequest(
        @Url url: String,
        @Body jsonPayload: List<String>,
    ): JsonElement
}
