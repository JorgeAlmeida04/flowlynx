package com.example.flowlynx

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.toolbar.ToolbarFragment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Run coldGateFailureRetryAndRecreation alone in a fresh target process. */
@RunWith(AndroidJUnit4::class)
class StartupRecreationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        assertTrue(message, condition())
    }

    private fun visibleTextNode(text: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && node.text?.toString() == text) return node
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                find(child)?.let { return it }
            }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
    }

    private fun assertVisibleText(resource: Int) {
        val text = instrumentation.targetContext.getString(resource)
        await("Startup status text is absent from the visible accessibility tree") {
            visibleTextNode(text) != null
        }
    }

    private fun clickAccessibleText(text: String) {
        await("Actual accessibility ACTION_CLICK did not reach an enabled visible node") {
            var node = visibleTextNode(text)
            while (node != null && !node.isClickable) node = node.parent
            // Compose may replace a node between retrieval and dispatch.
            // Re-fetch on a rejected action; stop after the actual click succeeds.
            node?.takeIf { it.isEnabled }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun clickAccessibleRetry() =
        clickAccessibleText(instrumentation.targetContext.getString(R.string.startup_retry))

    private fun pendingUrl(scenario: ActivityScenario<MainActivity>): String? {
        var url: String? = null
        scenario.onActivity { url = app.pendingExternalDelivery()?.dataString }
        return url
    }

    private class Pages : AutoCloseable {
        private val server = ServerSocket(0)
        val requests = ConcurrentHashMap<String, AtomicInteger>()
        val base = "http://127.0.0.1:${server.localPort}"
        private val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val path = reader.readLine()?.split(' ')?.getOrNull(1)?.substringBefore('?') ?: "/"
                        var line = reader.readLine()
                        while (!line.isNullOrEmpty()) line = reader.readLine()
                        requests.computeIfAbsent(path) { AtomicInteger() }.incrementAndGet()
                        val body = "<html><head><title>Retained $path</title></head><body style='height:3000px'>Live page<input value='volatile'></body></html>".toByteArray()
                        val out = socket.getOutputStream()
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(body); out.flush()
                    }
                } catch (_: Exception) { if (server.isClosed) break }
            }
        }
        override fun close() { server.close(); worker.join(1000) }
    }

    @Test fun coldGateFailureRetryAndRecreation() {
        assertEquals("Run in a fresh target process", ProcessStartup.State.NotStarted, app.startupState.value)
        Pages().use { pages ->
            val workspaceId = UUID.randomUUID().toString()
            val tabId = UUID.randomUUID().toString()
            val backgroundId = UUID.randomUUID().toString()
            runBlocking {
                val repository = requireNotNull(app.metadataRepository)
                repository.saveWorkspaceSnapshot(workspaceId, "Startup control", "🌐", "system", 0,
                    listOf(TabSnapshot("${pages.base}/standard", "127.0.0.1", tabId),
                        TabSnapshot("${pages.base}/background", "127.0.0.1", backgroundId)))
                requireNotNull(app.appPreferences).setActiveWorkspaceId(workspaceId)
                requireNotNull(app.appPreferences).setExternalIntentRouting(AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING)
            }
            val release = CompletableDeferred<Unit>()
            val attempts = AtomicInteger()
            app.startupStorageBoundary = {
                if (attempts.incrementAndGet() == 1) {
                    release.await()
                    error("injected storage failure")
                }
            }
            try {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    await("Shared recovery did not start") { attempts.get() == 1 }
                    scenario.onActivity { activity ->
                        // Keep the scenario's MAIN intent identity, including
                        // categories, after production claims the VIEW delivery.
                        // The OS still delivers through the real onNewIntent path.
                        for (path in listOf("external-one", "external-two")) {
                            val delivery = Intent(activity.intent)
                                .setAction(Intent.ACTION_VIEW)
                                .setData(Uri.parse("${pages.base}/$path?probe=volatile#ram"))
                                // Do not inherit Scenario's CLEAR_TASK launch flag.
                                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            instrumentation.targetContext.startActivity(delivery)
                        }
                    }
                    await("OS external delivery did not reach the application RAM queue") {
                        var queued = false
                        scenario.onActivity { queued = app.pendingExternalDelivery() != null }
                        queued
                    }
                    scenario.onActivity { activity ->
                        val root = activity.findViewById<View>(R.id.root_horizontal)
                        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, root.importantForAccessibility)
                        assertTrue(app.workspaces.flatMap { it.tabs }.all { it.session == null })
                        activity.onGoCLicked("${pages.base}/blocked")
                        activity.onTabsLongPress()
                        activity.onNextWorkspace()
                        val toolbar = activity.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
                        toolbar.focusUrlInput()
                        assertFalse(toolbar.isExpanded())
                        assertNotNull(app.pendingExternalDelivery())
                    }
                    assertVisibleText(R.string.startup_loading)
                    scenario.recreate()
                    assertEquals(1, attempts.get())
                    assertTrue(app.startupState.value is ProcessStartup.State.InFlight)
                    release.complete(Unit)
                    await("Storage failure was reported as success") { app.startupState.value is ProcessStartup.State.Failed }
                    scenario.onActivity {
                        assertTrue(app.workspaces.flatMap { workspace -> workspace.tabs }.all { it.session == null })
                        assertNotNull(app.pendingExternalDelivery())
                    }
                    assertVisibleText(R.string.startup_failed)
                    var retiredSession: GeckoSession? = null
                    scenario.onActivity { activity ->
                        app.uiCallbacks = object : FlowlynxApp.UiCallbacks by activity {
                            override fun onRecoveryLoading(text: String?) {
                                val opened = app.activeTabOrNull()?.session
                                if (opened != null) {
                                    assertTrue("Failure injection requires an open native session", opened.isOpen)
                                    retiredSession = opened
                                    error("injected post-open foreground failure")
                                }
                                activity.onRecoveryLoading(text)
                            }
                        }
                    }
                    clickAccessibleRetry()
                    await("Post-open native failure did not settle") {
                        (app.startupState.value as? ProcessStartup.State.Failed)?.attempt == 2
                    }
                    scenario.onActivity { activity ->
                        assertNotNull("Failure did not execute after foreground creation", retiredSession)
                        assertFalse("Failed startup orphaned its native session", requireNotNull(retiredSession).isOpen)
                        assertTrue(app.workspaces.flatMap { it.tabs }.all { it.session == null })
                        app.uiCallbacks = activity
                    }
                    assertVisibleText(R.string.startup_failed)
                    clickAccessibleRetry()
                    await("Explicit Retry did not complete") { app.isStartupReady }
                    await("Both retained automatic deliveries did not reach real Gecko") {
                        pages.requests["/external-one"]?.get() == 1 && pages.requests["/external-two"]?.get() == 1
                    }
                    assertEquals(3, attempts.get())
                    var standardSession: Any? = null
                    var privateSession: Any? = null
                    var privateWorkspace: Any? = null
                    var selectedTab: Any? = null
                    var workspaceObjects: List<Any> = emptyList()
                    var runtime: Any? = null
                    scenario.onActivity { activity ->
                        assertNull(app.pendingExternalDelivery())
                        val background = app.workspaces.flatMap { it.tabs }.single { it.id.toString() == backgroundId }
                        assertNull(background.session)
                        standardSession = requireNotNull(app.activeTab().session)
                        privateWorkspace = app.createPrivateWorkspace("RAM control")
                        activity.onGoCLicked("${pages.base}/private")
                        selectedTab = app.activeTab()
                        privateSession = requireNotNull(app.activeTab().session)
                        workspaceObjects = app.workspaces.toList()
                        runtime = app.runtime
                    }
                    await("Private real Gecko page did not load") { pages.requests["/private"]?.get() == 1 }
                    await("Page title was not delivered") {
                        var arrived = false
                        scenario.onActivity { arrived = app.activeTab().title == "Retained /private" }
                        arrived
                    }
                    scenario.onActivity { activity ->
                        val state = Bundle()
                        MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java)
                            .apply { isAccessible = true }.invoke(activity, state)
                        assertTrue("Private saved state must be empty", state.isEmpty)
                    }
                    val retainedPaths = setOf("/standard", "/external-one", "/external-two", "/private")
                    val before = pages.requests.filterKeys { it in retainedPaths }.mapValues { it.value.get() }
                    scenario.recreate()
                    scenario.onActivity { activity ->
                        assertTrue(app.ownsUi(activity))
                        assertNotNull(app.permissionPrompter)
                        assertSame(runtime, app.runtime)
                        workspaceObjects.zip(app.workspaces).forEach { (old, current) -> assertSame(old, current) }
                        assertSame(privateWorkspace, app.activeWorkspace())
                        assertSame(selectedTab, app.activeTab())
                        assertSame(privateSession, app.activeTab().session)
                        assertSame(privateSession, activity.findViewById<GeckoView>(R.id.my_geckoview).session)
                        assertTrue(app.workspaces.flatMap { it.tabs }.any { it.session === standardSession })
                        assertEquals("Retained /private", app.activeTab().title)
                    }
                    instrumentation.waitForIdleSync()
                    SystemClock.sleep(500)
                    assertEquals("Recreation reloaded a retained live page", before, pages.requests.filterKeys { it in retainedPaths }.mapValues { it.value.get() })
                    assertEquals(3, attempts.get())
                    assertNull(pages.requests["/blocked"])
                    assertNull(pages.requests["/background"])

                    runBlocking { requireNotNull(app.appPreferences).setExternalIntentRouting(AppPreferences.ROUTING_PROMPT) }
                    val firstPrompt = "${pages.base}/prompt-open?probe=volatile#ram"
                    val secondPrompt = "${pages.base}/prompt-cancel?probe=volatile#ram"
                    scenario.onActivity { activity ->
                        for (url in listOf(firstPrompt, secondPrompt)) {
                            // Exercise the framework Activity delivery callback;
                            // preserve Scenario's MAIN record for recreation.
                            instrumentation.callActivityOnNewIntent(activity,
                                Intent(activity.intent).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)))
                        }
                    }
                    assertVisibleText(R.string.external_prompt_open)
                    assertEquals(firstPrompt, pendingUrl(scenario))
                    scenario.onActivity { activity ->
                        val state = Bundle()
                        MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java)
                            .apply { isAccessible = true }.invoke(activity, state)
                        assertTrue("External prompt fragment/payload must remain outside saved state", state.isEmpty)
                    }
                    scenario.recreate()
                    assertVisibleText(R.string.external_prompt_open)
                    assertEquals("Recreation lost or advanced the unanswered delivery", firstPrompt, pendingUrl(scenario))
                    assertNull(pages.requests["/prompt-open"])
                    assertNull(pages.requests["/prompt-cancel"])
                    clickAccessibleText("🌐 Startup control · standard")
                    clickAccessibleText(instrumentation.targetContext.getString(R.string.external_prompt_open))
                    await("Confirmed first prompt did not navigate") { pages.requests["/prompt-open"]?.get() == 1 }
                    await("Second prompt did not wait for the first choice") { pendingUrl(scenario) == secondPrompt }
                    assertVisibleText(R.string.external_prompt_cancel)
                    assertNull(pages.requests["/prompt-cancel"])
                    clickAccessibleText(instrumentation.targetContext.getString(R.string.external_prompt_cancel))
                    await("Confirmed/canceled prompt queue did not drain") { pendingUrl(scenario) == null }
                    instrumentation.waitForIdleSync()
                    SystemClock.sleep(500)
                    assertEquals(1, pages.requests["/external-one"]?.get())
                    assertEquals(1, pages.requests["/external-two"]?.get())
                    assertEquals(1, pages.requests["/prompt-open"]?.get())
                    assertNull(pages.requests["/prompt-cancel"])
                    runBlocking { requireNotNull(app.appPreferences).setExternalIntentRouting(AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING) }

                }
            } finally { app.startupStorageBoundary = null }
        }
    }

    /** Run separately after force-stop/relaunch; durable rows come from the control above. */
    @Test fun processRestartRecoversStandardOnly() {
        assertEquals("Must run after actual target process restart", ProcessStartup.State.NotStarted, app.startupState.value)
        val durable = runBlocking {
            requireNotNull(app.metadataRepository).listWorkspacesOrdered().associate { workspace ->
                workspace.id to requireNotNull(app.metadataRepository).listVisibleTabs(workspace.id).map { it.id }
            }
        }
        assertTrue("Restart requires committed standard controls", durable.isNotEmpty())
        val attempts = AtomicInteger()
        app.startupStorageBoundary = { attempts.incrementAndGet() }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("Restart did not recover") { app.isStartupReady }
                scenario.onActivity {
                    assertFalse(app.workspaces.any { it.isPrivate })
                    assertFalse(app.workspaces.flatMap { it.tabs }.any { it.isPrivate })
                    assertEquals(durable, app.workspaces.associate { workspace -> workspace.id.toString() to workspace.tabs.map { tab -> tab.id.toString() } })
                    assertTrue(app.workspaces.flatMap { it.tabs }.count { it.session != null } <= 1)
                    val selected = app.activeTabOrNull()
                    assertTrue(app.workspaces.flatMap { it.tabs }.filter { it !== selected }.all { it.session == null })
                }
                scenario.recreate()
                assertEquals(1, attempts.get())
            }
        } finally { app.startupStorageBoundary = null }
    }
}
