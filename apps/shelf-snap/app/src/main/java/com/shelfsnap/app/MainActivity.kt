package com.shelfsnap.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.repository.ItemRepository
import com.shelfsnap.app.ui.navigation.AppNavigation
import com.shelfsnap.app.ui.theme.ShelfSnapTheme
import com.shelfsnap.app.util.copySharedPhotos
import com.shelfsnap.app.util.sharedPhotosOf
import com.twobits.design.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var itemRepository: ItemRepository

    /** A draft made from photos another app shared; the navigation opens it, then clears it. */
    private val openItem = MutableStateFlow<Long?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShare(intent)
    }

    /** Photos shared to Shelf Snap (from Hoardr, the gallery or any app) become a new draft item. */
    private fun takeShare(intent: Intent?) {
        val shared = sharedPhotosOf(intent, packageName) { host -> packageManager.resolveContentProvider(host, 0)?.packageName } ?: return
        lifecycleScope.launch {
            val paths = withContext(Dispatchers.IO) { copySharedPhotos(applicationContext, shared.uris) }
            if (paths.isEmpty()) return@launch
            openItem.value = itemRepository.save(Item(photoPaths = paths, title = shared.title, isDraft = true))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) takeShare(intent)
        val uiTestRoute = intent.getStringExtra(EXTRA_UI_TEST_ROUTE).takeIf { BuildConfig.DEBUG }
        val suppressUiTestDialogs = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_UI_TEST_SUPPRESS_DIALOGS, false)
        val themeModeFlow = itemRepository.observeThemeMode()
        setContent {
            val themeMode by themeModeFlow.collectAsState(initial = ThemeMode.SYSTEM)
            ShelfSnapTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    val pending by openItem.collectAsState()
                    AppNavigation(
                        uiTestStartDestination = uiTestRoute,
                        suppressWhatsNew = suppressUiTestDialogs,
                        openItemId = pending,
                        onItemOpened = { openItem.value = null },
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_UI_TEST_ROUTE = "twobits.ui_test.route"
        const val EXTRA_UI_TEST_SUPPRESS_DIALOGS = "twobits.ui_test.suppress_dialogs"
    }
}
