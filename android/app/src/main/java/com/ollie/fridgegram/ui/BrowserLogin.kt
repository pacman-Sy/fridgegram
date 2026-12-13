package com.ollie.fridgegram.ui

import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ollie.fridgegram.AppViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val LOGIN_URL = "https://www.instagram.com/accounts/login/"
private const val WEB_ORIGIN = "https://www.instagram.com"
private const val CHROME_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private const val CHROME_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/**
 * In-app browser login. The user signs in on the real Instagram page inside a
 * [WebView]; once the page sets `sessionid`, the cookie header is lifted out of
 * [CookieManager] and handed to the native engine, which validates it against
 * the mobile API and stores the session. No devtools, no copy-paste.
 */
@Composable
fun BrowserLoginScreen(viewModel: AppViewModel, onClose: () -> Unit) {
    var status by remember { mutableStateOf("sign in with your account") }
    var capturedHeader by remember { mutableStateOf<String?>(null) }
    var capturedSession by remember { mutableStateOf<String?>(null) }
    var attempted by remember { mutableStateOf<String?>(null) }
    var desktopTried by remember { mutableStateOf(false) }
    // A sessionid that already existed when the screen opened (previous login
    // in the embedded browser) is not auto-imported; only a fresh one is.
    val baseline = remember { cookieValue("sessionid") }
    val context = androidx.compose.ui.platform.LocalContext.current

    val webView = remember {
        CookieManager.getInstance().setAcceptCookie(true)
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            // Instagram hides the login form from embedded webviews: the stock
            // WebView UA carries the `wv` token and the page renders only the
            // logo. Present as a plain Chrome tab instead.
            settings.userAgentString = CHROME_MOBILE_UA
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val url = request.url
                    val host = url.host ?: return true
                    val scheme = url.scheme ?: return true
                    val instagram = host == "instagram.com" || host.endsWith(".instagram.com")
                    if (scheme != "https" || !instagram) {
                        status = "blocked a link outside instagram"
                        return true
                    }
                    return false
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (capturedSession != null) return
                    status = when {
                        url == null -> status
                        url.contains("/challenge") -> "security check — finish it in the page"
                        url.contains("/two_factor") -> "two-factor — enter the code in the page"
                        url.contains("/accounts/login") -> "sign in with your account"
                        else -> "signed in — capturing session"
                    }
                    // A page with no input elements means Instagram served the
                    // stripped shell it uses for unknown clients. Fall back to
                    // the desktop surface once, which always renders the form.
                    if (!desktopTried && url?.contains("/accounts/login") == true) {
                        view?.evaluateJavascript(
                            "(function(){return document.querySelectorAll('input').length})()",
                        ) { result ->
                            val fields = result.trim('"').toIntOrNull() ?: 0
                            if (fields == 0) {
                                desktopTried = true
                                status = "retrying with the desktop login page"
                                view.settings.userAgentString = CHROME_DESKTOP_UA
                                view.loadUrl(LOGIN_URL)
                            }
                        }
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true && capturedSession == null) {
                        status = "the login page did not load"
                    }
                }
            }
            loadUrl(LOGIN_URL)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView.stopLoading()
            webView.destroy()
        }
    }

    // Cookie polling. sessionid is only set once Instagram considers the
    // browser authenticated, so its appearance is the signal.
    LaunchedEffect(Unit) {
        while (isActive) {
            val header = cookieHeader()
            val id = valueOf(header, "sessionid")
            if (id != null && id.length >= 16 && id != baseline && id != capturedSession) {
                capturedSession = id
                capturedHeader = header
                status = "session captured — letting the engine in"
            }
            delay(700)
        }
    }

    // Import once per new sessionid. Re-read after a pause so a cookie caught
    // mid-write (same length, half a value) is never shipped to the engine.
    LaunchedEffect(capturedSession) {
        val id = capturedSession ?: return@LaunchedEffect
        if (id == attempted || viewModel.authBusy) return@LaunchedEffect
        delay(1200)
        val header = cookieHeader()
        if (valueOf(header, "sessionid") != id) return@LaunchedEffect
        attempted = id
        viewModel.signInWithSession(header)
    }

    BackHandler {
        if (webView.canGoBack()) webView.goBack() else onClose()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Paper,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "BROWSER LOGIN",
                    style = MaterialTheme.typography.labelSmall,
                    color = Muted,
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Paper,
                )
            }
        }
        Hairline()
        AndroidView(
            factory = { webView },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
        Hairline()
        Column(modifier = Modifier.padding(16.dp)) {
            val session = capturedSession
            Text(
                text = if (session != null) {
                    "sessionid ${mask(session)}"
                } else {
                    "The session cookie is lifted automatically after you log in. " +
                        "Nothing is stored until Instagram sets it."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
            )
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                GhostButton(
                    label = "Back",
                    modifier = Modifier.weight(1f),
                    onClick = onClose,
                )
                Spacer(Modifier.width(8.dp))
                GhostButton(
                    label = "Reset",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                        capturedHeader = null
                        capturedSession = null
                        attempted = null
                        desktopTried = false
                        webView.settings.userAgentString = CHROME_MOBILE_UA
                        status = "sign in with your account"
                        webView.loadUrl(LOGIN_URL)
                    },
                )
                Spacer(Modifier.width(8.dp))
                PrimaryButton(
                    label = "Enter",
                    modifier = Modifier.weight(1.4f),
                    enabled = capturedHeader != null,
                    busy = viewModel.authBusy,
                    onClick = {
                        val header = capturedHeader ?: return@PrimaryButton
                        attempted = valueOf(header, "sessionid")
                        viewModel.signInWithSession(header)
                    },
                )
            }
        }
    }
}

private fun cookieHeader(): String =
    CookieManager.getInstance().getCookie(WEB_ORIGIN).orEmpty()

private fun cookieValue(name: String): String? = valueOf(cookieHeader(), name)

private fun valueOf(header: String, name: String): String? =
    header.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.trim()
        ?.trim('"')
        ?.takeIf { it.isNotEmpty() }

private fun mask(value: String): String =
    if (value.length <= 10) "captured" else "${value.take(4)}…${value.takeLast(4)}"
