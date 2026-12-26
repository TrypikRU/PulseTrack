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

@Dao
internal interface WorkoutDao {
    @Query("SELECT * FROM exercises ORDER BY name, id")
    suspend fun exercises(): List<ExerciseRow>

    @Query("SELECT * FROM workouts ORDER BY finishedAt DESC, name, id")
    suspend fun workouts(): List<WorkoutRow>

    @Query("SELECT * FROM lifts ORDER BY workoutId, position")
    suspend fun lifts(): List<LiftRow>

    @Query("SELECT * FROM lift_sets ORDER BY liftId, position")
    suspend fun sets(): List<SetRow>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun seed(rows: List<ExerciseRow>)

    @Upsert
    suspend fun saveExercise(row: ExerciseRow)

    @Query("DELETE FROM workouts WHERE kind = 'CURRENT'")
    suspend fun discardCurrent()

    @Query("DELETE FROM workouts WHERE kind = 'TEMPLATE' AND id = :id")
    suspend fun deleteTemplate(id: String)

    @Insert
    suspend fun insertWorkout(row: WorkoutRow)

    @Insert
    suspend fun insertLifts(rows: List<LiftRow>)

    @Insert
    suspend fun insertSets(rows: List<SetRow>)
}

@Database(
    entities = [ExerciseRow::class, WorkoutRow::class, LiftRow::class, SetRow::class],
    version = 1,
    exportSchema = true,
)
abstract class WorkoutDatabase : RoomDatabase() {
    internal abstract fun workoutDao(): WorkoutDao
}
