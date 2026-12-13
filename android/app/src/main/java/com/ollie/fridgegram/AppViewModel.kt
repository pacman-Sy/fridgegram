package com.ollie.fridgegram

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.ollie.fridgegram.core.CoreInfo
import com.ollie.fridgegram.core.FridgeClient
import com.ollie.fridgegram.core.FridgeException
import com.ollie.fridgegram.core.ImageLoader
import com.ollie.fridgegram.core.LoginResponse
import com.ollie.fridgegram.core.SessionInfo
import com.ollie.fridgegram.core.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

sealed interface BootState {
    data object Loading : BootState
    data class Ready(val info: CoreInfo) : BootState
    data class Failed(val message: String) : BootState
}

/**
 * Process-scoped owner of the native engine. Screens talk to [client] directly
 * and use [run] to funnel errors into the shared banner.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var boot by mutableStateOf<BootState>(BootState.Loading)
        private set

    var client: FridgeClient? = null
        private set

    var imageLoader: ImageLoader? = null
        private set

    var session by mutableStateOf(SessionInfo())
        private set

    var settings by mutableStateOf(Settings())
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    var authBusy by mutableStateOf(false)
        private set

    var authError by mutableStateOf<String?>(null)
        private set

    var pendingTwoFactor by mutableStateOf<LoginResponse?>(null)
        private set

    init {
        io.launch { bootstrap() }
    }

    private suspend fun bootstrap() {
        val built = FridgeClient.create(
            app.filesDir.absolutePath,
            app.cacheDir.absolutePath,
        )
        if (built == null) {
            boot = BootState.Failed("The native engine could not start.")
            return
        }
        client = built
        imageLoader = ImageLoader(built, io)
        runCatching {
            val current = built.session()
            val refreshed = if (current.user != null) built.refreshSession() else current
            session = refreshed
            settings = built.settings()
        }.onFailure { failure ->
            note(failure)
        }
        val info = runCatching { built.version() }
            .getOrDefault(CoreInfo("0.1.0", "i.instagram.com/api/v1"))
        boot = BootState.Ready(info)
    }

    fun dismissNotice() {
        notice = null
    }

    fun pushNotice(text: String) {
        notice = text
    }

    fun clearAuthError() {
        authError = null
    }

    fun signIn(username: String, password: String) {
        val engine = client ?: return
        if (authBusy) return
        authBusy = true
        authError = null
        io.launch {
            try {
                val response = engine.login(username, password)
                if (response.twoFactorRequired) {
                    pendingTwoFactor = response
                } else {
                    val current = engine.session()
                    withContext(Dispatchers.Main) {
                        session = current
                        settings = runCatching { engine.settings() }.getOrDefault(settings)
                        pendingTwoFactor = null
                    }
                }
            } catch (failure: Exception) {
                note(failure)
            } finally {
                withContext(Dispatchers.Main) { authBusy = false }
            }
        }
    }

    fun submitTwoFactor(code: String) {
        val engine = client ?: return
        if (authBusy) return
        authBusy = true
        authError = null
        io.launch {
            try {
                engine.verifyTwoFactor(code)
                val current = engine.session()
                withContext(Dispatchers.Main) {
                    session = current
                    pendingTwoFactor = null
                    settings = runCatching { engine.settings() }.getOrDefault(settings)
                }
            } catch (failure: Exception) {
                note(failure)
            } finally {
                withContext(Dispatchers.Main) { authBusy = false }
            }
        }
    }

    fun cancelTwoFactor() {
        pendingTwoFactor = null
        authError = null
    }

    fun signInWithSession(cookie: String) {
        val engine = client ?: return
        if (authBusy) return
        authBusy = true
        authError = null
        io.launch {
            try {
                val imported = engine.loginWithSession(cookie)
                withContext(Dispatchers.Main) {
                    session = imported
                    settings = runCatching { engine.settings() }.getOrDefault(settings)
                }
            } catch (failure: Exception) {
                note(failure)
            } finally {
                withContext(Dispatchers.Main) { authBusy = false }
            }
        }
    }

    fun signOut() {
        val engine = client ?: return
        io.launch {
            runCatching { engine.logout() }
            withContext(Dispatchers.Main) {
                session = SessionInfo()
                pendingTwoFactor = null
            }
        }
    }

    fun saveSettings(next: Settings, onSaved: (() -> Unit)? = null) {
        val engine = client ?: return
        val previous = settings
        settings = next
        io.launch {
            try {
                val saved = engine.updateSettings(next)
                withContext(Dispatchers.Main) {
                    settings = saved
                    onSaved?.invoke()
                }
            } catch (failure: Exception) {
                withContext(Dispatchers.Main) {
                    settings = previous
                    note(failure)
                }
            }
        }
    }

    fun report(failure: Throwable) {
        io.launch { note(failure) }
    }

    private suspend fun note(failure: Throwable) {
        val text = when (failure) {
            is FridgeException -> failure.message
            else -> failure.message ?: "Something went wrong."
        }
        withContext(Dispatchers.Main) { notice = text }
    }

    override fun onCleared() {
        super.onCleared()
        client?.close()
        client = null
    }
}
