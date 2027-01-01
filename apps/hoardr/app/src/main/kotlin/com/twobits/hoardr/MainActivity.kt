package com.twobits.hoardr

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
import com.twobits.hoardr.ui.HoardrAccent
import com.twobits.hoardr.ui.HoardrNavigation
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val shell: AppShellViewModel = hiltViewModel()
            val mode by shell.themeMode.collectAsStateWithLifecycle()
            AppKitTheme(HoardrAccent, mode) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    HoardrNavigation()
                }
            }
        }
    }
}
