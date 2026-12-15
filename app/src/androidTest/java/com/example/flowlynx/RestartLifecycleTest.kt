package com.example.flowlynx

import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.recovery.RecoveryDestinationPolicy
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.tabs.Tab
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Synthetic-only, real production repositories/crypto. The host owns lifecycle transitions.
 * Handoffs contain standard structural identities only; private identities and addresses stay in RAM.
 */
@RunWith(AndroidJUnit4::class)
class RestartLifecycleTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val args get() = InstrumentationRegistry.getArguments()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp
    private val nonce get() = requireNotNull(args.getString("lifecycleNonce"))
    private val mode get() = requireNotNull(args.getString("lifecycleMode"))
    private val base get() = requireNotNull(args.getString("checkpointBaseUrl"))
    private val fixture get() = File(app.noBackupFilesDir, "restart-lifecycle-fixture.json")
    private val signal get() = File(app.noBackupFilesDir, "restart-lifecycle-continue")
    private val lifecycleState get() = File(app.noBackupFilesDir, "restart-lifecycle-state.json")
    private fun <T> main(block: () -> T): T {
        var value: T? = null
        instrumentation.runOnMainSync { value = block() }
        @Suppress("UNCHECKED_CAST") return value as T
    }
    private fun await(message: String, timeout: Long = 25_000, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return
            SystemClock.sleep(25)
        }
        assertTrue(message, predicate())
    }
    private fun drain() = runBlocking { withTimeout(30_000) {
        main { FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
            .apply { isAccessible = true }.get(app) as? Job }?.join()
        app.tabCoordinator.serialized { }
    } }
    private fun report(phase: String) = instrumentation.sendStatus(2, Bundle().apply {
        putString("lifecycle_phase", phase); putString("lifecycle_nonce", nonce)
        putInt("process_pid", Process.myPid())
    })
    private fun navigate(tab: Tab, url: String, title: String) {
        main { (app.uiCallbacks as MainActivity).onGoCLicked(url) }
        await("Controlled content did not render") { main {
            tab.currentUrl == url && tab.title == title && tab.previewDocumentReady && !tab.loadFailed && !tab.isOffline
        } }
        if (!tab.isPrivate) await("Real engine state missing") { main { tab.session?.flushSessionState(); tab.latestStateCopy != null } }
    }
    private fun checkpoint(tab: Tab) {
        main { app.persistMetadataSnapshot() }; drain()
        val before = main { tab.checkpointRevision }
        val expected = main { requireNotNull(RecoveryDestinationPolicy.produce(tab.currentUrl)) }
        main { app.requestCheckpoint(tab) }
        await("This save did not publish a newer checkpoint") { main { tab.checkpointRevision > before } }
        drain()
        val row = runBlocking { app.metadataRepository!!.browserDao().getTab(tab.id.toString())!! }
        assertTrue("Advertised revision did not advance", row.checkpointRevision > before)
        assertEquals(main { tab.checkpointRevision }, row.checkpointRevision)
        val loaded = app.recoveryStorage!!.load(row.id, row.workspaceId, row.checkpointRevision)
        assertTrue("Published checkpoint was not authenticated", loaded is RecoveryStorage.LoadResult.Hit)
        assertEquals("Published checkpoint belongs to a different destination", expected, (loaded as RecoveryStorage.LoadResult.Hit).recoveryUrl)
    }
    private fun assertNoBanner() = main {
        assertEquals(View.GONE, (app.uiCallbacks as MainActivity).findViewById<TextView>(R.id.recovery_status).visibility)
    }
    private fun readFixture(): JSONObject = JSONObject(fixture.readText()).also {
        assertEquals("Stale handoff nonce", nonce, it.getString("nonce"))
        assertEquals("Wrong scenario handoff", mode, it.getString("mode"))
    }

    /** Remains live until the host either resumes the same process or deliberately terminates it.
     * Termination is a host outcome, never an ordinary passing instrumentation test.
     */
    @Test fun prepareLiveLifecycle() {
        signal.delete()
        lifecycleState.delete()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        await("Startup failed") { app.isStartupReady }
        val owner = main { app.createWorkspace("Lifecycle synthetic owner", "🌐") }
        val tab = main { app.createTab() }
        val liveUrl = if (mode == "home" || mode == "recents") "$base/selected?q=synthetic%20warm#ram" else "$base/selected"
        val liveTitle = if ('?' in liveUrl) "Lifecycle live /selected" else "Lifecycle /selected"
        navigate(tab, liveUrl, liveTitle)
        checkpoint(tab)
        val background = main { app.createTab() }
        val victim = main { app.createTab() }
        navigate(victim, "$base/removed", "Lifecycle /removed")
        checkpoint(victim)
        val controlOwner = main { app.createWorkspace("Lifecycle unaffected control", "🌐") }
        val control = main { app.createTab() }
        navigate(control, "$base/control", "Lifecycle /control")
        checkpoint(control)
        val privateOwner = main { app.createPrivateWorkspace("Synthetic RAM control") }
        val privateTab = main { app.createTab() }
        val privateUrl = "$base/private-ram?q=synthetic%20private#ram"
        val privateTitle = "Lifecycle live /private-ram"
        navigate(privateTab, privateUrl, privateTitle)
        main {
            app.switchToWorkspace(app.workspaces.indexOf(owner))
            app.switchToTab(owner.tabs.indexOf(tab))
        }
        // Setup spans more than the resident limit. Re-establish the live RAM
        // document after selecting it, before measuring a warm transition.
        if (main { tab.currentUrl != liveUrl }) {
            navigate(tab, liveUrl, liveTitle)
            checkpoint(tab)
        }
        await("Selected page lost during setup") { main { tab.title == liveTitle && tab.session != null } }
        // Record the final live session after the bounded resident policy has settled.
        val liveSession = main { tab.session }
        fun assertPrivateExcluded() {
            runBlocking {
                val dao = app.metadataRepository!!.browserDao()
                assertTrue("Private workspace entered metadata", dao.getWorkspace(privateOwner.id.toString()) == null)
                assertTrue("Private tab entered metadata", dao.getTab(privateTab.id.toString()) == null)
                assertTrue("Private selection entered preferences", app.appPreferences!!.activeWorkspaceId.first() != privateOwner.id.toString())
                assertTrue("Private tab pointer entered preferences", app.appPreferences!!.activeTabId(privateOwner.id.toString()).first() == null)
                assertTrue("Private pending marker persisted", app.metadataRepository!!.listAllPendingDismisses().none { it.id == privateTab.id.toString() || it.workspaceId == privateOwner.id.toString() })
                assertTrue("Private deletion marker persisted", dao.listAllDeletionMarkers().none { it.id == privateTab.id.toString() || it.workspaceId == privateOwner.id.toString() })
            }
            assertFalse("Private checkpoint was persisted", app.checkpointFile(privateTab.id).exists())
            assertFalse("Private temporary checkpoint was persisted", File(app.sessionsDir(), "${privateTab.id}.state.tmp").exists())
        }
        assertPrivateExcluded()
        main { app.persistMetadataSnapshot() }; drain()
        await("Selected pointers missing") { runBlocking {
            app.appPreferences!!.activeWorkspaceId.first() == owner.id.toString() &&
                app.appPreferences!!.activeTabId(owner.id.toString()).first() == tab.id.toString()
        } }
        val standardOrder = main { app.workspaces.filterNot { it.isPrivate }.map { it.id.toString() } }
        val standardSelections = main { app.workspaces.filterNot { it.isPrivate }.associate { it.id.toString() to it.activeTabOrNull()?.id?.toString() } }
        val record = JSONObject().put("nonce", nonce).put("mode", mode).put("pid", Process.myPid())
            .put("workspace", owner.id.toString()).put("tab", tab.id.toString())
            .put("background", background.id.toString()).put("victim", victim.id.toString())
            .put("controlWorkspace", controlOwner.id.toString()).put("controlTab", control.id.toString())
            .put("revision", main { tab.checkpointRevision })
            .put("workspaceOrder", JSONArray(standardOrder))
            .put("workspaceSelections", JSONObject().also { selections -> standardSelections.forEach { (id, selected) -> selections.put(id, selected ?: JSONObject.NULL) } })
        if (mode in listOf("permanent", "expired", "undo")) {
            main { app.closeTab(owner.tabs.indexOf(victim)) }
            if (mode == "permanent") main { app.commitPendingDismissals() }
            if (mode == "expired") await("Real dismissal timer did not expire", 10_000) { main { app.pendingDismissCount() == 0 } }
            drain()
            if (mode == "undo") {
                assertTrue(main { victim.pendingDismiss && app.pendingDismissCount() == 1 })
                assertTrue(runBlocking { app.metadataRepository!!.listAllPendingDismisses().any { it.id == victim.id.toString() } })
            } else {
                assertNull(runBlocking { app.metadataRepository!!.browserDao().getTab(victim.id.toString()) })
                assertFalse(app.checkpointFile(victim.id).exists())
            }
        }
        if (mode == "interrupted") {
            val entered = AtomicBoolean()
            app.checkpointAuthorityBoundary = { entered.set(true); awaitCancellation() }
            main { app.requestCheckpoint(tab) }
            await("Publication boundary not reached") { entered.get() }
            navigate(tab, "$base/uncommitted", "Lifecycle /uncommitted")
            val row = runBlocking { app.metadataRepository!!.browserDao().getTab(tab.id.toString())!! }
            assertEquals("Prior destination must still be the committed authority", "$base/selected", row.safeUrl)
            assertEquals(record.getLong("revision"), row.checkpointRevision)
        }
        if (mode == "home") {
            scenario.recreate()
            main {
                assertSame(liveSession, tab.session)
                assertEquals(liveUrl, tab.currentUrl)
                assertTrue(privateOwner in app.workspaces && privateTab in privateOwner.tabs)
            }
            assertNoBanner()
        }
        if (mode == "undo") record.put("undoDeadlineElapsedRealtime", main { app.pendingExpiryUptime() })
        fixture.writeText(record.put("ready", true).put("readyElapsedRealtime", SystemClock.elapsedRealtime()).toString())
        assertTrue("Private identity entered the handoff", !fixture.readText().contains(privateOwner.id.toString()) && !fixture.readText().contains(privateTab.id.toString()))
        report("ready")
        fun atStage(stage: Stage) = main { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage).any { it is MainActivity && (stage != Stage.RESUMED || it === app.uiCallbacks) } }
        fun recordStage(phase: String) {
            lifecycleState.writeText(JSONObject().put("nonce", nonce).put("mode", mode).put("pid", Process.myPid())
                .put("phase", phase).put("elapsedRealtime", SystemClock.elapsedRealtime()).toString())
            report(phase)
        }
        if (mode == "home") {
            await("HOME never stopped the Activity", 40_000) { atStage(Stage.STOPPED) }
            recordStage("stopped")
            await("Host relaunch never resumed the Activity", 40_000) { atStage(Stage.RESUMED) }
            recordStage("resumed")
        }
        await("Host must resume or terminate at the ready barrier", 90_000) { signal.exists() && signal.readText() == nonce }
        assertTrue("Only warm scenarios may continue", mode == "home" || mode == "recents")
        await("Warm assertions require a resumed Activity") { atStage(Stage.RESUMED) }
        main {
            assertEquals(record.getInt("pid"), Process.myPid())
            assertSame(liveSession, tab.session)
            assertSame(tab, app.activeTab())
            assertEquals(liveUrl, tab.currentUrl)
            assertTrue(privateOwner in app.workspaces && privateTab in privateOwner.tabs)
            assertEquals(standardOrder, app.workspaces.filterNot { it.isPrivate }.map { it.id.toString() })
            assertEquals(standardSelections, app.workspaces.filterNot { it.isPrivate }.associate { it.id.toString() to it.activeTabOrNull()?.id?.toString() })
            assertEquals(privateUrl, privateTab.currentUrl)
            assertEquals(privateTitle, privateTab.title)
            assertTrue(privateTab.previewDocumentReady && !privateTab.isOffline && !privateTab.loadFailed)
            assertEquals(listOf(tab.id, background.id, victim.id), owner.tabs.map { it.id })
            assertEquals(listOf(control.id), controlOwner.tabs.map { it.id })
        }
        await("Warm resumed fixture content lost") { main { tab.title == liveTitle && tab.previewDocumentReady && !tab.loadFailed && !tab.isOffline } }
        assertPrivateExcluded()
        assertNoBanner()
        report("warm_verified")
        scenario.close()
    }

    @Test fun verifyColdLifecycle() {
        assertEquals("Fresh process required", ProcessStartup.State.NotStarted, app.startupState.value)
        val record = readFixture()
        assertNotEquals("Actual process death required", record.getInt("pid"), Process.myPid())
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Cold startup failed") { app.isStartupReady }
            val tab = main { app.activeTab() }
            main {
                assertEquals(record.getString("workspace"), app.activeWorkspace().id.toString())
                assertEquals(record.getString("tab"), tab.id.toString())
                val order = record.getJSONArray("workspaceOrder")
                assertEquals((0 until order.length()).map(order::getString), app.workspaces.map { it.id.toString() })
                val tabs = mutableListOf(record.getString("tab"), record.getString("background"))
                if (mode !in listOf("permanent", "expired", "undo")) tabs.add(record.getString("victim"))
                assertEquals(tabs, app.activeWorkspace().tabs.map { it.id.toString() })
                assertTrue(app.workspaces.none { it.isPrivate } && app.workspaces.flatMap { it.tabs }.none { it.isPrivate })
                assertEquals(1, app.residentSessionCount())
                assertTrue(app.workspaces.flatMap { it.tabs }.filter { it !== tab }.all { it.session == null })
            }
            await("Cold process did not render the committed controlled page") { main {
                tab.currentUrl == "$base/selected" && tab.title == "Lifecycle /selected" &&
                    tab.previewDocumentReady && !tab.loadFailed && !tab.isOffline
            } }
            assertNoBanner()
            if (mode in listOf("permanent", "expired", "undo")) {
                val removed = record.getString("victim")
                assertNull(runBlocking { app.metadataRepository!!.browserDao().getTab(removed) })
                assertTrue(runBlocking { app.metadataRepository!!.listAllPendingDismisses().isEmpty() })
                assertFalse(app.recoveryStorage!!.stateFile(removed).exists())
                assertFalse(File(app.recoveryStorage!!.dir(), "$removed.state.tmp").exists())
            }
            main { app.switchToWorkspace(app.workspaces.indexOfFirst { it.id.toString() == record.getString("controlWorkspace") }) }
            await("Unaffected workspace did not recover controlled content") { main {
                val control = app.activeTab()
                control.id.toString() == record.getString("controlTab") && control.currentUrl == "$base/control" && control.title == "Lifecycle /control" &&
                    control.previewDocumentReady && !control.loadFailed && !control.isOffline
            } }
            report("cold_verified")
        }
    }

    @Test fun prepareSelectedSearchCheckpointFault() {
        val destination = requireNotNull(args.getString("eligibleSearchUrl"))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup failed") { app.isStartupReady }
            val owner = main { app.createWorkspace("Synthetic selected checkpoint fault", "🌐") }
            val tab = main { app.createTab() }
            navigate(tab, destination, requireNotNull(args.getString("eligibleSearchTitle")))
            checkpoint(tab)
            val hit = app.recoveryStorage!!.load(tab.id.toString(), owner.id.toString(), main { tab.checkpointRevision }) as RecoveryStorage.LoadResult.Hit
            assertEquals(destination, hit.recoveryUrl)
            fixture.writeText(JSONObject().put("nonce", nonce).put("mode", mode).put("pid", Process.myPid())
                .put("workspace", owner.id.toString()).put("tab", tab.id.toString()).put("revision", main { tab.checkpointRevision }).toString())
            report("fault_prepared")
        }
    }

    @Test fun verifySelectedSearchCheckpointFault() {
        assertEquals(ProcessStartup.State.NotStarted, app.startupState.value)
        val record = readFixture()
        assertNotEquals(record.getInt("pid"), Process.myPid())
        val fallback = requireNotNull(SafeNavigationUrl.produce(requireNotNull(args.getString("eligibleSearchUrl"))))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Fresh fault startup failed") { app.isStartupReady }
            val tab = main { app.activeTab() }
            assertEquals(record.getString("tab"), tab.id.toString())
            assertEquals(record.getString("workspace"), main { app.activeWorkspace().id.toString() })
            await("Fresh engine did not render distinct query-free fallback") { main {
                tab.currentUrl == fallback && tab.title == args.getString("fallbackSearchTitle") &&
                    tab.previewDocumentReady && !tab.loadFailed && !tab.isOffline
            } }
            assertNoBanner()
            main { assertEquals(1, app.residentSessionCount()); assertTrue(app.workspaces.none { it.isPrivate }) }
            report("fault_verified")
        }
    }
}
