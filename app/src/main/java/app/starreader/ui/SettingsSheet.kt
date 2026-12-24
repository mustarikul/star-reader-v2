@file:OptIn(ExperimentalMaterial3Api::class)

package app.starreader.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.starreader.data.ReleaseInfo
import java.io.File
import kotlin.math.roundToInt

@Composable
fun SettingsSheet(
    open: Boolean,
    darkOverride: Boolean?,
    amoled: Boolean,
    useWallpaperColor: Boolean,
    fontScale: Float,
    currentVersion: String,
    githubRepo: String,
    hasGeminiKey: Boolean,
    updateState: UpdateState,
    onDismiss: () -> Unit,
    onSetDark: (Boolean?) -> Unit,
    onSetAmoled: (Boolean) -> Unit,
    onSetUseWallpaperColor: (Boolean) -> Unit,
    onFontScale: (Float) -> Unit,
    onOpenGeminiKey: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onInstallApk: (File) -> Unit,
) {
    if (!open) return
    val view = LocalView.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 14.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 34.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Settings",
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp).clip(CircleShape),
                ) {
                    CloseIcon(modifier = Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Updates card (GitHub Releases seamless self-updater)
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = when (updateState) {
                    is UpdateState.Available,
                    is UpdateState.Downloading,
                    is UpdateState.ReadyToInstall,
                    -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                            Text("App updates", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp))
                            Text(
                                "$currentVersion · $githubRepo",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            DownloadIcon(modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }

                    when (updateState) {
                        UpdateState.Idle -> {
                            FilledTonalButton(
                                onClick = {
                                    ExpressiveHaptics.cardTap(view)
                                    onCheckUpdate()
                                },
                                shape = CircleShape,
                            ) { Text("Check now", style = MaterialTheme.typography.labelLarge) }
                        }
                        UpdateState.Checking -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ContainedLoadingIndicator(Modifier.size(30.dp))
                            Text("Checking GitHub Releases\u2026", style = MaterialTheme.typography.bodySmall)
                        }
                        UpdateState.UpToDate -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("You\u2019re on the latest release.", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = onCheckUpdate) { Text("Recheck") }
                        }
                        is UpdateState.Available -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "New release ${updateState.release.tagName} is ready",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            if (updateState.release.notes.isNotBlank()) {
                                Text(
                                    updateState.release.notes.take(280),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                            Button(
                                onClick = {
                                    ExpressiveHaptics.confirm(view)
                                    onDownloadUpdate(updateState.release)
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) {
                                Text("Download & install")
                            }
                        }
                        is UpdateState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "Downloading ${updateState.release.tagName}\u2026",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    "${(updateState.progress * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            WavyProgressBar(
                                progress = updateState.progress,
                                activeColor = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
                            )
                        }
                        is UpdateState.ReadyToInstall -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${updateState.release.tagName} downloaded",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Button(
                                onClick = {
                                    ExpressiveHaptics.confirm(view)
                                    onInstallApk(updateState.file)
                                },
                                shape = CircleShape,
                            ) { Text("Install") }
                        }
                        is UpdateState.Error -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                updateState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = onCheckUpdate) { Text("Try again") }
                        }
                    }
                }
            }

            // Theme selector
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Appearance", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val options = listOf(null to "System", false to "Light", true to "Dark")
                        options.forEach { (value, label) ->
                            val selected = darkOverride == value
                            Surface(
                                onClick = {
                                    ExpressiveHaptics.segmentTick(view)
                                    onSetDark(value)
                                },
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else androidx.compose.ui.graphics.Color.Transparent,
                                modifier = Modifier.weight(1f).bounceOnSelect(selected),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Pure black dark mode", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp))
                            Text(
                                "OLED canvas when dark theme is active.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = amoled,
                            onCheckedChange = {
                                ExpressiveHaptics.toggle(view, it)
                                onSetAmoled(it)
                            },
                        )
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Match wallpaper colors", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp))
                                Text(
                                    "Use Android Material You instead of Editorial Crimson.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = useWallpaperColor,
                                onCheckedChange = {
                                    ExpressiveHaptics.toggle(view, it)
                                    onSetUseWallpaperColor(it)
                                },
                            )
                        }
                    }
                }
            }

            // Reading scale
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Reader text size", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp))
                        Text(
                            "${(fontScale * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        "Morning headlines read clearly with generous line height.",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = FrauncesFamily,
                            fontSize = (15f * fontScale).sp,
                            lineHeight = (23f * fontScale).sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                ExpressiveHaptics.segmentTick(view)
                                onFontScale(fontScale - 0.1f)
                            },
                            shape = CircleShape,
                        ) { Text("A\u2212", style = MaterialTheme.typography.labelLarge) }
                        FilledTonalButton(
                            onClick = {
                                ExpressiveHaptics.segmentTick(view)
                                onFontScale(1f)
                            },
                            shape = CircleShape,
                        ) { Text("Reset", style = MaterialTheme.typography.labelLarge) }
                        FilledTonalButton(
                            onClick = {
                                ExpressiveHaptics.segmentTick(view)
                                onFontScale(fontScale + 0.1f)
                            },
                            shape = CircleShape,
                        ) { Text("A+", style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }

            // AI summary & live narration configuration
            Surface(
                onClick = {
                    ExpressiveHaptics.cardTap(view)
                    onDismiss()
                    onOpenGeminiKey()
                },
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        SparkleIcon(modifier = Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("AI summary & live narration", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (hasGeminiKey) "Gemini key active for summaries & Flash TTS"
                            else "Add a Gemini API key for summaries & live listen",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("Edit", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(Modifier)
        }
    }
}
