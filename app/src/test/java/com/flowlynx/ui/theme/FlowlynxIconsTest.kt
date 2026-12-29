package com.flowlynx.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowlynxIconsTest {
    @Test
    fun allVendoredIconsResolveWithValidVectors() {
        val allIcons = listOf(
            FlowlynxIcons.ArrowBack,
            FlowlynxIcons.ArrowForward,
            FlowlynxIcons.ArrowUpward,
            FlowlynxIcons.Add,
            FlowlynxIcons.BubbleChart,
            FlowlynxIcons.Check,
            FlowlynxIcons.Checklist,
            FlowlynxIcons.ChevronRight,
            FlowlynxIcons.Close,
            FlowlynxIcons.ContentCopy,
            FlowlynxIcons.CreateNewFolder,
            FlowlynxIcons.DarkMode,
            FlowlynxIcons.Delete,
            FlowlynxIcons.DeleteSweep,
            FlowlynxIcons.DesktopWindows,
            FlowlynxIcons.Download,
            FlowlynxIcons.DragIndicator,
            FlowlynxIcons.DriveFileMove,
            FlowlynxIcons.Duplicate,
            FlowlynxIcons.ExpandLess,
            FlowlynxIcons.ExpandMore,
            FlowlynxIcons.Explore,
            FlowlynxIcons.Extension,
            FlowlynxIcons.FolderOpen,
            FlowlynxIcons.History,
            FlowlynxIcons.Language,
            FlowlynxIcons.LightMode,
            FlowlynxIcons.Lock,
            FlowlynxIcons.MoreVert,
            FlowlynxIcons.OpenInNew,
            FlowlynxIcons.Palette,
            FlowlynxIcons.PushPin,
            FlowlynxIcons.Refresh,
            FlowlynxIcons.Search,
            FlowlynxIcons.Settings,
            FlowlynxIcons.ShieldLock,
            FlowlynxIcons.Star,
            FlowlynxIcons.Storefront,
            FlowlynxIcons.SwapHoriz,
            FlowlynxIcons.Tune,
        )
        for (icon in allIcons) {
            assertEquals(24f, icon.viewportWidth)
            assertEquals(24f, icon.viewportHeight)
            assertTrue("Icon ${icon.name} should have vector children", icon.root.size > 0)
        }
        assertEquals(
            com.flowlynx.browser.workspaces.WorkspaceIconPolicy.VECTOR_CATALOG.size,
            FlowlynxIcons.workspaceIconCatalog.size,
        )
        assertTrue(FlowlynxIcons.workspaceIconCatalog.size >= 22)
        for (option in FlowlynxIcons.workspaceIconCatalog) {
            assertTrue(option.icon.root.size > 0)
            assertEquals(option.icon, FlowlynxIcons.workspaceIcon(option.key, isPrivate = false))
        }
        assertEquals(FlowlynxIcons.ShieldLock, FlowlynxIcons.workspaceIcon("♥", isPrivate = true))
        assertTrue(FlowlynxIcons.workspaceIcon("", isPrivate = false).root.size > 0)
        assertTrue(FlowlynxIcons.workspaceIcon("explore", isPrivate = false).root.size > 0)
        assertTrue(FlowlynxIcons.workspaceIcon("folder", isPrivate = false).root.size > 0)
    }
}
