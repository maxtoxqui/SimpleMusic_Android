package com.simpleopen.music.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.simpleopen.music.BuildConfig
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.ArtistProfileCacheDao
import com.simpleopen.music.data.local.db.dao.LyricsCacheDao
import com.simpleopen.music.data.local.db.dao.PendingScrobbleDao
import com.simpleopen.music.data.local.db.dao.PendingStarDao
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.QueueDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.lyrics.AndroidEmbeddedLyricsReader
import com.simpleopen.music.data.local.lyrics.AndroidSidecarLrcStore
import com.simpleopen.music.data.local.lyrics.EmbeddedLyricsReader
import com.simpleopen.music.data.local.lyrics.SidecarLrcStore
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.network.NetworkStateMonitor
import com.simpleopen.music.data.network.NetworkStateProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    private val userAgent: String
        get() = "SimpleMusic/${BuildConfig.VERSION_NAME}"

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): SimpleMusicDatabase = Room.databaseBuilder(
        context,
        SimpleMusicDatabase::class.java,
        SimpleMusicDatabase.DATABASE_NAME,
    )
        .addMigrations(
            SimpleMusicDatabase.MIGRATION_1_2,
            SimpleMusicDatabase.MIGRATION_2_3,
            SimpleMusicDatabase.MIGRATION_3_4,
            SimpleMusicDatabase.MIGRATION_4_5,
        )
        .build()

    @Provides
    fun provideTrackDao(database: SimpleMusicDatabase): TrackDao = database.trackDao()

    @Provides
    fun provideAlbumDao(database: SimpleMusicDatabase): AlbumDao = database.albumDao()

    @Provides
    fun provideArtistDao(database: SimpleMusicDatabase): ArtistDao = database.artistDao()

    @Provides
    fun provideQueueDao(database: SimpleMusicDatabase): QueueDao = database.queueDao()

    @Provides
    fun provideServerDao(database: SimpleMusicDatabase): ServerDao = database.serverDao()

    @Provides
    fun providePlaylistDao(database: SimpleMusicDatabase): PlaylistDao = database.playlistDao()

    @Provides
    fun providePendingStarDao(database: SimpleMusicDatabase): PendingStarDao = database.pendingStarDao()

    @Provides
    fun provideLyricsCacheDao(database: SimpleMusicDatabase): LyricsCacheDao = database.lyricsCacheDao()

    @Provides
    fun provideArtistProfileCacheDao(database: SimpleMusicDatabase): ArtistProfileCacheDao =
        database.artistProfileCacheDao()

    @Provides
    fun providePlayEventDao(database: SimpleMusicDatabase): PlayEventDao = database.playEventDao()

    @Provides
    fun providePendingScrobbleDao(database: SimpleMusicDatabase): PendingScrobbleDao =
        database.pendingScrobbleDao()

    @Provides
    @Singleton
    fun provideEmbeddedLyricsReader(
        impl: AndroidEmbeddedLyricsReader,
    ): EmbeddedLyricsReader = impl

    @Provides
    @Singleton
    fun provideSidecarLrcStore(
        impl: AndroidSidecarLrcStore,
    ): SidecarLrcStore = impl

    @Provides
    @Singleton
    fun provideNetworkStateProvider(
        impl: NetworkStateMonitor,
    ): NetworkStateProvider = impl

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", userAgent)
                .build()
            chain.proceed(request)
        }
        .build()

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { context.preferencesDataStoreFile(PreferencesRepository.DATASTORE_NAME) },
    )

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
}
