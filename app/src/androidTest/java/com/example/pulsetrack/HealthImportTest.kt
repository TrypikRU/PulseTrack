package com.example.pulsetrack

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pulsetrack.health.Access
import com.example.pulsetrack.health.ActivityKind
import com.example.pulsetrack.health.Availability
import com.example.pulsetrack.health.HealthDatabase
import com.example.pulsetrack.health.HealthRepository
import com.example.pulsetrack.health.HealthSource
import com.example.pulsetrack.health.LocalSession
import com.example.pulsetrack.health.Metric
import com.example.pulsetrack.health.Pulse
import com.example.pulsetrack.health.Reading
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HealthImportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, HealthDatabase::class.java).build()
    private val now = 1800000000000L
    private val local = LocalSession("w", "План", now - 900000, now)
    private var granted = setOf(Metric.SESSION, Metric.HEART)
    private var failure = false
    private var records =
        listOf(
            Reading(
                "s",
                Metric.SESSION,
                "com.sec.android.app.shealth",
                "Часы",
                local.start,
                now,
                0,
                title = "Зал",
                activity = ActivityKind.STRENGTH,
            ),
            Reading(
                "p",
                Metric.HEART,
                "com.sec.android.app.shealth",
                "Часы",
                local.start,
                now,
                0,
                samples = List(9000) { Pulse(local.start + it * 100L, 80 + it % 50) },
            ),
        )
    private val source =
        object : HealthSource {
            override suspend fun access() = Access(Availability.READY, granted)

            override suspend fun read(
                metric: Metric,
                from: Long,
                until: Long,
            ): List<Reading> {
                if (failure && metric == Metric.HEART) throw SecurityException()
                return records.filter { it.metric == metric }
            }
        }
    private val repo = HealthRepository(db, source)

    private suspend fun all(demo: Boolean = false) =
        repo
            .observe(
                demo,
                if (demo) Access(Availability.READY, Metric.entries.toSet()) else source.access(),
                flowOf(listOf(local)),
            ).first()

    @After fun close() = db.close()

    @Test fun upgradePreservesImportedRecordsAndExistingLinks() =
        runBlocking {
            val file = "health-test-${UUID.randomUUID()}.db"
            val path = "${HealthDatabase::class.java.name}/1.json"
            val schema =
                InstrumentationRegistry
                    .getInstrumentation()
                    .context.assets
                    .open(path)
                    .bufferedReader()
                    .use { JSONObject(it.readText()) }
            val tables = schema.getJSONObject("database").getJSONArray("entities")
            try {
                context.openOrCreateDatabase(file, 0, null).use { sql ->
                    for (i in 0 until tables.length()) {
                        val table = tables.getJSONObject(i)

                        fun create(item: JSONObject) {
                            sql.execSQL(
                                item.getString("createSql").replace($$"${TABLE_NAME}", table.getString("tableName")),
                            )
                        }
                        create(table)
                        val indices = table.optJSONArray("indices") ?: continue
                        for (j in 0 until indices.length()) create(indices.getJSONObject(j))
                    }
                    sql.execSQL(
                        """INSERT INTO health_records VALUES
                    (0,0,'s','SESSION','com.sec.android.app.shealth',NULL,1,2,NULL,0,'',1,X''),
                    (0,0,'t','SESSION','com.sec.android.app.shealth',NULL,2,3,NULL,0,'',0,X'')""",
                    )
                    sql.execSQL("INSERT INTO health_links VALUES (0,'s','w','com.sec.android.app.shealth')")
                    sql.execSQL("INSERT INTO health_sources VALUES (0,'SESSION',42)")
                    sql.version = 1
                }
                val upgraded =
                    Room
                        .databaseBuilder(context, HealthDatabase::class.java, file)
                        .addMigrations(HealthDatabase.MIGRATION_1_2)
                        .build()
                try {
                    val state =
                        HealthRepository(
                            upgraded,
                            source,
                        ).observe(false, source.access(), flowOf(listOf(local))).first()
                    assertEquals(42L, state.lastImport)
                    assertEquals(2, state.sessions.size)
                    val known = state.sessions.single { it.record.id == "s" }
                    assertEquals(ActivityKind.STRENGTH, known.record.activity)
                    assertEquals(local, known.linked)
                    assertEquals(
                        ActivityKind.UNKNOWN,
                        state.sessions
                            .single { it.record.id == "t" }
                            .record.activity,
                    )
                } finally {
                    upgraded.close()
                }
            } finally {
                context.deleteDatabase(file)
            }
        }

    @Test fun manualLinkSurvivesReimportAndCannotBeReassignedImplicitly() =
        runBlocking {
            val first = records.first().copy(activity = ActivityKind.OTHER, start = now - 4000000, end = now - 3000000)
            val second = records.first().copy(id = "s2", activity = ActivityKind.GENERAL)
            records = listOf(first, second)
            repo.import(false, null, now)
            assertTrue(
                all()
                    .sessions
                    .single { it.record.id == first.id }
                    .suggestions
                    .isEmpty(),
            )
            repo.link(false, first, local)
            repo.import(false, null, now)
            assertTrue(all().available.isEmpty())
            assertTrue(runCatching { repo.link(false, second, local) }.isFailure)
            assertEquals(
                first.id,
                all()
                    .sessions
                    .single { it.linked == local }
                    .record.id,
            )
            repo.link(false, first, null)
            assertEquals(local, all().available.single())
        }

    @Test fun repeatEditRevokeRestoreAndDelete() =
        runBlocking {
            repeat(2) { repo.import(false, null, now) }
            val session = all().sessions.single()
            assertEquals(9000, session.indicators.pulse.size)
            assertEquals(local, session.suggestions.single().local)
            repo.link(false, session.record, local)
            records = listOf(records.first().copy(title = "После правки"))
            failure = true
            assertEquals(setOf(Metric.HEART), repo.import(false, null, now).failed)
            val edited = all().sessions.single()
            assertEquals("После правки", edited.record.title)
            assertEquals(local, edited.linked)
            assertEquals(9000, edited.indicators.pulse.size)
            granted = emptySet()
            repo.import(false, null, now)
            assertTrue(all().sessions.isEmpty())
            granted = setOf(Metric.SESSION, Metric.HEART)
            assertEquals(local, all().sessions.single().linked)
            failure = false
            records = emptyList()
            repo.import(false, null, now)
            assertTrue(all().counts.isEmpty())
            records = listOf(session.record)
            repo.import(false, null, now)
            assertNull(all().sessions.single().linked)
        }

    @Test fun demoIsIsolatedAndChangedSourceDetaches() =
        runBlocking {
            repo.import(false, null, now)
            repo.import(true, local, now)
            val original = all().sessions.single().record
            repo.link(false, original, local)
            val example = all(true).sessions.single()
            repo.link(true, example.record, local)
            assertEquals(local, all(true).sessions.single().linked)
            repo.link(true, example.record, null)
            assertNull(all(true).sessions.single().linked)
            repo.clear(true)
            assertNull(all(true).lastImport)
            assertEquals(local, all().sessions.single().linked)
            records = listOf(original.copy(origin = "another"))
            repo.import(false, null, now)
            assertNull(all().sessions.single().linked)
            assertTrue(
                all()
                    .sessions
                    .single()
                    .suggestions
                    .isEmpty(),
            )
        }
}
