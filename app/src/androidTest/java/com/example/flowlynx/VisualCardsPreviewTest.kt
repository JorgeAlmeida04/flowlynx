package com.example.flowlynx

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabPreviewCache
import com.flowlynx.browser.tabs.TabsSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Device coverage for spec 4.3 visual cards: the bounded RAM-only preview
 * store (byte-budget eviction, hard-close drop, private-workspace eviction)
 * and the private FLAG_SECURE card wiring (fallback without enforcement,
 * bitmap with it). Follows the existing sheet-flow pattern (AndroidJUnit4 +
 * main-thread sheet hosting); the real [Bitmap]/[android.util.LruCache]
 * store cannot run on the JVM, so it is covered here instead of in the
 * shell tests.
 */
@RunWith(AndroidJUnit4::class)
class VisualCardsPreviewTest {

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

    private fun pixelBitmap(color: Int, width: Int = 10, height: Int = 10): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(color)
        }

    private fun hasImageViewWithDrawable(view: View): Boolean {
        if (view is ImageView) return view.drawable != null
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasImageViewWithDrawable(view.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun containsExactText(view: View, text: String): Boolean {
        if (view is TextView && view.text?.toString() == text) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (containsExactText(view.getChildAt(i), text)) return true
            }
        }
        return false
    }

    @Test
    fun boundedStore_evictsEldestAndDropRemoves() {
        TabPreviewCache.clear()
        // 10x10 ARGB_8888 entries cost 400 bytes each: two fit in 1000.
        TabPreviewCache.configure(1000)
        try {
            val first = UUID.randomUUID()
            val second = UUID.randomUUID()
            val third = UUID.randomUUID()
            assertTrue(TabPreviewCache.putOnDeactivate(first, pixelBitmap(0xFFFF0000.toInt()), false))
            assertTrue(TabPreviewCache.putOnDeactivate(second, pixelBitmap(0xFF00FF00.toInt()), false))
            assertNotNull(TabPreviewCache.get(first))
            assertNotNull(TabPreviewCache.get(second))
            // Over budget: the eldest entry is evicted (and recycled).
            assertTrue(TabPreviewCache.putOnDeactivate(third, pixelBitmap(0xFF0000FF.toInt()), true))
            assertNull(TabPreviewCache.get(first))
            assertFalse(TabPreviewCache.hasPreview(first))
            assertNotNull(TabPreviewCache.get(second))
            assertNotNull(TabPreviewCache.get(third))
            assertEquals(800, TabPreviewCache.snapshotBytes())
            // Hard-close drop wiring: the reference is gone immediately.
            TabPreviewCache.remove(second)
            assertNull(TabPreviewCache.get(second))
            assertFalse(TabPreviewCache.hasPreview(second))
            assertEquals(400, TabPreviewCache.snapshotBytes())
            // Private-workspace close wiring: private entries are dropped.
            TabPreviewCache.evictAllPrivate()
            assertNull(TabPreviewCache.get(third))
            assertEquals(0, TabPreviewCache.snapshotBytes())
        } finally {
            TabPreviewCache.clear()
            TabPreviewCache.configure(TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES)
        }
    }

    private fun showPrivateCard(
        secure: Boolean,
        holder: Array<TabsSheet?>,
    ): ActivityScenario<CompactRowsTestActivity> {
        TabPreviewCache.clear()
        TabPreviewCache.configure(TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES)
        val backing = mutableListOf(
            Tab(
                title = "Secret",
                currentUrl = "https://secret.example/page",
                isPrivate = true,
            ),
        )
        val tabId = backing[0].id
        assertTrue(
            TabPreviewCache.putOnDeactivate(tabId, pixelBitmap(0xFFFF00FF.toInt(), 100, 60), true),
        )
        val scenario = ActivityScenario.launch(CompactRowsTestActivity::class.java)
        scenario.onActivity { activity ->
            val sheet = TabsSheet(
                tabs = backing,
                onTabSelected = {},
                onNewTabClicked = {},
                onTabClosed = {},
                initialSwitcherMode = AppPreferences.TAB_SWITCHER_VISUAL_CARDS,
                privatePreviewsSecure = secure,
            )
            holder[0] = sheet
            sheet.show(activity.supportFragmentManager, "TabsSheet")
        }
        assertTrue(
            "visual cards were not built",
            awaitCondition {
                val sheet = holder[0]
                sheet != null && sheet.isAdded && sheet.cardsScroller != null &&
                    sheet.rowActionIds.isNotEmpty()
            },
        )
        return scenario
    }

    @Test
    fun privateCard_withoutSecureFlag_showsFallback() {
        val holder = arrayOfNulls<TabsSheet>(1)
        val scenario = showPrivateCard(secure = false, holder = holder)
        try {
            // cardFound, hasPreviewImage, hasFallbackLabel.
            val result = BooleanArray(3)
            scenario.onActivity {
                val scroll = holder[0]!!.cardsScroller!!
                val tag = findCardTag(scroll)
                val card: View? = if (tag != null) scroll.findViewWithTag(tag) else null
                result[0] = card != null
                result[1] = card != null && hasImageViewWithDrawable(card)
                result[2] = card != null && containsExactText(card, "secret.example")
            }
            assertTrue("card was not rendered", result[0])
            assertFalse(
                "private bitmap rendered without FLAG_SECURE",
                result[1],
            )
            assertTrue(
                "domain-plus-fallback icon was not rendered",
                result[2],
            )
        } finally {
            scenario.close()
            TabPreviewCache.clear()
            TabPreviewCache.configure(TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES)
        }
    }

    @Test
    fun privateCard_withSecureFlag_showsPreview() {
        val holder = arrayOfNulls<TabsSheet>(1)
        val scenario = showPrivateCard(secure = true, holder = holder)
        try {
            // cardFound, hasPreviewImage.
            val result = BooleanArray(2)
            scenario.onActivity {
                val scroll = holder[0]!!.cardsScroller!!
                val tag = findCardTag(scroll)
                val card: View? = if (tag != null) scroll.findViewWithTag(tag) else null
                result[0] = card != null
                result[1] = card != null && hasImageViewWithDrawable(card)
            }
            assertTrue("card was not rendered", result[0])
            assertTrue(
                "private preview was not rendered under FLAG_SECURE",
                result[1],
            )
        } finally {
            scenario.close()
            TabPreviewCache.clear()
            TabPreviewCache.configure(TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES)
        }
    }

    /** The stable tab-UUID tag of the first card in the grid. */
    private fun findCardTag(view: View): String? {
        val tag = view.getTag()
        if (tag is String && tag.contains("-")) return tag
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findCardTag(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }
}
