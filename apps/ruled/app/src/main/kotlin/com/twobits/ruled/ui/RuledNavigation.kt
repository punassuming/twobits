package com.twobits.ruled.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.twobits.appkit.ui.AiSettingsScreen
import com.twobits.appkit.ui.AppKitOverlays
import com.twobits.appkit.ui.AppShellViewModel
import com.twobits.appkit.ui.OnboardingScreen
import com.twobits.appkit.ui.ProScreen
import com.twobits.appkit.ui.WhatsNewScreen
import com.twobits.debuglogui.DebugLogScreen
import com.twobits.ruled.ui.ask.AskScreen
import com.twobits.ruled.ui.course.CourseScreen
import com.twobits.ruled.ui.home.HomeScreen
import com.twobits.ruled.ui.lecture.LectureScreen
import com.twobits.ruled.ui.page.PageScreen
import com.twobits.ruled.ui.record.RecordScreen
import com.twobits.ruled.ui.review.ReviewScreen
import com.twobits.ruled.ui.settings.SettingsScreen

object Routes {
    const val HOME = "home"
    const val COURSE = "course/{courseId}"
    const val RECORD = "record/{courseId}"
    const val LECTURE = "lecture/{lectureId}"
    const val REVIEW = "review?courseId={courseId}"
    const val PAGE = "page/{pageId}"
    const val ASK = "ask/{courseId}"
    const val SETTINGS = "settings"
    const val ONBOARDING = "onboarding"
    const val AI_SETTINGS = "ai_settings"
    const val PRO = "pro"
    const val WHATS_NEW = "whats_new"
    const val DEBUG_LOG = "debug_log"

    fun course(id: Long) = "course/$id"

    fun record(courseId: Long) = "record/$courseId"

    fun lecture(id: Long) = "lecture/$id"

    fun review(courseId: Long?) = if (courseId == null) "review" else "review?courseId=$courseId"

    fun page(id: Long) = "page/$id"

    fun ask(courseId: Long) = "ask/$courseId"
}

@Composable
fun RuledNavigation(shell: AppShellViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    // A missing-AI message goes straight to the AI choices.
    val toSettings: () -> Unit = { nav.navigate(Routes.AI_SETTINGS) }
    val courseArg = listOf(navArgument("courseId") { type = NavType.LongType })
    val onboarded by shell.onboarded.collectAsStateWithLifecycle()
    // Wait for the saved answer, so the courses don't flash before the first-run tour.
    val start = onboarded ?: return
    NavHost(navController = nav, startDestination = if (start) Routes.HOME else Routes.ONBOARDING) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            })
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpenCourse = { nav.navigate(Routes.course(it)) },
                onReview = { nav.navigate(Routes.review(null)) },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.COURSE, arguments = courseArg) {
            CourseScreen(
                onBack = back,
                onRecord = { nav.navigate(Routes.record(it)) },
                onOpenLecture = { nav.navigate(Routes.lecture(it)) },
                onOpenPage = { nav.navigate(Routes.page(it)) },
                onReview = { nav.navigate(Routes.review(it)) },
                onAsk = { nav.navigate(Routes.ask(it)) },
                onOpenSettings = toSettings,
            )
        }
        composable(Routes.RECORD, arguments = courseArg) {
            RecordScreen(
                onBack = back,
                onFinished = { lectureId ->
                    nav.popBackStack()
                    nav.navigate(Routes.lecture(lectureId))
                },
            )
        }
        composable(Routes.LECTURE, arguments = listOf(navArgument("lectureId") { type = NavType.LongType })) {
            LectureScreen(onBack = back, onReview = { nav.navigate(Routes.review(it)) }, onOpenSettings = toSettings)
        }
        composable(
            Routes.REVIEW,
            arguments =
                listOf(
                    navArgument("courseId") {
                        type = NavType.LongType
                        defaultValue = 0L
                    },
                ),
        ) { ReviewScreen(onBack = back) }
        composable(Routes.PAGE, arguments = listOf(navArgument("pageId") { type = NavType.LongType })) {
            PageScreen(onBack = back, onOpenLecture = { nav.navigate(Routes.lecture(it)) })
        }
        composable(Routes.ASK, arguments = courseArg) { AskScreen(onBack = back, onOpenSettings = toSettings) }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = back,
                onOpenPro = { nav.navigate(Routes.PRO) },
                onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) },
                onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) },
                onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) },
            )
        }
        composable(Routes.AI_SETTINGS) { AiSettingsScreen(onBack = back, onOpenPro = { nav.navigate(Routes.PRO) }) }
        composable(Routes.PRO) { ProScreen(onBack = back, onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) }) }
        composable(Routes.WHATS_NEW) { WhatsNewScreen(onBack = back) }
        composable(Routes.DEBUG_LOG) { DebugLogScreen(onBack = back) }
    }
    AppKitOverlays(onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) }, onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) })
}
