package com.flowlynx.browser.toolbar

import com.flowlynx.browser.NavigationRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPillTest {

    @Test
    fun expandBudget_is100ms() {
        assertEquals(100L, UrlPill.EXPAND_BUDGET_MILLIS)
    }

    @Test
    fun editorCloseAction_clearsNonEmptyDraftAndDismissesWhenEmpty() {
        assertEquals(
            UrlPill.EditorCloseAction.CLEAR_TEXT,
            UrlPill.resolveEditorCloseAction("https://duckduckgo.com/"),
        )
        assertEquals(
            UrlPill.EditorCloseAction.CLEAR_TEXT,
            UrlPill.resolveEditorCloseAction(" "),
        )
        assertEquals(
            UrlPill.EditorCloseAction.DISMISS_EDITOR,
            UrlPill.resolveEditorCloseAction(""),
        )
        assertEquals(
            UrlPill.EditorCloseAction.DISMISS_EDITOR,
            UrlPill.resolveEditorCloseAction(null),
        )
    }

    @Test
    fun submit_validUrl_navigatesDirect() {
        val decision = UrlPill.classifySubmit("https://example.com/a")
        assertEquals(UrlPill.SubmitDecision.Navigate("https://example.com/a"), decision)
    }

    @Test
    fun submit_plainText_navigatesSearch() {
        val decision = UrlPill.classifySubmit("best ramen")
        check(decision is UrlPill.SubmitDecision.Navigate)
        assertTrue(decision.target.startsWith("https://duckduckgo.com/"))
        assertTrue(decision.target.contains("ramen"))
    }

    @Test
    fun submit_bareDomain_navigatesDirect() {
        assertEquals(
            UrlPill.SubmitDecision.Navigate("https://example.com"),
            UrlPill.classifySubmit("example.com"),
        )
    }

    @Test
    fun submit_templateOverload_threadsProvider() {
        assertEquals(
            UrlPill.SubmitDecision.Navigate("https://www.google.com/search?q=best%20ramen"),
            UrlPill.classifySubmit("best ramen", "https://www.google.com/search?q=%s"),
        )
        assertEquals(
            UrlPill.SubmitDecision.Navigate("https://example.com"),
            UrlPill.classifySubmit("example.com", "https://www.google.com/search?q=%s"),
        )
        assertEquals(
            UrlPill.SubmitDecision.NoopCollapse,
            UrlPill.classifySubmit("   ", "https://www.google.com/search?q=%s"),
        )
    }

    @Test
    fun submit_aboutConfig_navigatesEnginePage() {
        assertEquals(
            UrlPill.SubmitDecision.Navigate(NavigationRouter.ENGINE_CONFIG_URL),
            UrlPill.classifySubmit("about:config"),
        )
    }

    @Test
    fun submit_paddedInput_trimsBeforeRouting() {
        assertEquals(
            UrlPill.SubmitDecision.Navigate("https://example.com"),
            UrlPill.classifySubmit("  example.com  "),
        )
    }

    @Test
    fun originMessage_mapsLockAndEmptyDomain() {
        assertEquals(
            "example.com\nsecure",
            UrlPill.originMessage("example.com", UrlPill.LockState.SECURE, "secure", "not-secure", "no-site"),
        )
        assertEquals(
            "example.com\nnot-secure",
            UrlPill.originMessage("example.com", UrlPill.LockState.NOT_SECURE, "secure", "not-secure", "no-site"),
        )
        assertEquals(
            "example.com\nno-site",
            UrlPill.originMessage("example.com", UrlPill.LockState.NONE, "secure", "not-secure", "no-site"),
        )
        assertEquals(
            "no-site",
            UrlPill.originMessage("", UrlPill.LockState.SECURE, "secure", "not-secure", "no-site"),
        )
    }

    @Test
    fun submit_emptyOrWhitespace_isSilentNoop() {
        assertEquals(UrlPill.SubmitDecision.NoopCollapse, UrlPill.classifySubmit(""))
        assertEquals(UrlPill.SubmitDecision.NoopCollapse, UrlPill.classifySubmit("   "))
        assertEquals(UrlPill.SubmitDecision.NoopCollapse, UrlPill.classifySubmit(null))
    }

    @Test
    fun submit_routerNull_isErrorWithoutNavigation() {
        // Error branch: null resolved target for non-blank input never navigates.
        assertEquals(UrlPill.SubmitDecision.RouterError, UrlPill.decisionForResolved("example.com", null))
        assertEquals(
            UrlPill.SubmitDecision.Navigate("https://example.com"),
            UrlPill.decisionForResolved("example.com", "https://example.com"),
        )
        assertEquals(UrlPill.SubmitDecision.NoopCollapse, UrlPill.decisionForResolved("  ", null))
    }

    @Test
    fun credentialSubmission_isLocalErrorWithNoTarget() {
        listOf("https://user:pass@example.com", "user:pass@example.com",
            "https : // user:pass%40bad_host", "https://user:%GG@example.com",
            "//fixture:synthetic@navigation.invalid", "\\\\fixture:synthetic@navigation.invalid",
            "https/user:pass@example.com", "https\\user:pass@example.com",
            "https:://user:pass@example.com", "https::\\\\user:pass@example.com").forEach { input ->
            assertEquals(UrlPill.SubmitDecision.RouterError, UrlPill.classifySubmit(input))
            assertEquals(UrlPill.SubmitDecision.RouterError,
                UrlPill.classifySubmit(input, "https://search.example/search?q=%s"))
        }
    }

    @Test
    fun backWhileExpanded_consumesWithoutHistoryChange() {
        assertTrue(UrlPill.shouldConsumeBack(isExpanded = true))
        assertFalse(UrlPill.shouldConsumeBack(isExpanded = false))
    }

    @Test
    fun editorDrag_isOwnedByEditor() {
        assertTrue(UrlPill.consumesEditorTouch())
    }

    @Test
    fun inputText_neverPersisted() {
        assertFalse(UrlPill.shouldPersistInputInSavedState())
    }

    @Test
    fun domainLabel_stripsQueryAndPath() {
        assertEquals("example.com", UrlPill.domainLabelFor("https://example.com/a?q=secret#frag"))
        assertEquals("", UrlPill.domainLabelFor(""))
        assertEquals("", UrlPill.domainLabelFor(null))
        assertEquals("", UrlPill.domainLabelFor("best ramen"))
    }

    @Test
    fun lockState_derivesFromScheme() {
        assertEquals(UrlPill.LockState.SECURE, UrlPill.lockStateFor("https://example.com/a"))
        assertEquals(UrlPill.LockState.NOT_SECURE, UrlPill.lockStateFor("http://example.com/a"))
        assertEquals(UrlPill.LockState.NONE, UrlPill.lockStateFor(""))
        assertEquals(UrlPill.LockState.NONE, UrlPill.lockStateFor(null))
        assertEquals(UrlPill.LockState.NONE, UrlPill.lockStateFor("best ramen"))
    }

    @Test
    fun lockState_engineSignalWinsOverScheme() {
        assertEquals(UrlPill.LockState.NOT_SECURE, UrlPill.lockStateFor("https://example.com/a", false))
        assertEquals(UrlPill.LockState.SECURE, UrlPill.lockStateFor("http://example.com/a", true))
        assertEquals(UrlPill.LockState.SECURE, UrlPill.lockStateFor("https://example.com/a", true))
        assertEquals(UrlPill.LockState.SECURE, UrlPill.lockStateFor(null, true))
        assertEquals(UrlPill.LockState.NOT_SECURE, UrlPill.lockStateFor(null, false))
    }

    @Test
    fun dockPill_showsDomainNeverFullUrl() {
        assertEquals("example.com", NavigationDockConfig.pillLabelFor("https://example.com/a?q=secret"))
        assertEquals("", NavigationDockConfig.pillLabelFor(""))
        assertEquals("", NavigationDockConfig.pillLabelFor(null))
    }
}
