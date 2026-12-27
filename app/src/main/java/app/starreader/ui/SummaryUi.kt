package app.starreader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private data class ParsedSummary(val takeaway: String, val bullets: List<String>, val why: String?)

private fun isBullet(line: String) = line.startsWith("\u2022") || line.startsWith("- ") || line.startsWith("* ")

private fun parseSummary(raw: String): ParsedSummary {
    val lines = raw.replace("**", "").lines().map { it.trim() }.filter { it.isNotEmpty() }
    val bullets = lines.filter(::isBullet).map { it.trimStart('\u2022', '-', '*', ' ').trim() }
    val why = lines.firstOrNull { it.startsWith("Why it matters", ignoreCase = true) }
        ?.substringAfter(":")?.trim()
    val takeaway = lines.firstOrNull { !isBullet(it) && !it.startsWith("Why it matters", ignoreCase = true) }
        ?: raw.trim()
    return ParsedSummary(takeaway, bullets, why)
}

/** Smooth staggered entrance matching preview animation delays without fighting sheet layout. */
@Composable
private fun StaggeredItem(index: Int, content: @Composable () -> Unit) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index * 65L)
        show = true
    }
    AnimatedVisibility(
        visible = show,
        enter = fadeIn(ExpressiveMotion.effectsDefault()) +
            slideInVertically(ExpressiveMotion.spatialDefault()) { it / 4 },
    ) { content() }
}

@Composable
fun SummarySheet(
    state: SummaryState,
    open: Boolean,
    onDismiss: () -> Unit,
    onRegenerate: () -> Unit,
    onChangeKey: () -> Unit,
) {
    val lastShown = remember { mutableStateOf<SummaryState?>(null) }
    if (open) lastShown.value = state
    val shown = if (open) state else lastShown.value

    ExpressiveBlurSheet(
        open = open,
        onDismiss = onDismiss,
        cornerRadius = 32.dp,
        maxHeightFraction = 0.82f,
        horizontalPadding = 24.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        SparkleIcon(Modifier.size(24.dp), MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            "Article summary",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 18.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.2).sp,
                            ),
                        )
                        Text(
                            "Concise brief from the story text",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp).clip(CircleShape),
                ) {
                    CloseIcon(Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            when (shown) {
                is SummaryState.Loading -> Row(
                    Modifier.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ContainedLoadingIndicator(Modifier.size(42.dp))
                    Text(
                        "Reading the article\u2026",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }

                is SummaryState.Streaming -> {
                    val p = remember(shown.partial) { parseSummary(shown.partial) }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            p.takeaway,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = FrauncesFamily,
                                fontSize = 21.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.45).sp,
                            ),
                        )
                        if (p.bullets.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                p.bullets.forEach { b ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        Box(
                                            Modifier
                                                .padding(top = 8.dp)
                                                .size(10.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                        Text(
                                            b,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontFamily = FrauncesFamily,
                                                fontSize = 16.sp,
                                                lineHeight = 25.6.sp,
                                                letterSpacing = (-0.05).sp,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                        p.why?.takeIf { it.isNotBlank() }?.let { why ->
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    why,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    }
                }

                is SummaryState.Ready -> {
                    val p = remember(shown.text) { parseSummary(shown.text) }
                    StaggeredItem(0) {
                        Text(
                            p.takeaway,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = FrauncesFamily,
                                fontSize = 21.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.45).sp,
                            ),
                        )
                    }
                    if (p.bullets.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            p.bullets.forEachIndexed { i, b ->
                                StaggeredItem(i + 1) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        Box(
                                            Modifier
                                                .padding(top = 8.dp)
                                                .size(10.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                        Text(
                                            b,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontFamily = FrauncesFamily,
                                                fontSize = 16.sp,
                                                lineHeight = 25.6.sp,
                                                letterSpacing = (-0.05).sp,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    p.why?.takeIf { it.isNotBlank() }?.let { why ->
                        StaggeredItem(p.bullets.size + 1) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Why it matters",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                    Text(
                                        why,
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 15.sp,
                                            lineHeight = 23.5.sp,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "Generated from the article text. Check the original story for anything important.",
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .clickable(onClick = onRegenerate)
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(
                                "Summarise again",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onChangeKey)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                "API key",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                is SummaryState.Error -> {
                    Text(
                        shown.message,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onRegenerate,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Text("Try again", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onChangeKey)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                "API key",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                else -> Spacer(Modifier)
            }
        }
    }
}

@Composable
fun GeminiKeyDialog(
    hasExistingKey: Boolean,
    confirmLabel: String,
    onSave: (key: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(32.dp),
        icon = { SparkleIcon(Modifier.size(28.dp), MaterialTheme.colorScheme.primary) },
        title = { Text("Gemini API key", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Paste a key from Google AI Studio. It stays saved on this phone across app updates and powers both AI summaries and live narration.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (hasExistingKey) {
                    Text(
                        "A key is already saved. Paste a new one below to replace it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(key) },
                enabled = key.isNotBlank(),
                shape = CircleShape,
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
