package com.simpleopen.music.ui.widget

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.simpleopen.music.MainActivity
import com.simpleopen.music.R
import java.io.File

class SimpleMusicWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, EXPANDED_SIZE),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetStateStore.load(context)
        val artworkBitmap = snapshot.artworkFilePath?.let { path ->
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }.getOrNull()
        }

        provideContent {
            GlanceTheme {
                WidgetContent(
                    context = context,
                    snapshot = snapshot,
                    artworkBitmap = artworkBitmap,
                )
            }
        }
    }

    @Composable
    private fun WidgetContent(
        context: Context,
        snapshot: WidgetPlaybackSnapshot,
        artworkBitmap: android.graphics.Bitmap?,
    ) {
        val size = LocalSize.current
        val isExpanded = size.height >= 100.dp

        val displayTitle = when {
            snapshot.hasTrack && snapshot.title.isNotBlank() -> snapshot.title
            snapshot.hasTrack -> context.getString(R.string.unknown_title)
            else -> context.getString(R.string.widget_idle_title)
        }
        val displaySubtitle = when {
            snapshot.hasTrack && snapshot.artist.isNotBlank() -> snapshot.artist
            snapshot.hasTrack -> context.getString(R.string.unknown_artist)
            else -> context.getString(R.string.widget_idle_subtitle)
        }

        val artSize = if (isExpanded) 76.dp else 52.dp
        val controlSize = if (isExpanded) 40.dp else 34.dp

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .cornerRadius(20.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isExpanded) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .defaultWeight()
                            .clickable(actionStartActivity<MainActivity>()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WidgetArtwork(
                            artworkBitmap = artworkBitmap,
                            size = artSize,
                            contentDescription = displayTitle,
                        )
                        Spacer(modifier = GlanceModifier.width(12.dp))
                        Column(
                            modifier = GlanceModifier.defaultWeight(),
                        ) {
                            Text(
                                text = displayTitle,
                                maxLines = 1,
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Text(
                                text = displaySubtitle,
                                maxLines = 1,
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                ),
                            )
                            if (snapshot.qualityLabel.isNotBlank()) {
                                Spacer(modifier = GlanceModifier.height(2.dp))
                                Text(
                                    text = snapshot.qualityLabel,
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = GlanceTheme.colors.primary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                )
                            }
                        }
                    }
                    Spacer(modifier = GlanceModifier.height(6.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WidgetControlButton(
                            drawableRes = R.drawable.ic_widget_prev,
                            contentDescription = context.getString(R.string.player_previous_cd),
                            action = WidgetPlaybackActionCallback.ACTION_PREVIOUS,
                            buttonSize = controlSize,
                        )
                        Spacer(modifier = GlanceModifier.width(20.dp))
                        WidgetControlButton(
                            drawableRes = if (snapshot.isPlaying) {
                                R.drawable.ic_widget_pause
                            } else {
                                R.drawable.ic_widget_play
                            },
                            contentDescription = context.getString(
                                if (snapshot.isPlaying) R.string.player_pause_cd else R.string.player_play_cd,
                            ),
                            action = WidgetPlaybackActionCallback.ACTION_TOGGLE_PLAY_PAUSE,
                            buttonSize = controlSize + 4.dp,
                            emphasized = true,
                        )
                        Spacer(modifier = GlanceModifier.width(20.dp))
                        WidgetControlButton(
                            drawableRes = R.drawable.ic_widget_next,
                            contentDescription = context.getString(R.string.player_next_cd),
                            action = WidgetPlaybackActionCallback.ACTION_NEXT,
                            buttonSize = controlSize,
                        )
                    }
                }
            } else {
                Row(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity<MainActivity>()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WidgetArtwork(
                            artworkBitmap = artworkBitmap,
                            size = artSize,
                            contentDescription = displayTitle,
                        )
                        Spacer(modifier = GlanceModifier.width(10.dp))
                        Column(modifier = GlanceModifier.defaultWeight()) {
                            Text(
                                text = displayTitle,
                                maxLines = 1,
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Text(
                                text = displaySubtitle,
                                maxLines = 1,
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurfaceVariant,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                    }
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    WidgetControlButton(
                        drawableRes = R.drawable.ic_widget_prev,
                        contentDescription = context.getString(R.string.player_previous_cd),
                        action = WidgetPlaybackActionCallback.ACTION_PREVIOUS,
                        buttonSize = controlSize,
                    )
                    Spacer(modifier = GlanceModifier.width(2.dp))
                    WidgetControlButton(
                        drawableRes = if (snapshot.isPlaying) {
                            R.drawable.ic_widget_pause
                        } else {
                            R.drawable.ic_widget_play
                        },
                        contentDescription = context.getString(
                            if (snapshot.isPlaying) R.string.player_pause_cd else R.string.player_play_cd,
                        ),
                        action = WidgetPlaybackActionCallback.ACTION_TOGGLE_PLAY_PAUSE,
                        buttonSize = controlSize,
                        emphasized = true,
                    )
                    Spacer(modifier = GlanceModifier.width(2.dp))
                    WidgetControlButton(
                        drawableRes = R.drawable.ic_widget_next,
                        contentDescription = context.getString(R.string.player_next_cd),
                        action = WidgetPlaybackActionCallback.ACTION_NEXT,
                        buttonSize = controlSize,
                    )
                }
            }
        }
    }

    @Composable
    private fun WidgetArtwork(
        artworkBitmap: android.graphics.Bitmap?,
        size: androidx.compose.ui.unit.Dp,
        contentDescription: String,
    ) {
        if (artworkBitmap != null) {
            Image(
                provider = ImageProvider(artworkBitmap),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier
                    .size(size)
                    .cornerRadius(12.dp),
            )
        } else {
            Box(
                modifier = GlanceModifier
                    .size(size)
                    .background(GlanceTheme.colors.primaryContainer)
                    .cornerRadius(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_music_note),
                    contentDescription = contentDescription,
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
                    modifier = GlanceModifier.size(size / 2),
                )
            }
        }
    }

    @Composable
    private fun WidgetControlButton(
        drawableRes: Int,
        contentDescription: String,
        action: String,
        buttonSize: androidx.compose.ui.unit.Dp,
        emphasized: Boolean = false,
    ) {
        Box(
            modifier = GlanceModifier
                .size(buttonSize)
                .background(
                    if (emphasized) GlanceTheme.colors.primaryContainer else GlanceTheme.colors.surface,
                )
                .cornerRadius(buttonSize / 2)
                .clickable(
                    actionRunCallback<WidgetPlaybackActionCallback>(
                        actionParametersOf(WidgetPlaybackActionCallback.KEY_ACTION to action),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(drawableRes),
                contentDescription = contentDescription,
                colorFilter = ColorFilter.tint(
                    if (emphasized) GlanceTheme.colors.onPrimaryContainer else GlanceTheme.colors.onSurface,
                ),
                modifier = GlanceModifier.size(20.dp),
            )
        }
    }

    companion object {
        private val COMPACT_SIZE = DpSize(250.dp, 60.dp)
        private val EXPANDED_SIZE = DpSize(250.dp, 118.dp)
    }
}
