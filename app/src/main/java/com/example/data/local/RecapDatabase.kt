package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProjectEntity::class, SegmentEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class RecapDatabase : RoomDatabase() {
    abstract fun recapDao(): RecapDao

    companion object {
        @Volatile
        private var INSTANCE: RecapDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN projectMode TEXT NOT NULL DEFAULT 'DUBBING'"
                )
            }
        }

        fun getInstance(context: Context): RecapDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RecapDatabase::class.java,
                    "recap_studio.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
        }
    }
}
