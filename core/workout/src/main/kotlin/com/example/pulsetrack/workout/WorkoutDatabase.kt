package com.example.pulsetrack.workout

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "exercises")
internal data class ExerciseRow(
    @PrimaryKey val id: String,
    val name: String,
    val muscle: String,
    val equipment: String,
    val favorite: Boolean,
    val custom: Boolean,
)

internal enum class WorkoutKind { CURRENT, TEMPLATE, HISTORY }

internal data class ExerciseName(
    val id: String,
    val name: String,
)

@Entity(tableName = "workouts")
internal data class WorkoutRow(
    @PrimaryKey val id: String,
    val kind: WorkoutKind,
    val name: String,
    val startedAt: Long?,
    val finishedAt: Long?,
    val restUntil: Long?,
    val restSetId: String?,
)

@Entity(
    tableName = "lifts",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutRow::class,
            parentColumns = ["id"],
            childColumns = ["workoutId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseRow::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
        ),
    ],
    indices = [
        Index(value = ["workoutId", "position"], unique = true),
        Index(value = ["exerciseId"]),
    ],
)
internal data class LiftRow(
    @PrimaryKey val id: String,
    val workoutId: String,
    val position: Int,
    val exerciseId: String,
    val restSeconds: Int,
)

@Entity(
    tableName = "lift_sets",
    foreignKeys = [
        ForeignKey(
            entity = LiftRow::class,
            parentColumns = ["id"],
            childColumns = ["liftId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["liftId", "position"], unique = true)],
)
internal data class SetRow(
    @PrimaryKey val id: String,
    val liftId: String,
    val position: Int,
    val reps: Int,
    val kg: Double,
    val done: Boolean,
)

internal interface WorkoutQueries {
    @Query("SELECT * FROM exercises ORDER BY name, id")
    suspend fun exercises(): List<ExerciseRow>

    @Query("SELECT * FROM workouts ORDER BY finishedAt DESC, name, id")
    suspend fun workouts(): List<WorkoutRow>

    @Query("SELECT * FROM lifts ORDER BY workoutId, position")
    suspend fun lifts(): List<LiftRow>

    @Query("SELECT * FROM lift_sets ORDER BY liftId, position")
    suspend fun sets(): List<SetRow>

    // Keep a second row to detect a violated single-current-workout invariant.
    @Query("SELECT * FROM workouts WHERE kind = 'CURRENT' LIMIT 2")
    suspend fun currentRows(): List<WorkoutRow>

    @Query("SELECT * FROM workouts WHERE kind = 'HISTORY' ORDER BY finishedAt DESC, name, id LIMIT 1")
    suspend fun latestHistory(): WorkoutRow?

    @Query(
        """SELECT id, name FROM exercises
           WHERE id IN (SELECT exerciseId FROM lifts WHERE workoutId IN (:workoutIds))
           ORDER BY name, id""",
    )
    suspend fun exerciseNames(workoutIds: List<String>): List<ExerciseName>

    @Query("SELECT * FROM lifts WHERE workoutId = :id ORDER BY position")
    suspend fun workoutLifts(id: String): List<LiftRow>

    @Query(
        """SELECT s.* FROM lifts AS l JOIN lift_sets AS s ON s.liftId = l.id
           WHERE l.workoutId = :id ORDER BY l.position, s.position""",
    )
    suspend fun workoutSets(id: String): List<SetRow>
}

@Dao
internal interface WorkoutDao : WorkoutQueries {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun seed(rows: List<ExerciseRow>)

    @Upsert
    suspend fun saveExercise(row: ExerciseRow)

    @Query("DELETE FROM workouts WHERE kind = 'CURRENT'")
    suspend fun discardCurrent()

    @Query("DELETE FROM workouts WHERE id = :id AND kind = :kind")
    suspend fun deleteWorkout(
        id: String,
        kind: WorkoutKind,
    )

    @Insert
    suspend fun insertWorkout(row: WorkoutRow)

    @Insert
    suspend fun insertLifts(rows: List<LiftRow>)

    @Insert
    suspend fun insertSets(rows: List<SetRow>)
}

@Database(
    entities = [
        ExerciseRow::class, WorkoutRow::class, LiftRow::class, SetRow::class,
        SyncOperation::class, SyncMetadata::class, ReceiptRow::class, PointRow::class, CancellationRow::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class WorkoutDatabase : RoomDatabase() {
    internal abstract fun workoutDao(): WorkoutDao

    internal abstract fun syncDao(): SyncDao

    internal abstract fun watchDao(): WatchDao

    companion object {
        private const val WATCH_SCHEMA = 3
        private const val DEFERRED_SCHEMA = 4
        private const val CANCELLATIONS_SCHEMA = 5
        val MIGRATION_4_5 =
            object : Migration(DEFERRED_SCHEMA, CANCELLATIONS_SCHEMA) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE watch_cancellations (workoutId TEXT NOT NULL PRIMARY KEY)")
                }
            }

        val MIGRATION_3_4 =
            object : Migration(WATCH_SCHEMA, DEFERRED_SCHEMA) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE sync_operations ADD COLUMN deferred INTEGER NOT NULL DEFAULT 0")
                }
            }

        val MIGRATION_2_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE watch_receipts (id TEXT NOT NULL PRIMARY KEY, warning TEXT)")
                    db.execSQL(
                        "CREATE TABLE watch_points (workoutId TEXT NOT NULL, time INTEGER NOT NULL, " +
                            "bpm INTEGER NOT NULL, PRIMARY KEY(workoutId, time))",
                    )
                }
            }

        val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """CREATE TABLE sync_operations (
                        kind TEXT NOT NULL, id TEXT NOT NULL, version INTEGER NOT NULL,
                        dirty INTEGER NOT NULL, payload TEXT, operationId TEXT, sentPayload TEXT,
                        conflicted INTEGER NOT NULL, remote TEXT, PRIMARY KEY(kind, id))""",
                    )
                    db.execSQL(
                        """CREATE TABLE sync_metadata (
                        id INTEGER NOT NULL PRIMARY KEY, accountId TEXT, cursor INTEGER NOT NULL,
                        lastSuccess INTEGER, revision INTEGER NOT NULL)""",
                    )
                }
            }
    }
}
