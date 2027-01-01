package com.twobits.hoardr

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twobits.appkit.AppKitTheme
import com.twobits.appkit.ui.AppShellViewModel
import com.twobits.hoardr.data.HoardrAlerts
import com.twobits.hoardr.ui.HoardrAccent
import com.twobits.hoardr.ui.HoardrNavigation
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /** The item a tapped value alert points at; the navigation opens it, then clears it. */
    private val openItem = MutableStateFlow<Long?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        itemFrom(intent)
    }

    private fun itemFrom(intent: Intent?) {
        intent?.getLongExtra(HoardrAlerts.EXTRA_ITEM_ID, 0L)?.takeIf { it > 0 }?.let { openItem.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) itemFrom(intent)
        enableEdgeToEdge()
        setContent {
            val shell: AppShellViewModel = hiltViewModel()
            val mode by shell.themeMode.collectAsStateWithLifecycle()
            AppKitTheme(HoardrAccent, mode) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val pending by openItem.collectAsStateWithLifecycle()
                    HoardrNavigation(openItem = pending, onItemOpened = { openItem.value = null })
                }
            }
        }
    }
}
