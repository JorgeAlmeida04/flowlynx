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
 * Spec 6.3 migration guard: the schema is at version 7, the 5->6 and 6->7
 * migrations are registered for [BrowserDatabase.create], and their SQL adds
 * the `desktop_site` flag plus the `origin_permissions` table. No
 * MigrationTestHelper harness exists in this module (no `room-testing`
 * dep), so migration bodies run against a recording
 * [SupportSQLiteDatabase] proxy instead of a device database.
 */
class BrowserMigrationTest {

    @Test
    fun database_isVersion7() {
        // SCHEMA_VERSION feeds the @Database version above (@Database is
        // CLASS-retention, so the annotation itself is unreadable at
        // runtime); the const is the single source of truth.
        assertEquals(7, BrowserDatabase.SCHEMA_VERSION)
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
