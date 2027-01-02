package com.twobits.given.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.twobits.appkit.ui.AiSettingsScreen
import com.twobits.appkit.ui.AppKitOverlays
import com.twobits.appkit.ui.AppShellViewModel
import com.twobits.appkit.ui.KitAppFrame
import com.twobits.appkit.ui.KitTabs
import com.twobits.appkit.ui.OnboardingScreen
import com.twobits.appkit.ui.ProScreen
import com.twobits.appkit.ui.WhatsNewScreen
import com.twobits.debuglogui.DebugLogScreen
import com.twobits.design.components.TwoBitsBottomBarItem
import com.twobits.given.ui.declutter.DeclutterScreen
import com.twobits.given.ui.dropoff.DropOffScreen
import com.twobits.given.ui.receipt.ReceiptMatchScreen
import com.twobits.given.ui.report.ReportScreen
import com.twobits.given.ui.settings.SettingsScreen
import com.twobits.given.ui.year.YearScreen

object Routes {
    const val ONBOARDING = "onboarding"
    const val YEAR = "year"
    const val DROP_OFF = "drop_off/{id}"
    const val REPORT = "report/{year}"

    /** The Report tab: the report for the year picked on Year. */
    const val REPORT_TAB = "report"
    const val SETTINGS = "settings"
    const val AI_SETTINGS = "ai_settings"
    const val PRO = "pro"
    const val WHATS_NEW = "whats_new"
    const val DEBUG_LOG = "debug_log"
    const val DECLUTTER = "declutter"
    const val MATCH_RECEIPT = "match_receipt"

    fun dropOff(id: Long) = "drop_off/$id"

    fun report(year: Int) = "report/$year"
}

/** Given's bottom bar; logging a drop-off stays the floating button on Year. */
val GivenTabs =
    KitTabs(
        listOf(
            TwoBitsBottomBarItem(Routes.YEAR, "Year", Icons.Outlined.VolunteerActivism, Icons.Filled.VolunteerActivism),
            TwoBitsBottomBarItem(Routes.DECLUTTER, "Declutter", Icons.Outlined.Checklist, Icons.Filled.Checklist),
            TwoBitsBottomBarItem(Routes.REPORT_TAB, "Report", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Filled.ReceiptLong),
            TwoBitsBottomBarItem(Routes.SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
        ),
    )

@Composable
fun GivenNavigation(shell: AppShellViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val onboarded by shell.onboarded.collectAsStateWithLifecycle()
    // Wait for the saved answer, so the year doesn't flash before the first-run tour.
    val start = onboarded ?: return
    KitAppFrame(navController = nav, tabs = GivenTabs, startDestination = if (start) Routes.YEAR else Routes.ONBOARDING) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                nav.navigate(Routes.YEAR) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            })
        }
        composable(Routes.YEAR) {
            YearScreen(
                onOpenDropOff = { nav.navigate(Routes.dropOff(it)) },
                onOpenReport = { nav.navigate(Routes.report(it)) },
                onMatchReceipt = { nav.navigate(Routes.MATCH_RECEIPT) },
            )
        }
        composable(Routes.DECLUTTER) {
            DeclutterScreen(
                onOpenDropOff = { nav.navigate(Routes.dropOff(it)) { popUpTo(Routes.YEAR) } },
                onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) },
            )
        }
        composable(Routes.MATCH_RECEIPT) {
            ReceiptMatchScreen(onBack = { nav.popBackStack() }, onAttached = { nav.navigate(Routes.dropOff(it)) { popUpTo(Routes.YEAR) } })
        }
        composable(Routes.DROP_OFF, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            // "Set up AI" goes straight to the AI choices.
            DropOffScreen(dropOffId = entry.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() }, onOpenSettings = { nav.navigate(Routes.AI_SETTINGS) })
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
        composable(Routes.REPORT_TAB) { ReportScreen(year = null, onBack = null) }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onOpenPro = { nav.navigate(Routes.PRO) },
                onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) },
                onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) },
                onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) },
            )
        }
        composable(Routes.AI_SETTINGS) { AiSettingsScreen(onBack = { nav.popBackStack() }, onOpenPro = { nav.navigate(Routes.PRO) }) }
        composable(Routes.PRO) { ProScreen(onBack = { nav.popBackStack() }, onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) }) }
        composable(Routes.WHATS_NEW) { WhatsNewScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.DEBUG_LOG) { DebugLogScreen(onBack = { nav.popBackStack() }) }
    }
    AppKitOverlays(onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) }, onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) })
}
