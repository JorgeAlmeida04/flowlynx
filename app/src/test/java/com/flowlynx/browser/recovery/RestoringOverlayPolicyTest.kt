package com.flowlynx.browser.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RestoringOverlayPolicyTest {

    @Test
    fun resolveCaption_keepsBaseLabelDuringShortRestoreWithoutTaps() {
        assertEquals(
            "Restoring page\u2026",
            RestoringOverlayPolicy.resolveCaption("Restoring page\u2026", tapCount = 0, elapsedMs = 0L),
        )
        assertEquals(
            "Reloading page\u2026",
            RestoringOverlayPolicy.resolveCaption("Reloading page\u2026", tapCount = 0, elapsedMs = 3199L),
        )
    }

    @Test
    fun resolveCaption_cyclesLynxEasterEggOnTapOrLongWait() {
        val longWait = RestoringOverlayPolicy.resolveCaption(
            baseLabel = "Restoring page\u2026",
            tapCount = 0,
            elapsedMs = RestoringOverlayPolicy.EASTER_EGG_LONG_WAIT_MS,
        )
        assertNotEquals("Restoring page\u2026", longWait)

        val tap1 = RestoringOverlayPolicy.resolveCaption("Restoring page\u2026", tapCount = 1, elapsedMs = 100L)
        val tap2 = RestoringOverlayPolicy.resolveCaption("Restoring page\u2026", tapCount = 2, elapsedMs = 200L)
        assertNotEquals(tap1, tap2)
        // Wraps cleanly across multiple taps without out-of-bounds.
        val tap5 = RestoringOverlayPolicy.resolveCaption("Restoring page\u2026", tapCount = 5, elapsedMs = 300L)
        assertEquals(tap1, tap5)
    }
}
