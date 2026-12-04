package com.pixelwebdev.pulse.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [SessionEntity::class, SampleEntity::class, DailySampleEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao
    abstract fun daily(): DailyDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_samples` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `day` TEXT NOT NULL,
                        `epochSecond` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `bpm` INTEGER NOT NULL,
                        `rr` TEXT NOT NULL,
                        `zone` TEXT NOT NULL,
                        `sessionId` INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_samples_epochSecond` ON `daily_samples` (`epochSecond`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_daily_samples_day` ON `daily_samples` (`day`)",
                )
            }
        }

        fun create(context: Context): PulseDatabase =
            Room.databaseBuilder(context, PulseDatabase::class.java, "pulse.db")
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build()
    }
}
