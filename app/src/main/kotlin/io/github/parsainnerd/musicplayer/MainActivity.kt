package io.github.parsainnerd.musicplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.parsainnerd.musicplayer.ui.DeniedScreen
import io.github.parsainnerd.musicplayer.ui.MusicTheme
import io.github.parsainnerd.musicplayer.ui.TracksScreen
import io.github.parsainnerd.musicplayer.ui.WelcomeScreen

private val audioPermission =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

class MainActivity : ComponentActivity() {
    private val viewModel: LibraryViewModel by viewModels()
    private var granted by mutableStateOf(false)
    private var asked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val preferences = getSharedPreferences("app", MODE_PRIVATE)
        asked = preferences.getBoolean("permission_asked", false)
        granted = hasPermission()

        setContent {
            val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
                preferences.edit().putBoolean("permission_asked", true).apply()
                asked = true
                granted = allowed
            }
            MusicTheme {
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
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (hasPermission()) viewModel.player.connect()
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

    private fun hasPermission() =
        checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED

    private fun openSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
    }
}
