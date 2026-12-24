package app.starreader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.pill
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// Contained loading indicator (Material 3 Expressive morphing shapes)
// ---------------------------------------------------------------------------------------------

private object LoadingShapes {
    val morphs: List<Morph> by lazy {
        val shapes = listOf(
            RoundedPolygon.star(numVerticesPerRadius = 10, innerRadius = 0.82f, rounding = CornerRounding(0.2f)),
            RoundedPolygon.star(numVerticesPerRadius = 9, innerRadius = 0.78f, rounding = CornerRounding(0.5f)),
            RoundedPolygon(numVertices = 5, rounding = CornerRounding(0.25f)),
            RoundedPolygon.pill(width = 2f, height = 1.1f),
            RoundedPolygon.star(numVerticesPerRadius = 8, innerRadius = 0.72f, rounding = CornerRounding(0.15f)),
            RoundedPolygon.star(numVerticesPerRadius = 4, innerRadius = 0.5f, rounding = CornerRounding(0.3f)),
            RoundedPolygon.rectangle(width = 2f, height = 1.4f, rounding = CornerRounding(0.7f, 1f)),
        )
        shapes.indices.map { Morph(shapes[it], shapes[(it + 1) % shapes.size]) }
    }
}

private fun fillPath(cubics: List<Cubic>, path: Path) {
    path.rewind()
    var first = true
    for (c in cubics) {
        if (first) {
            path.moveTo(c.anchor0X, c.anchor0Y)
            first = false
        }
        path.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
    }
    path.close()
}

@Composable
fun ContainedLoadingIndicator(
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    indicatorColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    val morphs = remember { LoadingShapes.morphs }
    val n = morphs.size
    val infinite = rememberInfiniteTransition(label = "loading")
    val cycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = n.toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = n * 620, easing = LinearEasing), RepeatMode.Restart),
        label = "cycle",
    )
    val path = remember { Path() }

    Canvas(modifier.size(48.dp)) {
        if (containerColor != Color.Transparent) {
            drawCircle(containerColor)
        }

        val p = progress?.invoke()?.coerceIn(0f, 1f)
        val t = if (p != null) p * (n - 1) else cycle
        val whole = floor(t)
        val index = whole.toInt().coerceIn(0, n - 1) % n
        val local = FastOutSlowInEasing.transform(((t - whole) / 0.6f).coerceIn(0f, 1f))
        val rotation = if (p != null) p * 360f else cycle / n * 360f

        fillPath(morphs[index].asCubics(local), path)
        val radius = size.minDimension * (36f / 48f) / 2f
        withTransform({
            translate(size.width / 2f, size.height / 2f)
            rotate(rotation, Offset.Zero)
            scale(radius, radius, Offset.Zero)
        }) {
            drawPath(path, indicatorColor)
        }
    }
}

