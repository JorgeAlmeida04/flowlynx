package com.flowlynx.browser.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionsPanelStateTest {

    private fun sampleSnapshot(): ExtensionsPanelState.Snapshot = ExtensionsPanelState.Snapshot(
        items = listOf(
            ExtensionsPanelState.InstalledExtensionItem(
                id = ExtensionInstaller.UBLOCK_EXTENSION_ID,
                name = "uBlock Origin",
                version = "1.58.0",
                description = "Ad blocker",
                enabled = true,
                hasPopupAction = true,
            ),
            ExtensionsPanelState.InstalledExtensionItem(
                id = "reader@example.org",
                name = "Reader Helper",
                version = "2.0",
                description = "",
                enabled = false,
                hasPopupAction = false,
            ),
        ),
    )

    @Test
    fun fromRaw_sanitizesFieldsAndRejectsBlankId() {
        assertNull(ExtensionsPanelState.fromRaw("  ", "Name", "1.0", "Desc", true, false))
        assertNull(ExtensionsPanelState.fromRaw(null, "Name", "1.0", "Desc", true, false))

        val fallbackName = ExtensionsPanelState.fromRaw("ext@id", "  ", null, null, true, false)
        assertNotNull(fallbackName)
        assertEquals("ext@id", fallbackName!!.name)

        val cleaned = ExtensionsPanelState.fromRaw(
            id = " ext@id ",
            name = "Evil\nName\rInject",
            version = "1.0\n2",
            description = "Line1\r\nLine2",
            enabled = true,
            hasPopupAction = true,
        )
        assertNotNull(cleaned)
        assertEquals("Evil Name Inject", cleaned!!.name)
        assertEquals("1.0 2", cleaned.version)
        assertEquals("Line1  Line2", cleaned.description)
    }

    @Test
    fun toggle_guardsDoubleTapAndRevertsOnFailure() {
        val initial = sampleSnapshot()
        assertEquals(1, initial.enabledCount)
        assertTrue(initial.ublockInstalled)

        val inFlight = ExtensionsPanelState.beginToggle(
            initial,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            targetEnabled = false,
        )
        assertNotNull(inFlight)
        assertFalse(inFlight!!.items.first().enabled)
        assertTrue(ExtensionInstaller.UBLOCK_EXTENSION_ID in inFlight.inFlightIds)

        // Second tap while in-flight is rejected.
        assertNull(
            ExtensionsPanelState.beginToggle(
                inFlight,
                ExtensionInstaller.UBLOCK_EXTENSION_ID,
                targetEnabled = true,
            ),
        )

        // Failure reverts UI state and clears in-flight lock.
        val reverted = ExtensionsPanelState.finishToggleFailure(
            inFlight,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            previousEnabled = true,
        )
        assertTrue(reverted.items.first().enabled)
        assertTrue(reverted.inFlightIds.isEmpty())

        // Success reconciles to engine-reported state.
        val secondTry = ExtensionsPanelState.beginToggle(reverted, "reader@example.org", true)!!
        val succeeded = ExtensionsPanelState.finishToggleSuccess(secondTry, "reader@example.org", true)
        assertEquals(2, succeeded.enabledCount)
        assertTrue(succeeded.inFlightIds.isEmpty())
    }

    @Test
    fun uninstall_confirmationGuardAndCompletionFlow() {
        val initial = sampleSnapshot()
        val requested = ExtensionsPanelState.requestUninstall(initial, "reader@example.org")
        assertEquals("reader@example.org", requested.pendingUninstallId)

        val cancelled = ExtensionsPanelState.cancelUninstall(requested)
        assertNull(cancelled.pendingUninstallId)

        val reRequested = ExtensionsPanelState.requestUninstall(cancelled, "reader@example.org")
        val inFlight = ExtensionsPanelState.beginUninstall(reRequested, "reader@example.org")
        assertNotNull(inFlight)
        assertNull(inFlight!!.pendingUninstallId)
        assertTrue("reader@example.org" in inFlight.inFlightIds)

        // Double-tap while uninstall is in-flight is rejected.
        assertNull(ExtensionsPanelState.beginUninstall(inFlight, "reader@example.org"))

        // Failure retains item and releases lock.
        val failed = ExtensionsPanelState.finishUninstallFailure(inFlight, "reader@example.org")
        assertEquals(2, failed.items.size)
        assertTrue(failed.inFlightIds.isEmpty())

        // Success removes extension cleanly.
        val retry = ExtensionsPanelState.beginUninstall(failed, "reader@example.org")!!
        val removed = ExtensionsPanelState.finishUninstallSuccess(retry, "reader@example.org")
        assertEquals(1, removed.items.size)
        assertFalse(removed.items.any { it.id == "reader@example.org" })
        assertTrue(removed.inFlightIds.isEmpty())
    }

    @Test
    fun shouldClosePopupForChange_matchesOnlyOpenPopupExtension() {
        assertTrue(
            ExtensionsPanelState.shouldClosePopupForChange(
                openPopupExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
                affectedExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
        assertFalse(
            ExtensionsPanelState.shouldClosePopupForChange(
                openPopupExtensionId = "other@ext",
                affectedExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
        assertFalse(
            ExtensionsPanelState.shouldClosePopupForChange(
                openPopupExtensionId = null,
                affectedExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
        assertFalse(
            ExtensionsPanelState.shouldClosePopupForChange(
                openPopupExtensionId = "   ",
                affectedExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
    }

    @Test
    fun replaceFromEngine_keepsUnrelatedInFlightAndOptimisticStateAndClearsCompleted() {
        val initial = sampleSnapshot().copy(
            inFlightIds = setOf(ExtensionInstaller.UBLOCK_EXTENSION_ID),
            pendingUninstallId = "reader@example.org",
        )
        val optimistic = ExtensionsPanelState.beginToggle(
            initial,
            "reader@example.org",
            targetEnabled = true,
        )!!
        // Engine snapshot reports reader's prior disabled state while its toggle is still in flight.
        val fresh = listOf(
            optimistic.items.first().copy(enabled = false),
            optimistic.items.last().copy(enabled = false),
        )
        val reconciled = ExtensionsPanelState.replaceFromEngine(
            snapshot = optimistic,
            freshItems = fresh,
            completedId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
        )
        assertEquals(2, reconciled.items.size)
        assertFalse(reconciled.items.first().enabled)
        assertTrue(reconciled.items.last().enabled)
        assertEquals(setOf("reader@example.org"), reconciled.inFlightIds)
        assertEquals("reader@example.org", reconciled.pendingUninstallId)
    }

    @Test
    fun canMutate_rejectsBlankUnknownAndInFlightIds() {
        val initial = sampleSnapshot()
        assertFalse(ExtensionsPanelState.canMutate(initial, ""))
        assertFalse(ExtensionsPanelState.canMutate(initial, "   "))
        assertFalse(ExtensionsPanelState.canMutate(initial, "missing@ext"))
        val inFlight = ExtensionsPanelState.beginToggle(
            initial,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            targetEnabled = false,
        )!!
        assertFalse(ExtensionsPanelState.canMutate(inFlight, ExtensionInstaller.UBLOCK_EXTENSION_ID))
    }

    @Test
    fun privateToggle_guardsDoubleTapRevertsAndReconciles() {
        val initial = sampleSnapshot()
        assertFalse(initial.items.first().allowedInPrivateBrowsing)

        val inFlight = ExtensionsPanelState.beginPrivateToggle(
            initial,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            targetAllowed = true,
        )
        assertNotNull(inFlight)
        assertTrue(inFlight!!.items.first().allowedInPrivateBrowsing)
        assertTrue(ExtensionInstaller.UBLOCK_EXTENSION_ID in inFlight.inFlightIds)

        // Second tap while in-flight is rejected.
        assertNull(
            ExtensionsPanelState.beginPrivateToggle(
                inFlight,
                ExtensionInstaller.UBLOCK_EXTENSION_ID,
                targetAllowed = false,
            ),
        )

        // Failure reverts Private Tabs state and clears lock.
        val reverted = ExtensionsPanelState.finishPrivateToggleFailure(
            inFlight,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            previousAllowed = false,
        )
        assertFalse(reverted.items.first().allowedInPrivateBrowsing)
        assertTrue(reverted.inFlightIds.isEmpty())

        // Success reconciles to engine state.
        val secondTry = ExtensionsPanelState.beginPrivateToggle(
            reverted,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            targetAllowed = true,
        )!!
        val succeeded = ExtensionsPanelState.finishPrivateToggleSuccess(
            secondTry,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            actualAllowed = true,
        )
        assertTrue(succeeded.items.first().allowedInPrivateBrowsing)
        assertTrue(succeeded.inFlightIds.isEmpty())
    }

    @Test
    fun replaceFromEngine_preservesInFlightPrivateToggle() {
        val initial = sampleSnapshot()
        val optimistic = ExtensionsPanelState.beginPrivateToggle(
            initial,
            ExtensionInstaller.UBLOCK_EXTENSION_ID,
            targetAllowed = true,
        )!!
        val fresh = initial.items.map { it.copy(allowedInPrivateBrowsing = false) }
        val reconciled = ExtensionsPanelState.replaceFromEngine(
            snapshot = optimistic,
            freshItems = fresh,
            completedId = "reader@example.org",
        )
        assertTrue(reconciled.items.first().allowedInPrivateBrowsing)
        assertTrue(ExtensionInstaller.UBLOCK_EXTENSION_ID in reconciled.inFlightIds)
    }

    @Test
    fun shouldClosePopupForPrivateRevoke_matchesOnlyInPrivateContext() {
        assertTrue(
            ExtensionsPanelState.shouldClosePopupForPrivateRevoke(
                openPopupExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
                affectedExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
                isPrivateContext = true,
            ),
        )
        assertFalse(
            ExtensionsPanelState.shouldClosePopupForPrivateRevoke(
                openPopupExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
                affectedExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
                isPrivateContext = false,
            ),
        )
        assertFalse(
            ExtensionsPanelState.shouldClosePopupForPrivateRevoke(
                openPopupExtensionId = "other@ext",
                affectedExtensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
                isPrivateContext = true,
            ),
        )
    }

    @Test
    fun openMode_implementsThreeWayContractAndStoreOpenability() {
        val popupExt = ExtensionsPanelState.fromRaw(
            id = "popup@ext",
            name = "Popup Ext",
            version = "1.0",
            description = "",
            enabled = true,
            hasPopupAction = true,
            optionsPageUrl = "moz-extension://abc/options.html",
        )!!
        assertEquals(ExtensionsPanelState.OpenMode.POPUP, popupExt.openMode)
        assertTrue(popupExt.isOpenable)
        assertTrue(ExtensionsPanelState.canOpenFromStore(popupExt))

        val optionsOnlyExt = ExtensionsPanelState.fromRaw(
            id = "options@ext",
            name = "Options Only",
            version = "1.0",
            description = "",
            enabled = true,
            hasPopupAction = false,
            optionsPageUrl = "moz-extension://abc/options.html",
        )!!
        assertEquals(ExtensionsPanelState.OpenMode.OPTIONS_PAGE, optionsOnlyExt.openMode)
        assertTrue(optionsOnlyExt.isOpenable)
        assertTrue(ExtensionsPanelState.canOpenFromStore(optionsOnlyExt))

        val disabledOptionsExt = optionsOnlyExt.copy(enabled = false)
        assertTrue(disabledOptionsExt.isOpenable)
        assertFalse(ExtensionsPanelState.canOpenFromStore(disabledOptionsExt))

        val backgroundOnlyExt = ExtensionsPanelState.fromRaw(
            id = "bg@ext",
            name = "Background Only",
            version = "1.0",
            description = "",
            enabled = true,
            hasPopupAction = false,
            optionsPageUrl = "   ",
        )!!
        assertEquals(ExtensionsPanelState.OpenMode.NONE, backgroundOnlyExt.openMode)
        assertFalse(backgroundOnlyExt.isOpenable)
        assertFalse(ExtensionsPanelState.canOpenFromStore(backgroundOnlyExt))
        assertFalse(ExtensionsPanelState.canOpenFromStore(null))
    }
}
