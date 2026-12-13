package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.ollie.fridgegram.core.Media
import com.ollie.fridgegram.core.Settings

@Composable
fun FeedCard(
    media: Media,
    settings: Settings,
    onOpen: () -> Unit,
    onProfile: (String) -> Unit,
    onLike: (Boolean) -> Unit,
    onSave: (Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(
                user = media.user,
                size = 34.dp,
                ring = true,
                onClick = { onProfile(media.user.username) },
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = media.user.username,
                    style = MaterialTheme.typography.titleMedium,
                    color = Paper,
                )
                if (!media.location.isNullOrBlank()) {
                    Text(
                        text = media.location ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = Muted,
                    )
                }
            }
            Text(
                text = timeAgo(media.takenAt),
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }

        MediaSurface(media = media, onOpen = onOpen)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(
                icon = if (media.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                label = if (media.liked) "Unlike" else "Like",
                active = media.liked,
                onClick = { onLike(!media.liked) },
            )
            IconAction(
                icon = Icons.Outlined.ChatBubbleOutline,
                label = "Comments",
                onClick = onOpen,
            )
            Spacer(Modifier.weight(1f))
            IconAction(
                icon = if (media.saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                label = if (media.saved) "Unsave" else "Save",
                active = media.saved,
                onClick = { onSave(!media.saved) },
            )
        }

        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            if (!settings.hideLikeCounts && media.likeCount > 0) {
                Text(
                    text = "${formatCount(media.likeCount)} likes",
                    style = MaterialTheme.typography.titleMedium,
                    color = Paper,
                )
                Spacer(Modifier.height(4.dp))
            }
            if (!media.caption.isNullOrBlank()) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append(media.user.username)
                        }
                        append("  ")
                        append(media.caption ?: "")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Paper,
                )
            }
            if (media.commentCount > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "View all ${formatCount(media.commentCount)} comments",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    modifier = Modifier
                        .clickable { onOpen() }
                        .padding(vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Hairline()
    }
}

@Composable
fun MediaSurface(
    media: Media,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ratio = media.aspectRatio.coerceIn(0.75f, 1.91f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(if (ratio > 0f) ratio else 1f)
            .background(Raised),
    ) {
        val thumb = media.imageUrl ?: media.carousel.firstOrNull()?.imageUrl
        if (thumb != null) {
            RemoteImage(
                url = thumb,
                modifier = Modifier.fillMaxSize(),
                maxPx = 1440,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF141414), Color(0xFF070707))),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "MEDIA UNAVAILABLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Faint,
                )
            }
        }
        if (media.carousel.isNotEmpty()) {
            Text(
                text = "1 / ${media.carousel.size + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = Paper,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .background(Color(0x88000000), CircleShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (media.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Video",
                    tint = Paper,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        // Transparent click layer above the bitmap and badges.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable { onOpen() },
        )
    }
}
