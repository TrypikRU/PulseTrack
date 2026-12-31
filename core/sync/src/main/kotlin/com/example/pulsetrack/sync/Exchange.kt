package com.example.pulsetrack.sync

import com.example.pulsetrack.workout.Change
import com.example.pulsetrack.workout.Push
import retrofit2.Response
import java.net.HttpURLConnection.HTTP_CLIENT_TIMEOUT
import java.net.HttpURLConnection.HTTP_CONFLICT
import java.net.HttpURLConnection.HTTP_FORBIDDEN
import java.net.HttpURLConnection.HTTP_INTERNAL_ERROR
import java.net.HttpURLConnection.HTTP_UNAUTHORIZED

private const val HTTP_TOO_MANY_REQUESTS = 429
private const val LAST_SERVER_ERROR = 599

enum class Issue(
    val retry: Boolean = false,
) {
    Network(true),
    Server(true),
    Login,
    OtherAccount,
    Storage,
    InvalidResponse,
    Rejected,
    Changed,
}

internal class SyncFailure(
    val issue: Issue,
) : Exception()

private fun <T> Response<T>.value(): T {
    if (isSuccessful) return body() ?: throw SyncFailure(Issue.InvalidResponse)
    errorBody()?.close()
    throw SyncFailure(
        when (code()) {
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Issue.Login
            HTTP_CLIENT_TIMEOUT, HTTP_CONFLICT, HTTP_TOO_MANY_REQUESTS -> Issue.Server
            in HTTP_INTERNAL_ERROR..LAST_SERVER_ERROR -> Issue.Server
            else -> Issue.Rejected
        },
    )
}

private const val UNPROCESSABLE_ENTITY = 422

internal class Exchange(
    private val api: SyncApi,
    private val sessions: Sessions,
) {
    suspend fun login(password: String): Session = api.login(Login(password)).value()

    private suspend fun <T> authorized(request: suspend (String) -> Response<T>): Response<T> {
        val session = sessions.read() ?: throw SyncFailure(Issue.Login)
        val first = request("Bearer " + session.accessToken)
        if (first.code() != HTTP_UNAUTHORIZED) return first
        first.errorBody()?.close()
        val renewed = api.refresh(Refresh(session.refreshToken)).value()
        if (renewed.accountId != session.accountId) throw SyncFailure(Issue.OtherAccount)
        sessions.save(renewed)
        return request("Bearer " + renewed.accessToken)
    }

    suspend fun send(
        push: Push,
        ack: suspend (Push, Change) -> Unit,
        conflict: suspend (Push, Change) -> Unit,
        reject: suspend (Push) -> Unit = { throw SyncFailure(Issue.Rejected) },
    ) {
        val response = authorized { api.push(it, push) }
        if (response.code() == UNPROCESSABLE_ENTITY) {
            response.errorBody()?.close()
            reject(push)
        } else if (response.code() == HTTP_CONFLICT) {
            val text = response.errorBody()?.use { it.string() }
            if (text.isNullOrBlank()) throw SyncFailure(Issue.Server)
            conflict(push, wire.decodeFromString<Change>(text))
        } else {
            ack(push, response.value())
        }
    }

    suspend fun download(after: Long): List<Change> {
        var cursor = after
        val changes = mutableListOf<Change>()
        do {
            val page = authorized { api.pull(it, cursor) }.value()
            if (page.hasMore && page.changes.isEmpty()) throw SyncFailure(Issue.InvalidResponse)
            for (record in page.changes) {
                if (record.version <= cursor) throw SyncFailure(Issue.InvalidResponse)
                cursor = record.version
                changes.add(record)
            }
        } while (page.hasMore)
        return changes
    }
}
