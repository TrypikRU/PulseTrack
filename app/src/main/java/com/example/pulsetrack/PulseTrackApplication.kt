package com.example.pulsetrack

import android.app.Application
import com.example.pulsetrack.sync.SyncEngine
import com.example.pulsetrack.workout.RoomWorkoutStore
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PulseTrackApplication : Application() {
    @Inject lateinit var engine: SyncEngine

    @Inject lateinit var workouts: RoomWorkoutStore

    @Inject lateinit var watch: PhoneWatchBridge

    override fun onCreate() {
        super.onCreate()
        observeSync(this, engine)
        watch.start()
        AlertScheduler.start(this)
        observeWidget(this)
    }
}
