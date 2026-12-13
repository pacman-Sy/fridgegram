package com.ollie.fridgegram

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ollie.fridgegram.core.Media
import com.ollie.fridgegram.ui.AuthScreen
import com.ollie.fridgegram.ui.FridgeProvideImages
import com.ollie.fridgegram.ui.FridgegramTheme
import com.ollie.fridgegram.ui.HomeScreen
import com.ollie.fridgegram.ui.Ink
import com.ollie.fridgegram.ui.Muted
import com.ollie.fridgegram.ui.NoticeBanner
import com.ollie.fridgegram.ui.Paper
import com.ollie.fridgegram.ui.PostScreen
import com.ollie.fridgegram.ui.ProfileScreen
import com.ollie.fridgegram.ui.SearchScreen
import com.ollie.fridgegram.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            FridgegramTheme {
                val boot = viewModel.boot
                val settings = viewModel.settings
                FridgeProvideImages(
                    loader = viewModel.imageLoader,
                    grayscale = settings.grayscale,
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(Ink)) {
                        when (boot) {
                            is BootState.Loading -> BootScreen("WAKING THE ENGINE")
                            is BootState.Failed -> BootScreen(boot.message)
                            is BootState.Ready -> FridgegramApp(viewModel, boot.info)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding(),
                        ) {
                            NoticeBanner(viewModel.notice, viewModel::dismissNotice)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BootScreen(message: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "FRIDGEGRAM",
                    style = MaterialTheme.typography.displayLarge,
                    fontSize = 34.sp,
                    color = Paper,
                )
                androidx.compose.foundation.layout.Spacer(Modifier.padding(8.dp))
                CircularProgressIndicator(
                    color = Muted,
                    strokeWidth = 1.5.dp,
                    modifier = Modifier.padding(top = 20.dp),
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelSmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 18.dp),
                )
            }
        }
    }
}

private sealed interface Route {
    data object Home : Route
    data class Post(val media: Media) : Route
    data class Profile(val username: String) : Route
    data object Search : Route
    data object Settings : Route
}

@Composable
private fun FridgegramApp(viewModel: AppViewModel, info: com.ollie.fridgegram.core.CoreInfo) {
    val session = viewModel.session
    var route by remember { mutableStateOf<Route>(Route.Home) }

    if (session.user == null) {
        AuthScreen(viewModel)
        return
    }

    val goHome = { route = Route.Home }

    AnimatedContent(
        targetState = route,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "route",
    ) { current ->
        when (current) {
            is Route.Home -> HomeScreen(
                viewModel = viewModel,
                onOpenPost = { route = Route.Post(it) },
                onOpenProfile = { route = Route.Profile(it) },
                onSearch = { route = Route.Search },
                onSettings = { route = Route.Settings },
            )
            is Route.Post -> PostScreen(
                viewModel = viewModel,
                initial = current.media,
                onBack = goHome,
                onProfile = { route = Route.Profile(it) },
            )
            is Route.Profile -> ProfileScreen(
                viewModel = viewModel,
                username = current.username,
                onBack = goHome,
                onOpenPost = { route = Route.Post(it) },
                onOpenProfile = { route = Route.Profile(it) },
            )
            is Route.Search -> SearchScreen(
                viewModel = viewModel,
                onBack = goHome,
                onOpenProfile = { route = Route.Profile(it) },
            )
            is Route.Settings -> SettingsScreen(
                viewModel = viewModel,
                info = info,
                onBack = goHome,
                onSignedOut = goHome,
            )
        }
    }

    androidx.activity.compose.BackHandler(enabled = route != Route.Home) {
        route = Route.Home
    }
}
