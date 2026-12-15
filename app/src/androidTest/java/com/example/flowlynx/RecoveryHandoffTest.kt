package com.example.flowlynx

import android.os.SystemClock
import android.graphics.Matrix
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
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
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** Real engine callbacks, encrypted publication and the production bounded suspension path. */
@RunWith(AndroidJUnit4::class)
class RecoveryHandoffTest {
    private var originalWorkspace: java.util.UUID? = null
    private val fixtureIds = mutableListOf<java.util.UUID>()
    private fun createWorkspace(name: String, emoji: String): com.flowlynx.browser.workspaces.Workspace {
        if (originalWorkspace == null) originalWorkspace = app.activeWorkspace().id
        return app.createWorkspace(name, emoji).also { fixtureIds.add(it.id) }
    }
    private var heldRelease: CompletableDeferred<Unit>? = null
    @After fun releaseTestBoundary() {
        heldRelease?.complete(Unit)
        app.checkpointRestoreBoundary = null
        app.checkpointAuthorityBoundary = null
        drainStorage()
        main {
            originalWorkspace?.let { id -> app.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(app::switchToWorkspace) }
        }
        // Settle each owned deletion before enqueueing the next snapshot. A
        // burst of cleanup for the multi-retirement case must not exhaust the
        // next fixture's storage budget on a populated device.
        fixtureIds.asReversed().forEach { id ->
            main { assertTrue("Recovery fixture deletion", app.deleteWorkspace(id)) }
            drainStorage()
        }
    }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp
    private fun <T> main(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST") return result as T
    }
    private fun drainStorage() {
        var phase = "queued storage"
        try {
            runBlocking {
                kotlinx.coroutines.withTimeout(30000) {
                    main { FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
                        .apply { isAccessible = true }.get(app) as? kotlinx.coroutines.Job }?.join()
                    phase = "coordinator gate"
                    app.tabCoordinator.serialized { }
                }
            }
        } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("Recovery fixture timed out draining $phase", error)
        }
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
        @Volatile var heldPath: String? = null
        @Volatile var failingPath: String? = "/fail"
        @Volatile var duplicateHistoryPath: String? = null
        val responseHeld = AtomicBoolean()
        @Volatile var releaseResponse = CountDownLatch(1)
        @Volatile var releaseFailure = CountDownLatch(0)
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                try { server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine()?.split(' ')?.getOrNull(1)?.substringBefore('?') ?: "/"
                    while (!reader.readLine().isNullOrEmpty()) { }
                    // Close without a response to exercise the real engine error/Retry path.
                    if (path == failingPath) { releaseFailure.await(); return@use }
                    // A fixed wide layout establishes nondefault real engine resolution without synthetic state.
                    if (path == "/b") lastBScale = scale
                    val duplicate = if (path == duplicateHistoryPath) "<script>history.pushState(null, '', location.href)</script>" else ""
                    val body = """<html><head><meta name='viewport' content='width=device-width, initial-scale=$scale'><title>Checkpoint $path</title></head><body style='height:6000px'>Page $path<input value='synthetic form'>$duplicate</body></html>""".toByteArray()
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nCache-Control: no-store\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    if (path == heldPath) {
                        responseHeld.set(true)
                        releaseResponse.await()
                    }
                    out.write(body); out.flush()
                } } catch (_: Exception) { if (server.isClosed) break }
            }
        }
        override fun close() { releaseResponse.countDown(); releaseFailure.countDown(); server.close(); worker.join(1000) }
    }
    private fun suspend(tab: Tab) {
        // Deactivation/fixture snapshots must finish before the production
        // 1500ms eviction deadline starts; they are not the eviction under test.
        drainStorage()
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
    private fun bannerMatches(expected: String?): Boolean = main {
        val activity = app.uiCallbacks as? MainActivity ?: return@main false
        val status = activity.findViewById<TextView>(R.id.recovery_status)
        if (expected == null) status.visibility == View.GONE
        else status.visibility == View.VISIBLE && status.text.toString() == expected
    }
    private fun assertBanner(expected: String?) = await("Rendered recovery status should be ${expected ?: "hidden"}") {
        bannerMatches(expected)
    }
    private fun scroll(tab: Tab): String? = (snapshot(tab)?.get("scrolldata") as? Map<*, *>)?.get("scroll") as? String
    private fun checkpoint(tab: Tab): Long {
        // Fixture ownership and earlier deactivation snapshots must be durable
        // before measuring the next explicitly requested checkpoint revision.
        drainStorage()
        await("Checkpoint fixture has no copied engine state") {
            main { tab.session?.flushSessionState() }
            snapshot(tab) != null
        }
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
    private fun prepare(pages: Pages, withScroll: Boolean = false): Tab {
        main { createWorkspace("Engine checkpoint control", "🌐") }
        val tab = main { app.createTab() }
        main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/a?discard=synthetic#fragment") }
        await("Real first page did not load") { current(tab, "/a") }
        main { requireNotNull(tab.session).loadUri("data:text/html,<title>Unsafe history control</title>") }
        await("Unsafe history control did not load") { main { tab.currentUrl.startsWith("data:") } }
        main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/b") }
        await("Real second page did not load") { current(tab, "/b") && main { tab.previewDocumentReady } }
        main { requireNotNull(tab.session).flushSessionState() }
        await("Nested real history callback missing") {
            val h = snapshot(tab)?.get("history") as? Map<*, *>
            (h?.get("entries") as? List<*>)?.size == 3
        }
        if (withScroll) await("Real scroll callback missing") {
            // Page-stop may precede layout/paint; repeat the idempotent fixture
            // command until the real engine reports the intended position.
            main {
                tab.session?.panZoomController?.scrollTo(ScreenLength.zero(), ScreenLength.fromPixels(700.0), PanZoomController.SCROLL_BEHAVIOR_AUTO)
                tab.session?.flushSessionState()
            }
            scroll(tab)?.substringAfter(',')?.toIntOrNull()?.let { it > 100 } == true
        }
        return tab
    }

    @Test fun recoveryBannerFollowsAttemptAcrossSelectionAndActivityReplacement() {
        Pages().use { pages -> Pages().use { otherPages -> ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            checkpoint(tab)
            val revision = main { tab.checkpointRevision }
            val control = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/control") }
            await("Control did not load") { current(control, "/control") && main { control.previewDocumentReady } }
            suspend(tab)
            assertTrue(main { tab.checkpointRevision > revision })
            main { createWorkspace("Recovery banner control", "🌐") }
            val other = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${otherPages.base}/other") }
            await("Workspace control did not load") { current(other, "/other") && main { other.previewDocumentReady } }
            main { app.createTab() }
            val otherRevision = main { other.checkpointRevision }
            suspend(other)
            await("Other workspace eviction did not publish") { main { other.checkpointRevision > otherRevision } }
            // Retain a live RAM-only address that requires reload rather than
            // deleting a checkpoint an asynchronous writer can still publish.
            main { other.currentUrl = "${otherPages.base}/other?live=synthetic" }
            otherPages.heldPath = "/other"
            val entered = AtomicBoolean()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointRestoreBoundary = { entered.set(true); release.await() }
            select(tab)
            await("Restore lookup not held") { entered.get() }
            assertBanner("Restoring page…")
            val session = main { requireNotNull(tab.session) }
            // The opening blank document is unrelated to the queued checkpoint.
            main {
                session.progressDelegate!!.onPageStart(session, "about:blank")
                session.navigationDelegate!!.onLocationChange(session, "about:blank", mutableListOf(), false)
                session.progressDelegate!!.onPageStop(session, true)
            }
            assertBanner("Restoring page…")
            val oldActivity = main { app.uiCallbacks as MainActivity }
            scenario.recreate()
            assertNotSame(oldActivity, main { app.uiCallbacks })
            assertBanner("Restoring page…")
            main { oldActivity.onRecoveryLoading(null); oldActivity.onErrorSurfaceChanged() }
            assertBanner("Restoring page…")
            select(control)
            assertBanner(null)
            select(tab)
            assertBanner("Restoring page…")
            select(other)
            await("Other workspace's reload not held") { otherPages.responseHeld.get() }
            assertBanner("Reloading page…")
            release.complete(Unit)
            await("Background checkpoint did not finish") {
                snapshot(tab) != null && main { tab.previewDocumentReady }
            }
            // Completion of background A cannot clear B's different pending feedback.
            assertBanner("Reloading page…")
            otherPages.releaseResponse.countDown()
            await("Other workspace reload not complete") { main { other.previewDocumentReady } && bannerMatches(null) }
            select(tab)
            assertBanner(null)
            main {
                assertEquals(RecoveryQuality.CHECKPOINT, tab.recoveryQuality)
                assertTrue(tab.checkpointRevision > 0)
                val activity = app.uiCallbacks as MainActivity
                activity.onTabMetadataChanged(app.activeWorkspace().id, tab.id)
                activity.onErrorSurfaceChanged()
                activity.onRecoveryLoading("Restoring page…") // Stale callback carries no authority.
                activity.onTabsClick()
            }
            await("Overview did not open") { main {
                (app.uiCallbacks as MainActivity).supportFragmentManager.findFragmentByTag("TabsSheet")?.isAdded == true
            } }
            main { (app.uiCallbacks as MainActivity).onBackPressedDispatcher.onBackPressed() }
            await("Overview did not dismiss") { main {
                (app.uiCallbacks as MainActivity).supportFragmentManager.findFragmentByTag("TabsSheet") == null
            } }
            assertBanner(null)
        } } }
    }

    @Test fun recoveryBannerRemainsThroughDelayedReloadAndClearsOnFailure() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Startup did not finish") { app.isStartupReady }
            main { createWorkspace("Recovery reload control", "🌐") }
            val tab = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/reload") }
            await("Normal page not loaded") { current(tab, "/reload") && main { tab.previewDocumentReady } }
            assertBanner(null)
            main { app.createTab() }
            val reloadRevision = main { tab.checkpointRevision }
            suspend(tab)
            await("Reload fixture eviction did not publish") { main { tab.checkpointRevision > reloadRevision } }
            app.checkpointFile(tab.id).delete()
            main { tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY }
            pages.heldPath = "/reload"
            select(tab)
            await("Reload response not held") { pages.responseHeld.get() }
            assertBanner("Reloading page…")
            scenario.recreate()
            assertBanner("Reloading page…")
            pages.releaseResponse.countDown()
            await("Reload did not complete") { main { tab.previewDocumentReady } && bannerMatches(null) }
            main {
                val activity = app.uiCallbacks as MainActivity
                activity.onErrorSurfaceChanged()
                activity.onTabMetadataChanged(app.activeWorkspace().id, tab.id)
                activity.onRecoveryLoading("Reloading page…")
            }
            assertBanner(null)
            main { app.createTab() }
            suspend(tab)
            app.checkpointFile(tab.id).delete()
            main {
                tab.currentUrl = "${pages.base}/fail"
                tab.recoveryFallbackUrl = tab.currentUrl
                tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            }
            pages.releaseFailure = CountDownLatch(1)
            select(tab)
            val failureEvents = mutableListOf<String>()
            fun failureState(event: String) {
                val activity = app.uiCallbacks as? MainActivity
                failureEvents.add("$event:offline=${tab.isOffline},failed=${tab.loadFailed},card=${activity?.findViewById<View>(R.id.empty_recovery_card)?.visibility}")
            }
            main {
                val session = requireNotNull(tab.session)
                val navigation = requireNotNull(session.navigationDelegate)
                session.navigationDelegate = object : GeckoSession.NavigationDelegate by navigation {
                    override fun onCanGoBack(sess: GeckoSession, canGoBack: Boolean) = navigation.onCanGoBack(sess, canGoBack)
                    override fun onCanGoForward(sess: GeckoSession, canGoForward: Boolean) = navigation.onCanGoForward(sess, canGoForward)
                    override fun onLocationChange(sess: GeckoSession, url: String?, permissions: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                        val kind = when (url) { "${pages.base}/fail" -> "failed-destination"; "about:blank" -> "blank"; com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL -> "offline-document"; else -> "other" }
                        failureState("location-$kind-before")
                        navigation.onLocationChange(sess, url, permissions, hasUserGesture)
                        failureState("location-$kind-after")
                    }
                    override fun onLoadError(sess: GeckoSession, uri: String?, error: org.mozilla.geckoview.WebRequestError): org.mozilla.geckoview.GeckoResult<String>? {
                        failureState("error-before")
                        return navigation.onLoadError(sess, uri, error).also { failureState("error-after") }
                    }
                }
                val progress = requireNotNull(session.progressDelegate)
                session.progressDelegate = object : GeckoSession.ProgressDelegate by progress {
                    // Gecko's Java default callbacks are not forwarded by Kotlin `by`.
                    override fun onPageStart(sess: GeckoSession, url: String) {
                        failureState("start-before")
                        progress.onPageStart(sess, url)
                        failureState("start-after")
                    }
                    override fun onSessionStateChange(sess: GeckoSession, state: GeckoSession.SessionState) = progress.onSessionStateChange(sess, state)
                    override fun onSecurityChange(sess: GeckoSession, info: GeckoSession.ProgressDelegate.SecurityInformation) = progress.onSecurityChange(sess, info)
                    override fun onPageStop(sess: GeckoSession, success: Boolean) {
                        failureState("stop-$success-before")
                        progress.onPageStop(sess, success)
                        failureState("stop-$success-after")
                    }
                }
            }
            pages.releaseFailure.countDown()
            await("Real failed reload did not offer offline recovery") { main { tab.isOffline && tab.loadFailed } }
            assertBanner(null)
            // Observe model and rendered controls together. A model callback is
            // not itself evidence that the Activity has rendered its Retry surface.
            val observedAt = SystemClock.elapsedRealtime()
            val observations = mutableListOf<String>()
            var lastObservation = ""
            var visibleSince: Long? = null
            try {
                await("Failed reload did not render offline Retry controls") { main {
                    val activity = app.uiCallbacks as MainActivity
                    val card = activity.findViewById<View>(R.id.empty_recovery_card).visibility
                    val retry = activity.findViewById<View>(R.id.btn_recovery_retry).visibility
                    val state = "offline=${tab.isOffline},failed=${tab.loadFailed},foreground=${app.activeTabOrNull() === tab},card=$card,retry=$retry"
                    if (state != lastObservation) {
                        observations.add("${SystemClock.elapsedRealtime() - observedAt}:$state")
                        lastObservation = state
                    }
                    val visible = card == View.VISIBLE && retry == View.VISIBLE && tab.isOffline && tab.loadFailed
                    if (visible) { if (visibleSince == null) visibleSince = SystemClock.elapsedRealtime() } else visibleSince = null
                    visible && SystemClock.elapsedRealtime() - requireNotNull(visibleSince) >= 500
                } }
            } finally {
                instrumentation.sendStatus(2, android.os.Bundle().apply {
                    putString("failed_reload_render_observations", observations.joinToString(";"))
                    putString("failed_reload_native_events", main { failureEvents.joinToString(";") })
                })
            }
            main {
                val activity = app.uiCallbacks as MainActivity
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.empty_recovery_card).visibility)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.btn_recovery_retry).visibility)
            }
            pages.failingPath = null
            pages.heldPath = "/fail"
            pages.responseHeld.set(false)
            pages.releaseResponse = CountDownLatch(1)
            val retryEvents = mutableListOf<String>()
            main {
                val session = requireNotNull(tab.session)
                val progress = requireNotNull(session.progressDelegate)
                session.progressDelegate = object : GeckoSession.ProgressDelegate by progress {
                    override fun onSessionStateChange(sess: GeckoSession, state: GeckoSession.SessionState) = progress.onSessionStateChange(sess, state)
                    override fun onSecurityChange(sess: GeckoSession, info: GeckoSession.ProgressDelegate.SecurityInformation) = progress.onSecurityChange(sess, info)
                    override fun onPageStart(sess: GeckoSession, url: String) {
                        retryEvents.add("start:scheme=${url.substringBefore(':')},expected=${url == "${pages.base}/fail"},blank=${url == "about:blank"},offline=${url == com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL}")
                        progress.onPageStart(sess, url)
                        retryEvents.add("after-start:${app.currentRecoveryLoadingText()}")
                    }
                    override fun onPageStop(sess: GeckoSession, success: Boolean) {
                        retryEvents.add("stop:$success:${app.currentRecoveryLoadingText()}")
                        progress.onPageStop(sess, success)
                        retryEvents.add("after-stop:${app.currentRecoveryLoadingText()}")
                    }
                }
                val navigation = requireNotNull(session.navigationDelegate)
                session.navigationDelegate = object : GeckoSession.NavigationDelegate by navigation {
                    override fun onLocationChange(sess: GeckoSession, url: String?, permissions: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) = navigation.onLocationChange(sess, url, permissions, hasUserGesture)
                    override fun onCanGoBack(sess: GeckoSession, canGoBack: Boolean) = navigation.onCanGoBack(sess, canGoBack)
                    override fun onCanGoForward(sess: GeckoSession, canGoForward: Boolean) = navigation.onCanGoForward(sess, canGoForward)
                    override fun onLoadError(sess: GeckoSession, uri: String?, error: org.mozilla.geckoview.WebRequestError): org.mozilla.geckoview.GeckoResult<String>? {
                        retryEvents.add("error:${error.code}:${app.currentRecoveryLoadingText()}")
                        return navigation.onLoadError(sess, uri, error)
                    }
                }
                (app.uiCallbacks as MainActivity).findViewById<View>(R.id.btn_recovery_retry).performClick()
                retryEvents.add("after-click:${app.currentRecoveryLoadingText()}")
            }
            await("Retry did not reach held response") { pages.responseHeld.get() }
            try { assertBanner("Reloading page…") } catch (failure: AssertionError) {
                throw AssertionError("Synthetic retry progress events: ${main { retryEvents.toList() }}", failure)
            }
            pages.releaseResponse.countDown()
            try {
                await("Retry did not finish loading controlled content") {
                    current(tab, "/fail") && main { tab.previewDocumentReady } && bannerMatches(null)
                }
            } finally {
                instrumentation.sendStatus(2, android.os.Bundle().apply {
                    putString("failed_reload_retry_events", main { retryEvents.joinToString(";") })
                    putString("failed_reload_final_native_events", main { failureEvents.joinToString(";") })
                    putString("failed_reload_final_state", main { "offline=${tab.isOffline},failed=${tab.loadFailed},ready=${tab.previewDocumentReady},fixtureTitle=${tab.title == "Checkpoint /fail"},banner=${app.currentRecoveryLoadingText()}" })
                })
            }
            assertFalse(main { tab.isOffline || tab.loadFailed })
        } }
    }

    @Test fun replacementRetryAndRejectedLookupRetireOnlyTheirOwnProgress() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            checkpoint(tab)
            main { app.createTab() }
            suspend(tab)
            drainStorage()
            val entered = AtomicBoolean()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointRestoreBoundary = { entered.set(true); release.await() }
            select(tab)
            await("Replacement restore lookup not held") { entered.get() }
            assertBanner("Restoring page…")
            pages.heldPath = "/b"
            main { app.retryDestination(tab.id) }
            await("Replacement reload not held") { pages.responseHeld.get() }
            assertBanner("Reloading page…")
            release.complete(Unit)
            drainStorage()
            assertEquals(RecoveryQuality.RELOAD_ONLY, main { tab.recoveryQuality })
            assertBanner("Reloading page…")
            pages.releaseResponse.countDown()
            await("Replacement reload did not complete") { main { tab.previewDocumentReady } && bannerMatches(null) }
            app.checkpointRestoreBoundary = null
            checkpoint(tab)
            main { app.createTab() }
            suspend(tab)
            drainStorage()
            val rejected = AtomicBoolean()
            val rejectRelease = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointRestoreBoundary = { rejected.set(true); rejectRelease.await() }
            select(tab)
            await("Rejected lookup not held") { rejected.get() }
            assertBanner("Restoring page…")
            main { tab.checkpointRevision += 1 } // Simulate authority changing during lookup.
            rejectRelease.complete(Unit)
            assertBanner(null)
        } }
    }

    private fun traceHistoryNavigation(tab: Tab, events: MutableList<String>) = main {
        val session = requireNotNull(tab.session)
        val failedUrl = tab.currentUrl
        fun state(event: String) { events.add("$event:offline=${tab.isOffline},failed=${tab.loadFailed},ready=${tab.previewDocumentReady}") }
        val navigation = requireNotNull(session.navigationDelegate)
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(s: GeckoSession, back: Boolean) = navigation.onCanGoBack(s, back)
            override fun onCanGoForward(s: GeckoSession, forward: Boolean) = navigation.onCanGoForward(s, forward)
            override fun onLocationChange(s: GeckoSession, url: String?, permissions: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, gesture: Boolean) {
                state("location-same=${url == failedUrl}-before")
                navigation.onLocationChange(s, url, permissions, gesture)
                state("location-same=${url == failedUrl}-after")
            }
            override fun onLoadError(s: GeckoSession, uri: String?, error: org.mozilla.geckoview.WebRequestError): org.mozilla.geckoview.GeckoResult<String>? {
                state("error-before")
                return navigation.onLoadError(s, uri, error).also { state("error-after") }
            }
        }
        val progress = requireNotNull(session.progressDelegate)
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(s: GeckoSession, url: String) { state("start-same=${url == failedUrl}-before"); progress.onPageStart(s, url); state("start-after") }
            override fun onPageStop(s: GeckoSession, success: Boolean) { state("stop-$success-before"); progress.onPageStop(s, success); state("stop-$success-after") }
            override fun onSessionStateChange(s: GeckoSession, snapshot: GeckoSession.SessionState) = progress.onSessionStateChange(s, snapshot)
            override fun onSecurityChange(s: GeckoSession, info: GeckoSession.ProgressDelegate.SecurityInformation) = progress.onSecurityChange(s, info)
        }
    }

    @Test fun sameAddressHistoryIndexNavigationReplacesOfflineErrorWithRealContent() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            main { createWorkspace("Same-address native history", "🌐") }
            val tab = main { app.createTab() }
            val address = "${pages.base}/history-same"
            pages.duplicateHistoryPath = "/history-same"
            main { (app.uiCallbacks as MainActivity).onGoCLicked(address) }
            await("Working native history page did not load") { current(tab, "/history-same") && main { tab.previewDocumentReady } }
            await("Real duplicate native history entry absent") { main {
                tab.session?.flushSessionState()
                app.historyEntriesFor(tab.id).entries.count { entry -> entry.url == address } >= 2
            } }
            pages.duplicateHistoryPath = null
            pages.failingPath = "/history-same"
            main { (app.uiCallbacks as MainActivity).onGoCLicked(address) }
            await("Same-address failure did not settle") { main { tab.isOffline && tab.loadFailed && tab.title == "You are offline" } }
            val history = main { app.historyEntriesFor(tab.id) }
            val target = history.entries.indexOfFirst { entry -> entry.url == address && entry.engineIndex < history.currentEngineOffset }
            assertTrue("No earlier same-address native entry", target >= 0)
            val events = mutableListOf<String>()
            traceHistoryNavigation(tab, events)
            pages.failingPath = null
            main { assertTrue("History dispatch must change the native index", app.goToHistoryIndex(tab.id, history, target) < 0) }
            try {
                await("Native same-address history did not clear offline state") { current(tab, "/history-same") && main { tab.previewDocumentReady && !tab.isOffline && !tab.loadFailed } }
                assertBanner(null)
            } finally {
                instrumentation.sendStatus(2, android.os.Bundle().apply {
                    putString("same_address_history_events", main { events.joinToString(";") })
                    putInt("history_source_offset", history.currentEngineOffset)
                    putInt("history_target_offset", history.entries[target].engineIndex)
                })
            }
        } }
    }

    @Test fun nativeBackFromOfflineReturnsDifferentWorkingDocument() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            main { createWorkspace("Back from offline native history", "🌐") }
            val tab = main { app.createTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/history-working") }
            await("Working Back destination absent") { current(tab, "/history-working") && main { tab.previewDocumentReady } }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/fail") }
            await("Offline history entry did not settle") { main { tab.isOffline && tab.loadFailed && tab.title == "You are offline" } }
            val events = mutableListOf<String>()
            traceHistoryNavigation(tab, events)
            main { app.goBack() }
            try {
                await("Real Back did not recover the different working document") {
                    current(tab, "/history-working") && main { tab.currentUrl == "${pages.base}/history-working" && tab.previewDocumentReady && !tab.isOffline && !tab.loadFailed }
                }
                assertBanner(null)
            } finally {
                instrumentation.sendStatus(2, android.os.Bundle().apply { putString("back_from_offline_events", main { events.joinToString(";") }) })
            }
        } }
    }

    @Test fun explicitSameUrlNavigationReplacesOfflineErrorWithRealContent() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            main { createWorkspace("Explicit same-address offline recovery", "🌐") }
            val tab = main { app.createTab() }
            val address = "${pages.base}/fail"
            main { (app.uiCallbacks as MainActivity).onGoCLicked(address) }
            await("Initial controlled failure did not expose Retry") { main {
                tab.isOffline && tab.loadFailed &&
                    (app.uiCallbacks as MainActivity).findViewById<View>(R.id.btn_recovery_retry).visibility == View.VISIBLE
            } }
            pages.failingPath = null
            pages.heldPath = "/fail"
            main { (app.uiCallbacks as MainActivity).onGoCLicked(address) }
            await("Explicit same-address navigation did not reach the real server") { pages.responseHeld.get() }
            main { assertFalse(tab.isOffline || tab.loadFailed) }
            assertBanner(null)
            pages.releaseResponse.countDown()
            await("Explicit same-address navigation did not load controlled content") {
                current(tab, "/fail") && main { tab.previewDocumentReady && !tab.isOffline && !tab.loadFailed }
            }
            assertBanner(null)
        } }
    }

    @Test fun warmRecreationKeepsFullLiveQueryAndFragmentAndRetiresOldUiOwner() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages)
            val address = "${pages.base}/b?q=ordinary%20synthetic#chapter-two"
            main { (app.uiCallbacks as MainActivity).onGoCLicked(address) }
            await("Full synthetic live address did not commit") { main { tab.currentUrl == address && tab.previewDocumentReady } }
            val session = main { requireNotNull(tab.session) }
            val activity = main { app.uiCallbacks as MainActivity }
            scenario.recreate()
            main {
                assertSame(session, tab.session)
                assertEquals(address, tab.currentUrl)
                assertNotSame(activity, app.uiCallbacks)
                app.onUiBackgrounded(activity)
                assertEquals(address, tab.currentUrl)
            }
            assertBanner(null)
        } }
    }

    @Test fun encryptedSuspensionRestoresRealHistoryAndScroll() {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            val tab = prepare(pages, withScroll = true)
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
            val tab = prepare(pages, withScroll = true)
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
                try {
                    release.complete(Unit)
                    await("Owning background tab did not settle") { current(tab, "/b") && snapshot(tab) != null }
                    SystemClock.sleep(300)
                    main { assertSame(control, app.activeTab()); assertTrue("Background restore changed foreground chrome", events.isEmpty()) }
                } finally { main { app.uiCallbacks = priorUi } }
                app.checkpointRestoreBoundary = null
                suspend(tab)
                // Drain its writer before the next restore.
                drainStorage()
            }
            val entered = AtomicBoolean()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointRestoreBoundary = { entered.set(true); release.await() }
            select(tab)
            await("Retirement control did not reach boundary") { entered.get() }
            val old = main { requireNotNull(tab.session) }
            main { app.closeTab(app.activeWorkspace().tabs.indexOf(tab)); app.commitPendingDismissals() }
            release.complete(Unit)
            drainStorage()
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
                val controlWorkspace = main { createWorkspace("Unaffected $retirement", "🌐") }
                val control = main { app.createTab() }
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
                        "dismiss" -> main {
                            app.closeTab(originalWorkspace.tabs.indexOf(tab))
                            assertTrue("Close enters Undo before releasing the delayed restore", tab.pendingDismiss)
                        }
                        "replace" -> main { app.setTabDesktopSite(tab, !tab.desktopSite) }
                    }
                    select(control)
                    release.complete(Unit)
                    drainStorage()
                    SystemClock.sleep(500)
                    main {
                        assertSame("Unaffected $retirement session changed", controlSession, control.session)
                        assertTrue(controlSession.isOpen)
                        assertSame(control, app.activeTab())
                        when (retirement) {
                            "move" -> assertFalse(app.workspaces.flatMap { w -> w.tabs }.any { it.id == tab.id })
                            "purge" -> { assertNull(tab.session); assertNull(tab.latestStateCopy); assertEquals("", tab.currentUrl) }
                            "dismiss" -> {
                                // Storage draining can outlast the real 4s Undo timer.
                                // The callback must not revive either a held or committed dismissal.
                                assertTrue("Dismissed owner stays retired", tab.pendingDismiss || tab.pendingDelete)
                                assertNull(tab.latestStateCopy)
                                assertFalse(app.workspaces.flatMap { it.tabs }.any { it.id == tab.id })
                            }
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
            assertBanner("Restoring page…")
            val session = main { requireNotNull(tab.session) }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("${pages.base}/control") }
            await("URL input did not navigate while recovery was pending") { current(tab, "/control") }
            assertBanner(null)
            release.complete(Unit)
            drainStorage()
            SystemClock.sleep(500)
            assertTrue("Delayed checkpoint overwrote explicit navigation", current(tab, "/control"))
            assertSame(session, main { tab.session })
            assertTrue(main { session.isOpen })
            assertBanner(null)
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
                else {
                    main { app.createTab() }
                    drainStorage()
                    interrupted.set(false) // Observe eviction, not the deactivation checkpoint.
                    suspend(tab)
                }
                await("$writer writer did not reach file/authority failure point") { interrupted.get() }
                drainStorage()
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
