package com.flowlynx.browser.permissions

import org.junit.Assert.*
import org.junit.Test

class PermissionRequestStateTest {
    @Test fun handoffDismissalWaitsForAndroid() {
        val request = PermissionRequestState()
        assertTrue(request.beginNativeConsent())
        assertTrue(request.shouldCancelOnNativeDismiss())
        assertTrue(request.beginOsHandoff())
        assertFalse(request.shouldCancelOnNativeDismiss())
        assertFalse(request.isTerminal)
        assertTrue(request.claimTerminal())
        assertFalse(request.shouldCancelOnNativeDismiss())
    }

    @Test fun terminalIsClaimedBeforeEffectsAndReentrantResponses() {
        val request = PermissionRequestState()
        var decisions = 0
        var engineResponses = 0
        fun respond() {
            if (!request.claimTerminal()) return
            assertEquals(PermissionRequestState.Stage.TERMINAL, request.stage)
            decisions++
            // An engine callback can synchronously re-enter the response path.
            if (request.claimTerminal()) engineResponses += 100
            engineResponses++
        }
        respond()
        respond()
        assertEquals(1, decisions)
        assertEquals(1, engineResponses)
    }

    @Test fun cancelledLookupCannotBeRevivedByLateRead() {
        val request = PermissionRequestState()
        assertTrue(request.claimTerminal())
        assertFalse(request.beginNativeConsent())
        assertFalse(request.beginOsHandoff())
        assertFalse(request.claimTerminal())
    }

    @Test fun cancelledAndroidResultCannotReviveOrChangeDecision() {
        val request = PermissionRequestState()
        assertTrue(request.beginNativeConsent())
        assertTrue(request.beginOsHandoff())
        assertTrue(request.claimTerminal())
        assertFalse(request.claimTerminal())
        assertFalse(request.beginNativeConsent())
        assertFalse(request.beginOsHandoff())
    }

    @Test fun handoffRequiresConsentStageAndCannotBeLaunchedTwice() {
        val request = PermissionRequestState()
        assertFalse(request.beginOsHandoff())
        assertTrue(request.beginNativeConsent())
        assertFalse(request.beginNativeConsent())
        assertTrue(request.beginOsHandoff())
        assertFalse(request.beginOsHandoff())
    }
}
