package com.example.flowlynx

import android.os.SystemClock
import android.os.Bundle
import android.graphics.Bitmap
import com.flowlynx.browser.tabs.TabPreviewCache
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.storage.*
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.workspaces.Workspace
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import com.flowlynx.browser.permissions.SitePermissions
import java.util.concurrent.atomic.AtomicInteger
import java.io.File
import java.util.UUID

/** Production entry/replay, real SQLite/files and controllable phase boundaries. */
@RunWith(AndroidJUnit4::class)
class BrowsingDataPurgeFlowsTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp
    private val args get() = InstrumentationRegistry.getArguments()
    private fun <T> main(block: () -> T): T {
        var value: T? = null
        instrumentation.runOnMainSync { value = block() }
        @Suppress("UNCHECKED_CAST") return value as T
    }
    private fun field(name: String): Any? = FlowlynxApp::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.get(app)
    private fun set(name: String, value: Any?) = FlowlynxApp::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.set(app, value)
    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 25_000
        while (SystemClock.uptimeMillis() < deadline && !condition()) SystemClock.sleep(25)
        assertTrue(message, condition())
    }
    private fun drain() = runBlocking {
        val tail = main { field("pendingDismissStorageTail") as? Job }
        withTimeout(20_000) { tail?.join(); app.tabCoordinator.serialized { } }
    }
    private class RecordedSession : GeckoSession() {
        var closes = 0
        var failDeactivate = false
        var failClose = false
        override fun setActive(active: Boolean) { if (!active && failDeactivate) error("Injected deactivation failure") }
        override fun close() { closes++; if (failClose) error("Injected close failure") }
    }
    private data class Fixture(val repo: MetadataRepository, val db: BrowserDatabase,
        val owner: Workspace, val other: Workspace, val tabs: List<Tab>, val session: RecordedSession,
        val storage: RecoveryStorage, val activity: MainActivity)

    private fun fixture(test: (Fixture) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup did not finish") { app.isStartupReady }
            main { app.commitPendingDismissals() }; drain()
            val original = listOf("metadataRepository", "appPreferences", "permissionStore", "recoveryStorage", "purgingWorkspaceIds",
                "purgeAdmissionCounts", "lastConfirmedPurge", "metadataSnapshotDeferred", "privateGlobalVerified", "purgeBoundary", "purgeEngineClear", "purgeEngineResult").associateWith(::field)
            val originalPermissionCache = main { (field("permissionDecisionCache") as Map<*, *>).toMap() }
            val owners = main { app.workspaces.toList() }
            val index = main { app.workspaceIndex }
            val callbacks = main { app.uiCallbacks }
            val name = "purge-${UUID.randomUUID()}.db"
            val db = Room.databaseBuilder(instrumentation.targetContext, BrowserDatabase::class.java, name).build()
            val repo = MetadataRepository(db.browserDao())
            val preferencesFile = File(instrumentation.targetContext.cacheDir, "purge-${UUID.randomUUID()}.preferences_pb")
            val preferencesScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val preferences = AppPreferences(PreferenceDataStoreFactory.create(scope = preferencesScope) { preferencesFile })
            val session = main { RecordedSession() }
            val tabs = listOf(Tab(session = session), Tab(), Tab())
            tabs.forEach { it.currentUrl = "https://purge.invalid/history"; it.recoveryFallbackUrl = it.currentUrl }
            val owner = Workspace("Purge fixture", "🌐", tabs.toMutableList())
            val other = Workspace("Purge unaffected", "🌐", mutableListOf(Tab(currentUrl = "https://control.invalid/keep")))
            val dir = File(instrumentation.targetContext.cacheDir, "purge-${UUID.randomUUID()}").apply { mkdirs() }
            val storage = RecoveryStorage(dir, object : RecoveryStorage.CryptoProvider {
                override fun encrypt(plaintext: ByteArray, aad: ByteArray) = RecoveryStorage.CryptoProvider.Payload(byteArrayOf(1), plaintext)
                override fun decrypt(nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray) = ciphertext
            })
            try {
                main {
                    app.uiCallbacks = null
                    (field("permissionDecisionCache") as MutableMap<*, *>).clear()
                    owners.flatMap { it.tabs }.forEach { it.session?.setActive(false) }
                    set("metadataRepository", repo); set("appPreferences", preferences); set("permissionStore", PermissionStore(db.browserDao()))
                    set("recoveryStorage", storage); set("purgingWorkspaceIds", emptySet<UUID>())
                    app.workspaces.clear(); app.workspaces.addAll(listOf(owner, other)); app.workspaceIndex = 0
                    app.privateGlobalVerified = false
                    app.notifyToolbarState()
                    app.persistMetadataSnapshot()
                }
                drain()
                test(Fixture(repo, db, owner, other, tabs, session, storage, callbacks as MainActivity))
            } finally {
                main { app.purgeBoundary = null; app.purgeEngineClear = null; app.purgeEngineResult = null; session.failClose = false; session.failDeactivate = false; app.uiCallbacks = null; app.commitPendingDismissals() }; drain()
                main {
                    app.workspaces.flatMap { it.tabs }.forEach { it.session?.close() }
                    app.workspaces.clear(); app.workspaces.addAll(owners); app.workspaceIndex = index
                    original.filterKeys { it != "purgeAdmissionCounts" }.forEach { (key, value) -> set(key, value) }
                    @Suppress("UNCHECKED_CAST") (field("purgeAdmissionCounts") as MutableMap<UUID, Int>).clear()
                    @Suppress("UNCHECKED_CAST") val permissionCache = field("permissionDecisionCache") as MutableMap<Any, Any>
                    permissionCache.clear(); originalPermissionCache.forEach { (key, value) -> permissionCache[key!!] = value!! }
                    app.uiCallbacks = callbacks
                    app.notifyToolbarState()
                    app.activateForeground()
                }
                preferencesScope.cancel(); preferencesFile.delete()
                db.close(); instrumentation.targetContext.deleteDatabase(name); dir.deleteRecursively()
            }
        }
    }
    private fun purge(categories: Set<BrowsingDataPurge.Category>, all: Boolean = false): Boolean {
        val done = CompletableDeferred<Boolean>()
        main { app.clearBrowsingData(categories, if (all) BrowsingDataPurge.Scope.ALL_WORKSPACES
            else BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { done.complete(it) } }
        return runBlocking { withTimeout(20_000) { done.await() } }
    }

    @Test fun insertionFailureHasNoRetirementEngineOrMetadataEffects() = fixture { f ->
        val dao = object : BrowserDao by f.db.browserDao() {
            override suspend fun upsertPurgeMarker(marker: BrowsingDataPurgeMarker) { error("Injected marker failure") }
        }
        val beforeRows = runBlocking { f.db.browserDao().listTabs(f.owner.id.toString()) }
        var engineCalls = 0
        main { set("metadataRepository", MetadataRepository(dao)); set("metadataSnapshotDeferred", true); app.purgeEngineClear = { engineCalls++; true } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY, BrowsingDataPurge.Category.CACHE), all = true))
        assertEquals(0, f.session.closes)
        assertEquals(0, engineCalls)
        drain()
        runBlocking { assertEquals(beforeRows, f.db.browserDao().listTabs(f.owner.id.toString())) }
        assertEquals(0L, f.tabs[0].generation)
        assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl)
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()); assertEquals("https://purge.invalid/history", f.db.browserDao().getTab(f.tabs[0].id.toString())!!.safeUrl) }
        main { assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()) }
    }

    @Test fun registeredReplayDoesNotDeadlockAndIncludesHeldRetiredAndTemporaryOwners() = fixture { f ->
        main { app.closeTab(1) }; drain()
        val retired = UUID.randomUUID().toString()
        runBlocking {
            f.db.browserDao().upsertDeletionMarker(TabDeletionMarker(retired, f.owner.id.toString(), 1))
            f.repo.markBrowsingDataPurge(f.owner.id.toString(), BrowsingDataPurge.HISTORY_BIT)
        }
        val all = f.tabs.map { it.id.toString() } + retired
        all.forEach { id -> File(f.storage.dir(), "$id.state").writeText("fixture"); File(f.storage.dir(), "$id.state.tmp").writeText("fixture") }
        val unaffected = f.other.tabs.single().id.toString()
        File(f.storage.dir(), "$unaffected.state").writeText("fixture")
        // Exercise the application-registered handler while its dispatcher owns the gate.
        runBlocking { withTimeout(20_000) { app.tabCoordinator.replayStartupHandlers() } }
        runBlocking { withTimeout(2_000) { app.tabCoordinator.serialized { } } }
        all.forEach { assertFalse(File(f.storage.dir(), "$it.state").exists()); assertFalse(File(f.storage.dir(), "$it.state.tmp").exists()) }
        assertTrue(File(f.storage.dir(), "$unaffected.state").exists())
        main { app.undoPendingDismissals(); assertTrue(f.owner.tabs.all { it.currentUrl.isEmpty() && it.recoveryFallbackUrl.isEmpty() }) }
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()); assertEquals("https://control.invalid/keep", f.db.browserDao().getTab(unaffected)!!.safeUrl) }
    }

    @Test fun liveHistoryPurgeThenUndoReturnsTheHeldTabWithoutHistoryOrArtifacts() = fixture { f ->
        val held = f.tabs[1]
        val heldId = held.id.toString()
        val control = f.other.tabs.single()
        val controlId = control.id.toString()
        val artifact = File(f.storage.dir(), "$heldId.state").apply { writeText("owned checkpoint fixture") }
        val temporary = File(f.storage.dir(), "$heldId.state.tmp").apply { writeText("owned temporary fixture") }
        val legacyTemp = File(instrumentation.targetContext.filesDir, "sessions/$heldId.state.tmp")
            .apply { parentFile!!.mkdirs(); writeText("legacy temporary fixture") }
        val controlArtifact = File(f.storage.dir(), "$controlId.state").apply {
            writeBytes(ByteArray((RecoveryStorage.MAX_FILE_BYTES + 1).toInt()))
        }
        runBlocking {
            val prior = f.db.browserDao().getTab(controlId)!!
            f.db.browserDao().upsertTab(prior.copy(checkpointRevision = 4, checkpointSequence = 4))
        }
        main { app.closeTab(1); assertTrue(held.pendingDismiss); assertFalse(f.owner.tabs.any { it === held }) }
        drain()
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        main {
            assertEquals(1, app.pendingDismissCount())
            app.undoPendingDismissals()
            assertTrue("Undo must actually restore the held object", f.owner.tabs.any { it === held })
            assertFalse(held.pendingDismiss)
            assertEquals("", held.currentUrl)
            assertEquals("", held.recoveryFallbackUrl)
            assertNull(held.latestStateCopy)
            assertEquals(0L, held.checkpointRevision)
        }
        drain()
        assertFalse(artifact.exists()); assertFalse(temporary.exists()); assertFalse(legacyTemp.exists())
        assertTrue(controlArtifact.exists())
        runBlocking {
            assertEquals("", f.db.browserDao().getTab(heldId)!!.safeUrl)
            assertEquals(4L, f.db.browserDao().getTab(controlId)!!.checkpointRevision)
            assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty())
        }
    }

    @Test fun engineFailureAndNewSelectionRetainOutstandingCategoryUnionThenReplayEngine() = fixture { f ->
        var calls = 0
        main { app.purgeEngineClear = { calls++; false } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY), all = true))
        runBlocking { assertEquals(BrowsingDataPurge.CACHE_BIT or BrowsingDataPurge.HISTORY_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
        main { app.purgeEngineClear = { calls++; true } }
        runBlocking { withTimeout(20_000) { app.replayBrowsingDataPurgeMarkersBeforeExpose() } }
        assertEquals(3, calls)
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()); app.tabCoordinator.serialized { } }
    }

    @Test fun permissionDeletionFailureAloneKeepsObligationAfterObservedEngineSuccess() = fixture { f ->
        val dao = object : BrowserDao by f.db.browserDao() {
            override suspend fun deletePermissionsForWorkspace(workspaceId: String) { error("Injected permission failure") }
        }
        var globalCalls = 0
        main { set("permissionStore", PermissionStore(dao)); app.purgeEngineClear = { globalCalls++; true } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true))
        assertEquals(1, globalCalls)
        runBlocking { assertEquals(BrowsingDataPurge.COOKIES_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
    }

    @Test fun unsupportedFreshContextRequestHasNoEffectsButCommittedObligationsRemain() = fixture { f ->
        var globalCalls = 0
        main { app.purgeEngineClear = { globalCalls++; true } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA)))
        assertEquals(0, globalCalls)
        assertEquals(0, f.session.closes)
        assertEquals(0L, f.tabs[0].generation)
        runBlocking {
            assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty())
            f.repo.markBrowsingDataPurge(f.owner.id.toString(), BrowsingDataPurge.COOKIES_BIT)
            assertTrue(runCatching { withTimeout(20_000) { app.replayBrowsingDataPurgeMarkersBeforeExpose() } }.isFailure)
            assertEquals(BrowsingDataPurge.COOKIES_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories)
        }
        assertEquals(0, globalCalls)
    }

    @Test fun realFileDeletionFailureKeepsObligationAndRetriesIdempotently() = fixture { f ->
        val artifact = File(f.storage.dir(), "${f.tabs[0].id}.state").apply { writeText("structural fixture") }
        assertTrue(f.storage.dir().setWritable(false, false))
        try {
            assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
            assertTrue(artifact.exists())
            runBlocking { assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size) }
        } finally { assertTrue(f.storage.dir().setWritable(true, true)) }
        runBlocking { withTimeout(10_000) { app.replayBrowsingDataPurgeMarkersBeforeExpose() } }
        assertFalse(artifact.exists())
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
    }

    @Test fun stalePreviewCaptureCannotRepublishRetiredOwnerAndOtherPreviewSurvives() = fixture { f ->
        val affected = f.tabs[0].id
        val unaffected = f.other.tabs.single().id
        main {
            TabPreviewCache.configure()
            listOf(affected, unaffected).forEach { id ->
                assertTrue(TabPreviewCache.putOnDeactivate(id, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888), false))
            }
        }
        main { app.purgeEngineClear = { true } }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
        main {
            MainActivity::class.java.getDeclaredMethod("capturePreviewForSession", GeckoSession::class.java)
                .apply { isAccessible = true }.invoke(f.activity, f.session)
            assertFalse(TabPreviewCache.hasPreview(affected))
            assertFalse(TabPreviewCache.hasPreview(unaffected))
            assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
            TabPreviewCache.remove(unaffected)
        }
    }

    @Test fun delayedCheckpointAuthorityAndSnapshotCannotPublishAfterPurge() = fixture { f ->
        val tabId = f.tabs[0].id.toString()
        val workspaceId = f.owner.id.toString()
        val oldEpoch = f.repo.snapshotOwnershipEpoch()
        val reserved = runBlocking { f.repo.reserveCheckpointRevision(tabId, workspaceId, 0)!! }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        runBlocking {
            assertFalse(f.repo.publishCheckpointRevision(tabId, workspaceId, 0, reserved))
            f.repo.saveWorkspaceSnapshot(workspaceId, "Purge fixture", "🌐", "system", 0,
                listOf(TabSnapshot("https://stale.invalid/", "stale.invalid", tabId)), expectedOwnershipEpoch = oldEpoch)
            assertEquals("", f.db.browserDao().getTab(tabId)!!.safeUrl)
            assertEquals("https://control.invalid/keep", f.db.browserDao().getTab(f.other.tabs.single().id.toString())!!.safeUrl)
        }
    }

    @Test fun unknownArtifactFailureWithholdsSuccessAndRetainsMarker() = fixture { f ->
        File(f.storage.dir(), "${UUID.randomUUID()}.state").writeText("unowned corrupt fixture")
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        runBlocking { assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size); app.tabCoordinator.serialized { } }
    }

    @Test fun delayedNativeStateLocationAndTitleCannotRewritePurgedOwner() = fixture { f ->
        val tab = f.tabs[0]
        val retired = main {
            tab.session?.close()
            app.createNewSession(f.owner.id, tab).also { tab.session = it }
        }
        val stateDelegate = main { requireNotNull(retired.progressDelegate) }
        val locationDelegate = main { requireNotNull(retired.navigationDelegate) }
        val titleDelegate = main { requireNotNull(retired.contentDelegate) }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        main {
            stateDelegate.onSessionStateChange(retired, requireNotNull(GeckoSession.SessionState.fromString(
                "{\"history\":{\"entries\":[{\"url\":\"https://stale.invalid/history\"}],\"index\":1}}")))
            locationDelegate.onLocationChange(retired, "https://stale.invalid/history", mutableListOf(), false)
            titleDelegate.onTitleChange(retired, "Stale synthetic title")
            assertNull(tab.latestStateCopy)
            assertEquals("", tab.currentUrl)
            assertEquals("", tab.title)
            assertNull(tab.session)
            app.requestCheckpoint(tab)
        }
        drain()
        runBlocking { assertEquals("", f.db.browserDao().getTab(tab.id.toString())!!.safeUrl) }
        assertTrue(f.storage.dir().listFiles()!!.isEmpty())
    }

    @Test fun queuedPurgeKeepsAdmissionGuardUntilItsOwnWorkSettles() = fixture { f ->
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = CompletableDeferred<Boolean>()
        val second = CompletableDeferred<Boolean>()
        var retirements = 0
        main {
            app.purgeBoundary = { phase -> if (phase == "sessions-retired" && retirements++ == 0) { reached.complete(Unit); release.await() } }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) {
                assertTrue("The queued operation still requires admission fencing", f.owner.id in (field("purgingWorkspaceIds") as Set<*>))
                first.complete(it)
            }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { second.complete(it) }
        }
        runBlocking { withTimeout(10_000) { reached.await() }; release.complete(Unit); withTimeout(20_000) { assertTrue(first.await()); assertTrue(second.await()) } }
        main { assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()); app.purgeBoundary = null }
    }

    @Test fun cancellationAfterCommitKeepsObligationAndReleasesCoordinatorGate() = fixture { f ->
        val reached = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Boolean>()
        main {
            app.purgeBoundary = { phase -> if (phase == "marker-committed") { reached.complete(Unit); awaitCancellation() } }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { done.complete(it) }
        }
        runBlocking { withTimeout(10_000) { reached.await() } }
        val job = main { field("pendingDismissStorageTail") as Job }
        job.cancel()
        runBlocking {
            withTimeout(10_000) { job.join(); assertFalse(done.await()); app.tabCoordinator.serialized { } }
            assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size)
        }
        main { app.purgeBoundary = null }
        runBlocking { withTimeout(10_000) { app.replayBrowsingDataPurgeMarkersBeforeExpose() } }
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
    }

    @Test fun engineTimeoutKeepsObligationAndIgnoresLateNativeCompletion() = fixture { f ->
        val result = main { GeckoResult<Void>() }
        val deliveries = AtomicInteger()
        val done = CompletableDeferred<Boolean>()
        main {
            app.purgeEngineResult = { result }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.CACHE), BrowsingDataPurge.Scope.ALL_WORKSPACES) {
                deliveries.incrementAndGet(); done.complete(it)
            }
        }
        runBlocking { withTimeout(15_000) { assertFalse(done.await()) }; assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size) }
        main { result.complete(null) }
        drain()
        assertEquals(1, deliveries.get())
        runBlocking { assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size); withTimeout(2_000) { app.tabCoordinator.serialized { } } }
    }

    @Test fun failedRetryWithUnreadableMarkerStorePreservesPriorAdmissionGuard() = fixture { f ->
        main { app.purgeEngineClear = { false } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
        val dao = object : BrowserDao by f.db.browserDao() {
            override suspend fun getPurgeMarker(scopeKey: String): BrowsingDataPurgeMarker? = error("Injected marker read outage")
            override suspend fun listPurgeMarkers(): List<BrowsingDataPurgeMarker> = error("Injected marker list outage")
        }
        main { set("metadataRepository", MetadataRepository(dao)) }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        main {
            assertTrue(f.owner.id in (field("purgingWorkspaceIds") as Set<*>))
            assertTrue(runCatching { app.createNewSession(f.owner.id, f.tabs[0]) }.isFailure)
            assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty())
        }
        runBlocking { assertEquals(BrowsingDataPurge.CACHE_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
    }

    @Test fun unsupportedConfirmedSelectionCannotRetryThePreviousSuccessfulSelection() = fixture { f ->
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        val generation = f.tabs[0].generation
        assertFalse(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA)))
        assertEquals(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), app.lastPurgeSelection()!!.categories)
        val done = CompletableDeferred<Boolean>()
        main { app.retryBrowsingDataPurge { done.complete(it) } }
        runBlocking { withTimeout(5_000) { assertFalse(done.await()) }; assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
        assertEquals(generation, f.tabs[0].generation)
    }

    @Test fun rejectedNativeGeckoResultRetainsObligation() = fixture { f ->
        val result = main { GeckoResult<Void>().also { it.completeExceptionally(IllegalStateException("Injected engine rejection")) } }
        main { app.purgeEngineResult = { result } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
        runBlocking { assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size); app.tabCoordinator.serialized { } }
    }

    @Test fun cancellationDuringPredecessorWaitFinalizesExactlyOnceWithoutPurgeEffects() = fixture { f ->
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val predecessor = app.metadataScope.launch { started.complete(Unit); release.await() }
        runBlocking { started.await() }
        val deliveries = AtomicInteger()
        val done = CompletableDeferred<Boolean>()
        try {
            val queued = main {
                set("pendingDismissStorageTail", predecessor)
                app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) {
                    deliveries.incrementAndGet(); done.complete(it)
                }
                (field("pendingDismissStorageTail") as Job).also { it.cancel() }
            }
            runBlocking { withTimeout(10_000) { queued.join(); assertFalse(done.await()); app.tabCoordinator.serialized { } } }
            assertEquals(1, deliveries.get())
            assertEquals(0, f.session.closes)
            assertEquals(0L, f.tabs[0].generation)
            main { assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()); assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()) }
            runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
        } finally { release.complete(Unit); runBlocking { predecessor.join() } }
    }

    @Test fun coveringGlobalReplaySettlesOnlyCompletedScopedCategoriesBeforeOlderScopedWork() = fixture { f ->
        runBlocking {
            f.repo.markBrowsingDataPurge(f.owner.id.toString(), BrowsingDataPurge.COOKIES_BIT or BrowsingDataPurge.HISTORY_BIT)
            f.repo.markBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.COOKIES_BIT)
        }
        var calls = 0
        main { app.purgeEngineClear = { calls++; true } }
        runBlocking { withTimeout(20_000) { app.replayBrowsingDataPurgeMarkersBeforeExpose() }; assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
        assertEquals(1, calls)
        main { assertEquals("", f.tabs[0].currentUrl); assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()) }
    }

    @Test fun globalSiteDataCleanupIncludesDurableOwnerAbsentFromRamBeforeReconcilingItsMarker() = fixture { f ->
        val hiddenId = UUID.randomUUID().toString()
        runBlocking {
            f.db.browserDao().upsertWorkspace(WorkspaceEntity(hiddenId, "Durable hidden owner", "🌐", "system", 2, 1, 1))
            f.db.browserDao().upsertOriginPermission(OriginPermissionEntity(hiddenId, "https://hidden.invalid",
                SitePermissions.Capability.CAMERA.storageKey, SitePermissions.Decision.ALLOW.storageValue, 1))
            f.repo.markBrowsingDataPurge(hiddenId, BrowsingDataPurge.COOKIES_BIT)
        }
        main { assertTrue(app.workspaces.none { it.id.toString() == hiddenId }); app.purgeEngineClear = { true } }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true))
        runBlocking {
            assertNull(f.db.browserDao().getOriginPermission(hiddenId, "https://hidden.invalid", SitePermissions.Capability.CAMERA.storageKey))
            assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty())
            assertNotNull(f.db.browserDao().getWorkspace(hiddenId))
        }
        main { assertFalse(UUID.fromString(hiddenId) in (field("purgingWorkspaceIds") as Set<*>)) }
    }

    @Test fun partialGlobalCompletionRetainsUnselectedScopedCategories() = fixture { f ->
        runBlocking { f.repo.markBrowsingDataPurge(f.owner.id.toString(), BrowsingDataPurge.COOKIES_BIT or BrowsingDataPurge.HISTORY_BIT) }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY), all = true))
        runBlocking { assertEquals(BrowsingDataPurge.COOKIES_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
    }

    @Test fun retirementAndPresentationFailuresDoNotSkipLaterOwnersOrCompletion() = fixture { f ->
        val later = main { RecordedSession().also { f.tabs[1].session = it } }
        main {
            f.session.failDeactivate = true; f.session.failClose = true
            app.uiCallbacks = java.lang.reflect.Proxy.newProxyInstance(FlowlynxApp.UiCallbacks::class.java.classLoader,
                arrayOf(FlowlynxApp.UiCallbacks::class.java)) { _, _, _ -> error("Injected UI delivery failure") } as FlowlynxApp.UiCallbacks
        }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        assertEquals(1, later.closes)
        assertEquals(1, f.session.closes)
        main { assertSame(f.session, f.tabs[0].session); app.uiCallbacks = null; f.session.failDeactivate = false; f.session.failClose = false }
        runBlocking { assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size); withTimeout(20_000) { app.replayBrowsingDataPurgeMarkersBeforeExpose() } }
        assertEquals(2, f.session.closes)
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
    }

    @Test fun suspendedValidNavigationIsGuardedWhileUnrelatedSnapshotStillPublishes() = fixture { f ->
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Boolean>()
        main {
            app.purgeBoundary = { phase -> if (phase == "marker-committed") { reached.complete(Unit); release.await() } }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { done.complete(it) }
        }
        try {
            runBlocking { withTimeout(10_000) { reached.await() } }
            main {
                app.navigate("https://purge.invalid/valid-new-path")
                assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl)
                assertTrue(runCatching { app.createNewSession(f.owner.id, f.tabs[0]) }.isFailure)
                app.workspaceIndex = 1
                app.navigate("https://control.invalid/valid-new-path")
                assertEquals("https://control.invalid/valid-new-path", f.other.tabs.single().currentUrl)
                app.persistMetadataSnapshot()
            }
        } finally { release.complete(Unit); main { app.purgeBoundary = null } }
        runBlocking { withTimeout(20_000) { assertTrue(done.await()) } }; drain()
        runBlocking { assertEquals("https://control.invalid/valid-new-path", f.db.browserDao().getTab(f.other.tabs.single().id.toString())!!.safeUrl) }
    }

    @Test fun unrelatedSnapshotCapturedBeforeFailedCommitPhaseStillPublishesWhileOwnerStaysGuarded() = fixture { f ->
        val locked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { locked.complete(Unit); release.await() } }
        runBlocking { locked.await() }
        val done = CompletableDeferred<Boolean>()
        main {
            app.purgeBoundary = { phase -> if (phase == "marker-committed") error("Injected post-commit interruption") }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { done.complete(it) }
            f.other.tabs.single().currentUrl = "https://control.invalid/pre-commit-change"
            app.persistMetadataSnapshot()
        }
        release.complete(Unit)
        runBlocking { blocker.join(); withTimeout(20_000) { assertFalse(done.await()) } }
        main { app.purgeBoundary = null }; drain()
        runBlocking {
            assertEquals("https://control.invalid/pre-commit-change", f.db.browserDao().getTab(f.other.tabs.single().id.toString())!!.safeUrl)
            assertEquals(1, f.repo.listBrowsingDataPurgeMarkers().size)
        }
        main { assertTrue(f.owner.id in (field("purgingWorkspaceIds") as Set<*>)) }
    }

    @Test fun temporaryCleanupIncludesOrphanLegacyOwnershipAndPreservesCommittedHistory() = fixture { f ->
        val id = f.tabs[0].id.toString()
        val state = File(f.storage.dir(), "$id.state").apply { writeText("committed fixture") }
        val temp = File(f.storage.dir(), "$id.state.tmp").apply { writeText("candidate fixture") }
        val orphan = UUID.randomUUID().toString()
        val legacy = File(instrumentation.targetContext.filesDir, "sessions/$orphan.state.tmp").apply {
            parentFile!!.mkdirs(); writeText("{\"tab\":\"$orphan\",\"ws\":\"${f.owner.id}\"}")
        }
        main { app.purgeEngineClear = { true } }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
        assertTrue(state.exists()); assertFalse(temp.exists()); assertFalse(legacy.exists())
    }

    @Test fun orphanLegacyHistoryArtifactsAreRemovedWithStructuralOwnership() = fixture { f ->
        val orphan = UUID.randomUUID().toString()
        val legacy = File(instrumentation.targetContext.filesDir, "sessions/$orphan.state").apply {
            parentFile!!.mkdirs(); writeText("{\"tab\":\"$orphan\",\"ws\":\"${f.owner.id}\"}")
        }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        assertFalse(legacy.exists())
    }

    @Test fun permissionChoicesBeforeAdmissionSurviveUnselectedCategoriesAndMarkerFailure() {
        for (mode in listOf("history", "cache", "marker-failure")) fixture { f ->
            val locked = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { locked.complete(Unit); release.await() } }
            runBlocking { locked.await() }
            val done = CompletableDeferred<Boolean>()
            if (mode == "marker-failure") {
                val dao = object : BrowserDao by f.db.browserDao() {
                    override suspend fun upsertPurgeMarker(marker: BrowsingDataPurgeMarker) { error("Injected admission failure") }
                }
                main { set("metadataRepository", MetadataRepository(dao)) }
            }
            main {
                app.setSitePermission(f.owner.id.toString(), "https://choice.invalid", SitePermissions.Capability.CAMERA,
                    SitePermissions.Decision.ALLOW, null, false)
                app.clearBrowsingData(setOf(if (mode == "cache") BrowsingDataPurge.Category.CACHE else BrowsingDataPurge.Category.HISTORY),
                    if (mode == "cache") BrowsingDataPurge.Scope.ALL_WORKSPACES else BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { done.complete(it) }
                app.purgeEngineClear = { true }
            }
            release.complete(Unit)
            runBlocking { blocker.join(); withTimeout(20_000) { assertEquals(mode != "marker-failure", done.await()) } }
            drain()
            runBlocking { assertEquals(SitePermissions.Decision.ALLOW.storageValue,
                f.db.browserDao().getOriginPermission(f.owner.id.toString(), "https://choice.invalid", SitePermissions.Capability.CAMERA.storageKey)!!.decision) }
        }
    }

    @Test fun permissionsDuringSiteDataPurgeCannotRepersistAfterCleanup() = fixture { f ->
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Boolean>()
        main {
            app.purgeEngineClear = { true }
            app.purgeBoundary = { phase -> if (phase == "sessions-retired") { reached.complete(Unit); release.await() } }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), BrowsingDataPurge.Scope.ALL_WORKSPACES) { done.complete(it) }
        }
        try {
            runBlocking { withTimeout(10_000) { reached.await() } }
            main { app.setSitePermission(f.owner.id.toString(), "https://stale-choice.invalid", SitePermissions.Capability.CAMERA,
                SitePermissions.Decision.ALLOW, null, false) }
        } finally { release.complete(Unit); main { app.purgeBoundary = null } }
        runBlocking { withTimeout(20_000) { assertTrue(done.await()) } }; drain()
        runBlocking { assertNull(f.db.browserDao().getOriginPermission(f.owner.id.toString(), "https://stale-choice.invalid", SitePermissions.Capability.CAMERA.storageKey)) }
    }

    @Test fun privateOnlyHistoryAndPermissionsNeverReachDaoOrFiles() = fixture { f ->
        val privateTab = Tab(isPrivate = true, currentUrl = "https://private.invalid/")
        val privateOwner = Workspace("Private", "🌐", mutableListOf(privateTab), isPrivate = true)
        val daoReads = AtomicInteger()
        val dao = object : BrowserDao by f.db.browserDao() {
            override suspend fun listPurgeMarkers(): List<BrowsingDataPurgeMarker> {
                daoReads.incrementAndGet(); return f.db.browserDao().listPurgeMarkers()
            }
            override suspend fun getPurgeMarker(scopeKey: String): BrowsingDataPurgeMarker? {
                daoReads.incrementAndGet(); return f.db.browserDao().getPurgeMarker(scopeKey)
            }
            override suspend fun listWorkspaces(): List<WorkspaceEntity> {
                daoReads.incrementAndGet(); return f.db.browserDao().listWorkspaces()
            }
            override suspend fun listTabs(workspaceId: String): List<TabEntity> {
                daoReads.incrementAndGet(); return f.db.browserDao().listTabs(workspaceId)
            }
        }
        main { set("metadataRepository", MetadataRepository(dao)); app.workspaces.add(privateOwner); app.workspaceIndex = app.workspaces.lastIndex }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        assertEquals("Scoped private history must not read durable metadata", 0, daoReads.get())
        assertFalse(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA))) // unobservable private engine effect
        runBlocking {
            assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty())
            assertNull(f.db.browserDao().getWorkspace(privateOwner.id.toString()))
            assertNull(f.db.browserDao().getTab(privateTab.id.toString()))
        }
        assertTrue(f.storage.dir().listFiles()!!.isEmpty())
        assertEquals("", privateTab.currentUrl)
        // A private operation inheriting a durable global guard must still reconcile and retain it.
        runBlocking { f.repo.markBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.CACHE_BIT) }
        main { set("purgingWorkspaceIds", setOf(privateOwner.id)) }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        assertTrue("A prior global guard must trigger durable reconciliation", daoReads.get() > 0)
        main { assertTrue(privateOwner.id in (field("purgingWorkspaceIds") as Set<*>)) }
        runBlocking { assertEquals(BrowsingDataPurge.CACHE_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
        assertEquals(0, f.session.closes)
        assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl)
    }

    // Host supplies checkpointBaseUrl, force-stops between methods, and keeps its synthetic server up.
    @Test fun freshProcessSeedAtBoundary() {
        val boundary = args.getString("purgeRestartBoundary")
        val base = args.getString("checkpointBaseUrl")
        assumeTrue(boundary != null && base != null)
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Startup failed") { app.isStartupReady }
            main { app.createWorkspace("Purge restart affected", "🌐"); app.createTab(); assertEquals(1, app.activeWorkspace().visibleCount()) }
            val owner = main { app.activeWorkspace() }
            val tab = main { app.activeTab() }
            for (path in listOf("purge-a", "purge-b")) {
                main { (app.uiCallbacks as MainActivity).onGoCLicked("$base/$path") }
                await("Real Gecko synthetic page did not load") { main { tab.title == "Checkpoint /$path" } }
            }
            main { app.persistMetadataSnapshot() }; drain()
            main { tab.session?.flushSessionState() }
            await("Native snapshot missing") { main { tab.latestStateCopy != null } }
            main { app.requestCheckpoint(tab) }
            await("Native checkpoint did not commit") { main { tab.checkpointRevision > 0 } }
            main { app.createWorkspace("Purge restart unaffected", "🌐"); app.createTab(); assertEquals(1, app.activeWorkspace().visibleCount()) }
            val control = main { app.activeTab() }
            main { (app.uiCallbacks as MainActivity).onGoCLicked("$base/purge-control") }
            await("Unaffected real Gecko control failed") { main { control.title == "Checkpoint /purge-control" } }
            main { app.persistMetadataSnapshot() }; drain()
            main { control.session?.flushSessionState() }
            await("Unaffected native snapshot missing") { main { control.latestStateCopy != null } }
            main { app.requestCheckpoint(control) }
            await("Unaffected native checkpoint missing") { main { control.checkpointRevision > 0 } }
            main { app.switchToWorkspace(app.workspaces.indexOf(owner)); app.closeTab(0) }; drain()
            // The held native session and its ciphertext must be retired/deleted by live purge or replay.
            if (boundary == "engine-dispatched") assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
            val reached = CompletableDeferred<Unit>()
            main {
                app.purgeBoundary = { phase -> if (phase == boundary) { reached.complete(Unit); awaitCancellation() } }
                app.clearBrowsingData(if (boundary == "engine-dispatched") setOf(BrowsingDataPurge.Category.CACHE)
                    else setOf(BrowsingDataPurge.Category.HISTORY), if (boundary == "engine-dispatched")
                    BrowsingDataPurge.Scope.ALL_WORKSPACES else BrowsingDataPurge.Scope.ACTIVE_WORKSPACE)
            }
            runBlocking { withTimeout(20_000) { reached.await() } }
            instrumentation.sendStatus(2, Bundle().apply { putString("purgeBoundaryReached", boundary) })
            // The host force-stops this process while production execution remains suspended.
            SystemClock.sleep(60_000)
            fail("Host must force-stop at the reported suspended purge boundary")
        }
    }

    @Test fun freshProcessReplayCannotRecoverPurgedNativeHistory() {
        assumeTrue(args.getString("purgeRestartBoundary") != null)
        assertEquals(ProcessStartup.State.NotStarted, app.startupState.value)
        val repository = requireNotNull(app.metadataRepository)
        val owners = runBlocking { repository.listWorkspacesOrdered() }
        val affected = owners.single { it.name == "Purge restart affected" }
        val control = owners.single { it.name == "Purge restart unaffected" }
        val affectedIds = runBlocking { repository.purgeInventory(affected.id).map { it.tabId } }
        val beforeControl = runBlocking { repository.browserDao().listTabs(control.id).single() }
        assertTrue(beforeControl.checkpointRevision > 0)
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Fresh process replay failed") { app.isStartupReady }
            runBlocking {
                assertTrue(repository.listBrowsingDataPurgeMarkers().isEmpty())
                affectedIds.forEach { assertFalse(app.recoveryStorage!!.stateFile(it).exists()); assertFalse(File(app.recoveryStorage!!.dir(), "$it.state.tmp").exists()) }
                assertTrue(repository.browserDao().listTabs(affected.id).all { it.safeUrl.isEmpty() && it.checkpointRevision == 0L })
                val after = repository.browserDao().getTab(beforeControl.id)!!
                assertEquals(beforeControl.safeUrl, after.safeUrl)
                assertEquals(beforeControl.checkpointRevision, after.checkpointRevision)
                assertTrue(app.recoveryStorage!!.load(after.id, after.workspaceId, after.checkpointRevision) is RecoveryStorage.LoadResult.Hit)
            }
            main {
                val workspace = app.workspaces.single { it.id.toString() == control.id }
                app.switchToWorkspace(app.workspaces.indexOf(workspace))
            }
            await("Unaffected native recovery failed") { main { app.activeTab().title == "Checkpoint /purge-control" } }
            main { assertTrue(app.workspaces.single { it.id.toString() == affected.id }.tabs.all { it.currentUrl.isEmpty() && it.latestStateCopy == null }) }
        }
    }
    @Test fun everyUnsupportedWorkspaceSelectionHasNoEffects() = fixture { f ->
        val before = runBlocking { f.db.browserDao().listTabs(f.owner.id.toString()) }
        val state = File(f.storage.dir(), "${f.tabs[0].id}.state").apply { writeText("fixture") }
        var calls = 0
        main { app.purgeBoundary = { calls++ }; app.purgeEngineClear = { calls++; true } }
        for (bits in listOf(2, 3, 4, 5, 6, 7)) {
            assertFalse(purge(BrowsingDataPurge.categoriesFromBits(bits)))
            assertEquals(0, calls); assertEquals(0, f.session.closes)
            assertEquals(0L, f.tabs[0].generation); assertTrue(state.exists())
            main { assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()) }
        }
        runBlocking { assertEquals(before, f.db.browserDao().listTabs(f.owner.id.toString())); assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
    }

    @Test fun retryAfterSwitchKeepsConfirmedWorkspaceAndCategories() = fixture { f ->
        main { app.purgeBoundary = { if (it == "marker-committed") error("Injected interruption") } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY)))
        val operation = main { app.lastConfirmedPurge()!! }
        main { app.workspaceIndex = 1; app.purgeBoundary = null }
        val done = CompletableDeferred<Boolean>()
        main { app.retryBrowsingDataPurge { done.complete(it) } }
        runBlocking { withTimeout(20_000) { assertTrue(done.await()) } }
        assertEquals(BrowsingDataPurge.Target.Workspace(f.owner.id), operation.target)
        assertEquals("", f.tabs[0].currentUrl)
        assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
        assertEquals(0L, f.other.tabs.single().generation)
    }

    @Test fun missingConfirmedTargetClearsOnlyMatchingRetryState() = fixture { f ->
        val operation = main { app.confirmBrowsingDataPurge(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) }
        main { app.workspaces.remove(f.owner); app.workspaceIndex = 0 }
        val done = CompletableDeferred<FlowlynxApp.PurgeOutcome>()
        main { app.retryBrowsingDataPurge(operation) { done.complete(it) } }
        val result = runBlocking { withTimeout(10_000) { done.await() } }
        assertEquals(BrowsingDataPurge.TARGET_MISSING, result.errorCode)
        main { assertNull(app.lastConfirmedPurge()); assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()) }
        assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
    }

    @Test fun emptyWorkspaceWrapperReportsUnavailableInsteadOfThrowing() = fixture { _ ->
        main {
            app.workspaces.clear()
            var callbacks = 0
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) {
                assertFalse(it); callbacks++
            }
            assertEquals(1, callbacks); assertEquals("purge-unavailable", app.lastBrowsingDataPurgeError)
        }
    }

    @Test fun queuedPrivateOwnerRejectsGlobalEngineBeforeCommitAndFlushesNewStandardOwner() = fixture { f ->
        val locked = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { locked.complete(Unit); release.await() } }
        runBlocking { locked.await() }
        val done = CompletableDeferred<Boolean>()
        var phases = 0; var engine = 0
        val created = main {
            app.purgeBoundary = { phases++ }; app.purgeEngineClear = { engine++; true }
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.CACHE), BrowsingDataPurge.Scope.ALL_WORKSPACES) { done.complete(it) }
            val standard = app.createWorkspace("Queued standard", "🌐")
            app.createPrivateWorkspace("Queued private", "🔒")
            standard
        }
        release.complete(Unit)
        runBlocking { withTimeout(20_000) { assertFalse(done.await()); blocker.join() } }; drain()
        assertEquals(0, phases); assertEquals(0, engine); assertEquals(0, f.session.closes)
        assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl)
        main { assertEquals(BrowsingDataPurge.BLOCKED_PRIVATE_GLOBAL, app.lastBrowsingDataPurgeError); assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()); assertNotNull(f.db.browserDao().getWorkspace(created.id.toString())) }
    }

    @Test fun privateOwnerAtMarkerCommitRetainsDebtWithoutRetirement() = fixture { f ->
        var engine = 0
        main {
            app.purgeEngineClear = { engine++; true }
            app.purgeBoundary = { if (it == "marker-committed") withContext(Dispatchers.Main) { app.createPrivateWorkspace("During commit", "🔒") } }
        }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
        assertEquals(0, engine); assertEquals(0, f.session.closes); assertEquals(0L, f.tabs[0].generation)
        runBlocking { assertEquals(BrowsingDataPurge.CACHE_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
        main { assertEquals(BrowsingDataPurge.BLOCKED_PRIVATE_GLOBAL, app.lastBrowsingDataPurgeError); assertTrue(f.owner.id in (field("purgingWorkspaceIds") as Set<*>)); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
    }

    @Test fun effectiveGlobalMarkerEngineDebtIsBlockedWithPrivateOwners() = fixture { f ->
        runBlocking { f.repo.markBrowsingDataPurge(BrowsingDataPurge.ALL_SCOPE_KEY, BrowsingDataPurge.CACHE_BIT) }
        var phases = 0
        main { app.createPrivateWorkspace("Private debt control", "🔒"); app.purgeBoundary = { phases++ } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.HISTORY), all = true))
        assertEquals(0, phases); assertEquals(0, f.session.closes)
        runBlocking { assertEquals(BrowsingDataPurge.CACHE_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories); assertEquals("https://purge.invalid/history", f.db.browserDao().getTab(f.tabs[0].id.toString())!!.safeUrl) }
        main { assertTrue(f.owner.id in (field("purgingWorkspaceIds") as Set<*>)); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
    }

    @Test fun queuedActualTargetDeletionReportsMissingAndKeepsNewerRetry() = fixture { f ->
        val locked = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { locked.complete(Unit); release.await() } }
        runBlocking { locked.await() }
        val old = CompletableDeferred<FlowlynxApp.PurgeOutcome>(); val newer = CompletableDeferred<Boolean>()
        lateinit var operationB: BrowsingDataPurge.ConfirmedPurge
        main {
            val operationA = app.confirmBrowsingDataPurge(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE)
            app.clearConfirmedBrowsingData(operationA) { old.complete(it) }
            assertTrue(app.deleteWorkspace(f.owner.id))
            operationB = app.confirmBrowsingDataPurge(setOf(BrowsingDataPurge.Category.CACHE), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE)
            app.clearBrowsingData(operationB) { newer.complete(it) }
        }
        release.complete(Unit)
        runBlocking { withTimeout(20_000) { assertEquals(BrowsingDataPurge.TARGET_MISSING, old.await().errorCode); assertFalse(newer.await()); blocker.join() } }; drain()
        main { assertSame(operationB, app.lastConfirmedPurge()); assertEquals(BrowsingDataPurge.BLOCKED_WORKSPACE_CACHE, app.lastBrowsingDataPurgeError); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
        assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
    }

    @Test fun markerInsertionFailureFlushesDeferredWorkspaceCreation() = fixture { f ->
        val locked = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val blocker = app.metadataScope.launch { app.tabCoordinator.serialized { locked.complete(Unit); release.await() } }
        runBlocking { locked.await() }
        val dao = object : BrowserDao by f.db.browserDao() { override suspend fun upsertPurgeMarker(marker: BrowsingDataPurgeMarker) { error("Injected insertion failure") } }
        val done = CompletableDeferred<Boolean>()
        val created = main {
            set("metadataRepository", MetadataRepository(dao))
            app.clearBrowsingData(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ALL_WORKSPACES) { done.complete(it) }
            app.createWorkspace("Deferred insertion control", "🌐")
        }
        release.complete(Unit)
        runBlocking { withTimeout(20_000) { assertFalse(done.await()); blocker.join() } }; drain()
        assertEquals(0, f.session.closes); assertEquals(0L, f.tabs[0].generation)
        runBlocking { assertNotNull(f.db.browserDao().getWorkspace(created.id.toString())); assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
        main { assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
    }

    @Test fun throwingPermissionDaoRetryDeletesDecisionAndInvalidatesCache() = fixture { f ->
        val origin = "https://permission-control.invalid"
        main { app.setSitePermission(f.owner.id.toString(), origin, SitePermissions.Capability.CAMERA, SitePermissions.Decision.ALLOW, null, false) }
        drain()
        val dao = object : BrowserDao by f.db.browserDao() { override suspend fun deletePermissionsForWorkspace(workspaceId: String) { error("Injected permission deletion") } }
        main { set("permissionStore", PermissionStore(dao)); app.purgeEngineClear = { true } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true))
        runBlocking { assertNotNull(f.db.browserDao().getOriginPermission(f.owner.id.toString(), origin, SitePermissions.Capability.CAMERA.storageKey)); assertEquals(BrowsingDataPurge.COOKIES_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
        main { set("permissionStore", PermissionStore(f.db.browserDao())) }
        val done = CompletableDeferred<Boolean>(); main { app.retryBrowsingDataPurge { done.complete(it) } }
        runBlocking { withTimeout(20_000) { assertTrue(done.await()) }; assertNull(f.db.browserDao().getOriginPermission(f.owner.id.toString(), origin, SitePermissions.Capability.CAMERA.storageKey)); assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
        main { assertTrue((field("permissionDecisionCache") as Map<*, *>).isEmpty()) }
    }

    @Test fun privateCategoriesPreserveUnselectedPermissionsAndSiteDataClearsBothStores() = fixture { _ ->
        val privateOwner = main { app.createPrivateWorkspace("Permission private", "🔒") }
        val origin = "https://private-permission.invalid"
        main { app.setSitePermission(privateOwner.id.toString(), origin, SitePermissions.Capability.CAMERA, SitePermissions.Decision.ALLOW, null, true) }
        drain()
        val beforeCache = main { (field("permissionDecisionCache") as Map<*, *>).toMap() }
        fun assertKept() {
            runBlocking { assertEquals(SitePermissions.Decision.ALLOW, app.siteDecisionsFor(privateOwner.id.toString(), origin, true)[SitePermissions.Capability.CAMERA]) }
            main { assertEquals(beforeCache, field("permissionDecisionCache")) }
        }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.HISTORY))); assertKept()
        assertFalse(purge(setOf(BrowsingDataPurge.Category.CACHE))); assertKept()
        assertFalse(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true)); assertKept()
        main { app.privateGlobalVerified = true; app.purgeEngineClear = { true } }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true)); assertKept()
        assertTrue(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true))
        runBlocking { assertTrue(app.siteDecisionsFor(privateOwner.id.toString(), origin, true).isEmpty()) }
        main { assertTrue((field("permissionDecisionCache") as Map<*, *>).isEmpty()) }
    }

    @Test fun globalTargetIncludesOwnersOpenedWhileEngineClearsWithExactFlags() = fixture { f ->
        lateinit var created: Workspace
        var flags = 0L
        main { app.purgeEngineClear = { received -> flags = received; withContext(Dispatchers.Main) { created = app.createWorkspace("During engine", "🌐"); app.createTab(); assertEquals(1, created.visibleCount()); app.navigate("https://blocked.invalid"); assertTrue(created.tabs.single().currentUrl.isEmpty()); assertNull(created.tabs.single().session) }; true } }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true)); drain()
        assertEquals(BrowsingDataPurge.ENGINE_ALL_CACHES, flags)
        assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl); assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
        runBlocking { assertNotNull(f.db.browserDao().getWorkspace(created.id.toString())) }
        main { assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
    }

    @Test fun globalSiteDataPreservesHistoryArtifactsAndPreviewsWithExactFlags() = fixture { f ->
        var flags = 0L
        val committed = File(f.storage.dir(), "${f.tabs[0].id}.state").apply { writeText("fixture") }
        main { TabPreviewCache.configure(); assertTrue(TabPreviewCache.putOnDeactivate(f.tabs[0].id, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888), false)); app.purgeEngineClear = { flags = it; true } }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true))
        assertEquals(BrowsingDataPurge.globalEngineFlagsFor(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA)), flags)
        assertEquals(0L, flags and BrowsingDataPurge.ENGINE_ALL_CACHES)
        assertTrue(committed.exists()); assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl)
        main { assertTrue(TabPreviewCache.hasPreview(f.tabs[0].id)); TabPreviewCache.remove(f.tabs[0].id) }
    }
    private fun findNode(text: String): android.view.accessibility.AccessibilityNodeInfo? {
        fun visit(node: android.view.accessibility.AccessibilityNodeInfo, exact: Boolean): android.view.accessibility.AccessibilityNodeInfo? {
            val values = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
            if (values.any { if (exact) it == text else it.contains(text) }) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it, exact)?.let { found -> return found } }
            return null
        }
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
        return visit(root, true) ?: visit(root, false)
    }
    private fun clickText(text: String) {
        await("Visible control missing: $text") { findNode(text) != null }
        var node = findNode(text)!!
        while (!node.isClickable && node.parent != null) node = node.parent
        assertTrue("Control could not be clicked: $text", node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    @Test fun liveCapabilityChangesUpdateAlreadyOpenSelectionDialog() = fixture { f ->
        main { MainActivity::class.java.getDeclaredMethod("showClearBrowsingDataSettings").apply { isAccessible = true }.invoke(f.activity) }
        clickText("Cache")
        await("Workspace cache did not block Continue with its reason") {
            findNode("Continue")?.isEnabled == false && findNode("cannot clear cached files for just one workspace") != null
        }
        clickText("History")
        await("Mixed workspace history/cache did not remain blocked with its reason") {
            findNode("Continue")?.isEnabled == false && findNode("cannot clear cached files for just one workspace") != null
        }
        clickText("All workspaces")
        await("Supported global cache did not enable Continue") { findNode("Continue")?.isEnabled == true }
        val privateOwner = main { app.createPrivateWorkspace("Live capability", "🔒") }
        await("Private capability did not update visible dialog") { findNode("has not demonstrated") != null && findNode("Continue")?.isEnabled == false }
        main { assertTrue(app.closePrivateWorkspace(privateOwner.id)) }
        await("Removing private owner did not restore Continue") { findNode("Continue")?.isEnabled == true && findNode("has not demonstrated") == null }
        clickText("Cancel")
        assertEquals(0, f.session.closes)
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
    }

    @Test fun overlappingActivityFailureRetriesOriginatingOperationAfterSwitch() = fixture { f ->
        val reached = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        main {
            app.purgeBoundary = { if (it == "marker-committed") { reached.complete(Unit); release.await(); error("Injected A interruption") } }
            MainActivity::class.java.getDeclaredMethod("showClearBrowsingDataConfirm", Set::class.java, BrowsingDataPurge.Scope::class.java)
                .apply { isAccessible = true }.invoke(f.activity, setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE)
            app.workspaceIndex = 1
        }
        await("Confirmation did not name A") { findNode("Purge fixture only") != null }
        clickText("Clear data")
        runBlocking { withTimeout(20_000) { reached.await() } }
        val operationB = main {
            app.confirmBrowsingDataPurge(setOf(BrowsingDataPurge.Category.CACHE), BrowsingDataPurge.Scope.ACTIVE_WORKSPACE).also {
                MainActivity::class.java.getDeclaredMethod("runBrowsingDataPurge", BrowsingDataPurge.ConfirmedPurge::class.java, Boolean::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(f.activity, it, false)
            }
        }
        await("B blocked failure missing its frozen target/category") {
            findNode("just one workspace") != null && findNode("Purge unaffected only") != null && findNode("Clears cached files and tab previews") != null
        }
        release.complete(Unit)
        await("A failure missing its frozen target/category") {
            findNode("Nothing was claimed complete") != null && findNode("Purge fixture only") != null && findNode("Clears page history and saved restore state") != null
        }
        main { assertSame(operationB, app.lastConfirmedPurge()); app.purgeBoundary = null }
        clickText("Try again")
        await("A retry did not clear its history") { main { f.tabs[0].currentUrl.isEmpty() } }
        drain()
        assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
        assertEquals(0L, f.other.tabs.single().generation)
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
        // B's separate failure dialog is still underneath A's completed dialog.
        if (findNode("Cancel") != null) clickText("Cancel")
    }

    private class StorageProbePages : AutoCloseable {
        private val server = java.net.ServerSocket(0)
        val base = "http://127.0.0.1:${server.localPort}"
        private val worker = kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) try { server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                val path = reader.readLine()?.split(' ')?.getOrNull(1) ?: "/read"
                val expected = if (path.endsWith("/first")) "first_fixture" else "second_fixture"
                while (!reader.readLine().isNullOrEmpty()) { }
                val matches = "document.cookie.split('; ').includes('purge_probe=$expected')+'-'+(localStorage.getItem('purge_probe')==='$expected')"
                val script = when {
                    path.startsWith("/seed/") -> "document.cookie='purge_probe=$expected; path=/'; localStorage.setItem('purge_probe','$expected'); document.title='seed-'+$matches;"
                    path.startsWith("/verify/") -> "document.title='verify-'+$matches;"
                    else -> "document.title='read-'+!document.cookie.includes('purge_probe=')+'-'+(localStorage.getItem('purge_probe')===null);"
                }
                val body = "<html><head><title>pending</title></head><body><script>$script</script></body></html>".toByteArray()
                socket.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nCache-Control: no-store\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
            } } catch (_: Exception) { if (server.isClosed) break }
        }
        override fun close() { server.close(); worker.join(1_000) }
    }

    @Test fun realGeckoPrivateGlobalCookieAndStorageProbe() = fixture { f ->
        StorageProbePages().use { pages ->
            val owners = main { listOf(app.createPrivateWorkspace("Probe one", "🔒"), app.createPrivateWorkspace("Probe two", "🔒")) }
            val titles = arrayOf("", "")
            val sessions = main { owners.mapIndexed { index, owner ->
                app.switchToWorkspace(app.workspaces.indexOf(owner))
                app.createTab(); assertEquals(1, owner.visibleCount())
                app.createNewSession(owner.id, owner.tabs.single(), true).apply {
                    contentDelegate = object : GeckoSession.ContentDelegate { override fun onTitleChange(session: GeckoSession, title: String?) { titles[index] = title ?: "" } }
                    loadUri(pages.base + if (index == 0) "/seed/first" else "/seed/second")
                }
            } }
            try {
                await("Both private contexts failed to seed storage") { main { titles.all { it == "seed-true-true" } } }
                main { titles.fill(""); sessions.forEachIndexed { index, session ->
                    session.loadUri(pages.base + if (index == 0) "/verify/first" else "/verify/second")
                } }
                await("Private contexts did not retain their distinct values after both writes") {
                    main { titles.all { it == "verify-true-true" } }
                }
                val done = CompletableDeferred<Boolean>()
                main {
                    app.runtime.storageController.clearData(BrowsingDataPurge.globalEngineFlagsFor(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA)))
                        .accept({ done.complete(true) }, { done.complete(false) })
                }
                runBlocking { withTimeout(15_000) { assertTrue(done.await()) } }
                main { titles.fill(""); sessions.forEach { it.loadUri(pages.base + "/read") } }
                await("Private storage readback did not finish") { main { titles.all { it.startsWith("read-") } } }
                val cleared = main { titles.map { it.removePrefix("read-").split('-').map(String::toBoolean) } }
                val verified = cleared.flatten().all { it }
                instrumentation.sendStatus(2, Bundle().apply {
                    putBoolean("private1CookieCleared", cleared[0][0]); putBoolean("private1LocalStorageCleared", cleared[0][1])
                    putBoolean("private2CookieCleared", cleared[1][0]); putBoolean("private2LocalStorageCleared", cleared[1][1])
                    putBoolean("privateContextsIndependentlySeeded", true)
                    putBoolean("privateGlobalCookieStorageVerified", verified); putInt("privateWorkspaceCount", 2)
                })
                // The recorded pinned-engine result is a failure; reruns must surface any capability change.
                assertFalse("Pinned engine private capability changed; re-derive its production gate", verified)
                main { app.privateGlobalVerified = verified }
                assertFalse(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true))
                assertFalse(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
                assertEquals(0, f.session.closes)
                runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()) }
            } finally { main { sessions.forEach { it.close() } } }
        }
    }
    @Test fun privateCreationDuringSuspendedMarkerInsertionRejectsFreshMutation() = fixture { f ->
        val inserting = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val dao = object : BrowserDao by f.db.browserDao() {
            override suspend fun upsertPurgeMarker(marker: BrowsingDataPurgeMarker) {
                inserting.complete(Unit); release.await(); f.db.browserDao().upsertPurgeMarker(marker)
            }
        }
        val done = CompletableDeferred<Boolean>(); var engine = 0
        main { set("metadataRepository", MetadataRepository(dao)); app.purgeEngineClear = { engine++; true }; app.clearBrowsingData(setOf(BrowsingDataPurge.Category.CACHE), BrowsingDataPurge.Scope.ALL_WORKSPACES) { done.complete(it) } }
        runBlocking { withTimeout(10_000) { inserting.await() } }
        main { app.createPrivateWorkspace("Inside insertion", "🔒") }
        release.complete(Unit)
        runBlocking { withTimeout(20_000) { assertFalse(done.await()) }; assertEquals(BrowsingDataPurge.CACHE_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
        assertEquals(0, f.session.closes); assertEquals(0, engine); assertEquals(0L, f.tabs[0].generation)
        assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl)
        main { assertTrue(f.owner.id in (field("purgingWorkspaceIds") as Set<*>)); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
    }

    @Test fun newGlobalOwnerIsGuardedUntilMarkerRemovalCompletes() = fixture { f ->
        lateinit var created: Workspace
        main {
            app.purgeEngineClear = { true }
            app.purgeBoundary = { if (it == "before-marker-removal") withContext(Dispatchers.Main) {
                created = app.createWorkspace("During removal", "🌐")
                app.createTab(); assertEquals(1, created.visibleCount())
                app.navigate("https://guard-control.invalid")
                assertTrue(created.tabs.single().currentUrl.isEmpty()); assertNull(created.tabs.single().session)
                assertTrue(created.id in (field("purgingWorkspaceIds") as Set<*>))
            } }
        }
        assertTrue(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true)); drain()
        runBlocking { assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty()); assertNotNull(f.db.browserDao().getWorkspace(created.id.toString())); assertEquals("", f.db.browserDao().listTabs(created.id.toString()).single().safeUrl) }
        main { assertTrue((field("purgingWorkspaceIds") as Set<*>).isEmpty()); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
        assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
    }

    @Test fun privateOwnerAfterRetirementBlocksEngineDispatchAndKeepsObligation() = fixture { f ->
        var engine = 0
        main { app.purgeEngineClear = { engine++; true }; app.purgeBoundary = { if (it == "sessions-retired") withContext(Dispatchers.Main) { app.createPrivateWorkspace("Before engine", "🔒") } } }
        assertFalse(purge(setOf(BrowsingDataPurge.Category.CACHE), all = true))
        assertEquals(0, engine); assertEquals(1, f.session.closes)
        assertEquals("https://purge.invalid/history", f.tabs[0].currentUrl)
        runBlocking { assertEquals(BrowsingDataPurge.CACHE_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
        main { assertEquals(BrowsingDataPurge.BLOCKED_PRIVATE_GLOBAL, app.lastBrowsingDataPurgeError); assertTrue(f.owner.id in (field("purgingWorkspaceIds") as Set<*>)) }
    }
    @Test fun privateCreationDuringMarkerRemovalRestoresDebtBeforeAdmissionRelease() = fixture { f ->
        val removing = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val dao = object : BrowserDao by f.db.browserDao() {
            override suspend fun deletePurgeMarker(scopeKey: String) {
                f.db.browserDao().deletePurgeMarker(scopeKey)
                removing.complete(Unit); release.await()
            }
        }
        val done = CompletableDeferred<Boolean>()
        main { set("metadataRepository", MetadataRepository(dao)); app.purgeEngineClear = { true }; app.clearBrowsingData(setOf(BrowsingDataPurge.Category.CACHE), BrowsingDataPurge.Scope.ALL_WORKSPACES) { done.complete(it) } }
        runBlocking { withTimeout(15_000) { removing.await() } }
        val privateOwner = main { app.createPrivateWorkspace("Inside removal", "🔒") }
        release.complete(Unit)
        runBlocking { withTimeout(20_000) { assertFalse(done.await()) }; assertEquals(BrowsingDataPurge.CACHE_BIT, f.repo.listBrowsingDataPurgeMarkers().single().categories) }
        main { assertEquals(BrowsingDataPurge.BLOCKED_PRIVATE_GLOBAL, app.lastBrowsingDataPurgeError); assertTrue(privateOwner.id in (field("purgingWorkspaceIds") as Set<*>)); assertTrue((field("purgeAdmissionCounts") as Map<*, *>).isEmpty()) }
        assertEquals("https://control.invalid/keep", f.other.tabs.single().currentUrl)
    }
    @Test fun realGeckoStandardCoordinatorClearRemovesCookiesAndStorageWithoutHistory() = fixture { f ->
        StorageProbePages().use { pages ->
            val owners = listOf(f.owner, f.other)
            val titles = arrayOf("", "")
            val sessions = main { owners.mapIndexed { index, owner ->
                assertTrue("standard purge fixture is already populated", owner.visibleCount() > 0)
                app.createNewSession(owner.id, owner.tabs.first(), false).also { session ->
                    owner.tabs.first().session = session
                    session.contentDelegate = object : GeckoSession.ContentDelegate {
                        override fun onTitleChange(session: GeckoSession, title: String?) { titles[index] = title ?: "" }
                    }
                    session.loadUri(pages.base + if (index == 0) "/seed/first" else "/seed/second")
                }
            } }
            val reopened = mutableListOf<GeckoSession>()
            try {
                await("Both standard contexts failed to seed storage") { main { titles.all { it == "seed-true-true" } } }
                main { titles.fill(""); sessions.forEachIndexed { index, session ->
                    session.loadUri(pages.base + if (index == 0) "/verify/first" else "/verify/second")
                } }
                await("Standard contexts did not retain their distinct values after both writes") {
                    main { titles.all { it == "verify-true-true" } }
                }
                drain()
                val history = main { owners.flatMap { owner -> owner.tabs.map { it.currentUrl to it.recoveryFallbackUrl } } }
                val durableHistory = runBlocking { owners.flatMap { owner ->
                    f.db.browserDao().listTabs(owner.id.toString()).map { Triple(it.id, it.safeUrl, it.checkpointRevision) }
                } }
                val committed = File(f.storage.dir(), "${f.tabs[1].id}.state").apply { writeText("unselected history control") }
                var flags = 0L
                main {
                    app.purgeEngineClear = null
                    app.purgeEngineResult = { requested -> flags = requested; app.runtime.storageController.clearData(requested) }
                }
                assertTrue(purge(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA), all = true))
                assertEquals(BrowsingDataPurge.globalEngineFlagsFor(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA)), flags)
                assertEquals(0L, flags and BrowsingDataPurge.ENGINE_ALL_CACHES)
                assertEquals(history, main { owners.flatMap { owner -> owner.tabs.map { it.currentUrl to it.recoveryFallbackUrl } } })
                runBlocking {
                    assertEquals(durableHistory, owners.flatMap { owner ->
                        f.db.browserDao().listTabs(owner.id.toString()).map { Triple(it.id, it.safeUrl, it.checkpointRevision) }
                    })
                    assertTrue(f.repo.listBrowsingDataPurgeMarkers().isEmpty())
                }
                assertTrue(committed.exists())
                main { titles.fill(""); owners.forEachIndexed { index, owner ->
                    val session = app.createNewSession(owner.id, owner.tabs.first(), false)
                    reopened.add(session)
                    session.contentDelegate = object : GeckoSession.ContentDelegate {
                        override fun onTitleChange(session: GeckoSession, title: String?) { titles[index] = title ?: "" }
                    }
                    session.loadUri(pages.base + "/read")
                } }
                await("Coordinator clear retained standard cookie/storage data") { main { titles.all { it == "read-true-true" } } }
                instrumentation.sendStatus(2, Bundle().apply {
                    putBoolean("standardContextsIndependentlySeeded", true)
                    putBoolean("standard1CookieCleared", true); putBoolean("standard1LocalStorageCleared", true)
                    putBoolean("standard2CookieCleared", true); putBoolean("standard2LocalStorageCleared", true)
                    putBoolean("unselectedHistoryPreserved", true)
                })
            } finally { main { (sessions + reopened).forEach { it.close() } } }
        }
    }
}
