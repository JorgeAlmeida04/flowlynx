package com.example.flowlynx

import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.swipeRight
import androidx.test.espresso.action.ViewActions.swipeUp
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withTagValue
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabsSheet
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.Matcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device coverage for spec 4.2 compact rows: tap-select dismiss, swipe
 * dismissal from the row background and the tap target (past threshold,
 * sub-threshold snap-back, vertical never dismisses, gone-tab snap-back),
 * the bounded 7-row viewport, scroll-anchor restore across mode toggles,
 * and the TalkBack Close / Move Up / Down actions. Follows the existing
 * sheet-flow pattern (AndroidJUnit4 + main-thread sheet hosting).
 */
@RunWith(AndroidJUnit4::class)
class CompactTabRowsTest {

    private fun makeTabs(count: Int, backing: MutableList<Tab>): List<String> {
        val names = listOf(
            "Alpha" to "https://alpha.example/",
            "Beta" to "https://beta.example/",
            "Gamma" to "https://gamma.example/",
            "Delta" to "https://delta.example/",
            "Epsilon" to "https://epsilon.example/",
            "Zeta" to "https://zeta.example/",
            "Eta" to "https://eta.example/",
            "Theta" to "https://theta.example/",
            "Iota" to "https://iota.example/",
            "Kappa" to "https://kappa.example/",
        )
        repeat(count) { i ->
            backing.add(Tab(title = names[i].first, currentUrl = names[i].second))
        }
        return backing.map { it.id.toString() }
    }

    private inner class SheetHarness(val ids: List<String>, val backing: MutableList<Tab>) {
        val selected = mutableListOf<Int>()
        val closed = mutableListOf<Int>()
        val moved = mutableListOf<Pair<Int, Int>>()
        lateinit var sheet: TabsSheet

        fun show(scenario: ActivityScenario<CompactRowsTestActivity>) {
            scenario.onActivity { activity ->
                sheet = TabsSheet(
                    tabs = backing,
                    onTabSelected = { selected.add(it) },
                    onNewTabClicked = {},
                    onTabClosed = { closed.add(it) },
                    onTabMoved = { from, to -> moved.add(from to to) },
                )
                sheet.show(activity.supportFragmentManager, "TabsSheet")
            }
            assertTrue(
                "sheet was not added",
                awaitCondition { ::sheet.isInitialized && sheet.isAdded },
            )
            assertTrue(
                "row actions were not built",
                awaitCondition { ::sheet.isInitialized && sheet.rowActionIds.isNotEmpty() },
            )
        }
    }

