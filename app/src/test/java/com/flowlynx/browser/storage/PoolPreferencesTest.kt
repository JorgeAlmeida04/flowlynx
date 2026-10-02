package com.flowlynx.browser.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class PoolPreferencesTest {

    @Test
    fun clampPoolOverride_inputRange() {
        assertEquals(0, AppPreferences.clampPoolOverride(-5))
        assertEquals(0, AppPreferences.clampPoolOverride(0))
        assertEquals(3, AppPreferences.clampPoolOverride(3))
        assertEquals(10, AppPreferences.clampPoolOverride(10))
        assertEquals(10, AppPreferences.clampPoolOverride(99))
    }

    @Test
    fun writePathClamp_boundaries() {
        // setMaxActiveSessions funnels through clampPoolOverride, so the
        // write path never stores Automatic-below or above-range values.
        assertEquals(0, AppPreferences.clampPoolOverride(Int.MIN_VALUE))
        assertEquals(0, AppPreferences.clampPoolOverride(-1))
        assertEquals(1, AppPreferences.clampPoolOverride(1))
        assertEquals(10, AppPreferences.clampPoolOverride(11))
        assertEquals(10, AppPreferences.clampPoolOverride(Int.MAX_VALUE))
    }

    @Test
    fun resolvePoolOverrideForTier_downwardOnly() {
        assertEquals(0, AppPreferences.resolvePoolOverrideForTier(0, 10))
        assertEquals(3, AppPreferences.resolvePoolOverrideForTier(3, 10))
        assertEquals(5, AppPreferences.resolvePoolOverrideForTier(9, 5))
        assertEquals(10, AppPreferences.resolvePoolOverrideForTier(99, 10))
        assertEquals(3, AppPreferences.resolvePoolOverrideForTier(10, 3))
    }
}
