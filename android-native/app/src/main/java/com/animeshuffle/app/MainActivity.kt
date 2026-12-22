package com.animeshuffle.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {
    private val shuffleViewModel by viewModels<ShuffleViewModel> {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == ShuffleViewModel::class.java)
                val app = application as AnimeShuffleApplication
                return ShuffleViewModel(app.repository, app.catalog, app.api, app.cloud) as T
            }
        }
    }
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleReturn(intent)
    }
    private fun handleReturn(intent: android.content.Intent) {
        val uri=intent.data ?: return
        if (uri.scheme=="https" && uri.host=="animeshuffle.com" && uri.path=="/auth/callback") {
            intent.data=null
            shuffleViewModel.callback(uri)
        }
    }
    override fun onResume() {
        super.onResume()
        shuffleViewModel.foreground()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) handleReturn(intent)
        setContent {
            AnimeShuffleTheme {
                AnimeShuffleApp(shuffleViewModel)
            }
        }
    }
}
