package com.example.flowlynx

import android.os.Looper
import android.os.SystemClock
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.workspaces.Workspace
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.util.Base64
import org.mozilla.geckoview.GeckoView
import android.view.ViewGroup
import android.view.MotionEvent
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.util.concurrent.atomic.AtomicReference

/** Production commands, isolated durable metadata, synthetic pages and recorded native commands. */
@RunWith(AndroidJUnit4::class)
class PendingDismissFlowsTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val app get() = context.applicationContext as FlowlynxApp
    private fun <T> main(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST") return result as T
    }
    private fun setField(name: String, value: Any?) {
        FlowlynxApp::class.java.getDeclaredField(name).apply { isAccessible = true }.set(app, value)
    }
    private fun field(name: String): Any? = FlowlynxApp::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.get(app)
    private var persistentJobs: Set<Job> = emptySet()
    private fun drain() = runBlocking {
        // Await launched fixture writers, not the application's permanent preference collectors.
        while (true) {
            val timer = main { field("pendingTimerJob") }
            val writers = app.metadataScope.coroutineContext[Job]!!.children
                .filter { it !in persistentJobs && it !== timer }.toList()
            if (writers.isEmpty()) break
            writers.joinAll()
        }
        app.tabCoordinator.serialized { }
    }
    private class RecordingSession(private val events: MutableList<String>, private val label: String) : GeckoSession() {
        var foregroundActive = false
        var closes = 0
        override fun setActive(value: Boolean) {
            assertEquals(Looper.getMainLooper(), Looper.myLooper())
            foregroundActive = value
            events.add("$label:$value")
        }
        override fun close() {
            assertEquals(Looper.getMainLooper(), Looper.myLooper())
            closes++
            foregroundActive = false
        }
    }
    private class RecordingMedia(session: GeckoSession) : MediaSession(session) {
        var pauses = 0
        var plays = 0
        override fun pause() { pauses++ }
        override fun play() { plays++ }
    }
    private class Fixture(val owner: Workspace, val other: Workspace, val tabs: List<Tab>,
                          val sessions: List<RecordingSession>, val events: MutableList<String>,
                          val repository: MetadataRepository, val preferencesFile: File)
    private fun fixture(block: (Fixture) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            val deadline = SystemClock.uptimeMillis() + 30_000
            while (!app.isStartupReady && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
            assertTrue(app.isStartupReady)
            persistentJobs = app.metadataScope.coroutineContext[Job]!!.children.toSet()
            main { app.commitPendingDismissals() }
            drain()
            val oldRepo = requireNotNull(app.metadataRepository)
            val oldPreferences = requireNotNull(app.appPreferences)
            val oldPointer = runBlocking { oldPreferences.activeWorkspaceId.first() }
            val oldWorkspaces = main { app.workspaces.toList() }
            val oldIndex = main { app.workspaceIndex }
            val callbacks = main { app.uiCallbacks }
            val name = "dismiss-${UUID.randomUUID()}.db"
            val db = Room.databaseBuilder(context, BrowserDatabase::class.java, name).build()
            val repo = MetadataRepository(db.browserDao())
            val preferencesFile = File(context.cacheDir, "dismiss-${UUID.randomUUID()}.preferences_pb")
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val preferences = AppPreferences(PreferenceDataStoreFactory.create(scope = scope) { preferencesFile })
            val events = mutableListOf<String>()
            val sessions = main { (0..2).map { RecordingSession(events, "tab$it") } }
            val tabs = (0..3).map { Tab(session = sessions.getOrNull(it)) }
            val owner = Workspace("Dismiss fixture", "🌐", tabs.toMutableList(), activeTabIndex = 1)
            val other = Workspace("Unaffected fixture", "🌐", mutableListOf(Tab()))
            try {
                main {
                    app.uiCallbacks = null
                    oldWorkspaces.flatMap { it.tabs }.forEach { it.session?.setActive(false) }
                    setField("metadataRepository", repo)
                    setField("appPreferences", preferences)
                    app.workspaces.clear()
                    app.workspaces.addAll(listOf(owner, other))
                    app.workspaceIndex = 0
                    app.activateForeground()
                    events.clear()
                }
                main { app.persistMetadataSnapshot() }
                drain()
                block(Fixture(owner, other, tabs, sessions, events, repo, preferencesFile))
            } finally {
                main {
                    app.commitPendingDismissals()
                    app.workspaces.filter { candidate -> oldWorkspaces.none { it === candidate } }
                        .flatMap { it.tabs }.forEach { tab ->
                        tab.session?.let { session -> session.setActive(false); session.close() }
                        tab.session = null
                    }
                }
                drain()
                main {
                    app.workspaces.clear(); app.workspaces.addAll(oldWorkspaces)
                    app.workspaceIndex = oldIndex
                    setField("metadataRepository", oldRepo)
                    setField("appPreferences", oldPreferences)
                    app.uiCallbacks = callbacks
                    app.activateForeground()
                }
                scope.cancel(); preferencesFile.delete(); db.close(); context.deleteDatabase(name)
                assertEquals(oldPointer, runBlocking { oldPreferences.activeWorkspaceId.first() })
            }
        }
    }
    private fun assertActive(f: Fixture, selected: Tab?) {
        assertSame(selected, f.owner.activeTabOrNull())
        val foreground = app.activeTabOrNull()?.session
        f.sessions.forEach { assertEquals(it === foreground, it.foregroundActive) }
    }

    @Test fun backgroundCloseAndActiveCloseReconcileResidentAndEmptySelections() = fixture { f -> main {
        app.closeTab(0)
        assertActive(f, f.tabs[1])
        assertFalse("C must never activate after closing background A", f.events.contains("tab2:true"))
        f.events.clear()
        app.closeTab(0)
        assertActive(f, f.tabs[2])
        assertTrue(f.events.indexOf("tab1:false") < f.events.indexOf("tab2:true"))
        app.closeTab(0)
        assertActive(f, f.tabs[3]) // nonresident foreground deactivates every session
        app.closeTab(0)
        assertActive(f, null)
        assertEquals(0, app.visibleTabCount())
    } }

    @Test fun rollingAdjacentMixedCloseAllAndRepeatedBatchesRestoreProductionOrder() = fixture { f -> main {
        for (dismissals in listOf(listOf(1, 2), listOf(2, 1), listOf(3, 0, 2, 1))) {
            for (original in dismissals) app.closeTab(f.owner.indexOfTab(f.tabs[original].id))
            app.undoPendingDismissals()
            assertEquals(f.tabs.map { it.id }, f.owner.tabs.map { it.id })
            assertEquals(0, app.pendingDismissCount())
        }
        f.owner.activeTabIndex = 2
        app.closeAllTabs()
        app.undoPendingDismissals()
        assertEquals(f.tabs.map { it.id }, f.owner.tabs.map { it.id })
        assertActive(f, f.tabs[2])
        app.closeTab(1)
        app.switchToTab(f.owner.indexOfTab(f.tabs[0].id))
        app.closeAllTabs()
        app.undoPendingDismissals()
        assertActive(f, f.tabs[0]) // selection immediately before Close All
    } }

    @Test fun sequentialEmptyingRestoresOriginalSelectionUntilExplicitlySuperseded() = fixture { f -> main {
        val priorRecency = f.tabs[1].lastActiveSeq
        app.closeTab(1) // selected B; automatic fallback C
        app.closeTab(1) // selected C; automatic fallback D
        app.closeTab(1) // selected D; automatic fallback A
        app.closeTab(0)
        app.undoPendingDismissals()
        assertEquals(f.tabs.map { it.id }, f.owner.tabs.map { it.id })
        assertActive(f, f.tabs[1])
        assertTrue(f.tabs[1].lastActiveSeq > priorRecency)
        app.closeTab(1)
        app.switchToTab(f.owner.indexOfTab(f.tabs[2].id)) // explicit C, even if already current
        app.closeAllTabs()
        app.undoPendingDismissals()
        assertActive(f, f.tabs[2])
    } }

    @Test fun queuedMarkersFollowRapidUndoRecloseAndCommitCommands() = fixture { f ->
        val locked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blocker = app.metadataScope.launch {
            app.tabCoordinator.serialized { locked.complete(Unit); release.await() }
        }
        runBlocking { locked.await() }
        try {
            main {
                app.closeTab(1)
                app.closeTab(1) // B and C are held
                app.undoPendingDismissals()
                app.closeTab(1) // B held again; old clear must precede this marker
            }
        } finally { release.complete(Unit) }
        runBlocking { blocker.join() }
        drain()
        runBlocking {
            assertEquals(listOf(f.tabs[1].id.toString()), f.repository.listAllPendingDismisses().map { it.id })
            assertTrue(f.repository.listVisibleTabs(f.owner.id.toString()).any { it.id == f.tabs[2].id.toString() })
        }
        main {
            app.commitPendingDismissals()
            app.commitPendingDismissals()
            assertEquals(1, f.sessions[1].closes)
        }
        drain()
        runBlocking {
            assertTrue(f.repository.listAllPendingDismisses().isEmpty())
            assertNull(f.repository.browserDao().getTab(f.tabs[1].id.toString()))
        }
    }

    @Test fun queuedCloseAllSnapshotsPreserveCheckpointAuthorityAndCommitCannotResurrectRows() = fixture { f ->
        runBlocking {
            for (tab in f.tabs) {
                val id = tab.id.toString()
                val owner = f.owner.id.toString()
                val revision = requireNotNull(f.repository.reserveCheckpointRevision(id, owner, 0L))
                assertTrue(f.repository.publishCheckpointRevision(id, owner, 0L, revision))
            }
        }
        fun withBlockedStorage(commands: () -> Unit) {
            val locked = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val blocker = app.metadataScope.launch {
                app.tabCoordinator.serialized { locked.complete(Unit); release.await() }
            }
            runBlocking { locked.await() }
            try { main(commands) } finally { release.complete(Unit) }
            runBlocking { blocker.join() }
            drain()
        }
        withBlockedStorage { app.closeAllTabs(); app.undoPendingDismissals() }
        runBlocking {
            for (tab in f.tabs) {
                val row = f.repository.browserDao().getTab(tab.id.toString())
                assertNotNull("Undo must retain each held durable row", row)
                assertEquals(1L, row?.checkpointRevision)
                assertEquals(1L, row?.checkpointSequence)
            }
        }
        withBlockedStorage {
            app.persistMetadataSnapshot() // stale full-list capture must precede retirement
            app.closeAllTabs()
            app.commitPendingDismissals()
            app.persistMetadataSnapshot()
        }
        runBlocking {
            assertTrue(f.repository.browserDao().listTabs(f.owner.id.toString()).isEmpty())
            assertTrue(f.repository.listAllPendingDismisses().isEmpty())
        }
        main { f.sessions.forEach { assertEquals(1, it.closes) } }
    }

    @Test fun productionReorderKeepsHeldAndVisibleOrders() = fixture { f -> main {
        val e = app.createTab()
        app.switchToTab(f.owner.indexOfTab(f.tabs[0].id))
        app.closeTab(f.owner.indexOfTab(f.tabs[1].id))
        app.closeTab(f.owner.indexOfTab(f.tabs[3].id))
        app.moveTab(2, 0) // survivors A,C,E become E,A,C
        app.moveTab(2, 1) // survivors E,C,A
        app.undoPendingDismissals()
        val restored = f.owner.tabs.map { it.id }
        assertEquals(listOf(e.id, f.tabs[2].id, f.tabs[0].id),
            restored.filterNot { it == f.tabs[1].id || it == f.tabs[3].id })
        assertEquals(listOf(f.tabs[1].id, f.tabs[3].id),
            restored.filter { it == f.tabs[1].id || it == f.tabs[3].id })
    } }

    @Test fun moveInExternalOpenAndEmptyNavigationSupersedePriorBatchSelection() = fixture { f ->
        val moved = runBlocking {
            withContext(Dispatchers.Main) {
                app.closeTab(1)
                val source = f.other.tabs.single()
                source.currentUrl = "https://selection.invalid/move"
                assertTrue(app.moveOneTabToWorkspace(source.id, 0))
                requireNotNull(f.owner.activeTabOrNull()).also { target ->
                    app.closeAllTabs(); app.undoPendingDismissals()
                    assertTrue("Move-in selection must survive Undo", f.owner.activeTabOrNull() === target)
                }
            }
        }
        main {
            app.closeTab(f.owner.indexOfTab(f.tabs[0].id))
            val external = requireNotNull(app.openExternalTab("https://selection.invalid/external", f.owner.id))
            app.closeAllTabs(); app.undoPendingDismissals()
            assertTrue("External-open selection must survive Undo", f.owner.activeTabOrNull() === external)
            app.closeAllTabs()
            app.navigate("https://selection.invalid/navigate")
            val navigated = requireNotNull(f.owner.activeTabOrNull())
            app.closeAllTabs(); app.undoPendingDismissals()
            assertTrue("Empty-workspace navigation selection must survive Undo", f.owner.activeTabOrNull() === navigated)
            assertTrue(f.owner.tabs.any { it === moved })
        }
    }

    @Test fun mixedPrivateStandardQueuedUndoAndCommitWriteOnlyStandardState() = fixture { f ->
        // Private identity exists only in this test's RAM; assertions never print it.
        val privateOwner = main { Workspace("Private fixture", "🌐", mutableListOf(Tab(isPrivate = true)), isPrivate = true)
            .also { app.workspaces.add(it) } }
        val privateTab = privateOwner.tabs.single()
        fun verifyNoPrivateWrites() = runBlocking {
            val privateWorkspaceId = privateOwner.id.toString()
            val privateTabId = privateTab.id.toString()
            assertTrue("Private workspace must remain RAM-only", f.repository.browserDao().getWorkspace(privateWorkspaceId) == null)
            assertTrue("Private tab must remain RAM-only", f.repository.browserDao().getTab(privateTabId) == null)
            assertTrue("Private pending markers must remain RAM-only", f.repository.listAllPendingDismisses().none {
                it.id == privateTabId || it.workspaceId == privateWorkspaceId })
            assertTrue("Private deletion markers must remain RAM-only", f.repository.browserDao().listAllDeletionMarkers().none {
                it.id == privateTabId || it.workspaceId == privateWorkspaceId })
            val preferences = requireNotNull(app.appPreferences)
            assertTrue("Private workspace pointer must remain RAM-only", preferences.activeWorkspaceId.first() != privateWorkspaceId)
            assertTrue("Private tab pointer must remain RAM-only", preferences.activeTabId(privateWorkspaceId).first() == null)
            // Scan the isolated preferences bytes too, without including private identifiers in failures.
            val preferencesBytes = f.preferencesFile.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue("Private identities must never enter preferences",
                !preferencesBytes.contains(privateWorkspaceId) && !preferencesBytes.contains(privateTabId))
        }
        val locked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { locked.complete(Unit); release.await() } }
        runBlocking { locked.await() }
        try {
            main {
                app.closeTab(1)
                app.switchToWorkspace(app.workspaces.indexOf(privateOwner))
                app.closeTab(0)
                app.undoPendingDismissals()
                assertTrue("Private Undo must restore its RAM owner", privateOwner.tabs.any { it === privateTab })
            }
        } finally { release.complete(Unit) }
        runBlocking { blocker.join() }
        drain()
        verifyNoPrivateWrites()
        main {
            app.closeAllTabs()
            app.switchToWorkspace(0)
            app.closeTab(f.owner.indexOfTab(f.tabs[1].id))
            app.commitPendingDismissals()
            assertTrue("Private commit must remove the held RAM entry", privateOwner.tabs.none { it === privateTab })
        }
        drain()
        verifyNoPrivateWrites()
        runBlocking { assertNull(f.repository.browserDao().getTab(f.tabs[1].id.toString())) }
    }

    @Test fun expiredObsoleteTimersCannotCommitTheRenewedLiveWindow() = fixture { f -> main {
        app.closeTab(1)
        val epoch = field("pendingBatchEpoch") as Long
        val expired = SystemClock.elapsedRealtime() - 1
        app.closeTab(1)
        app.expirePendingDismissals(epoch, expired) // obsolete deadline is already expired
        val liveDeadline = app.pendingExpiryUptime()
        setField("pendingExpiryUptime", expired)
        app.expirePendingDismissals(epoch - 1, expired) // matching expired deadline, obsolete epoch
        setField("pendingExpiryUptime", liveDeadline)
        assertEquals(2, app.pendingDismissCount())
        assertEquals(0, f.sessions[1].closes)
        assertEquals(0, f.sessions[2].closes)
        app.undoPendingDismissals()
        assertEquals(f.tabs.map { it.id }, f.owner.tabs.map { it.id })
    } }

    @Test fun newDismissAfterExpiredBatchCommitsOnlyTheOldHold() = fixture { f ->
        main {
            app.closeTab(1)
            setField("pendingExpiryUptime", SystemClock.elapsedRealtime() - 1)
            app.closeTab(f.owner.indexOfTab(f.tabs[2].id))
            assertEquals(1, f.sessions[1].closes)
            assertEquals(0, f.sessions[2].closes)
            assertEquals(1, app.pendingDismissCount())
        }
        drain()
        runBlocking {
            assertNull(f.repository.browserDao().getTab(f.tabs[1].id.toString()))
            assertEquals(listOf(f.tabs[2].id.toString()), f.repository.listAllPendingDismisses().map { it.id })
        }
        main {
            app.undoPendingDismissals()
            assertEquals(listOf(f.tabs[0].id, f.tabs[2].id, f.tabs[3].id), f.owner.tabs.map { it.id })
            assertEquals(1, f.sessions[1].closes)
            assertEquals(0, f.sessions[2].closes)
        }
    }

    @Test fun insertionSelectionAndWorkspaceSwitchRemainNewerThanUndo() = fixture { f -> main {
        app.closeTab(1); app.closeTab(1)
        val fresh = app.createTab()
        app.undoPendingDismissals()
        assertEquals(f.tabs.map { it.id } + fresh.id, f.owner.tabs.map { it.id })
        assertActive(f, fresh)
        app.closeAllTabs()
        app.switchToWorkspace(1)
        val otherSelected = app.activeTabOrNull()
        app.undoPendingDismissals()
        assertEquals(1, app.workspaceIndex)
        assertSame(otherSelected, app.activeTabOrNull())
        assertFalse(f.sessions.any { it.foregroundActive })
        assertEquals(f.tabs.map { it.id } + fresh.id, f.owner.tabs.map { it.id })
        assertTrue(f.other.tabs.size == 1)
    } }

    @Test fun multiOwnerBatchRestoresOwnersWithoutActivatingForeignHolds() = fixture { f -> main {
        f.tabs[2].session?.close(); f.tabs[2].session = null // keep the fixture within three residents
        val foreign = RecordingSession(f.events, "foreign")
        val heldOther = f.other.tabs.single().also { it.session = foreign }
        app.closeTab(1)
        app.switchToWorkspace(1)
        app.closeTab(0)
        val newer = app.createTab() // sessionless foreground in the current owner
        app.undoPendingDismissals()
        assertEquals(1, app.workspaceIndex)
        assertSame(newer, app.activeTabOrNull())
        assertEquals(f.tabs.map { it.id }, f.owner.tabs.map { it.id })
        assertEquals(listOf(heldOther.id, newer.id), f.other.tabs.map { it.id })
        assertFalse(f.sessions.any { it.foregroundActive })
        assertFalse(foreign.foregroundActive)
        assertEquals(0, foreign.closes)
    } }

    @Test fun staleTimerExpiredUndoRepeatedCommitAndEvictedHoldCloseOnce() = fixture { f ->
        main {
            app.closeTab(1)
            val epoch = field("pendingBatchEpoch") as Long
            val deadline = app.pendingExpiryUptime()
            app.closeTab(1)
            // An obsolete deadline and an obsolete batch must both be ignored.
            app.expirePendingDismissals(epoch, deadline - 1)
            app.expirePendingDismissals(epoch - 1, app.pendingExpiryUptime())
            app.expirePendingDismissals(epoch, app.pendingExpiryUptime()) // matching window, before expiry
            assertEquals(2, app.pendingDismissCount())
            app.undoPendingDismissals()
            app.closeTab(1)
            // Production pressure retirement of a held session, then commit must not close it again.
            FlowlynxApp::class.java.getDeclaredMethod("evictVictimBounded", Tab::class.java)
                .apply { isAccessible = true }.invoke(app, f.tabs[1])
            assertEquals(1, f.sessions[1].closes)
            setField("pendingExpiryUptime", SystemClock.elapsedRealtime() - 1)
            app.undoPendingDismissals() // delayed timer cannot extend the Undo window
            app.commitPendingDismissals()
            assertEquals(0, app.pendingDismissCount())
            assertEquals(1, f.sessions[1].closes)
            assertTrue(f.tabs[1].pendingDelete)
            assertFalse(f.owner.tabs.contains(f.tabs[1]))
            app.closeTab(f.owner.indexOfTab(f.tabs[2].id))
            app.commitPendingDismissals(); app.commitPendingDismissals()
            assertEquals(1, f.sessions[2].closes)
            assertSame(f.tabs[3], f.owner.activeTabOrNull())
        }
        drain()
        runBlocking {
            assertNull(f.repository.browserDao().getTab(f.tabs[1].id.toString()))
            assertNull(f.repository.browserDao().getTab(f.tabs[2].id.toString()))
            assertTrue(f.repository.listAllPendingDismisses().isEmpty())
        }
    }

    @Test fun realRollingTimerCommitsOnlyAfterTheResetWindow() = fixture { f ->
        main { app.closeTab(1) }
        SystemClock.sleep(1_700)
        main { app.closeTab(1) }
        SystemClock.sleep(2_500) // first deadline has elapsed, reset deadline has not
        main {
            assertEquals(2, app.pendingDismissCount())
            assertEquals(0, f.sessions[1].closes)
            assertEquals(0, f.sessions[2].closes)
        }
        val deadline = SystemClock.uptimeMillis() + 4_000
        while (main { app.pendingDismissCount() > 0 } && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
        main {
            assertEquals(0, app.pendingDismissCount())
            assertEquals(1, f.sessions[1].closes)
            assertEquals(1, f.sessions[2].closes)
            assertEquals(listOf(f.tabs[0].id, f.tabs[3].id), f.owner.tabs.map { it.id })
            assertTrue(f.other.tabs.size == 1)
        }
    }

    @Test fun dismissalRetiresVerifiedMediaPinAndWakeLockWithoutUndoPlayback() = fixture { f -> main {
        val tab = f.tabs[1]
        val media = RecordingMedia(requireNotNull(tab.session))
        FlowlynxApp::class.java.getDeclaredMethod("handleVerifiedAudioPlaying", UUID::class.java,
            Long::class.javaPrimitiveType, MediaSession::class.java).apply { isAccessible = true }
            .invoke(app, tab.id, tab.generation, media)
        assertEquals(tab.id, app.audioPinTabId)
        assertNotNull(field("audioWakeLock"))
        app.closeTab(1)
        assertEquals(1, media.pauses)
        assertNull(app.audioPinTabId)
        assertNull(field("audioWakeLock"))
        app.undoPendingDismissals()
        assertEquals(0, media.plays)
        assertEquals(1, media.pauses)
        assertNull(app.audioPinTabId)
    } }

    @Test fun realGeckoDismissedAudioRemainsPausedAfterUndo() = fixture { f ->
        val plays = AtomicInteger()
        val pauses = AtomicInteger()
        val pageState = AtomicReference("loading")
        val session = main {
            f.tabs[1].session?.close()
            app.createNewSession(f.owner.id, f.tabs[1]).also { session ->
                f.tabs[1].session = session
                val delegate = requireNotNull(session.mediaSessionDelegate)
                session.mediaSessionDelegate = object : MediaSession.Delegate {
                    override fun onActivated(s: GeckoSession, media: MediaSession) { delegate.onActivated(s, media) }
                    override fun onPlay(s: GeckoSession, media: MediaSession) {
                        plays.incrementAndGet(); delegate.onPlay(s, media)
                    }
                    override fun onPause(s: GeckoSession, media: MediaSession) {
                        pauses.incrementAndGet(); delegate.onPause(s, media)
                    }
                    override fun onStop(s: GeckoSession, media: MediaSession) { delegate.onStop(s, media) }
                    override fun onDeactivated(s: GeckoSession, media: MediaSession) { delegate.onDeactivated(s, media) }
                }
                session.contentDelegate = object : GeckoSession.ContentDelegate {
                    override fun onTitleChange(session: GeckoSession, title: String?) {
                        pageState.set(title ?: "untitled")
                    }
                }
                session.setActive(true)
            }
        }
        val view = main {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single()
            GeckoView(activity).also {
                activity.addContentView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                it.setSession(session)
            }
        }
        try {
            main {
                // Generated PCM, with playback started by an actual tap on the attached GeckoView.
                val samples = 80_000
                val wav = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN)
                wav.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray())
                    .putInt(16).putShort(1).putShort(1).putInt(8_000).putInt(16_000)
                    .putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
                repeat(samples) { sample ->
                    wav.putShort((kotlin.math.sin(sample * 2 * Math.PI * 440 / 8_000) * 8_000).toInt().toShort())
                }
                val tone = Base64.encodeToString(wav.array(), Base64.NO_WRAP)
                val html = "<meta name='viewport' content='width=device-width,initial-scale=1'><title>ready</title>" +
                    "<audio id='tone' loop src='data:audio/wav;base64,$tone' onplaying=\"document.title='playing'\" onpause=\"document.title='paused'\"></audio>" +
                    "<button style='position:fixed;inset:0;width:100%;height:100%' onclick=\"document.getElementById('tone').play().catch(e=>document.title=e.name)\">Play synthetic tone</button>" +
                    "<script>navigator.mediaSession.metadata=new MediaMetadata({title:'Synthetic audio'});</script>"
                session.loadUri("data:text/html;base64," + Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP))
            }
            fun awaitSignal(message: String, predicate: () -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 20_000
                while (!predicate() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
                assertTrue("$message (synthetic document state: ${pageState.get()})", predicate())
            }
            awaitSignal("Synthetic page must load before tapping") { pageState.get() == "ready" }
            val coordinates = main {
                val location = IntArray(2); view.getLocationOnScreen(location)
                (location[0] + view.width / 2).toFloat() to (location[1] + view.height / 2).toFloat()
            }
            val time = SystemClock.uptimeMillis()
            instrumentation.sendPointerSync(MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, coordinates.first, coordinates.second, 0))
            instrumentation.sendPointerSync(MotionEvent.obtain(time, time + 100, MotionEvent.ACTION_UP, coordinates.first, coordinates.second, 0))
            awaitSignal("Synthetic native audio must start before dismissal") { plays.get() > 0 }
            main {
                assertEquals(f.tabs[1].id, app.audioPinTabId)
                app.closeTab(1)
                view.releaseSession()
                assertNull(app.audioPinTabId)
                assertNull(field("audioWakeLock"))
            }
            awaitSignal("Production dismissal must pause native media") { pauses.get() > 0 && pageState.get() == "paused" }
            val playCount = plays.get()
            main {
                app.undoPendingDismissals()
                app.switchToTab(f.owner.indexOfTab(f.tabs[1].id))
                view.setSession(session)
                assertSame(session, app.activeTabOrNull()?.session)
            }
            SystemClock.sleep(1_000)
            assertEquals("Undo and foreground reactivation must not resume native audio", playCount, plays.get())
            assertEquals("paused", pageState.get())
            main {
                assertNull(app.audioPinTabId)
                assertNull(field("audioWakeLock"))
                view.releaseSession()
                app.closeTab(f.owner.indexOfTab(f.tabs[1].id)); app.commitPendingDismissals()
                assertFalse(session.isOpen)
            }
        } finally {
            main { view.releaseSession(); (view.parent as? ViewGroup)?.removeView(view) }
        }
    }

    @Test fun realGeckoSyntheticPageSurvivesBackgroundCloseUndoAndClosesOnCommit() = fixture { f ->
        val loaded = AtomicBoolean(false)
        val session = main {
            // Three live residents remain within the production bound.
            f.tabs[1].session?.close()
            f.tabs[1].session = app.createNewSession(f.owner.id, f.tabs[1])
            requireNotNull(f.tabs[1].session).also {
                it.contentDelegate = object : GeckoSession.ContentDelegate {
                    override fun onTitleChange(session: GeckoSession, title: String?) {
                        if (title == "Dismiss smoke") loaded.set(true)
                    }
                }
                it.loadUri("data:text/html,<title>Dismiss smoke</title><p>Synthetic undo page</p>")
            }
        }
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (!loaded.get() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
        assertTrue("Real Gecko must load the synthetic document", loaded.get())
        main {
            app.closeTab(0)
            assertSame(session, app.activeTabOrNull()?.session)
            app.undoPendingDismissals()
            assertTrue(session.isOpen)
            assertSame(session, f.tabs[1].session)
            app.closeTab(1)
            app.undoPendingDismissals()
            assertSame(session, f.tabs[1].session)
            assertTrue(session.isOpen)
            app.closeTab(f.owner.indexOfTab(f.tabs[1].id))
            app.commitPendingDismissals()
            assertFalse(session.isOpen)
            assertNull(f.tabs[1].session)
            assertTrue(f.other.tabs.size == 1)
        }
    }

    @Test fun batchCloseTabsAndImmediatePrivateCloseAllWipeEnforceCoordinatorAuthorities() = fixture { f ->
        val originalIds = f.tabs.map { it.id }
        main {
            val closed = app.closeTabs(listOf(f.tabs[0].id, f.tabs[2].id))
            assertEquals(2, closed)
            assertEquals(2, app.pendingDismissCount())
            assertEquals(listOf(f.tabs[1].id, f.tabs[3].id), f.owner.tabs.map { it.id })
            app.undoPendingDismissals()
            assertEquals(0, app.pendingDismissCount())
            assertEquals(originalIds, f.owner.tabs.map { it.id })
        }
        val privEvents = mutableListOf<String>()
        val privSessions = main { (0..1).map { RecordingSession(privEvents, "priv$it") } }
        val privTabs = (0..1).map { Tab(session = privSessions[it], isPrivate = true) }
        val privWorkspace = main {
            Workspace("Private wipe", "🔒", privTabs.toMutableList(), activeTabIndex = 0, isPrivate = true)
                .also { app.workspaces.add(it) }
        }
        main {
            app.switchToWorkspace(app.workspaces.indexOf(privWorkspace))
            // Put one private tab into RAM hold, leave the other live, then Close All Private Tabs.
            app.closeTab(1)
            assertEquals(1, app.pendingDismissCount())
            app.closeAllTabs()
            assertEquals("Private Close All must empty workspace immediately", 0, privWorkspace.tabs.size)
            assertEquals("Private Close All must clear private RAM holds with zero Undo", 0, app.pendingDismissCount())
            assertEquals(0L, app.pendingExpiryUptime())
            assertTrue("All private sessions must close immediately", privSessions.all { it.closes == 1 && !it.foregroundActive })
            assertTrue("All private tab refs must be cleared", privTabs.all { it.session == null && it.pendingDelete && !it.pendingDismiss })
        }
        drain()
        runBlocking {
            val privWsId = privWorkspace.id.toString()
            assertNull(f.repository.browserDao().getWorkspace(privWsId))
            assertTrue(f.repository.listAllPendingDismisses().none { it.workspaceId == privWsId })
            assertTrue(f.repository.browserDao().listAllDeletionMarkers().none { it.workspaceId == privWsId })
        }
    }

    @Test fun privateBatchCloseAndCloseAllPreserveLiveStandardUndoAndReloadActiveTabGuards() = fixture { f ->
        main {
            // Put one standard tab into rolling Undo.
            app.closeTab(0)
            assertEquals(1, app.pendingDismissCount())
            val standardDeadline = app.pendingExpiryUptime()
            assertTrue(standardDeadline > 0L)

            // Private batch close adds RAM hold; Private Close All wipes private holds without clobbering standard Undo.
            val privSessions = (0..1).map { RecordingSession(mutableListOf(), "mixPriv$it") }
            val privTabs = (0..1).map { Tab(session = privSessions[it], isPrivate = true) }
            val privWs = Workspace("Mixed Private", "🔒", privTabs.toMutableList(), activeTabIndex = 0, isPrivate = true)
                .also { app.workspaces.add(it) }
            app.switchToWorkspace(app.workspaces.indexOf(privWs))
            assertEquals(1, app.closeTabs(listOf(privTabs[1].id)))
            assertEquals(2, app.pendingDismissCount())
            app.closeAllTabs()
            assertEquals(0, privWs.tabs.size)
            assertFalse(app.hasPendingDismissForWorkspace(privWs.id))
            assertEquals("Standard rolling Undo hold must survive private wipe", 1, app.pendingDismissCount())
            assertTrue(app.pendingExpiryUptime() > 0L)
            assertTrue(privSessions.all { it.closes == 1 })

            // Switch back to standard and verify reloadActiveTab guards.
            app.switchToWorkspace(0)
            val active = requireNotNull(app.activeTabOrNull())
            active.currentUrl = ""
            active.recoveryFallbackUrl = ""
            assertFalse("Blank tab must not reload", app.reloadActiveTab())
            active.loadFailed = true
            active.retryInFlight = true
            assertFalse("retryInFlight loadFailed tab must return false", app.reloadActiveTab())
            active.loadFailed = false
            active.retryInFlight = false
            active.currentUrl = ""
            active.recoveryFallbackUrl = "https://fallback.example/"
            assertTrue("Fallback-only URL must dispatch retryDestination", app.reloadActiveTab())
        }
    }
}
