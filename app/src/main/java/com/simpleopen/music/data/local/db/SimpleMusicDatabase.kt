package com.simpleopen.music.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.QueueDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import com.simpleopen.music.data.local.db.entity.QueueItemEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity

@Database(
    entities = [
        TrackEntity::class,
        AlbumEntity::class,
        ArtistEntity::class,
        QueueItemEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class SimpleMusicDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun albumDao(): AlbumDao
    abstract fun artistDao(): ArtistDao
    abstract fun queueDao(): QueueDao

    companion object {
        const val DATABASE_NAME = "simple_music.db"
    }
}
