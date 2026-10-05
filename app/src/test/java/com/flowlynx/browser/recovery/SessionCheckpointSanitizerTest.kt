package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.SafeNavigationUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sanitizer I/O matrix: allowlisted history/scroll/zoom + safe URLs pass a
 * canonical round-trip; form/POST/credential/cookie/storage/unknown payloads
 * are excluded; null/unknown/unsupported/round-trip failures yield
 * RELOAD_ONLY with no opaque write.
 */
class SessionCheckpointSanitizerTest {

    private fun sanitize(
        raw: String?,
        isPrivate: Boolean = false,
        engineBuild: String = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD,
    ) = SessionCheckpointSanitizer.sanitize(
        rawState = raw,
        tabId = "tab-1",
        workspaceId = "ws-1",
        generation = 7L,
        engineBuild = engineBuild,
        isPrivate = isPrivate,
    )

    private fun engineFixture(): String = RecoveryJson.stringify(
        linkedMapOf(
            "history" to listOf(
                linkedMapOf(
                    "url" to "https://example.com/a?x=1#frag",
                    "title" to "Secret Title Must Not Persist",
                    "formData" to linkedMapOf("user" to "alice", "pass" to "s3cret"),
                    "postData" to "token=abc",
                    "cookies" to listOf("sid=1"),
                    "scrollX" to 12L,
                    "scrollY" to 34L,
                    "zoom" to 1.5,
                    "unknownFutureField" to "drop-me",
                ),
                linkedMapOf(
                    "uri" to "https://user:pass@example.com/private",
                    "scrollX" to 1L,
                ),
                linkedMapOf(
                    "url" to "ftp://example.com/f",
                ),
                linkedMapOf(
                    "url" to "https://nested.example/b",
                    "children" to listOf(
                        linkedMapOf(
                            "url" to "https://nested.example/frame?tok=1",
                            "storage" to linkedMapOf("localStorage" to "x"),
                            "principals" to "system",
                        ),
                        linkedMapOf(
                            "url" to "javascript:alert(1)",
                        ),
                    ),
                ),
            ),
            "currentIndex" to 0,
            "sessionStorage" to linkedMapOf("k" to "v"),
            "credentials" to "drop",
            "tokens" to "drop",
        ),
    )

    @Test
    fun allowedHistory_passesRoundTripWithSafeUrlsOnly() {
        val result = sanitize(engineFixture())
        val allowed = result as SessionCheckpointSanitizer.Result.Allowed
        val checkpoint = allowed.checkpoint
        // Credential-bearing, ftp, and javascript entries excluded; nested safe frame kept.
        assertEquals(3, checkpoint.historySize)
        assertEquals("https://example.com/a", checkpoint.safeFallbackUrl.let {
            // Fallback is the current index entry (0 after coercion).
            it
        })
        assertEquals("example.com", checkpoint.domainLabel)
        // Canonical round-trip is stable.
        val reparsed = RecoveryJson.parse(checkpoint.sanitizedState)
        assertEquals(checkpoint.sanitizedState, RecoveryJson.stringify(reparsed))
        // No unsafe payloads survive.
        val text = checkpoint.sanitizedState
        for (needle in listOf("formData", "postData", "cookies", "credentials", "tokens", "storage", "principals", "user", "pass", "s3cret", "Secret Title", "user:pass", "ftp:", "javascript:", "?x=1", "#frag", "unknownFutureField", "sessionStorage")) {
            assertTrue("leaked: $needle", !text.contains(needle))
        }
        // Scroll/zoom preserved for the safe entry.
        assertTrue(text.contains("\"scrollX\":12"))
        assertTrue(text.contains("\"scrollY\":34"))
        assertTrue(text.contains("1.5"))
        // Domain labels + safe URLs present.
        assertTrue(text.contains("https://example.com/a"))
        assertTrue(text.contains("https://nested.example/b"))
        assertTrue(text.contains("https://nested.example/frame"))
    }

    @Test
    fun trailingGarbage_yieldsReloadOnly() {
        val clean = RecoveryJson.stringify(
            linkedMapOf(
                "history" to listOf(linkedMapOf("url" to "https://example.com/")),
                "currentIndex" to 0,
            ),
        )
        assertTrue(sanitize("$clean trailing-garbage") is SessionCheckpointSanitizer.Result.ReloadOnly)
        assertTrue(sanitize("$clean{}") is SessionCheckpointSanitizer.Result.ReloadOnly)
    }

