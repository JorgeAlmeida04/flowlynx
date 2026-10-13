package com.example.flowlynx

import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.NavigationRouter
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.storage.TabEntity
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import java.util.concurrent.CopyOnWriteArrayList

/** Real engine delegates deny URL/search controls; all fixtures are synthetic. */
@RunWith(AndroidJUnit4::class)
class NavigationPrivacyTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp

    private fun awaitCondition(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000L
        while (!condition()) {
            if (SystemClock.elapsedRealtime() >= deadline) fail(message)
            SystemClock.sleep(50)
        }
    }

    private class DenyingRecorder : GeckoSession.NavigationDelegate {
        val requests = CopyOnWriteArrayList<String>()
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny> {
            requests.add(request.uri)
            return GeckoResult.fromValue(AllowOrDeny.DENY)
        }
    }

    @Test
    fun toolbarActivityAndCoordinator_rejectBeforeNativeLoadOrDurableMutation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitCondition("Production cold-start recovery did not finish") { app.lastColdStartElapsedMillis >= 0L }
            val repository = requireNotNull(app.metadataRepository) { "Production Room repository unavailable" }
            val recorder = DenyingRecorder()
            var originalTemplate = ""
            scenario.onActivity {
                originalTemplate = app.searchTemplate
                val tab = app.createTab()
                tab.session = app.createNewSession(app.activeWorkspace().id, tab)
                requireNotNull(tab.session).navigationDelegate = recorder
            }
            fun submit(entry: Int, input: String) {
                scenario.onActivity { activity ->
                    when (entry) {
                        0 -> {
                            val toolbar = activity.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
                            toolbar.focusUrlInput()
                            val editor = requireNotNull(activity.findViewById<TextInputEditText>(R.id.url_bar))
                            assertFalse(editor.isSaveEnabled)
                            editor.setText(input)
                            editor.onEditorAction(EditorInfo.IME_ACTION_GO)
                        }
                        1 -> activity.onGoCLicked(input)
                        else -> app.navigate(input)
                    }
                }
            }
            fun durableState() = runBlocking {
                repository.listWorkspacesOrdered().map { workspace ->
                    workspace to repository.browserDao().listTabs(workspace.id)
                }
            }
            fun liveState(): List<Any?> {
                var result = emptyList<Any?>()
                scenario.onActivity {
                    val tab = app.activeTab()
                    result = listOf(app.workspaceIndex, app.workspaces.map { ws ->
                        listOf(ws.id, ws.activeTabIndex, ws.tabs.map { it.id })
                    }, tab.id, tab.session, tab.currentUrl, tab.generation, tab.lastActiveSeq,
                        app.residentSessionCount())
                }
                return result
            }
            val fixtures = listOf(
                "https://fixture:synthetic@navigation.invalid", "fixture:synthetic@navigation.invalid",
                "https://fixture:synthetic%40navigation.invalid", "https://fixture:%GG@navigation.invalid",
                "https : // fixture:synthetic@bad_host", "https://fixture:synthetic@bad host",
                "https:/fixture:synthetic@navigation.invalid", "https//fixture:synthetic@navigation.invalid",
                "//fixture:synthetic@navigation.invalid", "\\\\fixture:synthetic@navigation.invalid",
                "https/fixture:synthetic@navigation.invalid", "https\\fixture:synthetic@navigation.invalid",
                "https:://fixture:synthetic@navigation.invalid", "https::\\\\fixture:synthetic@navigation.invalid",
            )
            try {
                val templates = listOf(NavigationRouter.DEFAULT_SEARCH_TEMPLATE,
                    "https://search.invalid/search?q=%s")
                templates.forEach { template ->
                    runBlocking { requireNotNull(app.appPreferences).setDefaultSearchEngineUrl(template) }
                    awaitCondition("Selected provider did not reach production router") { app.searchTemplate == template }
                    for (entry in 0..2) {
                        val expected = template.replace("%s", "hello%20caf%C3%A9")
                        val beforeControl = recorder.requests.size
                        submit(entry, "hello café")
                        awaitCondition("Real Gecko recording control did not arrive") {
                            recorder.requests.size > beforeControl
                        }
                        assertEquals(expected, recorder.requests.last())
                        scenario.onActivity { app.persistMetadataSnapshot() }
                        awaitCondition("Production metadata snapshot did not commit") {
                            durableState().flatMap { it.second }.any { it.safeUrl == SafeNavigationUrl.produce(expected) }
                        }
                        instrumentation.waitForIdleSync()
                        // Let asynchronous accepted-control work settle before the rejection baseline.
                        SystemClock.sleep(300)
                        val durableBefore = durableState()
                        val liveBefore = liveState()
                        val loadsBefore = recorder.requests.size
                        fixtures.forEach { submit(entry, it) }
                        instrumentation.waitForIdleSync()
                        SystemClock.sleep(500)
                        assertEquals("Rejected submission emitted a native request", loadsBefore, recorder.requests.size)
                        assertEquals("Rejected submission mutated tab/session state", liveBefore, liveState())
                        assertEquals("Rejected submission mutated durable state", durableBefore, durableState())
                        if (entry != 2) {
                            awaitCondition("Existing local submit error was not displayed") {
                                var shown = false
                                scenario.onActivity { activity ->
                                    shown = activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
                                        ?.text == activity.getString(R.string.url_router_error)
                                }
                                shown
                            }
                        }
                        val afterControl = recorder.requests.size
                        val liveUrl = "https://navigation.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25/@name?q=live#route"
                        submit(entry, liveUrl)
                        awaitCondition("Live-address recording control did not arrive") {
                            recorder.requests.size > afterControl
                        }
                        assertEquals(liveUrl, recorder.requests.last())
                    }
                }
                // Also prove rejection cannot allocate a session for a fresh empty tab.
                scenario.onActivity { app.createTab() }
                instrumentation.waitForIdleSync()
                SystemClock.sleep(300)
                val emptyBefore = liveState()
                for (entry in 0..2) fixtures.forEach { submit(entry, it) }
                assertEquals(emptyBefore, liveState())
                scenario.onActivity { assertNull(app.activeTab().session) }
                // Exercise the real transfer consumer after repeated sanitization:
                // Gecko receives the reduced raw path, and Room keeps that same URL.
                val path = "/a%3Fb%23c%20d%2Fe/%C3%A9%25"
                val moveSafe = "https://navigation.invalid$path"
                var destinationId = ""
                var movedId = ""
                val moveRecorder = DenyingRecorder()
                runBlocking { withContext(Dispatchers.Main) {
                    val source = app.activeTab()
                    source.currentUrl = "$moveSafe?actual=value#route"
                    val destination = app.createWorkspace()
                    destinationId = destination.id.toString()
                    assertTrue(app.moveOneTabToWorkspace(source.id, app.workspaceIndex))
                    val moved = destination.tabs.last()
                    movedId = moved.id.toString()
                    assertEquals(moveSafe, moved.currentUrl)
                    requireNotNull(moved.session) { "Move did not open a real destination session" }
                        .navigationDelegate = moveRecorder
                    // The initial load is dispatched inside the move before the
                    // replacement delegate can observe it. Exercise production
                    // Retry after installation to record the reused safe URL.
                    app.retryDestination(moved.id)
                } }
                awaitCondition("Real Gecko move retry request did not arrive") { moveRecorder.requests.isNotEmpty() }
                assertEquals(moveSafe, moveRecorder.requests.single())
                awaitCondition("Production move metadata did not commit the encoded path") {
                    runBlocking { repository.listVisibleTabs(destinationId).any {
                        it.id == movedId && it.safeUrl == moveSafe && it.domainLabel == "navigation.invalid"
                    } }
                }

            } finally {
                runBlocking { requireNotNull(app.appPreferences).setDefaultSearchEngineUrl(originalTemplate) }
            }
        }
    }

    @Test
    fun repositoryWrites_preserveEncodedPathsThroughFileBackedRoomReopen() = runBlocking {
        val context = instrumentation.targetContext
        val name = "navigation-privacy-fixture.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, BrowserDatabase::class.java, name).build()
        val path = "/a%3Fb%23c%20d%2Fe/%C3%A9%25"
        val safe = "https://example.invalid:8443$path"
        var database = open()
        try {
            var repository = MetadataRepository(database.browserDao())
            repository.seedDefaultWorkspace("fixture-workspace", "Fixture", "🌐", now = 1L)
            repository.saveTab(TabEntity("direct", "fixture-workspace", 0,
                "$safe?actual=value#route", "untrusted?label", 1L, 2L, 3L,
                sharedPinned = true, desktopSite = true))
            repository.saveWorkspaceSnapshot("snapshot-workspace", "Fixture", "🌐", "system", 1,
                listOf(TabSnapshot("$safe?actual=value#route", "wrong#label", "snapshot",
                    sharedPinned = true, desktopSite = true),
                    TabSnapshot("https://fixture:synthetic@example.invalid", "unsafe-label", "unsafe")), now = 4L)
            repository.saveTab(TabEntity("private", "fixture-workspace", 1,
                safe, "wrong", 1L, 1L, 1L), isPrivate = true)
            database.close()
            database = open()
            repository = MetadataRepository(database.browserDao())
            val direct = repository.listVisibleTabs("fixture-workspace").single()
            val snapshot = repository.listVisibleTabs("snapshot-workspace")
            assertEquals(safe, direct.safeUrl)
            assertEquals("example.invalid", direct.domainLabel)
            assertTrue(direct.sharedPinned && direct.desktopSite)
            assertEquals(safe, snapshot[0].safeUrl)
            assertEquals("example.invalid", snapshot[0].domainLabel)
            assertTrue(snapshot[0].sharedPinned && snapshot[0].desktopSite)
            assertEquals("", snapshot[1].safeUrl)
            assertEquals("", snapshot[1].domainLabel)
            repeat(3) { assertEquals(safe, SafeNavigationUrl.revalidate(direct.safeUrl)) }
            assertEquals("https://example.invalid:8443", SafeNavigationUrl.originOf(direct.safeUrl))
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
