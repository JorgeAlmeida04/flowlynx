package com.example.flowlynx

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.R
import com.flowlynx.browser.toolbar.ChromeTestTags
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.UrlPill
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Framework wiring for the pure-Compose URL pill: the collapsed pill shows the
 * origin domain (never the full query-bearing URL), the editor stays out of
 * saved state, and the lock/shield target is present and clickable.
 */
@RunWith(AndroidJUnit4::class)
class UrlPillWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun collapsedPill_showsDomainEditorVolatileAndSecurityClickable() {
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
            val toolbar = requireNotNull(holder[0])
            var waited = 0
            while (toolbar.view == null && waited < 50) {
                Thread.sleep(100)
                waited++
            }
            assertTrue("Production toolbar must be attached", toolbar.view != null)
            var viewSaveEnabled = true
            instrumentation.runOnMainSync {
                toolbar.cancelExpandedInput()
                toolbar.revealControls()
                toolbar.updateUrlText("https://example.com/a?q=secret#frag")
                viewSaveEnabled = toolbar.view?.isSaveEnabled == true
            }
            compose.waitForIdle()
            compose.onNodeWithTag(ChromeTestTags.URL_PILL)
                .assertIsDisplayed()
                .assertTextEquals("example.com")
            assertFalse(viewSaveEnabled)
            assertFalse(UrlPill.shouldPersistInputInSavedState())
            compose.onNodeWithTag(ChromeTestTags.BTN_SECURITY)
                .assertIsDisplayed()
                .assert(hasClickAction())
        } finally {
            activity.finish()
        }
    }
}
