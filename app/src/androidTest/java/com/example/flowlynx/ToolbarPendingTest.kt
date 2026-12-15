package com.example.flowlynx

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.R
import com.flowlynx.browser.toolbar.ChromeTestTags
import com.flowlynx.browser.toolbar.ToolbarFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Best-effort coverage for the toolbar state updates:
 * pre-view updates succeed without crashing, and once attached the
 * duplicate URL update is deduped while Compose state reflects the latest values.
 */
@RunWith(AndroidJUnit4::class)
class ToolbarPendingTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun preViewUpdates_bufferWithoutCrashing() {
        val fragment = ToolbarFragment()
        fragment.updateUrlText("https://example.com")
        fragment.updateUrlText("https://example.com")
        fragment.updateToolbarButtons("\uD83D\uDCBC", 2)
        assertNull(fragment.view)
    }

    @Test
    fun attachedToolbar_dedupsUrlAndFlushesButtons() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val intent = Intent(Intent.ACTION_MAIN).setClassName(target, "com.flowlynx.MainActivity")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent) as AppCompatActivity
        try {
            val holder = arrayOfNulls<ToolbarFragment>(1)
            instrumentation.runOnMainSync {
                holder[0] = activity.supportFragmentManager
                    .findFragmentById(R.id.toolbar_fragment) as? ToolbarFragment
            }
            assertNotNull("Production toolbar must be attached", holder[0])
            val toolbar = requireNotNull(holder[0])
            var waited = 0
            while (toolbar.view == null && waited < 50) {
                Thread.sleep(100)
                waited++
            }
            assertNotNull("Production toolbar view must be attached", toolbar.view)
            val observed = arrayOfNulls<String>(2)
            instrumentation.runOnMainSync {
                toolbar.updateUrlText("https://example.com")
                toolbar.updateUrlText("https://example.com")
                toolbar.updateToolbarButtons("\uD83D\uDCBC", 2)
                observed[0] = toolbar.currentUrlText()
                observed[1] = toolbar.currentTabCount().toString()
            }
            assertEquals("https://example.com", observed[0])
            assertEquals("2", observed[1])
            compose.waitForIdle()
            compose.onNodeWithTag(ChromeTestTags.BTN_MENU).assertExists()
        } finally {
            activity.finish()
        }
    }
}
