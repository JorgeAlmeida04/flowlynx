package com.flowlynx.browser.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencesResolveTest {

    @Test
    fun defaults_matchSpec() {
        assertEquals("COMPACT_LIST", AppPreferences.DEFAULT_TAB_SWITCHER_MODE)
        assertEquals("ACTIVE_WORKSPACE", AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING)
        assertTrue(AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE.contains("duckduckgo.com"))
        assertEquals(false, AppPreferences.DEFAULT_DESKTOP_SITE)
        assertEquals(0, AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS)
    }

    @Test
    fun keyNames_areStable() {
        assertEquals("active_workspace_id", AppPreferences.ACTIVE_WORKSPACE_ID.name)
        assertEquals("default_inbox_workspace_id", AppPreferences.DEFAULT_INBOX_WORKSPACE_ID.name)
        assertEquals("tab_switcher_mode", AppPreferences.TAB_SWITCHER_MODE.name)
        assertEquals("external_intent_routing", AppPreferences.EXTERNAL_INTENT_ROUTING.name)
        assertEquals("default_search_engine_url", AppPreferences.DEFAULT_SEARCH_ENGINE_URL.name)
        assertEquals("desktop_site_default", AppPreferences.DESKTOP_SITE_DEFAULT.name)
        assertEquals("max_active_sessions", AppPreferences.MAX_ACTIVE_SESSIONS.name)
        assertEquals("active_tab_abc", AppPreferences.activeTabKey("abc").name)
    }

    @Test
    fun validPointer_isKept() {
        val ordered = listOf("ws-1", "ws-2")
        assertEquals("ws-2", AppPreferences.resolvePointer(ordered, "ws-2"))
    }

    @Test
    fun stalePointer_fallsBackToFirstByOrder() {
        val ordered = listOf("ws-1", "ws-2")
        assertEquals("ws-1", AppPreferences.resolvePointer(ordered, "deleted-workspace"))
        assertEquals("ws-1", AppPreferences.resolvePointer(ordered, null))
        assertEquals("ws-1", AppPreferences.resolvePointer(ordered, ""))
    }

    @Test
    fun emptyWorkspace_yieldsNullPointer() {
        assertNull(AppPreferences.resolvePointer(emptyList(), "ws-1"))
        assertNull(AppPreferences.resolvePointer(emptyList(), null))
    }
}
