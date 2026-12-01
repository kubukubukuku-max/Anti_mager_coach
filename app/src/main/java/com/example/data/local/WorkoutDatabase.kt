package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [WorkoutSessionEntity::class, WorkoutEvaluationEntity::class],
    version = 2,
    exportSchema = false
)
abstract class WorkoutDatabase : RoomDatabase() {

    abstract fun workoutSessionDao(): WorkoutSessionDao
    abstract fun workoutEvaluationDao(): WorkoutEvaluationDao

    companion object {
        private const val DATABASE_NAME = "anti_mager_workouts.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workout_evaluations` (
                        `id` TEXT NOT NULL,
                        `evaluated_at_iso` TEXT NOT NULL,
                        `evaluated_at_millis` INTEGER NOT NULL,
                        `session_title` TEXT NOT NULL,
                        `focus_muscle` TEXT NOT NULL,
                        `sport_type` TEXT NOT NULL,
                        `duration_min` INTEGER NOT NULL,
                        `mode_used` TEXT NOT NULL,
                        `rating` TEXT NOT NULL,
                        `notes` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: WorkoutDatabase? = null

        fun getInstance(context: Context): WorkoutDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WorkoutDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
