package com.twobits.appkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import com.twobits.appkit.KitTasks
import com.twobits.design.TwoBitsMotion
import com.twobits.design.components.MultiTaskProgressFooter
import com.twobits.design.components.ProgressFooterTask
import com.twobits.design.components.TwoBitsBottomBarItem
import com.twobits.design.components.TwoBitsBottomBarWithFooter
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * An app's bottom-bar destinations. [home] is the first tab, where Back from any other tab goes
 * first; the rest follow left to right, which also sets the direction tab changes slide in.
 */
class KitTabs(
    val items: List<TwoBitsBottomBarItem>,
) {
    init {
        require(items.isNotEmpty()) { "An app frame needs at least one tab" }
    }

    val home: String = items.first().route
    val orderedRoutes: List<String> = items.map { it.route }

    fun isTab(route: String?): Boolean = route != null && route in orderedRoutes
}

/**
 * Switches to a tab: back to [home] with each tab's own stack saved and restored, so a tab shows
 * as it was left and Back from any tab goes to [home] first (the same rule as the first three
 * apps' bars).
 */
fun NavController.navigateToTab(
    route: String,
    home: String,
) {
    navigate(route) {
        popUpTo(home) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@HiltViewModel
class KitFrameViewModel
    @Inject
    constructor(
        val tasks: KitTasks,
    ) : ViewModel()

/**
 * The frame every app built on the kit sits in: the family bottom bar on its top-level
 * destinations, the shared progress footer for running AI jobs (with Cancel) above it, and the
 * family slide between tabs and pushed screens. Detail, camera and other pushed screens hide the
 * bar and keep the full height. Each screen still draws its own top bar.
 */
@Composable
fun KitAppFrame(
    navController: NavHostController,
    tabs: KitTabs,
    startDestination: String,
    modifier: Modifier = Modifier,
    frame: KitFrameViewModel = hiltViewModel(),
    builder: NavGraphBuilder.() -> Unit,
) {
    val running by frame.tasks.running.collectAsStateWithLifecycle()
    val route =
        navController
            .currentBackStackEntryAsState()
            .value
            ?.destination
            ?.route
    // Insets are zeroed here: each screen's own Scaffold handles the status bar, and this one only
    // reserves the bottom for the bar and footer (consumed below so screens don't pad twice).
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            TwoBitsBottomBarWithFooter(
                items = tabs.items,
                selectedRoute = route,
                onSelect = { navController.navigateToTab(it.route, tabs.home) },
                barVisible = tabs.isTab(route),
            ) {
                MultiTaskProgressFooter(
                    tasks =
                        running.map { task ->
                            ProgressFooterTask(
                                id = task.id.toString(),
                                primaryText = task.label,
                                startedAtMs = task.startedAtMs,
                                onCancel = task.cancel,
                            )
                        },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { TwoBitsMotion.enter(tabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = false) },
                exitTransition = { TwoBitsMotion.exit(tabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = false) },
                popEnterTransition = { TwoBitsMotion.enter(tabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = true) },
                popExitTransition = { TwoBitsMotion.exit(tabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = true) },
                builder = builder,
            )
        }
    }
}
