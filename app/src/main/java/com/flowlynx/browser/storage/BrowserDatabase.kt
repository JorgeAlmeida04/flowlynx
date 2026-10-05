package com.flowlynx.browser.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [WorkspaceEntity::class, TabEntity::class, TabDeletionMarker::class, TabPendingDismiss::class, WorkspaceDeletionMarker::class],
    version = BrowserDatabase.SCHEMA_VERSION,
    exportSchema = false,
)
abstract class BrowserDatabase : RoomDatabase() {

    abstract fun browserDao(): BrowserDao

    companion object {
        const val DB_NAME = "browser_metadata.db"

        /** Current schema version; the @Database version reads this const, pinned by BrowserMigrationTest. */
        const val SCHEMA_VERSION = 6

        /** 4->5: shared-pin structural flag; existing rows default unpinned. */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE tabs ADD COLUMN shared_pinned INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        /** 5->6: spec 6.2 per-tab Desktop Site flag; existing rows default mobile. */
        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE tabs ADD COLUMN desktop_site INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        /** Ordered migrations applied by [create]; pinned by BrowserMigrationTest. */
        val MIGRATIONS: List<Migration> = listOf(MIGRATION_4_5, MIGRATION_5_6)

        fun create(context: Context): BrowserDatabase =
            Room.databaseBuilder(context.applicationContext, BrowserDatabase::class.java, DB_NAME)
                .addMigrations(*MIGRATIONS.toTypedArray())
                .fallbackToDestructiveMigration()
                .build()
    }
}
