package app.starreader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/** Floating frosted navigation dock matching preview geometry, border hairline, and icon weights. */
@Composable
fun FloatingNavDock(
    activeTab: MainTab,
    savedCount: Int,
    hasUpdate: Boolean,
    scrollActive: Boolean = false,
    onSelect: (MainTab) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val dockCorner by animateDpAsState(
        targetValue = if (scrollActive) 22.dp else 32.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "dockCorner",
    )
    val dockScale by animateFloatAsState(
        targetValue = if (scrollActive) 0.965f else 1f,
        animationSpec = ExpressiveMotion.floatSpatial,
        label = "dockScale",
    )
    val dockElevation by animateDpAsState(
        targetValue = if (scrollActive) 8.dp else 14.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "dockElev",
    )
    Surface(
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 14.dp)
            .graphicsLayer {
                scaleX = dockScale
                scaleY = dockScale
            },
        shape = RoundedCornerShape(dockCorner.coerceAtLeast(0.dp)),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = dockElevation.coerceAtLeast(0.dp),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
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
                    .size(40.dp)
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
                            .padding(top = 8.dp, end = 8.dp)
                            .size(8.dp)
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
    icon: @Composable (tint: Color) -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "dockBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "dockFg",
    )
    val horizPad by animateDpAsState(
        targetValue = if (selected) 16.dp else 12.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "dockPad",
    )
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .bounceOnSelect(selected)
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = horizPad.coerceAtLeast(0.dp), vertical = 10.dp),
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
