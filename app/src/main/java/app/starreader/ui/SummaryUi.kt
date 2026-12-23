@file:OptIn(ExperimentalMaterial3Api::class)

package app.starreader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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

/** Each piece of the summary springs in a beat after the one before. */
@Composable
private fun Staggered(index: Int, content: @Composable () -> Unit) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index * 80L)
        show = true
    }
    AnimatedVisibility(
        visible = show,
        enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow)) { it / 3 },
    ) { content() }
}

@Composable
fun SummarySheet(
    state: SummaryState,
    onDismiss: () -> Unit,
    onRegenerate: () -> Unit,
    onChangeKey: () -> Unit,
) {
    if (state is SummaryState.Hidden || state is SummaryState.NeedKey) return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    SparkleIcon(Modifier.size(28.dp), MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column {
                    Text("AI summary", style = MaterialTheme.typography.titleLarge.emphasized)
                    Text(
                        "Made by Gemini",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (state) {
                is SummaryState.Loading -> Row(
                    Modifier.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ContainedLoadingIndicator()
                    Text("Reading the article\u2026", style = MaterialTheme.typography.titleMedium)
                }

                is SummaryState.Ready -> {
                    val p = remember(state.text) { parseSummary(state.text) }
                    Staggered(0) {
                        Text(
                            p.takeaway,
                            style = MaterialTheme.typography.headlineSmall.emphasized.copy(fontFamily = FontFamily.Serif),
                        )
                    }
                    p.bullets.forEachIndexed { i, b ->
                        Staggered(i + 1) {
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(
                                    Modifier
                                        .padding(top = 9.dp)
                                        .size(9.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                                Text(
                                    b,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    p.why?.takeIf { it.isNotBlank() }?.let { why ->
                        Staggered(p.bullets.size + 1) {
                            Surface(
                                shape = RoundedCornerShape(28.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Why it matters", style = MaterialTheme.typography.labelLarge.emphasized)
                                    Text(why, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                    Text(
                        "Generated from the article text. It can make mistakes, so check the story for anything important.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onRegenerate) { Text("Summarise again") }
                        TextButton(onClick = onChangeKey) { Text("API key") }
                    }
                }

                is SummaryState.Error -> {
                    Text(
                        state.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRegenerate) { Text("Try again") }
                        TextButton(onClick = onChangeKey) { Text("API key") }
                    }
                }

                else -> Spacer(Modifier)
            }
        }
    }
}

@Composable
fun GeminiKeyDialog(
    initialModel: String,
    onSave: (key: String, model: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(initialModel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(32.dp),
        icon = { SparkleIcon(Modifier.size(28.dp), MaterialTheme.colorScheme.primary) },
        title = { Text("Gemini API key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Paste a key from Google AI Studio. It stays on this phone and is only used when you ask for a summary.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(16.dp),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(key, model) }, enabled = key.isNotBlank()) { Text("Save and summarise") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
