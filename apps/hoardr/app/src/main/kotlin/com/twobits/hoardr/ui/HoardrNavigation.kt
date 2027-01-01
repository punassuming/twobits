package com.twobits.hoardr.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.twobits.hoardr.ui.collection.CollectionScreen
import com.twobits.hoardr.ui.item.ItemScreen
import com.twobits.hoardr.ui.settings.SettingsScreen
import com.twobits.hoardr.ui.snap.SnapScreen
import com.twobits.hoardr.ui.types.NewTypeScreen
import com.twobits.hoardr.ui.types.TypeEditorScreen
import com.twobits.hoardr.ui.types.TypesScreen

object Routes {
    const val COLLECTION = "collection"
    const val SNAP = "snap?type={type}"
    const val ITEM = "item/{id}"
    const val TYPES = "types"
    const val TYPE = "type?id={id}"
    const val NEW_TYPE = "new_type"
    const val SETTINGS = "settings"

    fun snap(type: String?) = "snap?type=${type.orEmpty()}"

    fun item(id: Long) = "item/$id"

    fun type(id: String?) = "type?id=${id.orEmpty()}"
}

@Composable
fun HoardrNavigation() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.COLLECTION) {
        composable(Routes.COLLECTION) {
            CollectionScreen(
                onSnap = { nav.navigate(Routes.snap(it)) },
                onOpenItem = { nav.navigate(Routes.item(it)) },
                onOpenTypes = { nav.navigate(Routes.TYPES) },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.SNAP, arguments = listOf(navArgument("type") { defaultValue = "" })) { entry ->
            SnapScreen(
                typeId = entry.arguments?.getString("type")?.ifBlank { null },
                onDone = { nav.popBackStack() },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
            )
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
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
    }
}
