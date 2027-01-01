package com.shelfsnap.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shelfsnap.app.data.remote.ResearchProgress
import com.shelfsnap.app.ui.camera.CameraScreen
import com.shelfsnap.app.ui.chat.ItemChatScreen
import com.shelfsnap.app.ui.components.LocalAnalysisProgressViewModel
import com.shelfsnap.app.ui.components.MarketResearchProgressViewModel
import com.shelfsnap.app.ui.inventory.InventoryScreen
import com.shelfsnap.app.ui.itemdetail.ItemDetailScreen
import com.shelfsnap.app.ui.itemdetail.ListingSummaryScreen
import com.shelfsnap.app.ui.itemdetail.MarketResearchScreen
import com.shelfsnap.app.ui.onboarding.OnboardingScreen
import com.shelfsnap.app.ui.onboarding.OnboardingViewModel
import com.shelfsnap.app.ui.settings.ProScreen
import com.shelfsnap.app.ui.settings.ServicesScreen
import com.shelfsnap.app.ui.settings.SettingsScreen
import com.shelfsnap.app.ui.summary.SummaryScreen
import com.shelfsnap.app.ui.whatsnew.WhatsNewScreen
import com.shelfsnap.app.ui.whatsnew.WhatsNewViewModel
import com.twobits.debuglogui.CrashWarningDialog
import com.twobits.debuglogui.CrashWarningViewModel
import com.twobits.debuglogui.DebugLogScreen
import com.twobits.design.TwoBitsMotion
import com.twobits.design.components.AppLoadingState
import com.twobits.design.components.AppWhatsNewDialog
import com.twobits.design.components.MultiTaskProgressFooter
import com.twobits.design.components.ProgressFooterTask
import com.twobits.design.components.TwoBitsBottomBarWithFooter

