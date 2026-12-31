package com.example.pulsetrack.sync

import retrofit2.Response

// These scenarios start with a valid session. Never include credentials in a failure message.
internal interface SignedInApi : SyncApi {
    override suspend fun login(credentials: Login): Response<Session> {
        check(credentials.password.isNotBlank()) { "Empty password" }
        error("Unexpected login")
    }

    override suspend fun refresh(request: Refresh): Response<Session> {
        check(request.refreshToken.isNotBlank()) { "Empty refresh token" }
        error("Unexpected refresh")
    }
}
