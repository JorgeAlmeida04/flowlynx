package com.example.flowlynx

import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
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
            main { app.createWorkspace(controlName, "🌐") }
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
