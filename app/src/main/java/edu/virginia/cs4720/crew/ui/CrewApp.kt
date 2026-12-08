package edu.virginia.cs4720.crew.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import edu.virginia.cs4720.crew.AppViewModel
import edu.virginia.cs4720.crew.AuthState
import edu.virginia.cs4720.crew.R
import edu.virginia.cs4720.crew.ui.auth.LoginScreen
import edu.virginia.cs4720.crew.ui.crew.CrewScreen
import edu.virginia.cs4720.crew.ui.log.LogScreen
import edu.virginia.cs4720.crew.ui.settings.SettingsScreen
import edu.virginia.cs4720.crew.ui.today.TodayScreen

object Routes {
    const val LOGIN = "login"
    const val TODAY = "today"
    const val LOG = "log"
    const val CREW = "crew"
    const val SETTINGS = "settings"
}

private enum class Tab(val route: String, val label: String, @DrawableRes val icon: Int) {
    Today(Routes.TODAY, "Today", R.drawable.ic_nav_today),
    Log(Routes.LOG, "Log", R.drawable.ic_nav_log),
    Crew(Routes.CREW, "Crew", R.drawable.ic_nav_crew),
}

/**
 * Navigation shell (R1, R4): Login when signed out, otherwise Today / Log / Crew with a bottom
 * bar, plus Settings. Auth changes (sign-in, sign-out, token revoked) drive navigation and clear
 * the back stack, so no screen state from the previous session survives.
 */
@Composable
fun CrewApp(appViewModel: AppViewModel) {
    val authState by appViewModel.authState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val startDestination = remember {
        if (appViewModel.authState.value is AuthState.SignedIn) Routes.TODAY else Routes.LOGIN
    }

    LaunchedEffect(authState) {
        val current = navController.currentDestination?.route ?: return@LaunchedEffect
        when (authState) {
            is AuthState.SignedIn -> if (current == Routes.LOGIN) navController.resetTo(Routes.TODAY)
            AuthState.SignedOut -> if (current != Routes.LOGIN) navController.resetTo(Routes.LOGIN)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = Tab.entries.any { it.route == currentRoute }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            composable(Routes.LOGIN) { LoginScreen() }
            composable(Routes.TODAY) {
                val steps by appViewModel.stepState.collectAsStateWithLifecycle()
                TodayScreen(
                    steps = steps,
                    onEnableSteps = { granted -> appViewModel.onPermissionResult(granted) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                )
            }
            composable(Routes.LOG) { LogScreen() }
            composable(Routes.CREW) { CrewScreen() }
            composable(Routes.SETTINGS) {
                val profile by appViewModel.profile.collectAsStateWithLifecycle()
                val steps by appViewModel.stepState.collectAsStateWithLifecycle()
                SettingsScreen(
                    profile = profile,
                    email = appViewModel.currentEmail,
                    steps = steps,
                    onStepsEnabledChange = appViewModel::setStepsEnabled,
                    onSignOut = appViewModel::signOut,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

/** Clears the whole back stack (and its ViewModels) and shows [route]. */
private fun NavHostController.resetTo(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/** Shown when the app was built without app/google-services.json. */
@Composable
fun FirebaseSetupScreen() {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Firebase isn't configured", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Download google-services.json for package edu.virginia.cs4720.crew from the " +
                    "Firebase console, place it in the app/ folder, enable Email/Password sign-in " +
                    "and Cloud Firestore, deploy firestore.rules, then rebuild.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
