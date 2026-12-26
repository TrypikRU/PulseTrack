package com.example.pulsetrack

import android.content.Context
import androidx.room.Room
import com.example.pulsetrack.workout.RoomWorkoutStore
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
    fun provideWorkouts(@ApplicationContext context: Context): WorkoutStore =
        RoomWorkoutStore(Room.databaseBuilder(context, WorkoutDatabase::class.java, "training.db").build())
}
