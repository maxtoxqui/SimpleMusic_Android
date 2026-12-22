package com.simpleopen.music.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.QueueDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): SimpleMusicDatabase = Room.databaseBuilder(
        context,
        SimpleMusicDatabase::class.java,
        SimpleMusicDatabase.DATABASE_NAME,
    ).build()

    @Provides
    fun provideTrackDao(database: SimpleMusicDatabase): TrackDao = database.trackDao()

    @Provides
    fun provideAlbumDao(database: SimpleMusicDatabase): AlbumDao = database.albumDao()

    @Provides
    fun provideArtistDao(database: SimpleMusicDatabase): ArtistDao = database.artistDao()

    @Provides
    fun provideQueueDao(database: SimpleMusicDatabase): QueueDao = database.queueDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile(PreferencesRepository.DATASTORE_NAME) },
    )

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
}
