package com.flowlynx.browser.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spec 6.3 matrix pins: routing, stale fence, private RAM-only, labels. */
class SitePermissionsTest {

    @Test
    fun firstRequestWithNoOverridesPrompts() {
        val route = SitePermissions.routeFor(
            emptyMap(),
            setOf(SitePermissions.Capability.CAMERA),
        )
        assertEquals(SitePermissions.Route.PROMPT, route)
    }

    @Test
    fun storedBlockDeniesWholeRequest() {
        val route = SitePermissions.routeFor(
            mapOf(SitePermissions.Capability.CAMERA to SitePermissions.Decision.BLOCK),
            setOf(SitePermissions.Capability.CAMERA, SitePermissions.Capability.MICROPHONE),
        )
        assertEquals(SitePermissions.Route.AUTO_DENY, route)
    }

    @Test
    fun storedAllowOnAllRequestedSkipsPrompt() {
        val route = SitePermissions.routeFor(
            mapOf(
                SitePermissions.Capability.CAMERA to SitePermissions.Decision.ALLOW,
                SitePermissions.Capability.MICROPHONE to SitePermissions.Decision.ALLOW,
            ),
            setOf(SitePermissions.Capability.CAMERA, SitePermissions.Capability.MICROPHONE),
        )
        assertEquals(SitePermissions.Route.AUTO_ALLOW, route)
    }

    @Test
    fun partialAllowPrompts() {
        val route = SitePermissions.routeFor(
            mapOf(SitePermissions.Capability.CAMERA to SitePermissions.Decision.ALLOW),
            setOf(SitePermissions.Capability.CAMERA, SitePermissions.Capability.MICROPHONE),
        )
        assertEquals(SitePermissions.Route.PROMPT, route)
    }

    @Test
    fun emptyRequestDenies() {
        assertEquals(SitePermissions.Route.AUTO_DENY, SitePermissions.routeFor(emptyMap(), emptySet()))
    }

    @Test
    fun staleGenerationDeniesSafely() {
        assertTrue(
            SitePermissions.shouldDenyStale(
                tabGeneration = 2L,
                callbackGeneration = 1L,
                pendingDelete = false,
                pendingDismiss = false,
                workspaceFenced = false,
                ownerMismatch = false,
            ),
        )
    }

    @Test
    fun fencedOrRetiredDeniesSafely() {
        assertTrue(
            SitePermissions.shouldDenyStale(1L, 1L, true, false, false, false),
        )
        assertTrue(
            SitePermissions.shouldDenyStale(1L, 1L, false, true, false, false),
        )
        assertTrue(
            SitePermissions.shouldDenyStale(1L, 1L, false, false, true, false),
        )
        assertTrue(
            SitePermissions.shouldDenyStale(1L, 1L, false, false, false, true),
        )
    }

    @Test
    fun liveCallbackDoesNotDeny() {
        assertFalse(
            SitePermissions.shouldDenyStale(1L, 1L, false, false, false, false),
        )
    }

    @Test
    fun privateDecisionsNeverPersist() {
        assertFalse(SitePermissions.shouldPersistDecision(true))
        assertTrue(SitePermissions.shouldPersistDecision(false))
    }

    @Test
    fun unknownKeysReadAsAsk() {
        assertNull(SitePermissions.capabilityForKey("microphone-v2"))
        assertNull(SitePermissions.decisionForValue("maybe"))
    }

    @Test
    fun revocationStopsMediaAndLocationOnly() {
        assertTrue(SitePermissions.stopsActiveAccess(SitePermissions.Capability.CAMERA))
        assertTrue(SitePermissions.stopsActiveAccess(SitePermissions.Capability.MICROPHONE))
        assertTrue(SitePermissions.stopsActiveAccess(SitePermissions.Capability.GEOLOCATION))
        assertFalse(SitePermissions.stopsActiveAccess(SitePermissions.Capability.NOTIFICATION))
    }

    @Test
    fun capabilityLabelsNameOriginCapability() {
        assertEquals("camera and microphone", SitePermissions.capabilityLabel(setOf(SitePermissions.Capability.CAMERA, SitePermissions.Capability.MICROPHONE)))
        assertEquals("location", SitePermissions.capabilityLabel(setOf(SitePermissions.Capability.GEOLOCATION)))
    }

    @Test
    fun osPermissionsForPinsRequiredRuntimeGrantPerCapability() {
        assertEquals(
            listOf("android.permission.CAMERA"),
            SitePermissions.osPermissionsFor(setOf(SitePermissions.Capability.CAMERA)),
        )
        assertEquals(
            listOf("android.permission.RECORD_AUDIO"),
            SitePermissions.osPermissionsFor(setOf(SitePermissions.Capability.MICROPHONE)),
        )
        assertEquals(
            listOf("android.permission.ACCESS_FINE_LOCATION"),
            SitePermissions.osPermissionsFor(setOf(SitePermissions.Capability.GEOLOCATION)),
        )
        assertEquals(
            listOf("android.permission.POST_NOTIFICATIONS"),
            SitePermissions.osPermissionsFor(setOf(SitePermissions.Capability.NOTIFICATION)),
        )
    }

    @Test
    fun autoplayPolicyAllowsMutedPreviewsAndBlocksAudibleByDefault() {
        assertTrue(SitePermissions.defaultAutoplayAllowed(SitePermissions.AutoplayKind.INAUDIBLE))
        assertFalse(SitePermissions.defaultAutoplayAllowed(SitePermissions.AutoplayKind.AUDIBLE))
    }
}
