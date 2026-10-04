package com.flowlynx.browser.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionPopupGuardTest {

    @Test
    fun slot_acquiresExactlyOnce() {
        val slot = ExtensionPopupGuard.PopupSlot()
        assertFalse(slot.isOpen())
        assertNull(slot.current())
        assertTrue(slot.tryAcquire("ext-a"))
        assertTrue(slot.isOpen())
        assertEquals("ext-a", slot.current())
        // Second simultaneous popup is never admitted.
        assertFalse(slot.tryAcquire("ext-b"))
        assertEquals("ext-a", slot.current())
        assertFalse(slot.tryAcquire(""))
        assertFalse(slot.tryAcquire("   "))
    }

    @Test
    fun slot_replaceReleasesPrior() {
        val slot = ExtensionPopupGuard.PopupSlot()
        assertEquals(
            ExtensionPopupGuard.AcquireResult.Opened,
            slot.acquireOrReplace("ext-a"),
        )
        assertEquals("ext-a", slot.current())
        // Same extension re-requested: idempotent, no state change.
        assertEquals(
            ExtensionPopupGuard.AcquireResult.AlreadyOpen,
            slot.acquireOrReplace("ext-a"),
        )
        assertEquals("ext-a", slot.current())
        // Another extension replaces: caller closes the prior first.
        val replaced = slot.acquireOrReplace("ext-b")
        assertTrue(replaced is ExtensionPopupGuard.AcquireResult.Replaced)
        assertEquals("ext-a", (replaced as ExtensionPopupGuard.AcquireResult.Replaced).priorId)
        assertEquals("ext-b", slot.current())
        // Blank ids never acquire.
        assertEquals(
            ExtensionPopupGuard.AcquireResult.Rejected,
            slot.acquireOrReplace("  "),
        )
        assertEquals("ext-b", slot.current())
    }

    @Test
    fun slot_releaseIsIdempotent() {
        val slot = ExtensionPopupGuard.PopupSlot()
        // Releasing an empty slot is a no-op.
        assertFalse(slot.release("ext-a"))
        assertFalse(slot.release(null))
        assertFalse(slot.releaseAny())
        assertTrue(slot.tryAcquire("ext-a"))
        // Wrong id never releases another owner's popup.
        assertFalse(slot.release("ext-b"))
        assertEquals("ext-a", slot.current())
        assertFalse(slot.release(null))
        assertFalse(slot.release("  "))
        // Double-teardown is a no-op: only the first release wins.
        assertTrue(slot.release("ext-a"))
        assertFalse(slot.release("ext-a"))
        assertFalse(slot.releaseAny())
        assertFalse(slot.isOpen())
    }

    @Test
    fun slot_releaseAnyClosesOnce() {
        val slot = ExtensionPopupGuard.PopupSlot()
        assertTrue(slot.tryAcquire("ext-a"))
        assertTrue(slot.releaseAny())
        assertFalse(slot.releaseAny())
    }

    @Test
    fun privateContext_derivesFromWorkspaceOrTab() {
        assertFalse(ExtensionPopupGuard.isPrivateContext(false, false))
        assertTrue(ExtensionPopupGuard.isPrivateContext(true, false))
        assertTrue(ExtensionPopupGuard.isPrivateContext(false, true))
        assertTrue(ExtensionPopupGuard.isPrivateContext(true, true))
    }

    @Test
    fun privateGate_deniesStandardPopupInPrivateContext() {
        // Standard contexts always render.
        assertTrue(ExtensionPopupGuard.canRenderPopup(false, false))
        assertTrue(ExtensionPopupGuard.canRenderPopup(false, true))
        // Private contexts render only with explicit authorization.
        assertFalse(ExtensionPopupGuard.canRenderPopup(true, false))
        assertTrue(ExtensionPopupGuard.canRenderPopup(true, true))
    }

    @Test
    fun outcomeCodes_areSanitized() {
        assertEquals(
            ExtensionPopupGuard.OUTCOME_POPUP_OPENED,
            ExtensionPopupGuard.outcomeForAcquire(
                ExtensionPopupGuard.AcquireResult.Opened,
            ),
        )
        assertEquals(
            ExtensionPopupGuard.OUTCOME_POPUP_REPLACED,
            ExtensionPopupGuard.outcomeForAcquire(
                ExtensionPopupGuard.AcquireResult.Replaced("ext-a"),
            ),
        )
        assertNull(
            ExtensionPopupGuard.outcomeForAcquire(
                ExtensionPopupGuard.AcquireResult.AlreadyOpen,
            ),
        )
        assertEquals(
            ExtensionPopupGuard.OUTCOME_POPUP_FAILED,
            ExtensionPopupGuard.outcomeForAcquire(
                ExtensionPopupGuard.AcquireResult.Rejected,
            ),
        )
        assertEquals("popup_opened", ExtensionPopupGuard.OUTCOME_POPUP_OPENED)
        assertEquals("popup_replaced", ExtensionPopupGuard.OUTCOME_POPUP_REPLACED)
        assertEquals("popup_closed", ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
        assertEquals("popup_denied_private", ExtensionPopupGuard.OUTCOME_POPUP_DENIED_PRIVATE)
        assertEquals("popup_unsupported", ExtensionPopupGuard.OUTCOME_POPUP_UNSUPPORTED)
        assertEquals("popup_failed", ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
    }

    @Test
    fun popupBound_isSixtyPercentViewport() {
        assertEquals(600, ExtensionPopupGuard.popupMaxHeightPx(1000))
        assertEquals(1152, ExtensionPopupGuard.popupMaxHeightPx(1920))
        assertTrue(
            ExtensionPopupGuard.popupMaxHeightPx(1000) <= (1000 * 0.6f).toInt(),
        )
        assertEquals(0, ExtensionPopupGuard.popupMaxHeightPx(0))
        assertEquals(0, ExtensionPopupGuard.popupMaxHeightPx(-50))
    }
}
