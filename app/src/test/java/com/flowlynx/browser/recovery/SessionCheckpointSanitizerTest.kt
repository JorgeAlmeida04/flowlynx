package com.flowlynx.browser.recovery

import org.junit.Assert.*
import org.junit.Test

/** Fixtures mirror Gecko 147 SessionHistory/collectSessionState, including one-based index. */
class SessionCheckpointSanitizerTest {
    private fun sanitize(raw: String?, private: Boolean = false, build: String = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD) =
        SessionCheckpointSanitizer.sanitize(raw, "tab", "workspace", 7, build, private)

    private fun fixture(index: Int = 3): String = """{
        "history":{"entries":[
          {"url":"https://a.example/page?secret=discard#fragment","title":"secret title","triggeringPrincipal_base64":"credential","children":[{"url":"https://frame.example/"}]},
          {"url":"about:config"},
          {"url":"https://b.example/page","postdata_b64":"password"}],"index":$index},
        "scrolldata":{"scroll":"12,345","zoom":{"resolution":1.75,"displaySize":{"width":1080,"height":1920}},"children":[{"scroll":"1,2"}]},
        "formdata":{"id":{"password":"secret"}},"cookies":"credential","storage":"token"
    }"""

    @Test fun preservesExactEngineShapeAndRebasesOriginalCurrentOffset() {
        val checkpoint = (sanitize(fixture()) as SessionCheckpointSanitizer.Result.Allowed).checkpoint
        assertEquals(2, checkpoint.historySize)
        assertEquals(1, checkpoint.currentIndex)
        assertEquals("https://b.example/page", checkpoint.safeFallbackUrl)
        val root = RecoveryJson.parseObject(checkpoint.sanitizedState)!!
        assertEquals(setOf("history", "scrolldata"), root.keys)
        val history = root["history"] as Map<*, *>
        assertEquals(2L, history["index"])
        assertEquals(2, (history["entries"] as List<*>).size)
        val scroll = root["scrolldata"] as Map<*, *>
        assertEquals("12,345", scroll["scroll"])
        assertEquals(1.75, (scroll["zoom"] as Map<*, *>)["resolution"])
        for (payload in listOf("secret", "credential", "password", "token", "children", "frame.example", "about:", "title", "formdata", "postdata", "cookies", "storage", "?", "#")) {
            assertFalse("Persisted prohibited payload: $payload", checkpoint.sanitizedState.contains(payload))
        }
        assertEquals(checkpoint.sanitizedState,
            (sanitize(checkpoint.sanitizedState) as SessionCheckpointSanitizer.Result.Allowed).checkpoint.sanitizedState)
    }

    @Test fun selectedSearchHistoryHasSeparateSafeFallbackAndRamDocumentIdentity() {
        val raw = """{"history":{"entries":[
            {"url":"https://duckduckgo.com/?q=compose+tabs","title":"query title","formdata":"discard"},
            {"url":"https://www.google.com/search?q=token%3Dsynthetic"},
            {"url":"https://www.startpage.com/sp/search?query=caf%C3%A9"}],"index":1}}"""
        val checkpoint = (sanitize(raw) as SessionCheckpointSanitizer.Result.Allowed).checkpoint
        assertEquals("https://duckduckgo.com", checkpoint.safeFallbackUrl)
        assertEquals("https://duckduckgo.com/?q=compose%20tabs", checkpoint.recoveryUrl)
        assertEquals("https://duckduckgo.com/?q=compose+tabs", checkpoint.sourceDocumentUrl)
        assertFalse(checkpoint.sanitizedState.contains("synthetic"))
        assertFalse(checkpoint.sanitizedState.contains("formdata"))
        assertFalse(checkpoint.sanitizedState.contains("title"))
        assertTrue(checkpoint.sanitizedState.contains("https://www.google.com/search"))
        assertTrue(checkpoint.sanitizedState.contains("query=caf%C3%A9"))
        assertEquals(checkpoint.sanitizedState,
            (sanitize(checkpoint.sanitizedState) as SessionCheckpointSanitizer.Result.Allowed).checkpoint.sanitizedState)
    }

    @Test fun unsafeCurrentDoesNotTransferPositionToAnotherPage() {
        assertTrue(sanitize(fixture(2)) is SessionCheckpointSanitizer.Result.ReloadOnly)
    }

    @Test fun rejectsUnsupportedSchemaBuildAndPrivateData() {
        for (raw in listOf(null, "", "garbage", fixture()+"garbage",
            """{"history":[{"url":"https://a.example/"}],"currentIndex":0}""",
            fixture(0), fixture(99), fixture().replace("\"history\":", "\"version\":99,\"history\":"))) {
            assertTrue("Accepted unsupported input", sanitize(raw) is SessionCheckpointSanitizer.Result.ReloadOnly)
        }
        assertTrue(sanitize(fixture(), private = true) is SessionCheckpointSanitizer.Result.ReloadOnly)
        assertTrue(sanitize(fixture(), build = "146") is SessionCheckpointSanitizer.Result.ReloadOnly)
    }

    @Test fun invalidNumericPositionAndZoomAreOmitted() {
        val raw = fixture().replace("12,345", "-1,999999999").replace("1.75", "1e100")
        val result = (sanitize(raw) as SessionCheckpointSanitizer.Result.Allowed).checkpoint.sanitizedState
        assertFalse(result.contains("scrolldata"))
        val noSize = fixture().replace("\"width\":1080", "\"width\":0")
        val state = (sanitize(noSize) as SessionCheckpointSanitizer.Result.Allowed).checkpoint.sanitizedState
        assertTrue(state.contains("12,345"))
        assertFalse(state.contains("zoom"))
    }
}
