package com.pathtrace.tracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackingSessionEntity::class,
        LocationPointEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class PathTraceDatabase : RoomDatabase() {
    abstract fun trackingDao(): TrackingDao

    companion object {
        @Volatile
        private var instance: PathTraceDatabase? = null

        fun getInstance(context: Context): PathTraceDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PathTraceDatabase::class.java,
                    "pathtrace.db"
                ).build().also { instance = it }
            }
        }
    }
}
