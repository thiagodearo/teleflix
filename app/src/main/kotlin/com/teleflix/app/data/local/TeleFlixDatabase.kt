package com.teleflix.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChannelEntity::class,
        CatalogTitleEntity::class,
        MediaSourceEntity::class,
        WatchProgressEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class TeleFlixDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun catalogDao(): CatalogDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN category TEXT NOT NULL DEFAULT 'MOVIES_SERIES'")
                db.execSQL("ALTER TABLE media_sources ADD COLUMN contentKind TEXT NOT NULL DEFAULT 'VIDEO'")
                db.execSQL("ALTER TABLE media_sources ADD COLUMN moduleName TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN blocked INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): TeleFlixDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TeleFlixDatabase::class.java,
                "teleflix.db",
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
