package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.SafeNavigationUrl
import org.junit.Assert.*
import org.junit.Test

class RecoveryDestinationPolicyTest {
    @Test fun sharedEligibilityCorpus() {
        val text = requireNotNull(javaClass.classLoader!!.getResourceAsStream("recovery-destination-fixtures.json")).bufferedReader().use { it.readText() }
        val corpus = requireNotNull(RecoveryJson.parseObject(text))
        (corpus["fixtures"] as List<*>).forEachIndexed { index, raw ->
            val row = raw as Map<*, *>
            assertEquals("Eligibility fixture $index", row["expected"], RecoveryDestinationPolicy.eligibleSearch(row["input"] as String))
        }
        for (raw in corpus["coldMatches"] as List<*>) {
            val row = raw as Map<*, *>
            assertEquals(row["matches"], RecoveryDestinationPolicy.matchesCheckpoint(row["current"] as String, row["checkpoint"] as String))
        }
        for (raw in corpus["invalidations"] as List<*>) {
            val row = raw as Map<*, *>
            assertEquals(row["invalidate"], RecoveryDestinationPolicy.requiresAuthorityInvalidation(row["previous"] as String, row["current"] as String))
        }
    }

    private fun google(term: String) = "https://www.google.com/search?q=$term"

    @Test fun approvedCatalogCanonicalizesOnceAndKeepsMetadataQueryFree() {
        val fixtures = mapOf(
            "HTTPS://WWW.GOOGLE.COM:443/search?q=%20compose+tabs%20" to google("compose%20tabs"),
            "https://duckduckgo.com?q=caf%C3%A9" to "https://duckduckgo.com/?q=caf%C3%A9",
            "https://www.startpage.com/sp/search?query=%F0%9F%98%80" to "https://www.startpage.com/sp/search?query=%F0%9F%98%80",
            google("100%25%20tabs") to google("100%25%20tabs"),
            google("%C3%A9".repeat(256)) to google("%C3%A9".repeat(256)),
            google("😀".repeat(170)) to google("%F0%9F%98%80".repeat(170)),
            google("%252F") to google("%252F"),
        )
        for ((raw, canonical) in fixtures) {
            assertEquals(raw, canonical, RecoveryDestinationPolicy.eligibleSearch(raw))
            assertEquals(canonical, RecoveryDestinationPolicy.produce(canonical))
            assertFalse(SafeNavigationUrl.produce(raw)!!.contains('?'))
        }
    }

    @Test fun rejectsUnapprovedShapeWithoutExpandingTheMetadataPolicy() {
        for (raw in listOf(
            google("compose&start=10"), google("compose#route"), google("compose&q=tabs"),
            google("compose;page=2"), google(""), google("+"),
            "https://www.google.com/search?%71=compose", "https://www.google.com/search?Q=compose",
            "https://google.com/search?q=compose", "https://www.google.com./search?q=compose",
            "https://sub.www.google.com/search?q=compose", "https://www.google.com:444/search?q=compose",
            "http://www.google.com/search?q=compose", "https://www.google.com/%73earch?q=compose",
            "https://www.google.com/search/?q=compose", "https://custom.example/search?q=compose",
            "https://user:pass@www.google.com/search?q=compose",
            google("%C0%AF"), google("%ED%A0%80"), google("%E2%82"), google("%ZZ"),
            google("😀".repeat(256)), google("%C3%A9".repeat(257)), google("%F0%9F%98%80".repeat(171)),
            google("%00term"), google("%0Aterm"), google("term%7F"), google("term%E2%80%8B"),
            google("a".repeat(257)), google("%20".repeat(683)),
        )) {
            assertNull(raw, RecoveryDestinationPolicy.eligibleSearch(raw))
            assertEquals(SafeNavigationUrl.produce(raw), RecoveryDestinationPolicy.produce(raw))
        }
        assertNotNull(RecoveryDestinationPolicy.eligibleSearch(google("%F0%9F%98%80".repeat(128))))
        assertNotNull(RecoveryDestinationPolicy.eligibleSearch(google("a".repeat(31))))
    }

