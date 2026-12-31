package com.example.pulsetrack.sync

import com.example.pulsetrack.workout.Change
import com.example.pulsetrack.workout.Push
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import java.net.Proxy
import java.util.concurrent.TimeUnit

private const val CALL_TIMEOUT_SECONDS = 25L

@Serializable internal class Login(
    val password: String,
)

@Serializable internal class Refresh(
    val refreshToken: String,
)

@Serializable internal class Session(
    val accessToken: String,
    val refreshToken: String,
    val accountId: String,
)

@Serializable internal class Page(
    val changes: List<Change>,
    val hasMore: Boolean,
)

internal interface SyncApi {
    @POST("auth/login")
    suspend fun login(
        @Body credentials: Login,
    ): Response<Session>

    @POST("auth/refresh")
    suspend fun refresh(
        @Body request: Refresh,
    ): Response<Session>

    @POST("sync/push")
    suspend fun push(
        @Header("Authorization") bearer: String,
        @Body push: Push,
    ): Response<Change>

    @GET("sync/pull")
    suspend fun pull(
        @Header("Authorization") bearer: String,
        @Query("after") after: Long,
    ): Response<Page>
}

internal val wire =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

internal fun api(baseUrl: String): SyncApi {
    val client =
        OkHttpClient
            .Builder()
            // The local USB endpoint must never forward credentials through a system proxy.
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    return Retrofit
        .Builder()
        .client(client)
        .baseUrl(baseUrl)
        .addConverterFactory(wire.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(SyncApi::class.java)
}
