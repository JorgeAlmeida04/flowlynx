package com.example.flowlynx

import android.os.Process
import android.os.SystemClock
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.tabs.Tab
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.AllowOrDeny
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Synthetic-only host fixture; prepare and verify must run in distinct processes. */
@RunWith(AndroidJUnit4::class)
class NavigationPublicationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp
    private val base get() = requireNotNull(InstrumentationRegistry.getArguments().getString("publicationBaseUrl"))
    private val fixture get() = File(app.noBackupFilesDir, "navigation-publication-fixture.json")
    private var ownedWorkspace: UUID? = null
    private var originalWorkspace: UUID? = null
    private var preserveForRestart = false
    private var heldRelease: CompletableDeferred<Unit>? = null

    private fun <T> main(action: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = action() }
        @Suppress("UNCHECKED_CAST") return result as T
    }

    private fun await(message: String, timeout: Long = 15_000, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return
            SystemClock.sleep(25)
        }
        assertTrue(message, condition())
    }

    private fun drainStorage() = runBlocking {
        kotlinx.coroutines.withTimeout(30_000) {
            main { FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
                .apply { isAccessible = true }.get(app) as? Job }?.join()
            app.tabCoordinator.serialized { }
        }
    }

    private fun createFixture(): Tab = main {
        originalWorkspace = app.activeWorkspace().id
        ownedWorkspace = app.createWorkspace("Synthetic navigation publication", "🌐").id
        app.createTab()
    }

    private fun navigate(path: String) = main { (app.uiCallbacks as MainActivity).onGoCLicked("$base/$path") }
    private fun row(tab: Tab) = runBlocking { app.metadataRepository!!.browserDao().getTab(tab.id.toString()) }

    private fun report(phase: String, elapsed: Long? = null) {
        instrumentation.sendStatus(2, Bundle().apply {
            putString("publication_phase", phase)
            putInt("process_pid", Process.myPid())
            elapsed?.let { putLong("commit_millis", it) }
        })
    }

    @After fun cleanup() {
        heldRelease?.complete(Unit)
        app.checkpointAuthorityBoundary = null
        app.checkpointDatabasePublicationBoundary = null
        if (preserveForRestart) return
        drainStorage()
        main {
            originalWorkspace?.let { id -> app.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(app::switchToWorkspace) }
            ownedWorkspace?.let { id -> if (app.workspaces.any { it.id == id }) assertTrue(app.deleteWorkspace(id)) }
        }
        drainStorage()
        fixture.delete()
    }

    @Test fun committedRedirectPublishesAutomaticallyWhileForeground() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = createFixture()
            await("Initial empty tab not durable") { row(tab) != null }
            assertEquals("", row(tab)!!.safeUrl)
            val started = SystemClock.elapsedRealtime()
            navigate("redirect")
            await("Engine did not commit redirected location") { main { tab.currentUrl == "$base/latest" } }
            // No structural command, explicit persist/checkpoint, or memory callback.
            await("Committed navigation was never published automatically", 5_000) { row(tab)?.safeUrl == "$base/latest" }
            report("foreground", SystemClock.elapsedRealtime() - started)
        }
    }

    @Test fun initialBlankDoesNotReplaceSubmittedNavigation() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = createFixture()
            main {
                (app.uiCallbacks as MainActivity).onGoCLicked("$base/latest")
                val session = requireNotNull(tab.session)
                session.navigationDelegate!!.onLocationChange(session, "about:blank", mutableListOf(), false)
                assertEquals("$base/latest", tab.currentUrl)
            }
            await("Submitted destination not durable") { row(tab)?.safeUrl == "$base/latest" }
        }
    }

    @Test fun automaticStatePublicationSurvivesNavigationDuringDatabaseCommit() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = createFixture()
            await("Initial tab not durable") { row(tab) != null }
            navigate("seed")
            // This must commit without an explicit checkpoint/lifecycle/structural request.
            await("Changed engine snapshot did not publish automatically") { main { tab.checkpointRevision > 0 } }
            val session = main { requireNotNull(tab.session) }
            val delegate = main { requireNotNull(session.progressDelegate) }
            main { session.progressDelegate = object : GeckoSession.ProgressDelegate by delegate {
                override fun onSessionStateChange(sess: GeckoSession, state: GeckoSession.SessionState) {}
            } }
            drainStorage()
            val before = main { tab.checkpointRevision }
            val entered = AtomicBoolean()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointDatabasePublicationBoundary = { entered.set(true); release.await() }
            main { app.requestCheckpoint(tab) }
            await("Database publication interval not reached") { entered.get() }
            navigate("latest")
            release.complete(Unit)
            await("Durable authority not reconciled after navigation") {
                val stored = row(tab)?.checkpointRevision ?: return@await false
                stored > before && main { tab.checkpointRevision == stored }
            }
            val committed = main { tab.checkpointRevision }
            app.checkpointDatabasePublicationBoundary = null
            main { session.progressDelegate = delegate; session.flushSessionState() }
            await("New destination could not publish after database race") {
                main { session.flushSessionState(); tab.checkpointRevision > committed } &&
                    row(tab)?.checkpointRevision == main { tab.checkpointRevision }
            }
            val loaded = app.recoveryStorage!!.load(tab.id.toString(), ownedWorkspace.toString(), main { tab.checkpointRevision })
            assertTrue(loaded is RecoveryStorage.LoadResult.Hit)
            assertEquals("$base/latest", (loaded as RecoveryStorage.LoadResult.Hit).safeFallbackUrl)
        }
    }

    @Test fun navigationConflationPreservesStructuralOrdering() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = createFixture()
            navigate("seed")
            await("Seed page not loaded") { main { tab.title == "Publication /seed" } }
            drainStorage()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { entered.complete(Unit); release.await() } }
            runBlocking { kotlinx.coroutines.withTimeout(15_000) { entered.await() } }
            var selected: UUID? = null
            main {
                fun tail() = FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail").apply { isAccessible = true }.get(app)
                val session = requireNotNull(tab.session)
                val navigation = requireNotNull(session.navigationDelegate)
                val initial = tail()
                navigation.onLocationChange(session, "$base/seed?q=synthetic#route", mutableListOf(), false)
                assertNotSame("Same-path document change did not queue authority retirement", initial, tail())
                navigation.onLocationChange(session, "$base/path-one", mutableListOf(), false)
                val first = tail()
                navigation.onLocationChange(session, "$base/path-two", mutableListOf(), false)
                assertSame("Consecutive pending navigations did not coalesce", first, tail())
                selected = app.createTab().id
                val structural = tail()
                assertNotSame(first, structural)
                navigation.onLocationChange(session, "$base/path-three", mutableListOf(), false)
                assertNotSame("Navigation crossed a structural snapshot barrier", structural, tail())
                val last = tail()
                navigation.onLocationChange(session, "$base/path-four", mutableListOf(), false)
                assertSame(last, tail())
            }
            release.complete(Unit)
            runBlocking { blocker.join() }
            drainStorage()
            assertEquals("$base/path-four", row(tab)!!.safeUrl)
            assertEquals(selected.toString(), runBlocking { app.appPreferences!!.activeTabId(ownedWorkspace.toString()).first() })
        }
    }

    private fun syntheticCommittedSearch(address: String = "https://www.google.com/search?q=ordinary%20synthetic"): Tab {
        val tab = createFixture()
        navigate("seed")
        await("Local seed did not render") { main { tab.title == "Publication /seed" && tab.previewDocumentReady } }
        await("Local seed snapshot missing") { main { tab.session?.flushSessionState(); tab.latestStateCopy != null } }
        drainStorage()
        val before = main { tab.checkpointRevision }
        main {
            val session = requireNotNull(tab.session)
            val progress = requireNotNull(session.progressDelegate)
            session.progressDelegate = object : GeckoSession.ProgressDelegate by progress {
                override fun onSessionStateChange(sess: GeckoSession, state: GeckoSession.SessionState) {}
            }
            val navigation = requireNotNull(session.navigationDelegate)
            session.navigationDelegate = object : GeckoSession.NavigationDelegate by navigation {
                override fun onLoadRequest(sess: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
                    GeckoResult.fromValue(AllowOrDeny.DENY) // No provider networking in source-boundary fixtures.
                override fun onLocationChange(sess: GeckoSession, url: String?, permissions: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                    navigation.onLocationChange(sess, url, permissions, hasUserGesture)
                }
            }
            tab.currentUrl = address
            tab.latestStateCopy = syntheticState(tab.currentUrl)
            app.persistMetadataSnapshot()
        }
        drainStorage()
        main { app.requestCheckpoint(tab) }
        await("Synthetic search checkpoint not committed") { main { tab.checkpointRevision > before } }
        return tab
    }

    private fun syntheticState(url: String) = """{"history":{"entries":[{"url":"$url"}],"index":1}}"""

    @Test fun explicitSamePathSubmissionRetiresPreviousSearchAuthority() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = syntheticCommittedSearch()
            val revision = main { tab.checkpointRevision }
            val newer = "https://www.google.com/search?q=ordinary%20new"
            main { (app.uiCallbacks as MainActivity).onGoCLicked(newer) }
            drainStorage()
            assertEquals(0L, row(tab)!!.checkpointRevision)
            assertEquals(0L, main { tab.checkpointRevision })
            main { tab.latestStateCopy = syntheticState(newer); app.requestCheckpoint(tab) }
            await("New submitted document never published") { main { tab.checkpointRevision > revision } }
            assertEquals(newer, (app.recoveryStorage!!.load(tab.id.toString(), ownedWorkspace.toString(), main { tab.checkpointRevision }) as RecoveryStorage.LoadResult.Hit).recoveryUrl)
        }
    }

    @Test fun canonicalEquivalentRestoreKeepsCommittedSearchAuthority() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = syntheticCommittedSearch("https://www.google.com:443/search?q=ordinary+synthetic")
            val revision = main { tab.checkpointRevision }
            val loaded = app.recoveryStorage!!.load(tab.id.toString(), ownedWorkspace.toString(), revision) as RecoveryStorage.LoadResult.Hit
            assertEquals("https://www.google.com/search?q=ordinary%20synthetic", loaded.recoveryUrl)
            main {
                val session = requireNotNull(tab.session)
                session.navigationDelegate!!.onLocationChange(session, loaded.recoveryUrl, mutableListOf(), false)
            }
            drainStorage()
            assertEquals("Canonical restore retired its own checkpoint", revision, row(tab)!!.checkpointRevision)
            assertEquals(revision, main { tab.checkpointRevision })
        }
    }

    @Test fun queuedSearchRetirementSurvivesDismissAndUndo() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = syntheticCommittedSearch()
            val previous = main { tab.checkpointRevision }
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { entered.complete(Unit); release.await() } }
            runBlocking { kotlinx.coroutines.withTimeout(15_000) { entered.await() } }
            val newer = "https://www.google.com/search?q=ordinary%20new"
            main {
                val session = requireNotNull(tab.session)
                session.navigationDelegate!!.onLocationChange(session, newer, mutableListOf(), false)
                assertEquals(newer, tab.currentUrl)
                app.closeTab(app.activeWorkspace().tabs.indexOf(tab))
                assertTrue(tab.pendingDismiss)
                // The test controls IO ordering, not the already-covered 4s expiry timer.
                FlowlynxApp::class.java.getDeclaredField("pendingExpiryUptime").apply { isAccessible = true }
                    .setLong(app, SystemClock.elapsedRealtime() + 60_000)
            }
            release.complete(Unit)
            runBlocking { blocker.join() }
            drainStorage()
            assertEquals("Held owner kept old search authority", 0L, row(tab)!!.checkpointRevision)
            main { app.undoPendingDismissals(); assertFalse(tab.pendingDismiss) }
            drainStorage()
            assertEquals(0L, main { tab.checkpointRevision })
            main { tab.latestStateCopy = syntheticState(newer); app.requestCheckpoint(tab) }
            await("Undo owner did not publish the new document") { main { tab.checkpointRevision > previous } }
        }
    }

    @Test fun committedBlankIntermediateRetiresOldSearchAuthority() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = syntheticCommittedSearch()
            main {
                val session = requireNotNull(tab.session)
                session.navigationDelegate!!.onLocationChange(session, "about:blank", mutableListOf(), false)
                session.navigationDelegate!!.onLocationChange(session, "https://www.google.com/search", mutableListOf(), false)
            }
            drainStorage()
            assertEquals("Blank round trip retained old search", 0L, row(tab)!!.checkpointRevision)
            assertEquals(0L, main { tab.checkpointRevision })
        }
    }

    /** Synthetic source fixtures exercise real coordinator/storage; this does not claim loaded-provider content. */
    @Test fun samePathQueryChangesRetireOldAuthorityAndRejectDelayedNormalAndEvictionSnapshots() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            createFixture()
            val first = "https://www.google.com/search?q=ordinary%20synthetic"
            for ((index, newer) in listOf(
                "https://www.google.com/search",
                "https://www.google.com/search?q=ordinary%20new&start=10",
                "https://www.google.com/search?q=ordinary%20new",
                "https://www.google.com/search?q=ordinary%20new#route",
            ).withIndex()) {
                val tab = main { if (index == 0) app.activeTab() else app.createTab() }
                navigate("seed")
                await("Local seed did not open a real session") { main { tab.title == "Publication /seed" && tab.latestStateCopy != null } }
                drainStorage()
                val seedRevision = main { tab.checkpointRevision }
                fun state(url: String) = """{"history":{"entries":[{"url":"$url"}],"index":1}}"""
                main {
                    val session = requireNotNull(tab.session)
                    val delegate = requireNotNull(session.progressDelegate)
                    session.progressDelegate = object : GeckoSession.ProgressDelegate by delegate {
                        override fun onSessionStateChange(sess: GeckoSession, state: GeckoSession.SessionState) {}
                    }
                    tab.currentUrl = first
                    tab.latestStateCopy = state(first)
                    app.persistMetadataSnapshot()
                }
                drainStorage()
                main { app.requestCheckpoint(tab) }
                await("Synthetic eligible checkpoint not published") { main { tab.checkpointRevision > seedRevision } }
                val prior = main { tab.checkpointRevision }
                main {
                    val session = requireNotNull(tab.session)
                    requireNotNull(session.navigationDelegate).onLocationChange(session, newer, mutableListOf(), false)
                    app.requestCheckpoint(tab) // Engine copy still belongs to the older same-path search.
                }
                drainStorage()
                assertEquals("New document still advertises older encrypted search", 0L, row(tab)!!.checkpointRevision)
                assertEquals(0L, main { tab.checkpointRevision })
                assertEquals("https://www.google.com/search", row(tab)!!.safeUrl)
                main { tab.latestStateCopy = state(newer); app.requestCheckpoint(tab) }
                await("Latest synthetic document did not publish after invalidation") { main { tab.checkpointRevision > prior } }
                val current = main { tab.checkpointRevision }
                val loaded = app.recoveryStorage!!.load(tab.id.toString(), ownedWorkspace.toString(), current) as RecoveryStorage.LoadResult.Hit
                val expected = com.flowlynx.browser.recovery.RecoveryDestinationPolicy.produce(newer)
                assertEquals(expected, loaded.recoveryUrl)
                assertFalse(app.checkpointFile(tab.id).readText().contains("ordinary"))
                // The eviction writer also receives a delayed snapshot from the old document.
                main { app.createTab() }
                drainStorage()
                val beforeEviction = main { tab.checkpointRevision }
                main {
                    tab.latestStateCopy = state(first)
                    FlowlynxApp::class.java.getDeclaredMethod("evictVictimBounded", Tab::class.java)
                        .apply { isAccessible = true }.invoke(app, tab)
                }
                drainStorage()
                assertNull(main { tab.session })
                assertEquals("Eviction advertised a delayed same-path document", beforeEviction, row(tab)!!.checkpointRevision)
            }
        }
    }

    @Test fun failedSamePathAuthorityRetirementRetriesOnNextCheckpointRequest() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup not ready") { app.isStartupReady }
            val tab = createFixture()
            navigate("seed")
            await("Seed not loaded") { main { tab.latestStateCopy != null && tab.title == "Publication /seed" } }
            drainStorage()
            val repository = app.metadataRepository!!
            val field = FlowlynxApp::class.java.getDeclaredField("metadataRepository").apply { isAccessible = true }
            val before = main { tab.checkpointRevision }
            val first = "https://www.google.com/search?q=ordinary%20synthetic"
            val newer = "https://www.google.com/search"
            fun state(url: String) = """{"history":{"entries":[{"url":"$url"}],"index":1}}"""
            main {
                val session = requireNotNull(tab.session)
                val delegate = requireNotNull(session.progressDelegate)
                session.progressDelegate = object : GeckoSession.ProgressDelegate by delegate {
                    override fun onSessionStateChange(sess: GeckoSession, state: GeckoSession.SessionState) {}
                }
                tab.currentUrl = first
                tab.latestStateCopy = state(first)
                app.persistMetadataSnapshot()
            }
            drainStorage()
            main { app.requestCheckpoint(tab) }
            await("Eligible fixture did not commit") { main { tab.checkpointRevision > before } }
            val committed = main { tab.checkpointRevision }
            try {
                main {
                    field.set(app, null) // Test-only unavailable-authority failure, without closing the real database.
                    val session = requireNotNull(tab.session)
                    session.navigationDelegate!!.onLocationChange(session, newer, mutableListOf(), false)
                }
                drainStorage()
                assertEquals(committed, runBlocking { repository.browserDao().getTab(tab.id.toString())!!.checkpointRevision })
                main {
                    // Authority belongs to the surviving document owner even if its
                    // callback generation changes while durable retirement is unavailable.
                    tab.generation += 1
                    tab.latestStateCopy = state(newer)
                    app.requestCheckpoint(tab)
                }
                drainStorage()
                assertEquals("Failure advertised a new checkpoint", committed, main { tab.checkpointRevision })
            } finally { main { field.set(app, repository) } }
            main { app.requestCheckpoint(tab) }
            await("Next save request never recovered failed authority retirement") { main { tab.checkpointRevision > committed } }
            val loaded = app.recoveryStorage!!.load(tab.id.toString(), ownedWorkspace.toString(), main { tab.checkpointRevision }) as RecoveryStorage.LoadResult.Hit
            assertEquals(newer, loaded.recoveryUrl)
        }
    }

    @Test fun backgroundFlushBelongsToCurrentActivityAndSkipsRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Startup not ready") { app.isStartupReady }
            val tab = createFixture()
            navigate("seed")
            await("Seed page not loaded") { main { tab.title == "Publication /seed" } }
            val original = main { requireNotNull(tab.session) }
            // Command spy only; automatic checkpointing and real restart are tested on real sessions.
            val recorder = main { object : GeckoSession() {
                var flushes = 0
                override fun flushSessionState() {
                    // GeckoView also flushes while hiding. Count coordinator-issued
                    // commands so platform behavior cannot mask missing Activity wiring.
                    if (Thread.currentThread().stackTrace.any { it.className == FlowlynxApp::class.java.name }) flushes++
                }
            } }
            val oldActivity = main { app.uiCallbacks as MainActivity }
            try {
                main { tab.session = recorder }
                scenario.recreate()
                main {
                    assertEquals("Recreation flushed a retiring Activity", 0, recorder.flushes)
                    app.onUiBackgrounded(oldActivity)
                    assertEquals("Retired Activity flushed current recovery state", 0, recorder.flushes)
                }
                scenario.moveToState(Lifecycle.State.CREATED)
                main { assertEquals("Current Activity stop did not request fresh state", 1, recorder.flushes) }
            } finally { main { tab.session = original } }
        }
    }

    @Test fun prepareQuickExitWithOlderCheckpointAndDelayedNewSnapshot() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Startup not ready") { app.isStartupReady }
            val tab = createFixture()
            val background = main { app.createTab().also { app.switchToTab(0) } }
            navigate("seed")
            await("Seed page not loaded") { main { tab.title == "Publication /seed" && tab.latestStateCopy != null } }
            // Explicit durability is confined to the previous-page setup.
            main { app.persistMetadataSnapshot() }
            drainStorage()
            main { app.requestCheckpoint(tab) }
            await("Seed checkpoint not published") { main { tab.checkpointRevision > 0 } }
            drainStorage()
            val seedRevision = main { tab.checkpointRevision }
            val session = main { requireNotNull(tab.session) }
            main {
                val delegate = requireNotNull(session.progressDelegate)
                session.progressDelegate = object : GeckoSession.ProgressDelegate by delegate {
                    // Simulate the engine not supplying the new document snapshot before exit.
                    override fun onSessionStateChange(sess: GeckoSession, state: GeckoSession.SessionState) {}
                }
            }
            val entered = AtomicBoolean()
            val release = CompletableDeferred<Unit>().also { heldRelease = it }
            app.checkpointAuthorityBoundary = { entered.set(true); release.await() }
            main { app.requestCheckpoint(tab) } // A previous-document write already in flight.
            await("Old checkpoint write did not reach publication boundary") { entered.get() }
            val started = SystemClock.elapsedRealtime()
            navigate("redirect")
            await("Redirect location not committed") { main { tab.currentUrl == "$base/latest" } }
            // Background immediately at the observed location, without waiting for page/title/state.
            scenario.moveToState(Lifecycle.State.CREATED)
            release.complete(Unit)
            await("Backgrounded navigation did not publish safe metadata", 5_000) { row(tab)?.safeUrl == "$base/latest" }
            drainStorage()
            assertEquals("Old in-flight page checkpoint advertised after navigation", seedRevision, row(tab)!!.checkpointRevision)
            val old = app.recoveryStorage!!.load(tab.id.toString(), ownedWorkspace.toString(), seedRevision)
            assertTrue(old is RecoveryStorage.LoadResult.Hit)
            assertEquals("$base/seed", (old as RecoveryStorage.LoadResult.Hit).safeFallbackUrl)
            fixture.writeText(JSONObject().put("workspace", ownedWorkspace.toString())
                .put("tab", tab.id.toString()).put("background", background.id.toString())
                .put("originalWorkspace", originalWorkspace.toString()).put("preparePid", Process.myPid())
                .put("seedRevision", seedRevision).put("commitMillis", SystemClock.elapsedRealtime() - started).toString())
            preserveForRestart = true
            report("prepare", SystemClock.elapsedRealtime() - started)
        }
    }

    @Test fun freshProcessUsesNewSafeDestinationInsteadOfOlderCheckpoint() {
        assertEquals(ProcessStartup.State.NotStarted, app.startupState.value)
        val expected = JSONObject(fixture.readText())
        ownedWorkspace = UUID.fromString(expected.getString("workspace"))
        originalWorkspace = UUID.fromString(expected.getString("originalWorkspace"))
        assertNotEquals("Actual fresh process required", expected.getInt("preparePid"), Process.myPid())
        val stored = runBlocking { app.metadataRepository!!.browserDao().getTab(expected.getString("tab"))!! }
        assertEquals("$base/latest", stored.safeUrl)
        assertEquals(expected.getLong("seedRevision"), stored.checkpointRevision)
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Fresh startup not ready") { app.isStartupReady }
            val tab = main { app.activeTab() }
            assertEquals(expected.getString("workspace"), main { app.activeWorkspace().id.toString() })
            assertEquals(expected.getString("tab"), tab.id.toString())
            await("Fresh engine loaded stale checkpoint instead of latest path") { main { tab.title == "Publication /latest" } }
            main {
                assertEquals("$base/latest", tab.currentUrl)
                assertEquals(listOf(expected.getString("tab"), expected.getString("background")), app.activeWorkspace().tabs.map { it.id.toString() })
                assertEquals(1, app.residentSessionCount())
                assertTrue(app.workspaces.flatMap { it.tabs }.filter { it !== tab }.all { it.session == null })
            }
            report("verify")
        }
    }
}
