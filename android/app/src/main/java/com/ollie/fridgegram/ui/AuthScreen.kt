package com.ollie.fridgegram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ollie.fridgegram.AppViewModel

private val FieldColors: androidx.compose.material3.TextFieldColors
    @Composable get() = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Paper,
        unfocusedBorderColor = Hairline,
        focusedTextColor = Paper,
        unfocusedTextColor = Paper,
        cursorColor = Paper,
        focusedLabelColor = Muted,
        unfocusedLabelColor = Muted,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
    )

@Composable
fun AuthScreen(viewModel: AppViewModel) {
    var mode by remember { mutableStateOf(AuthMode.Password) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var browserOpen by remember { mutableStateOf(false) }
    val pending = viewModel.pendingTwoFactor

    if (browserOpen) {
        BrowserLoginScreen(viewModel, onClose = { browserOpen = false })
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp),
        ) {
            Spacer(Modifier.height(64.dp))
            Text(
                text = "FRIDGE\nGRAM",
                style = MaterialTheme.typography.displayLarge,
                lineHeight = 42.sp,
                color = Paper,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "FOLLOWING ONLY  ·  NO REELS  ·  NO EXPLORE",
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
            Spacer(Modifier.height(44.dp))

            if (pending != null) {
                TwoFactorPanel(viewModel, pending.username ?: username)
                return@Column
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Hairline, RoundedCornerShape(2.dp)),
            ) {
                ModeTab(
                    label = "PASSWORD",
                    selected = mode == AuthMode.Password,
                    modifier = Modifier.weight(1f),
                ) { mode = AuthMode.Password }
                ModeTab(
                    label = "COOKIE",
                    selected = mode == AuthMode.Cookie,
                    modifier = Modifier.weight(1f),
                ) { mode = AuthMode.Cookie }
                ModeTab(
                    label = "BROWSER",
                    selected = mode == AuthMode.Browser,
                    modifier = Modifier.weight(1f),
                ) { mode = AuthMode.Browser }
            }
            Spacer(Modifier.height(28.dp))

            when (mode) {
                AuthMode.Password -> {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            viewModel.clearAuthError()
                        },
                        label = { Text("USERNAME OR EMAIL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(2.dp),
                        colors = FieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            viewModel.clearAuthError()
                        },
                        label = { Text("PASSWORD") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(2.dp),
                        colors = FieldColors,
                        visualTransformation = if (reveal) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        trailingIcon = {
                            IconButton(onClick = { reveal = !reveal }) {
                                Icon(
                                    imageVector = if (reveal) {
                                        Icons.Outlined.VisibilityOff
                                    } else {
                                        Icons.Outlined.Visibility
                                    },
                                    contentDescription = if (reveal) "Hide password" else "Show password",
                                    tint = Muted,
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(24.dp))
                    PrimaryButton(
                        label = "Enter the fridge",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = username.isNotBlank() && password.isNotBlank(),
                        busy = viewModel.authBusy,
                    ) { viewModel.signIn(username.trim(), password) }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "Password login uses Instagram's private endpoint. If the " +
                            "account has device verification, use the session cookie instead.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                }

                AuthMode.Cookie -> {
                    OutlinedTextField(
                        value = cookie,
                        onValueChange = {
                            cookie = it
                            viewModel.clearAuthError()
                        },
                        label = { Text("sessionid COOKIE") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        shape = RoundedCornerShape(2.dp),
                        colors = FieldColors,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Paste the whole cookie header or just the sessionid value. " +
                            "Nothing leaves the device except requests to Instagram.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.height(24.dp))
                    PrimaryButton(
                        label = "Use session",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = cookie.isNotBlank(),
                        busy = viewModel.authBusy,
                    ) { viewModel.signInWithSession(cookie.trim()) }
                }

                AuthMode.Browser -> {
                    Text(
                        text = "Instagram's own login page, inside the app. Sign in there " +
                            "and the session cookie is grabbed and handed to the engine " +
                            "the moment it is set.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.height(22.dp))
                    PrimaryButton(
                        label = "Open instagram login",
                        modifier = Modifier.fillMaxWidth(),
                        busy = viewModel.authBusy,
                    ) { browserOpen = true }
                }
            }

            if (viewModel.authError != null) {
                Spacer(Modifier.height(18.dp))
                Text(
                    text = viewModel.authError ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(36.dp))
            Hairline()
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Fridgegram is an independent client. The feed you get is the " +
                    "people you follow, newest first. Ads, suggested accounts and " +
                    "Reels are not rendered anywhere in this app.",
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
            )
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun TwoFactorPanel(viewModel: AppViewModel, username: String) {
    var code by remember { mutableStateOf("") }
    Text(
        text = "VERIFICATION",
        style = MaterialTheme.typography.labelSmall,
        color = Muted,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = "Enter the code sent to $username.",
        style = MaterialTheme.typography.bodyLarge,
        color = Paper,
    )
    Spacer(Modifier.height(24.dp))
    OutlinedTextField(
        value = code,
        onValueChange = {
            code = it.filter { ch -> ch.isLetterOrDigit() }.take(12)
            viewModel.clearAuthError()
        },
        label = { Text("CODE") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(2.dp),
        colors = FieldColors,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
    )
    Spacer(Modifier.height(24.dp))
    PrimaryButton(
        label = "Verify",
        modifier = Modifier.fillMaxWidth(),
        enabled = code.length >= 4,
        busy = viewModel.authBusy,
    ) { viewModel.submitTwoFactor(code) }
    Spacer(Modifier.height(12.dp))
    GhostButton(label = "Back", modifier = Modifier.fillMaxWidth()) {
        viewModel.cancelTwoFactor()
    }
    if (viewModel.authError != null) {
        Spacer(Modifier.height(18.dp))
        Text(
            text = viewModel.authError ?: "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ModeTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .background(if (selected) Raised else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Paper else Muted,
            textAlign = TextAlign.Center,
        )
    }
}

private enum class AuthMode { Password, Cookie, Browser }
