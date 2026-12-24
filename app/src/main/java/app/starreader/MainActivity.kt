package app.starreader

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.starreader.ui.AppRoot
import app.starreader.ui.NewsViewModel
import app.starreader.ui.StarReaderTheme
import app.starreader.widget.RefreshWorker

class MainActivity : ComponentActivity() {
    private val vm: NewsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RefreshWorker.schedule(this)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val override by vm.darkOverride.collectAsStateWithLifecycle()
            val amoled by vm.amoled.collectAsStateWithLifecycle()
            val useWallpaperColor by vm.useWallpaperColor.collectAsStateWithLifecycle()
            val dark = override ?: isSystemInDarkTheme()

            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                )
                onDispose {}
            }

            StarReaderTheme(darkTheme = dark, amoled = amoled, useWallpaperColor = useWallpaperColor) {
                AppRoot(vm, dark)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent?.data?.toString()?.let(vm::openUrl)
    }
}
