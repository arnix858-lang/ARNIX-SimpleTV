package ru.iptvsimple.engine.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * База каналов «Просто ТВ».
 *
 * Схема каждой версии сохраняется в `engine/schemas`. При изменении схемы
 * повышаем версию и пишем миграцию — данные зрителя (избранное) не стираем.
 */
@Database(
    entities = [PlaylistEntity::class, ChannelEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class TvDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao
    abstract fun channels(): ChannelDao

    companion object {
        const val FILE_NAME = "tv.db"

        /** Файл базы прежних версий приложения, он больше не читается. */
        private const val OBSOLETE_FILE_NAME = "iptvsimple.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN epg_url TEXT")
                db.execSQL("ALTER TABLE channels ADD COLUMN tvg_id TEXT")
            }
        }

        fun open(context: Context): TvDatabase {
            val appContext = context.applicationContext
            return Room.databaseBuilder(appContext, TvDatabase::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        // Новая база создаётся один раз — заодно убираем старую.
                        appContext.deleteDatabase(OBSOLETE_FILE_NAME)
                    }
                })
                .build()
        }
    }
}
