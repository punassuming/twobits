package com.twobits.hoardr

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.twobits.appkit.AppKitTheme
import com.twobits.appkit.ui.AppShellViewModel
import com.twobits.hoardr.data.HoardrAlerts
import com.twobits.hoardr.data.HoardrRepository
import com.twobits.hoardr.ui.HoardrAccent
import com.twobits.hoardr.ui.HoardrNavigation
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /** The item a tapped value alert points at; the navigation opens it, then clears it. */
    private val openItem = MutableStateFlow<Long?>(null)

    @Inject lateinit var repository: HoardrRepository

    /** Set when another app shared photos: the navigation opens the snap screen with them. */
    private val openSnap = MutableStateFlow(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        itemFrom(intent)
        takeShare(intent)
    }

    /** Images shared to Hoardr (from Given, the gallery or any app), read as new items. */
    private fun takeShare(intent: Intent?) {
        if (intent == null || intent.type?.startsWith("image/") != true) return
        val uris =
            when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> return
            }.filter { it.scheme == ContentResolver.SCHEME_CONTENT && !isOwnProvider(it) }
                .take(MAX_SHARED)
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) { uris.mapNotNull { repository.importPhoto(it) } }
            if (files.isEmpty()) return@launch
            repository.offerShared(files)
            openSnap.value = true
        }
    }

    private fun itemFrom(intent: Intent?) {
        intent?.getLongExtra(HoardrAlerts.EXTRA_ITEM_ID, 0L)?.takeIf { it > 0 }?.let { openItem.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            itemFrom(intent)
            takeShare(intent)
        }
        enableEdgeToEdge()
        setContent {
            val shell: AppShellViewModel = hiltViewModel()
            val mode by shell.themeMode.collectAsStateWithLifecycle()
            AppKitTheme(HoardrAccent, mode) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val pending by openItem.collectAsStateWithLifecycle()
                    val snap by openSnap.collectAsStateWithLifecycle()
                    HoardrNavigation(
                        openItem = pending,
                        onItemOpened = { openItem.value = null },
                        openSnap = snap,
                        onSnapOpened = { openSnap.value = false },
                    )
                }
            }
        }
    }

    /** Served by Hoardr itself: compared by host, since an authority can carry a user prefix ("0@…"). */
    private fun isOwnProvider(uri: Uri): Boolean {
        val host = uri.host ?: return true
        return host.startsWith(packageName) || packageManager.resolveContentProvider(host, 0)?.packageName == packageName
    }

    private companion object {
        const val MAX_SHARED = 12
    }
}
