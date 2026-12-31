package com.example.pulsetrack.workout.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetrack.workout.Exercise
import com.example.pulsetrack.workout.TrainingData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

internal fun String.normalized() = lowercase().replace('ё', 'е').trim()

internal data class SearchFilter(
    val query: String = "",
    val muscle: String = "",
    val gear: String = "",
    val favorites: Boolean = false,
)

internal sealed interface SearchResult {
    data object Loading : SearchResult

    data object Error : SearchResult

    data class Matches(
        val filter: SearchFilter,
        val items: List<Exercise>,
    ) : SearchResult
}

private suspend fun findExercises(
    source: List<Exercise>,
    filter: SearchFilter,
): List<Exercise> {
    val context = currentCoroutineContext()
    val needle = filter.query.normalized()
    return source
        .filter {
            context.ensureActive()
            (!filter.favorites || it.favorite) &&
                (filter.muscle.isEmpty() || it.muscle == filter.muscle) &&
                (filter.gear.isEmpty() || it.equipment == filter.gear) &&
                it.name.normalized().contains(needle)
        }.sortedBy { it.name }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal fun searchResults(
    filters: StateFlow<SearchFilter>,
    exercises: Flow<List<Exercise>>,
    retry: StateFlow<Int>,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    search: suspend (List<Exercise>, SearchFilter) -> List<Exercise> = ::findExercises,
): Flow<SearchResult> {
    val settled =
        filters
            .map { it.query }
            .distinctUntilChanged()
            .debounce { if (it.isBlank()) 0.milliseconds else 250.milliseconds }
            .onStart { emit("") }
            .distinctUntilChanged()
    // A keystroke cancels work immediately. Only the next search waits for the pause.
    return combine(filters, settled, exercises, retry) { filter, text, items, _ ->
        if (filter.query == text) filter to items else null
    }.flatMapLatest { request ->
        if (request == null) return@flatMapLatest flowOf(SearchResult.Loading)
        flow<SearchResult> {
            val (filter, items) = request
            val result = withContext(dispatcher) { search(items, filter) }
            emit(SearchResult.Matches(filter, result))
        }.catch { error ->
            if (error is CancellationException || error !is Exception) throw error
            emit(SearchResult.Error)
        }
    }.buffer(0)
}

internal class CatalogSearch(
    private val saved: SavedStateHandle,
    training: StateFlow<TrainingData?>,
) : ViewModel() {
    private val input =
        MutableStateFlow(
            SearchFilter(
                saved["query"] ?: "",
                saved["muscle"] ?: "",
                saved["gear"] ?: "",
                saved["favorites"] ?: false,
            ),
        )
    val filter = input.asStateFlow()
    private val attempts = MutableStateFlow(0)
    val result =
        searchResults(input, training.filterNotNull().map { it.exercises }.distinctUntilChanged(), attempts)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), SearchResult.Loading)

    fun retry() = attempts.update { it + 1 }

    fun edit(filter: SearchFilter) {
        saved["query"] = filter.query
        saved["muscle"] = filter.muscle
        saved["gear"] = filter.gear
        saved["favorites"] = filter.favorites
        input.value = filter
    }
}
