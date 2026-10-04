package com.flowlynx.browser.tabs

import org.junit.Assert.assertEquals
import org.junit.Test

class TabsSwitcherShellTest {

    @Test
    fun neutralLabel_prefersTitleThenDomain() {
        assertEquals("Example", TabsSheet.neutralLabel("Example", "example.com"))
        assertEquals("example.com", TabsSheet.neutralLabel("", "example.com"))
        assertEquals("New Tab", TabsSheet.neutralLabel("", ""))
    }

    @Test
    fun wideLayout_breakpointIs600dp() {
        assertEquals(false, TabsSheet.isWideLayout(599))
        assertEquals(true, TabsSheet.isWideLayout(600))
        assertEquals(true, TabsSheet.isWideLayout(800))
    }

    @Test
    fun crossfade_within100msAndZeroForReducedMotion() {
        assertEquals(0L, TabsSheet.crossfadeDurationMs(true))
        val full = TabsSheet.crossfadeDurationMs(false)
        assertEquals(true, full in 1..100)
    }
}
