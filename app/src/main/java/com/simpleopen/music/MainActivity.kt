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
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.simpleopen.theme.SimpleOpenTheme
import com.simpleopen.music.simpleopen.theme.ThemeMode
import com.simpleopen.music.ui.navigation.SimpleMusicAppRoot
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val themeModeFlow = preferencesRepository.preferences.map { it.themeMode }

        setContent {
            val themeMode by themeModeFlow.collectAsStateWithLifecycle(
                initialValue = ThemeMode.SYSTEM,
            )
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

            SimpleOpenTheme(themeMode = themeMode) {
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
