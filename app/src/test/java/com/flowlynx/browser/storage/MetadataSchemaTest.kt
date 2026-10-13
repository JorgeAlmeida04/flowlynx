package com.flowlynx.browser.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Structural-metadata schema guard: only UUID ownership, order, theme,
 * timestamps, safe fallback URL, and domain label columns may exist. No
 * browsing state, titles, full URLs, or credentials.
 */
class MetadataSchemaTest {

    private val forbiddenSubstrings = listOf(
        "title",
        "cookie",
        "credential",
        "password",
        "token",
        "query",
        "fragment",
        "userinfo",
        "blob",
        "formdata",
        "fullurl",
        "sessioncookie",
    )

    @Test
    fun workspaceColumns_areStructuralOnly() {
        val fields = instanceFields(WorkspaceEntity::class.java)
        assertEquals(
            setOf("id", "name", "emoji", "theme", "sortOrder", "createdAt", "updatedAt"),
            fields,
        )
        assertNoForbiddenColumns(fields)
    }

    @Test
    fun tabColumns_areStructuralOnly() {
        val fields = instanceFields(TabEntity::class.java)
        assertEquals(
            setOf(
                "id",
                "workspaceId",
                "sortOrder",
                "safeUrl",
                "domainLabel",
                "createdAt",
                "updatedAt",
                "lastAccessedAt",
                "sharedPinned",
                "desktopSite",
                "checkpointRevision",
                "checkpointSequence",
            ),
            fields,
        )
        assertNoForbiddenColumns(fields)
    }

    @Test
    fun deletes_useCoordinatedCleanup() {
        val daoMethods = BrowserDao::class.java.methods.map { it.name }.toSet()
        assertTrue(
            "BrowserDao must expose coordinated workspace cleanup",
            daoMethods.contains("deleteWorkspaceCoordinated"),
        )
        val repositoryMethods = MetadataRepository::class.java.methods.map { it.name }.toSet()
        assertTrue(
            "MetadataRepository must expose coordinated workspace delete",
            repositoryMethods.contains("deleteWorkspace"),
        )
        assertTrue(
            "Raw row deletes must not be exposed on the repository",
            repositoryMethods.none { it == "deleteWorkspaceRow" },
        )
    }

    @Test
    fun database_tracksWorkspaceDeletionTombstone() {        // Room's @Database/@Entity annotations are CLASS retention, so the
        // entity list cannot be read at runtime. Guard the v4 marker table
        // the same way instead: structural-only columns plus DAO wiring.
        val fields = instanceFields(WorkspaceDeletionMarker::class.java)
        assertEquals(setOf("id", "createdAt", "attempts"), fields)
        assertNoForbiddenColumns(fields)
        val daoMethods = BrowserDao::class.java.methods.map { it.name }.toSet()
        assertTrue(
            "BrowserDao must expose workspace tombstone writes",
            daoMethods.contains("upsertWorkspaceMarker"),
        )
        assertTrue(
            "BrowserDao must expose workspace tombstone replay",
            daoMethods.contains("listWorkspaceMarkers"),
        )
    }

    @Test
    fun database_tracksBrowsingDataPurgeMarker() {
        // Spec 6.4 purge marker: scope key plus category bits only (no
        // URLs/titles/browsing data); purge preserves workspace rows.
        val fields = instanceFields(BrowsingDataPurgeMarker::class.java)
        assertEquals(setOf("id", "categories", "createdAt", "attempts"), fields)
        assertNoForbiddenColumns(fields)
        val daoMethods = BrowserDao::class.java.methods.map { it.name }.toSet()
        assertTrue(
            "BrowserDao must expose purge marker writes",
            daoMethods.contains("upsertPurgeMarker"),
        )
        assertTrue(
            "BrowserDao must expose purge marker replay",
            daoMethods.contains("listPurgeMarkers"),
        )
        assertTrue(
            "BrowserDao must clear history URLs without deleting rows",
            daoMethods.contains("clearHistoryUrlsForWorkspace") &&
                daoMethods.contains("clearHistoryUrlsForAll"),
        )
    }

    private fun instanceFields(type: Class<*>): Set<String> =
        type.declaredFields
            .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) || it.name == "Companion" }
            .map { it.name }
            .toSet()

    private fun assertNoForbiddenColumns(fields: Set<String>) {
        for (field in fields) {
            val lower = field.lowercase()
            for (forbidden in forbiddenSubstrings) {
                assertTrue(
                    "Column '$field' looks sensitive (contains '$forbidden')",
                    !lower.contains(forbidden),
                )
            }
        }
    }
}
