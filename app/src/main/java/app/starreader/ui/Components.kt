package app.starreader.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.PI
import kotlin.math.cos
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
        drawCircle(containerColor)

        val p = progress?.invoke()?.coerceIn(0f, 1f)
        val t = if (p != null) p * (n - 1) else cycle
        val whole = floor(t)
        val index = whole.toInt().coerceIn(0, n - 1) % n
        val local = FastOutSlowInEasing.transform(((t - whole) / 0.6f).coerceIn(0f, 1f))
        val rotation = if (p != null) p * 360f else cycle / n * 360f

        fillPath(morphs[index].asCubics(local), path)
        val radius = size.minDimension * (38f / 48f) / 2f
        withTransform({
            translate(size.width / 2f, size.height / 2f)
            rotate(rotation, Offset.Zero)
            scale(radius, radius, Offset.Zero)
        }) {
            drawPath(path, indicatorColor)
        }
    }
}

/** Material 3 Expressive wavy linear progress indicator used for article reading progress & APK downloads. */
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
        val stroke = 3.dp.toPx()
        val amp = 1.8.dp.toPx()
        val activeX = w * clamped

        // Unfilled track
        if (activeX < w) {
            drawLine(
                color = trackColor,
                start = Offset((activeX + 4.dp.toPx()).coerceAtMost(w), cy),
                end = Offset(w, cy),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        // Filled sinusoidal wave
        if (activeX > 1f) {
            val path = Path()
            val step = 4f
            val freq = 0.22f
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
        targetValue = if (selected) 1.05f else 1f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "chipBounce",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// ---------------------------------------------------------------------------------------------
// Crisp custom drawn vector icons (keeps APK tiny without material-icons-extended)
// ---------------------------------------------------------------------------------------------

@Composable
fun ThemeToggleIcon(isDark: Boolean, tint: Color = LocalContentColor.current) {
    val spin by animateFloatAsState(
        targetValue = if (isDark) 360f else 0f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "themeSpin",
    )
    Canvas(Modifier.size(22.dp).graphicsLayer { rotationZ = spin }) {
        val c = center
        val r = size.minDimension / 2f
        if (isDark) {
            drawCircle(tint, radius = r * 0.42f, center = c)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val dx = cos(a).toFloat()
                val dy = sin(a).toFloat()
                drawLine(
                    color = tint,
                    start = Offset(c.x + dx * r * 0.66f, c.y + dy * r * 0.66f),
                    end = Offset(c.x + dx * r * 0.95f, c.y + dy * r * 0.95f),
                    strokeWidth = r * 0.14f,
                    cap = StrokeCap.Round,
                )
            }
        } else {
            val outer = Path().apply { addOval(Rect(center = c, radius = r * 0.8f)) }
            val bite = Path().apply {
                addOval(Rect(center = Offset(c.x + r * 0.42f, c.y - r * 0.32f), radius = r * 0.66f))
            }
            drawPath(Path.combine(PathOperation.Difference, outer, bite), tint)
        }
    }
}

@Composable
fun PauseIcon(modifier: Modifier = Modifier.size(24.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val barW = w * 0.2f
        val gap = w * 0.16f
        val left = (w - 2 * barW - gap) / 2f
        val r = CornerRadius(barW / 2f, barW / 2f)
        drawRoundRect(tint, Offset(left, h * 0.2f), Size(barW, h * 0.6f), r)
        drawRoundRect(tint, Offset(left + barW + gap, h * 0.2f), Size(barW, h * 0.6f), r)
    }
}

@Composable
fun SkipIcon(forward: Boolean, modifier: Modifier = Modifier.size(24.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val tri = Path().apply {
            if (forward) {
                moveTo(w * 0.22f, h * 0.22f)
                lineTo(w * 0.68f, h * 0.5f)
                lineTo(w * 0.22f, h * 0.78f)
            } else {
                moveTo(w * 0.78f, h * 0.22f)
                lineTo(w * 0.32f, h * 0.5f)
                lineTo(w * 0.78f, h * 0.78f)
            }
            close()
        }
        drawPath(tri, tint)
        val barX = if (forward) w * 0.74f else w * 0.19f
        drawRoundRect(tint, Offset(barX, h * 0.22f), Size(w * 0.07f, h * 0.56f), CornerRadius(w * 0.035f))
    }
}

@Composable
fun SparkleIcon(modifier: Modifier = Modifier.size(24.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        fun star(cx: Float, cy: Float, r: Float) = Path().apply {
            moveTo(cx, cy - r)
            quadraticTo(cx, cy, cx + r, cy)
            quadraticTo(cx, cy, cx, cy + r)
            quadraticTo(cx, cy, cx - r, cy)
            quadraticTo(cx, cy, cx, cy - r)
            close()
        }
        val s = size.minDimension
        drawPath(star(s * 0.42f, s * 0.58f, s * 0.40f), tint)
        drawPath(star(s * 0.78f, s * 0.22f, s * 0.17f), tint)
    }
}

@Composable
fun BookmarkIcon(filled: Boolean, modifier: Modifier = Modifier.size(22.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.24f, h * 0.16f)
            lineTo(w * 0.76f, h * 0.16f)
            lineTo(w * 0.76f, h * 0.84f)
            lineTo(w * 0.5f, h * 0.65f)
            lineTo(w * 0.24f, h * 0.84f)
            close()
        }
        if (filled) {
            drawPath(path, tint)
        } else {
            drawPath(path, tint, style = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun FeedIcon(filled: Boolean, modifier: Modifier = Modifier.size(22.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.085f
        val rect = Rect(w * 0.16f, h * 0.18f, w * 0.84f, h * 0.82f)
        if (filled) {
            drawRoundRect(tint, rect.topLeft, rect.size, CornerRadius(w * 0.14f))
        } else {
            drawRoundRect(tint, rect.topLeft, rect.size, CornerRadius(w * 0.14f), style = Stroke(stroke))
            drawLine(tint, Offset(w * 0.3f, h * 0.38f), Offset(w * 0.7f, h * 0.38f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.3f, h * 0.54f), Offset(w * 0.58f, h * 0.54f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.3f, h * 0.68f), Offset(w * 0.7f, h * 0.68f), stroke, StrokeCap.Round)
        }
    }
}

@Composable
fun DiscoverIcon(filled: Boolean, modifier: Modifier = Modifier.size(22.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.38f
        val stroke = size.minDimension * 0.085f
        if (filled) {
            drawCircle(tint, radius = r, center = c)
        } else {
            drawCircle(tint, radius = r, center = c, style = Stroke(stroke))
            val needle = Path().apply {
                moveTo(c.x + r * 0.45f, c.y - r * 0.45f)
                lineTo(c.x + r * 0.15f, c.y + r * 0.15f)
                lineTo(c.x - r * 0.45f, c.y + r * 0.45f)
                lineTo(c.x - r * 0.15f, c.y - r * 0.15f)
                close()
            }
            drawPath(needle, tint)
        }
    }
}

@Composable
fun DownloadIcon(modifier: Modifier = Modifier.size(22.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val s = w * 0.09f
        drawLine(tint, Offset(w * 0.5f, h * 0.18f), Offset(w * 0.5f, h * 0.64f), s, StrokeCap.Round)
        val arrow = Path().apply {
            moveTo(w * 0.3f, h * 0.48f)
            lineTo(w * 0.5f, h * 0.68f)
            lineTo(w * 0.7f, h * 0.48f)
        }
        drawPath(arrow, tint, style = Stroke(s, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.22f, h * 0.82f), Offset(w * 0.78f, h * 0.82f), s, StrokeCap.Round)
    }
}

@Composable
fun SettingsGearIcon(modifier: Modifier = Modifier.size(22.dp), tint: Color = LocalContentColor.current) {
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.30f
        val stroke = size.minDimension * 0.09f
        drawCircle(tint, radius = r, center = c, style = Stroke(stroke))
        for (i in 0 until 6) {
            val a = Math.toRadians(i * 60.0)
            val dx = cos(a).toFloat()
            val dy = sin(a).toFloat()
            drawLine(
                color = tint,
                start = Offset(c.x + dx * r * 1.1f, c.y + dy * r * 1.1f),
                end = Offset(c.x + dx * r * 1.48f, c.y + dy * r * 1.48f),
                strokeWidth = stroke * 1.05f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** Animated bookmark icon with distinct pop-up+twist on add vs soft settle on remove. */
@Composable
fun AnimatedBookmarkIcon(
    filled: Boolean,
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = LocalContentColor.current,
) {
    val scale = remember { androidx.compose.animation.core.Animatable(1f) }
    val tilt = remember { androidx.compose.animation.core.Animatable(0f) }
    val ring = remember { androidx.compose.animation.core.Animatable(0f) }
    val first = remember { androidx.compose.runtime.mutableStateOf(true) }

    androidx.compose.runtime.LaunchedEffect(filled) {
        if (first.value) {
            first.value = false
            return@LaunchedEffect
        }
        coroutineScope {
            if (filled) {
                ring.snapTo(0.01f)
                scale.snapTo(0.78f)
                tilt.snapTo(-10f)
                launch { scale.animateTo(1f, ExpressiveMotion.bouncy()) }
                launch { tilt.animateTo(0f, ExpressiveMotion.spatialFast()) }
                launch {
                    ring.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
                    ring.snapTo(0f)
                }
            } else {
                scale.snapTo(1.06f)
                tilt.snapTo(9f)
                launch { scale.animateTo(1f, ExpressiveMotion.effectsDefault()) }
                launch { tilt.animateTo(0f, ExpressiveMotion.effectsDefault()) }
            }
        }
    }

    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
        if (ring.value > 0f) {
            Canvas(Modifier.size(34.dp)) {
                drawCircle(
                    color = tint.copy(alpha = (1f - ring.value) * 0.55f),
                    radius = size.minDimension * (0.28f + ring.value * 0.45f),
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
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "refreshPillBg",
    )
    val fg by androidx.compose.animation.animateColorAsState(
        targetValue = if (done) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "refreshPillFg",
    )
    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = androidx.compose.foundation.shape.CircleShape,
        color = bg,
        contentColor = fg,
        shadowElevation = 8.dp,
        tonalElevation = 4.dp,
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.padding(start = 6.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            if (done) {
                Canvas(Modifier.size(28.dp)) {
                    val s = size.minDimension
                    val path = Path().apply {
                        moveTo(s * 0.25f, s * 0.52f)
                        lineTo(s * 0.43f, s * 0.70f)
                        lineTo(s * 0.76f, s * 0.34f)
                    }
                    drawPath(path, fg, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            } else {
                ContainedLoadingIndicator(
                    modifier = Modifier.size(30.dp),
                    progress = if (refreshing) null else progress,
                    containerColor = Color.Transparent,
                    indicatorColor = fg,
                )
            }
            androidx.compose.material3.Text(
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

    Canvas(modifier.size(width = 22.dp, height = 18.dp)) {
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