/** Material 3 Expressive wavy linear progress indicator matching preview stroke/amplitude. */
@Composable
fun WavyProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    animateWave: Boolean = true,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val infinite = rememberInfiniteTransition(label = "wave")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = 1200, easing = LinearEasing), RepeatMode.Restart),
        label = "wavePhase",
    )
    val p = if (animateWave) phase else 0f

    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val w = size.width
        val cy = size.height / 2f
        val stroke = 2.8.dp.toPx()
        val amp = 1.65.dp.toPx()
        val activeX = w * clamped

        if (activeX < w) {
            drawLine(
                color = trackColor,
                start = Offset((activeX + 4.dp.toPx()).coerceAtMost(w), cy),
                end = Offset(w, cy),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        if (activeX > 1f) {
            val path = Path()
            val step = 4f
            val freq = 0.24f
            var x = 0f
            while (x <= activeX) {
                val y = cy + sin(x * freq - p) * amp
                if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                x += step
            }
            path.lineTo(activeX, cy + sin(activeX * freq - p) * amp)
            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Hide on scroll down, show on scroll up
// ---------------------------------------------------------------------------------------------

@Stable
class HideOnScrollState {
    var heightPx = 0f
    var hiddenPx by mutableFloatStateOf(0f)

    fun reset() {
        hiddenPx = 0f
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (heightPx > 0f) hiddenPx = (hiddenPx - available.y).coerceIn(0f, heightPx)
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y > 0f) hiddenPx = 0f
            return Offset.Zero
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Expressive motion helpers
// ---------------------------------------------------------------------------------------------

@Composable
fun Modifier.bounceOnSelect(selected: Boolean): Modifier {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.04f else 1f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "chipBounce",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// ---------------------------------------------------------------------------------------------
// Crisp Lucide-exact 24x24 vector icons (matches web preview stroke weight & silhouette)
// ---------------------------------------------------------------------------------------------

private fun DrawScope.drawSvgPath(
    d: String,
    color: Color,
    strokeWidth: Float = 2f,
    filled: Boolean = false,
) {
    val scale = size.minDimension / 24f
    val path = PathParser().parsePathString(d).toPath()
    withTransform({
        scale(scale, scale, Offset.Zero)
    }) {
        if (filled) {
            drawPath(path, color)
        } else {
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
fun ThemeToggleIcon(isDark: Boolean, modifier: Modifier = Modifier.size(20.dp), tint: Color = LocalContentColor.current) {
    val spin by animateFloatAsState(
        targetValue = if (isDark) 180f else 0f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "themeSpin",
    )
    Canvas(modifier.graphicsLayer { rotationZ = spin }) {
        if (isDark) {
            // Lucide Sun
            val s = size.minDimension / 24f
            withTransform({ scale(s, s, Offset.Zero) }) {
                drawCircle(tint, radius = 4f, center = Offset(12f, 12f), style = Stroke(2f))
            }
            drawSvgPath(
                "M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41",
                tint,
                strokeWidth = 2f,
            )
        } else {
            // Lucide Moon
            drawSvgPath("M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z", tint, strokeWidth = 2f)
        }
    }
}

@Composable
fun RefreshIcon(modifier: Modifier = Modifier.size(20.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide RefreshCw
        drawSvgPath(
            "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8M21 3v5h-5M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16M8 16H3v5",
            tint,
            strokeWidth = 2f,
        )
    }
}

@Composable
fun ArrowBackIcon(modifier: Modifier = Modifier.size(20.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide ArrowLeft
        drawSvgPath("M19 12H5M12 19l-7-7 7-7", tint, strokeWidth = 2.1f)
    }
}

@Composable
fun ArrowUpIcon(modifier: Modifier = Modifier.size(22.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide ArrowUp
        drawSvgPath("M12 19V5M5 12l7-7 7 7", tint, strokeWidth = 2.2f)
    }
}

@Composable
fun ShareIcon(modifier: Modifier = Modifier.size(18.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Share2
        val s = size.minDimension / 24f
        withTransform({ scale(s, s, Offset.Zero) }) {
            drawCircle(tint, radius = 3f, center = Offset(18f, 5f), style = Stroke(2f))
            drawCircle(tint, radius = 3f, center = Offset(6f, 12f), style = Stroke(2f))
            drawCircle(tint, radius = 3f, center = Offset(18f, 19f), style = Stroke(2f))
        }
        drawSvgPath("M8.59 13.51l6.83 3.98M15.41 6.51l-6.82 3.98", tint, strokeWidth = 2f)
    }
}

@Composable
fun CloseIcon(modifier: Modifier = Modifier.size(18.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide X
        drawSvgPath("M18 6L6 18M6 6l12 12", tint, strokeWidth = 2.1f)
    }
}

@Composable
fun CheckIcon(modifier: Modifier = Modifier.size(16.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Check
        drawSvgPath("M20 6L9 17l-5-5", tint, strokeWidth = 2.6f)
    }
}

@Composable
fun ExternalLinkIcon(modifier: Modifier = Modifier.size(14.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide ExternalLink
        drawSvgPath("M15 3h6v6M10 14L21 3M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6", tint, strokeWidth = 2f)
    }
}

@Composable
fun PlayIcon(modifier: Modifier = Modifier.size(20.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Play (filled)
        drawSvgPath("M6 4l14 8-14 8V4z", tint, filled = true)
    }
}

@Composable
fun PauseIcon(modifier: Modifier = Modifier.size(24.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Pause (filled rounded bars)
        drawSvgPath("M6 4h4v16H6zM14 4h4v16h-4z", tint, filled = true)
    }
}

@Composable
fun SkipIcon(forward: Boolean, modifier: Modifier = Modifier.size(18.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide SkipForward / SkipBack
        if (forward) {
            drawSvgPath("M5 4l10 8-10 8V4zM19 5v14", tint, strokeWidth = 2f)
        } else {
            drawSvgPath("M19 20L9 12l10-8v16zM5 19V5", tint, strokeWidth = 2f)
        }
    }
}

@Composable
fun SparkleIcon(modifier: Modifier = Modifier.size(18.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Sparkles
        drawSvgPath(
            "M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z",
            tint,
            strokeWidth = 2f,
        )
        drawSvgPath("M20 3v4M22 5h-4M4 17v2M5 18H3", tint, strokeWidth = 1.9f)
    }
}

@Composable
fun BookmarkIcon(filled: Boolean, modifier: Modifier = Modifier.size(19.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Bookmark
        val d = "M19 21l-7-4-7 4V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v16z"
        drawSvgPath(d, tint, strokeWidth = if (filled) 2.2f else 2f, filled = filled)
    }
}

@Composable
fun FeedIcon(filled: Boolean, modifier: Modifier = Modifier.size(19.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Newspaper (keeps crisp details in both active and inactive states)
        val stroke = if (filled) 2.25f else 1.85f
        drawSvgPath(
            "M4 22h16a2 2 0 0 0 2-2V4a2 2 0 0 0-2-2H8a2 2 0 0 0-2 2v16a2 2 0 0 1-2 2Zm0 0a2 2 0 0 1-2-2v-9c0-1.1.9-2 2-2h2",
            tint,
            strokeWidth = stroke,
        )
        drawSvgPath("M18 14h-8M15 18h-5M10 6h8v4h-8V6Z", tint, strokeWidth = stroke)
    }
}

@Composable
fun DiscoverIcon(filled: Boolean, modifier: Modifier = Modifier.size(19.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Compass (keeps needle visible when selected)
        val stroke = if (filled) 2.25f else 1.85f
        val s = size.minDimension / 24f
        withTransform({ scale(s, s, Offset.Zero) }) {
            drawCircle(tint, radius = 10f, center = Offset(12f, 12f), style = Stroke(stroke))
        }
        drawSvgPath("M16.24 7.76l-2.12 6.36-6.36 2.12 2.12-6.36 6.36-2.12z", tint, strokeWidth = stroke, filled = filled)
    }
}

@Composable
fun DownloadIcon(modifier: Modifier = Modifier.size(18.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Download
        drawSvgPath("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3", tint, strokeWidth = 2f)
    }
}

@Composable
fun SettingsGearIcon(modifier: Modifier = Modifier.size(19.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        // Lucide Settings (authentic 8-tooth gear)
        drawSvgPath(
            "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z",
            tint,
            strokeWidth = 1.9f,
        )
        val s = size.minDimension / 24f
        withTransform({ scale(s, s, Offset.Zero) }) {
            drawCircle(tint, radius = 3f, center = Offset(12f, 12f), style = Stroke(1.9f))
        }
    }
}

/** Animated bookmark icon with distinct pop-up+twist on add vs soft settle on remove. */
@Composable
fun AnimatedBookmarkIcon(
    filled: Boolean,
    modifier: Modifier = Modifier.size(19.dp),
    tint: Color = LocalContentColor.current,
) {
    val scale = remember { Animatable(1f) }
    val tilt = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    val first = remember { mutableStateOf(true) }

    LaunchedEffect(filled) {
        if (first.value) {
            first.value = false
            return@LaunchedEffect
        }
        coroutineScope {
            if (filled) {
                ring.snapTo(0.01f)
                scale.snapTo(0.82f)
                tilt.snapTo(-8f)
                launch { scale.animateTo(1f, ExpressiveMotion.bouncy()) }
                launch { tilt.animateTo(0f, ExpressiveMotion.spatialFast()) }
                launch {
                    ring.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
                    ring.snapTo(0f)
                }
            } else {
                scale.snapTo(1.06f)
                tilt.snapTo(8f)
                launch { scale.animateTo(1f, ExpressiveMotion.effectsDefault()) }
                launch { tilt.animateTo(0f, ExpressiveMotion.effectsDefault()) }
            }
        }
    }

    Box(contentAlignment = Alignment.Center) {
        if (ring.value > 0f) {
            Canvas(Modifier.size(34.dp)) {
                drawCircle(
                    color = tint.copy(alpha = (1f - ring.value) * 0.6f),
                    radius = size.minDimension * (0.28f + ring.value * 0.48f),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        BookmarkIcon(
            filled = filled,
            tint = tint,
            modifier = modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = tilt.value
                translationY = if (filled && scale.value > 1.02f) -4.dp.toPx() * (scale.value - 1f) * 3f else 0f
            },
        )
    }
}

/** M3 Expressive refresh pill housing morphing organic shapes + completion check state. */
@Composable
fun ExpressiveRefreshPill(
    label: String,
    refreshing: Boolean,
    done: Boolean = false,
    progress: (() -> Float)? = null,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "refreshPillBg",
    )
    val fg by animateColorAsState(
        targetValue = if (done) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "refreshPillFg",
    )
    val border = if (done) null else BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bg,
        contentColor = fg,
        border = border,
        shadowElevation = 10.dp,
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (done) {
                Box(
                    modifier = Modifier.size(28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CheckIcon(modifier = Modifier.size(16.dp), tint = fg)
                }
            } else {
                ContainedLoadingIndicator(
                    modifier = Modifier.size(28.dp),
                    progress = if (refreshing) null else progress,
                    containerColor = Color.Transparent,
                    indicatorColor = fg,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

/** Live audio equalizer bars for the expressive Narration Studio player. */
@Composable
fun EqualizerBars(
    playing: Boolean,
    color: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "eq")
    val p1 by infinite.animateFloat(0.25f, 1f, infiniteRepeatable(tween(460), RepeatMode.Reverse), label = "e1")
    val p2 by infinite.animateFloat(0.95f, 0.28f, infiniteRepeatable(tween(380), RepeatMode.Reverse), label = "e2")
    val p3 by infinite.animateFloat(0.35f, 0.92f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "e3")
    val p4 by infinite.animateFloat(0.8f, 0.25f, infiniteRepeatable(tween(410), RepeatMode.Reverse), label = "e4")
    val bars = if (playing) listOf(p1, p2, p3, p4) else listOf(0.28f, 0.28f, 0.28f, 0.28f)

    Canvas(modifier.size(width = 20.dp, height = 18.dp)) {
        val barW = 3.dp.toPx()
        val gap = (size.width - barW * 4) / 3f
        bars.forEachIndexed { idx, frac ->
            val h = size.height * frac.coerceIn(0.2f, 1f)
            drawRoundRect(
                color = color,
                topLeft = Offset(idx * (barW + gap), (size.height - h) / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f),
            )
        }
    }
}
