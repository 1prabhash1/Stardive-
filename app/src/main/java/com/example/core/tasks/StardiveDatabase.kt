package com.example.core.tasks

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ScheduledTaskEntity::class,
        TaskRunLogEntity::class,
        LessonEntity::class,
        MessageDraftEntity::class,
        ProcessedNotificationEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class StardiveDatabase : RoomDatabase() {
    abstract fun scheduledTaskDao(): ScheduledTaskDao

    companion object {
        @Volatile
        private var instance: StardiveDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learned_lessons` (
                        `id` TEXT NOT NULL,
                        `scopeKey` TEXT NOT NULL,
                        `mistakeSummary` TEXT NOT NULL,
                        `lessonRule` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `hitCount` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `lastUsedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `message_drafts` (
                        `id` TEXT NOT NULL,
                        `channel` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `recipient` TEXT NOT NULL,
                        `incomingSnippet` TEXT NOT NULL,
                        `draftText` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `safetyBlockReason` TEXT,
                        `notificationKey` TEXT,
                        `dedupKey` TEXT NOT NULL,
                        `isGroupChat` INTEGER NOT NULL,
                        `taskId` TEXT,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `processed_notifications` (
                        `dedupKey` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `processedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`dedupKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): StardiveDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    StardiveDatabase::class.java,
                    "stardive_tasks.db",
                ).addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
