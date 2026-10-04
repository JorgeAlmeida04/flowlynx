package com.example.flowlynx

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.flowlynx.browser.extensions.ExtensionConsent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Executing coverage for the engine consent payload: allow maps to
 * (granted, private-denied, data-denied) and deny maps to all-denied, so
 * private browsing and data collection stay denied by default either way.
 */
@RunWith(AndroidJUnit4::class)
class ExtensionConsentTest {

    @Test
    fun allow_grantsInstallWithoutPrivateOrDataCollection() {
        val response = ExtensionConsent.responseFor(true)
        assertEquals(true, response.isPermissionsGranted)
        assertEquals(false, response.isPrivateModeGranted)
        assertEquals(false, response.isTechnicalAndInteractionDataGranted)
    }

    @Test
    fun deny_deniesEverything() {
        val response = ExtensionConsent.responseFor(false)
        assertEquals(false, response.isPermissionsGranted)
        assertEquals(false, response.isPrivateModeGranted)
        assertEquals(false, response.isTechnicalAndInteractionDataGranted)
    }
}
