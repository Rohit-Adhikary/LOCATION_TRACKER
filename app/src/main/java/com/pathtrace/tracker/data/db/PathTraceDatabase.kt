package com.pathtrace.tracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackingSessionEntity::class,
        LocationPointEntity::class,
        SavedPlaceEntity::class,
        StayEpisodeEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class PathTraceDatabase : RoomDatabase() {
    abstract fun trackingDao(): TrackingDao

    companion object {
        @Volatile
        private var instance: PathTraceDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Upgrade tracking_sessions with cloud UUID & rich analytics counters
                db.execSQL(
                    "ALTER TABLE tracking_sessions ADD COLUMN remoteId TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE tracking_sessions ADD COLUMN movingDurationMs INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE tracking_sessions ADD COLUMN stoppedDurationMs INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE tracking_sessions ADD COLUMN maxSpeedMps REAL NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE tracking_sessions ADD COLUMN cachedHitCount INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE tracking_sessions ADD COLUMN isSynced INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    UPDATE tracking_sessions
                    SET remoteId = lower(
                        hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' ||
                        substr(hex(randomblob(2)), 2) || '-' ||
                        substr('89ab', abs(random()) % 4 + 1, 1) ||
                        substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))
                    )
                    WHERE remoteId = ''
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_tracking_sessions_remoteId ON tracking_sessions(remoteId)"
                )

                // Upgrade location_points with cloud UUID & sync index
                db.execSQL(
                    "ALTER TABLE location_points ADD COLUMN remoteId TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    """
                    UPDATE location_points
                    SET remoteId = lower(
                        hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' ||
                        substr(hex(randomblob(2)), 2) || '-' ||
                        substr('89ab', abs(random()) % 4 + 1, 1) ||
                        substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))
                    )
                    WHERE remoteId = ''
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_location_points_remoteId ON location_points(remoteId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_location_points_isSynced ON location_points(isSynced)"
                )

                // Create saved_places table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_places (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        remoteId TEXT NOT NULL,
                        name TEXT NOT NULL,
                        centerLat REAL NOT NULL,
                        centerLon REAL NOT NULL,
                        radiusMeters REAL NOT NULL,
                        createdAtUtcMs INTEGER NOT NULL,
                        updatedAtUtcMs INTEGER NOT NULL,
                        isSynced INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_saved_places_remoteId ON saved_places(remoteId)"
                )

                // Create stay_episodes table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS stay_episodes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        remoteId TEXT NOT NULL,
                        sessionId INTEGER,
                        placeId INTEGER,
                        centerLat REAL NOT NULL,
                        centerLon REAL NOT NULL,
                        arrivedAtUtcMs INTEGER NOT NULL,
                        departedAtUtcMs INTEGER NOT NULL,
                        durationMs INTEGER NOT NULL,
                        sampleCount INTEGER NOT NULL,
                        updatedAtUtcMs INTEGER NOT NULL,
                        isSynced INTEGER NOT NULL,
                        FOREIGN KEY(sessionId) REFERENCES tracking_sessions(id) ON UPDATE NO ACTION ON DELETE SET NULL,
                        FOREIGN KEY(placeId) REFERENCES saved_places(id) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_stay_episodes_remoteId ON stay_episodes(remoteId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_stay_episodes_arrivedAtUtcMs ON stay_episodes(arrivedAtUtcMs)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_stay_episodes_sessionId ON stay_episodes(sessionId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_stay_episodes_placeId ON stay_episodes(placeId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_stay_episodes_isSynced ON stay_episodes(isSynced)"
                )
            }
        }

        fun getInstance(context: Context): PathTraceDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PathTraceDatabase::class.java,
                    "pathtrace.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
