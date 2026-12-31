package com.example.pulsetrack.wear

internal data class WatchActions(
    val start: () -> Unit,
    val complete: (String) -> Unit,
    val skip: () -> Unit,
    val finish: () -> Unit,
    val dismiss: () -> Unit,
    val permissions: () -> Unit,
    val retry: () -> Unit,
)
