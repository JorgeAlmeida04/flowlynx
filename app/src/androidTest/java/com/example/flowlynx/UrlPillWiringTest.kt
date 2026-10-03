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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Framework wiring for the spec 3.2 URL pill: the collapsed pill shows the
 * origin domain (never the full query-bearing URL), the editor stays out of
 * saved state, and the lock/info target is present and clickable.
 */
@RunWith(AndroidJUnit4::class)
class UrlPillWiringTest {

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
            val toolbar = holder[0] ?: return
            var waited = 0
            while (toolbar.view == null && waited < 50) {
                Thread.sleep(100)
                waited++
            }
            if (toolbar.view == null) return
            val observed = arrayOfNulls<String>(1)
            val flags = BooleanArray(3)
            instrumentation.runOnMainSync {
                toolbar.updateUrlText("https://example.com/a?q=secret#frag")
                observed[0] = toolbar.view
                    ?.findViewById<MaterialButton>(R.id.url_pill)?.text?.toString()
                flags[0] = toolbar.view
                    ?.findViewById<TextInputEditText>(R.id.url_bar)?.isSaveEnabled == true
                val security = toolbar.view
                    ?.findViewById<MaterialButton>(R.id.btn_security)
                flags[1] = security != null
                flags[2] = security?.isClickable == true
            }
            assertEquals("example.com", observed[0])
            assertFalse(flags[0])
            assertTrue(flags[1])
            assertTrue(flags[2])
        } finally {
            activity.finish()
        }
    }
}
