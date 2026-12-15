package com.flowlynx.browser.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeNavigationUrlTest {

    @Test
    fun stripsQueryAndFragment() {
        assertEquals(
            "https://example.com/a",
            SafeNavigationUrl.produce("https://example.com/a?x=1#frag"),
        )
    }

    @Test
    fun credentialBearingUrl_yieldsNoFallback() {
        assertNull(SafeNavigationUrl.produce("https://user:pass@example.com/"))
        assertNull(SafeNavigationUrl.produce("https://user@example.com/"))
        assertNull(SafeNavigationUrl.produce("https://example.com@evil.com/"))
    }

    @Test
    fun unsupportedSchemes_yieldNoFallback() {
        assertNull(SafeNavigationUrl.produce("ftp://example.com/f"))
        assertNull(SafeNavigationUrl.produce("about:config"))
        assertNull(SafeNavigationUrl.produce("about:blank"))
        assertNull(SafeNavigationUrl.produce("chrome://geckoview/content/config.xhtml"))
        assertNull(SafeNavigationUrl.produce("javascript:alert(1)"))
        assertNull(SafeNavigationUrl.produce("data:text/plain,hi"))
        assertNull(SafeNavigationUrl.produce("file:///etc/hosts"))
    }

    @Test
    fun httpAndHttps_keepPathWithoutQuery() {
        assertEquals("https://example.com/a", SafeNavigationUrl.produce("https://example.com/a"))
        assertEquals("http://example.com", SafeNavigationUrl.produce("http://example.com"))
        assertEquals(
            "https://example.com:8443/a",
            SafeNavigationUrl.produce("https://example.com:8443/a?x=1"),
        )
    }

    @Test
    fun blankOrBrokenInput_yieldsNoFallback() {
        assertNull(SafeNavigationUrl.produce(null))
        assertNull(SafeNavigationUrl.produce(""))
        assertNull(SafeNavigationUrl.produce("   "))
        assertNull(SafeNavigationUrl.produce("not a url at all"))
        assertNull(SafeNavigationUrl.produce("https://"))
        assertNull(SafeNavigationUrl.produce("example.com"))
    }

    @Test
    fun productionIsIdempotent() {
        val once = SafeNavigationUrl.produce("https://example.com/a?x=1#frag")
        assertEquals(once, SafeNavigationUrl.produce(once))
    }

    @Test
    fun revalidate_acceptsStoredFallback() {
        assertEquals(
            "https://example.com/a",
            SafeNavigationUrl.revalidate("https://example.com/a"),
        )
    }

    @Test
    fun revalidate_rejectsTamperedStoredValues() {
        assertNull(SafeNavigationUrl.revalidate("https://user:pass@example.com/"))
        assertNull(SafeNavigationUrl.revalidate("ftp://example.com/f"))
        assertNull(SafeNavigationUrl.revalidate("about:config"))
        assertNull(SafeNavigationUrl.revalidate("chrome://geckoview/content/config.xhtml"))
        assertNull(SafeNavigationUrl.revalidate(null))
        assertNull(SafeNavigationUrl.revalidate(""))
    }

    @Test
    fun domainLabel_extractsHost() {
        assertEquals("example.com", SafeNavigationUrl.domainLabel("https://example.com/a"))
        assertEquals("example.com", SafeNavigationUrl.domainLabel("https://Example.COM."))
        assertEquals("", SafeNavigationUrl.domainLabel(""))
        assertEquals("", SafeNavigationUrl.domainLabel(null))
        assertEquals("", SafeNavigationUrl.domainLabel("not a url"))
    }

    @Test
    fun rawEncodedPaths_areStableThroughEveryProducer() {
        val path = "/a%3Fb%23c%20d%2Fe/%C3%A9%25"
        listOf("https://EXAMPLE.COM:8443", "http://[2001:db8::1]:8080").forEach { base ->
            val expected = base.lowercase() + path
            val safe = SafeNavigationUrl.produce(base + path + "?actual=value#route")
            assertEquals(expected, safe)
            repeat(5) {
                assertEquals(expected, SafeNavigationUrl.produce(safe))
                assertEquals(expected, SafeNavigationUrl.revalidate(safe))
            }
            assertEquals(base.lowercase(), SafeNavigationUrl.originOf(safe))
        }
        assertEquals("https://example.com", SafeNavigationUrl.produce("HTTPS://EXAMPLE.COM/"))
        assertEquals("https://example.com/%2f", SafeNavigationUrl.produce("https://example.com/%2f"))
        assertNull(SafeNavigationUrl.produce("https://example.com/%GG"))
        assertNull(SafeNavigationUrl.originOf("https://example.com/%GG"))
        assertEquals("", SafeNavigationUrl.domainLabel("https://user:pass@example.com"))
    }

    @Test
    fun policyIsVersioned() {
        assertTrue(SafeNavigationUrl.POLICY_VERSION >= 1)
    }

    // --- Spec 6.1 persistence-exclusion pins: search pages never persist query/fragment. ---

    @Test
    fun searchUrls_stripToSafeBase() {
        assertEquals(
            "https://duckduckgo.com",
            SafeNavigationUrl.produce("https://duckduckgo.com/?q=hello%20world"),
        )
        assertEquals(
            "https://www.google.com/search",
            SafeNavigationUrl.produce("https://www.google.com/search?q=hello#frag"),
        )
        assertEquals(
            "https://search.example.com/search",
            SafeNavigationUrl.produce("https://search.example.com/search?q=caf%C3%A9"),
        )
    }

    @Test fun selectedEncryptedCatalogDoesNotExpandPlaintextMetadata() {
        for (raw in listOf("https://duckduckgo.com/?q=compose%20tabs",
            "https://www.google.com/search?q=compose%20tabs",
            "https://www.startpage.com/sp/search?query=compose%20tabs")) {
            val safe = SafeNavigationUrl.produce(raw)!!
            assertTrue('?' !in safe && '#' !in safe && "compose" !in safe)
            assertEquals(safe, SafeNavigationUrl.revalidate(raw))
        }
        assertEquals(1, SafeNavigationUrl.POLICY_VERSION)
    }

    // --- Spec 6.3 permission-identity pins: safe scheme/host/port only. ---

    @Test
    fun originOf_stripsPathQueryFragment() {
        assertEquals("https://example.com", SafeNavigationUrl.originOf("https://example.com/a?q=1#frag"))
        assertEquals("https://example.com:8443", SafeNavigationUrl.originOf("https://example.com:8443/a"))
        assertEquals("https://example.com", SafeNavigationUrl.originOf("HTTPS://EXAMPLE.COM/a"))
    }

    @Test
    fun originOf_rejectsCredentialBearingAndUnsafe() {
        assertNull(SafeNavigationUrl.originOf("https://user:pass@example.com/"))
        assertNull(SafeNavigationUrl.originOf("https://user@example.com/"))
        assertNull(SafeNavigationUrl.originOf("chrome://geckoview/content/config.xhtml"))
        assertNull(SafeNavigationUrl.originOf(null))
        assertNull(SafeNavigationUrl.originOf(""))
    }
}
