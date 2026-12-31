package com.example.pulsetrack.health

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.ZoneId

private const val IMPORT_DAYS = 30
private const val DEMO_SAMPLES = 48

data class ImportResult(
    val access: Access,
    val failed: Set<Metric>,
    val count: Int,
)

class HealthRepository(
    db: HealthDatabase,
    private val source: HealthSource,
) {
    private val store = HealthStore(db)

    suspend fun access() = withContext(Dispatchers.IO) { source.access() }

    fun observe(
        demo: Boolean,
        access: Access,
        history: Flow<List<LocalSession>>,
    ): Flow<HealthState> =
        combine(store.observe(demo, access.granted), history) { snapshot, workouts ->
            snapshot.summary(demo, access, workouts, ZoneId.systemDefault())
        }.flowOn(Dispatchers.Default)

    suspend fun import(
        demo: Boolean,
        local: LocalSession?,
        now: Long = System.currentTimeMillis(),
    ): ImportResult =
        withContext(Dispatchers.IO) {
            val provider = if (demo) DemoSource(local) else source
            val access = provider.access()
            val from = now - Duration.ofDays(IMPORT_DAYS.toLong()).toMillis()
            val snapshots = fetch(provider, access.granted, from, now)
            val checked = provider.access()
            val accepted = snapshots.filterKeys { it in checked.granted }
            store.replace(demo, accepted, now)
            ImportResult(checked, access.granted - accepted.keys, accepted.values.sumOf { it.size })
        }

    suspend fun link(
        demo: Boolean,
        record: Reading,
        workout: LocalSession?,
    ) {
        require(workout == null || (record.canLink(demo) && workout.end > workout.start))
        store.link(demo, record, workout?.id)
    }

    suspend fun clear(demo: Boolean) = store.clear(demo)
}

internal suspend fun fetch(
    provider: HealthSource,
    granted: Set<Metric>,
    from: Long,
    until: Long,
): Map<Metric, List<Reading>> =
    coroutineScope {
        granted
            .map { metric ->
                async {
                    try {
                        metric to provider.read(metric, from, until).distinctBy { it.id }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null // A failed type must keep its last complete snapshot.
                    }
                }
            }.awaitAll()
            .filterNotNull()
            .toMap()
    }

// Fixed synthetic readings include a gap to exercise chart rendering.
@Suppress("MagicNumber")
internal class DemoSource(
    private val local: LocalSession?,
) : HealthSource {
    override suspend fun access() = Access(Availability.READY, Metric.entries.toSet())

    override suspend fun read(
        metric: Metric,
        from: Long,
        until: Long,
    ): List<Reading> {
        val recent = local?.takeIf { it.start >= from && it.end <= until && it.end > it.start }
        val end = recent?.end ?: (until - Duration.ofMinutes(1).toMillis())
        val start = recent?.start ?: (end - Duration.ofMinutes(45).toMillis())
        val id = "demo-" + (recent?.id ?: "example")
        val row = Reading("$id-$metric", metric, DEMO, "Демо-часы", start, end, null)
        return listOf(
            when (metric) {
                Metric.SESSION -> row.copy(title = "Силовая · демо", activity = ActivityKind.STRENGTH)
                Metric.HEART ->
                    row.copy(
                        samples =
                            List(DEMO_SAMPLES) { index ->
                                Pulse(start + index * (end - start) / DEMO_SAMPLES, 88 + (index * 17 % 42) + index / 3)
                            }.filterIndexed { index, _ -> index !in 18..26 },
                    )
                Metric.ACTIVE -> row.copy(value = 185.0)
                Metric.TOTAL -> row.copy(value = 244.0)
                Metric.STEPS -> row.copy(value = 940.0)
            },
        )
    }
}
