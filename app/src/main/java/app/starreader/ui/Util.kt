package app.starreader.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import app.starreader.data.Sources
import coil3.compose.AsyncImage

/** Bold variant of a style: our stand-in for M3's "emphasized" type without private APIs. */
val TextStyle.emphasized: TextStyle get() = copy(fontWeight = FontWeight.Bold)

fun openInBrowser(context: Context, url: String) {
    // The selector makes Android pick the default *browser*, so this never loops back into this app.
    val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER).apply {
        data = Uri.parse(url)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No browser found", Toast.LENGTH_SHORT).show()
    }
}

fun shareLink(context: Context, title: String, url: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, if (title.isBlank()) url else "$title\n$url")
    }
    context.startActivity(Intent.createChooser(send, null))
}

/** Image with a tonal placeholder that fades in when it arrives; hero images try the larger style first. */
@Composable
fun NewsImage(url: String?, source: String, hq: Boolean, modifier: Modifier = Modifier) {
    val high = remember(url, source) { url?.let { Sources.highRes(source, it) } }
    var useOriginal by remember(url) { mutableStateOf(!hq) }
    var loaded by remember(url, useOriginal) { mutableStateOf(false) }
    val fade by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = tween(durationMillis = 350),
        label = "imageFade",
    )
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        AsyncImage(
            model = if (useOriginal) url else high,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade },
            onSuccess = { loaded = true },
            onError = { useOriginal = true },
        )
    }
}
