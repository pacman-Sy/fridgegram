package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ollie.fridgegram.core.ImageLoader
import com.ollie.fridgegram.core.UserSummary
import java.util.concurrent.TimeUnit

val LocalImages = staticCompositionLocalOf<ImageLoader?> { null }
val LocalGrayscale = staticCompositionLocalOf { false }

@Composable
fun FridgeProvideImages(
    loader: ImageLoader?,
    grayscale: Boolean,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalImages provides loader,
        LocalGrayscale provides grayscale,
        content = content,
    )
}

private val Desaturate: ColorFilter by lazy {
    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
}

@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    maxPx: Int = 1080,
    contentScale: ContentScale = ContentScale.Crop,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(0.dp),
) {
    val loader = LocalImages.current
    val grayscale = LocalGrayscale.current
    var image by remember(url, maxPx) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(url, maxPx) { mutableStateOf(false) }

    LaunchedEffect(url, maxPx) {
        failed = false
        image = if (url.isNullOrBlank() || loader == null) null else loader.load(url, maxPx)
        if (image == null && !url.isNullOrBlank()) failed = true
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(Raised),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        if (bitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth(),
                contentScale = contentScale,
                colorFilter = if (grayscale) Desaturate else null,
            )
        } else if (loader == null || (!failed && !url.isNullOrBlank())) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 1.5.dp,
                color = Faint,
            )
        } else {
            Text(
                text = "no signal",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
    }
}

@Composable
fun Avatar(
    user: UserSummary,
    size: Dp = 36.dp,
    ring: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val grayscale = LocalGrayscale.current
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (ring) {
                    Modifier
                        .border(1.5.dp, Paper, CircleShape)
                        .padding(2.5.dp)
                } else {
                    Modifier
                },
            )
            .clip(CircleShape)
            .background(Raised)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (user.profilePicUrl.isNotBlank()) {
            RemoteImage(
                url = user.profilePicUrl,
                modifier = Modifier.size(size),
                maxPx = 256,
                shape = CircleShape,
            )
        } else {
            Text(
                text = user.username.take(1).uppercase().ifBlank { "?" },
                style = MaterialTheme.typography.titleMedium,
                color = Muted,
            )
        }
        if (grayscale) {
            // The profile picture is already desaturated by RemoteImage; this
            // box keeps the ring readable when the bitmap is monochrome.
            Spacer(Modifier.size(0.dp))
        }
    }
}

@Composable
fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Paper,
                )
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Muted,
                )
            }
        }
        actions()
    }
}

@Composable
fun PrimaryButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(if (enabled && !busy) Paper else Color(0xFF242424))
            .clickable(enabled = enabled && !busy) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 1.5.dp,
                color = Ink,
            )
        } else {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) Ink else Faint,
            )
        }
    }
}

@Composable
fun GhostButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(2.dp))
            .border(1.dp, Hairline, RoundedCornerShape(2.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            color = Paper,
        )
    }
}

@Composable
fun IconAction(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) Paper else Muted,
            modifier = Modifier.size(23.dp),
        )
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Paper,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
fun NoticeBanner(text: String?, onDismiss: () -> Unit) {
    if (text == null) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Raised)
            .border(1.dp, Hairline)
            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = Paper,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Dismiss",
                tint = Muted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Hairline),
    )
}

fun formatCount(value: Long): String = when {
    value >= 1_000_000 -> {
        val millions = value / 100_000 / 10.0
        "${trimZero(millions)}m"
    }
    value >= 1_000 -> {
        val thousands = value / 100 / 10.0
        "${trimZero(thousands)}k"
    }
    else -> value.toString()
}

private fun trimZero(value: Double): String {
    val text = String.format(java.util.Locale.US, "%.1f", value)
    return text.removeSuffix(".0")
}

fun timeAgo(unixSeconds: Long, now: Long = System.currentTimeMillis() / 1000): String {
    if (unixSeconds <= 0) return ""
    val delta = (now - unixSeconds).coerceAtLeast(0)
    val minutes = TimeUnit.SECONDS.toMinutes(delta)
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 60 * 24 -> "${minutes / 60}h"
        minutes < 60 * 24 * 7 -> "${minutes / (60 * 24)}d"
        minutes < 60 * 24 * 30 -> "${minutes / (60 * 24 * 7)}w"
        else -> "${minutes / (60 * 24 * 30)}mo"
    }
}
