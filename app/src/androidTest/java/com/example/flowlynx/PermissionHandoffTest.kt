package com.example.flowlynx

import android.os.Bundle
import android.os.SystemClock
import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.permissions.SitePermissions
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.PermissionStore
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.workspaces.Workspace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.FixMethodOrder
import org.junit.runners.MethodSorters
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Actual native dialog, Android permission controller, Room and production Gecko delegates. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PermissionHandoffTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp
    private fun <T> main(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST") return result as T
    }
    private fun field(name: String): Any? = FlowlynxApp::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.get(app)
    private fun set(name: String, value: Any?) = FlowlynxApp::class.java.getDeclaredField(name)
        .apply { isAccessible = true }.set(app, value)
    private var diagnosticObserved: Observed? = null
    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 25_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        val slot = main { app.osPermissionHandoff?.request?.let { "${it.capabilities}/${it.state.stage}" } }
        val operation = main {
            field("pendingSitePermission")?.let { pending ->
                val request = pending.javaClass.getDeclaredField("request").apply { isAccessible = true }.get(pending) as FlowlynxApp.PermissionPromptRequest
                "${request.capabilities}/${request.state.stage}"
            }
        }
        val counters = diagnosticObserved?.let { "requests=${it.requests.get()} grants=${it.grants.get()} denials=${it.denials.get()} android=${it.androidRequests.get()}" }
        assertTrue("$message [$counters operation=$operation slot=$slot controller=${androidVisible()}]", condition())
    }
    private fun drain() = runBlocking {
        withTimeout(20_000) { main { field("pendingDismissStorageTail") as? Job }?.join() }
    }
    private fun node(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun visit(current: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (current.isVisibleToUser && predicate(current)) return current
            for (i in 0 until current.childCount) current.getChild(i)?.let { visit(it)?.let { match -> return match } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::visit)
    }
    private fun click(predicate: (AccessibilityNodeInfo) -> Boolean) {
        await("Visible accessible control was not clickable") {
            var match = node(predicate)
            while (match != null && !match.isClickable) match = match.parent
            match?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }
    private fun nativeAllow() = click { it.text?.toString() == instrumentation.targetContext.getString(R.string.permission_allow_while_using) }
    private fun awaitPermissionSurfacesGone() {
        await("Previous native or Android permission window did not disappear") {
            !androidVisible() && node { it.text?.toString() == instrumentation.targetContext.getString(R.string.permission_allow_while_using) } == null
        }
        instrumentation.waitForIdleSync()
    }
    private fun nativeDeny() = click { it.text?.toString() == instrumentation.targetContext.getString(R.string.permission_deny) }
    private fun androidVisible() = node { it.viewIdResourceName?.contains("permissioncontroller:id/permission_") == true } != null
    private fun androidPromptFor(capability: String): Boolean {
        val words = when (capability) {
            "camera" -> listOf("camera", "pictures")
            "microphone" -> listOf("microphone", "audio")
            "geolocation" -> listOf("location")
            "notification" -> listOf("notifications")
            else -> emptyList()
        }
        return androidVisible() && node { current -> words.any { word -> current.text?.toString()?.lowercase()?.contains(word) == true } } != null
    }
    private fun androidChoice(allow: Boolean) = click {
        val id = it.viewIdResourceName.orEmpty()
        if (allow) id.endsWith("/permission_allow_foreground_only_button") || id.endsWith("/permission_allow_button")
        else id.endsWith("/permission_deny_button")
    }
    private fun back() { instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) }

    private class Pages : AutoCloseable {
        private val server = ServerSocket(0)
        val base = "http://127.0.0.1:${server.localPort}"
        val requests = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
        private val worker = thread(isDaemon = true) {
            while (!server.isClosed) try {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine()?.split(' ')?.getOrNull(1).orEmpty()
                    while (!reader.readLine().isNullOrEmpty()) { }
                    requests.computeIfAbsent(path.substringBefore('?')) { AtomicInteger() }.incrementAndGet()
                    val capability = path.substringAfterLast('/').substringBefore('?')
                    val script = when (capability) {
                        "camera" -> "navigator.mediaDevices.getUserMedia({video:true}).then(s=>{s.getTracks().forEach(t=>t.stop());document.title='Allowed'}).catch(()=>document.title='Denied')"
                        "microphone" -> "navigator.mediaDevices.getUserMedia({audio:true}).then(s=>{s.getTracks().forEach(t=>t.stop());document.title='Allowed'}).catch(()=>document.title='Denied')"
                        "media" -> "navigator.mediaDevices.getUserMedia({audio:true,video:true}).then(s=>{s.getTracks().forEach(t=>t.stop());document.title='Allowed'}).catch(()=>document.title='Denied')"
                        "geolocation" -> "navigator.geolocation.getCurrentPosition(()=>document.title='Located',()=>document.title='Location ended',{timeout:5000})"
                        "notification" -> "Notification.requestPermission().then(x=>document.title=x)"
                        else -> "document.title='Control'"
                    }
                    val body = "<html><head><meta name='viewport' content='width=device-width'><title>Ready $capability</title></head><body><button style='font-size:24px' onclick=\"$script\">Request $capability</button></body></html>".toByteArray()
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                }
            } catch (_: Exception) { if (server.isClosed) break }
        }
        override fun close() { server.close(); worker.join(1000) }
    }
    private class Observed {
        val grants = AtomicInteger()
        val denials = AtomicInteger()
        val androidRequests = AtomicInteger()
        val requests = AtomicInteger()
        val replay = mutableMapOf<SitePermissions.Capability, ((Boolean) -> Unit) -> Unit>()
        private val sessions = java.util.Collections.newSetFromMap(java.util.WeakHashMap<GeckoSession, Boolean>())
        fun observe(session: GeckoSession) {
            if (!sessions.add(session)) return
            val production = requireNotNull(session.permissionDelegate)
            session.permissionDelegate = object : GeckoSession.PermissionDelegate by production {
                override fun onContentPermissionRequest(s: GeckoSession, p: GeckoSession.PermissionDelegate.ContentPermission): GeckoResult<Int>? {
                    requests.incrementAndGet()
                    val cap = when (p.permission) {
                        GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> SitePermissions.Capability.GEOLOCATION
                        GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> SitePermissions.Capability.NOTIFICATION
                        else -> null
                    }
                    if (cap != null) replay[cap] = { record ->
                        requireNotNull(production.onContentPermissionRequest(s, p)).accept {
                            record(it == GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                        }
                    }
                    return production.onContentPermissionRequest(s, p)?.also { result ->
                        result.accept { value -> if (value == GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW) grants.incrementAndGet() else denials.incrementAndGet() }
                    }
                }
                override fun onMediaPermissionRequest(s: GeckoSession, uri: String,
                    video: Array<GeckoSession.PermissionDelegate.MediaSource>?, audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                    callback: GeckoSession.PermissionDelegate.MediaCallback) {
                    requests.incrementAndGet()
                    val capturedVideo = video?.clone()
                    val capturedAudio = audio?.clone()
                    val repeat: ((Boolean) -> Unit) -> Unit = { record ->
                        production.onMediaPermissionRequest(s, uri, capturedVideo, capturedAudio,
                            object : GeckoSession.PermissionDelegate.MediaCallback {
                                override fun grant(v: GeckoSession.PermissionDelegate.MediaSource?, a: GeckoSession.PermissionDelegate.MediaSource?) { record(true) }
                                override fun grant(v: String?, a: String?) { record(true) }
                                override fun reject() { record(false) }
                            })
                    }
                    if (!video.isNullOrEmpty()) replay[SitePermissions.Capability.CAMERA] = repeat
                    if (!audio.isNullOrEmpty()) replay[SitePermissions.Capability.MICROPHONE] = repeat
                    production.onMediaPermissionRequest(s, uri, video, audio, object : GeckoSession.PermissionDelegate.MediaCallback {
                        override fun grant(v: GeckoSession.PermissionDelegate.MediaSource?, a: GeckoSession.PermissionDelegate.MediaSource?) {
                            grants.incrementAndGet(); callback.grant(v, a)
                        }
                        override fun grant(v: String?, a: String?) { grants.incrementAndGet(); callback.grant(v, a) }
                        override fun reject() { denials.incrementAndGet(); callback.reject() }
                    })
                }
                override fun onAndroidPermissionsRequest(s: GeckoSession, permissions: Array<String>?, callback: GeckoSession.PermissionDelegate.Callback) {
                    androidRequests.incrementAndGet()
                    production.onAndroidPermissionsRequest(s, permissions, callback)
                }
            }
        }
    }
    private data class Fixture(val scenario: ActivityScenario<MainActivity>, val db: BrowserDatabase,
        val owner: Workspace, val other: Workspace, val tab: Tab, val pages: Pages, val observed: Observed)
    private fun fixture(privateOwner: Boolean = false, test: (Fixture) -> Unit) {
        Pages().use { pages -> ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Startup did not complete") { app.isStartupReady }
            main { app.commitPendingDismissals() }; drain()
            val originalAttachment = main { app.uiCallbacks as MainActivity }
            val originalPrompter = main { app.permissionPrompter }
            val originalRepo = field("metadataRepository")
            val originalStore = field("permissionStore")
            val originalOwners = main { app.workspaces.toList() }
            val originalIndex = main { app.workspaceIndex }
            val originalCache = main { (field("permissionDecisionCache") as Map<*, *>).toMap() }
            val name = "permission-${UUID.randomUUID()}.db"
            val db = Room.databaseBuilder(instrumentation.targetContext, BrowserDatabase::class.java, name).build()
            val tab = Tab(isPrivate = privateOwner)
            val owner = Workspace("Permission owner", "🌐", mutableListOf(tab), isPrivate = privateOwner)
            val other = Workspace("Permission control", "🌐", mutableListOf(Tab()))
            val observed = Observed()
            diagnosticObserved = observed
            try {
                main {
                    originalOwners.flatMap { it.tabs }.forEach { it.session?.setActive(false) }
                    set("metadataRepository", MetadataRepository(db.browserDao()))
                    set("permissionStore", PermissionStore(db.browserDao()))
                    (field("permissionDecisionCache") as MutableMap<*, *>).clear()
                    app.workspaces.clear(); app.workspaces.addAll(listOf(owner, other)); app.workspaceIndex = 0
                    tab.session = app.createNewSession(owner.id, tab, isPrivate = privateOwner)
                    observed.observe(requireNotNull(tab.session))
                    scenario.onActivity { activity ->
                        val view = activity.findViewById<GeckoView>(R.id.my_geckoview)
                        view.releaseSession(); view.setSession(requireNotNull(tab.session))
                    }
                    app.activateForeground(); app.notifyToolbarState(); app.persistMetadataSnapshot()
                    requireNotNull(tab.session).loadUri("${pages.base}/control")
                }
                drain()
                runBlocking {
                    for (cap in SitePermissions.Capability.entries) requireNotNull(app.permissionStore).save(
                        other.id.toString(), pages.base, cap, SitePermissions.Decision.BLOCK)
                }
                await("Initial control document did not load") { main { tab.title == "Ready control" } }
                test(Fixture(scenario, db, owner, other, tab, pages, observed))
            } finally {
                main {
                    app.permissionReadBoundary = null
                    app.cancelPendingSitePermission()
                    if (app.ownsUi(originalAttachment) && !originalAttachment.isDestroyed) app.permissionPrompter = originalPrompter
                    app.commitPendingDismissals()
                }
                if (main { app.osPermissionHandoff != null }) {
                    if (androidVisible()) back()
                    val deadline = SystemClock.uptimeMillis() + 3000
                    while (main { app.osPermissionHandoff != null } && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50)
                    // A failed UI assertion must not contaminate later independent fixtures.
                    main { app.drainOsPermissionHandoff() }
                }
                drain()
                main {
                    app.workspaces.flatMap { it.tabs }.forEach { it.session?.close() }
                    app.workspaces.clear(); app.workspaces.addAll(originalOwners); app.workspaceIndex = originalIndex
                    set("metadataRepository", originalRepo); set("permissionStore", originalStore)
                    @Suppress("UNCHECKED_CAST") val cache = field("permissionDecisionCache") as MutableMap<Any, Any>
                    cache.clear(); originalCache.forEach { (key, value) -> cache[key!!] = value!! }
                    app.activateForeground(); app.notifyToolbarState()
                }
                diagnosticObserved = null
                db.close(); instrumentation.targetContext.deleteDatabase(name)
            }
        } }
    }
    private fun page(f: Fixture, capability: String) {
        main {
            if (f.tab.session == null) {
                f.tab.session = app.createNewSession(f.owner.id, f.tab)
                f.scenario.onActivity { activity ->
                    activity.findViewById<GeckoView>(R.id.my_geckoview).apply {
                        releaseSession(); setSession(requireNotNull(f.tab.session))
                    }
                }
                app.activateForeground()
            }
            f.observed.observe(requireNotNull(f.tab.session))
            requireNotNull(f.tab.session).loadUri("${f.pages.base}/$capability")
        }
        await("Controlled Gecko page did not load") { main { f.tab.title == "Ready $capability" } }
        click { it.text?.toString() == "Request $capability" }
    }
    private fun reset(f: Fixture, capability: SitePermissions.Capability, decision: SitePermissions.Decision? = null) {
        main { app.setSitePermission(f.owner.id.toString(), f.pages.base, capability, decision, isPrivate = f.owner.isPrivate, tabId = f.tab.id) }
        drain()
    }
    private fun decisions(f: Fixture) = runBlocking { app.siteDecisionsFor(f.owner.id.toString(), f.pages.base, f.owner.isPrivate) }

    @Test fun a_realGeckoCapabilitiesWaitForNativeAndAndroidApproval() = fixture { f ->
        val mode = InstrumentationRegistry.getArguments().getString("permissionMode") ?: "fresh"
        if (mode == "finish") {
            page(f, "geolocation")
            nativeAllow()
            await("Finishing-owner probe did not reach Android") { androidPromptFor("geolocation") }
            val retiring = main { app.uiCallbacks as MainActivity }
            main { retiring.finish() }
            await("Finishing Activity did not deny its engine request") { f.observed.denials.get() == 1 }
            await("Finishing Activity did not reach destruction") { retiring.isDestroyed }
            ActivityScenario.launch(MainActivity::class.java).use {
                await("Finished Activity left its OS slot reserved after relaunch") { main { app.osPermissionHandoff == null } }
                val next = requestContent(f)
                nativeDeny()
                await("Relaunched Activity could not settle a new request") { next.second.get() == 1 }
                assertEquals(0, next.first.get())
            }
            drain()
            assertEquals(0, f.observed.grants.get())
            return@fixture
        }
        if (mode == "partial") {
            page(f, "media")
            nativeAllow()
            await("Combined media Android prompt missing") { androidPromptFor("camera") || androidPromptFor("microphone") }
            val remaining = if (androidPromptFor("camera")) "microphone" else "camera"
            androidChoice(true)
            await("Second media capability Android prompt missing") { androidPromptFor(remaining) }
            androidChoice(false)
            await("Partial Android media approval must deny the whole engine request") { f.observed.denials.get() == 1 }
            assertEquals(0, f.observed.grants.get())
            drain()
            assertNull(decisions(f)[SitePermissions.Capability.CAMERA])
            assertNull(decisions(f)[SitePermissions.Capability.MICROPHONE])
            return@fixture
        }
        var oldResultCode: Int? = null
        val only = InstrumentationRegistry.getArguments().getString("permissionCapability")
        for (capability in SitePermissions.Capability.entries.filter { only == null || only == it.storageKey }) {
            val name = capability.storageKey
            reset(f, capability)
            var deniedBefore = f.observed.denials.get()
            if (mode == "fresh") {
                page(f, name)
                await("Native cancellation surface missing for $name") {
                    node { it.text?.toString() == instrumentation.targetContext.getString(R.string.permission_allow_while_using) } != null
                }
                instrumentation.waitForIdleSync()
                back()
                await("Native cancel did not deny the engine") { f.observed.denials.get() == deniedBefore + 1 }
                drain()
                assertNull("Native cancel wrote a decision", decisions(f)[capability])
                awaitPermissionSurfacesGone()
                deniedBefore++
                page(f, name)
                nativeDeny()
                await("Native refusal did not deny the engine") { f.observed.denials.get() == deniedBefore + 1 }
                drain()
                assertEquals(SitePermissions.Decision.BLOCK, decisions(f)[capability])
                awaitPermissionSurfacesGone()
                deniedBefore++
                reset(f, capability)
            }
            val stored = mode == "stored" || mode == "cancel" || mode == "stored-stale"
            if (stored) reset(f, capability, SitePermissions.Decision.ALLOW)
            val grantedBefore = f.observed.grants.get()
            page(f, name)
            val requestingSession = main { requireNotNull(f.tab.session) }
            if (!stored) nativeAllow()
            await("Android permission UI missing for $name in $mode; Android callbacks=${f.observed.androidRequests.get()}") { androidPromptFor(name) }
            main {
                val activity = app.uiCallbacks as MainActivity
                val registry = Bundle()
                activity.activityResultRegistry.onSaveInstanceState(registry)
                val keys = requireNotNull(registry.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS"))
                val codes = requireNotNull(registry.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS"))
                val code = codes[keys.indexOfFirst { it.startsWith("site-permission-os:") }]
                oldResultCode?.let { old ->
                    assertNotEquals("Android result request code was reused", old, code)
                    assertFalse("Old duplicate result reached a replacement", activity.activityResultRegistry.dispatchResult(old,
                        mapOf("android.permission.ACCESS_FINE_LOCATION" to true)))
                    assertNotNull(app.osPermissionHandoff)
                    assertFalse(requireNotNull(app.osPermissionHandoff).request.state.isTerminal)
                }
                oldResultCode = code
            }
            assertEquals("Native dismissal settled before Android", grantedBefore, f.observed.grants.get())
            assertEquals("Native dismissal denied during Android handoff", deniedBefore, f.observed.denials.get())
            instrumentation.waitForIdleSync()
            SystemClock.sleep(250)
            when (mode) {
                "deny" -> {
                    androidChoice(false)
                    await("Android refusal did not deny $name") { f.observed.denials.get() == deniedBefore + 1 }
                    drain()
                    assertNull("OS denial changed site consent", decisions(f)[capability])
                }
                "cancel" -> {
                    back()
                    await("Android cancellation did not deny $name") { f.observed.denials.get() == deniedBefore + 1 }
                    drain()
                    assertEquals("Cancellation overwrote stored Allow", SitePermissions.Decision.ALLOW, decisions(f)[capability])
                }
                "stale", "stored-stale", "recreate", "interrupt" -> {
                    val purged = CompletableDeferred<Boolean>()
                    var purgePending = false
                    if (mode == "stale" || mode == "stored-stale") main {
                        val action = InstrumentationRegistry.getArguments().getString("permissionInvalidation")
                            ?: if (mode == "stored-stale") "switch" else when (capability) {
                                SitePermissions.Capability.CAMERA -> "navigate"
                                SitePermissions.Capability.MICROPHONE -> "close"
                                SitePermissions.Capability.GEOLOCATION -> "purge"
                                SitePermissions.Capability.NOTIFICATION -> "session"
                            }
                        when (action) {
                            "navigate" -> app.navigate("${f.pages.base}/control")
                            "close" -> { app.closeTab(0); app.undoPendingDismissals() }
                            "purge" -> {
                                purgePending = true
                                app.clearBrowsingData(setOf(com.flowlynx.browser.storage.BrowsingDataPurge.Category.HISTORY),
                                    com.flowlynx.browser.storage.BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { purged.complete(it) }
                            }
                            "session" -> {
                                val old = requireNotNull(f.tab.session)
                                f.tab.session = app.createNewSession(f.owner.id, f.tab)
                                app.activateForeground()
                                f.scenario.onActivity { activity ->
                                    activity.findViewById<GeckoView>(R.id.my_geckoview).apply {
                                        releaseSession(); setSession(requireNotNull(f.tab.session))
                                    }
                                }
                                old.close()
                            }
                            "fence" -> {
                                app.tabCoordinator.fenceWorkspaceDelete(f.owner.id.toString())
                                app.notifyToolbarState()
                                app.tabCoordinator.unfenceWorkspace(f.owner.id.toString())
                            }
                            else -> {
                                app.workspaceIndex = 1; app.activateForeground()
                                app.workspaceIndex = 0; app.activateForeground()
                            }
                        }
                    } else if (mode == "interrupt") {
                        f.scenario.moveToState(Lifecycle.State.CREATED)
                    } else {
                        main { (app.uiCallbacks as MainActivity).recreate() }
                    }
                    await("Stale OS owner did not cancel promptly") { f.observed.denials.get() == deniedBefore + 1 }
                    // Stored/fresh competitors cannot overwrite the still-owned OS result slot.
                    val competitor = requestContent(f, session = requestingSession)
                    await("Stale Android slot admitted a replacement") { competitor.second.get() == 1 }
                    if (mode == "interrupt") {
                        // Scenario's CREATED -> STARTED transition first waits for RESUMED,
                        // which Android's permission controller can prevent. Return through
                        // the actual launcher path without blocking on that intermediate state.
                        app.startActivity(Intent(app, MainActivity::class.java)
                            .setAction(Intent.ACTION_MAIN)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                        await("Interrupted Android UI/result did not return on resume") {
                            main { app.osPermissionHandoff == null } || androidPromptFor(name)
                        }
                    }
                    if (androidVisible()) androidChoice(true)
                    await("Cancelled Android result did not drain") { main { app.osPermissionHandoff == null } }
                    if (mode == "interrupt") await("Interrupted Activity did not resume after result delivery") {
                        f.scenario.state == Lifecycle.State.RESUMED
                    }
                    if (purgePending) assertTrue(runBlocking { withTimeout(20_000) { purged.await() } })
                    drain()
                    if (stored) assertEquals("Stale result changed prior consent", SitePermissions.Decision.ALLOW, decisions(f)[capability])
                    else assertNull("Stale Android result published a decision", decisions(f)[capability])
                    assertEquals(grantedBefore, f.observed.grants.get())
                }
                else -> {
                    androidChoice(true)
                    await("Approved $name did not grant exactly once") { f.observed.grants.get() == grantedBefore + 1 }
                    drain()
                    assertEquals(SitePermissions.Decision.ALLOW, decisions(f)[capability])
                    if (mode == "fresh") exerciseAlreadyGrantedOs(f, capability)
                }
            }
            awaitPermissionSurfacesGone()
            runBlocking { assertEquals(SitePermissions.Capability.entries.size, f.db.browserDao().listOriginPermissions(f.other.id.toString(), f.pages.base).count { it.decision == "block" }) }
        }
    }

    private fun exerciseAlreadyGrantedOs(f: Fixture, capability: SitePermissions.Capability) {
        awaitPermissionSurfacesGone()
        val attachment = main { app.uiCallbacks as MainActivity }
        val prompter = main { requireNotNull(app.permissionPrompter) }
        val nativeRequests = AtomicInteger()
        val storedRequests = AtomicInteger()
        main {
            assertTrue(SitePermissions.osPermissionsFor(setOf(capability)).all {
                app.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                    (it == "android.permission.POST_NOTIFICATIONS" && android.os.Build.VERSION.SDK_INT < 33)
            })
            // Reset only the fixture decision. The page has already stopped its tracks;
            // avoid a revocation reload so the captured document/request remain current.
            app.setSitePermission(f.owner.id.toString(), f.pages.base, capability, null, null, false)
            app.permissionPrompter = { request, respond ->
                if (request.storedAllow) storedRequests.incrementAndGet() else nativeRequests.incrementAndGet()
                prompter(request, respond)
            }
        }
        drain()
        try {
            repeat(2) { index ->
                val results = AtomicInteger()
                val grants = AtomicInteger()
                main { requireNotNull(f.observed.replay[capability]).invoke { allowed ->
                    results.incrementAndGet(); if (allowed) grants.incrementAndGet()
                } }
                if (index == 0) nativeAllow()
                await("Already-granted OS request did not allow $capability on replay $index") { results.get() == 1 }
                instrumentation.waitForIdleSync()
                assertEquals(1, results.get())
                assertEquals(1, grants.get())
                main { assertNull("Held OS permission launched another handoff", app.osPermissionHandoff) }
                assertFalse("Held OS grant displayed Android UI", androidVisible())
                awaitPermissionSurfacesGone()
                drain()
            }
            assertEquals(1, nativeRequests.get())
            assertEquals(1, storedRequests.get())
        } finally {
            main { if (app.ownsUi(attachment) && !attachment.isDestroyed) app.permissionPrompter = prompter }
        }
    }

    private fun requestContent(f: Fixture, origin: String = f.pages.base, session: GeckoSession? = null): Pair<AtomicInteger, AtomicInteger> {
        val grants = AtomicInteger(); val denials = AtomicInteger()
        val permission = requireNotNull(GeckoSession.PermissionDelegate.ContentPermission.fromJson(JSONObject()
            .put("uri", origin).put("principal", "").put("perm", "geolocation").put("value", 1)))
        main {
            val owner = session ?: requireNotNull(f.tab.session)
            requireNotNull(owner.permissionDelegate?.onContentPermissionRequest(owner, permission))
                .accept { value -> if (value == GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW) grants.incrementAndGet() else denials.incrementAndGet() }
        }
        return grants to denials
    }

    @Test fun b_delayedLookupAwayBackDuplicateAndStoppedActivityCannotPublish() = fixture { f ->
        main { f.tab.currentUrl = "${f.pages.base}/document" }
        val read = CompletableDeferred<Unit>()
        val reading = AtomicInteger()
        val cancelled = AtomicInteger()
        main { app.permissionReadBoundary = {
            reading.incrementAndGet()
            try { read.await() } finally { cancelled.incrementAndGet() }
        } }
        val first = requestContent(f)
        await("Production read did not suspend") { reading.get() == 1 }
        // A second request cannot open a surface while the first owns lookup.
        val competitor = requestContent(f)
        await("Competing lookup did not deny") { competitor.second.get() == 1 }
        main { app.workspaceIndex = 1; app.activateForeground(); app.workspaceIndex = 0; app.activateForeground() }
        await("Away/back did not cancel promptly") { first.second.get() == 1 }
        await("Terminal cancellation retained the suspended permission read") { cancelled.get() == 1 }
        assertFalse("Read completed before cancellation was observed", read.isCompleted)
        read.complete(Unit)
        main { app.permissionReadBoundary = null }
        SystemClock.sleep(250)
        assertTrue(decisions(f).isEmpty())
        assertEquals(0, first.first.get())

        var respond: ((FlowlynxApp.PromptChoice) -> Unit)? = null
        var prompt: FlowlynxApp.PermissionPromptRequest? = null
        val productionPrompter = main { app.permissionPrompter }
        main { app.permissionPrompter = { request, callback -> prompt = request; respond = callback } }
        val second = requestContent(f, "https://frame.invalid")
        await("Requesting frame origin was incorrectly bound to top-level origin") { main { respond != null } }
        main { respond!!(FlowlynxApp.PromptChoice.DENY); respond!!(FlowlynxApp.PromptChoice.ALLOW) }
        await("Duplicate callbacks settled more than once") { second.second.get() == 1 }
        drain()
        runBlocking {
            assertEquals(SitePermissions.Decision.BLOCK, app.siteDecisionsFor(f.owner.id.toString(), "https://frame.invalid", false)[SitePermissions.Capability.GEOLOCATION])
        }
        assertTrue(requireNotNull(prompt).state.isTerminal)
        main { app.permissionPrompter = productionPrompter }

        val interrupted = requestContent(f)
        await("Native interruption did not reach dialog") {
            node { it.text?.toString() == instrumentation.targetContext.getString(R.string.permission_allow_while_using) } != null
        }
        f.scenario.moveToState(Lifecycle.State.CREATED)
        await("Native Activity interruption did not deny promptly") { interrupted.second.get() == 1 }
        val stopped = requestContent(f)
        await("Stopped Activity accepted an engine request") { stopped.second.get() == 1 }
        assertEquals(0, stopped.first.get())
        val androidDenials = AtomicInteger()
        main {
            requireNotNull(f.tab.session?.permissionDelegate).onAndroidPermissionsRequest(requireNotNull(f.tab.session), emptyArray(),
                object : GeckoSession.PermissionDelegate.Callback {
                    override fun grant() { fail("Stopped Activity Android delegate granted") }
                    override fun reject() { androidDenials.incrementAndGet() }
                })
        }
        assertEquals(1, androidDenials.get())
        f.scenario.moveToState(Lifecycle.State.RESUMED)
        assertTrue(decisions(f).isEmpty())
    }

    @Test fun c_nativeAndLookupInvalidationsCannotPublishAfterReturningToOwner() = fixture { f ->
        val productionPrompter = main { app.permissionPrompter }
        var callback: ((FlowlynxApp.PromptChoice) -> Unit)? = null
        var surfaceCount = 0
        main { app.permissionPrompter = { _, respond -> surfaceCount++; callback = respond } }
        try {
            for (lookup in listOf(true, false)) for (action in listOf("navigate", "reload", "close", "session", "fence", "purge", "ui")) {
                main {
                    f.tab.title = ""
                    if (f.tab.session == null) {
                        f.tab.session = app.createNewSession(f.owner.id, f.tab)
                        f.scenario.onActivity { activity ->
                            activity.findViewById<GeckoView>(R.id.my_geckoview).apply {
                                releaseSession(); setSession(requireNotNull(f.tab.session))
                            }
                        }
                        app.activateForeground()
                    }
                    requireNotNull(f.tab.session).loadUri("${f.pages.base}/control")
                }
                await("Control document did not settle before $action invalidation at lookup=$lookup") { main { f.tab.title == "Ready control" } }
                val release = CompletableDeferred<Unit>()
                val reading = AtomicInteger()
                callback = null
                main { app.permissionReadBoundary = if (lookup) ({ reading.incrementAndGet(); release.await() }) else null }
                val request = requestContent(f)
                if (lookup) await("Lookup boundary was not reached") { reading.get() == 1 }
                else await("Native prompt was not reached") { main { callback != null } }
                val purge = CompletableDeferred<Boolean>()
                val reloadBefore = f.pages.requests["/control"]?.get() ?: 0
                main {
                    when (action) {
                        "navigate" -> app.navigate("${f.pages.base}/next")
                        "reload" -> requireNotNull(f.tab.session).reload()
                        "close" -> { app.closeTab(0); app.undoPendingDismissals() }
                        "session" -> {
                            val old = requireNotNull(f.tab.session)
                            f.tab.session = app.createNewSession(f.owner.id, f.tab)
                            app.activateForeground()
                            f.scenario.onActivity { activity ->
                                activity.findViewById<GeckoView>(R.id.my_geckoview).apply {
                                    releaseSession(); setSession(requireNotNull(f.tab.session))
                                }
                            }
                            old.close()
                        }
                        "fence" -> {
                            app.tabCoordinator.fenceWorkspaceDelete(f.owner.id.toString())
                            app.notifyToolbarState()
                            app.tabCoordinator.unfenceWorkspace(f.owner.id.toString())
                        }
                        "purge" -> app.clearBrowsingData(setOf(com.flowlynx.browser.storage.BrowsingDataPurge.Category.HISTORY),
                            com.flowlynx.browser.storage.BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { purge.complete(it) }
                        "ui" -> {
                            val activity = app.uiCallbacks as MainActivity
                            app.releaseUi(activity); app.uiCallbacks = activity
                            app.setPermissionUiActive(activity, true)
                            app.permissionPrompter = { _, respond -> surfaceCount++; callback = respond }
                        }
                    }
                    // This runs before Gecko can report the newly requested navigation.
                    if (action != "reload") callback?.invoke(FlowlynxApp.PromptChoice.DENY)
                }
                await("$action did not cancel $lookup promptly") { request.second.get() == 1 }
                if (action == "reload") {
                    await("Same-URL Gecko reload did not fetch the current document") {
                        (f.pages.requests["/control"]?.get() ?: 0) > reloadBefore
                    }
                    main { callback?.invoke(FlowlynxApp.PromptChoice.DENY) }
                }
                release.complete(Unit)
                if (action == "purge") assertTrue(runBlocking { withTimeout(20_000) { purge.await() } })
                main { app.permissionReadBoundary = null }
                drain()
                assertEquals(0, request.first.get())
                assertTrue("$action published a stale decision", decisions(f).isEmpty())
            }
        } finally { main { app.permissionReadBoundary = null; app.permissionPrompter = productionPrompter } }
    }

    @Test fun d_privateConsentAndDecisionsNeverReachRoomOrSavedState() = fixture(privateOwner = true) { f ->
        val requireOsHandoff = InstrumentationRegistry.getArguments().getString("requirePrivateOsHandoff") == "true"
        if (requireOsHandoff) main {
            assertEquals("Run the pending-private case in a fresh installation",
                android.content.pm.PackageManager.PERMISSION_DENIED,
                app.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION"))
        }
        val writes = AtomicInteger()
        val dao = object : com.flowlynx.browser.storage.BrowserDao by f.db.browserDao() {
            override suspend fun upsertOriginPermission(permission: com.flowlynx.browser.storage.OriginPermissionEntity) {
                writes.incrementAndGet()
                f.db.browserDao().upsertOriginPermission(permission)
            }
        }
        main { set("permissionStore", PermissionStore(dao)) }
        val productionPrompter = main { requireNotNull(app.permissionPrompter) }
        var response: ((FlowlynxApp.PromptChoice) -> Unit)? = null
        main { app.permissionPrompter = { request, respond -> response = respond; productionPrompter(request, respond) } }
        val forcedPending = InstrumentationRegistry.getArguments().getString("forcePrivatePending") == "true"
        if (forcedPending) main {
            assertNotEquals(android.content.pm.PackageManager.PERMISSION_GRANTED,
                app.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION"))
        }
        val request = requestContent(f)
        nativeAllow()
        await("Private request did not reach OS or engine") { request.first.get() == 1 || androidPromptFor("geolocation") }
        main {
            if (requireOsHandoff) {
                assertEquals("Private request settled before Android approval", 0, request.first.get())
                assertEquals(com.flowlynx.browser.permissions.PermissionRequestState.Stage.OS_HANDOFF,
                    requireNotNull(app.osPermissionHandoff).request.state.stage)
            }
            if (forcedPending) assertNotNull("Forced private case did not retain an OS handoff", app.osPermissionHandoff)
            val state = Bundle()
            MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java)
                .apply { isAccessible = true }.invoke(app.uiCallbacks as MainActivity, state)
            assertTrue("Private pending permission entered saved state", state.isEmpty)
            if (app.osPermissionHandoff != null) {
                val routing = MainActivity::class.java.getDeclaredField("permissionResultRouting")
                    .apply { isAccessible = true }.get(null) as Bundle
                assertEquals(setOf("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS", "KEY_COMPONENT_ACTIVITY_REGISTERED_RCS",
                    "KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS", "KEY_COMPONENT_ACTIVITY_PENDING_RESULT"), routing.keySet())
                assertTrue(requireNotNull(routing.getBundle("KEY_COMPONENT_ACTIVITY_PENDING_RESULT")).isEmpty)
                assertEquals(1, requireNotNull(routing.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS")).size)
                assertTrue(requireNotNull(routing.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS"))
                    .single().startsWith("site-permission-os:"))
            }
        }
        if (request.first.get() == 0) androidChoice(true)
        await("Private approval did not grant") { request.first.get() == 1 }
        main { requireNotNull(response)(FlowlynxApp.PromptChoice.DENY) }
        drain()
        assertEquals(SitePermissions.Decision.ALLOW, decisions(f)[SitePermissions.Capability.GEOLOCATION])
        assertEquals(0, writes.get())
        runBlocking {
            assertTrue(f.db.browserDao().listOriginPermissions(f.owner.id.toString(), f.pages.base).isEmpty())
            assertEquals(4, f.db.browserDao().listOriginPermissions(f.other.id.toString(), f.pages.base).size)
        }
        main {
            val state = Bundle()
            MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java)
                .apply { isAccessible = true }.invoke(app.uiCallbacks as MainActivity, state)
            assertTrue("Private request identity/decision entered saved state", state.isEmpty)
            app.permissionPrompter = productionPrompter
        }
    }


    @Test fun e_staleNativeDialogDisappearsAndCurrentDialogSettles() = fixture { f ->
        val stale = requestContent(f)
        await("Native stale-owner dialog was not displayed") {
            node { it.text?.toString() == instrumentation.targetContext.getString(R.string.permission_allow_while_using) } != null
        }
        main { app.workspaceIndex = 1; app.activateForeground(); app.workspaceIndex = 0; app.activateForeground() }
        await("Stale native owner did not deny") { stale.second.get() == 1 }
        awaitPermissionSurfacesGone()
        f.scenario.moveToState(Lifecycle.State.CREATED)
        f.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitPermissionSurfacesGone()
        val current = requestContent(f)
        nativeDeny()
        await("Current dialog after stale dismissal did not settle") { current.second.get() == 1 }
        awaitPermissionSurfacesGone()
        assertEquals(0, stale.first.get())
        assertEquals(0, current.first.get())
        drain()
        assertEquals(SitePermissions.Decision.BLOCK, decisions(f)[SitePermissions.Capability.GEOLOCATION])
    }

    @Test fun f_recreationPreservesOtherLaunchedAndPendingRegistryRoutes() = fixture { f ->
        val heldOs = main { app.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (InstrumentationRegistry.getArguments().getString("forceRegistryPending") == "true") assertFalse(heldOs)
        val request = if (heldOs) null else requestContent(f)
        if (!heldOs) {
            nativeAllow()
            await("Registry recreation probe did not reach Android") { androidPromptFor("geolocation") }
        }
        val old = main { app.uiCallbacks as MainActivity }
        var retainedPermission = Bundle()
        val otherKey = "permission-regression-other"
        val pendingKey = "permission-regression-pending"
        var otherCode = 0
        main {
            val registry = old.activityResultRegistry
            val other = registry.register(otherKey, androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { }
            val pending = registry.register(pendingKey, androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { }
            val state = Bundle()
            registry.onSaveInstanceState(state)
            val keys = requireNotNull(state.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS"))
            val codes = requireNotNull(state.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS"))
            otherCode = codes[keys.indexOf(otherKey)]
            val permissionIndex = keys.indexOfFirst { it.startsWith("site-permission-os:") }
            retainedPermission = Bundle().apply {
                putStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS", arrayListOf(keys[permissionIndex]))
                putIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS", arrayListOf(codes[permissionIndex]))
                putStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS", arrayListOf(keys[permissionIndex]))
                putBundle("KEY_COMPONENT_ACTIVITY_PENDING_RESULT", Bundle())
            }
            val launched = requireNotNull(state.getStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS"))
            launched.add(otherKey)
            // Seed an outstanding external route and a completed-but-undelivered result
            // through the real registry serialization boundary; neither enters retained RAM.
            pending.unregister()
            state.getBundle("KEY_COMPONENT_ACTIVITY_PENDING_RESULT")!!.putParcelable(pendingKey,
                androidx.activity.result.ActivityResult(android.app.Activity.RESULT_OK, Intent().putExtra("control", "pending")))
            registry.onRestoreInstanceState(state)
            old.recreate()
        }
        await("Activity recreation did not attach a replacement") { main { app.uiCallbacks !== old && app.uiCallbacks is MainActivity } }
        val otherResults = AtomicInteger()
        val pendingResults = AtomicInteger()
        main {
            val replacement = app.uiCallbacks as MainActivity
            // The isolated forced run exercises onCreate's actual OS-handoff restore.
            // Full-class runs already hold OS grants; exercise the same production merge
            // on the recreated registry without manufacturing a second Android request.
            if (heldOs) MainActivity::class.java.getDeclaredMethod("restorePermissionResultRouting", Bundle::class.java)
                .apply { isAccessible = true }.invoke(replacement, retainedPermission)
            val registry = replacement.activityResultRegistry
            registry.register(otherKey, androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
                assertEquals("other", result.data?.getStringExtra("control")); otherResults.incrementAndGet()
            }
            registry.register(pendingKey, androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
                assertEquals("pending", result.data?.getStringExtra("control")); pendingResults.incrementAndGet()
            }
            assertTrue(registry.dispatchResult(otherCode, android.app.Activity.RESULT_OK, Intent().putExtra("control", "other")))
        }
        await("Permission route restore lost an unrelated launched result") { otherResults.get() == 1 }
        await("Permission route restore lost an unrelated pending result") { pendingResults.get() == 1 }
        if (androidVisible()) androidChoice(true)
        await("Recreated permission result did not drain") { main { app.osPermissionHandoff == null } }
        if (request != null) {
            assertEquals(0, request.first.get())
            assertEquals(1, request.second.get())
        }
    }

}
