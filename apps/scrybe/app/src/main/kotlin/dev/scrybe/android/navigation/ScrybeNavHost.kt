package dev.scrybe.android.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.twobits.debuglogui.DebugLogScreen
import com.twobits.design.TwoBitsMotion
import com.twobits.design.components.TwoBitsBottomBarItem
import dev.scrybe.android.ui.ScrybeWhatsNewScreen
import dev.scrybe.feature.ask.AskScreen
import dev.scrybe.feature.capture.CaptureScreen
import dev.scrybe.feature.filemanager.FileManagerScreen
import dev.scrybe.feature.profiles.ProfilesScreen
import dev.scrybe.feature.sessiondetail.SessionDetailScreen
import dev.scrybe.feature.settings.AIConfigScreen
import dev.scrybe.feature.settings.BackupScreen
import dev.scrybe.feature.settings.PeopleScreen
import dev.scrybe.feature.settings.ProScreen
import dev.scrybe.feature.settings.RecordingTypesScreen
import dev.scrybe.feature.settings.SettingsScreen
import dev.scrybe.feature.tasks.TaskInboxScreen

sealed class Screen(
    val route: String,
) {
    object Capture : Screen("capture")

    object SessionDetail : Screen("session_detail/{sessionId}") {
        fun createRoute(sessionId: String) = "session_detail/$sessionId"
    }

    object Profiles : Screen("profiles")

    object FileManager : Screen("file_manager")

    object Settings : Screen("settings")

    object Tasks : Screen("tasks")

    object AiConfig : Screen("ai_config?tab={tab}") {
        /** AI configuration as Settings opens it, on its Configuration tab. */
        const val PLAIN_ROUTE = "ai_config"

        /** AI configuration on its Models tab, where search by meaning's model is downloaded. */
        const val MODELS_ROUTE = "ai_config?tab=models"
    }

    object DebugLog : Screen("debug_log")

    object RecordingTypes : Screen("recording_types")

    object Backup : Screen("backup")

    object WhatsNew : Screen("whats_new")

    object People : Screen("people")

    object Pro : Screen("pro")

    object Ask : Screen("ask")
}

