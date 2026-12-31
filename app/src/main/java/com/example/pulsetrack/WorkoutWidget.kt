package com.example.pulsetrack

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.pulsetrack.workout.TrainingData
import com.example.pulsetrack.workout.completedSets
import com.example.pulsetrack.workout.totalSets
import com.example.pulsetrack.workout.ui.weeklyWorkoutGoal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

internal data class WidgetSummary(
    val title: String,
    val detail: String,
    val count: Int,
    val active: Boolean,
)

internal fun TrainingData.widgetSummary(
    plan: ReminderPlan,
    now: ZonedDateTime,
): WidgetSummary {
    val monday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val start = monday.atStartOfDay(now.zone).toInstant().toEpochMilli()
    val week = start..now.toInstant().toEpochMilli()
    val count = history.count { it.finishedAt != null && (it.startedAt ?: return@count false) in week }
    val next = plan.nextReminder(now)
    val session = current
    val active = session?.startedAt != null
    val date = next?.format(DateTimeFormatter.ofPattern("EEE, d MMM · HH:mm", Locale.forLanguageTag("ru")))
    val title =
        when {
            active -> "Тренировка идёт"
            date != null -> date
            session != null -> "План готов"
            else -> "Нет расписания"
        }
    val detail =
        when {
            active -> "Подходы · ${session.completedSets} из ${session.totalSets}"
            session != null -> "В плане упражнений · ${session.lifts.size}"
            date != null -> "Ближайшая тренировка"
            else -> "Задайте дни в настройках"
        }
    return WidgetSummary(title, detail, count, active)
}

class WorkoutWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = WorkoutWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        installed.value = true
    }

    override fun onDisabled(context: Context) {
        installed.value = false
        super.onDisabled(context)
    }
}

class WorkoutWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(150.dp, 100.dp), DpSize(230.dp, 140.dp)))

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val app = context.applicationContext as PulseTrackApplication
        val summary =
            app.workouts.data
                .first()
                .widgetSummary(app.reminderPlan(), ZonedDateTime.now())
        provideContent { WidgetBody(summary) }
    }
}

private fun Color.widgetColor() = ColorProvider(day = this, night = this)

@Composable
private fun WidgetBody(summary: WidgetSummary) {
    val large = LocalSize.current.height >= 140.dp
    val mint = Color(0xFF80F5CB).widgetColor()
    val open =
        actionStartActivity(
            Intent(LocalContext.current, MainActivity::class.java)
                .setAction(OPEN_WORKOUTS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    Column(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(Color(0xFF102B2B))
            .cornerRadius(22.dp)
            .clickable(open)
            .padding(if (large) 14.dp else 9.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        if (large) Text("PulseTrack", style = TextStyle(color = mint, fontWeight = FontWeight.Bold, fontSize = 13.sp))
        Text(
            summary.title,
            style =
                TextStyle(
                    color = Color.White.widgetColor(),
                    fontSize = if (large) 18.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
            maxLines = 1,
        )
        if (large) Text(summary.detail, style = TextStyle(color = Color(0xFFB7CFCD).widgetColor(), fontSize = 13.sp))
        val goal = LocalContext.current.weeklyWorkoutGoal()
        Text("За неделю · ${summary.count} из $goal", style = TextStyle(color = mint, fontSize = 13.sp))
        Spacer(GlanceModifier.height(5.dp))
        Box(
            GlanceModifier
                .fillMaxWidth()
                .background(Color(0xFF80F5CB))
                .cornerRadius(18.dp)
                .clickable(open)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (summary.active) "Открыть тренировку" else "К тренировкам",
                style =
                    TextStyle(
                        color = Color(0xFF102B2B).widgetColor(),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
            )
        }
    }
}

private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
private val installed = MutableStateFlow(false)

internal fun refreshWidget(context: Context) {
    if (context.applicationContext is PulseTrackApplication) changes.tryEmit(Unit)
}

internal fun observeWidget(app: PulseTrackApplication) {
    widgetScope.launch {
        val manager = AppWidgetManager.getInstance(app)
        val provider = ComponentName(app, WorkoutWidgetReceiver::class.java)
        val updates =
            app.workouts.data
                .map {
                    it.widgetSummary(app.reminderPlan(), ZonedDateTime.now())
                }.distinctUntilChanged()
        installed.value = manager.getAppWidgetIds(provider).isNotEmpty()
        installed.collectLatest { enabled ->
            if (!enabled) return@collectLatest
            merge(updates, changes).conflate().collect {
                WorkoutWidget().updateAll(app)
                delay(500.milliseconds)
            }
        }
    }
}
