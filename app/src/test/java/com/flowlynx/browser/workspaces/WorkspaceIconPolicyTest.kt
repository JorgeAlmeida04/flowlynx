package com.flowlynx.browser.workspaces

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for PR 3: Expanded Built-In Vector Icons + Lightweight Custom Emoji Icons.
 */
class WorkspaceIconPolicyTest {

    @Test
    fun builtInVectorCatalog_coversAllCategoriesAndValidatesCleanly() {
        assertTrue(WorkspaceIconPolicy.VECTOR_CATALOG.size >= 20)
        for (entry in WorkspaceIconPolicy.VECTOR_CATALOG) {
            assertTrue("Expected ${entry.key} to validate", WorkspaceIconPolicy.isValidIconToken(entry.key))
            assertTrue("Expected ${entry.key} to be built-in vector", WorkspaceIconPolicy.isBuiltInVectorKey(entry.key))
            assertNull("Built-in vector ${entry.key} should not resolve as custom emoji", WorkspaceIconPolicy.resolveCustomEmoji(entry.key))
            assertNull(WorkspaceManager.validateEmoji(entry.key))
        }
    }

    @Test
    fun customEmojiTokens_resolveAndSanitizeSafely() {
        val prefixed = WorkspaceIconPolicy.formatCustomEmojiToken("🦊")
        assertEquals("emoji:🦊", prefixed)
        assertEquals("🦊", WorkspaceIconPolicy.resolveCustomEmoji(prefixed))
        assertTrue(WorkspaceIconPolicy.isValidIconToken(prefixed))
        assertNull(WorkspaceManager.validateEmoji(prefixed))

        // Non-legacy direct single emoji also resolves as custom emoji.
        assertEquals("🎮", WorkspaceIconPolicy.resolveCustomEmoji("🎮"))
        assertEquals("✈️", WorkspaceIconPolicy.resolveCustomEmoji("✈️"))
        assertNull(WorkspaceManager.validateEmoji("🎮"))

        // Explicit emoji: prefix overrides even legacy built-in vector emoji keys.
        assertEquals("💼", WorkspaceIconPolicy.resolveCustomEmoji("emoji:💼"))

        // Private workspaces always suppress custom emoji (render ShieldLock).
        assertNull(WorkspaceIconPolicy.resolveCustomEmoji("emoji:🦊", isPrivate = true))
        assertNull(WorkspaceIconPolicy.resolveCustomEmoji("🦊", isPrivate = true))
    }

    @Test
    fun invalidAndClearedTokens_fallbackGracefully() {
        assertFalse(WorkspaceIconPolicy.isValidIconToken("vec:nonexistent"))
        assertFalse(WorkspaceIconPolicy.isValidIconToken("emoji:AB"))
        assertFalse(WorkspaceIconPolicy.isValidIconToken("emoji:🦊🎮"))
        assertFalse(WorkspaceIconPolicy.isValidIconToken("A"))
        assertFalse(WorkspaceIconPolicy.isValidIconToken("💼📌"))
        assertEquals("", WorkspaceIconPolicy.sanitizeIconToken("vec:unknown"))
        assertEquals("", WorkspaceIconPolicy.sanitizeIconToken("  "))
        assertEquals("vec:gaming", WorkspaceIconPolicy.sanitizeIconToken("  VEC:GAMING "))
        assertEquals("emoji:🦊", WorkspaceIconPolicy.sanitizeIconToken("emoji:🦊"))
        assertNotNull(WorkspaceIconPolicy.CURATED_CUSTOM_EMOJIS.firstOrNull())
    }
}
