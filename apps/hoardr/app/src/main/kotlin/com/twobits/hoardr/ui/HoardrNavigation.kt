package com.twobits.hoardr.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.twobits.hoardr.ui.boxes.BoxScreen
import com.twobits.hoardr.ui.boxes.BoxesScreen
import com.twobits.hoardr.ui.collection.CollectionScreen
import com.twobits.hoardr.ui.item.ItemScreen
import com.twobits.hoardr.ui.rooms.RoomsScreen
import com.twobits.hoardr.ui.scan.ScanScreen
import com.twobits.hoardr.ui.settings.SettingsScreen
import com.twobits.hoardr.ui.snap.SnapScreen
import com.twobits.hoardr.ui.types.NewTypeScreen
import com.twobits.hoardr.ui.types.TypeEditorScreen
import com.twobits.hoardr.ui.types.TypesScreen
import kotlinx.coroutines.flow.first

object Routes {
    const val COLLECTION = "collection"
    const val SNAP = "snap?type={type}&box={box}"
    const val BOXES = "boxes"
    const val ROOMS = "rooms/{type}"
    const val BOX = "box/{id}"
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

    fun snap(
        type: String?,
        box: Long? = null,
    ) = "snap?type=${type.orEmpty()}&box=${box ?: -1L}"

    fun box(id: Long) = "box/$id"

    fun rooms(type: String) = "rooms/$type"

    fun item(id: Long) = "item/$id"

    fun scan(type: String) = "scan/$type"

    fun type(id: String?) = "type?id=${id.orEmpty()}"
}

/** Hoardr's bottom bar; snapping new items stays the floating button on Collection. */
val HoardrTabs =
    KitTabs(
        listOf(
            TwoBitsBottomBarItem(Routes.COLLECTION, "Collection", Icons.Outlined.CollectionsBookmark, Icons.Filled.CollectionsBookmark),
            TwoBitsBottomBarItem(Routes.BOXES, "Boxes", Icons.Outlined.Inventory2, Icons.Filled.Inventory2),
            TwoBitsBottomBarItem(Routes.TYPES, "Types", Icons.Outlined.Category, Icons.Filled.Category),
            TwoBitsBottomBarItem(Routes.SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
        ),
    )

@Composable
fun HoardrNavigation(
    openItem: Long? = null,
    onItemOpened: () -> Unit = {},
    openSnap: Boolean = false,
    onSnapOpened: () -> Unit = {},
    shell: AppShellViewModel = hiltViewModel(),
) {
    val nav = rememberNavController()
    val onboarded by shell.onboarded.collectAsStateWithLifecycle()
    // Wait for the saved answer, so the collection doesn't flash before onboarding.
    val start = onboarded ?: return
    // A missing-AI message goes straight to the AI choices, as in Given and Ruled.
    val toSettings: () -> Unit = { nav.navigate(Routes.AI_SETTINGS) }
    KitAppFrame(navController = nav, tabs = HoardrTabs, startDestination = if (start) Routes.COLLECTION else Routes.ONBOARDING) {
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
                onOpenRooms = { nav.navigate(Routes.rooms(it)) },
            )
        }
        composable(
            Routes.SNAP,
            arguments =
                listOf(
                    navArgument("type") { defaultValue = "" },
                    navArgument("box") {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
        ) { entry ->
            SnapScreen(
                typeId = entry.arguments?.getString("type")?.ifBlank { null },
                boxId = entry.arguments?.getLong("box")?.takeIf { it > 0 },
                onDone = { nav.popBackStack() },
                onOpenSettings = toSettings,
                onScan = { nav.navigate(Routes.scan(it)) },
            )
        }
        composable(Routes.ROOMS) { RoomsScreen(onBack = { nav.popBackStack() }, onOpenItem = { nav.navigate(Routes.item(it)) }) }
        composable(Routes.BOXES) { BoxesScreen(onOpenBox = { nav.navigate(Routes.box(it)) }) }
        composable(Routes.BOX, arguments = listOf(navArgument("id") { type = NavType.LongType })) {
            BoxScreen(
                onBack = { nav.popBackStack() },
                onAddPhoto = { nav.navigate(Routes.snap(null, it)) },
                onOpenItem = { nav.navigate(Routes.item(it)) },
            )
        }
        composable(Routes.SCAN) { entry ->
            val type = entry.arguments?.getString("type").orEmpty()
            ScanScreen(typeId = type, onBack = { nav.popBackStack() }, onPhotoInstead = { nav.navigate(Routes.snap(type)) })
        }
        composable(Routes.ITEM, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            ItemScreen(itemId = entry.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() }, onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) })
        }
        composable(Routes.TYPES) {
            TypesScreen(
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
                onOpenPro = { nav.navigate(Routes.PRO) },
                onOpenAiSettings = { nav.navigate(Routes.AI_SETTINGS) },
                onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) },
                onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) },
            )
        }
    }
    // A tapped value alert opens its item, once onboarding is done.
    LaunchedEffect(openItem, start) {
        if (openItem != null && start) {
            // The frame builds its graph during layout: wait for it before navigating.
            nav.currentBackStackEntryFlow.first()
            nav.navigate(Routes.item(openItem))
            onItemOpened()
        }
    }
    // Photos shared from another app open the snap screen, once onboarding is done.
    LaunchedEffect(openSnap, start) {
        if (openSnap && start) {
            nav.currentBackStackEntryFlow.first()
            nav.navigate(Routes.snap(null))
            onSnapOpened()
        }
    }
    AppKitOverlays(onOpenWhatsNew = { nav.navigate(Routes.WHATS_NEW) }, onOpenDebugLog = { nav.navigate(Routes.DEBUG_LOG) })
}
