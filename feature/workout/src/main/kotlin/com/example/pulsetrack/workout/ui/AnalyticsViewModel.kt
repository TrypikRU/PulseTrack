package com.example.pulsetrack.workout.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetrack.workout.Workout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

// Each submission has its own identity, including retries with unchanged filters.
internal class AnalyticsRequest(
    val history: List<Workout>,
    val zone: ZoneId,
    val exercise: String,
    val period: PeriodUnit,
    val first: LocalDate,
) {
    val prior = period.move(first, -1)
    val next = period.move(first, 1)
}

internal class AnalyticsPeriod(
    days: List<Totals>,
) {
    val total = days.total()
    val series = Metric.entries.associateWith { days.map(it.value) }
}

internal sealed interface AnalyticsState {
    data object Loading : AnalyticsState

    class Failed(
        val request: AnalyticsRequest,
    ) : AnalyticsState

    class Ready(
        val request: AnalyticsRequest,
        val current: AnalyticsPeriod,
        val previous: AnalyticsPeriod?,
    ) : AnalyticsState
}

private suspend fun calculatePeriod(
    request: AnalyticsRequest,
    first: LocalDate,
): AnalyticsPeriod {
    val next = request.period.move(first, 1)
    val starts =
        first.atStartOfDay(request.zone).toInstant().toEpochMilli() until
            next.atStartOfDay(request.zone).toInstant().toEpochMilli()
    val context = currentCoroutineContext()
    val days = dailyTotals(request.history, request.zone, request.exercise, starts) { context.ensureActive() }
    context.ensureActive()
    return AnalyticsPeriod(days.series(first, next))
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<AnalyticsRequest?>.analytics(
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    calculate: suspend (AnalyticsRequest, LocalDate) -> AnalyticsPeriod = ::calculatePeriod,
): Flow<AnalyticsState> =
    transformLatest { request ->
        emit(AnalyticsState.Loading)
        if (request == null) return@transformLatest
        val result =
            try {
                withContext(dispatcher) {
                    supervisorScope {
                        val current = async { calculate(request, request.first) }
                        val previous = async { calculate(request, request.prior) }
                        val period = current.await()
                        val comparison =
                            try {
                                previous.await()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                null
                            }
                        AnalyticsState.Ready(request, period, comparison)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                AnalyticsState.Failed(request)
            }
        emit(result)
    }

internal class AnalyticsViewModel : ViewModel() {
    private val requests = MutableStateFlow<AnalyticsRequest?>(null)
    val state =
        requests.analytics().stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
            AnalyticsState.Loading,
        )

    fun submit(request: AnalyticsRequest?) {
        requests.value = request
    }
}
