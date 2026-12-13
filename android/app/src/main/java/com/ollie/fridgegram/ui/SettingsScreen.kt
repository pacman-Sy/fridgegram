package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ollie.fridgegram.AppViewModel
import com.ollie.fridgegram.core.CoreInfo
import com.ollie.fridgegram.core.Settings

@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    info: CoreInfo,
    onBack: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val settings = viewModel.settings
    val scroll = rememberScrollState()

    fun update(transform: (Settings) -> Settings) {
        viewModel.saveSettings(transform(settings))
    }

    Column(modifier = Modifier.fillMaxSize().background(Ink)) {
        ScreenHeader(
            title = "Settings",
            subtitle = "THE SHAPE OF THE APP",
            onBack = onBack,
        )
        Hairline()
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(horizontal = 18.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = "FEED",
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
            Spacer(Modifier.height(4.dp))

            SettingRow(
                title = "Following only",
                body = "Ask for the chronological feed of the accounts you follow " +
                    "instead of the ranked one.",
                checked = settings.followingOnly,
            ) { update { it.copy(followingOnly = !it.followingOnly) } }

            SettingRow(
                title = "Hide ads",
                body = "Drop sponsored units before they reach the UI.",
                checked = settings.hideAds,
            ) { update { it.copy(hideAds = !it.hideAds) } }

            SettingRow(
                title = "Hide suggestions",
                body = "Drop suggested-account units and suggested story reels.",
                checked = settings.hideSuggestions,
            ) { update { it.copy(hideSuggestions = !it.hideSuggestions) } }

            Spacer(Modifier.height(24.dp))
            Text(
                text = "PRIVACY",
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
            Spacer(Modifier.height(4.dp))

            SettingRow(
                title = "Ghost story views",
                body = "Open stories without reporting the view. Seen state stays local.",
                checked = settings.ghostStoryViews,
            ) { update { it.copy(ghostStoryViews = !it.ghostStoryViews) } }

            Spacer(Modifier.height(24.dp))
            Text(
                text = "DISPLAY",
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
            Spacer(Modifier.height(4.dp))

            SettingRow(
                title = "Hide like counts",
                body = "Hide engagement totals everywhere. Likes still register.",
                checked = settings.hideLikeCounts,
            ) { update { it.copy(hideLikeCounts = !it.hideLikeCounts) } }

            SettingRow(
                title = "Grayscale",
                body = "Desaturate every image in the app. Monochrome by default, " +
                    "fully gray on demand.",
                checked = settings.grayscale,
            ) { update { it.copy(grayscale = !it.grayscale) } }

            Spacer(Modifier.height(28.dp))
            Hairline()
            Spacer(Modifier.height(18.dp))
            GhostButton(label = "Sign out", modifier = Modifier.fillMaxWidth()) {
                viewModel.signOut()
                onSignedOut()
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = "FRIDGEGRAM ${info.core}\nAPI ${info.api}\n\nAn independent client. " +
                    "No Reels, no Explore, no ads, no suggested accounts. Product " +
                    "philosophy borrowed from FeurStagram (GPL-3.0); implementation " +
                    "written from scratch in Rust.",
                style = MaterialTheme.typography.bodyMedium,
                color = Faint,
            )
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    body: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Paper,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.padding(horizontal = 8.dp))
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ink,
                checkedTrackColor = Paper,
                uncheckedThumbColor = Faint,
                uncheckedTrackColor = Color(0xFF1B1B1B),
                uncheckedBorderColor = Hairline,
            ),
        )
    }
}
