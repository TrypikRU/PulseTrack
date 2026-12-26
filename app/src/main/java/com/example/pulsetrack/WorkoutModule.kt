package com.example.pulsetrack

import android.content.Context
import androidx.room.Room
import com.example.pulsetrack.workout.RoomWorkoutStore
import com.example.pulsetrack.workout.WorkoutDatabase
import com.example.pulsetrack.workout.WorkoutStore
import com.example.pulsetrack.workout.SyncStore
import com.example.pulsetrack.sync.SyncEngine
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
    fun database(@ApplicationContext context: Context): WorkoutDatabase =
        Room.databaseBuilder(context, WorkoutDatabase::class.java, "training.db")
            .addMigrations(WorkoutDatabase.MIGRATION_1_2)
            .build()

    @Provides
    @Singleton
    fun provideWorkouts(db: WorkoutDatabase): WorkoutStore = RoomWorkoutStore(db)

    @Provides
    @Singleton
    fun sync(@ApplicationContext context: Context, db: WorkoutDatabase): SyncEngine =
        SyncEngine.create(context, SyncStore(db))
}
