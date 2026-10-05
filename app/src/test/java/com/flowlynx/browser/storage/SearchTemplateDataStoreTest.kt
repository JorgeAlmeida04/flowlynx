package com.flowlynx.browser.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Spec 6.1 guarded-writer pins through a real file-backed DataStore (plain
 * JUnit, no Android): invalid writes retain the prior valid choice, and the
 * legacy `{searchTerms}` form migrates on both write and read.
 */
class SearchTemplateDataStoreTest {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val dir = Files.createTempDirectory("search-prefs-test").toFile()
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        File(dir, "test.preferences_pb")
    }
    private val prefs = AppPreferences(store)

    @After
    fun tearDown() {
        runCatching { scope.cancel() }
        runCatching { dir.deleteRecursively() }
    }

    @Test
    fun invalidWrite_retainsPriorThroughRealWriter() = runBlocking {
        prefs.setDefaultSearchEngineUrl(AppPreferences.SEARCH_GOOGLE)
        assertEquals(AppPreferences.SEARCH_GOOGLE, prefs.defaultSearchEngineUrl.first())
        prefs.setDefaultSearchEngineUrl("bogus")
        prefs.setDefaultSearchEngineUrl("https://example.com/?q=")
        prefs.setDefaultSearchEngineUrl("https://user:pass@example.com/?q=%s")
        prefs.setDefaultSearchEngineUrl("https://example.com/?q=%s&api_key=SECRET")
        prefs.setDefaultSearchEngineUrl("https://example.com/?q=%s#frag")
        assertEquals(AppPreferences.SEARCH_GOOGLE, prefs.defaultSearchEngineUrl.first())
    }

    @Test
    fun legacyMigrates_onWriteAndOnRead() = runBlocking {
        prefs.setDefaultSearchEngineUrl("https://duckduckgo.com/?q={searchTerms}")
        assertEquals("https://duckduckgo.com/?q=%s", prefs.defaultSearchEngineUrl.first())
        // A pre-existing legacy row written outside the guarded writer still
        // migrates on the read path.
        store.edit { it[AppPreferences.DEFAULT_SEARCH_ENGINE_URL] = "https://duckduckgo.com/?q={searchTerms}" }
        assertEquals("https://duckduckgo.com/?q=%s", prefs.defaultSearchEngineUrl.first())
        assertEquals("https://duckduckgo.com/?q=%s", prefs.resolvedSearchTemplate())
    }
}
