package com.simpleopen.music.ui.widget

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import com.simpleopen.music.audio.SimpleMusicPlaybackService

class SimpleMusicWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SimpleMusicWidget()
}

class WidgetPlaybackActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val action = parameters[KEY_ACTION] ?: return
        val serviceAction = when (action) {
            ACTION_TOGGLE_PLAY_PAUSE -> SimpleMusicPlaybackService.ACTION_WIDGET_TOGGLE_PLAY_PAUSE
            ACTION_NEXT -> SimpleMusicPlaybackService.ACTION_WIDGET_SKIP_NEXT
            ACTION_PREVIOUS -> SimpleMusicPlaybackService.ACTION_WIDGET_SKIP_PREVIOUS
            else -> return
        }
        val intent = Intent(context, SimpleMusicPlaybackService::class.java).apply {
            this.action = serviceAction
        }
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }.onFailure {
            runCatching { context.startService(intent) }
        }
    }

    companion object {
        val KEY_ACTION = ActionParameters.Key<String>("simple_music_widget_action")
        const val ACTION_TOGGLE_PLAY_PAUSE = "toggle_play_pause"
        const val ACTION_NEXT = "skip_next"
        const val ACTION_PREVIOUS = "skip_previous"
    }
}
