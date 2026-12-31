package com.example.pulsetrack.health

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.ZoneOffset
import kotlin.reflect.KClass

class AndroidHealthSource(
    context: Context,
) : HealthSource {
    private val app = context.applicationContext
    private val client by lazy { HealthConnectClient.getOrCreate(app) }

    override suspend fun access(): Access =
        when (HealthConnectClient.getSdkStatus(app)) {
            HealthConnectClient.SDK_AVAILABLE -> {
                val granted = client.permissionController.getGrantedPermissions()
                Access(Availability.READY, Metric.entries.filterTo(mutableSetOf()) { it.permission in granted })
            }
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Access(Availability.UPDATE)
            else -> Access(Availability.UNAVAILABLE)
        }

    override suspend fun read(
        metric: Metric,
        from: Long,
        until: Long,
    ): List<Reading> {
        require(from < until)
        val access = access()
        check(access.availability == Availability.READY)
        if (metric !in access.granted) throw SecurityException("Health Connect read access denied")

        val range = TimeRangeFilter.between(Instant.ofEpochMilli(from), Instant.ofEpochMilli(until))
        val result = mutableListOf<Reading>()
        var token: String? = null
        // Return only a complete snapshot. A failed page must never imply deletions.
        do {
            val page =
                client.readRecords(
                    ReadRecordsRequest(
                        recordType = metric.recordType,
                        timeRangeFilter = range,
                        dataOriginFilter = setOf(samsungHealth),
                        pageToken = token,
                    ),
                )
            for (record in page.records) {
                if (record.metadata.dataOrigin == samsungHealth) result += record.toReading(metric)
            }
            token = page.pageToken
        } while (token != null)
        return result
    }

    companion object {
        private val samsungHealth = DataOrigin(SAMSUNG)

        fun permissions(metrics: Set<Metric>): Set<String> = metrics.mapTo(mutableSetOf()) { it.permission }

        fun contract(): ActivityResultContract<Set<String>, Set<String>> =
            PermissionController.createRequestPermissionResultContract()

        fun settings(): Intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
    }
}

private val Metric.recordType: KClass<out Record>
    get() =
        when (this) {
            Metric.SESSION -> ExerciseSessionRecord::class
            Metric.HEART -> HeartRateRecord::class
            Metric.STEPS -> StepsRecord::class
            Metric.ACTIVE -> ActiveCaloriesBurnedRecord::class
            Metric.TOTAL -> TotalCaloriesBurnedRecord::class
        }

private val Metric.permission: String
    get() = HealthPermission.getReadPermission(recordType)

private fun Record.toReading(metric: Metric): Reading {
    fun reading(
        start: Instant,
        end: Instant,
        offset: ZoneOffset?,
        value: Double = 0.0,
    ) = Reading(
        id = metadata.id,
        metric = metric,
        origin = metadata.dataOrigin.packageName,
        device = metadata.device?.description(),
        start = start.toEpochMilli(),
        end = end.toEpochMilli(),
        offsetSeconds = offset?.totalSeconds,
        value = value,
    )

    return when (this) {
        is ExerciseSessionRecord ->
            reading(startTime, endTime, startZoneOffset).copy(
                title = title.orEmpty(),
                activity =
                    when (exerciseType) {
                        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
                        -> ActivityKind.STRENGTH
                        ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
                        ExerciseSessionRecord.EXERCISE_TYPE_EXERCISE_CLASS,
                        -> ActivityKind.GENERAL
                        else -> ActivityKind.OTHER
                    },
            )
        is HeartRateRecord ->
            reading(startTime, endTime, startZoneOffset).copy(
                samples = samples.map { Pulse(it.time.toEpochMilli(), it.beatsPerMinute.toInt()) },
            )
        is StepsRecord -> reading(startTime, endTime, startZoneOffset, count.toDouble())
        is ActiveCaloriesBurnedRecord -> reading(startTime, endTime, startZoneOffset, energy.inKilocalories)
        is TotalCaloriesBurnedRecord -> reading(startTime, endTime, startZoneOffset, energy.inKilocalories)
        else -> error("Unexpected Health Connect record type")
    }
}

private fun Device.description(): String? {
    val typeName =
        when (type) {
            Device.TYPE_WATCH -> "Часы"
            Device.TYPE_PHONE -> "Телефон"
            Device.TYPE_FITNESS_BAND -> "Фитнес-браслет"
            Device.TYPE_CHEST_STRAP -> "Нагрудный датчик"
            Device.TYPE_RING -> "Кольцо"
            else -> null
        }
    return listOfNotNull(typeName, manufacturer, model).joinToString(" ").trim().ifBlank { null }
}
