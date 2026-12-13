package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ollie.fridgegram.AppViewModel
import com.ollie.fridgegram.core.Media
import com.ollie.fridgegram.core.StoryReel
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    viewModel: AppViewModel,
    onOpenPost: (Media) -> Unit,
    onOpenProfile: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    val client = viewModel.client ?: return
    val scope = rememberCoroutineScope()
    val settings = viewModel.settings
    val items = remember { mutableStateListOf<Media>() }
    val stories = remember { mutableStateListOf<StoryReel>() }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var storiesError by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<Pair<List<StoryReel>, Int>?>(null) }
    val listState = rememberLazyListState()

    suspend fun loadStories() {
        runCatching { client.stories() }
            .onSuccess { reels ->
                stories.clear()
                stories.addAll(reels)
                storiesError = false
            }
            .onFailure { storiesError = true }
    }

    suspend fun loadFirst() {
        loading = true
        error = null
        runCatching { client.timeline(null, 12) }
            .onSuccess { page ->
                items.clear()
                items.addAll(page.items)
                cursor = page.nextCursor
            }
            .onFailure { error = it.message ?: "Could not load the feed." }
        loadStories()
        loading = false
    }

    suspend fun loadMore() {
        val next = cursor ?: return
        if (loadingMore) return
        loadingMore = true
        runCatching { client.timeline(next, 12) }
            .onSuccess { page ->
                val known = items.map { it.id }.toHashSet()
                items.addAll(page.items.filter { known.add(it.id) })
                cursor = page.nextCursor
            }
            .onFailure { viewModel.report(it) }
        loadingMore = false
    }

    LaunchedEffect(Unit) { loadFirst() }

    // Prefetch the next page when the last rendered cell gets within three
    // rows of the end. Never fires while the first page is still loading.
    LaunchedEffect(listState, cursor, loading) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= layout.totalItemsCount - 3
        }.collect { nearEnd ->
            if (nearEnd && !loading && !loadingMore && cursor != null) loadMore()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Ink)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "FRIDGEGRAM",
                style = MaterialTheme.typography.titleLarge,
                letterSpacing = (-0.5).sp,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                scope.launch { loadFirst() }
            }) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Refresh feed",
                    tint = Muted,
                )
            }
            IconButton(onClick = onSearch) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "Search",
                    tint = Muted,
                )
            }
            IconButton(onClick = onSettings) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = Muted,
                )
            }
        }
        Hairline()

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = Paper,
                    strokeWidth = 1.5.dp,
                    modifier = Modifier.size(26.dp),
                )
            }
            return@Column
        }

        if (error != null) {
            EmptyState(
                title = "Feed unreachable",
                body = error ?: "",
                modifier = Modifier.padding(top = 40.dp),
            )
            GhostButton(
                label = "Try again",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
            ) { scope.launch { loadFirst() } }
            return@Column
        }

        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (stories.isNotEmpty() || !storiesError) {
                item(key = "stories") {
                    StoriesRow(
                        reels = stories,
                        onOpen = { index -> viewer = stories.toList() to index },
                    )
                    Hairline()
                }
            }
            items(items, key = { it.id }) { media ->
                FeedCard(
                    media = media,
                    settings = settings,
                    onOpen = { onOpenPost(media) },
                    onProfile = onOpenProfile,
                    onLike = { liked ->
                        val index = items.indexOfFirst { it.id == media.id }
                        if (index >= 0) {
                            items[index] = items[index].copy(liked = liked)
                        }
                        scope.launch {
                            runCatching { client.like(media.id, liked) }
                                .onFailure { failure ->
                                    viewModel.report(failure)
                                    val revert = items.indexOfFirst { it.id == media.id }
                                    if (revert >= 0) {
                                        items[revert] = items[revert].copy(liked = !liked)
                                    }
                                }
                        }
                    },
                    onSave = { saved ->
                        val index = items.indexOfFirst { it.id == media.id }
                        if (index >= 0) {
                            items[index] = items[index].copy(saved = saved)
                        }
                        scope.launch {
                            runCatching { client.save(media.id, saved) }
                                .onFailure { failure ->
                                    viewModel.report(failure)
                                    val revert = items.indexOfFirst { it.id == media.id }
                                    if (revert >= 0) {
                                        items[revert] = items[revert].copy(saved = !saved)
                                    }
                                }
                        }
                    },
                )
            }
            if (cursor != null) {
                item(key = "loader") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = Faint,
                            strokeWidth = 1.5.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            if (items.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        title = "Nothing on the shelf",
                        body = "Follow a few accounts and their newest posts will land here, " +
                            "in order. No ranking, no suggested filler.",
                    )
                }
            }
            item(key = "tail") { Spacer(Modifier.height(28.dp)) }
        }
    }

    viewer?.let { (reels, index) ->
        StoryViewer(
            reels = reels,
            startIndex = index,
            ghost = settings.ghostStoryViews,
            onSeen = { reel, item ->
                if (!settings.ghostStoryViews) {
                    scope.launch {
                        runCatching { client.markStorySeen(reel.id, listOf(item.id)) }
                    }
                }
            },
            onClose = { viewer = null },
        )
    }
}

@Composable
private fun StoriesRow(reels: List<StoryReel>, onOpen: (Int) -> Unit) {
    if (reels.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = "NO ACTIVE STORIES",
                style = MaterialTheme.typography.labelSmall,
                color = Faint,
            )
        }
        return
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(reels, key = { it.id }) { reel ->
            Column(
                modifier = Modifier
                    .width(66.dp)
                    .clickable { onOpen(reels.indexOf(reel)) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .border(
                            width = if (reel.seen) 1.dp else 1.5.dp,
                            color = if (reel.seen) Hairline else Paper,
                            shape = CircleShape,
                        )
                        .padding(4.dp),
                ) {
                    Avatar(user = reel.user, size = 54.dp)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = reel.user.username,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (reel.seen) Faint else Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
