package com.rdxindia.calltrack.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.rdxindia.calltrack.ui.dashboard.DashboardScreen
import com.rdxindia.calltrack.ui.history.HistoryScreen
import com.rdxindia.calltrack.ui.settings.SettingsScreen
import com.rdxindia.calltrack.ui.unreturned.UnreturnedScreen

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Wires the four screens together: a bottom bar for the three top-level destinations,
 * and the per-number history as a detail screen pushed on top.
 *
 * HOW IT FITS
 * -----------
 * MainActivity -> CallTrackTheme -> PermissionGate -> this -> the screens.
 *
 * COMPOSE NOTE — navigation is string-routed
 * ------------------------------------------
 * There are no Fragments or Intents here. A destination is a route string plus a
 * Composable, and `navController.navigate("route")` pushes it onto a back stack that
 * Compose manages. Route strings all come from [Destinations] so they cannot drift.
 */
@Composable
fun CallTrackNavHost(modifier: Modifier = Modifier) {
    // `remember`-backed controller: survives recomposition, owns the back stack.
    val navController = rememberNavController()

    // Observing the back stack tells us which tab to highlight, and whether we are on a
    // detail screen (where the bottom bar should not appear).
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val showBottomBar = currentRoute in TOP_LEVEL_ROUTES

    Scaffold(
        modifier = modifier,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    BOTTOM_NAV_ITEMS.forEach { item ->
                        NavigationBarItem(
                            selected = currentRoute == item.route,
                            onClick = {
                                navController.navigate(item.route) {
                                    // Without these three options, tapping between tabs
                                    // stacks endless copies of each screen and "back"
                                    // walks through all of them.
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Destinations.DASHBOARD,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Destinations.DASHBOARD) {
                DashboardScreen(
                    onCallClick = { number -> navController.navigate(Destinations.history(number)) }
                )
            }

            composable(Destinations.UNRETURNED) {
                UnreturnedScreen(
                    onCallClick = { number -> navController.navigate(Destinations.history(number)) }
                )
            }

            composable(Destinations.SETTINGS) {
                SettingsScreen()
            }

            composable(
                route = Destinations.HISTORY_PATTERN,
                // Declaring the argument is what lets HistoryViewModel find it in its
                // SavedStateHandle.
                arguments = listOf(
                    navArgument(Destinations.ARG_NUMBER) { type = NavType.StringType }
                )
            ) {
                HistoryScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}

/**
 * KOTLIN NOTE — `private data class` at file level. Kotlin files can hold top-level
 * classes and functions without a wrapper class, unlike Java. `private` here means
 * "visible in this file only".
 */
private data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val BOTTOM_NAV_ITEMS = listOf(
    BottomNavItem(Destinations.DASHBOARD, "Dashboard", Icons.Filled.Dashboard),
    BottomNavItem(Destinations.UNRETURNED, "Not returned", Icons.AutoMirrored.Filled.PhoneCallback),
    BottomNavItem(Destinations.SETTINGS, "Settings", Icons.Filled.Settings)
)

private val TOP_LEVEL_ROUTES = BOTTOM_NAV_ITEMS.map { it.route }.toSet()
