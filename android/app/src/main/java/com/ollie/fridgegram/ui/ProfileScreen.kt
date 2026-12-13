package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ollie.fridgegram.AppViewModel
import com.ollie.fridgegram.core.Media
import com.ollie.fridgegram.core.Profile
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    viewModel: AppViewModel,
    username: String,
    onBack: () -> Unit,
    onOpenPost: (Media) -> Unit,
    onOpenProfile: (String) -> Unit,
) {
    val client = viewModel.client ?: return
    val scope = rememberCoroutineScope()
    var profile by remember(username) { mutableStateOf<Profile?>(null) }
    var loading by remember(username) { mutableStateOf(true) }
    var failure by remember(username) { mutableStateOf<String?>(null) }
    val media = remember(username) { mutableStateListOf<Media>() }
    var cursor by remember(username) { mutableStateOf<String?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()

    suspend fun load() {
        loading = true
        failure = null
        runCatching { client.profile(username) }
            .onSuccess { loaded ->
                profile = loaded
                runCatching { client.userFeed(loaded.user.id, null, 18) }
                    .onSuccess { page ->
                        media.clear()
                        media.addAll(page.items)
                        cursor = page.nextCursor
                    }
                    .onFailure { failure = it.message }
            }
            .onFailure { failure = it.message ?: "Profile unavailable." }
        loading = false
    }

    suspend fun loadMore() {
        val next = cursor ?: return
        val loaded = profile ?: return
        if (loadingMore) return
        loadingMore = true
        runCatching { client.userFeed(loaded.user.id, next, 18) }
            .onSuccess { page ->
                val known = media.map { it.id }.toHashSet()
                media.addAll(page.items.filter { known.add(it.id) })
                cursor = page.nextCursor
            }
            .onFailure { viewModel.report(it) }
        loadingMore = false
    }

    LaunchedEffect(username) { load() }

    LaunchedEffect(gridState, cursor, loading) {
        androidx.compose.runtime.snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 4
        }.collect { near ->
            if (near && cursor != null && !loadingMore) loadMore()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Ink)) {
        ScreenHeader(title = username, onBack = onBack)
        Hairline()

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = Paper,
                    strokeWidth = 1.5.dp,
                    modifier = Modifier.size(24.dp),
                )
            }
            return@Column
        }

        if (failure != null && profile == null) {
            EmptyState(title = "Private or unreachable", body = failure ?: "")
            return@Column
        }

        val shown = profile ?: return@Column

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(user = shown.user, size = 78.dp, ring = true)
                        Spacer(Modifier.width(20.dp))
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            Stat(shown.mediaCount.toString(), "POSTS")
                            Stat(formatCount(shown.followerCount), "FOLLOWERS")
                            Stat(formatCount(shown.followingCount), "FOLLOWING")
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = shown.user.fullName.ifBlank { shown.user.username },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (shown.biography.isNotBlank()) {
                        Text(
                            text = shown.biography,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Paper,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    shown.externalUrl?.let { url ->
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (shown.isPrivate) {
                        Text(
                            text = "PRIVATE ACCOUNT",
                            style = MaterialTheme.typography.labelSmall,
                            color = Faint,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    if (viewModel.session.user?.id != shown.user.id) {
                        FollowButton(
                            following = shown.isFollowing,
                            onToggle = { want ->
                                val previous = shown.isFollowing
                                profile = shown.copy(isFollowing = want)
                                scope.launch {
                                    runCatching { client.follow(shown.user.id, want) }
                                        .onFailure { error ->
                                            viewModel.report(error)
                                            profile = shown.copy(isFollowing = previous)
                                        }
                                }
                            },
                        )
                    }
                }
                Hairline()
            }

            items(media, key = { it.id }) { post ->
                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .padding(1.dp)
                        .background(Raised)
                        .clickable { onOpenPost(post) },
                ) {
                    val thumb = post.imageUrl ?: post.carousel.firstOrNull()?.imageUrl
                    RemoteImage(
                        url = thumb,
                        modifier = Modifier.fillMaxSize(),
                        maxPx = 512,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                }
            }

            if (media.isEmpty() && !shown.isPrivate) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                    EmptyState(
                        title = "Empty shelf",
                        body = "No posts visible on this account.",
                    )
                }
            }

            if (cursor != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "more") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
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
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FollowButton(following: Boolean, onToggle: (Boolean) -> Unit) {
    if (following) {
        GhostButton(
            label = "Following",
            modifier = Modifier.fillMaxWidth(),
        ) { onToggle(false) }
    } else {
        PrimaryButton(
            label = "Follow",
            modifier = Modifier.fillMaxWidth(),
        ) { onToggle(true) }
    }
}
