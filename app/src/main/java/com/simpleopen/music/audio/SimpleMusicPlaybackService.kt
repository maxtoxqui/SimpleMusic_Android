package com.simpleopen.music.audio

import android.Manifest
import android.app.PendingIntent
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.data.repository.ScrobbleRepository
import com.simpleopen.music.domain.model.AudioFocusPolicy
import com.simpleopen.music.domain.model.ReplayGainMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Inject

/**
 * Foreground [MediaLibraryService] hosting ExoPlayer with the FOSS FFmpeg audio extension,
 * float-PCM [ReplayGainAudioProcessor], Media3 LRU stream cache (bypassed for local files),
 * local-first + Wi-Fi/Cellular Subsonic stream resolution, configurable audio focus (Duck vs.
 * Pause), noisy-output handling, optional Bluetooth reconnect auto-resume, and a
 * [MediaLibrarySession] ready for lock-screen, notification, AVRCP, and Android Auto.
 */
@AndroidEntryPoint
@OptIn(UnstableApi::class)
class SimpleMusicPlaybackService : MediaLibraryService() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    @Inject
    lateinit var streamCacheManager: StreamCacheManager

    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var serverDao: ServerDao

    @Inject
    lateinit var trackDao: TrackDao

    @Inject
    lateinit var subsonicApiClient: SubsonicApiClient

    @Inject
    lateinit var scrobbleRepository: ScrobbleRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var audioManager: AudioManager
    private lateinit var replayGainAudioProcessor: ReplayGainAudioProcessor
    private var mediaLibrarySession: MediaLibrarySession? = null

    private val playTracker = PlayTracker()
    private var playTrackerTickerJob: Job? = null

    private var currentReplayGainMode: ReplayGainMode = ReplayGainMode.OFF
    private var currentAudioFocusPolicy: AudioFocusPolicy = AudioFocusPolicy.PAUSE
    private var autoResumeOnBluetooth: Boolean = false
    private var lastOfflineOnlyMode: Boolean? = null

    private var activeFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus: Boolean = false
    private var pausedForTransientFocusLoss: Boolean = false
    private var isDucked: Boolean = false
    private var bluetoothReceiverRegistered: Boolean = false

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                if (isDucked) {
                    exoPlayer.volume = FULL_VOLUME
                    isDucked = false
                }
                if (pausedForTransientFocusLoss) {
                    pausedForTransientFocusLoss = false
                    exoPlayer.play()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                when (currentAudioFocusPolicy) {
                    AudioFocusPolicy.DUCK -> {
                        if (exoPlayer.isPlaying) {
                            exoPlayer.volume = DUCK_VOLUME
                            isDucked = true
                        }
                    }

                    AudioFocusPolicy.PAUSE -> {
                        if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                            pausedForTransientFocusLoss = true
                            exoPlayer.pause()
                        }
                    }
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                    pausedForTransientFocusLoss = true
                    exoPlayer.pause()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                pausedForTransientFocusLoss = false
                if (isDucked) {
                    exoPlayer.volume = FULL_VOLUME
                    isDucked = false
                }
                exoPlayer.pause()
                abandonAudioFocus()
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) return
            if (!autoResumeOnBluetooth) return
            if (!hasBluetoothConnectPermission()) return

            val state = intent.getIntExtra(
                BluetoothProfile.EXTRA_STATE,
                BluetoothProfile.STATE_DISCONNECTED,
            )
            if (state == BluetoothProfile.STATE_CONNECTED &&
                exoPlayer.mediaItemCount > 0 &&
                !exoPlayer.isPlaying &&
                exoPlayer.playbackState != Player.STATE_ENDED
            ) {
                if (requestAudioFocus()) {
                    exoPlayer.play()
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            applyReplayGainForMediaItem(mediaItem)
            val durationMs = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val forceNewSession = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
            val finalUpdate = playTracker.onTrackChanged(
                trackId = TrackMediaItemMapper.extractTrackId(mediaItem),
                durationMs = durationMs,
                isPlaying = exoPlayer.isPlaying,
                forceNewSession = forceNewSession,
            )
            if (finalUpdate != null) {
                scrobbleRepository.onSessionDurationUpdated(finalUpdate, clearSession = true)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val step = playTracker.onPlayingChanged(isPlaying)
            step.qualifiedPlay?.let(scrobbleRepository::onSessionQualified)
            step.durationUpdate?.let { scrobbleRepository.onSessionDurationUpdated(it) }
            if (isPlaying) {
                startPlayTrackerTicker()
            } else {
                stopPlayTrackerTicker()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                pausedForTransientFocusLoss = false
                if (!hasAudioFocus && !requestAudioFocus()) {
                    exoPlayer.pause()
                }
            } else if (!pausedForTransientFocusLoss) {
                abandonAudioFocus()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                val durationMs = exoPlayer.duration
                if (durationMs != C.TIME_UNSET && durationMs > 0L) {
                    playTracker.updateTrackDuration(durationMs)
                }
            }
            if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                if (playbackState == Player.STATE_ENDED) {
                    stopPlayTrackerTicker()
                    val step = playTracker.onTrackEnded()
                    step.qualifiedPlay?.let(scrobbleRepository::onSessionQualified)
                    step.durationUpdate?.let {
                        scrobbleRepository.onSessionDurationUpdated(it, clearSession = true)
                    }
                }
                if (!pausedForTransientFocusLoss) {
                    abandonAudioFocus()
                }
            }
        }
    }

    private val librarySessionCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val rootItem = MediaItem.Builder()
                .setMediaId(MEDIA_ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(getString(com.simpleopen.music.R.string.app_name))
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            // Browse tree stub for future Android Auto integration.
            return Futures.immediateFuture(
                LibraryResult.ofItemList(ImmutableList.of(), params),
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            val needsRemoteResolution = mediaItems.any { item ->
                item.localConfiguration == null && item.requestMetadata.mediaUri == null
            }
            if (!needsRemoteResolution) {
                val fastResolved = mediaItems.map { item ->
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val uri = item.requestMetadata.mediaUri
                        if (uri != null) {
                            item.buildUpon().setUri(uri).build()
                        } else {
                            item
                        }
                    }
                }
                return Futures.immediateFuture(fastResolved)
            }

            return serviceScope.future(Dispatchers.IO) {
                resolveMediaItemsOnIo(mediaItems)
            }
        }
    }

    private suspend fun resolveMediaItemsOnIo(mediaItems: List<MediaItem>): List<MediaItem> {
        val prefs = preferencesRepository.getCurrentPreferences()
        val effectiveQuality = StreamingQualityResolver.resolve(
            isMeteredOrCellular = isCurrentNetworkMeteredOrCellular(),
            wifiQuality = prefs.wifiStreamQuality,
            cellularQuality = prefs.cellularStreamQuality,
        )

        val trackIdsToLookup = mediaItems.mapNotNull { item ->
            if (item.localConfiguration == null && item.requestMetadata.mediaUri == null) {
                TrackMediaItemMapper.extractTrackId(item)
            } else {
                null
            }
        }.distinct()

        val dbTracksById = if (trackIdsToLookup.isNotEmpty()) {
            runCatching {
                trackIdsToLookup.chunked(SQLITE_IN_CHUNK_SIZE)
                    .flatMap { chunk -> trackDao.getByIds(chunk) }
                    .associateBy { it.id }
            }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }

        val streamTargetCache = mutableMapOf<Long, SubsonicApiClient.ResolvedStreamTarget?>()

        return mediaItems.map { item ->
            if (item.localConfiguration != null) {
                return@map item
            }
            val requestUri = item.requestMetadata.mediaUri
            if (requestUri != null) {
                return@map item.buildUpon().setUri(requestUri).build()
            }

            var serverId = TrackMediaItemMapper.extractSubsonicServerId(item)
            var songId = TrackMediaItemMapper.extractSubsonicSongId(item)

            // Local-first check against Room in case the track finished downloading after queueing.
            val trackId = TrackMediaItemMapper.extractTrackId(item)
            val dbTrack = trackId?.let { dbTracksById[it] }
            if (dbTrack != null) {
                if (StreamingQualityResolver.shouldPlayLocal(dbTrack.localUri, dbTrack.localPath)) {
                    val localResolved = dbTrack.localUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
                        ?: dbTrack.localPath?.takeIf { it.isNotBlank() }?.let { Uri.fromFile(File(it)) }
                    if (localResolved != null) {
                        return@map item.buildUpon().setUri(localResolved).build()
                    }
                }
                if (serverId == null) serverId = dbTrack.subsonicServerId
                if (songId == null) songId = dbTrack.subsonicSongId
            }

            if (serverId != null && !songId.isNullOrBlank()) {
                val streamTarget = streamTargetCache.getOrPut(serverId) {
                    runCatching {
                        val server = serverDao.getById(serverId)?.toDomain() ?: return@runCatching null
                        subsonicApiClient.resolveStreamTarget(server)
                    }.getOrNull()
                }
                val streamUrl = streamTarget?.buildStreamUrl(
                    songId = songId,
                    quality = effectiveQuality,
                )
                if (!streamUrl.isNullOrBlank()) {
                    // Use a stable cache key independent of salted Subsonic auth tokens so
                    // LRU cache hits work reliably across replays and seeks.
                    val cacheKey = "subsonic_${serverId}_${songId}_${effectiveQuality.name}"
                    return@map item.buildUpon()
                        .setUri(Uri.parse(streamUrl))
                        .setCustomCacheKey(cacheKey)
                        .build()
                }
            }

            item
        }
    }

    private fun isCurrentNetworkMeteredOrCellular(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return cm.isActiveNetworkMetered
        val capabilities = cm.getNetworkCapabilities(activeNetwork)
            ?: return cm.isActiveNetworkMetered
        val isCellularOnly = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return isCellularOnly || cm.isActiveNetworkMetered
    }

    override fun onCreate() {
        super.onCreate()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        replayGainAudioProcessor = ReplayGainAudioProcessor()

        // Prefer FFmpeg extension renderer (org.jellyfin.media3:media3-ffmpeg-decoder)
        // so FLAC, ALAC, APE, WMA, Opus, WAV, MP3, AAC, and OGG decode cleanly.
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(replayGainAudioProcessor))
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val media3AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(
            streamCacheManager.buildCacheDataSourceFactory(okHttpClient),
        )

        exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(media3AudioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer.addListener(playerListener)

        val sessionBuilder = MediaLibrarySession.Builder(this, exoPlayer, librarySessionCallback)
        createSessionActivityPendingIntent()?.let { sessionBuilder.setSessionActivity(it) }
        mediaLibrarySession = sessionBuilder.build()

        registerBluetoothReceiver()
        observePreferences()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        stopPlayTrackerTicker()
        playTracker.onStopped()?.let { finalUpdate ->
            scrobbleRepository.onSessionDurationUpdated(finalUpdate, clearSession = true)
        }
        unregisterBluetoothReceiver()
        abandonAudioFocus()
        serviceScope.cancel()
        exoPlayer.removeListener(playerListener)
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        exoPlayer.release()
        super.onDestroy()
    }

    private fun startPlayTrackerTicker() {
        if (playTrackerTickerJob?.isActive == true) return
        playTrackerTickerJob = serviceScope.launch {
            while (isActive) {
                delay(PLAY_TRACKER_TICK_MS)
                val durationMs = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                val step = playTracker.onTick(durationMs)
                step.qualifiedPlay?.let(scrobbleRepository::onSessionQualified)
                step.durationUpdate?.let { scrobbleRepository.onSessionDurationUpdated(it) }
            }
        }
    }

    private fun stopPlayTrackerTicker() {
        playTrackerTickerJob?.cancel()
        playTrackerTickerJob = null
    }

    private fun observePreferences() {
        serviceScope.launch {
            preferencesRepository.preferences.collectLatest { prefs ->
                val replayGainChanged = prefs.replayGainMode != currentReplayGainMode
                val focusPolicyChanged = prefs.audioFocusPolicy != currentAudioFocusPolicy
                val exitedOfflineOnly = lastOfflineOnlyMode == true && !prefs.offlineOnlyMode

                currentReplayGainMode = prefs.replayGainMode
                currentAudioFocusPolicy = prefs.audioFocusPolicy
                autoResumeOnBluetooth = prefs.autoResumeOnBluetooth
                lastOfflineOnlyMode = prefs.offlineOnlyMode

                withContext(Dispatchers.IO) {
                    streamCacheManager.updateCacheLimitMb(prefs.streamCacheLimitMb)
                }

                if (exitedOfflineOnly) {
                    launch(Dispatchers.IO) {
                        scrobbleRepository.scheduleSyncIfNeeded()
                    }
                }
                if (replayGainChanged) {
                    applyReplayGainForMediaItem(exoPlayer.currentMediaItem)
                }
                if (focusPolicyChanged && hasAudioFocus) {
                    // Refresh AudioFocusRequest so setWillPauseWhenDucked matches new policy.
                    requestAudioFocus()
                }
            }
        }
    }

    private fun applyReplayGainForMediaItem(mediaItem: MediaItem?) {
        val targetGainDb = when (currentReplayGainMode) {
            ReplayGainMode.OFF -> null
            ReplayGainMode.TRACK -> {
                TrackMediaItemMapper.extractReplayGainTrackDb(mediaItem)
                    ?: TrackMediaItemMapper.extractReplayGainAlbumDb(mediaItem)
            }

            ReplayGainMode.ALBUM -> {
                TrackMediaItemMapper.extractReplayGainAlbumDb(mediaItem)
                    ?: TrackMediaItemMapper.extractReplayGainTrackDb(mediaItem)
            }
        }
        replayGainAudioProcessor.setGainDb(targetGainDb)
    }

    private fun requestAudioFocus(): Boolean {
        activeFocusRequest?.let { previous ->
            audioManager.abandonAudioFocusRequest(previous)
            activeFocusRequest = null
        }

        val frameworkAttributes = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(frameworkAttributes)
            .setWillPauseWhenDucked(currentAudioFocusPolicy == AudioFocusPolicy.PAUSE)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener(audioFocusChangeListener)
            .build()

        val result = audioManager.requestAudioFocus(focusRequest)
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        activeFocusRequest = if (hasAudioFocus) focusRequest else null
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        val request = activeFocusRequest
        if (request != null) {
            audioManager.abandonAudioFocusRequest(request)
            activeFocusRequest = null
        }
        hasAudioFocus = false
        if (isDucked) {
            exoPlayer.volume = FULL_VOLUME
            isDucked = false
        }
    }

    private fun registerBluetoothReceiver() {
        if (bluetoothReceiverRegistered) return
        val filter = IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        bluetoothReceiverRegistered = true
    }

    private fun unregisterBluetoothReceiver() {
        if (!bluetoothReceiverRegistered) return
        runCatching { unregisterReceiver(bluetoothReceiver) }
        bluetoothReceiverRegistered = false
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun createSessionActivityPendingIntent(): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val MEDIA_ROOT_ID = "simple_music_root"
        private const val FULL_VOLUME = 1.0f
        private const val DUCK_VOLUME = 0.2f
        private const val SQLITE_IN_CHUNK_SIZE = 450
        private const val PLAY_TRACKER_TICK_MS = 1_000L
    }
}
