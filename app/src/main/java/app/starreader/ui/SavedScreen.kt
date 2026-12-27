package app.starreader.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.starreader.data.Article
import app.starreader.data.Sources

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SavedScreen(
    bookmarks: List<Article>,
    onOpen: (Article) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onScrollActive: (Boolean) -> Unit = {},
    sharedScope: SharedTransitionScope? = null,
    visibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val seen = remember { HashSet<String>() }
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) {
        onScrollActive(listState.isScrollInProgress)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .tabEnter(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Saved",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    if (bookmarks.isEmpty()) "Bookmark any story to keep it here."
                    else "${bookmarks.size} offline ${if (bookmarks.size == 1) "story" else "stories"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (bookmarks.isNotEmpty()) {
                val clearInteraction = remember { MutableInteractionSource() }
                val clearPressed by clearInteraction.collectIsPressedAsState()
                val clearScale by animateFloatAsState(if (clearPressed) 0.94f else 1f, ExpressiveMotion.floatSpatial, label = "clrS")
                Box(
                    modifier = Modifier
                        .graphicsLayer { scaleX = clearScale; scaleY = clearScale }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(interactionSource = clearInteraction, indication = null) {
                            ExpressiveHaptics.bookmarkRemove(view)
                            onClearAll()
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        "Clear all",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        if (bookmarks.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, bottom = 112.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .popInOnce("saved_empty_icon", 0, seen)
                        .size(96.dp)
                        .clip(RoundedCornerShape(34.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    BookmarkIcon(filled = false, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text(
                    "Nothing saved yet",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        lineHeight = 28.sp,
                        letterSpacing = (-0.65).sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 20.dp, bottom = 6.dp),
                )
                Text(
                    "Tap the bookmark button on any story card or inside the reader.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.75.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 280.dp),
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                itemsIndexed(bookmarks, key = { _, a -> a.url }, contentType = { _, _ -> "savedRow" }) { index, a ->
                    val short = Sources.byId(a.source)?.shortName
                    val tag = if (short != null && a.category.isNotBlank()) "$short · ${a.category}" else a.category.ifBlank { short.orEmpty() }
                    val interaction = remember(a.url) { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, ExpressiveMotion.floatSpatial, label = "svS")
                    val heroMod = if (sharedScope != null && visibilityScope != null) {
                        with(sharedScope) {
                            Modifier.sharedElement(
                                sharedContentState = rememberSharedContentState(key = "hero_${a.url}"),
                                animatedVisibilityScope = visibilityScope,
                                boundsTransform = { _, _ -> ExpressiveMotion.spatialDefault() },
                            )
                        }
                    } else {
                        Modifier
                    }
                    val titleMod = if (sharedScope != null && visibilityScope != null) {
                        with(sharedScope) {
                            Modifier.sharedBounds(
                                sharedContentState = rememberSharedContentState(key = "title_${a.url}"),
                                animatedVisibilityScope = visibilityScope,
                                boundsTransform = { _, _ -> ExpressiveMotion.spatialDefault() },
                            )
                        }
                    } else {
                        Modifier
                    }

                    Surface(
                        onClick = {
                            ExpressiveHaptics.cardTap(view)
                            onOpen(a)
                        },
                        interactionSource = interaction,
                        shape = groupedCardShape(index, bookmarks.size),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .popInOnce(a.url, index, seen)
                            .graphicsLayer { scaleX = scale; scaleY = scale },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (a.imageUrl != null) {
                                    NewsImage(
                                        url = a.imageUrl,
                                        source = a.source,
                                        hq = false,
                                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).then(heroMod),
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (tag.isNotBlank()) {
                                        Text(
                                            tag,
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        a.title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = FrauncesFamily,
                                            fontSize = 15.sp,
                                            lineHeight = 20.6.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = (-0.15).sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = titleMod,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    ExpressiveHaptics.bookmarkRemove(view)
                                    onRemove(a.url)
                                },
                                modifier = Modifier.size(44.dp).clip(CircleShape),
                            ) {
                                CloseIcon(
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