/** The five destinations on Scrybe's bottom bar; every other route is pushed on top of these. */
object ScrybeTabs {
    val items =
        listOf(
            TwoBitsBottomBarItem(Screen.Capture.route, "Capture", Icons.Outlined.Mic, Icons.Filled.Mic),
            TwoBitsBottomBarItem(Screen.Tasks.route, "Tasks", Icons.Outlined.TaskAlt, Icons.Filled.TaskAlt),
            TwoBitsBottomBarItem(Screen.People.route, "People", Icons.Outlined.People, Icons.Filled.People),
            TwoBitsBottomBarItem(Screen.Profiles.route, "Profiles", Icons.Outlined.Tune, Icons.Filled.Tune),
            TwoBitsBottomBarItem(Screen.Settings.route, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
        )

    /** The tabs' routes, left to right, for slide directions. */
    val routes = items.map { it.route }

    fun isTab(route: String?): Boolean = route in routes
}

/**
 * Switches to a bottom-bar tab: back to the home tab with each tab's own stack saved and restored,
 * so returning to a tab shows it as it was left and Back from any tab goes home first. Pops to the
 * home tab's route rather than the graph's start destination, because the start destination can be
 * onboarding, which is no longer on the back stack once it finishes.
 */
fun NavController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(ScrybeTabs.items.first().route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun ScrybeNavHost(
    navController: NavHostController,
    startDestination: String = Screen.Capture.route,
    onRecordingViewShownChange: (Boolean) -> Unit = {},
) {
    val recordingCompletionViewModel: RecordingCompletionViewModel = hiltViewModel()

    LaunchedEffect(recordingCompletionViewModel) {
        recordingCompletionViewModel.events.collect { event ->
            when (event) {
                RecordingCompletionNavEvent.OpenHome -> {
                    navController.navigate(Screen.Capture.route) {
                        popUpTo(Screen.Capture.route) { inclusive = false }
                        launchSingleTop = true
                    }
                }

                is RecordingCompletionNavEvent.OpenSessionReview -> {
                    navController.navigate(Screen.SessionDetail.createRoute(event.sessionId)) {
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = Modifier.fillMaxSize(),
        // Tab to tab slides by bar order; opening a screen and Back slide as push and pop.
        enterTransition = { TwoBitsMotion.enter(ScrybeTabs.routes, initialState.destination.route, targetState.destination.route, isPop = false) },
        exitTransition = { TwoBitsMotion.exit(ScrybeTabs.routes, initialState.destination.route, targetState.destination.route, isPop = false) },
        popEnterTransition = { TwoBitsMotion.enter(ScrybeTabs.routes, initialState.destination.route, targetState.destination.route, isPop = true) },
        popExitTransition = { TwoBitsMotion.exit(ScrybeTabs.routes, initialState.destination.route, targetState.destination.route, isPop = true) },
    ) {
        composable(Screen.Capture.route) { backStackEntry ->
            val unminimizeRequested by backStackEntry.savedStateHandle
                .getStateFlow("unminimize", false)
                .collectAsState()
            CaptureScreen(
                unminimizeRequested = unminimizeRequested,
                onUnminimizeConsumed = { backStackEntry.savedStateHandle["unminimize"] = false },
                onNavigateToSessionDetail = { sessionId ->
                    navController.navigate(Screen.SessionDetail.createRoute(sessionId))
                },
                onNavigateToAsk = { navController.navigate(Screen.Ask.route) },
                onNavigateToTasks = { navController.navigateToTab(Screen.Tasks.route) },
                onSetUpSearchByMeaning = { navController.navigate(Screen.AiConfig.MODELS_ROUTE) },
                onRecordingViewShownChange = onRecordingViewShownChange,
            )
        }
        composable(Screen.Ask.route) {
            AskScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenRecording = { sessionId ->
                    navController.navigate(Screen.SessionDetail.createRoute(sessionId))
                },
            )
        }
        composable(Screen.SessionDetail.route) { backStackEntry ->
            val sessionId = backStackEntry.arguments?.getString("sessionId") ?: return@composable
            SessionDetailScreen(sessionId = sessionId, onNavigateBack = { navController.popBackStack() })
        }
        composable(Screen.Profiles.route) {
            ProfilesScreen(onNavigateBack = null)
        }
        composable(Screen.FileManager.route) {
            FileManagerScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(Screen.Tasks.route) {
            TaskInboxScreen(
                onNavigateBack = null,
                onNavigateToSession = { sessionId ->
                    navController.navigate(Screen.SessionDetail.createRoute(sessionId))
                },
            )
        }
        composable(Screen.Settings.route) {
            SettingsScreen(
                onNavigateBack = null,
                onNavigateToFileManager = { navController.navigate(Screen.FileManager.route) },
                onNavigateToProfiles = { navController.navigateToTab(Screen.Profiles.route) },
                onNavigateToAiConfig = { navController.navigate(Screen.AiConfig.PLAIN_ROUTE) },
                onNavigateToWhatsNew = { navController.navigate(Screen.WhatsNew.route) },
                onNavigateToPeople = { navController.navigateToTab(Screen.People.route) },
                onNavigateToPro = { navController.navigate(Screen.Pro.route) },
                onNavigateToRecordingTypes = { navController.navigate(Screen.RecordingTypes.route) },
                onNavigateToBackup = { navController.navigate(Screen.Backup.route) },
                onNavigateToDebugLog = { navController.navigate(Screen.DebugLog.route) },
            )
        }
        composable(
            Screen.AiConfig.route,
            arguments =
                listOf(
                    navArgument("tab") {
                        nullable = true
                        defaultValue = null
                    },
                ),
        ) { backStackEntry ->
            AIConfigScreen(
                initialTab = if (backStackEntry.arguments?.getString("tab") == "models") 1 else 0,
                onBack = { navController.popBackStack() },
                onNavigateToFileManager = { navController.navigate(Screen.FileManager.route) },
            )
        }
        composable(Screen.DebugLog.route) {
            DebugLogScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.RecordingTypes.route) {
            RecordingTypesScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Backup.route) {
            BackupScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.People.route) {
            PeopleScreen(onNavigateBack = null)
        }
        composable(Screen.WhatsNew.route) {
            ScrybeWhatsNewScreen(
                onBack = { navController.popBackStack() },
                onNavigate = { target ->
                    when (target) {
                        "settings" -> navController.navigateToTab(Screen.Settings.route)
                        "profiles" -> navController.navigateToTab(Screen.Profiles.route)
                        "ai_config" -> navController.navigate(Screen.AiConfig.PLAIN_ROUTE)
                        else -> Unit
                    }
                },
            )
        }
        composable(Screen.Pro.route) {
            ProScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}