    private fun awaitCondition(timeoutMs: Long = 8000, pollMs: Long = 100, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            try {
                if (cond()) return true
            } catch (_: Exception) {
            }
            Thread.sleep(pollMs)
        }
        return try {
            cond()
        } catch (_: Exception) {
            false
        }
    }

    /** Short horizontal drag (~10% width): must snap back, never dismiss. */
    private fun shortSwipeRight(): ViewAction = object : ViewAction {
        override fun getConstraints(): Matcher<View> = isDisplayed()
        override fun getDescription(): String = "sub-threshold horizontal swipe"
        override fun perform(uiController: UiController, view: View) {
            val w = view.width.toFloat()
            val y = (view.height / 2).toFloat()
            val downTime = SystemClock.uptimeMillis()
            fun ev(action: Int, x: Float): MotionEvent =
                MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            view.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, w * 0.4f))
            view.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, w * 0.5f))
            uiController.loopMainThreadForAtLeast(50)
            view.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, w * 0.5f))
            uiController.loopMainThreadForAtLeast(400)
        }
    }

    @Test
    fun tapSelect_switchesAndDismisses() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(3, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            onView(withText("Beta")).perform(click())
            assertTrue(awaitCondition { harness.selected == listOf(1) })
            assertTrue(awaitCondition { !harness.sheet.isAdded })
        } finally {
            scenario.close()
        }
    }

    @Test
    fun swipeFromButtonPastThreshold_closesTab() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(3, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            // Swipe starts on the tap target (button), not the row background.
            onView(withText("Gamma")).perform(swipeRight())
            assertTrue(awaitCondition { harness.closed == listOf(2) })
            assertTrue(awaitCondition { !harness.sheet.isAdded })
        } finally {
            scenario.close()
        }
    }

    @Test
    fun subThresholdSwipe_snapsBackWithoutClose() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(3, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            onView(withTagValue(equalTo<Any>(harness.ids[1]))).perform(shortSwipeRight())
            assertTrue(harness.closed.isEmpty())
            val translation = floatArrayOf(-1f)
            val settled = awaitCondition {
                scenario.onActivity {
                    val row: View? = harness.sheet.rowsScroller?.findViewWithTag(harness.ids[1])
                    translation[0] = row?.translationX ?: -1f
                }
                translation[0] == 0f
            }
            assertTrue("row did not snap back", settled)
            assertTrue(harness.sheet.isAdded)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun verticalSwipe_neverDismisses() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(5, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            onView(withText("Beta")).perform(swipeUp())
            Thread.sleep(500)
            assertTrue(harness.closed.isEmpty())
            assertTrue(harness.sheet.isAdded)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun swipeAfterTabGone_snapsBackWithoutClose() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(3, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            val goneId = harness.ids[1]
            scenario.onActivity { backing.removeAt(1) }
            onView(withTagValue(equalTo<Any>(goneId))).perform(swipeRight())
            Thread.sleep(500)
            assertTrue(harness.closed.isEmpty())
            assertTrue(harness.sheet.isAdded)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun boundedViewport_fitsSevenRows() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(10, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            scenario.onActivity { activity ->
                val scroll = harness.sheet.rowsScroller!!
                val density = activity.resources.displayMetrics.density
                val rowDp = TabsSheet.compactRowHeightDp(TabsSheet.maxLinesForFontScale(1f))
                val expectedPx = ((7 * (rowDp + TabsSheet.ROW_SPACING_DP)) * density).toInt()
                assertEquals(expectedPx, scroll.layoutParams.height)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun modeToggle_preservesScrollAnchor() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(10, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            scenario.onActivity { harness.sheet.rowsScroller?.scrollTo(0, 200) }
            onView(withText("Visual Cards")).perform(click())
            onView(withText("Compact List")).perform(click())
            val scrollY = intArrayOf(-1)
            assertTrue(
                "scroll anchor was not restored",
                awaitCondition {
                    scenario.onActivity {
                        scrollY[0] = harness.sheet.rowsScroller?.scrollY ?: -1
                    }
                    scrollY[0] == 200
                },
            )
        } finally {
            scenario.close()
        }
    }

    @Test
    fun talkBackClose_invokesSameDismissal() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(3, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            val tabId = harness.ids[0]
            val closeId = harness.sheet.rowActionIds["$tabId:close"]!!
            // Edge rows expose only valid moves: no Move up on the first row.
            assertFalse(harness.sheet.rowActionIds.containsKey("$tabId:up"))
            assertTrue(harness.sheet.rowActionIds.containsKey("$tabId:down"))
            val invoked = BooleanArray(1)
            scenario.onActivity {
                val button: View = harness.sheet.rowsScroller!!.findViewWithTag(tabId)
                invoked[0] = button.performAccessibilityAction(closeId, null)
            }
            assertTrue(invoked[0])
            assertTrue(awaitCondition { harness.closed == listOf(0) })
        } finally {
            scenario.close()
        }
    }

    @Test
    fun talkBackMoveUp_reordersThroughMoveCommand() {
        val backing = mutableListOf<Tab>()
        val harness = SheetHarness(makeTabs(3, backing), backing)
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        try {
            harness.show(scenario)
            val tabId = harness.ids[2]
            val upId = harness.sheet.rowActionIds["$tabId:up"]!!
            val invoked = BooleanArray(1)
            scenario.onActivity {
                val button: View = harness.sheet.rowsScroller!!.findViewWithTag(tabId)
                invoked[0] = button.performAccessibilityAction(upId, null)
            }
            assertTrue(invoked[0])
            assertTrue(awaitCondition { harness.moved == listOf(2 to 1) })
        } finally {
            scenario.close()
        }
    }
}

class CompactRowsTestActivity : FragmentActivity() {
    lateinit var container: FrameLayout
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = FrameLayout(this)
        setContentView(container)
    }
}
