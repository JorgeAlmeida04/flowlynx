package com.flowlynx.browser.menu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextMenuPolicyTest {

    @Test
    fun `web link context menu builds safe actions and strips query from header`() {
        val model = ContextMenuPolicy.buildWebMenu(
            ContextMenuPolicy.WebContextTarget(
                linkUrl = "https://docs.example.com/guide?token=secret123&page=2",
                mediaUrl = null,
                mediaKind = ContextMenuPolicy.MediaKind.NONE,
                title = "Read the Guide",
                isPrivateWorkspace = false,
            ),
        )
        assertNotNull(model)
        model!!
        assertEquals("Read the Guide", model.headerTitle)
        assertEquals("docs.example.com", model.headerDomain)
        assertFalse(model.headerDomain.contains("secret123"))
        assertEquals(
            listOf(
                ContextMenuPolicy.WebContextActionId.OPEN_LINK_NEW_TAB,
                ContextMenuPolicy.WebContextActionId.OPEN_LINK_BACKGROUND_TAB,
                ContextMenuPolicy.WebContextActionId.OPEN_LINK_PRIVATE_TAB,
                ContextMenuPolicy.WebContextActionId.COPY_LINK,
                ContextMenuPolicy.WebContextActionId.SHARE_LINK,
            ),
            model.actions.map { it.id },
        )
    }

    @Test
    fun `web context menu rejects unsafe schemes and returns null`() {
        assertNull(
            ContextMenuPolicy.buildWebMenu(
                ContextMenuPolicy.WebContextTarget(
                    linkUrl = "javascript:alert(1)",
                    mediaUrl = "data:image/png;base64,AAAA",
                    mediaKind = ContextMenuPolicy.MediaKind.IMAGE,
                ),
            ),
        )
        assertNull(
            ContextMenuPolicy.buildWebMenu(
                ContextMenuPolicy.WebContextTarget(
                    linkUrl = "file:///etc/passwd",
                    mediaUrl = null,
                ),
            ),
        )
    }

    @Test
    fun `web link wrapping image combines link and media actions and respects private isolation`() {
        val standard = ContextMenuPolicy.buildWebMenu(
            ContextMenuPolicy.WebContextTarget(
                linkUrl = "https://example.com/post",
                mediaUrl = "https://cdn.example.com/photo.jpg",
                mediaKind = ContextMenuPolicy.MediaKind.IMAGE,
                isPrivateWorkspace = false,
            ),
        )!!
        val stdIds = standard.actions.map { it.id }
        assertTrue(ContextMenuPolicy.WebContextActionId.OPEN_LINK_NEW_TAB in stdIds)
        assertTrue(ContextMenuPolicy.WebContextActionId.OPEN_MEDIA_NEW_TAB in stdIds)
        assertTrue(ContextMenuPolicy.WebContextActionId.SAVE_MEDIA in stdIds)
        assertTrue(ContextMenuPolicy.WebContextActionId.SHARE_LINK in stdIds)

        val priv = ContextMenuPolicy.buildWebMenu(
            ContextMenuPolicy.WebContextTarget(
                linkUrl = "https://example.com/post",
                mediaUrl = "https://cdn.example.com/photo.jpg",
                mediaKind = ContextMenuPolicy.MediaKind.IMAGE,
                isPrivateWorkspace = true,
            ),
        )!!
        val privIds = priv.actions.map { it.id }
        assertTrue(ContextMenuPolicy.WebContextActionId.OPEN_LINK_NEW_TAB in privIds)
        assertTrue(ContextMenuPolicy.WebContextActionId.OPEN_MEDIA_NEW_TAB in privIds)
        assertFalse(ContextMenuPolicy.WebContextActionId.OPEN_LINK_PRIVATE_TAB in privIds)
        assertFalse(ContextMenuPolicy.WebContextActionId.SHARE_LINK in privIds)
        assertFalse(ContextMenuPolicy.WebContextActionId.SAVE_MEDIA in privIds)
    }

    @Test
    fun `tab context menu adapts to active state, pinned state, and private workspace`() {
        val standardInactive = ContextMenuPolicy.buildTabMenu(
            ContextMenuPolicy.TabContextTarget(
                tabId = "tab-1",
                fullIndex = 1,
                title = "Example Domain",
                domain = "example.com",
                isSelected = false,
                isPinned = false,
                isPrivateWorkspace = false,
                hasSafeUrl = true,
                canReload = true,
            ),
        )
        assertEquals(
            listOf(
                ContextMenuPolicy.TabContextActionId.SWITCH_TO_TAB,
                ContextMenuPolicy.TabContextActionId.RELOAD_TAB,
                ContextMenuPolicy.TabContextActionId.TOGGLE_PIN,
                ContextMenuPolicy.TabContextActionId.DUPLICATE_TAB,
                ContextMenuPolicy.TabContextActionId.COPY_TAB_URL,
                ContextMenuPolicy.TabContextActionId.MOVE_TO_WORKSPACE,
                ContextMenuPolicy.TabContextActionId.CLOSE_TAB,
            ),
            standardInactive.actions.map { it.id },
        )
        assertEquals(
            "Pin tab",
            standardInactive.actions.first { it.id == ContextMenuPolicy.TabContextActionId.TOGGLE_PIN }.label,
        )

        val privateActive = ContextMenuPolicy.buildTabMenu(
            ContextMenuPolicy.TabContextTarget(
                tabId = "tab-2",
                fullIndex = 0,
                title = "Private Page",
                domain = "private.example",
                isSelected = true,
                isPinned = false,
                isPrivateWorkspace = true,
                hasSafeUrl = true,
                canReload = true,
            ),
        )
        val privIds = privateActive.actions.map { it.id }
        assertFalse(ContextMenuPolicy.TabContextActionId.SWITCH_TO_TAB in privIds)
        assertFalse(ContextMenuPolicy.TabContextActionId.TOGGLE_PIN in privIds)
        assertFalse(ContextMenuPolicy.TabContextActionId.MOVE_TO_WORKSPACE in privIds)
        assertTrue(ContextMenuPolicy.TabContextActionId.DUPLICATE_TAB in privIds)
        assertTrue(ContextMenuPolicy.TabContextActionId.CLOSE_TAB in privIds)
    }

    @Test
    fun `desktop popover position clamps inside viewport margins`() {
        val (x, y) = ContextMenuPolicy.clampPopoverPosition(
            anchorXPx = 1200f,
            anchorYPx = 780f,
            menuWidthPx = 280f,
            menuHeightPx = 300f,
            viewportWidthPx = 1280f,
            viewportHeightPx = 800f,
            marginPx = 16f,
        )
        assertEquals(984f, x, 0.01f)
        assertEquals(484f, y, 0.01f)

        val (nx, ny) = ContextMenuPolicy.clampPopoverPosition(
            anchorXPx = Float.NaN,
            anchorYPx = -40f,
            menuWidthPx = 280f,
            menuHeightPx = 300f,
            viewportWidthPx = 1280f,
            viewportHeightPx = 800f,
            marginPx = 16f,
        )
        assertEquals(16f, nx, 0.01f)
        assertEquals(16f, ny, 0.01f)
    }
}
