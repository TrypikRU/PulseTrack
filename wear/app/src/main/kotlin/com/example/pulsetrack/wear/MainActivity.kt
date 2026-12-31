package com.example.pulsetrack.wear

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val controller = (application as WearApp).controller
        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            val active = state.workout?.takeIf { it.startedAt != null && it.finishedAt == null }?.id
            val permissions =
                rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    ExerciseService.reconcile(this, active)
                }

            fun request() {
                val missing =
                    ExerciseService.permissions().filter {
                        checkSelfPermission(it) !=
                            PackageManager.PERMISSION_GRANTED
                    }
                if (missing.isEmpty()) {
                    ExerciseService.reconcile(this, active)
                } else {
                    permissions.launch(missing.toTypedArray())
                }
            }
            LifecycleResumeEffect(active) {
                controller.retry()
                ExerciseService.reconcile(this@MainActivity, active)
                onPauseOrDispose { }
            }
            val actions =
                remember(controller, active, permissions) {
                    WatchActions(
                        start = {
                            controller.start()
                            request()
                        },
                        controller::complete,
                        controller::skip,
                        controller::finish,
                        controller::dismiss,
                        ::request,
                        controller::retry,
                    )
                }
            WatchScreen(state, actions)
        }
    }
}
