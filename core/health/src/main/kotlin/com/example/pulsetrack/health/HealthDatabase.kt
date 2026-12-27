package com.example.pulsetrack.health

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "health_records", primaryKeys = ["demo", "metric", "id", "part"])
internal data class StoredReading(
    val demo: Boolean,
    val part: Int,
    @Embedded val data: Reading,
)

// Bound the size of each SQLite row even for densely sampled heart rate records.
internal class PulseCodec {
    @TypeConverter
    fun encode(samples: List<Pulse>): ByteArray {
        val bytes = ByteBuffer.allocate(samples.size * 12)
        for ((time, bpm) in samples) bytes.putLong(time).putInt(bpm)
        return bytes.array()
    }

    @TypeConverter
    fun decode(bytes: ByteArray): List<Pulse> {
        val input = ByteBuffer.wrap(bytes)
        return List(bytes.size / 12) { Pulse(input.long, input.int) }
    }
}

@Entity(tableName = "health_sources", primaryKeys = ["demo", "metric"])
internal data class ImportedAt(val demo: Boolean, val metric: Metric, val time: Long)

@Entity(
    tableName = "health_links", primaryKeys = ["demo", "sessionId"],
    indices = [Index(value = ["demo", "workoutId"], unique = true)],
)
internal data class Link(val demo: Boolean, val sessionId: String, val workoutId: String, val origin: String)

@Dao
internal interface HealthDao {
    @Query("SELECT * FROM health_records WHERE demo=:demo AND metric IN (:allowed) ORDER BY metric, id, part")
    suspend fun records(demo: Boolean, allowed: List<Metric>): List<StoredReading>

    @Query("DELETE FROM health_records WHERE demo=:demo AND metric=:metric")
    suspend fun remove(demo: Boolean, metric: Metric)

    @Insert
    suspend fun insert(rows: List<StoredReading>)

    @Upsert
    suspend fun stamp(info: ImportedAt)

    @Query("SELECT * FROM health_sources WHERE demo=:demo")
    suspend fun stamps(demo: Boolean): List<ImportedAt>

    @Query("DELETE FROM health_sources WHERE demo=:demo")
    suspend fun reset(demo: Boolean)

    @Query("SELECT * FROM health_links WHERE demo=:demo")
    suspend fun links(demo: Boolean): List<Link>

    @Insert
    suspend fun link(link: Link)

    @Query("DELETE FROM health_links WHERE demo=:demo AND sessionId=:session")
    suspend fun unlink(demo: Boolean, session: String)

    @Query("SELECT * FROM health_records WHERE demo=:demo AND metric='SESSION' AND id=:session AND part=0")
    suspend fun session(demo: Boolean, session: String): StoredReading?

    @Query("DELETE FROM health_links WHERE demo=:demo")
    suspend fun unlinkAll(demo: Boolean)
}

@Database(entities = [StoredReading::class, ImportedAt::class, Link::class], version = 2)
@TypeConverters(PulseCodec::class)
abstract class HealthDatabase : RoomDatabase() {
    internal abstract fun healthDao(): HealthDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE health_records ADD COLUMN activity TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("UPDATE health_records SET activity='STRENGTH' WHERE strength=1")
                db.execSQL("ALTER TABLE health_records DROP COLUMN strength")
            }
        }
    }
}

internal data class Snapshot(
    val records: List<Reading>,
    val links: List<Link>,
    val stamps: List<ImportedAt>,
)

internal class HealthStore(private val db: HealthDatabase) {
    private val dao = db.healthDao()

    fun observe(demo: Boolean, allowed: Set<Metric>): Flow<Snapshot> = db.invalidationTracker
        .createFlow("health_sources", "health_links")
        .map {
            db.withTransaction {
                val rows = if (allowed.isEmpty()) emptyList() else dao.records(demo, allowed.toList())
                val records = buildList<Reading> {
                    for (row in rows) {
                        if (row.part == 0) add(row.data)
                        else this[lastIndex] = last().copy(samples = last().samples + row.data.samples)
                    }
                }
                Snapshot(records, dao.links(demo), dao.stamps(demo))
            }
        }

    // Only fully read types are replaced. Empty successful snapshots propagate deletions.
    suspend fun replace(demo: Boolean, snapshots: Map<Metric, List<Reading>>, now: Long) = db.withTransaction {
        for ((metric, readings) in snapshots) {
            val unique = readings.associateBy { it.id }
            dao.remove(demo, metric)
            for (batch in unique.values.chunked(500)) {
                dao.insert(batch.flatMap { record ->
                    require(record.metric == metric && record.id.isNotBlank())
                    if (record.samples.size <= 8192) listOf(StoredReading(demo, 0, record))
                    else record.samples.chunked(8192).mapIndexed { index, samples ->
                        StoredReading(demo, index, record.copy(samples = samples))
                    }
                })
            }
            if (metric == Metric.SESSION) {
                for (link in dao.links(demo)) {
                    val session = unique[link.sessionId]
                    if (session?.origin != link.origin) dao.unlink(demo, link.sessionId)
                }
            }
            dao.stamp(ImportedAt(demo, metric, now))
        }
    }

    suspend fun link(demo: Boolean, record: Reading, workoutId: String?) = db.withTransaction {
        check(dao.session(demo, record.id)?.data == record)
        if (workoutId == null) dao.unlink(demo, record.id)
        else dao.link(Link(demo, record.id, workoutId, record.origin))
    }

    suspend fun clear(demo: Boolean) = db.withTransaction {
        for (metric in Metric.entries) dao.remove(demo, metric)
        dao.unlinkAll(demo)
        dao.reset(demo)
    }
}
