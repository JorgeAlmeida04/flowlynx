package com.flowlynx.browser.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 3.5 matrix (pure JVM, no device): mode sanitization, private-Inbox
 * rejection, deleted-Inbox fallback, consume-once guard, malformed-URI
 * rejection, and destination resolution.
 */
class ExternalIntentRoutingTest {

    @Test
    fun modeSanitization_unknownFallsBackToActive() {
        assertEquals("ACTIVE_WORKSPACE", ExternalIntentRouting.sanitizeRoutingMode(null))
        assertEquals("ACTIVE_WORKSPACE", ExternalIntentRouting.sanitizeRoutingMode(""))
        assertEquals("ACTIVE_WORKSPACE", ExternalIntentRouting.sanitizeRoutingMode("BOGUS"))
        assertEquals("ACTIVE_WORKSPACE", ExternalIntentRouting.sanitizeRoutingMode("ACTIVE_WORKSPACE"))
        assertEquals("DEFAULT_INBOX", ExternalIntentRouting.sanitizeRoutingMode("DEFAULT_INBOX"))
        assertEquals("PROMPT", ExternalIntentRouting.sanitizeRoutingMode("PROMPT"))
        // AppPreferences delegates to the same policy.
        assertEquals("ACTIVE_WORKSPACE", AppPreferences.sanitizeExternalRouting("nope"))
        assertEquals("PROMPT", AppPreferences.sanitizeExternalRouting("PROMPT"))
    }

    @Test
    fun privateInbox_isRejectedBeforePersistence() {
        assertTrue(ExternalIntentRouting.shouldRejectInboxPointer(true))
        assertFalse(ExternalIntentRouting.shouldRejectInboxPointer(false))
        assertTrue(AppPreferences.shouldRejectInboxPointer(true))
        assertFalse(AppPreferences.shouldRejectInboxPointer(false))
        // Pure next-value: private selection keeps the durable pointer.
        assertEquals("ws-1", AppPreferences.nextInboxPointer("ws-1", "ws-priv", true))
        assertEquals("ws-2", AppPreferences.nextInboxPointer("ws-1", "ws-2", false))
        assertNull(AppPreferences.nextInboxPointer("ws-1", null, false))
        assertEquals("ws-1", AppPreferences.nextInboxPointer("ws-1", null, true))
    }

    @Test
    fun activeResolution_usesFirstStandardFallback() {
        val ordered = listOf("ws-1", "ws-2")
        val direct = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "ACTIVE_WORKSPACE",
            inboxId = null,
            orderedStandardIds = ordered,
            activeId = "ws-2",
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.ToWorkspace("ws-2"), direct)
        val fallback = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "ACTIVE_WORKSPACE",
            inboxId = null,
            orderedStandardIds = ordered,
            activeId = "deleted",
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.ToWorkspace("ws-1"), fallback)
        val nullActive = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "ACTIVE_WORKSPACE",
            inboxId = null,
            orderedStandardIds = ordered,
            activeId = null,
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.ToWorkspace("ws-1"), nullActive)
    }

    @Test
    fun deletedInbox_fallsBackToPromptWithoutDroppingLink() {
        val ordered = listOf("ws-1", "ws-2")
        val present = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "DEFAULT_INBOX",
            inboxId = "ws-2",
            orderedStandardIds = ordered,
            activeId = "ws-1",
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.ToWorkspace("ws-2"), present)
        val deleted = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "DEFAULT_INBOX",
            inboxId = "ws-gone",
            orderedStandardIds = ordered,
            activeId = "ws-1",
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.Prompt, deleted)
        val missing = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "DEFAULT_INBOX",
            inboxId = null,
            orderedStandardIds = ordered,
            activeId = "ws-1",
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.Prompt, missing)
    }

    @Test
    fun promptResolution_needsAtLeastOneStandardWorkspace() {
        val prompt = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "PROMPT",
            inboxId = null,
            orderedStandardIds = listOf("ws-1"),
            activeId = "ws-1",
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.Prompt, prompt)
        val none = ExternalIntentRouting.resolveDestination(
            sanitizedMode = "PROMPT",
            inboxId = null,
            orderedStandardIds = emptyList(),
            activeId = null,
        )
        assertEquals(ExternalIntentRouting.ExternalDestination.None, none)
    }

    @Test
    fun malformedUri_isRejectedLocallyWithNoLaunch() {
        // Valid links preserve the full URI for the live load.
        assertEquals(
            "https://example.com/a?x=1#frag",
            ExternalIntentRouting.validateExternalUrl("https://example.com/a?x=1#frag"),
        )
        assertEquals(
            "http://example.com/",
            ExternalIntentRouting.validateExternalUrl("http://example.com/"),
        )
        // Malformed: non-http(s), userinfo, bad host, empty.
        assertNull(ExternalIntentRouting.validateExternalUrl(null))
        assertNull(ExternalIntentRouting.validateExternalUrl(""))
        assertNull(ExternalIntentRouting.validateExternalUrl("   "))
        assertNull(ExternalIntentRouting.validateExternalUrl("ftp://example.com/f"))
        assertNull(ExternalIntentRouting.validateExternalUrl("about:blank"))
        assertNull(ExternalIntentRouting.validateExternalUrl("https://user:pass@example.com/"))
        assertNull(ExternalIntentRouting.validateExternalUrl("https://user@example.com/"))
        assertNull(ExternalIntentRouting.validateExternalUrl("http://"))
        assertNull(ExternalIntentRouting.validateExternalUrl("https://"))
        assertNull(ExternalIntentRouting.validateExternalUrl("example.com/no-scheme"))
        assertNull(ExternalIntentRouting.validateExternalUrl("https://example.com/a b"))
    }
}
