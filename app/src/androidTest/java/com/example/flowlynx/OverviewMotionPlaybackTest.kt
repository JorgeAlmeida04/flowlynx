package com.example.flowlynx

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.browser.tabs.TabsSheet
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Real Android frame clock (no Compose test clock), synthetic empty-page fixtures only. */
@RunWith(AndroidJUnit4::class)
class OverviewMotionPlaybackTest {
    @Test fun realFrameClockMorphsPageIntoSharpCardAndBackWithoutChangingSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
        fun await(message: String, check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 20000
            while (!check() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(10)
            assertTrue(message, check())
        }
        val server = java.net.ServerSocket(0)
        val html = """<html><head><title>Field notes</title><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#fbfaf6;color:#293c34;font-family:sans-serif'><div style='padding:28px'><small>FIELD NOTES</small><h1 style='font-size:38px'>Room for curiosity.</h1><div style='height:200px;background:#c7daca;border-radius:16px'></div><p>A crisp preview of the same page.</p>${(1..16).joinToString("") { "<p>Reading line $it — thoughtful spaces for the web.</p>" }}</div></body></html>"""
        val served = java.util.concurrent.atomic.AtomicInteger()
        val responder = Thread {
            while (!server.isClosed) try { server.accept().use { socket ->
                val input = socket.getInputStream().bufferedReader()
                while (!input.readLine().isNullOrEmpty()) { }
                val body = html.toByteArray()
                served.incrementAndGet()
                socket.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush()
                }
            } } catch (_: java.io.IOException) { }
        }.apply { isDaemon = true; start() }
        val activity = instrumentation.startActivitySync(Intent(Intent.ACTION_MAIN)
            .setClassName(instrumentation.targetContext, "com.flowlynx.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app = activity.application as FlowlynxApp
        val keys = listOf(Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.ANIMATOR_DURATION_SCALE)
        val prior = keys.associateWith { Settings.Global.getFloat(activity.contentResolver, it, 1f) }
        fun scale(key: String, value: Float) {
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("settings put global $key $value")).use { it.readBytes() }
        }
        var original: UUID? = null; var fixture: UUID? = null
        try {
            await("Startup ready") { app.isStartupReady && app.ownsUi(activity) }
            instrumentation.waitForIdleSync()
            keys.forEach { scale(it, 1f) }
            lateinit var tab: com.flowlynx.browser.tabs.Tab
            main {
                assertTrue("Capture only synthetic standard fixtures", app.workspaces.none { it.isPrivate })
                original = app.activeWorkspace().id
                fixture = app.createWorkspace("Reading", "●").id
                tab = app.createTab()
            }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(200)
            main {
                activity.onGoCLicked("http://127.0.0.1:${server.localPort}/notes")
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
            }
            try { await("Controlled document ready") { var ready = false; main { ready = tab.title == "Field notes" && tab.previewDocumentReady }; ready } }
            catch (error: AssertionError) {
                var state = ""
                main { state = "session=${tab.session != null}, ready=${tab.previewDocumentReady}, titleMatch=${tab.title == "Field notes"}, targetMatch=${tab.currentUrl.contains("/notes")}, blank=${tab.currentUrl.isBlank()}, searchHome=${tab.currentUrl.contains("duckduckgo.com")}, blankDocument=${tab.currentUrl == "about:blank"}, served=${served.get()}, active=${app.activeTabOrNull() === tab}" }
                throw AssertionError("Controlled page fixture failed: $state", error)
            }
            await("Controlled page painted by compositor") {
                val pixels = instrumentation.uiAutomation.takeScreenshot()
                val painted = pixels != null && (pixels.getPixel(pixels.width / 2, pixels.height * 3 / 4) and 0xFFFFFF) == 0xFBFAF6
                pixels?.recycle(); painted
            }
            await("Reading page has a prepared RAM preview") { var ready = false; main { ready = com.flowlynx.browser.tabs.TabPreviewCache.hasPreview(tab.id) }; ready }
            val session = tab.session; val url = tab.currentUrl
            var page = androidx.compose.ui.geometry.Rect.Zero
            main {
                val view = activity.findViewById<android.view.View>(com.flowlynx.R.id.my_geckoview)
                val location = IntArray(2).also(view::getLocationOnScreen)
                page = androidx.compose.ui.geometry.Rect(location[0].toFloat(), location[1].toFloat(), (location[0]+view.width).toFloat(), (location[1]+view.height).toFloat())
            }
            if (InstrumentationRegistry.getArguments().getString("recordPageMotion") == "true") {
                instrumentation.sendStatus(2, android.os.Bundle().apply { putString("pageMotionPhase", "ready") })
                SystemClock.sleep(800) // Let the external recorder attach to this controlled page.
            }
            repeat(2) { cycle ->
                main { activity.onTabsClick() }
                lateinit var host: TabsSheet
                await("Overview opened") { var ready = false; main { (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet)?.let { host = it; ready = true } }; ready }
                val incoming = mutableListOf<androidx.compose.ui.geometry.Rect>()
                val rawProgressSamples = mutableListOf<Float>()
                val deadline = SystemClock.uptimeMillis() + 3000
                while (SystemClock.uptimeMillis() < deadline) {
                    var settled = false
                    main {
                        host.pageCardFrame?.let(incoming::add)
                        rawProgressSamples.add(host.rawHeroProgress())
                        settled = !host.pageCardRunning && host.pageCardFrame == null &&
                            host.contentAlphaValue == 1f
                    }
                    if (settled) break
                    SystemClock.sleep(4)
                }
                var debug = ""
                main { debug = "cache=${com.flowlynx.browser.tabs.TabPreviewCache.hasPreview(tab.id)}, bounds=${TabsSheet::class.java.getDeclaredField("previewBounds").apply { isAccessible = true }.get(host)}, alpha=${host.contentAlphaValue}, widthDp=${activity.resources.configuration.screenWidthDp}, ready=${tab.previewDocumentReady}, session=${tab.session != null}" }
                assertTrue("Page shrinks through multiple geometry frames: $incoming; $debug", incoming.size >= 2)
                assertTrue("Entry moves from page width toward card width: $incoming", incoming.first().width > incoming.last().width + 10f)
                assertTrue("Hero progress advances over multiple real spring frames: $rawProgressSamples", rawProgressSamples.distinct().size >= 2)
                assertTrue("Spatial spring overshoots past settled progress", rawProgressSamples.any { it > 1.001f })
                main {
                    assertEquals("Final clamped progress settles at exactly 1", 1f, host.heroProgress(), 0f)
                    assertEquals("Spring settles at raw progress 1", 1f, host.rawHeroProgress(), .001f)
                }
                main {
                    val bitmap = requireNotNull(com.flowlynx.browser.tabs.TabPreviewCache.get(tab.id))
                    assertTrue("Preview retains text detail", maxOf(bitmap.width, bitmap.height) > 512)
                    assertTrue(com.flowlynx.browser.tabs.TabPreviewCache.snapshotBytes() <= com.flowlynx.browser.tabs.TabPreviewCache.configuredBudgetBytes())
                    assertSame(session, tab.session); assertEquals(url, tab.currentUrl)
                }
                val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                java.io.File(instrumentation.targetContext.cacheDir, "candy-page-card-$cycle.png").outputStream().use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                screenshot.recycle()
                SystemClock.sleep(350)
                main { host.requireDialog().cancel() }
                val outgoing = mutableListOf<androidx.compose.ui.geometry.Rect>()
                await("Overview dismissed after reverse morph") {
                    var gone = false
                    main { host.pageCardFrame?.let(outgoing::add); gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }
                    gone
                }
                assertTrue("Card grows through multiple geometry frames", outgoing.size >= 2)
                assertTrue("Exit grows toward page width: $outgoing", outgoing.last().width > outgoing.first().width + 10f)
                main { assertSame(session, tab.session); assertEquals(url, tab.currentUrl); assertEquals(tab.id, app.activeTabOrNull()?.id) }
                SystemClock.sleep(500)
            }
            if (InstrumentationRegistry.getArguments().getString("recordPageMotion") == "true") {
                instrumentation.sendStatus(2, android.os.Bundle().apply { putString("pageMotionPhase", "done") })
                SystemClock.sleep(500) // Stop recording before fixture teardown changes the page.
            }
        } finally {
            try {
                main {
                    (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet)?.dismissNow()
                    app.workspaces.indexOfFirst { it.id == original }.takeIf { it >= 0 }?.let(app::switchToWorkspace)
                    fixture?.let(app::deleteWorkspace)
                    activity.finish()
                }
            } finally {
                keys.forEach { scale(it, prior.getValue(it)) }
                server.close(); responder.join(1000)
            }
        }
    }