@Composable
fun AppNavigation(
    uiTestStartDestination: String? = null,
    suppressWhatsNew: Boolean = false,
    openItemId: Long? = null,
    onItemOpened: () -> Unit = {},
    onboardingViewModel: OnboardingViewModel = hiltViewModel(),
) {
    val onboardingComplete by onboardingViewModel.completed.collectAsState()
    if (onboardingComplete == null && uiTestStartDestination == null) {
        // Hold the start destination until the first-run flag has loaded.
        AppLoadingState()
        return
    }

    val startDestination =
        uiTestStartDestination
            ?: if (onboardingComplete == true) Screen.Inventory.route else Screen.Onboarding.route
    val navController = rememberNavController()
    val whatsNewViewModel: WhatsNewViewModel = hiltViewModel()
    val whatsNewState by whatsNewViewModel.uiState.collectAsState()
    val localAnalysisProgressViewModel: LocalAnalysisProgressViewModel = hiltViewModel()
    val localAnalysisProgressState by localAnalysisProgressViewModel.uiState.collectAsState()
    val marketResearchProgressViewModel: MarketResearchProgressViewModel = hiltViewModel()
    val marketResearchProgressState by marketResearchProgressViewModel.uiState.collectAsState()
    val crashWarningViewModel: CrashWarningViewModel = hiltViewModel()
    val staleStartWarning by crashWarningViewModel.staleStartWarning.collectAsState()
    // Photos shared from another app open as a new draft, once onboarding is done.
    LaunchedEffect(openItemId, onboardingComplete) {
        if (openItemId != null && (onboardingComplete == true || uiTestStartDestination != null)) {
            navController.navigate(Screen.ItemDetail.createRoute(openItemId))
            onItemOpened()
        }
    }
    DisposableEffect(navController) {
        val listener =
            NavController.OnDestinationChangedListener { _, destination, _ ->
                crashWarningViewModel.recordBreadcrumb("nav:${destination.route}")
            }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    // contentWindowInsets is zeroed out deliberately: individual screens under NavHost already
    // manage their own top/side system-bar insets (there's no topBar here for Scaffold to reserve
    // space for), so this Scaffold's only job is reserving bottom space for the toast — letting it
    // also fold system-bar insets into innerPadding would double up with what each screen already
    // applies on its own.
    val currentRoute =
        navController
            .currentBackStackEntryAsState()
            .value
            ?.destination
            ?.route
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            TwoBitsBottomBarWithFooter(
                items = ShelfSnapTabs.items,
                selectedRoute = currentRoute,
                onSelect = { navController.navigateToTab(it.route) },
                barVisible = ShelfSnapTabs.isTab(currentRoute),
            ) {
                // AnimatedVisibility inside each footer collapses it to zero height when not showing,
                // so innerPadding's bottom value shrinks back to zero the moment both disappear, and
                // grows to whichever's measured height while one is visible — this is what actually
                // reduces the content area and makes a footer come up from the real bottom edge,
                // instead of floating over content that has no idea it exists (the previous
                // Box+align(BottomCenter) overlay).
                // No navigationBarsPadding() here — MultiTaskProgressFooter applies gesture-nav
                // clearance to its own inner content instead, so its card can reach the true bottom
                // edge unconditionally. See its own doc comment for why.
                //
                // Local analysis and market research are unrelated features that can genuinely run
                // at once (e.g. background photo analysis while researching a different item's
                // price) — MultiTaskProgressFooter collapses both into one "N tasks running" card
                // when that happens, rather than either merging their state (one starting mid-run
                // would wipe out whatever the other was showing) or stacking two full-size cards.
                MultiTaskProgressFooter(
                    tasks =
                        buildList {
                            if (localAnalysisProgressState.label != null) {
                                add(
                                    ProgressFooterTask(
                                        id = "local-analysis",
                                        primaryText = localAnalysisProgressState.label ?: "",
                                        tertiaryText =
                                            localAnalysisProgressState.otherActiveCount
                                                .takeIf { it > 0 }
                                                ?.let { "and $it more also running" },
                                        startedAtMs = localAnalysisProgressState.startedAtMs,
                                        onCancel = localAnalysisProgressViewModel::cancel,
                                    ),
                                )
                            }
                            if (marketResearchProgressState.itemId != null) {
                                add(
                                    ProgressFooterTask(
                                        id = "market-research",
                                        primaryText = marketResearchProgressState.progress.phaseLabel(),
                                        secondaryText = marketResearchProgressState.progress?.detail?.takeIf { it.isNotBlank() },
                                        tertiaryText = marketResearchProgressState.progress?.countsLabel()?.takeIf { it.isNotBlank() },
                                        startedAtMs = marketResearchProgressState.startedAtMs,
                                        onCancel = marketResearchProgressViewModel::cancel,
                                        onViewDetails = {
                                            marketResearchProgressState.itemId?.let {
                                                navController.navigate(Screen.MarketResearch.createRoute(it))
                                            }
                                        },
                                    ),
                                )
                            }
                        },
                )
            }
        },
    ) { innerPadding ->
        // consumeWindowInsets: the footer and tabs already clear the system nav bar, so screens'
        // own Scaffolds mustn't add that clearance again above them.
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.fillMaxSize(),
                // Tab to tab slides by bar order; opening a screen and Back slide as push and pop.
                enterTransition = { TwoBitsMotion.enter(ShelfSnapTabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = false) },
                exitTransition = { TwoBitsMotion.exit(ShelfSnapTabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = false) },
                popEnterTransition = { TwoBitsMotion.enter(ShelfSnapTabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = true) },
                popExitTransition = { TwoBitsMotion.exit(ShelfSnapTabs.orderedRoutes, initialState.destination.route, targetState.destination.route, isPop = true) },
            ) {
                composable(Screen.Onboarding.route) {
                    OnboardingScreen(
                        onFinish = {
                            onboardingViewModel.markComplete()
                            navController.navigate(Screen.Inventory.route) {
                                popUpTo(Screen.Onboarding.route) { inclusive = true }
                            }
                        },
                    )
                }

                composable(Screen.Inventory.route) {
                    InventoryScreen(
                        onAddItem = { navController.navigate(Screen.Camera.createRoute()) },
                        onItemClick = { itemId ->
                            navController.navigate(Screen.ItemDetail.createRoute(itemId))
                        },
                        onSummaryClick = { navController.navigateToTab(Screen.Summary.route) },
                        onSettingsClick = { navController.navigateToTab(Screen.Settings.route) },
                    )
                }

                composable(
                    route = Screen.Camera.route,
                    arguments =
                        listOf(
                            navArgument("itemId") {
                                type = NavType.LongType
                                defaultValue = -1L
                            },
                        ),
                ) { backStackEntry ->
                    val cameraItemId = backStackEntry.arguments?.getLong("itemId") ?: -1L
                    CameraScreen(
                        onItemSaved = { itemId ->
                            navController.navigate(Screen.ItemDetail.createRoute(itemId)) {
                                popUpTo(Screen.Camera.route) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                        onOpenSettings = { navController.navigate(Screen.Settings.route) },
                        itemId = cameraItemId,
                    )
                }

                composable(
                    route = Screen.ItemDetail.route,
                    arguments = listOf(navArgument("itemId") { type = NavType.LongType }),
                ) { backStackEntry ->
                    val itemId = backStackEntry.arguments?.getLong("itemId") ?: -1L
                    val openListTab by backStackEntry.savedStateHandle
                        .getStateFlow("open_list_tab", false)
                        .collectAsState()
                    val chatChangedItem by backStackEntry.savedStateHandle
                        .getStateFlow(ITEM_CHAT_CHANGED, false)
                        .collectAsState()
                    ItemDetailScreen(
                        itemId = itemId,
                        onBack = { navController.popBackStack() },
                        onDeleted = {
                            navController.navigate(Screen.Inventory.route) {
                                popUpTo(Screen.Inventory.route) { inclusive = false }
                            }
                        },
                        onAddPhoto = { navController.navigate(Screen.Camera.createRoute(itemId)) },
                        onNavigateToMarketResearch = {
                            navController.navigate(Screen.MarketResearch.createRoute(itemId))
                        },
                        onNavigateToListingSummary = {
                            navController.navigate(Screen.ListingSummary.createRoute(itemId))
                        },
                        openListTabRequested = openListTab,
                        onOpenListTabConsumed = { backStackEntry.savedStateHandle["open_list_tab"] = false },
                        onOpenChat = { navController.navigate(Screen.ItemChat.createRoute(itemId)) },
                        chatChangedItem = chatChangedItem,
                        onChatChangeConsumed = { backStackEntry.savedStateHandle[ITEM_CHAT_CHANGED] = false },
                    )
                }

                composable(
                    route = Screen.ItemChat.route,
                    arguments = listOf(navArgument("itemId") { type = NavType.LongType }),
                ) { backStackEntry ->
                    val itemId = backStackEntry.arguments?.getLong("itemId") ?: -1L
                    ItemChatScreen(
                        itemId = itemId,
                        onBack = { changed ->
                            if (changed) {
                                navController.previousBackStackEntry?.savedStateHandle?.set(ITEM_CHAT_CHANGED, true)
                            }
                            navController.popBackStack()
                        },
                        onResearchAgain = {
                            navController.previousBackStackEntry?.savedStateHandle?.set(ITEM_CHAT_CHANGED, true)
                            navController.popBackStack()
                            navController.navigate(Screen.MarketResearch.createRoute(itemId))
                        },
                    )
                }

                composable(
                    route = Screen.MarketResearch.route,
                    arguments = listOf(navArgument("itemId") { type = NavType.LongType }),
                ) { backStackEntry ->
                    val itemId = backStackEntry.arguments?.getLong("itemId") ?: -1L
                    MarketResearchScreen(
                        itemId = itemId,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(
                    route = Screen.ListingSummary.route,
                    arguments = listOf(navArgument("itemId") { type = NavType.LongType }),
                ) { backStackEntry ->
                    val itemId = backStackEntry.arguments?.getLong("itemId") ?: -1L
                    ListingSummaryScreen(
                        itemId = itemId,
                        onBack = { navController.popBackStack() },
                        onGoToList = {
                            try {
                                navController
                                    .getBackStackEntry(Screen.ItemDetail.route)
                                    .savedStateHandle["open_list_tab"] = true
                            } catch (_: IllegalArgumentException) {
                            }
                            navController.popBackStack()
                        },
                    )
                }

                composable(Screen.Pro.route) {
                    ProScreen(onBack = { navController.popBackStack() })
                }

                composable(Screen.Summary.route) {
                    SummaryScreen(onBack = null)
                }

                composable(Screen.Settings.route) {
                    SettingsScreen(
                        onBack = navController.backIfPushedOverNonTab(),
                        onWhatsNew = { navController.navigate(Screen.WhatsNew.route) },
                        onAiConfig = { navController.navigate(Screen.AiConfig.route) },
                        onNavigateToServices = { navController.navigate(Screen.Services.route) },
                        onNavigateToPro = { navController.navigate(Screen.Pro.route) },
                        onNavigateToDebugLog = { navController.navigate(Screen.DebugLog.route) },
                    )
                }

                composable(Screen.WhatsNew.route) {
                    WhatsNewScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(Screen.AiConfig.route) {
                    com.shelfsnap.app.ui.settings.AIConfigScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(Screen.Services.route) {
                    ServicesScreen(onBack = { navController.popBackStack() })
                }

                composable(Screen.DebugLog.route) {
                    DebugLogScreen(onBack = { navController.popBackStack() })
                }
            }
            if (whatsNewState.isVisible && !suppressWhatsNew) {
                AppWhatsNewDialog(
                    title = whatsNewState.title,
                    categories = whatsNewState.categories,
                    confirmLabel = whatsNewState.confirmLabel,
                    onDismiss = whatsNewViewModel::dismiss,
                    onViewHistory = { navController.navigate(Screen.WhatsNew.route) },
                )
            }

            staleStartWarning?.let { entry ->
                CrashWarningDialog(
                    appName = "Shelf Snap",
                    likelyCause = "on-device AI",
                    opLabel = entry.op.orEmpty().removeSuffix("-start"),
                    onViewDebugLog = {
                        crashWarningViewModel.dismiss()
                        navController.navigate(Screen.DebugLog.route)
                    },
                    onDismiss = crashWarningViewModel::dismiss,
                )
            }
        } // Box
    } // Scaffold
}

/** [ProgressFooterTask.primaryText] while market research is running. */
private fun ResearchProgress?.phaseLabel(): String =
    when (this?.phase) {
        ResearchProgress.Phase.SEARCHING -> "Searching marketplaces…"
        ResearchProgress.Phase.VERIFYING -> "Verifying listings…"
        ResearchProgress.Phase.SYNTHESIZING -> "Analyzing with AI…"
        null -> "Starting research…"
    }

/** [ProgressFooterTask.tertiaryText] while market research is running. */
private fun ResearchProgress.countsLabel(): String =
    buildList {
        if (queriesRun > 0) add("$queriesRun ${if (queriesRun == 1) "query" else "queries"}")
        if (resultsFound > 0) add("$resultsFound found")
        if (pagesTarget > 0) add("$pagesConfirmed/$pagesTarget verified")
    }.joinToString(" · ")

/** Set on the item screen's back stack entry when the item chat changed the item. */
private const val ITEM_CHAT_CHANGED = "item_chat_changed"
