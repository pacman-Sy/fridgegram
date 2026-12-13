package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ollie.fridgegram.AppViewModel
import com.ollie.fridgegram.core.Comment
import com.ollie.fridgegram.core.Media
import kotlinx.coroutines.launch

@Composable
fun PostScreen(
    viewModel: AppViewModel,
    initial: Media,
    onBack: () -> Unit,
    onProfile: (String) -> Unit,
) {
    val client = viewModel.client ?: return
    val scope = rememberCoroutineScope()
    val settings = viewModel.settings
    var media by remember(initial.id) { mutableStateOf(initial) }
    val comments = remember(initial.id) { mutableStateListOf<Comment>() }
    var cursor by remember(initial.id) { mutableStateOf<String?>(null) }
    var loadingComments by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    suspend fun refreshMedia() {
        runCatching { client.media(initial.id) }.onSuccess { media = it }
    }

    suspend fun loadComments(next: String? = null) {
        if (next == null) loadingComments = true
        runCatching { client.comments(initial.id, next) }
            .onSuccess { page ->
                if (next == null) comments.clear()
                comments.addAll(page.comments.filter { c -> comments.none { it.id == c.id } })
                cursor = page.nextCursor
            }
            .onFailure { failure -> viewModel.report(failure) }
        if (next == null) loadingComments = false
    }

    LaunchedEffect(initial.id) {
        refreshMedia()
        loadComments()
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || sending) return
        sending = true
        scope.launch {
            runCatching { client.postComment(initial.id, text) }
                .onSuccess { comment ->
                    comments.add(0, comment)
                    media = media.copy(commentCount = media.commentCount + 1)
                    draft = ""
                }
                .onFailure { viewModel.report(it) }
            sending = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        ScreenHeader(
            title = media.user.username,
            subtitle = "POST",
            onBack = onBack,
            actions = {
                Avatar(
                    user = media.user,
                    size = 30.dp,
                    onClick = { onProfile(media.user.username) },
                )
            },
        )
        Hairline()

        LazyColumn(modifier = Modifier.weight(1f)) {
            item(key = "media") {
                PostMediaPager(media = media)
            }
            item(key = "actions") {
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
                        onClick = {
                            val next = !media.liked
                            media = media.copy(
                                liked = next,
                                likeCount = (media.likeCount + if (next) 1 else -1).coerceAtLeast(0),
                            )
                            scope.launch {
                                runCatching { client.like(media.id, next) }
                                    .onFailure { failure ->
                                        viewModel.report(failure)
                                        media = media.copy(
                                            liked = !next,
                                            likeCount = (media.likeCount + if (next) -1 else 1)
                                                .coerceAtLeast(0),
                                        )
                                    }
                            }
                        },
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = null,
                        tint = Muted,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .size(22.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    IconAction(
                        icon = if (media.saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        label = if (media.saved) "Unsave" else "Save",
                        active = media.saved,
                        onClick = {
                            val next = !media.saved
                            media = media.copy(saved = next)
                            scope.launch {
                                runCatching { client.save(media.id, next) }
                                    .onFailure { failure ->
                                        viewModel.report(failure)
                                        media = media.copy(saved = !next)
                                    }
                            }
                        },
                    )
                }
            }
            item(key = "caption") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (!settings.hideLikeCounts && media.likeCount > 0) {
                        Text(
                            text = "${formatCount(media.likeCount)} likes",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    if (!media.caption.isNullOrBlank()) {
                        Text(
                            text = "${media.user.username}  ${media.caption}",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = timeAgo(media.takenAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = Faint,
                    )
                }
                Hairline()
            }
            item(key = "comments-label") {
                Text(
                    text = "COMMENTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = Muted,
                    modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                )
            }
            if (loadingComments) {
                item(key = "comments-loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = Faint,
                            strokeWidth = 1.5.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            items(comments, key = { it.id }) { comment ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Avatar(
                        user = comment.user,
                        size = 28.dp,
                        onClick = { onProfile(comment.user.username) },
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = comment.user.username,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Paper,
                        )
                        Text(
                            text = comment.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Paper,
                        )
                        Text(
                            text = timeAgo(comment.createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = Faint,
                        )
                    }
                }
            }
            if (cursor != null) {
                item(key = "comments-more") {
                    LaunchedEffect(cursor) { loadComments(cursor) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = Faint,
                            strokeWidth = 1.5.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            if (!loadingComments && comments.isEmpty()) {
                item(key = "comments-empty") {
                    Text(
                        text = "No comments yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Faint,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            item(key = "tail") { Spacer(Modifier.height(20.dp)) }
        }

        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(2200) },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = "Add a comment",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Faint,
                    )
                },
                maxLines = 3,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Hairline,
                    unfocusedBorderColor = Hairline,
                    focusedTextColor = Paper,
                    unfocusedTextColor = Paper,
                    cursorColor = Paper,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = { send() }, enabled = draft.isNotBlank() && !sending) {
                if (sending) {
                    CircularProgressIndicator(
                        color = Muted,
                        strokeWidth = 1.5.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Post comment",
                        tint = if (draft.isNotBlank()) Paper else Faint,
                    )
                }
            }
        }
    }
}

@Composable
private fun PostMediaPager(media: Media) {
    val slides = remember(media.id, media.carousel) {
        buildList {
            add(media)
            addAll(media.carousel)
        }
    }
    if (slides.size == 1) {
        val only = slides.first()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(only.aspectRatio.coerceIn(0.75f, 1.91f))
                .background(Raised),
        ) {
            if (!only.videoUrl.isNullOrBlank()) {
                VideoSurface(url = only.videoUrl ?: "", modifier = Modifier.fillMaxSize())
            } else {
                RemoteImage(
                    url = only.imageUrl,
                    modifier = Modifier.fillMaxSize(),
                    maxPx = 1440,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                )
            }
        }
        return
    }
    val pager = rememberPagerState(pageCount = { slides.size })
    Column {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { page ->
            val slide = slides[page]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(slide.aspectRatio.coerceIn(0.75f, 1.91f))
                    .background(Raised),
            ) {
                if (!slide.videoUrl.isNullOrBlank()) {
                    VideoSurface(url = slide.videoUrl ?: "", modifier = Modifier.fillMaxSize())
                } else {
                    RemoteImage(
                        url = slide.imageUrl,
                        modifier = Modifier.fillMaxSize(),
                        maxPx = 1440,
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            slides.indices.forEach { index ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .size(if (pager.currentPage == index) 6.dp else 4.dp)
                        .background(
                            if (pager.currentPage == index) Paper else Faint,
                            CircleShape,
                        ),
                )
            }
        }
    }
}
