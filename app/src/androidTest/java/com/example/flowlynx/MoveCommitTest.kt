package com.example.flowlynx

import android.os.SystemClock
import androidx.room.Room
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.workspaces.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import java.util.concurrent.CopyOnWriteArrayList
import java.io.File
import java.util.UUID

/** Synthetic URLs only. Every transfer uses production orchestration and file-backed Room. */
@RunWith(AndroidJUnit4::class)
class MoveCommitTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val app get() = context.applicationContext as FlowlynxApp
    private fun <T> main(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST") return result as T
    }
    private fun awaitStartup() {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (!app.isStartupReady && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
        assertTrue("Production startup must finish", app.isStartupReady)
    }
    private fun setRepository(repository: MetadataRepository) {
        FlowlynxApp::class.java.getDeclaredField("metadataRepository").apply { isAccessible = true }.set(app, repository)
    }
    private fun drain() {
        var phase = "queued storage"
        try {
            runBlocking {
                kotlinx.coroutines.withTimeout(20000) {
                    main { FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
                        .apply { isAccessible = true }.get(app) as? kotlinx.coroutines.Job }?.join()
                    phase = "coordinator gate"
                    app.tabCoordinator.serialized { }
                }
            }
        } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("Move fixture timed out draining $phase", error)
        }
    }
    private fun move(source: Tab, destination: Workspace): Boolean = runBlocking {
        withContext(Dispatchers.Main) {
            app.moveOneTabToWorkspace(source.id, app.workspaces.indexOf(destination))
        }
    }
    private class Fixture(val databaseName: String, var database: BrowserDatabase,
                          var repository: MetadataRepository, val sourceOwner: Workspace,
                          val destination: Workspace, val source: Tab)
    private fun fixture(block: (Fixture) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitStartup()
            drain()
            val originalRepo = requireNotNull(app.metadataRepository)
            val originalPreferences = requireNotNull(app.appPreferences)
            val originalPointer = runBlocking { originalPreferences.activeWorkspaceId.first() }
            val preferencesFile = File(context.cacheDir, "move-${UUID.randomUUID()}.preferences_pb")
            val preferencesScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val preferences = AppPreferences(PreferenceDataStoreFactory.create(scope = preferencesScope) { preferencesFile })
            val originalOwners = main { app.workspaces.toList() }
            val originalSelection = main { app.workspaceIndex }
            val name = "move-${UUID.randomUUID()}.db"
            val db = Room.databaseBuilder(context, BrowserDatabase::class.java, name).build()
            val repository = MetadataRepository(db.browserDao())
            var fixture: Fixture? = null
            try {
            main {
                setRepository(repository)
                FlowlynxApp::class.java.getDeclaredField("appPreferences").apply { isAccessible = true }.set(app, preferences)
                // This temporary repository owns only synthetic fixture rows.
                // Keep existing owners in RAM for restoration, rather than
                // copying the device's entire collection into every test DB.
                originalOwners.flatMap { it.tabs }.forEach { it.session?.setActive(false) }
                app.workspaces.clear()
                app.workspaceIndex = 0
            }
            val sourceOwner = main { app.createWorkspace("Move source", "🌐") }
            val source = main { app.createTab().also {
                it.currentUrl = "https://move.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25?secret=value#route"
                it.recoveryQuality = com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY
                it.recoveryFallbackUrl = "https://move.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25"
                it.isSharedPinned = true
                it.desktopSite = !app.desktopSiteDefault
            } }
            val destination = main { app.createWorkspace("Move destination", "🌐") }
            drain()
            fixture = Fixture(name, db, repository, sourceOwner, destination, source)
            block(fixture)
            } finally {
                app.moveCleanupBoundary = null
                app.moveAfterCommitBoundary = null
                app.moveNavigationBoundary = null
                try { drain() } finally {
                main {
                    app.workspaces.filter { it !in originalOwners }.flatMap { it.tabs }.forEach { tab ->
                        runCatching { tab.session?.setActive(false) }
                        runCatching { tab.session?.close() }
                        tab.session = null
                    }
                    app.workspaces.clear()
                    app.workspaces.addAll(originalOwners)
                    app.workspaceIndex = originalSelection
                    setRepository(originalRepo)
                    FlowlynxApp::class.java.getDeclaredField("appPreferences").apply { isAccessible = true }.set(app, originalPreferences)
                }
                preferencesScope.cancel()
                preferencesFile.delete()
                (fixture?.database ?: db).close()
                context.deleteDatabase(name)
                assertEquals("Move fixtures must leave production pointers unchanged", originalPointer,
                    runBlocking { originalPreferences.activeWorkspaceId.first() })
                }
            }
        }
    }
    private fun reopen(fixture: Fixture) {
        drain()
        fixture.database.close()
        fixture.database = Room.databaseBuilder(context, BrowserDatabase::class.java, fixture.databaseName).build()
        fixture.repository = MetadataRepository(fixture.database.browserDao())
        main { setRepository(fixture.repository) }
    }

    /** Actual query-dependent pages: the home page has a different title from results. */
    private class SearchPage : AutoCloseable {
        private val server = java.net.ServerSocket(0)
        val base = "http://127.0.0.1:${server.localPort}"
        val requests = CopyOnWriteArrayList<String>()
        private val worker = Thread {
            while (!server.isClosed) try {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    val target = reader.readLine()?.split(" ")?.getOrNull(1).orEmpty()
                    while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break }
                    requests.add(target)
                    val title = if (target == "/?q=wikipedia&ia=web") "Wikipedia search results" else "Search home"
                    val body = "<html><head><title>$title</title></head><body><a id='results' href='/wiki'>Wikipedia</a></body></html>".toByteArray()
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                }
            } catch (_: java.io.IOException) { }
        }.apply { isDaemon = true; start() }
        override fun close() { server.close(); worker.join(1000) }
    }

    private fun awaitPage(tab: Tab, title: String) {
        val deadline = SystemClock.uptimeMillis() + 20000
        while (!main { tab.title == title && tab.previewDocumentReady } && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
        main { assertEquals(title, tab.title); assertTrue(tab.previewDocumentReady) }
    }

    @Test fun searchResultsMoveKeepsOpenAddressUsingDestinationContextAndSanitizedStorage() = fixture { f ->
        SearchPage().use { page ->
            val url = "${page.base}/?q=wikipedia&ia=web#results"
            main {
                app.switchToWorkspace(app.workspaces.indexOf(f.sourceOwner))
                app.navigate(url)
            }
            awaitPage(f.source, "Wikipedia search results")
            val oldSession = main { requireNotNull(f.source.session) }
            assertTrue(move(f.source, f.destination))
            val moved = main { f.destination.tabs.last() }
            awaitPage(moved, "Wikipedia search results")
            main {
                assertEquals(url, moved.currentUrl)
                assertEquals(page.base, moved.recoveryFallbackUrl)
                assertFalse(oldSession.isOpen)
                assertNotSame(oldSession, moved.session)
                assertEquals(f.destination.id.toString(), moved.session?.settings?.contextId)
                assertFalse(requireNotNull(moved.session).settings.usePrivateMode)
                assertFalse(f.source in f.sourceOwner.tabs)
                app.switchToWorkspace(app.workspaces.indexOf(f.destination))
                assertSame(moved, app.activeTabOrNull())
                assertEquals(url, moved.currentUrl)
            }
            assertTrue("Destination must request the search, not the home page", page.requests.count { it == "/?q=wikipedia&ia=web" } >= 2)
            assertFalse("No link was followed", page.requests.any { it.startsWith("/wiki") })
            reopen(f)
            runBlocking {
                val row = requireNotNull(f.repository.browserDao().getTab(moved.id.toString()))
                assertEquals(page.base, row.safeUrl)
                assertFalse(row.safeUrl.contains("wikipedia"))
                assertNull(f.repository.browserDao().getTab(f.source.id.toString()))
            }
        }
    }

    @Test fun movedSearchSurvivesSanitizedCheckpointAndBothSuspendedSelectionPaths() = fixture { f ->
        SearchPage().use { page ->
            val url = "${page.base}/?q=wikipedia&ia=web#results"
            main { app.switchToWorkspace(app.workspaces.indexOf(f.sourceOwner)); app.navigate(url) }
            awaitPage(f.source, "Wikipedia search results")
            assertTrue(move(f.source, f.destination))
            val moved = main { f.destination.tabs.last() }
            try {
                awaitPage(moved, "Wikipedia search results")
                main { app.switchToWorkspace(app.workspaces.indexOf(f.destination)); moved.session?.flushSessionState() }
                val deadline = SystemClock.uptimeMillis() + 15000
                while (main { moved.latestStateCopy == null } && SystemClock.uptimeMillis() < deadline) {
                    main { moved.session?.flushSessionState() }; SystemClock.sleep(50)
                }
                main { assertNotNull(moved.latestStateCopy); app.requestCheckpoint(moved) }
                drain()
                val revision = main { moved.checkpointRevision }
                assertTrue("Production checkpoint must publish", revision > 0)
                val checkpoint = app.recoveryStorage!!.load(moved.id.toString(), f.destination.id.toString(), revision)
                assertTrue(checkpoint is RecoveryStorage.LoadResult.Hit)
                checkpoint as RecoveryStorage.LoadResult.Hit
                assertEquals(page.base, checkpoint.safeFallbackUrl)
                assertFalse(checkpoint.sanitizedState.contains("wikipedia"))
                assertFalse(checkpoint.sanitizedState.contains("#results"))
                val evict = FlowlynxApp::class.java.getDeclaredMethod("evictVictimBounded", Tab::class.java).apply { isAccessible = true }
                // First return by workspace, with a real checkpoint still on disk.
                main {
                    app.switchToWorkspace(app.workspaces.indexOf(f.sourceOwner))
                    evict.invoke(app, moved)
                    assertNull(moved.session); assertEquals(url, moved.currentUrl)
                    moved.title = "Awaiting workspace reload"
                    app.switchToWorkspace(app.workspaces.indexOf(f.destination))
                }
                awaitPage(moved, "Wikipedia search results")
                main { assertEquals(url, moved.currentUrl) }
                // Then return by choosing another tab in the same workspace.
                main {
                    app.createTab()
                    evict.invoke(app, moved)
                    assertNull(moved.session); assertEquals(url, moved.currentUrl)
                    moved.title = "Awaiting tab reload"
                    app.switchToTab(f.destination.tabs.indexOf(moved))
                }
                awaitPage(moved, "Wikipedia search results")
                main {
                    assertSame(moved, app.activeTabOrNull())
                    assertEquals(url, moved.currentUrl)
                    assertEquals(page.base, moved.recoveryFallbackUrl)
                }
            } finally { drain(); app.checkpointFile(moved.id).delete() }
        }
    }

    @Test fun suspendedSearchResultsKeepAddressWhenSwitchingToStandardOrPrivateWorkspace() = fixture { f ->
        SearchPage().use { page ->
            val url = "${page.base}/?q=wikipedia&ia=web#results"
            for (private in listOf(false, true)) {
                val owner = main { if (private) app.createPrivateWorkspace() else f.destination }
                val tab = main {
                    app.switchToWorkspace(app.workspaces.indexOf(owner))
                    app.createTab().also {
                        it.currentUrl = url
                        it.recoveryFallbackUrl = page.base
                        it.recoveryQuality = com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY
                    }
                }
                main {
                    assertNull(tab.session)
                    app.switchToWorkspace(app.workspaces.indexOf(f.sourceOwner))
                    app.switchToWorkspace(app.workspaces.indexOf(owner))
                }
                awaitPage(tab, "Wikipedia search results")
                main {
                    assertSame(tab, app.activeTabOrNull())
                    assertEquals(url, tab.currentUrl)
                    assertEquals(page.base, tab.recoveryFallbackUrl)
                    assertEquals(owner.id.toString(), tab.session?.settings?.contextId)
                    assertEquals(private, tab.session?.settings?.usePrivateMode)
                }
                drain()
                runBlocking {
                    val row = f.repository.browserDao().getTab(tab.id.toString())
                    if (private) assertNull(row) else assertEquals(page.base, requireNotNull(row).safeUrl)
                }
            }
        }
    }

    @Test fun transactionFaultsPreserveSourceSessionSelectionAndBothDurableEndpoints() = fixture { f ->
        val originalSession = main { app.createNewSession(f.sourceOwner.id, f.source).also { f.source.session = it } }
        val before = main { app.workspaceIndex to f.sourceOwner.activeTabIndex }
        // Three deterministic SQL boundaries: before marker; after marker; destination write.
        for (boundary in 0..2) {
            val sql = f.database.openHelper.writableDatabase
            val sourceId = f.source.id.toString()
            val destinationId = f.destination.id.toString()
            val trigger = when (boundary) {
                0 -> "BEFORE INSERT ON tab_deletion_markers WHEN NEW.id = '$sourceId'"
                1 -> "BEFORE DELETE ON tabs WHEN OLD.id = '$sourceId' AND EXISTS (SELECT 1 FROM tab_deletion_markers WHERE id = '$sourceId')"
                else -> "BEFORE INSERT ON tabs WHEN NEW.workspace_id = '$destinationId' AND EXISTS (SELECT 1 FROM tab_deletion_markers WHERE id = '$sourceId')"
            }
            sql.execSQL("CREATE TRIGGER move_fault $trigger BEGIN SELECT RAISE(ABORT, 'synthetic move fault'); END")
            assertFalse(move(f.source, f.destination))
            main {
                assertSame(originalSession, f.source.session)
                assertFalse(f.source.pendingDelete)
                assertTrue(f.source.isSharedPinned)
                assertEquals(before, app.workspaceIndex to f.sourceOwner.activeTabIndex)
                assertTrue(f.source in f.sourceOwner.tabs)
            }
            sql.execSQL("DROP TRIGGER move_fault")
            reopen(f)
            runBlocking {
                assertNotNull(f.repository.browserDao().getTab(sourceId))
                assertNull(f.repository.browserDao().getDeletionMarker(sourceId))
                assertEquals(0, f.repository.browserDao().listTabs(destinationId).size)
                app.tabCoordinator.serialized { app.replayDeletionMarkersBeforeExpose() }
            }
        }
    }

    @Test fun preCommitSnapshotFailurePreservesSourceAndDurableOwnership() = fixture { f ->
        val session = main { app.createNewSession(f.sourceOwner.id, f.source).also { f.source.session = it } }
        val selection = main { app.workspaceIndex to f.sourceOwner.activeTabIndex }
        val before = runBlocking { f.repository.browserDao().getTab(f.source.id.toString()) }
        val destinationRows = runBlocking { f.repository.browserDao().listTabs(f.destination.id.toString()) }
        f.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER snapshot_fault BEFORE INSERT ON workspaces WHEN NEW.id = '${f.sourceOwner.id}' " +
                "BEGIN SELECT RAISE(ABORT, 'synthetic snapshot fault'); END")
        try {
            assertFalse(move(f.source, f.destination))
            main {
                assertSame(session, f.source.session)
                assertTrue(session.isOpen)
                assertFalse(f.source.pendingDelete)
                assertTrue(f.source.isSharedPinned)
                assertEquals(selection, app.workspaceIndex to f.sourceOwner.activeTabIndex)
            }
        } finally { f.database.openHelper.writableDatabase.execSQL("DROP TRIGGER snapshot_fault") }
        reopen(f)
        runBlocking {
            assertEquals(before, f.repository.browserDao().getTab(f.source.id.toString()))
            assertEquals(destinationRows, f.repository.browserDao().listTabs(f.destination.id.toString()))
            assertNull(f.repository.browserDao().getDeletionMarker(f.source.id.toString()))
        }
    }

    @Test fun batchStorageFailurePreservesSourceAndContinuesLaterTransfers() = fixture { f ->
        val failed = Tab(currentUrl = "https://batch.invalid/failed")
        val later = Tab(currentUrl = "https://batch.invalid/later")
        val session = main {
            f.sourceOwner.tabs.addAll(listOf(failed, later))
            app.createNewSession(f.sourceOwner.id, failed).also { failed.session = it }
        }
        main { app.persistMetadataSnapshot() }
        drain()
        val initialDestinationIds = main { f.destination.tabs.map { it.id }.toSet() }
        f.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER batch_fault BEFORE DELETE ON tabs WHEN OLD.id = '${failed.id}' " +
                "BEGIN SELECT RAISE(ABORT, 'synthetic batch fault'); END")
        val outcome = try {
            runBlocking { app.moveTabsToWorkspace(listOf(f.source.id, failed.id, later.id, later.id), f.destination.id) }
        } finally { f.database.openHelper.writableDatabase.execSQL("DROP TRIGGER batch_fault") }
        assertEquals(FlowlynxApp.MoveOutcome(2, 1), outcome)
        val transferred = main {
            assertEquals(listOf(failed.id), f.sourceOwner.tabs.map { it.id })
            assertSame(session, failed.session)
            assertTrue(session.isOpen)
            assertFalse(failed.pendingDelete)
            f.destination.tabs.filter { it.id !in initialDestinationIds }.associate { it.currentUrl to it.id.toString() }
        }
        assertEquals(setOf("https://move.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25?secret=value#route", "https://batch.invalid/later"), transferred.keys)
        reopen(f)
        runBlocking {
            assertEquals(listOf(failed.id.toString()), f.repository.listVisibleTabs(f.sourceOwner.id.toString()).map { it.id })
            val rows = f.repository.listVisibleTabs(f.destination.id.toString())
            assertEquals(initialDestinationIds.map { it.toString() }.toSet() + transferred.values, rows.map { it.id }.toSet())
            assertNull(f.repository.browserDao().getTab(f.source.id.toString()))
            assertNull(f.repository.browserDao().getTab(later.id.toString()))
            assertNull(f.repository.browserDao().getDeletionMarker(failed.id.toString()))
        }
    }

    @Test fun completedMoveSurvivesReopenAndStaleSnapshotsAfterMarkerClearing() = fixture { f ->
        val oldEpoch = f.repository.snapshotOwnershipEpoch()
        val oldSourceId = f.source.id.toString()
        val oldSession = main { app.createNewSession(f.sourceOwner.id, f.source).also { f.source.session = it } }
        val oldTitleDelegate = main { requireNotNull(oldSession.contentDelegate) }
        val oldLocationDelegate = main { requireNotNull(oldSession.navigationDelegate) }
        val oldStateDelegate = main { requireNotNull(oldSession.progressDelegate) }
        val oldTitle = main { f.source.title }
        app.moveNavigationBoundary = { error("synthetic initial navigation failure") }
        assertTrue(move(f.source, f.destination))
        app.moveNavigationBoundary = null
        val fresh = main { f.destination.tabs.last() }
        val requests = CopyOnWriteArrayList<String>()
        main {
            assertNull(f.source.session)
            assertTrue(f.source.pendingDelete)
            assertTrue(f.source !in f.sourceOwner.tabs)
            assertTrue(fresh.isSharedPinned)
            assertEquals(app.desktopSiteDefault, fresh.desktopSite)
            assertNull(fresh.latestStateCopy)
            assertFalse(oldSession.isOpen)
            oldTitleDelegate.onTitleChange(oldSession, "delayed synthetic title")
            oldLocationDelegate.onLocationChange(oldSession, "https://delayed.invalid/source", mutableListOf(), false)
            oldStateDelegate.onSessionStateChange(oldSession, requireNotNull(GeckoSession.SessionState.fromString(
                "{\"history\":{\"entries\":[{\"url\":\"https://delayed.invalid/source\"}],\"index\":1}}")))
            assertEquals(oldTitle, f.source.title)
            assertNull(f.source.latestStateCopy)
            assertEquals(f.destination.id.toString(), fresh.session?.settings?.contextId)
            assertEquals(false, fresh.session?.settings?.usePrivateMode)
            assertTrue(app.historyEntriesFor(fresh.id).entries.size <= 1)
            assertEquals("https://move.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25?secret=value#route", fresh.currentUrl)
            assertTrue(fresh.loadFailed)
            requireNotNull(fresh.session).navigationDelegate = object : GeckoSession.NavigationDelegate {
                override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> {
                    requests.add(request.uri)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
            }
            app.retryDestination(fresh.id)
            assertEquals(fresh.id, f.destination.tabs.last().id)
        }
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (requests.isEmpty() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
        assertEquals(listOf("https://move.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25?secret=value#route"), requests.toList())
        runBlocking {
            f.repository.saveWorkspaceSnapshot(f.sourceOwner.id.toString(), "S", "🌐", "system", 0,
                listOf(TabSnapshot("https://old.invalid", "old.invalid", oldSourceId)), expectedOwnershipEpoch = oldEpoch)
            f.repository.saveWorkspaceSnapshot(f.destination.id.toString(), "D", "🌐", "system", 1,
                emptyList(), expectedOwnershipEpoch = oldEpoch)
            assertNull(f.repository.browserDao().getDeletionMarker(oldSourceId))
            assertNull(f.repository.browserDao().getTab(oldSourceId))
        }
        reopen(f)
        runBlocking {
            assertNull(f.repository.browserDao().getTab(oldSourceId))
            val rows = f.repository.listVisibleTabs(f.destination.id.toString()).filter { it.id == fresh.id.toString() }
            assertEquals(1, rows.size)
            assertEquals(0L, rows.single().checkpointRevision)
            assertEquals("https://move.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25", rows.single().safeUrl)
            app.tabCoordinator.serialized { app.replayDeletionMarkersBeforeExpose() }
        }
    }

    @Test fun committedCleanupFailureRetriesEvenWhenSourceIsAbsentFromRam() = fixture { f ->
        val artifact = File(context.noBackupFilesDir, "sessions/${f.source.id}.state")
        artifact.parentFile!!.mkdirs()
        artifact.writeText("synthetic artifact")
        app.moveCleanupBoundary = { error("synthetic cleanup interruption") }
        var observedCommit: Triple<Boolean, Boolean, Boolean>? = null
        app.moveAfterCommitBoundary = {
            // Observe SQL commit before any source session is closed, then fail the optional hook.
            observedCommit = Triple(
                f.repository.browserDao().getDeletionMarker(f.source.id.toString()) != null,
                f.repository.browserDao().getTab(f.source.id.toString()) == null,
                f.source in f.sourceOwner.tabs,
            )
            error("synthetic post-commit interruption")
        }
        assertTrue(move(f.source, f.destination))
        assertEquals(Triple(true, true, true), observedCommit)
        assertTrue(artifact.exists())
        runBlocking { assertNotNull(f.repository.browserDao().getDeletionMarker(f.source.id.toString())) }
        app.moveAfterCommitBoundary = null
        app.moveCleanupBoundary = null
        reopen(f)
        runBlocking {
            app.tabCoordinator.serialized { app.replayDeletionMarkersBeforeExpose() }
            assertNull(f.repository.browserDao().getDeletionMarker(f.source.id.toString()))
            assertNull(f.repository.browserDao().getTab(f.source.id.toString()))
            assertNotNull(f.repository.browserDao().getTab(f.destination.tabs.last().id.toString()))
        }
        assertFalse(artifact.exists())
    }

    @Test fun filesystemDeletionFailureRetainsMarkerUntilReplay() = fixture { f ->
        val artifact = File(context.filesDir, "sessions/${f.source.id}/blocked.state")
        val directory = requireNotNull(artifact.parentFile)
        directory.mkdirs()
        artifact.writeText("synthetic artifact")
        assertTrue(directory.setWritable(false, false))
        try {
            assertFalse("Fixture must produce a real unlink failure", artifact.delete())
            assertTrue(move(f.source, f.destination))
            assertTrue(artifact.exists())
            runBlocking { assertNotNull(f.repository.browserDao().getDeletionMarker(f.source.id.toString())) }
        } finally { assertTrue(directory.setWritable(true, true)) }
        reopen(f)
        runBlocking {
            app.tabCoordinator.serialized { app.replayDeletionMarkersBeforeExpose() }
            assertNull(f.repository.browserDao().getDeletionMarker(f.source.id.toString()))
            assertNotNull(f.repository.browserDao().getTab(f.destination.tabs.last().id.toString()))
        }
        assertFalse(directory.exists())
    }

    @Test fun movePreservesUnrelatedUndoHoldAndAuthenticatedCheckpoint() = fixture { f ->
        val held = Tab(currentUrl = "https://held.invalid/unchanged")
        main { f.sourceOwner.tabs.add(held); app.persistMetadataSnapshot() }
        drain()
        val id = held.id.toString()
        val owner = f.sourceOwner.id.toString()
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (runBlocking { f.repository.browserDao().getTab(id) } == null &&
            SystemClock.uptimeMillis() < deadline) SystemClock.sleep(25)
        assertNotNull("The checkpoint fixture must have a durable owner before reserving authority",
            runBlocking { f.repository.browserDao().getTab(id) })
        val storage = requireNotNull(app.recoveryStorage)
        val checkpoint = storage.stateFile(id)
        try {
            val prior = runBlocking {
                val revision = requireNotNull(f.repository.reserveCheckpointRevision(id, owner, 0))
                assertEquals(RecoveryStorage.CommitResult.Committed, storage.commit(id, owner, revision, false,
                    "{\"history\":{\"entries\":[{\"url\":\"https://held.invalid/unchanged\"}],\"index\":1}}"))
                assertTrue(f.repository.publishCheckpointRevision(id, owner, 0, revision))
                f.repository.markTabPendingDismiss(id, owner)
                requireNotNull(f.repository.browserDao().getTab(id)) to
                    requireNotNull(f.repository.browserDao().getPendingDismiss(id))
            }
            main { held.pendingDismiss = true }
            val ciphertext = checkpoint.readBytes()
            f.database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER held_move_fault BEFORE DELETE ON tabs WHEN OLD.id = '${f.source.id}' " +
                    "BEGIN SELECT RAISE(ABORT, 'synthetic held move fault'); END")
            try { assertFalse(move(f.source, f.destination)) }
            finally { f.database.openHelper.writableDatabase.execSQL("DROP TRIGGER held_move_fault") }
            assertTrue(move(f.source, f.destination))
            reopen(f)
            runBlocking {
                assertEquals(prior.first, f.repository.browserDao().getTab(id))
                assertEquals(prior.second, f.repository.browserDao().getPendingDismiss(id))
            }
            assertArrayEquals(ciphertext, checkpoint.readBytes())
            assertTrue(storage.load(id, owner, prior.first.checkpointRevision) is RecoveryStorage.LoadResult.Hit)
        } finally { checkpoint.delete() }
    }

    @Test fun privacyDirectionsAndDuplicateKeepApprovedOwnership() = fixture { f ->
        val duplicate = main {
            app.workspaceIndex = app.workspaces.indexOf(f.sourceOwner)
            requireNotNull(app.duplicateTab(f.sourceOwner.tabs.indexOf(f.source)))
        }
        assertNotEquals(f.source.id, duplicate.id)
        assertFalse(duplicate.isSharedPinned)
        assertTrue(main { f.source in f.sourceOwner.tabs })
        val privateOwner = main { app.createPrivateWorkspace() }
        assertTrue(move(f.source, privateOwner))
        val privateTab = main { privateOwner.tabs.last().also { tab ->
            assertEquals(privateOwner.id.toString(), tab.session?.settings?.contextId)
            assertEquals(true, tab.session?.settings?.usePrivateMode)
            assertEquals(f.source.currentUrl, tab.currentUrl)
            assertEquals("https://move.invalid/a%3Fb%23c%20d%2Fe/%C3%A9%25", tab.recoveryFallbackUrl)
            assertFalse(tab.isSharedPinned)
        } }
        val otherPrivate = main { app.createPrivateWorkspace() }
        drain()
        fun durable() = runBlocking {
            f.repository.listWorkspacesOrdered().map { it to f.repository.browserDao().listTabs(it.id) } to
                f.repository.listAllDeletionMarkers()
        }
        val before = durable()
        assertFalse(move(privateTab, f.destination))
        assertTrue(move(privateTab, otherPrivate))
        assertEquals(before, durable())
        runBlocking {
            assertNull(f.repository.browserDao().getWorkspace(privateOwner.id.toString()))
            assertNull(f.repository.browserDao().getTab(privateTab.id.toString()))
            assertNull(f.repository.browserDao().getTab(f.source.id.toString()))
            assertNotNull(f.repository.browserDao().getTab(duplicate.id.toString()))
        }
    }


    @Test fun suspendedCommitHandoffPreservesSourceAndRejectsDestructiveCommands() = fixture { f ->
        val session = main { app.createNewSession(f.sourceOwner.id, f.source).also { f.source.session = it } }
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        app.moveAfterCommitBoundary = { entered.complete(Unit); release.await() }
        runBlocking {
            val moving = async(Dispatchers.Main) {
                app.moveOneTabToWorkspace(f.source.id, app.workspaces.indexOf(f.destination))
            }
            try {
                kotlinx.coroutines.withTimeout(15000) { entered.await() }
                withContext(Dispatchers.Main) {
                    app.workspaceIndex = app.workspaces.indexOf(f.sourceOwner)
                    val beforeSelection = f.sourceOwner.activeTabIndex
                    // Durable epoch has advanced, but RAM has not acquired its destination yet.
                    app.persistMetadataSnapshot()
                    app.closeTab(f.sourceOwner.tabs.indexOf(f.source))
                    app.closeAllTabs()
                    assertFalse(app.deleteWorkspace(f.sourceOwner.id))
                    val desktop = f.source.desktopSite
                    app.setTabDesktopSite(f.source, !desktop)
                    assertEquals(desktop, f.source.desktopSite)
                    var purgeResult: Boolean? = null
                    app.clearBrowsingData(setOf(com.flowlynx.browser.storage.BrowsingDataPurge.Category.HISTORY),
                        com.flowlynx.browser.storage.BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { purgeResult = it }
                    assertEquals(false, purgeResult)
                    assertEquals(beforeSelection, f.sourceOwner.activeTabIndex)
                    assertTrue(f.source in f.sourceOwner.tabs)
                    assertFalse(f.source.pendingDelete)
                    assertFalse(f.source.pendingDismiss)
                    assertSame(session, f.source.session)
                    assertTrue(session.isOpen)
                    assertTrue(f.source.id in app.protectedEvictionIds(null))
                }
            } finally { release.complete(Unit) }
            assertTrue(moving.await())
        }
        main { assertFalse(session.isOpen); assertNull(f.source.session) }
        drain()
        runBlocking {
            assertNull(f.repository.browserDao().getTab(f.source.id.toString()))
            val freshId = main { f.destination.tabs.last().id.toString() }
            assertEquals(1, f.repository.listVisibleTabs(f.destination.id.toString()).count { it.id == freshId })
        }
    }

    /** Invoke separately before force-stop; IDs only, no private fixture identity is written. */
    @Test fun prepareActualProcessRestart() {
        if (InstrumentationRegistry.getArguments().getString("moveRestartPhase") != "prepare") return
        assertTrue(context.getSharedPreferences("move_restart_fixture", 0).edit().clear().commit())
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitStartup()
            val sourceOwner = main { app.createWorkspace("Restart move source", "🌐") }
            val source = main { app.createTab().also { it.currentUrl = "https://restart.invalid/a%3Fb?secret=value" } }
            val destination = main { app.createWorkspace("Restart move destination", "🌐") }
            drain()
            main {
                source.recoveryQuality = com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY
                source.recoveryFallbackUrl = "https://restart.invalid/a%3Fb"
                source.session = app.createNewSession(sourceOwner.id, source)
            }
            app.moveAfterCommitBoundary = {
                // The external runner force-stops this exact committed/pre-reconciliation window.
                val repository = requireNotNull(app.metadataRepository)
                val fresh = repository.browserDao().listTabs(destination.id.toString())
                    .single { it.safeUrl == "https://restart.invalid/a%3Fb" }
                assertTrue(source in sourceOwner.tabs)
                assertTrue(requireNotNull(source.session).isOpen)
                assertNotNull(repository.browserDao().getDeletionMarker(source.id.toString()))
                withContext(Dispatchers.IO) {
                    assertTrue(context.getSharedPreferences("move_restart_fixture", 0).edit()
                        .putString("source", source.id.toString()).putString("destination", fresh.id)
                        .putString("sourceOwner", sourceOwner.id.toString()).putString("owner", destination.id.toString())
                        .putInt("pid", android.os.Process.myPid()).putBoolean("armed", true).commit())
                }
                CompletableDeferred<Unit>().await()
            }
            // Expected termination is adb force-stop, not successful return from this call.
            assertTrue(move(source, destination))
            fail("Prepare must terminate at the armed post-commit boundary")
        }
    }

    /** Run after adb force-stop, without reinstall or clear-data. */
    @Test fun verifyActualProcessRestart() {
        if (InstrumentationRegistry.getArguments().getString("moveRestartPhase") != "verify") return
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitStartup()
            val fixture = context.getSharedPreferences("move_restart_fixture", 0)
            assertNotEquals(fixture.getInt("pid", -1), android.os.Process.myPid())
            assertTrue("Prepare did not arm the exact post-commit boundary", fixture.getBoolean("armed", false))
            val source = requireNotNull(fixture.getString("source", null))
            val fresh = requireNotNull(fixture.getString("destination", null))
            val owner = requireNotNull(fixture.getString("owner", null))
            val sourceOwner = requireNotNull(fixture.getString("sourceOwner", null))
            val repository = requireNotNull(app.metadataRepository)
            runBlocking {
                assertNull(repository.browserDao().getTab(source))
                assertNull(repository.browserDao().getDeletionMarker(source))
                assertEquals(listOf(fresh), repository.listVisibleTabs(owner)
                    .filter { it.safeUrl == "https://restart.invalid/a%3Fb" }.map { it.id })
                assertTrue(repository.listVisibleTabs(sourceOwner).isEmpty())
                assertEquals("https://restart.invalid/a%3Fb", repository.browserDao().getTab(fresh)?.safeUrl)
            }
            main {
                assertTrue(app.workspaces.flatMap { it.tabs }.none { it.id.toString() == source })
                assertEquals(1, app.workspaces.first { it.id.toString() == owner }.tabs.count { it.id.toString() == fresh })
            }
            fixture.edit().clear().commit()
        }
    }
}
