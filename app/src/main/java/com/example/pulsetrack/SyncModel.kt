package com.example.pulsetrack

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetrack.sync.SyncEngine
import com.example.pulsetrack.workout.SyncConflict
import kotlinx.coroutines.launch

internal class SyncModel(
    private val engine: SyncEngine,
) : ViewModel() {
    val status = engine.status
    val queue = engine.queue

    fun connect(password: String) =
        viewModelScope.launch {
            if (engine.connect(password) == null) engine.sync()
        }

    fun sync() = viewModelScope.launch { engine.sync() }

    fun disconnect() = viewModelScope.launch { engine.disconnect() }

    fun resolve(
        conflict: SyncConflict,
        local: Boolean,
    ) = viewModelScope.launch {
        if (engine.resolve(conflict, local) == null) engine.sync()
    }
}
