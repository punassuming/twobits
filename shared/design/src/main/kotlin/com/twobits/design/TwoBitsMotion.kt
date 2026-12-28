package com.twobits.design

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

/**
 * One shared slide for every app's nav graph. A screen you open slides in from the right and
 * Back slides it out to the right. Switching bottom-bar tabs slides by where the tabs sit on the
 * bar: a tab to the right of the one you're on comes in from the right, one to the left from the
 * left, whether you tapped it or pressed Back to get there (Rich, Dec 27).
 */
object TwoBitsMotion {
    val pushEnter: EnterTransition = slideInHorizontally { it } + fadeIn()
    val pushExit: ExitTransition = slideOutHorizontally { -it / 3 } + fadeOut()
    val popEnter: EnterTransition = slideInHorizontally { -it / 3 } + fadeIn()
    val popExit: ExitTransition = slideOutHorizontally { it } + fadeOut()

    /**
     * 1 when [to] is a tab to the right of [from] on a bar whose routes, left to right, are
     * [tabRoutes]; -1 when it's to the left; 0 when either isn't a tab or they're the same.
     */
    fun tabDirection(
        tabRoutes: List<String>,
        from: String?,
        to: String?,
    ): Int {
        val a = tabRoutes.indexOf(from)
        val b = tabRoutes.indexOf(to)
        return if (a < 0 || b < 0 || a == b) {
            0
        } else if (b > a) {
            1
        } else {
            -1
        }
    }

    /** How [to] comes in: by tab order between two tabs, otherwise as an opened screen or a Back. */
    fun enter(
        tabRoutes: List<String>,
        from: String?,
        to: String?,
        isPop: Boolean,
    ): EnterTransition {
        val direction = tabDirection(tabRoutes, from, to)
        return when {
            direction != 0 -> slideInHorizontally { it * direction } + fadeIn()
            isPop -> popEnter
            else -> pushEnter
        }
    }

    /** How [from] leaves: by tab order between two tabs, otherwise as an opened screen or a Back. */
    fun exit(
        tabRoutes: List<String>,
        from: String?,
        to: String?,
        isPop: Boolean,
    ): ExitTransition {
        val direction = tabDirection(tabRoutes, from, to)
        return when {
            direction != 0 -> slideOutHorizontally { -it * direction } + fadeOut()
            isPop -> popExit
            else -> pushExit
        }
    }

    const val CONTENT_IN = 180
    const val CONTENT_OUT = 120
}
