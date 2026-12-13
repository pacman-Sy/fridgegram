package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ollie.fridgegram.core.StoryItem
import com.ollie.fridgegram.core.StoryReel
import kotlinx.coroutines.delay

private const val IMAGE_STORY_MS = 5_000L
private const val TICK_MS = 50L

@Composable
fun StoryViewer(
    reels: List<StoryReel>,
    startIndex: Int,
    ghost: Boolean,
    onSeen: (StoryReel, StoryItem) -> Unit,
    onClose: () -> Unit,
) {
    if (reels.isEmpty()) return
    var reelIndex by remember { mutableIntStateOf(startIndex.coerceIn(reels.indices)) }
    var itemIndex by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    var paused by remember { mutableStateOf(false) }
    val reel = reels.getOrNull(reelIndex) ?: return
    val item = reel.items.getOrNull(itemIndex)

    fun next() {
        if (itemIndex + 1 < reel.items.size) {
            itemIndex += 1
        } else if (reelIndex + 1 < reels.size) {
            reelIndex += 1
            itemIndex = 0
        } else {
            onClose()
        }
        progress = 0f
    }

    fun previous() {
        if (itemIndex > 0) {
            itemIndex -= 1
        } else if (reelIndex > 0) {
            reelIndex -= 1
            itemIndex = 0
        }
        progress = 0f
    }

    LaunchedEffect(reelIndex, itemIndex) {
        progress = 0f
        val current = item ?: return@LaunchedEffect
        if (!ghost) onSeen(reel, current)
        if (current.videoUrl.isNullOrBlank()) {
            var elapsed = 0L
            while (elapsed < IMAGE_STORY_MS) {
                delay(TICK_MS)
                if (!paused) {
                    elapsed += TICK_MS
                    progress = (elapsed.toFloat() / IMAGE_STORY_MS).coerceIn(0f, 1f)
                }
            }
            next()
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding(),
        ) {
            if (item == null) {
                Text(
                    text = "story expired",
                    style = MaterialTheme.typography.labelSmall,
                    color = Faint,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (!item.videoUrl.isNullOrBlank()) {
                VideoSurface(
                    url = item.videoUrl ?: "",
                    modifier = Modifier.fillMaxSize(),
                    onEnded = { next() },
                )
            } else {
                RemoteImage(
                    url = item.imageUrl,
                    modifier = Modifier.fillMaxSize(),
                    maxPx = 1440,
                    contentScale = ContentScale.Fit,
                )
            }

            // Tap targets: left third back, right two thirds forward.
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { previous() },
                )
                Box(
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight()
                        .clickable { next() },
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    reel.items.forEachIndexed { index, _ ->
                        val fraction = when {
                            index < itemIndex -> 1f
                            index == itemIndex -> progress
                            else -> 0f
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(2.dp)
                                .background(
                                    Color(0x55FFFFFF),
                                    RoundedCornerShape(1.dp),
                                ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .background(Paper, RoundedCornerShape(1.dp)),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(user = reel.user, size = 30.dp)
                    Spacer(Modifier.width(9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = reel.user.username,
                            style = MaterialTheme.typography.titleMedium,
                            color = Paper,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = timeAgo(item?.takenAt ?: 0),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xAAFFFFFF),
                        )
                    }
                    if (ghost) {
                        Text(
                            text = "GHOST",
                            style = MaterialTheme.typography.labelSmall,
                            color = Muted,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close stories",
                            tint = Paper,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (ghost) {
                    Text(
                        text = "VIEWS ARE NOT REPORTED",
                        style = MaterialTheme.typography.labelSmall,
                        color = Muted,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 24.dp),
                    )
                }
            }
        }
    }
}
