package com.example.pulsetrack.sync

import com.example.pulsetrack.workout.Change
import com.example.pulsetrack.workout.Push
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.Response

class ExchangeTest {
    private class Fixture :
        SyncApi,
        Sessions {
        var current = Session("before", "start", "a")
        var refreshAccount = "a"
        var refreshCount = 0
        val seen = mutableListOf<Push>()
        var response: (String) -> Response<Change> = { error("Unexpected push") }
        var page: (Long) -> Page = { error("Unexpected pull") }

        override suspend fun login(credentials: Login): Response<Session> {
            assertEquals("sample", credentials.password)
            return Response.success(current)
        }

        override suspend fun refresh(request: Refresh): Response<Session> {
            assertEquals(current.refreshToken, request.refreshToken)
            refreshCount++
            return Response.success(Session("after", "next", refreshAccount))
        }

        override suspend fun push(
            bearer: String,
            push: Push,
        ): Response<Change> {
            seen.add(push)
            return response(bearer)
        }

        override suspend fun pull(
            bearer: String,
            after: Long,
        ): Response<Page> {
            assertEquals("Bearer ${current.accessToken}", bearer)
            return Response.success(page(after))
        }

        override fun read() = current

        override fun save(session: Session) {
            current = session
        }

        override fun clear() = Unit
    }

    private val fixture = Fixture()
    private val exchange = Exchange(fixture, fixture)
    private val push = Push("op", "template", "t", 7, null)
    private val change = Change("template", "t", 8, null)

    @Test fun loginForwardsPasswordAndReturnsSession() =
        runTest {
            assertEquals(fixture.current, exchange.login("sample"))
        }

    @Test fun loginUsesServerPasswordField() {
        val credentials = Login("sample")
        val body = wire.encodeToString(credentials)
        assertEquals("""{"password":"sample"}""", body)
        assertEquals(credentials.password, wire.decodeFromString<Login>(body).password)
    }

    @Test fun expiredTokenRotatesOnceAndRepeatsExactlyTheSameMutation() =
        runTest {
            fixture.response = {
                if (it == "Bearer before") Response.error(401, "".toResponseBody()) else Response.success(change)
            }
            var confirmed: Change? = null
            exchange.send(push, { _, received -> confirmed = received }, { _, _ -> fail() })
            assertEquals(change, confirmed)
            assertEquals(1, fixture.refreshCount)
            assertEquals(listOf(push, push), fixture.seen)
            assertEquals("after", fixture.current.accessToken)
            assertTrue(wire.encodeToString(push).contains("\"payload\":null"))
        }

    @Test fun refreshCannotSwitchAccount() =
        runTest {
            fixture.refreshAccount = "b"
            fixture.response = { Response.error(401, "".toResponseBody()) }
            assertEquals(Issue.OtherAccount, failure())
            assertEquals(1, fixture.seen.size)
            assertEquals("before", fixture.current.accessToken)
        }

    private suspend fun failure(): Issue {
        try {
            exchange.send(push, { _, _ -> fail() }, { _, _ -> fail() })
            error("Expected failure")
        } catch (e: SyncFailure) {
            return e.issue
        }
    }

    @Test fun transientErrorsKeepQueueAndPermanentRejectionStopsRetries() =
        runTest {
            for (code in listOf(408, 409, 429, 500, 503, 400)) {
                fixture.response = { Response.error(code, "".toResponseBody()) }
                assertEquals(code != 400, failure().retry)
            }
        }

    @Test fun conflictIsNeverAcknowledgedAsSuccess() =
        runTest {
            fixture.response = { Response.error(409, wire.encodeToString(change).toResponseBody()) }
            var conflict: Change? = null
            exchange.send(push, { _, _ -> fail() }, { _, actual -> conflict = actual })
            assertEquals(change, conflict)
        }

    @Test fun integrityRejectionDefersOnlyTheCurrentMutation() =
        runTest {
            fixture.response = { Response.error(422, "".toResponseBody()) }
            var deferred: Push? = null
            exchange.send(push, { _, _ -> fail() }, { _, _ -> fail() }) { deferred = it }
            assertEquals(push, deferred)
        }

    @Test fun pullAdvancesStrictlyAndRejectsRepeatedPages() =
        runTest {
            fixture.page = { Page(listOf(change.copy(version = it + 1)), it < 9) }
            assertEquals(listOf(8L, 9L, 10L), exchange.download(7).map { it.version })
            fixture.page = { Page(listOf(change), true) }
            try {
                exchange.download(7)
                fail()
            } catch (e: SyncFailure) {
                assertEquals(Issue.InvalidResponse, e.issue)
            }
        }
}
