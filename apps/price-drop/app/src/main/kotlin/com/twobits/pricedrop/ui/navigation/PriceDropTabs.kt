package com.twobits.pricedrop.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.navigation.NavController
import com.twobits.design.components.TwoBitsBottomBarItem

/** The destinations on PriceDrop's bottom bar; adding a product stays the floating button on Watch. */
object PriceDropTabs {
    /** The tabs' routes, left to right, for slide directions. */
    val orderedRoutes = listOf(Screen.Watch.route, Screen.Drops.route, Screen.Ask.route, Screen.Settings.route)

    private val routes = orderedRoutes.toSet()

    /** The bar's items, with the count of drops not yet dismissed as a badge on Drops. */
    fun items(activeDropCount: Int): List<TwoBitsBottomBarItem> =
        listOf(
            TwoBitsBottomBarItem(Screen.Watch.route, "Watch", Icons.Outlined.BookmarkBorder, Icons.Filled.Bookmark),
            TwoBitsBottomBarItem(
                Screen.Drops.route,
                "Drops",
                Icons.Outlined.Notifications,
                Icons.Filled.Notifications,
                badgeCount = activeDropCount,
            ),
            TwoBitsBottomBarItem(Screen.Ask.route, "Ask", Icons.Outlined.AutoAwesome, Icons.Filled.AutoAwesome),
            TwoBitsBottomBarItem(Screen.Settings.route, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
        )

    fun isTab(route: String?): Boolean = route in routes
}

/**
 * Switches to a bottom-bar tab: back to Watch with each tab's own stack saved and restored, so
 * returning to a tab shows it as it was left and Back from any tab goes to Watch first. Pops to
 * Watch's route rather than the graph's start destination, because the start destination can be
 * onboarding, which is no longer on the back stack once it finishes.
 */
fun NavController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(Screen.Watch.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * A back action for a tab screen that was pushed on top of a non-tab screen (e.g. Ask opened from a
 * product's progress card), so the user can return there; null when it was reached as a tab.
 */
fun NavController.backIfPushedOverNonTab(): (() -> Unit)? {
    val previous = previousBackStackEntry?.destination?.route ?: return null
    return if (PriceDropTabs.isTab(previous)) null else ({ popBackStack() })
}