    @Test
    fun nestedFrames_doNotShiftTopLevelIndexAndBoundDepth() {
        // 40-deep nesting: bounded recursion must terminate with RELOAD_ONLY-safe output.
        var deep: Any? = linkedMapOf("url" to "https://deep.example/")
        repeat(40) { deep = linkedMapOf("url" to "https://deep.example/", "children" to listOf(deep)) }
        val raw = RecoveryJson.stringify(
            linkedMapOf(
                "history" to listOf(
                    linkedMapOf("url" to "https://a.example/"),
                    linkedMapOf("url" to "https://b.example/", "children" to listOf(deep)),
                ),
                "currentIndex" to 1,
            ),
        )
        val allowed = sanitize(raw) as SessionCheckpointSanitizer.Result.Allowed
        // Index/fallback stay on the top-level entry despite nested extras.
        assertEquals(1, allowed.checkpoint.currentIndex)
        assertEquals("https://b.example", allowed.checkpoint.safeFallbackUrl)
    }

    @Test
    fun nullState_yieldsReloadOnly() {
        assertTrue(sanitize(null) is SessionCheckpointSanitizer.Result.ReloadOnly)
        assertTrue(sanitize("") is SessionCheckpointSanitizer.Result.ReloadOnly)
        assertTrue(sanitize("   ") is SessionCheckpointSanitizer.Result.ReloadOnly)
    }

    @Test
    fun unknownSchema_yieldsReloadOnly() {
        val badVersion = RecoveryJson.stringify(
            linkedMapOf("version" to 999, "history" to listOf(linkedMapOf("url" to "https://example.com/"))),
        )
        assertTrue(sanitize(badVersion) is SessionCheckpointSanitizer.Result.ReloadOnly)
        val noHistory = RecoveryJson.stringify(linkedMapOf("version" to 1, "other" to 1))
        assertTrue(sanitize(noHistory) is SessionCheckpointSanitizer.Result.ReloadOnly)
        assertTrue(sanitize("not-json{{{") is SessionCheckpointSanitizer.Result.ReloadOnly)
    }

    @Test
    fun unsupportedEngineBuild_yieldsReloadOnly() {
        assertTrue(
            sanitize(engineFixture(), engineBuild = "146.0.0") is SessionCheckpointSanitizer.Result.ReloadOnly,
        )
    }

    @Test
    fun privateSnapshot_yieldsReloadOnly() {
        assertTrue(
            sanitize(engineFixture(), isPrivate = true) is SessionCheckpointSanitizer.Result.ReloadOnly,
        )
    }

    @Test
    fun allUnsafeUrls_yieldReloadOnlyWithNoOpaqueWrite() {
        val raw = RecoveryJson.stringify(
            linkedMapOf(
                "history" to listOf(
                    linkedMapOf("url" to "https://user:pass@example.com/"),
                    linkedMapOf("url" to "about:config"),
                    linkedMapOf("url" to "chrome://geckoview/content/config.xhtml"),
                ),
                "currentIndex" to 0,
            ),
        )
        val result = sanitize(raw)
        assertTrue(result is SessionCheckpointSanitizer.Result.ReloadOnly)
    }

    @Test
    fun safeUrls_revalidatedBeforeNavigation() {
        val result = sanitize(engineFixture()) as SessionCheckpointSanitizer.Result.Allowed
        // Every stored URL must pass the shared versioned validator.
        val root = RecoveryJson.parse(result.checkpoint.sanitizedState) as Map<*, *>
        @Suppress("UNCHECKED_CAST")
        val history = root["history"] as List<Map<String, Any?>>
        for (entry in history) {
            val url = entry["url"] as String
            assertEquals(url, SafeNavigationUrl.revalidate(url))
        }
        assertTrue(SafeNavigationUrl.POLICY_VERSION >= 1)
    }

    @Test
    fun currentIndex_coercedIntoRange() {
        val raw = RecoveryJson.stringify(
            linkedMapOf(
                "history" to listOf(
                    linkedMapOf("url" to "https://a.example/"),
                    linkedMapOf("url" to "https://b.example/"),
                ),
                "currentIndex" to 99,
            ),
        )
        val allowed = sanitize(raw) as SessionCheckpointSanitizer.Result.Allowed
        assertEquals(1, allowed.checkpoint.currentIndex)
        assertEquals("https://b.example", allowed.checkpoint.safeFallbackUrl)
    }

    @Test
    fun scrollAndZoom_clampedToSaneRanges() {
        val raw = RecoveryJson.stringify(
            linkedMapOf(
                "history" to listOf(
                    linkedMapOf(
                        "url" to "https://example.com/",
                        "scrollX" to -50L,
                        "scrollY" to 999_999_999L,
                        "zoom" to 99.0,
                    ),
                ),
                "currentIndex" to 0,
            ),
        )
        val allowed = sanitize(raw) as SessionCheckpointSanitizer.Result.Allowed
        assertTrue(allowed.checkpoint.sanitizedState.contains("\"scrollX\":0"))
        assertTrue(allowed.checkpoint.sanitizedState.contains("\"scrollY\":100000"))
        assertTrue(allowed.checkpoint.sanitizedState.contains("10"))
        assertNull(SafeNavigationUrl.produce("https://user:pass@example.com/"))
    }
}
