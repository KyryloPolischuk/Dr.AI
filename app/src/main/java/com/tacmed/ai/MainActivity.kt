package com.tacmed.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.tacmed.ai.ui.screens.saved.SavedCardsScreen
import com.tacmed.ai.ui.screens.settings.SettingsScreen
import com.tacmed.ai.ui.screens.settings.SettingsViewModel
import com.tacmed.ai.ui.screens.startup.OnboardingScreen
import com.tacmed.ai.ui.screens.startup.SplashScreen
import com.tacmed.ai.ui.theme.LocalTacticalColors
import com.tacmed.ai.ui.theme.TacMedTheme
import kotlinx.coroutines.launch

private enum class DrAiNavTab(
    val route: String,
    @param:StringRes val labelRes: Int,
    val icon: ImageVector
) {
    ASSISTANT("assistant", R.string.nav_assistant, Icons.Rounded.Home),
    SAVED("saved", R.string.nav_saved, Icons.Rounded.Bookmark),
    PROFILE("profile", R.string.nav_profile, Icons.Rounded.Person),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings)
}

private enum class StartupDestination {
    SPLASH,
    ONBOARDING,
    MAIN
}

/**
 * Main entry Activity for Dr. AI orchestrating:
 * Animated Splash Screen -> First-Launch Onboarding -> 4-tab floating liquid-glass scaffold
 * (with on-demand Onboarding replay from Settings).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContainer = (application as TacMedApplication).container

        setContent {
            val loadedPrefs by appContainer.userPreferencesRepository.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = null)
            val effectivePrefs = loadedPrefs ?: UserPreferences()

            val viewModelFactory = remember(appContainer) {
                TacMedViewModelFactory(appContainer)
            }
            val scope = rememberCoroutineScope()

            var splashFinished by rememberSaveable { mutableStateOf(false) }
            var showOnboardingFromSettings by rememberSaveable { mutableStateOf(false) }

            val destination = when {
                !splashFinished || loadedPrefs == null -> StartupDestination.SPLASH
                !effectivePrefs.hasCompletedOnboarding -> StartupDestination.ONBOARDING
                else -> StartupDestination.MAIN
            }

            TacMedTheme(themeMode = effectivePrefs.themeMode) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = destination,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "startup_root_transition"
                    ) { stage ->
                        when (stage) {
                            StartupDestination.SPLASH -> SplashScreen(
                                onSplashFinished = { splashFinished = true }
                            )

                            StartupDestination.ONBOARDING -> OnboardingScreen(
                                onFinish = {
                                    scope.launch {
                                        appContainer.userPreferencesRepository
                                            .setHasCompletedOnboarding(true)
                                    }
                                }
                            )

                            StartupDestination.MAIN -> DrAiRootApp(
                                viewModelFactory = viewModelFactory,
                                onOpenOnboarding = { showOnboardingFromSettings = true }
                            )
                        }
                    }

                    // Re-accessible onboarding overlay triggered from Settings ("Інструкція та можливості")
                    BackHandler(enabled = showOnboardingFromSettings && destination == StartupDestination.MAIN) {
                        showOnboardingFromSettings = false
                    }
                    AnimatedVisibility(
                        visible = showOnboardingFromSettings && destination == StartupDestination.MAIN,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        OnboardingScreen(
                            onFinish = { showOnboardingFromSettings = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrAiRootApp(
    viewModelFactory: TacMedViewModelFactory,
    onOpenOnboarding: () -> Unit
) {
    val navController = rememberNavController()
    val tactical = LocalTacticalColors.current

    // Hoist ViewModels to Activity scope so active triage, timers, and saved cards stay synced across tabs
    val assistantViewModel: AssistantViewModel = viewModel(factory = viewModelFactory)
    val profileViewModel: ProfileViewModel = viewModel(factory = viewModelFactory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = viewModelFactory)

    val canvasBrush = Brush.verticalGradient(
        colors = listOf(tactical.canvasTop, tactical.canvasBottom)
    )

    val navigateToTab: (DrAiNavTab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBrush)
            .statusBarsPadding()
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            bottomBar = {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStackEntry?.destination
                val selectedTab = DrAiNavTab.entries.firstOrNull { tab ->
                    currentDestination?.hierarchy?.any { it.route == tab.route } == true
                } ?: DrAiNavTab.ASSISTANT

                FloatingGlassBottomBar(
                    selectedTab = selectedTab,
                    onSelectTab = navigateToTab
                )
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = DrAiNavTab.ASSISTANT.route,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                composable(DrAiNavTab.ASSISTANT.route) {
                    AssistantScreen(viewModel = assistantViewModel)
                }
                composable(DrAiNavTab.SAVED.route) {
                    SavedCardsScreen(
                        assistantViewModel = assistantViewModel,
                        onNavigateToAssistant = { navigateToTab(DrAiNavTab.ASSISTANT) }
                    )
                }
                composable(DrAiNavTab.PROFILE.route) {
                    ProfileScreen(viewModel = profileViewModel)
                }
                composable(DrAiNavTab.SETTINGS.route) {
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        onOpenOnboarding = onOpenOnboarding
                    )
                }
            }
        }
    }
}

/**
 * Figma-inspired Apple HIG floating liquid-glass 4-tab navigation capsule.
 */
@Composable
private fun FloatingGlassBottomBar(
    selectedTab: DrAiNavTab,
    onSelectTab: (DrAiNavTab) -> Unit
) {
    val tactical = LocalTacticalColors.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(30.dp),
            color = tactical.navGlassSurface,
            border = BorderStroke(1.dp, tactical.navGlassRim),
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DrAiNavTab.entries.forEach { tab ->
                    val isSelected = tab == selectedTab
                    val activePillColor = if (isSelected) {
                        tactical.criticalAccent.copy(alpha = if (tactical.isDark) 0.20f else 0.14f)
                    } else {
                        Color.Transparent
                    }
                    val contentColor = when {
                        isSelected -> tactical.criticalAccent
                        tactical.isDark -> Color(0xFFD5DDD0)
                        else -> Color(0xFF283024)
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(22.dp))
                            .background(activePillColor)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelectTab(tab) }
                            )
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = stringResource(id = tab.labelRes),
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = stringResource(id = tab.labelRes),
                            color = contentColor,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
