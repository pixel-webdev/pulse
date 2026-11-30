package com.pixelwebdev.pulse.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SessionEntity::class, SampleEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao

    companion object {
        fun create(context: Context): PulseDatabase =
            Room.databaseBuilder(context, PulseDatabase::class.java, "pulse.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
