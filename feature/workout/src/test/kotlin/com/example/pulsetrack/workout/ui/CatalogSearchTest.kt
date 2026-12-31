package com.example.pulsetrack.workout.ui

import com.example.pulsetrack.workout.Exercise
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogSearchTest {
    private val bench = Exercise("1", "Жим штанги лёжа", "Грудь", "Штанга", favorite = true)
    private val press = Exercise("2", "Жим гантелей", "Плечи", "Гантели")
    private val source = MutableStateFlow(listOf(bench, press))
    private val filters = MutableStateFlow(SearchFilter())
    private val retry = MutableStateFlow(0)

    @Test fun rapidInputWaitsForPauseAndClearIsImmediate() =
        runTest {
            val events = mutableListOf<SearchResult>()
            searchResults(filters, source, retry, StandardTestDispatcher(testScheduler))
                .onEach { events += it }
                .launchIn(backgroundScope)
            runCurrent()
            assertEquals(2, (events.last() as SearchResult.Matches).items.size)
            filters.value = SearchFilter("Жим")
            advanceTimeBy(200.milliseconds)
            filters.value = SearchFilter("  ЛЕЖА ")
            advanceTimeBy(249.milliseconds)
            assertSame(SearchResult.Loading, events.last())
            advanceTimeBy(1.milliseconds)
            runCurrent()
            assertEquals(listOf(bench), (events.last() as SearchResult.Matches).items)
            assertEquals(2, events.filterIsInstance<SearchResult.Matches>().size)
            filters.value = SearchFilter(gear = "Гантели")
            runCurrent()
            assertEquals(listOf(press), (events.last() as SearchResult.Matches).items)
            filters.value = SearchFilter(muscle = "Плечи", favorites = true)
            runCurrent()
            assertTrue((events.last() as SearchResult.Matches).items.isEmpty())
            source.value = listOf(press.copy(favorite = true))
            runCurrent()
            assertEquals("2", (events.last() as SearchResult.Matches).items.single().id)
        }

    @Test fun nextKeystrokeCancelsRunningSearchBeforeDebounceExpires() =
        runTest {
            var cancelled = false
            val events = mutableListOf<SearchResult>()
            searchResults(filters, source, retry, StandardTestDispatcher(testScheduler)) { items, filter ->
                if (filter.query == "a") {
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled = true
                    }
                }
                items
            }.onEach { events += it }.launchIn(backgroundScope)
            filters.value = SearchFilter("a")
            advanceTimeBy(251.milliseconds)
            filters.value = SearchFilter("ab")
            runCurrent()
            assertTrue(cancelled)
            assertSame(SearchResult.Loading, events.last())
            advanceTimeBy(251.milliseconds)
            assertEquals(
                "ab",
                events
                    .filterIsInstance<SearchResult.Matches>()
                    .single()
                    .filter.query,
            )
            assertFalse(events.contains(SearchResult.Error))
        }

    @Test fun failedSearchCanRetryWithoutChangingText() =
        runTest {
            var attempt = 0
            val events = mutableListOf<SearchResult>()
            searchResults(filters, source, retry, StandardTestDispatcher(testScheduler)) { items, _ ->
                if (++attempt == 1) error("test")
                items
            }.onEach { events += it }.launchIn(backgroundScope)
            runCurrent()
            assertSame(SearchResult.Error, events.last())
            retry.value++
            runCurrent()
            assertTrue(events.last() is SearchResult.Matches)
        }
}