    @Test fun canonicalizesRealWorldDuckDuckGoAndGoogleSearchUrlsWithUiParams() {
        assertEquals(
            "https://duckduckgo.com/?q=Wikipedia",
            RecoveryDestinationPolicy.eligibleSearch("https://duckduckgo.com/?q=Wikipedia&t=h_&ia=web"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=Wikipedia",
            RecoveryDestinationPolicy.eligibleSearch("https://duckduckgo.com/?t=ffab&q=Wikipedia&ia=web"),
        )
        assertEquals(
            "https://www.google.com/search?q=Wikipedia",
            RecoveryDestinationPolicy.eligibleSearch("https://www.google.com/search?q=Wikipedia&ie=UTF-8&hl=en&sourceid=chrome"),
        )
        // Switching from clean omnibox search to DDG's redirected UI URL stays same search authority.
        assertFalse(
            RecoveryDestinationPolicy.requiresAuthorityInvalidation(
                "https://duckduckgo.com/?q=Wikipedia",
                "https://duckduckgo.com/?q=Wikipedia&t=h_&ia=web",
            ),
        )
    }

    @Test fun recognizableSecretVariantsNeverRetainSearchTerms() {
        for (term in listOf(
            "https%3A%2F%2Fexample.com", "http%3A+%2F%2Fexample.com", "www.example.com", "person%40example.com",
            "data%3Asynthetic", "mailto%3Aperson", "access_token%3Dsynthetic",
            "Bearer%C2%A0syntheticcredential", "Basic%E2%80%83syntheticcredential",
            "password%C2%A0%3D%C2%A0synthetic", "Bearer+syntheticcredential", "bAsIc%09syntheticcredential", "PASSWORD+%3D+synthetic", "passwd%3Asynthetic",
            "ToKeN%3Dsynthetic", "secret+%3A+synthetic", "API-key+%3D+synthetic", "api_key%3Asynthetic",
            "-----BEGIN+PRIVATE+KEY-----", "abc.def.ghi", "a".repeat(32), "ABC_def-".repeat(4),
        )) {
            assertNull(term, RecoveryDestinationPolicy.eligibleSearch(google(term)))
            assertEquals("https://www.google.com/search", RecoveryDestinationPolicy.produce(google(term)))
        }
    }

    @Test fun warmQueriesUseMatchingCheckpointWhileExcludedAddressesReloadAndFenceOlderDocuments() {
        val first = google("compose")
        val second = google("tabs")
        assertFalse(RecoveryDestinationPolicy.requiresLiveReload(second))
        assertTrue(RecoveryDestinationPolicy.requiresLiveReload("$second#route"))
        assertTrue(RecoveryDestinationPolicy.requiresAuthorityInvalidation(first, second))
        assertTrue(RecoveryDestinationPolicy.requiresAuthorityInvalidation(first, "https://www.google.com/search"))
        assertTrue(RecoveryDestinationPolicy.requiresAuthorityInvalidation(first, "$second&start=10"))
        assertTrue(RecoveryDestinationPolicy.requiresAuthorityInvalidation(first, "https://www.google.com/other"))
        assertTrue(RecoveryDestinationPolicy.requiresAuthorityInvalidation("https://www.google.com/other", "https://www.google.com/search"))
        assertFalse(RecoveryDestinationPolicy.requiresAuthorityInvalidation("https://example.com/a", "https://example.com/b"))
        assertFalse(RecoveryDestinationPolicy.requiresAuthorityInvalidation(first, first))
        assertFalse(RecoveryDestinationPolicy.sameLiveDocument(first, second))
        assertFalse(RecoveryDestinationPolicy.sameLiveDocument("$first#old", "$first#new"))
        assertFalse(RecoveryDestinationPolicy.matchesCheckpoint(second, first))
        assertTrue(RecoveryDestinationPolicy.matchesCheckpoint("https://www.google.com/search", first))
        assertTrue(RecoveryDestinationPolicy.matchesCheckpoint(second, second))
    }
}
