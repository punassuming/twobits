package com.twobits.hoardr.ui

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
import com.twobits.hoardr.ui.collection.CollectionScreen
import com.twobits.hoardr.ui.item.ItemScreen
import com.twobits.hoardr.ui.scan.ScanScreen
import com.twobits.hoardr.ui.settings.SettingsScreen
import com.twobits.hoardr.ui.snap.SnapScreen
import com.twobits.hoardr.ui.types.NewTypeScreen
import com.twobits.hoardr.ui.types.TypeEditorScreen
import com.twobits.hoardr.ui.types.TypesScreen

object Routes {
    const val COLLECTION = "collection"
    const val SNAP = "snap?type={type}"
    const val SCAN = "scan/{type}"
    const val ITEM = "item/{id}"
    const val TYPES = "types"
    const val TYPE = "type?id={id}"
    const val NEW_TYPE = "new_type"
    const val SETTINGS = "settings"
    const val ONBOARDING = "onboarding"
    const val AI_SETTINGS = "ai_settings"
    const val PRO = "pro"
    const val WHATS_NEW = "whats_new"
    const val DEBUG_LOG = "debug_log"

    fun snap(type: String?) = "snap?type=${type.orEmpty()}"

    fun item(id: Long) = "item/$id"

    fun scan(type: String) = "scan/$type"

    fun type(id: String?) = "type?id=${id.orEmpty()}"
}

@Composable
fun HoardrNavigation(shell: AppShellViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val onboarded by shell.onboarded.collectAsStateWithLifecycle()
    // Wait for the saved answer, so the collection doesn't flash before onboarding.
    val start = onboarded ?: return
    val toSettings: () -> Unit = { nav.navigate(Routes.SETTINGS) }
    NavHost(navController = nav, startDestination = if (start) Routes.COLLECTION else Routes.ONBOARDING) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                nav.navigate(Routes.COLLECTION) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            })
        }
        composable(Routes.AI_SETTINGS) { AiSettingsScreen(onBack = { nav.popBackStack() }, onOpenPro = { nav.navigate(Routes.PRO) }) }
        composable(Routes.PRO) { ProScreen(onBack = { nav.popBackStack() }, onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) }) }
        composable(Routes.WHATS_NEW) { WhatsNewScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.DEBUG_LOG) { DebugLogScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.COLLECTION) {
            CollectionScreen(
                onSnap = { nav.navigate(Routes.snap(it)) },
                onOpenItem = { nav.navigate(Routes.item(it)) },
                onOpenTypes = { nav.navigate(Routes.TYPES) },
                onOpenSettings = toSettings,
            )
        }
        composable(Routes.SNAP, arguments = listOf(navArgument("type") { defaultValue = "" })) { entry ->
            SnapScreen(
                typeId = entry.arguments?.getString("type")?.ifBlank { null },
                onDone = { nav.popBackStack() },
                onOpenSettings = toSettings,
                onScan = { nav.navigate(Routes.scan(it)) },
            )
        }
        composable(Routes.SCAN) { entry ->
            val type = entry.arguments?.getString("type").orEmpty()
            ScanScreen(typeId = type, onBack = { nav.popBackStack() }, onPhotoInstead = { nav.navigate(Routes.snap(type)) })
        }
        composable(Routes.ITEM, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            ItemScreen(itemId = entry.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() })
        }
        composable(Routes.TYPES) {
            TypesScreen(
                onBack = { nav.popBackStack() },
                onOpenType = { nav.navigate(Routes.type(it)) },
                onDescribe = { nav.navigate(Routes.NEW_TYPE) },
            )
        }
        composable(Routes.TYPE, arguments = listOf(navArgument("id") { defaultValue = "" })) { entry ->
            TypeEditorScreen(typeId = entry.arguments?.getString("id")?.ifBlank { null }, onBack = { nav.popBackStack() })
        }
        composable(Routes.NEW_TYPE) {
            NewTypeScreen(onBack = { nav.popBackStack() }, onEditFirst = { nav.navigate(Routes.type(it)) })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onOpenTypes = { nav.navigate(Routes.TYPES) },
                onOpenPro = { nav.navigate(Routes.PRO) },
                onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) },
                onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) },
                onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) },
            )
        }
    }
    AppKitOverlays(onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) }, onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) })
}
