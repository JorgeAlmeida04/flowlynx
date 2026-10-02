package com.flowlynx.browser.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [WorkspaceEntity::class, TabEntity::class, TabDeletionMarker::class, TabPendingDismiss::class, WorkspaceDeletionMarker::class],
    version = 4,
    exportSchema = false,
)
abstract class BrowserDatabase : RoomDatabase() {

    abstract fun browserDao(): BrowserDao

    companion object {
        const val DB_NAME = "browser_metadata.db"

        fun create(context: Context): BrowserDatabase =
            Room.databaseBuilder(context.applicationContext, BrowserDatabase::class.java, DB_NAME)
                .fallbackToDestructiveMigration()
                .build()
    }
}
