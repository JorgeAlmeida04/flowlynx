package com.flowlynx.browser.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [WorkspaceEntity::class, TabEntity::class, TabDeletionMarker::class, TabPendingDismiss::class, WorkspaceDeletionMarker::class],
    version = 5,
    exportSchema = false,
)
abstract class BrowserDatabase : RoomDatabase() {

    abstract fun browserDao(): BrowserDao

    companion object {
        const val DB_NAME = "browser_metadata.db"

        /** 4->5: shared-pin structural flag; existing rows default unpinned. */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE tabs ADD COLUMN shared_pinned INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        fun create(context: Context): BrowserDatabase =
            Room.databaseBuilder(context.applicationContext, BrowserDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_4_5)
                .fallbackToDestructiveMigration()
                .build()
    }
}
