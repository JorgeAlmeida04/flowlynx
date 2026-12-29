package com.flowlynx.browser.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ActiveMediaChipPolicyTest {

    private fun playingSnapshot(
        tabId: UUID = UUID.randomUUID(),
        workspaceId: UUID = UUID.randomUUID(),
        isPrivate: Boolean = false,
        title: String? = "Lofi Beats Live Stream",
        state: MediaPlaybackPolicy.PlaybackState = MediaPlaybackPolicy.PlaybackState.PLAYING,
    ) = MediaPlaybackPolicy.MediaSnapshot(
        tabId = tabId,
        workspaceId = workspaceId,
        generation = 1L,
        isPrivate = isPrivate,
        state = state,
        rawTitle = title,
        fallbackPageTitle = "YouTube",
    )

    @Test
    fun hidesChipWhenMediaTabIsCurrentlyVisibleOrPausedOrSuppressed() {
        val tabId = UUID.randomUUID()
        val snap = playingSnapshot(tabId = tabId)

        assertNull(
            ActiveMediaChipPolicy.resolveChip(
                snapshot = snap,
                visibleTabIds = setOf(tabId),
                activeWorkspaceId = snap.workspaceId,
                mediaWorkspaceName = "Main",
                isSuppressed = false,
            ),
        )
        assertNull(
            ActiveMediaChipPolicy.resolveChip(
                snapshot = snap.copy(state = MediaPlaybackPolicy.PlaybackState.PAUSED),
                visibleTabIds = emptySet(),
                activeWorkspaceId = snap.workspaceId,
                mediaWorkspaceName = "Main",
                isSuppressed = false,
            ),
        )
        assertNull(
            ActiveMediaChipPolicy.resolveChip(
                snapshot = snap,
                visibleTabIds = emptySet(),
                activeWorkspaceId = snap.workspaceId,
                mediaWorkspaceName = "Main",
                isSuppressed = true,
            ),
        )
    }

    @Test
    fun showsWorkspaceTagOnlyForCrossWorkspaceStandardMedia() {
        val ws1 = UUID.randomUUID()
        val ws2 = UUID.randomUUID()
        val snap = playingSnapshot(workspaceId = ws1, title = "Synthwave Mix")

        val sameWs = ActiveMediaChipPolicy.resolveChip(
            snapshot = snap,
            visibleTabIds = setOf(UUID.randomUUID()),
            activeWorkspaceId = ws1,
            mediaWorkspaceName = "Work",
            isSuppressed = false,
        )
        assertNotNull(sameWs)
        assertEquals("Synthwave Mix", sameWs!!.label)
        assertNull(sameWs.workspaceLabel)
        assertFalse(sameWs.isPrivate)

        val otherWs = ActiveMediaChipPolicy.resolveChip(
            snapshot = snap,
            visibleTabIds = setOf(UUID.randomUUID()),
            activeWorkspaceId = ws2,
            mediaWorkspaceName = "Music",
            isSuppressed = false,
        )
        assertNotNull(otherWs)
        assertEquals("Music", otherWs!!.workspaceLabel)
    }

    @Test
    fun redactsPrivateMediaTitleAndWorkspaceLabelStrictly() {
        val privateWs = UUID.randomUUID()
        val standardWs = UUID.randomUUID()
        val snap = playingSnapshot(
            workspaceId = privateWs,
            isPrivate = true,
            title = "Sensitive Private Video",
        )

        val chip = ActiveMediaChipPolicy.resolveChip(
            snapshot = snap,
            visibleTabIds = setOf(UUID.randomUUID()),
            activeWorkspaceId = standardWs,
            mediaWorkspaceName = "Private Space",
            isSuppressed = false,
        )
        assertNotNull(chip)
        assertEquals(ActiveMediaChipPolicy.PRIVATE_CHIP_LABEL, chip!!.label)
        assertNull(chip.workspaceLabel)
        assertTrue(chip.isPrivate)
    }

    @Test
    fun respectsUserToggleDismissalAndSafeEdgeSnapping() {
        val tabA = UUID.randomUUID()
        val tabB = UUID.randomUUID()
        val ws = UUID.randomUUID()
        val snapA = playingSnapshot(tabId = tabA, workspaceId = ws, title = "Podcast")
        val snapB = playingSnapshot(tabId = tabB, workspaceId = ws, title = "Music")

        // Preference disabled hides chip completely.
        assertNull(
            ActiveMediaChipPolicy.resolveChip(
                snapshot = snapA,
                visibleTabIds = emptySet(),
                activeWorkspaceId = ws,
                mediaWorkspaceName = "Main",
                isSuppressed = false,
                enabled = false,
            ),
        )
        // Dismissed for tabA hides chip for tabA, but reappears automatically for tabB.
        assertNull(
            ActiveMediaChipPolicy.resolveChip(
                snapshot = snapA,
                visibleTabIds = emptySet(),
                activeWorkspaceId = ws,
                mediaWorkspaceName = "Main",
                isSuppressed = false,
                enabled = true,
                dismissedForTabId = tabA,
            ),
        )
        assertNotNull(
            ActiveMediaChipPolicy.resolveChip(
                snapshot = snapB,
                visibleTabIds = emptySet(),
                activeWorkspaceId = ws,
                mediaWorkspaceName = "Main",
                isSuppressed = false,
                enabled = true,
                dismissedForTabId = tabA,
            ),
        )
        // Magnetic edge snap & vertical clamping.
        assertFalse(ActiveMediaChipPolicy.snapToRightEdge(120f, 400f))
        assertTrue(ActiveMediaChipPolicy.snapToRightEdge(260f, 400f))
        assertEquals(10f, ActiveMediaChipPolicy.clampVerticalOffsetPx(-30f, 44f, 800f, 10f, 88f), 0.001f)
        assertEquals(668f, ActiveMediaChipPolicy.clampVerticalOffsetPx(900f, 44f, 800f, 10f, 88f), 0.001f)
    }
}
