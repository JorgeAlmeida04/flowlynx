package com.flowlynx.browser.tabs

import com.flowlynx.browser.storage.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Spec 6.2 Desktop Site mode decisions (pure-JVM): the global default is
 * mobile (false), an explicit per-tab override beats the default, a
 * suspended rebuild uses the tab mode when recorded and the default
 * otherwise, and private mode stays RAM-only (never durable).
 */
class DesktopSiteTest {

    private val coordinator = TabSessionCoordinator()

    @Test
    fun globalDefault_isMobile() {
        assertEquals(false, AppPreferences.DEFAULT_DESKTOP_SITE)
        assertEquals(false, AppPreferences.resolveDesktopSiteDefault(null))
    }

    @Test
    fun override_precedesGlobalDefault() {
        // Explicit per-tab override wins in both directions.
        assertEquals(true, coordinator.resolveDesktopMode(true, false))
        assertEquals(false, coordinator.resolveDesktopMode(false, true))
        // Agreement is identity.
        assertEquals(true, coordinator.resolveDesktopMode(true, true))
        assertEquals(false, coordinator.resolveDesktopMode(false, false))
    }

    @Test
    fun rebuild_usesTabModeElseDefault() {
        // Suspended rebuild: the recorded tab mode governs...
        assertEquals(true, coordinator.resolveDesktopMode(true, false))
        assertEquals(false, coordinator.resolveDesktopMode(false, true))
        // ...with no recorded override (legacy rows) the global default
        // applies, and no cross-workspace value is consulted here.
        assertEquals(true, coordinator.resolveDesktopMode(null, true))
        assertEquals(false, coordinator.resolveDesktopMode(null, false))
    }

    @Test
    fun privateMode_isRamOnly() {
        // Standard per-tab overrides persist; private mode never does, and
        // private snapshot writes are rejected before serialization.
        assertEquals(true, coordinator.shouldPersistDesktopSite(false))
        assertEquals(false, coordinator.shouldPersistDesktopSite(true))
        assertEquals(true, coordinator.shouldRejectPrivateWrite(true))
        assertEquals(false, coordinator.shouldRejectPrivateWrite(false))
    }
}
