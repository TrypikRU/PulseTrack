package com.example.pulsetrack

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.pulsetrack.designsystem.PulseTrackTheme
import com.example.pulsetrack.health.HealthRepository
import com.example.pulsetrack.home.Section
import com.example.pulsetrack.home.SectionScreen
import com.example.pulsetrack.sync.SyncEngine
import com.example.pulsetrack.workout.WorkoutStore
import com.example.pulsetrack.workout.ui.KeyboardDismissal
import com.example.pulsetrack.workout.ui.ProfileSettings
import com.example.pulsetrack.workout.ui.TrainingOverview
import com.example.pulsetrack.workout.ui.WorkoutScreen
import com.example.pulsetrack.workout.ui.WorkoutViewModel
import com.example.pulsetrack.workout.ui.dismissKeyboardOnTap
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val openWorkouts = mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == OPEN_WORKOUTS) openWorkouts.value = true
    }

    @Inject lateinit var navigation: AppNavigation

    @Inject lateinit var store: WorkoutStore

    @Inject lateinit var sync: SyncEngine

    @Inject lateinit var healthRepository: HealthRepository

    @Inject lateinit var watch: PhoneWatchBridge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openWorkouts.value = intent.action == OPEN_WORKOUTS
        enableEdgeToEdge()
        setContent {
            val training = viewModel { WorkoutViewModel(store) }
            val data = training.data.collectAsStateWithLifecycle()
            val failed = training.failed.collectAsStateWithLifecycle()
            ReportDrawnWhen { data.value != null || failed.value }
            val health = viewModel { HealthModel(healthRepository, store) }
            LifecycleResumeEffect(health) {
                health.refresh()
                onPauseOrDispose { }
            }
            PulseTrackTheme {
                KeyboardDismissal {
                    val services =
                        remember(
                            navigation,
                            training,
                            sync,
                            health,
                            watch,
                        ) { AppServices(navigation, training, sync, health, watch) }
                    PulseTrackApp(services, openWorkouts.value) {
                        openWorkouts.value = false
                    }
                }
            }
        }
    }
}

private class AppServices(
    val navigation: AppNavigation,
    val training: WorkoutViewModel,
    val sync: SyncEngine,
    val health: HealthModel,
    val watch: PhoneWatchBridge,
)

@Composable
private fun PulseTrackApp(
    services: AppServices,
    openWorkouts: Boolean,
    consumed: () -> Unit,
) {
    val controller = rememberNavController()

    val navigation = services.navigation
    val training = services.training
    val entry by controller.currentBackStackEntryAsState()
    val start = navigation.route(navigation.start)

    val messageHost = remember { SnackbarHostState() }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(training, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            training.messages.collect { messageHost.showSnackbar(it) }
        }
    }

    fun select(route: String) = controller.selectTab(route, start)
    LaunchedEffect(openWorkouts) {
        if (openWorkouts) {
            select(navigation.route(Section.Workouts))
        }
    }
    val size = LocalWindowInfo.current.containerDpSize
    val layout =
        when {
            entry?.destination?.route == "integrations" -> NavigationSuiteType.None
            size.width >= 600.dp && size.height >= 320.dp -> NavigationSuiteType.NavigationRail
            else -> NavigationSuiteType.NavigationBar
        }
    NavigationSuiteScaffold(
        layoutType = layout,
        modifier = Modifier.dismissKeyboardOnTap().semantics { testTagsAsResourceId = true },
        navigationSuiteItems = {
            navigation.tabs.forEach { tab ->
                val route = navigation.route(tab)
                val selected = entry?.destination?.route == route
                item(
                    modifier = Modifier.testTag("tab/$route"),
                    selected = selected,
                    onClick = { select(route) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        },
    ) {
        Scaffold(snackbarHost = { SnackbarHost(messageHost) }) { padding ->

            AppRoutes(
                services,
                controller,
                Modifier.padding(padding).consumeWindowInsets(padding),
                openWorkouts,
                consumed,
            )
        }
    }
}

@Composable
private fun AppRoutes(
    services: AppServices,
    controller: NavHostController,
    modifier: Modifier,
    openWorkouts: Boolean,
    consumed: () -> Unit,
) {
    val navigation = services.navigation
    val start = navigation.route(navigation.start)
    val training = services.training
    val health = services.health
    val sync = services.sync
    val watch = services.watch
    val context = LocalContext.current

    fun integrations() = controller.navigate("integrations") { launchSingleTop = true }

    NavHost(controller, start, modifier) {
        composable("integrations") { Integrations(health) { controller.popBackStack() } }
        navigation.tabs.forEach { tab ->
            val route = navigation.route(tab)
            composable(route) {
                val modifier = Modifier.testTag("screen/$route")
                val data by training.data.collectAsStateWithLifecycle()

                val healthState by health.state.collectAsStateWithLifecycle()
                val snapshot = data
                when {
                    tab == Section.Workouts ->
                        WorkoutScreen(training, modifier, openWorkouts, consumed) { id ->
                            WatchPulse(watch, id)
                            healthState.sessions.find { it.linked?.id == id }?.let {
                                LinkedIndicators(it, healthState.demo, ::integrations)
                            }
                        }
                    tab == Section.Settings ->
                        ProfileSettings(modifier, onSaved = { refreshWidget(context) }) {
                            OutlinedButton(
                                ::integrations,
                                Modifier.testTag("settingsHealth"),
                            ) { Text("Интеграции  →") }
                            AlertPanel()

                            val exercises = snapshot?.exercises
                            SyncPanel(sync, remember(exercises) { exercises.orEmpty().associate { it.id to it.name } })
                            WatchPanel(watch, snapshot?.current)
                        }
                    snapshot != null ->
                        snapshot.TrainingOverview(
                            tab == Section.Statistics,
                            modifier,
                            health = { HealthCard(healthState, ::integrations) },
                            pulse = { PulseHistory(healthState, ::integrations) },
                        ) {
                            controller.selectTab(navigation.route(Section.Workouts), start)
                        }
                    else -> SectionScreen(tab, modifier)
                }
            }
        }
    }
}

private fun NavHostController.selectTab(
    route: String,
    start: String,
) {
    if (currentDestination?.route != route) {
        navigate(route) {
            popUpTo(start) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
}
