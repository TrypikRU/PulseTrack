package com.example.pulsetrack.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.launch

internal val Mint = Color(0xFF80F5CB)
internal val Rose = Color(0xFFFF9DA7)
private val Secondary = Color(0xFFB8C6C4)
internal val Surface = Color(0xFF202C2B)

@Composable
internal fun Connection(connected: Boolean) {
    if (connected) Caption("Телефон на связи", Mint) else Caption("Без связи с телефоном")
}

@Composable
internal fun SyncStatus(
    state: WatchState,
    retry: () -> Unit,
) {
    state.conflict?.let { Caption(it, Rose) }
    if (state.pending > 0) {
        Caption("В очереди · ${state.pending}")
        Action("Повторить", "watchRetry", state.ready, Surface, retry)
    }
}

@Composable
internal fun SensorStatus(
    state: WatchState,
    permissions: () -> Unit,
) {
    if (state.sensor.isNotBlank()) Caption(state.sensor)
    Action("Разрешения", "watchPermissions", state.ready, Surface, permissions)
}

@Composable
internal fun WatchPage(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onRotaryScrollEvent {
                scope.launch { scroll.scrollBy(it.verticalScrollPixels) }
                true
            }.focusRequester(focus)
            .focusable()
            .verticalScroll(scroll)
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) { content() }
    LaunchedEffect(focus) { focus.requestFocus() }
}

@Composable
internal fun Action(
    title: String,
    tag: String,
    enabled: Boolean = true,
    color: Color = Mint,
    click: () -> Unit,
) {
    Button(
        onClick = click,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(.8f).heightIn(min = 48.dp).testTag(tag),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = color,
                contentColor = if (color == Surface) Color.White else Color.Black,
            ),
    ) {
        Text(
            title,
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontSize = 14.sp,
            lineHeight = 17.sp,
            maxLines = 2,
        )
    }
}

@Composable
internal fun Heading(value: String) {
    Text(
        value,
        Modifier.fillMaxWidth(.8f),
        color = Color.White,
        textAlign = TextAlign.Center,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 21.sp,
    )
}

@Composable
internal fun Caption(
    value: String,
    color: Color = Secondary,
    description: String? = null,
) {
    Text(
        value,
        Modifier.fillMaxWidth(.8f).semantics {
            if (description != null) contentDescription = description
        },
        color = color,
        textAlign = TextAlign.Center,
        fontSize = 14.sp,
        lineHeight = 17.sp,
    )
}
