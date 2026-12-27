package io.github.parsainnerd.musicplayer

import io.github.parsainnerd.musicplayer.ui.NowPlayingScreen
import android.content.res.Resources
import android.content.Context
import android.Manifest
import android.app.UiModeManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.parsainnerd.musicplayer.ui.DeniedScreen
import io.github.parsainnerd.musicplayer.ui.MusicTheme
import io.github.parsainnerd.musicplayer.ui.TracksScreen
import io.github.parsainnerd.musicplayer.ui.WelcomeScreen

// The same bar backgrounds androidx.activity uses by default.
private val lightScrim = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val darkScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

private val audioPermission =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

class MainActivity : ComponentActivity() {
    private val viewModel: LibraryViewModel by viewModels()
    private var granted by mutableStateOf(false)
    private var asked by mutableStateOf(false)

    private var shownLanguage = ""

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.localized())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val preferences = getSharedPreferences("app", MODE_PRIVATE)
        asked = preferences.getBoolean("permission_asked", false)
        granted = hasPermission()
        shownLanguage = resources.configuration.locales[0].language
        viewModel.showingLanguage(shownLanguage)
        // Not again after rotation, or when reopened from the recent apps.
        if (savedInstanceState == null) open(intent)

        setContent {
            // Recreating applies a new language and direction; playback is not touched.
            val language = viewModel.language
            LaunchedEffect(language) {
                val wanted = languageFor(language, Resources.getSystem().configuration.locales[0].language)
                if (wanted != shownLanguage) recreate()
            }
            val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
                preferences.edit().putBoolean("permission_asked", true).apply()
                asked = true
                granted = allowed
            }
            val theme = viewModel.theme
            val dark = isDark(theme, isSystemInDarkTheme())
            // Status and navigation bar icons follow the app's theme, not the phone's.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(lightScrim, darkScrim) { dark },
                )
                onDispose {}
            }
            // Android 12+ also uses it for the window shown while the app starts.
            LaunchedEffect(theme) { applyNightMode(theme) }
            MusicTheme(dark) {
                when {
                    granted -> {
                        val notifications = rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestPermission(),
                        ) {} // Playback works either way.
                        LaunchedEffect(Unit) {
                            viewModel.start()
                            viewModel.player.connect()
                            if (Build.VERSION.SDK_INT >= 33 &&
                                !preferences.getBoolean("notifications_asked", false) &&
                                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                preferences.edit().putBoolean("notifications_asked", true).apply()
                                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        TracksScreen(viewModel)
                    }
                    asked -> DeniedScreen(
                        onAskAgain = { request.launch(audioPermission) },
                        onOpenSettings = ::openSettings,
                    )
                    else -> WelcomeScreen(onContinue = { request.launch(audioPermission) })
                }
                // A file from another app plays without the library permission.
                if (!granted && viewModel.openPlayer && viewModel.player.nowPlaying != null) {
                    NowPlayingScreen(viewModel, onClose = { viewModel.openPlayer = false })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (hasPermission() || viewModel.hasExternal) viewModel.player.connect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        viewModel.openExternal(intent.data ?: return, hasPermission())
    }

    override fun onStop() {
        // No player updates while nothing is visible; the service keeps playing.
        viewModel.player.disconnect()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // The permission may have been changed in Settings.
        granted = hasPermission()
    }

    private fun applyNightMode(theme: AppTheme) {
        if (Build.VERSION.SDK_INT < 31) return
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (theme) {
                AppTheme.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                AppTheme.LIGHT -> UiModeManager.MODE_NIGHT_NO
                AppTheme.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    private fun hasPermission() =
        checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED

    private fun openSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
    }
}