    @Test fun realFrameClockKeepsOneWindowAndPresentsIntermediateWorkspaceFrames() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
        val activity = instrumentation.startActivitySync(Intent(Intent.ACTION_MAIN)
            .setClassName(instrumentation.targetContext, "com.flowlynx.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app = activity.application as FlowlynxApp
        val keys = listOf(Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.ANIMATOR_DURATION_SCALE)
        val prior = keys.associateWith { Settings.Global.getFloat(activity.contentResolver, it, 1f) }
        fun scale(key: String, value: Float) {
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("settings put global $key $value")).use { it.readBytes() }
        }
        val ids = mutableListOf<UUID>()
        var original: UUID? = null
        fun await(check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 15000
            while (!check() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20)
            assertTrue("Real-clock presentation must settle", check())
        }
        try {
            await { app.isStartupReady }
            keys.forEach { scale(it, 1f) }
            var first = UUID.randomUUID(); var second = UUID.randomUUID()
            main {
                assertTrue("Capture only synthetic standard fixtures", app.workspaces.none { it.isPrivate })
                original = app.activeWorkspace().id
                second = app.createWorkspace("Personal", "○").id; ids.add(second)
                first = app.createWorkspace("Research", "●").id; ids.add(first)
                app.createTab().title = "Motion fixture"
                activity.onTabsClick()
            }
            lateinit var host: TabsSheet; lateinit var window: android.view.Window
            await {
                var ready = false
                main {
                    val sheet = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet
                    ready = sheet?.dialog?.isShowing == true && sheet.contentAlphaValue == 1f
                    if (ready) { host = sheet!!; window = host.requireDialog().window!! }
                }
                ready
            }
            for ((index, id) in listOf(second, first, second, first).withIndex()) {
                main { app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == id }); activity.onTabsClick() }
                var intermediate = 0
                var captured = false
                val deadline = SystemClock.uptimeMillis() + 650
                while (SystemClock.uptimeMillis() < deadline) {
                    main {
                        assertSame(host, activity.supportFragmentManager.findFragmentByTag("TabsSheet"))
                        assertSame(window, host.requireDialog().window)
                        assertEquals(id, host.workspaceId)
                    }
                    if (host.workspaceTransitionRunning) {
                        intermediate++
                        if (!captured) {
                            val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                            java.io.File(instrumentation.targetContext.cacheDir, "candy-real-motion-$index.png").outputStream()
                                .use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                            bitmap.recycle(); captured = true
                        }
                    }
                    SystemClock.sleep(16)
                }
                assertTrue("Real workspace transition has intermediate frames", intermediate > 0)
                assertFalse(host.workspaceTransitionRunning)
                instrumentation.sendStatus(2, android.os.Bundle().apply { putInt("workspaceIndex", index); putInt("intermediateSamples", intermediate) })
            }
            main { host.requireDialog().cancel() }
            await { var gone = false; main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }; gone }
            await { activity.hasWindowFocus() }
            SystemClock.sleep(350)
            val returned = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            java.io.File(instrumentation.targetContext.cacheDir, "candy-real-motion-return.png").outputStream()
                .use { returned.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            returned.recycle()
            main { assertEquals(first, app.activeWorkspace().id); assertEquals(1, app.activeWorkspace().visibleCount()); assertNull(app.activeTabOrNull()?.session) }
        } finally {
            main {
                (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet)?.dismissNow()
                app.workspaces.indexOfFirst { it.id == original }.takeIf { it >= 0 }?.let(app::switchToWorkspace)
                ids.forEach { app.deleteWorkspace(it) }
                activity.finish()
            }
            keys.forEach { scale(it, prior.getValue(it)) }
        }
    }
}
