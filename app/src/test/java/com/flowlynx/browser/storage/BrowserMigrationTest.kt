package com.flowlynx.browser.storage

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Spec 6.4 migration guard: the schema is at version 8, the 5->6, 6->7, and
 * 7->8 migrations are registered for [BrowserDatabase.create], and their SQL
 * adds the `desktop_site` flag, the `origin_permissions` table, and the
 * `browsing_data_purge_markers` table. No MigrationTestHelper harness exists
 * in this module (no `room-testing` dep), so migration bodies run against a
 * recording [SupportSQLiteDatabase] proxy instead of a device database.
 */
class BrowserMigrationTest {

    @Test
    fun database_isVersion10() {
        // SCHEMA_VERSION feeds the @Database version above (@Database is
        // CLASS-retention, so the annotation itself is unreadable at
        // runtime); the const is the single source of truth.
        assertEquals(10, BrowserDatabase.SCHEMA_VERSION)
    }

    @Test
    fun migrations_register5to6() {
        val registered = BrowserDatabase.MIGRATIONS.firstOrNull {
            it.startVersion == 5 && it.endVersion == 6
        }
        assertSame(BrowserDatabase.MIGRATION_5_6, registered)
    }

    @Test
    fun migrations_register6to7() {
        val registered = BrowserDatabase.MIGRATIONS.firstOrNull {
            it.startVersion == 6 && it.endVersion == 7
        }
        assertSame(BrowserDatabase.MIGRATION_6_7, registered)
    }

    @Test
    fun migration5to6_addsDesktopSiteDefaultZero() {
        val statements = mutableListOf<String>()
        val handler = InvocationHandler { _: Any, method: Method, args: Array<out Any>? ->
            if (method.name == "execSQL") {
                statements.add(args?.firstOrNull() as? String ?: "")
            }
            defaultFor(method.returnType)
        }
        val fake = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            handler,
        ) as SupportSQLiteDatabase
        BrowserDatabase.MIGRATION_5_6.migrate(fake)
        assertEquals(1, statements.size)
        val sql = statements.single()
        assertTrue("migration must add desktop_site, was: $sql", sql.contains("desktop_site", ignoreCase = true))
        assertTrue("migration must default to mobile (0), was: $sql", sql.contains("DEFAULT 0", ignoreCase = true))
    }

    @Test
    fun migration6to7_createsOriginPermissions() {
        val statements = mutableListOf<String>()
        val handler = InvocationHandler { _: Any, method: Method, args: Array<out Any>? ->
            if (method.name == "execSQL") {
                statements.add(args?.firstOrNull() as? String ?: "")
            }
            defaultFor(method.returnType)
        }
        val fake = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            handler,
        ) as SupportSQLiteDatabase
        BrowserDatabase.MIGRATION_6_7.migrate(fake)
        assertEquals(1, statements.size)
        val sql = statements.single()
        assertTrue("migration must create origin_permissions, was: $sql", sql.contains("origin_permissions", ignoreCase = true))
        assertTrue("migration must key workspace_id, was: $sql", sql.contains("workspace_id", ignoreCase = true))
    }

    @Test
    fun migrations_register7to8() {
        val registered = BrowserDatabase.MIGRATIONS.firstOrNull {
            it.startVersion == 7 && it.endVersion == 8
        }
        assertSame(BrowserDatabase.MIGRATION_7_8, registered)
    }

    @Test
    fun migration7to8_createsPurgeMarkers() {
        val statements = mutableListOf<String>()
        val handler = InvocationHandler { _: Any, method: Method, args: Array<out Any>? ->
            if (method.name == "execSQL") {
                statements.add(args?.firstOrNull() as? String ?: "")
            }
            defaultFor(method.returnType)
        }
        val fake = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            handler,
        ) as SupportSQLiteDatabase
        BrowserDatabase.MIGRATION_7_8.migrate(fake)
        assertEquals(1, statements.size)
        val sql = statements.single()
        assertTrue("migration must create purge markers, was: $sql", sql.contains("browsing_data_purge_markers", ignoreCase = true))
        assertTrue("migration must carry category bits, was: $sql", sql.contains("categories", ignoreCase = true))
    }

    @Test fun migration8to9AddsOnlyStructuralRevisionAuthority() {
        val registered = BrowserDatabase.MIGRATIONS.firstOrNull {
            it.startVersion == 8 && it.endVersion == 9
        }
        assertSame(BrowserDatabase.MIGRATION_8_9, registered)
        val statements = mutableListOf<String>()
        val fake = Proxy.newProxyInstance(SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java), InvocationHandler { _, method, args ->
                if (method.name == "execSQL") statements.add(args?.first() as String)
                defaultFor(method.returnType)
            }) as SupportSQLiteDatabase
        BrowserDatabase.MIGRATION_8_9.migrate(fake)
        assertEquals(listOf(
            "ALTER TABLE tabs ADD COLUMN checkpoint_revision INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE tabs ADD COLUMN checkpoint_sequence INTEGER NOT NULL DEFAULT 0"), statements)
    }

    @Test fun migration9to10CreatesGlobalHistoryAndDownloadTables() {
        assertSame(BrowserDatabase.MIGRATION_9_10, BrowserDatabase.MIGRATIONS.last())
        val statements = mutableListOf<String>()
        val fake = Proxy.newProxyInstance(SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java), InvocationHandler { _, method, args ->
                if (method.name == "execSQL") statements.add(args?.first() as String)
                defaultFor(method.returnType)
            }) as SupportSQLiteDatabase
        BrowserDatabase.MIGRATION_9_10.migrate(fake)
        assertEquals(2, statements.size)
        assertTrue(statements[0].contains("browsing_history_entries", ignoreCase = true))
        assertTrue(statements[0].contains("sanitized_url", ignoreCase = true))
        assertTrue(statements[1].contains("download_entries", ignoreCase = true))
        assertTrue(statements[1].contains("origin_host", ignoreCase = true))
    }

    private fun defaultFor(type: Class<*>): Any? = when (type) {
        Void.TYPE -> null
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        else -> null
    }
}
