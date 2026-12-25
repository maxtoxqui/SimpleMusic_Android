package com.simpleopen.music

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.simpleopen.theme.AlbumArtColorExtractor
import com.simpleopen.music.simpleopen.theme.SimpleOpenTheme
import com.simpleopen.music.simpleopen.theme.ThemeMode
import com.simpleopen.music.ui.navigation.SimpleMusicAppRoot
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    @Inject
    lateinit var playbackController: PlaybackController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefsFlow = preferencesRepository.preferences
        val artworkUriFlow = playbackController.playbackState
            .map { it.currentTrack?.artworkUri }
            .distinctUntilChanged()

        setContent {
            val prefs by prefsFlow.collectAsStateWithLifecycle(
                initialValue = AppPreferences(),
            )
            val artworkUri by artworkUriFlow.collectAsStateWithLifecycle(initialValue = null)
            var albumSeedColor by remember { mutableStateOf<ComposeColor?>(null) }

            LaunchedEffect(prefs.albumArtTheme, artworkUri) {
                albumSeedColor = if (prefs.albumArtTheme && !artworkUri.isNullOrBlank()) {
                    withContext(Dispatchers.IO) {
                        AlbumArtColorExtractor.loadSeedColor(applicationContext, artworkUri)
                    }
                } else {
                    null
                }
            }

            val themeMode = prefs.themeMode
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.AMOLED -> true
            }

            DisposableEffect(useDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        lightScrim = Color.TRANSPARENT,
                        darkScrim = Color.TRANSPARENT,
                    ) { useDarkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        lightScrim = Color.TRANSPARENT,
                        darkScrim = Color.TRANSPARENT,
                    ) { useDarkTheme },
                )
                onDispose {}
            }

            SimpleOpenTheme(
                themeMode = themeMode,
                dynamicColor = prefs.dynamicColor,
                seedColorOverride = albumSeedColor,
            ) {
                SimpleMusicAppRoot()
            }
        }
    }

    companion object {
        fun requiredAudioPermission(): String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }

        fun hasAudioPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                requiredAudioPermission(),
            ) == PackageManager.PERMISSION_GRANTED
    }
}
