package com.twobits.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow

/** Badge text never grows past this; anything above shows as "99+". */
private const val MAX_BADGE_COUNT = 99

/**
 * One destination on [TwoBitsBottomBar]. [route] is the navigation route the app switches to when
 * the tab is tapped; the bar itself knows nothing about navigation (this module has no navigation
 * dependency), so the app root maps [route] back to its own `NavController` call.
 *
 * [badgeCount] shows a small count on the icon when above zero (e.g. PriceDrop's active drops).
 */
@Immutable
data class TwoBitsBottomBarItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
    val badgeCount: Int = 0,
)

/**
 * The one persistent bottom bar shared by Scrybe, Shelf Snap and PriceDrop. The design rule is
 * "no bottom bar unless all three have one", so every app uses this same composable rather than a
 * per-app copy: same height, labels, indicator colour and badge style everywhere, each app only
 * supplying its own destinations.
 *
 * Shown only on an app's top-level destinations ([visible]); detail, camera and other pushed
 * screens hide it so they keep the full height. Labels are always shown: the old icon-only Scrybe
 * bar was harder to read, and labels are what make PriceDrop's Drops and Ask findable.
 *
 * Sits in the app root's `Scaffold.bottomBar` slot under the shared progress footer — see
 * [TwoBitsBottomBarWithFooter], which stacks the two and stops the footer adding its own
 * navigation-bar padding on top of the bar's.
 */
@Composable
fun TwoBitsBottomBar(
    items: List<TwoBitsBottomBarItem>,
    selectedRoute: String?,
    onSelect: (TwoBitsBottomBarItem) -> Unit,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            items.forEach { item ->
                val selected = item.route == selectedRoute
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(item) },
                    icon = { BottomBarIcon(item = item, selected = selected) },
                    label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors =
                        NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
        }
    }
}

@Composable
private fun BottomBarIcon(
    item: TwoBitsBottomBarItem,
    selected: Boolean,
) {
    val icon = if (selected) item.selectedIcon else item.icon
    if (item.badgeCount > 0) {
        val badgeText = if (item.badgeCount > MAX_BADGE_COUNT) "$MAX_BADGE_COUNT+" else "${item.badgeCount}"
        BadgedBox(
            badge = {
                Badge(modifier = Modifier.semantics { contentDescription = "$badgeText new" }) {
                    Text(badgeText)
                }
            },
        ) {
            Icon(icon, contentDescription = null)
        }
    } else {
        Icon(icon, contentDescription = null)
    }
}

/**
 * The full bottom slot of an app root: the shared progress [footer] on top, [TwoBitsBottomBar]
 * underneath. While the bar shows, it owns the gesture-navigation clearance, so the footer's own
 * `navigationBarsPadding()` is consumed here — otherwise a running task would leave an empty strip
 * the height of the system nav bar between the footer and the tabs. While the bar is hidden
 * (pushed screens), the footer reaches the true bottom edge as before.
 */
@Composable
fun TwoBitsBottomBarWithFooter(
    items: List<TwoBitsBottomBarItem>,
    selectedRoute: String?,
    onSelect: (TwoBitsBottomBarItem) -> Unit,
    barVisible: Boolean,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit,
) {
    Column(modifier = modifier) {
        Box(
            modifier =
                if (barVisible) {
                    Modifier.consumeWindowInsets(WindowInsets.navigationBars)
                } else {
                    Modifier
                },
        ) {
            footer()
        }
        TwoBitsBottomBar(
            items = items,
            selectedRoute = selectedRoute,
            onSelect = onSelect,
            visible = barVisible,
        )
    }
}
