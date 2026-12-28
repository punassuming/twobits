package com.shelfsnap.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Summarize
import androidx.navigation.NavController
import com.twobits.design.components.TwoBitsBottomBarItem

/** The destinations on Shelf Snap's bottom bar; the camera stays the floating button on Inventory. */
object ShelfSnapTabs {
    val items =
        listOf(
            TwoBitsBottomBarItem(Screen.Inventory.route, "Inventory", Icons.Outlined.Inventory2, Icons.Filled.Inventory2),
            TwoBitsBottomBarItem(Screen.Summary.route, "Summary", Icons.Outlined.Summarize, Icons.Filled.Summarize),
            TwoBitsBottomBarItem(Screen.Settings.route, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
        )

    /** The tabs' routes, left to right, for slide directions. */
    val orderedRoutes = items.map { it.route }

    private val routes = orderedRoutes.toSet()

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
        popUpTo(ShelfSnapTabs.items.first().route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * A back action for a tab screen that was pushed on top of a non-tab screen (e.g. Settings opened
 * from the camera), so the user can return there; null when it was reached as a tab.
 */
fun NavController.backIfPushedOverNonTab(): (() -> Unit)? {
    val previous = previousBackStackEntry?.destination?.route ?: return null
    return if (ShelfSnapTabs.isTab(previous)) null else ({ popBackStack() })
}
