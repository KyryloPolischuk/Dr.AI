package com.tacmed.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tacmed.ai.data.preferences.UserPreferences
import com.tacmed.ai.ui.TacMedViewModelFactory
import com.tacmed.ai.ui.screens.assistant.AssistantScreen
import com.tacmed.ai.ui.screens.assistant.AssistantViewModel
import com.tacmed.ai.ui.screens.profile.ProfileScreen
import com.tacmed.ai.ui.screens.profile.ProfileViewModel
import com.tacmed.ai.ui.screens.settings.SettingsScreen
import com.tacmed.ai.ui.screens.settings.SettingsViewModel
import com.tacmed.ai.ui.theme.LocalTacticalColors
import com.tacmed.ai.ui.theme.TacMedTheme

private enum class TacMedNavTab(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector
) {
    ASSISTANT("assistant", R.string.nav_assistant, Icons.Rounded.MedicalServices),
    PROFILE("profile", R.string.nav_profile, Icons.Rounded.Person),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings)
}

/**
 * Main entry Activity hosting the Tactical Material 3 theme and 3-tab Bottom Navigation Bar:
 * "Асистент" (Assistant), "Профіль" (Profile), and "Налаштування" (Settings).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContainer = (application as TacMedApplication).container

        setContent {
            val prefs by appContainer.userPreferencesRepository.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = UserPreferences())

            val viewModelFactory = remember(appContainer) {
                TacMedViewModelFactory(appContainer)
            }

            TacMedTheme(themeMode = prefs.themeMode) {
                TacMedRootApp(viewModelFactory = viewModelFactory)
            }
        }
    }
}

@Composable
private fun TacMedRootApp(
    viewModelFactory: TacMedViewModelFactory
) {
    val navController = rememberNavController()
    val tactical = LocalTacticalColors.current

    // Hoist ViewModels to Activity scope so active timers, M.A.R.C.H. state, and chat persist across tab switches
    val assistantViewModel: AssistantViewModel = viewModel(factory = viewModelFactory)
    val profileViewModel: ProfileViewModel = viewModel(factory = viewModelFactory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = viewModelFactory)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentDestination = navBackStackEntry?.destination

            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                TacMedNavTab.entries.forEach { tab ->
                    val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = stringResource(id = tab.labelRes)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(id = tab.labelRes),
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = tactical.onCriticalAccent,
                            selectedTextColor = tactical.criticalAccent,
                            indicatorColor = tactical.criticalAccent,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TacMedNavTab.ASSISTANT.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(TacMedNavTab.ASSISTANT.route) {
                AssistantScreen(viewModel = assistantViewModel)
            }
            composable(TacMedNavTab.PROFILE.route) {
                ProfileScreen(viewModel = profileViewModel)
            }
            composable(TacMedNavTab.SETTINGS.route) {
                SettingsScreen(viewModel = settingsViewModel)
            }
        }
    }
}
