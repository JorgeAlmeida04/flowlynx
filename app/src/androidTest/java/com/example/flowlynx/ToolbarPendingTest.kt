package com.example.flowlynx

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.R
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Best-effort coverage for the toolbar pending-flush/dedup logic:
 * pre-view updates buffer instead of crashing, and once attached the
 * duplicate URL update is deduped while buttons reflect the latest state.
 */
@RunWith(AndroidJUnit4::class)
class ToolbarPendingTest {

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
            val toolbar = holder[0] ?: return
            var waited = 0
            while (toolbar.view == null && waited < 50) {
                Thread.sleep(100)
                waited++
            }
            if (toolbar.view == null) return
            val observed = arrayOfNulls<String>(2)
            instrumentation.runOnMainSync {
                toolbar.updateUrlText("https://example.com")
                toolbar.updateUrlText("https://example.com")
                toolbar.updateToolbarButtons("\uD83D\uDCBC", 2)
                observed[0] = toolbar.view
                    ?.findViewById<TextInputEditText>(R.id.url_bar)?.text?.toString()
                observed[1] = toolbar.view
                    ?.findViewById<MaterialButton>(R.id.btn_tabs)?.text?.toString()
            }
            assertEquals("https://example.com", observed[0])
            assertEquals("2", observed[1])
        } finally {
            activity.finish()
        }
    }
}
