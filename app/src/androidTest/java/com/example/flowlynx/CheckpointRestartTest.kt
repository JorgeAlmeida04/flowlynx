package com.example.flowlynx

import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import android.os.Process
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.recovery.RecoveryDestinationPolicy
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.recovery.RecoveryJson
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.TabEntity
import com.flowlynx.browser.storage.WorkspaceEntity
import com.flowlynx.browser.tabs.Tab
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.PanZoomController
import org.mozilla.geckoview.ScreenLength
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

/** Run prepare, force-stop the target, then restart in a fresh process with the host server still running. */
@RunWith(AndroidJUnit4::class)
class CheckpointRestartTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp
    private val controlName = "Checkpoint restart control"
    private val base get() = requireNotNull(InstrumentationRegistry.getArguments().getString("checkpointBaseUrl"))
    private fun <T> main(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST") return result as T
    }
    private fun await(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 20_000
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        assertTrue(message, condition())
    }
    private fun snapshot(tab: Tab): Map<String, Any?>? = main { tab.latestStateCopy?.let(RecoveryJson::parseObject) }

    @Test fun prepareCheckpointForActualProcessRestart() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup failed") { app.isStartupReady }
            main { app.createWorkspace(controlName, "🌐"); app.createTab(); assertEquals(1, app.activeWorkspace().visibleCount()) }
            val tab = main { app.activeTab() }
            for (path in listOf("restart-a", "restart-b")) {
                main { (app.uiCallbacks as MainActivity).onGoCLicked("$base/$path") }
                await("Host-served page did not load") { main { tab.title == "Checkpoint /$path" } }
            }
            main { requireNotNull(tab.session).panZoomController.scrollTo(ScreenLength.zero(), ScreenLength.fromPixels(700.0), PanZoomController.SCROLL_BEHAVIOR_AUTO) }
            await("Real position callback absent") {
                main { tab.session?.flushSessionState() }
                val scroll = (snapshot(tab)?.get("scrolldata") as? Map<*, *>)?.get("scroll") as? String
                scroll?.substringAfter(',')?.toIntOrNull()?.let { y -> y > 100 } == true
            }
            main {
                app.createTab() // A durable background control that must remain suspended after restart.
                app.switchToTab(app.activeWorkspace().tabs.indexOf(tab))
                app.persistMetadataSnapshot()
            }
            runBlocking { app.tabCoordinator.serialized { } }
            main { app.requestCheckpoint(tab) }
            await("Latest durable checkpoint did not commit") { main { tab.checkpointRevision > 0 } }
            // Bump only the callback generation through a real session rebuild, then checkpoint again.
            val first = main { tab.checkpointRevision }
            main {
                app.setTabDesktopSite(tab, !tab.desktopSite)
                MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }
                    .invoke(app.uiCallbacks as MainActivity)
            }
            await("Rebuilt engine page did not load") { main { tab.latestStateCopy != null && tab.generation > 0 } }
            main { tab.session?.panZoomController?.scrollTo(ScreenLength.zero(), ScreenLength.fromPixels(700.0), PanZoomController.SCROLL_BEHAVIOR_AUTO) }
            await("Rebuilt position callback absent") {
                main { tab.session?.flushSessionState() }
                val scroll = (snapshot(tab)?.get("scrolldata") as? Map<*, *>)?.get("scroll") as? String
                scroll?.substringAfter(',')?.toIntOrNull()?.let { y -> y > 100 } == true
            }
            main { app.requestCheckpoint(tab) }
            await("Rebuilt session did not publish latest revision") { main { tab.checkpointRevision > first } }
            main {
                FlowlynxApp::class.java.getDeclaredMethod("evictVictimBounded", Tab::class.java)
                    .apply { isAccessible = true }.invoke(app, tab)
                app.persistMetadataSnapshot()
            }
            runBlocking { app.tabCoordinator.serialized { } }
            val row = runBlocking { app.metadataRepository!!.browserDao().getTab(tab.id.toString())!! }
            assertEquals(main { tab.checkpointRevision }, row.checkpointRevision)
            assertTrue(row.checkpointRevision >= 2)
            assertTrue(app.recoveryStorage!!.load(row.id, row.workspaceId, row.checkpointRevision) is RecoveryStorage.LoadResult.Hit)
            assertNull(main { tab.session })
            await("Selected durable owner pointer did not commit") {
                runBlocking { app.appPreferences!!.activeWorkspaceId.first() == row.workspaceId &&
                    app.appPreferences!!.activeTabId(row.workspaceId).first() == row.id }
            }
        }
    }

    @Test fun freshProcessRestoresLatestAuthenticatedRevisionOnly() {
        assertEquals("Requires actual force-stop between prepare and restart", ProcessStartup.State.NotStarted, app.startupState.value)
        val repository = requireNotNull(app.metadataRepository)
        val workspace = runBlocking { repository.listWorkspacesOrdered().last { it.name == controlName } }
        val rows = runBlocking { repository.listVisibleTabs(workspace.id) }
        val owner = rows.single { it.checkpointRevision > 0 }
        val expected = app.recoveryStorage!!.load(owner.id, workspace.id, owner.checkpointRevision) as RecoveryStorage.LoadResult.Hit
        val expectedRoot = RecoveryJson.parseObject(expected.sanitizedState)!!
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Fresh process did not recover") { app.isStartupReady }
            val tab = main { app.activeTab() }
            assertEquals(owner.id, tab.id.toString())
            assertEquals(owner.checkpointRevision, main { tab.checkpointRevision })
            assertEquals(0L, main { tab.generation })
            await("Restored engine did not reach latest current page") { main { tab.title == "Checkpoint /restart-b" } }
            await("Fresh engine callback missing") { main { tab.session?.flushSessionState() }; snapshot(tab) != null }
            val expectedScroll = (expectedRoot["scrolldata"] as? Map<*, *>)?.get("scroll")
            await("Fresh engine did not recover encrypted position") {
                main { tab.session?.flushSessionState() }
                (snapshot(tab)?.get("scrolldata") as? Map<*, *>)?.get("scroll") == expectedScroll
            }
            main { assertTrue(app.workspaces.flatMap { w -> w.tabs }.filter { it !== tab }.all { other -> other.session == null }) }
            assertTrue(app.recoveryStorage!!.load(owner.id, workspace.id, owner.checkpointRevision + 1) is RecoveryStorage.LoadResult.Miss)
        }
    }

    private val eligibleFixture get() = File(app.noBackupFilesDir, "eligible-search-restart-fixture.json")
    private val eligibleUrl get() = requireNotNull(InstrumentationRegistry.getArguments().getString("eligibleSearchUrl"))
        .also { require(RecoveryDestinationPolicy.eligibleSearch(it) == it) }
    private val eligibleTitle get() = requireNotNull(InstrumentationRegistry.getArguments().getString("eligibleSearchTitle"))
    private fun reportEligible(phase: String) = instrumentation.sendStatus(2, Bundle().apply {
        putString("eligible_phase", phase)
        putInt("process_pid", Process.myPid())
    })
    private fun currentSnapshotUrl(tab: Tab): String? {
        val history = snapshot(tab)?.get("history") as? Map<*, *> ?: return null
        val index = (history["index"] as? Number)?.toInt()?.minus(1) ?: return null
        val entries = history["entries"] as? List<*> ?: return null
        return (entries.getOrNull(index) as? Map<*, *>)?.get("url") as? String
    }

    /** Requires an isolated, trusted synthetic TLS fixture serving the real approved origin.
     * Arguments select a production-approved URL and a distinct controlled rendered title.
     * This test contains no policy override and never substitutes an engine error document.
     */
    @Test fun prepareEligibleSearchForActualProcessRestart() {
        val destination = eligibleUrl
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup failed") { app.isStartupReady }
            val workspace = main { app.createWorkspace("Eligible search restart control", "🌐") }
            val tab = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked(destination) }
            await("Controlled approved search content did not load") {
                main { tab.currentUrl == destination && tab.title == eligibleTitle && tab.previewDocumentReady && !tab.isOffline && !tab.loadFailed }
            }
            await("Engine snapshot does not identify the approved search document") {
                main { tab.session?.flushSessionState() }; currentSnapshotUrl(tab) == destination
            }
            val background = main { app.createTab() }
            val controlWorkspace = main { app.createWorkspace("Eligible search unaffected workspace", "🌐") }
            val control = main { app.createTab() }
            main { app.createPrivateWorkspace("Synthetic private search control"); app.createTab() }
            main { app.switchToWorkspace(app.workspaces.indexOf(workspace)); app.switchToTab(workspace.tabs.indexOf(tab)); app.persistMetadataSnapshot() }
            runBlocking { app.tabCoordinator.serialized { } }
            main { app.requestCheckpoint(tab) }
            await("Eligible checkpoint was not published") { main { tab.checkpointRevision > 0 } }
            val revision = main { tab.checkpointRevision }
            val loaded = app.recoveryStorage!!.load(tab.id.toString(), workspace.id.toString(), revision) as RecoveryStorage.LoadResult.Hit
            assertEquals(destination, loaded.recoveryUrl)
            assertEquals(com.flowlynx.browser.storage.SafeNavigationUrl.produce(destination), loaded.safeFallbackUrl)
            assertFalse(app.checkpointFile(tab.id).readText().contains(destination))
            await("Selected eligible owner pointers did not commit") {
                runBlocking { app.appPreferences!!.activeWorkspaceId.first() == workspace.id.toString() &&
                    app.appPreferences!!.activeTabId(workspace.id.toString()).first() == tab.id.toString() }
            }
            val rows = runBlocking { app.metadataRepository!!.listVisibleTabs(workspace.id.toString()) }
            assertEquals(listOf(tab.id.toString(), background.id.toString()), rows.map { row -> row.id })
            assertTrue(rows.all { row -> '?' !in row.safeUrl && '#' !in row.safeUrl })
            // Structural fixture only: full addresses, titles and private identities remain absent.
            eligibleFixture.writeText(JSONObject().put("pid", Process.myPid()).put("workspace", workspace.id.toString())
                .put("tab", tab.id.toString()).put("background", background.id.toString()).put("revision", revision)
                .put("controlWorkspace", controlWorkspace.id.toString()).put("controlTab", control.id.toString())
                .put("workspaceOrder", JSONArray(main { app.workspaces.filterNot { w -> w.isPrivate }.map { w -> w.id.toString() } })).toString())
            reportEligible("prepare")
        }
    }

    @Test fun freshProcessRestoresControlledEligibleSearchAndStandardStructure() {
        val destination = eligibleUrl
        assertEquals("Requires actual force-stop before verifier", ProcessStartup.State.NotStarted, app.startupState.value)
        val expected = JSONObject(eligibleFixture.readText())
        assertNotEquals("Prepare and verifier require different PIDs", expected.getInt("pid"), Process.myPid())
        val loaded = app.recoveryStorage!!.load(expected.getString("tab"), expected.getString("workspace"),
            expected.getLong("revision")) as RecoveryStorage.LoadResult.Hit
        assertEquals(destination, loaded.recoveryUrl)
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Fresh process did not recover") { app.isStartupReady }
            val tab = main { app.activeTab() }
            assertEquals(expected.getString("tab"), tab.id.toString())
            assertEquals(expected.getString("workspace"), main { app.activeWorkspace().id.toString() })
            await("Fresh engine did not render intended controlled search content") {
                main { tab.currentUrl == destination && tab.title == eligibleTitle && tab.previewDocumentReady &&
                    !tab.isOffline && !tab.loadFailed && tab.recoveryQuality == RecoveryQuality.CHECKPOINT }
            }
            await("Fresh engine snapshot does not identify the approved search destination") {
                main { tab.session?.flushSessionState() }; currentSnapshotUrl(tab) == destination
            }
            main {
                val order = expected.getJSONArray("workspaceOrder")
                assertEquals((0 until order.length()).map(order::getString), app.workspaces.map { w -> w.id.toString() })
                assertTrue(app.workspaces.none { w -> w.isPrivate })
                assertTrue(app.workspaces.flatMap { w -> w.tabs }.none { other -> other.isPrivate })
                assertEquals(listOf(expected.getString("tab"), expected.getString("background")), app.activeWorkspace().tabs.map { other -> other.id.toString() })
                assertEquals(listOf(expected.getString("controlTab")), app.workspaces.single { w -> w.id.toString() == expected.getString("controlWorkspace") }.tabs.map { other -> other.id.toString() })
                assertEquals(1, app.residentSessionCount())
                assertTrue(app.workspaces.flatMap { w -> w.tabs }.filter { other -> other !== tab }.all { other -> other.session == null })
                assertEquals(View.GONE, (app.uiCallbacks as MainActivity).findViewById<TextView>(R.id.recovery_status).visibility)
            }
            reportEligible("verify")
        }
    }

    private val excludedUrl get() = requireNotNull(InstrumentationRegistry.getArguments().getString("excludedSearchUrl"))
        .also { require(RecoveryDestinationPolicy.eligibleSearch(it) == null) }
    private val excludedTitle get() = requireNotNull(InstrumentationRegistry.getArguments().getString("excludedSearchTitle"))
    private val fallbackTitle get() = requireNotNull(InstrumentationRegistry.getArguments().getString("fallbackSearchTitle"))

    @Test fun prepareExcludedSearchForActualProcessRestart() {
        val destination = excludedUrl
        val fallback = requireNotNull(com.flowlynx.browser.storage.SafeNavigationUrl.produce(destination))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup failed") { app.isStartupReady }
            val workspace = main { app.createWorkspace("Excluded synthetic search", "🌐") }
            val tab = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked(destination) }
            await("Excluded controlled input did not render") {
                main { tab.currentUrl == destination && tab.title == excludedTitle && tab.previewDocumentReady && !tab.loadFailed && !tab.isOffline }
            }
            await("Excluded engine state missing") {
                main { tab.session?.flushSessionState() }; currentSnapshotUrl(tab) == destination
            }
            main { app.persistMetadataSnapshot(); app.requestCheckpoint(tab) }
            await("Reduced checkpoint not committed") { main { tab.checkpointRevision > 0 } }
            val revision = main { tab.checkpointRevision }
            val loaded = app.recoveryStorage!!.load(tab.id.toString(), workspace.id.toString(), revision) as RecoveryStorage.LoadResult.Hit
            assertEquals(fallback, loaded.recoveryUrl)
            assertFalse(loaded.sanitizedState.contains('?'))
            await("Excluded owner pointers missing") {
                runBlocking { app.appPreferences!!.activeWorkspaceId.first() == workspace.id.toString() &&
                    app.appPreferences!!.activeTabId(workspace.id.toString()).first() == tab.id.toString() }
            }
            eligibleFixture.writeText(JSONObject().put("pid", Process.myPid()).put("workspace", workspace.id.toString())
                .put("tab", tab.id.toString()).put("revision", revision).toString())
            reportEligible("excluded_prepare")
        }
    }

    @Test fun freshProcessRestoresQueryFreeFallbackForExcludedSearch() {
        val fallback = requireNotNull(com.flowlynx.browser.storage.SafeNavigationUrl.produce(excludedUrl))
        assertEquals(ProcessStartup.State.NotStarted, app.startupState.value)
        val expected = JSONObject(eligibleFixture.readText())
        assertNotEquals(expected.getInt("pid"), Process.myPid())
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Fresh process not ready") { app.isStartupReady }
            val tab = main { app.activeTab() }
            assertEquals(expected.getString("tab"), tab.id.toString())
            assertEquals(expected.getString("workspace"), main { app.activeWorkspace().id.toString() })
            await("Reduced destination did not render fallback content") {
                main { tab.currentUrl == fallback && tab.title == fallbackTitle && tab.previewDocumentReady && !tab.isOffline && !tab.loadFailed }
            }
            await("Fallback engine URL still contains excluded query") {
                main { tab.session?.flushSessionState() }; currentSnapshotUrl(tab) == fallback
            }
            main {
                assertEquals(1, app.residentSessionCount())
                assertTrue(app.workspaces.none { it.isPrivate })
                assertEquals(View.GONE, (app.uiCallbacks as MainActivity).findViewById<TextView>(R.id.recovery_status).visibility)
            }
            reportEligible("excluded_verify")
        }
    }

    @Test fun actualSqlite8to9PreservesExistingMetadataAndDefaultsAuthority() {
        val context = instrumentation.targetContext
        val name = "checkpoint-migration-test.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, BrowserDatabase::class.java, name)
            .addMigrations(*BrowserDatabase.MIGRATIONS.toTypedArray()).build()
        val original = open()
        runBlocking {
            original.browserDao().upsertWorkspace(WorkspaceEntity("ws", "Migration", "🌐", "system", 0, 1, 1))
            original.browserDao().upsertTab(TabEntity("tab", "ws", 0, "https://example.com/page", "example.com", 1, 2, 3,
                sharedPinned = true, desktopSite = true))
        }
        original.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { sqlite ->
            sqlite.execSQL("ALTER TABLE tabs DROP COLUMN checkpoint_revision")
            sqlite.execSQL("ALTER TABLE tabs DROP COLUMN checkpoint_sequence")
            sqlite.version = 8
        }
        val migrated = open()
        try {
            val row = runBlocking { migrated.browserDao().getTab("tab")!! }
            assertEquals("https://example.com/page", row.safeUrl)
            assertTrue(row.sharedPinned && row.desktopSite)
            assertEquals(0L, row.checkpointRevision)
            assertEquals(0L, row.checkpointSequence)
            assertEquals(9, migrated.openHelper.readableDatabase.version)
        } finally { migrated.close(); context.deleteDatabase(name) }
    }
}
