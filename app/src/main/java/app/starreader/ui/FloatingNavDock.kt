package app.starreader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/** Material 3 Expressive floating navigation toolbar pill at the bottom of the screen. */
@Composable
fun FloatingNavDock(
    activeTab: MainTab,
    savedCount: Int,
    hasUpdate: Boolean,
    onSelect: (MainTab) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    Surface(
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 14.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 10.dp,
        tonalElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockItem(
                label = "Feed",
                selected = activeTab == MainTab.Feed,
                onClick = {
                    ExpressiveHaptics.segmentTick(view)
                    onSelect(MainTab.Feed)
                },
            ) { tint -> FeedIcon(filled = activeTab == MainTab.Feed, tint = tint) }

            DockItem(
                label = "Discover",
                selected = activeTab == MainTab.Discover,
                onClick = {
                    ExpressiveHaptics.segmentTick(view)
                    onSelect(MainTab.Discover)
                },
            ) { tint -> DiscoverIcon(filled = activeTab == MainTab.Discover, tint = tint) }

            DockItem(
                label = "Saved",
                selected = activeTab == MainTab.Saved,
                badgeDot = savedCount > 0 && activeTab != MainTab.Saved,
                onClick = {
                    ExpressiveHaptics.segmentTick(view)
                    onSelect(MainTab.Saved)
                },
            ) { tint -> BookmarkIcon(filled = activeTab == MainTab.Saved, tint = tint) }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable {
                        ExpressiveHaptics.cardTap(view)
                        onOpenSettings()
                    },
                contentAlignment = Alignment.Center,
            ) {
                SettingsGearIcon(tint = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hasUpdate) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 10.dp, end = 10.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

@Composable
private fun DockItem(
    label: String,
    selected: Boolean,
    badgeDot: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable (tint: androidx.compose.ui.graphics.Color) -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "dockBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "dockFg",
    )
    val horizPad by animateDpAsState(
        targetValue = if (selected) 18.dp else 13.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "dockPad",
    )
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = horizPad, vertical = 12.dp)
            .bounceOnSelect(selected),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                icon(fg)
                if (badgeDot) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            if (selected) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
            }
        }
    }
}
