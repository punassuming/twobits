package com.twobits.ruled.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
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

    fun course(id: Long) = "course/$id"

    fun record(courseId: Long) = "record/$courseId"

    fun lecture(id: Long) = "lecture/$id"

    fun review(courseId: Long?) = if (courseId == null) "review" else "review?courseId=$courseId"

    fun page(id: Long) = "page/$id"

    fun ask(courseId: Long) = "ask/$courseId"
}

@Composable
fun RuledNavigation() {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    val toSettings: () -> Unit = { nav.navigate(Routes.SETTINGS) }
    val courseArg = listOf(navArgument("courseId") { type = NavType.LongType })
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onOpenCourse = { nav.navigate(Routes.course(it)) },
                onReview = { nav.navigate(Routes.review(null)) },
                onOpenSettings = toSettings,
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
        composable(Routes.SETTINGS) { SettingsScreen(onBack = back) }
    }
}
