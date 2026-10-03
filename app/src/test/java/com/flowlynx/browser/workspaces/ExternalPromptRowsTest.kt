package com.flowlynx.browser.workspaces

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Spec 3.5 prompt coverage: the external destination picker lists standard
 * workspaces only, so a private workspace can never appear as a prompt row.
 */
class ExternalPromptRowsTest {

    private fun workspace(name: String, emoji: String, id: String, isPrivate: Boolean) =
        Workspace(
            name = name,
            emoji = emoji,
            tabs = mutableListOf(),
            activeTabIndex = 0,
            id = UUID.fromString(id),
            isPrivate = isPrivate,
        )

    @Test
    fun promptRows_listStandardOnlyWithStandardBadgeAndNoBlocks() {
        val standard = workspace(
            "Work", "\uD83D\uDCBC",
            "11111111-1111-1111-1111-111111111111", false,
        )
        val private = workspace(
            "Secret", "\uD83D\uDD12",
            "22222222-2222-2222-2222-222222222222", true,
        )
        val unnamed = workspace(
            "", "",
            "33333333-3333-3333-3333-333333333333", false,
        )

        val rows = MoveDestinationSheet.externalRowsFor(listOf(standard, private, unnamed))

        assertEquals(
            listOf(
                "11111111-1111-1111-1111-111111111111",
                "33333333-3333-3333-3333-333333333333",
            ),
            rows.map { it.workspaceId },
        )
        for (row in rows) {
            assertNull(row.blockReason)
            assertTrue(row.label.contains(WorkspaceManager.STANDARD_BADGE))
            assertTrue(!row.label.contains(WorkspaceManager.PRIVATE_BADGE))
        }
    }

    @Test
    fun promptRows_privateOnlyYieldsNoRows() {
        val private = workspace(
            "Secret", "\uD83D\uDD12",
            "22222222-2222-2222-2222-222222222222", true,
        )
        assertTrue(MoveDestinationSheet.externalRowsFor(listOf(private)).isEmpty())
        assertTrue(MoveDestinationSheet.externalRowsFor(emptyList()).isEmpty())
    }
}
