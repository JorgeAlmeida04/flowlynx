package com.flowlynx

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

// Notice that MainActivity now IMPLEMENTS our ToolbarListener interface
class MainActivity : AppCompatActivity(), ToolbarListener {

    private lateinit var session: GeckoSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 1. Setup the Engine
        val geckoView = findViewById<GeckoView>(R.id.my_geckoview)
        session = GeckoSession()
        val runtime = GeckoRuntime.create(this)
        session.open(runtime)
        geckoView.setSession(session)

        // 2. Connect to the Toolbar Fragment
        // We find the fragment and say "Hey, I am your listener!"
        val toolbarFragment = supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        // 3. Setup the Navigation Delegate
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                p2: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                p3: Boolean
            ) {
                // Tell the fragment to update its text box
                toolbarFragment.updateUrlText(url)
            }
        }

        // 4. Start the app
        session.loadUri("https://duckduckgo.com")
    }

    // --- These are the functions from the ToolbarListener interface ---

    override fun onGoCLicked(url: String) {
        if (url.startsWith("http")) {
            session.loadUri(url)
        } else {
            session.loadUri("https://$url")
        }
    }

    override fun onBackClicked() {
        session.goBack()
    }
}