package com.example.flowlynx

import android.os.SystemClock
import android.graphics.Matrix
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.browser.recovery.RecoveryJson
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.tabs.Tab
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.PanZoomController
import org.mozilla.geckoview.ScreenLength
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Real engine callbacks, encrypted publication and the production bounded suspension path. */
@RunWith(AndroidJUnit4::class)
class RecoveryHandoffTest {
    private var heldRelease: CompletableDeferred<Unit>? = null
    @After fun releaseTestBoundary() {
        heldRelease?.complete(Unit)
        app.checkpointRestoreBoundary = null
        app.checkpointAuthorityBoundary = null
    }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp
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
    private class Pages : AutoCloseable {
        private val server = ServerSocket(0)
        val base = "http://127.0.0.1:${server.localPort}"
        @Volatile var scale = 1.5
        @Volatile var lastBScale: Double? = null
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                try { server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine()?.split(' ')?.getOrNull(1)?.substringBefore('?') ?: "/"
                    while (!reader.readLine().isNullOrEmpty()) { }
                    // A fixed wide layout establishes nondefault real engine resolution without synthetic state.
                    if (path == "/b") lastBScale = scale
                    val body = """<html><head><meta name='viewport' content='width=device-width, initial-scale=$scale'><title>Checkpoint $path</title></head><body style='height:6000px'>Page $path<input value='synthetic form'></body></html>""".toByteArray()
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nCache-Control: no-store\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(body); out.flush()
                } } catch (_: Exception) { if (server.isClosed) break }
            }
        }
        override fun close() { server.close(); worker.join(1000) }
    }
    private fun suspend(tab: Tab) {
        main {
            FlowlynxApp::class.java.getDeclaredMethod("evictVictimBounded", Tab::class.java)
                .apply { isAccessible = true }.invoke(app, tab)
        }
        assertNull(main { tab.session })
    }
    private fun select(tab: Tab) = main {
        val workspace = app.workspaces.indexOfFirst { w -> tab in w.tabs }
        if (workspace != app.workspaceIndex) app.switchToWorkspace(workspace)
        app.switchToTab(app.activeWorkspace().tabs.indexOf(tab))
        val activity = app.uiCallbacks as? MainActivity
        if (activity != null) MainActivity::class.java.getDeclaredMethod("attachActiveSession")
            .apply { isAccessible = true }.invoke(activity)
    }
    private fun zoom(tab: Tab): Double? = main {
        val session = tab.session ?: return@main null
        val matrix = Matrix()
        session.getClientToSurfaceMatrix(matrix)
        val values = FloatArray(9)
        matrix.getValues(values)
        (values[Matrix.MSCALE_X] / instrumentation.targetContext.resources.displayMetrics.density).toDouble()
    }
    private fun snapshot(tab: Tab): Map<String, Any?>? = main { tab.latestStateCopy?.let(RecoveryJson::parseObject) }
    private fun current(tab: Tab, path: String) = main { tab.currentUrl.substringBefore('?').endsWith(path) && tab.title == "Checkpoint $path" }
    private fun scroll(tab: Tab): String? = (snapshot(tab)?.get("scrolldata") as? Map<*, *>)?.get("scroll") as? String
    private fun checkpoint(tab: Tab): Long {
        val before = main { tab.checkpointRevision }
        main { app.requestCheckpoint(tab) }
        try {
            await("Encrypted checkpoint did not publish durable revision") { main { tab.checkpointRevision > before } }
        } catch (failure: AssertionError) {
            val row = runBlocking { app.metadataRepository!!.browserDao().getTab(tab.id.toString()) }
            val result = main { com.flowlynx.browser.recovery.SessionCheckpointSanitizer.sanitize(
                tab.latestStateCopy, tab.id.toString(), app.activeWorkspace().id.toString(), tab.generation,
                app.engineBuild, false) }
            val verdict = if (result is com.flowlynx.browser.recovery.SessionCheckpointSanitizer.Result.ReloadOnly) result.reason else "allowed"
            throw AssertionError("Checkpoint failed: sanitizer=$verdict Room=${row?.checkpointRevision}/${row?.checkpointSequence} RAM=${main { tab.checkpointRevision }}", failure)
        }
        return main { tab.checkpointRevision }
    }
    private fun prepare(pages: Pages): Tab {
        main { app.createWorkspace("Engine checkpoint control", "🌐") }
        val tab = main { app.activeTab() }
        main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/a?discard=synthetic#fragment") }
        await("Real first page did not load") { current(tab, "/a") }
        main { requireNotNull(tab.session).loadUri("data:text/html,<title>Unsafe history control</title>") }
        await("Unsafe history control did not load") { main { tab.currentUrl.startsWith("data:") } }
        main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/b") }
        await("Real second page did not load") { current(tab, "/b") }
        main { requireNotNull(tab.session).flushSessionState() }
        await("Nested real history callback missing") {
            val h = snapshot(tab)?.get("history") as? Map<*, *>
            (h?.get("entries") as? List<*>)?.size == 3
        }
        main { requireNotNull(tab.session).panZoomController.scrollTo(ScreenLength.zero(), ScreenLength.fromPixels(700.0), PanZoomController.SCROLL_BEHAVIOR_AUTO) }
        await("Real scroll callback missing") {
            main { tab.session?.flushSessionState() }
            scroll(tab)?.substringAfter(',')?.toIntOrNull()?.let { it > 100 } == true
        }
        return tab
    }

    @Test fun encryptedSuspensionRestoresRealHistoryAndScroll() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            val oldSession = main { requireNotNull(tab.session) }
            val oldDelegate = main { requireNotNull(oldSession.progressDelegate) }
            val oldState = main { GeckoSession.SessionState.fromString(requireNotNull(tab.latestStateCopy))!! }
            val expectedScroll = scroll(tab)
            val firstRevision = checkpoint(tab)
            val stored = app.recoveryStorage!!.load(tab.id.toString(), main { app.activeWorkspace().id.toString() }, firstRevision)
            assertTrue(stored is RecoveryStorage.LoadResult.Hit)
            val state = (stored as RecoveryStorage.LoadResult.Hit).sanitizedState
            assertFalse(state.contains("synthetic")); assertFalse(state.contains("formdata")); assertFalse(state.contains("data:"))
            assertFalse(app.checkpointFile(tab.id).readText().contains(pages.base))
            val shown = main { app.historyEntriesFor(tab.id) }
            assertEquals(listOf(0, 2), shown.entries.map { row -> row.engineIndex })
            main { app.goToHistoryIndex(tab.id, shown, 0) }
            await("Original offset did not reach first eligible page") { current(tab, "/a") }
            main { app.goToHistoryIndex(tab.id, shown.copy(currentEngineOffset = 0), 1) }
            await("Original offset did not cross hidden row to intended page") { current(tab, "/b") }
            main { oldSession.panZoomController.scrollTo(ScreenLength.zero(), ScreenLength.fromPixels(700.0), PanZoomController.SCROLL_BEHAVIOR_AUTO) }
            await("Position was not updated before suspension") { main { oldSession.flushSessionState() }; scroll(tab) == expectedScroll }
            main { app.createTab() } // Production eviction targets a background owner.
            suspend(tab)
            await("Bounded eviction writer did not publish") { main { tab.checkpointRevision > firstRevision } }
            assertFalse(main { oldSession.isOpen })
            // A delayed engine callback from the retired native session cannot restore RAM snapshots.
            main { oldDelegate.onSessionStateChange(oldSession, oldState) }
            assertNull(main { tab.latestStateCopy })
            select(tab)
            await("Restored engine did not navigate to original current page") { current(tab, "/b") && main { tab.session !== oldSession } }
            await("Real restored history was not rebuilt") { main { tab.session?.flushSessionState() }; main { app.historyEntriesFor(tab.id).entries.size == 2 } }
            await("Real engine did not restore document scroll") { main { tab.session?.flushSessionState() }; scroll(tab) == expectedScroll }
            assertEquals(RecoveryQuality.CHECKPOINT, main { tab.recoveryQuality })
        } }
    }

    @Test fun encryptedSuspensionRecoversObservedNondefaultZoom() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            val expectedZoom = requireNotNull(zoom(tab))
            assertTrue("Control requires observed nondefault Gecko zoom", kotlin.math.abs(expectedZoom - 1.0) > 0.1)
            checkpoint(tab)
            val revision = main { tab.checkpointRevision }
            val stored = app.recoveryStorage!!.load(tab.id.toString(), main { app.activeWorkspace().id.toString() }, revision) as RecoveryStorage.LoadResult.Hit
            val storedZoom = (RecoveryJson.parseObject(stored.sanitizedState)?.get("scrolldata") as? Map<*, *>)?.get("zoom")
            main { app.createTab() }
            suspend(tab)
            await("Eviction checkpoint did not publish") { main { tab.checkpointRevision > revision } }
            // A default reload now resolves to 1.0, so only recovered state can satisfy this assertion.
            pages.scale = 1.0
            select(tab)
            await("Restore did not fetch the uncached default-scale control") { pages.lastBScale == 1.0 }
            await("Restored real page did not load") { snapshot(tab) != null && current(tab, "/b") }
            SystemClock.sleep(500)
            val restoredZoom = requireNotNull(zoom(tab))
            assertNotNull("Pinned callback omitted observed zoom $expectedZoom; after uncached restore $restoredZoom; recovery cannot be certified", storedZoom)
            assertEquals("Pinned engine did not recover encrypted nondefault zoom", expectedZoom, restoredZoom, 0.05)
        } }
    }

    @Test fun delayedRestoreSettlesBackgroundOwnerAndDropsRetiredOwnership() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            checkpoint(tab)
            suspend(tab)
            await("Eviction checkpoint did not settle") { main { tab.recoveryQuality == RecoveryQuality.CHECKPOINT } }
            val control = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/control") }
            await("Unaffected foreground control did not load") { current(control, "/control") }
            for (miss in listOf(false, true)) {
                val entered = AtomicBoolean()
                val release = CompletableDeferred<Unit>().also { heldRelease = it }
                app.checkpointRestoreBoundary = { entered.set(true); release.await() }
                if (miss) app.checkpointFile(tab.id).writeText("corrupt test envelope")
                select(tab)
                await("Restore did not reach delayed boundary") { entered.get() }
                select(control)
                val events = mutableListOf<String?>()
                val priorUi = main { app.uiCallbacks }
                main { app.uiCallbacks = object : FlowlynxApp.UiCallbacks by requireNotNull(priorUi) {
                    override fun onRecoveryLoading(text: String?) { events.add(text) }
                    override fun onEmptyRecoveryChanged(show: Boolean) { events.add("empty:$show") }
                } }
                release.complete(Unit)
                await("Owning background tab did not settle") { current(tab, "/b") && snapshot(tab) != null }
                SystemClock.sleep(300)
                main { assertSame(control, app.activeTab()); assertTrue("Background restore changed foreground chrome", events.isEmpty()); app.uiCallbacks = priorUi }
                app.checkpointRestoreBoundary = null
                suspend(tab)
                // Drain its writer before the next restore.
                runBlocking { app.tabCoordinator.serialized { } }
            }
            val entered = AtomicBoolean()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointRestoreBoundary = { entered.set(true); release.await() }
            select(tab)
            await("Retirement control did not reach boundary") { entered.get() }
            val old = main { requireNotNull(tab.session) }
            main { app.closeTab(app.activeWorkspace().tabs.indexOf(tab)); app.commitPendingDismissals() }
            release.complete(Unit)
            runBlocking { app.tabCoordinator.serialized { } }
            SystemClock.sleep(500)
            assertFalse(main { old.isOpen })
            assertFalse(main { app.workspaces.flatMap { w -> w.tabs }.any { it.id == tab.id } })
            assertFalse(app.checkpointFile(tab.id).exists())
            assertTrue(main { control.session?.isOpen == true })
            app.checkpointRestoreBoundary = null
        } }
    }
    @Test fun delayedResultCannotReviveMovedPurgedDismissedOrReplacedOwners() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            for (retirement in listOf("move", "purge", "dismiss", "replace")) {
                val tab = prepare(pages)
                checkpoint(tab)
                val originalWorkspace = main { app.activeWorkspace() }
                val revision = main { tab.checkpointRevision }
                suspend(tab)
                await("Eviction writer missing for $retirement") { main { tab.checkpointRevision > revision } }
                val controlWorkspace = main { app.createWorkspace("Unaffected $retirement", "🌐") }
                val control = main { app.activeTab() }
                main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/control") }
                await("Unaffected $retirement control did not load") { current(control, "/control") }
                val controlSession = main { requireNotNull(control.session) }
                val entered = AtomicBoolean()
                val release = CompletableDeferred<Unit>().also { heldRelease = it }
                app.checkpointRestoreBoundary = { entered.set(true); release.await() }
                try {
                    select(tab)
                    await("Restore did not reach delayed $retirement boundary") { entered.get() }
                    val old = main { requireNotNull(tab.session) }
                    when (retirement) {
                        "move" -> runBlocking { withContext(Dispatchers.Main) {
                            assertTrue(app.moveOneTabToWorkspace(tab.id, app.workspaces.indexOf(controlWorkspace)))
                        } }
                        "purge" -> main { app.clearBrowsingData(setOf(com.flowlynx.browser.storage.BrowsingDataPurge.Category.HISTORY),
                            com.flowlynx.browser.storage.BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) }
                        "dismiss" -> main { app.closeTab(originalWorkspace.tabs.indexOf(tab)) }
                        "replace" -> main { app.setTabDesktopSite(tab, !tab.desktopSite) }
                    }
                    select(control)
                    release.complete(Unit)
                    runBlocking { app.tabCoordinator.serialized { } }
                    SystemClock.sleep(500)
                    main {
                        assertSame("Unaffected $retirement session changed", controlSession, control.session)
                        assertTrue(controlSession.isOpen)
                        assertSame(control, app.activeTab())
                        when (retirement) {
                            "move" -> assertFalse(app.workspaces.flatMap { w -> w.tabs }.any { it.id == tab.id })
                            "purge" -> { assertNull(tab.session); assertNull(tab.latestStateCopy); assertEquals("", tab.currentUrl) }
                            "dismiss" -> { assertTrue(tab.pendingDismiss); assertNull(tab.latestStateCopy) }
                            "replace" -> { assertNotSame(old, tab.session); assertFalse(old.isOpen) }
                        }
                    }
                    if (retirement == "move" || retirement == "purge") {
                        await("Retired $retirement ciphertext reappeared") { !app.checkpointFile(tab.id).exists() }
                    }
                    if (retirement == "dismiss") main { app.commitPendingDismissals() }
                } finally { release.complete(Unit); app.checkpointRestoreBoundary = null }
            }
        } }
    }

    @Test fun explicitNavigationSupersedesDelayedRestoreOnSameSession() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            checkpoint(tab)
            main { app.createTab() }
            suspend(tab)
            val entered = AtomicBoolean()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointRestoreBoundary = { entered.set(true); release.await() }
            select(tab)
            await("Restore did not reach URL input boundary") { entered.get() }
            val session = main { requireNotNull(tab.session) }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/control") }
            await("URL input did not navigate while recovery was pending") { current(tab, "/control") }
            release.complete(Unit)
            runBlocking { app.tabCoordinator.serialized { } }
            SystemClock.sleep(500)
            assertTrue("Delayed checkpoint overwrote explicit navigation", current(tab, "/control"))
            assertSame(session, main { tab.session })
            assertTrue(main { session.isOpen })
        } }
    }

    @Test fun failedAuthorityPublicationRetainsPriorAndSupersededReplayReloads() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            checkpoint(tab)
            val owner = main { app.activeWorkspace().id.toString() }
            val priorFile = app.checkpointFile(tab.id).readBytes()
            for (writer in listOf("normal", "eviction")) {
                val before = main { tab.checkpointRevision }
                val interrupted = AtomicBoolean()
                app.checkpointAuthorityBoundary = { interrupted.set(true); error("injected authority failure") }
                if (writer == "normal") main { app.requestCheckpoint(tab) }
                else { main { app.createTab() }; suspend(tab) }
                await("$writer writer did not reach file/authority failure point") { interrupted.get() }
                runBlocking { app.tabCoordinator.serialized { } }
                val row = runBlocking { app.metadataRepository!!.browserDao().getTab(tab.id.toString())!! }
                assertEquals("Failed publication advertised a candidate", before, row.checkpointRevision)
                assertTrue(row.checkpointSequence > before)
                assertEquals(before, main { tab.checkpointRevision })
                assertTrue("Prior advertised ciphertext lost after $writer publication failure",
                    app.recoveryStorage!!.load(tab.id.toString(), owner, before) is RecoveryStorage.LoadResult.Hit)
                app.checkpointAuthorityBoundary = null
                if (writer == "eviction") {
                    select(tab)
                    await("Prior revision did not recover after failed authority publication") {
                        main { tab.session?.flushSessionState() }; snapshot(tab) != null && current(tab, "/b")
                    }
                }
                checkpoint(tab)
            }
            val control = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/control") }
            await("Replay control page did not load") { current(control, "/control") }
            val revision = main { tab.checkpointRevision }
            suspend(tab)
            await("Replay setup suspension did not settle") { main { tab.checkpointRevision > revision } }
            app.checkpointFile(tab.id).writeBytes(priorFile)
            assertTrue(app.recoveryStorage!!.load(tab.id.toString(), owner, main { tab.checkpointRevision }) is RecoveryStorage.LoadResult.Miss)
            select(tab)
            await("Superseded replay did not safely reload") {
                current(tab, "/b") && main { tab.recoveryQuality == RecoveryQuality.RELOAD_ONLY }
            }
            assertTrue(main { control.session?.isOpen == true })
            assertTrue(app.recoveryStorage!!.load(tab.id.toString(), "wrong-owner", main { tab.checkpointRevision }) is RecoveryStorage.LoadResult.Miss)
        } }
    }

}
