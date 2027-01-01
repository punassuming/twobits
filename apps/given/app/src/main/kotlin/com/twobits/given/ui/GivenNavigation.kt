package com.twobits.given.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.twobits.given.ui.dropoff.DropOffScreen
import com.twobits.given.ui.report.ReportScreen
import com.twobits.given.ui.settings.SettingsScreen
import com.twobits.given.ui.year.YearScreen

object Routes {
    const val YEAR = "year"
    const val DROP_OFF = "drop_off/{id}"
    const val REPORT = "report/{year}"
    const val SETTINGS = "settings"

    fun dropOff(id: Long) = "drop_off/$id"

    fun report(year: Int) = "report/$year"
}

@Composable
fun GivenNavigation() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.YEAR) {
        composable(Routes.YEAR) {
            YearScreen(
                onOpenDropOff = { nav.navigate(Routes.dropOff(it)) },
                onOpenReport = { nav.navigate(Routes.report(it)) },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.DROP_OFF, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            DropOffScreen(dropOffId = entry.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() }, onOpenSettings = { nav.navigate(Routes.SETTINGS) })
        }
        composable(Routes.REPORT, arguments = listOf(navArgument("year") { type = NavType.IntType })) { entry ->
            ReportScreen(
                year =
                    entry.arguments?.getInt("year") ?: java.time.LocalDate
                        .now()
                        .year,
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { nav.popBackStack() })
        }
    }
}
