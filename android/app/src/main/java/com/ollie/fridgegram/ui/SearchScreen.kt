package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ollie.fridgegram.AppViewModel
import com.ollie.fridgegram.core.UserSummary
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    viewModel: AppViewModel,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
) {
    val client = viewModel.client ?: return
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val results = remember { mutableStateListOf<UserSummary>() }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            results.clear()
            searched = false
            return@LaunchedEffect
        }
        searching = true
        delay(320)
        runCatching { client.search(query.trim()) }
            .onSuccess { users ->
                results.clear()
                results.addAll(users)
                searched = true
            }
            .onFailure { failure -> viewModel.report(failure) }
        searching = false
    }

    Column(modifier = Modifier.fillMaxSize().background(Ink)) {
        ScreenHeader(title = "Search", subtitle = "PEOPLE ONLY", onBack = onBack)
        Hairline()
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(64) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            placeholder = {
                Text("Find an account", color = Faint, style = MaterialTheme.typography.bodyMedium)
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = Muted,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(2.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Paper,
                unfocusedBorderColor = Hairline,
                focusedTextColor = Paper,
                unfocusedTextColor = Paper,
                cursorColor = Paper,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
            ),
        )

        if (searching) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = Faint,
                    strokeWidth = 1.5.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(results, key = { it.id }) { user ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenProfile(user.username) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(user = user, size = 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = user.username,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (user.isVerified) {
                                Text(
                                    text = "  ✓",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Muted,
                                )
                            }
                        }
                        if (user.fullName.isNotBlank()) {
                            Text(
                                text = user.fullName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                            )
                        }
                    }
                }
                Hairline()
            }
            if (!searching && searched && results.isEmpty()) {
                item(key = "none") {
                    EmptyState(
                        title = "No accounts",
                        body = "Nothing matched that name.",
                    )
                }
            }
            item(key = "tail") { Spacer(Modifier.height(24.dp)) }
        }
    }
}
