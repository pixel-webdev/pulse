package com.pixelwebdev.pulse.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.ui.log.DailyLogRoute
import com.pixelwebdev.pulse.ui.log.DayDetailRoute
import com.pixelwebdev.pulse.ui.history.HistoryRoute
import com.pixelwebdev.pulse.ui.history.SessionDetailRoute
import com.pixelwebdev.pulse.ui.live.LiveRoute
import com.pixelwebdev.pulse.ui.settings.SettingsRoute
import com.pixelwebdev.pulse.ui.theme.PulsePalette

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("live", "Live", Icons.Filled.Favorite),
    Tab("log", "Log", Icons.Filled.DateRange),
    Tab("history", "History", Icons.AutoMirrored.Filled.List),
    Tab("settings", "Settings", Icons.Filled.Settings),
)

@Composable
fun PulseRoot(graph: AppGraph, startScreen: String) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = route == null || tabs.any { it.route == route }
    Scaffold(
        containerColor = PulsePalette.background,
        bottomBar = {
            if (showBar) {
                NavigationBar(containerColor = PulsePalette.void) {
                    tabs.forEach { tab ->
                        val selected = route == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = PulsePalette.cyan,
                                selectedTextColor = PulsePalette.cyan,
                                unselectedIconColor = PulsePalette.textMuted,
                                unselectedTextColor = PulsePalette.textMuted,
                                indicatorColor = PulsePalette.panel2,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = startScreen.ifBlank { "live" },
            modifier = Modifier.padding(padding),
        ) {
            composable("live") {
                LiveRoute(graph) { id -> nav.navigate("session/$id") }
            }
            composable("log") {
                DailyLogRoute(graph) { day -> nav.navigate("day/$day") }
            }
            composable("history") {
                HistoryRoute(graph) { id -> nav.navigate("session/$id") }
            }
            composable("settings") { SettingsRoute(graph) }
            composable("day/{day}") { entry ->
                val day = entry.arguments?.getString("day")
                if (day != null) {
                    DayDetailRoute(graph, day, onBack = { nav.popBackStack() })
                }
            }
            composable("session/{id}") { entry ->
                val id = entry.arguments?.getString("id")?.toLongOrNull()
                if (id != null) {
                    SessionDetailRoute(graph, id, onBack = { nav.popBackStack() })
                }
            }
        }
    }
}
