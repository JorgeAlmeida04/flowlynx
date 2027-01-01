package com.flowlynx.browser.prompts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebPromptPolicyTest {

    @Test
    fun buildSharePayload_youtubeUrlAndTitlePreservesWatchQueryAndSubject() {
        val payload = WebPromptPolicy.buildSharePayload(
            rawTitle = "Amazing Video - YouTube",
            rawText = null,
            rawUri = "https://youtu.be/dQw4w9WgXcQ?si=abc123&t=42",
        )
        assertEquals("Amazing Video - YouTube", payload?.subject)
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=abc123&t=42", payload?.textBody)
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=abc123&t=42", payload?.safeUri)
    }

    @Test
    fun buildSharePayload_combinesTextAndUriWithoutDuplication() {
        val combined = WebPromptPolicy.buildSharePayload(
            rawTitle = "Check this",
            rawText = "Watch this clip",
            rawUri = "https://m.youtube.com/watch?v=12345",
        )
        assertEquals("Watch this clip\nhttps://m.youtube.com/watch?v=12345", combined?.textBody)

        val deduped = WebPromptPolicy.buildSharePayload(
            rawTitle = "Check this",
            rawText = "Look at https://m.youtube.com/watch?v=12345 now",
            rawUri = "https://m.youtube.com/watch?v=12345",
        )
        assertEquals("Look at https://m.youtube.com/watch?v=12345 now", deduped?.textBody)
    }

    @Test
    fun buildSharePayload_rejectsDangerousSchemesAndEmptyPayloads() {
        assertNull(WebPromptPolicy.buildSharePayload(null, null, null))
        assertNull(WebPromptPolicy.buildSharePayload("  ", "\n", "javascript:alert(1)"))
        assertNull(WebPromptPolicy.buildSharePayload(null, null, "file:///etc/passwd"))
        assertNull(WebPromptPolicy.buildSharePayload(null, null, "content://com.flowlynx/secret"))
        assertNull(WebPromptPolicy.buildSharePayload(null, null, "intent://scan/#Intent;end"))
        assertNull(WebPromptPolicy.buildSharePayload(null, null, "https://user:pass@example.com/"))

        // Title-only fallback still works cleanly while dropping unsafe URI.
        val titleFallback = WebPromptPolicy.buildSharePayload(
            rawTitle = "Plain title",
            rawText = null,
            rawUri = "javascript:void(0)",
        )
        assertNull(titleFallback?.safeUri)
        assertNull(titleFallback?.subject)
        assertEquals("Plain title", titleFallback?.textBody)
    }

    @Test
    fun sanitizeTexts_stripsControlCharactersAndCapsLength() {
        val single = WebPromptPolicy.sanitizeSingleLine("Hello\u0000\n\tWorld", maxChars = 20)
        assertEquals("Hello World", single)

        val multi = WebPromptPolicy.sanitizeMultiline("Line 1\r\nLine 2\u0007", maxChars = 50)
        assertEquals("Line 1\nLine 2", multi)

        val capped = WebPromptPolicy.sanitizeSingleLine("abcdefghij", maxChars = 6)
        assertEquals("abcde\u2026", capped)
    }

    @Test
    fun flattenChoices_handlesOptGroupsSeparatorsAndDisabledState() {
        val entries = listOf(
            WebPromptPolicy.ChoiceEntry(id = "sep", label = "", separator = true),
            WebPromptPolicy.ChoiceEntry(
                id = "grp1",
                label = "Quality",
                children = listOf(
                    WebPromptPolicy.ChoiceEntry(id = "1080", label = "1080p", selected = true),
                    WebPromptPolicy.ChoiceEntry(id = "4k", label = "4K", disabled = true),
                ),
            ),
            WebPromptPolicy.ChoiceEntry(id = "auto", label = "Auto"),
        )
        val flat = WebPromptPolicy.flattenChoices(entries)
        assertEquals(3, flat.size)
        assertEquals("Quality — 1080p", flat[0].label)
        assertEquals(true, flat[0].selected)
        assertEquals("Quality — 4K", flat[1].label)
        assertEquals(true, flat[1].disabled)
        assertEquals("Auto", flat[2].label)
    }
}
