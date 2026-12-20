package com.teleflix.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChannelEntity::class,
        CatalogTitleEntity::class,
        MediaSourceEntity::class,
        WatchProgressEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TeleFlixDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun catalogDao(): CatalogDao

    companion object {
        fun build(context: Context): TeleFlixDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TeleFlixDatabase::class.java,
                "teleflix.db",
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
