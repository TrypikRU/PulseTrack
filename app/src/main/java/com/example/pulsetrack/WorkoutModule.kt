package com.example.pulsetrack

import android.content.Context
import androidx.room.Room
import com.example.pulsetrack.health.AndroidHealthSource
import com.example.pulsetrack.health.HealthDatabase
import com.example.pulsetrack.health.HealthRepository
import com.example.pulsetrack.sync.SyncEngine
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.SyncStore
import com.example.pulsetrack.workout.WorkoutDatabase
import com.example.pulsetrack.workout.WorkoutStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WorkoutModule {
    @Provides
    @Singleton
    fun health(
        @ApplicationContext context: Context,
    ): HealthRepository =
        HealthRepository(
            Room
                .databaseBuilder(context, HealthDatabase::class.java, "health.db")
                .addMigrations(HealthDatabase.MIGRATION_1_2)
                .build(),
            AndroidHealthSource(context),
        )

    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): WorkoutDatabase =
        Room
            .databaseBuilder(context, WorkoutDatabase::class.java, "training.db")
            .addMigrations(
                WorkoutDatabase.MIGRATION_1_2,
                WorkoutDatabase.MIGRATION_2_3,
                WorkoutDatabase.MIGRATION_3_4,
                WorkoutDatabase.MIGRATION_4_5,
            ).build()

    @Provides
    @Singleton
    fun roomWorkouts(db: WorkoutDatabase) = RoomWorkoutStore(db)

    @Provides
    fun provideWorkouts(store: RoomWorkoutStore): WorkoutStore = store

    @Provides
    @Singleton
    fun sync(
        @ApplicationContext context: Context,
        db: WorkoutDatabase,
    ): SyncEngine = SyncEngine.create(context, SyncStore(db))
}
