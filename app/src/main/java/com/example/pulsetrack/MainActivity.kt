package com.example.pulsetrack

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.pulsetrack.designsystem.PulseTrackTheme
import com.example.pulsetrack.home.SectionScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var navigation: AppNavigation

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PulseTrackTheme { PulseTrackApp(navigation) }
        }
    }
}

@Composable
private fun PulseTrackApp(navigation: AppNavigation) {
    val controller = rememberNavController()
    val entry by controller.currentBackStackEntryAsState()
    val start = navigation.route(navigation.start)
    Scaffold(
        bottomBar = {
            NavigationBar {
                navigation.tabs.forEach { tab ->
                    val route = navigation.route(tab)
                    val selected = entry?.destination?.route == route
                    NavigationBarItem(
                        modifier = Modifier.testTag("tab/$route"),
                        selected = selected,
                        onClick = {
                            if (!selected) controller.navigate(route) {
                                popUpTo(start) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = controller,
            startDestination = start,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding)
        ) {
            navigation.tabs.forEach { tab ->
                val route = navigation.route(tab)
                composable(route) {
                    SectionScreen(tab, Modifier.testTag("screen/$route"))
                }
            }
        }
    }
}
