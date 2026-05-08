package com.flowlynx

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class FlowlynxApp(private val activity: AppCompatActivity) : ToolbarListener {

    private var session = mutableListOf<GeckoSession>()

    private var index = 0;

    fun onCreate(savedInstanceState: Bundle?) {
        // 1. Setup the Engine
        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)

        session.add(0, GeckoSession())
        session.add(1, GeckoSession())

        val runtime = GeckoRuntime.create(activity)
        session[0].open(runtime)
        session[1].open(runtime)
        geckoView.setSession(session[index])

        // 2. Connect to the Toolbar Fragment
        val toolbarFragment = activity.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        // 3. Setup the Navigation Delegate
        session[index].navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                p2: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                p3: Boolean
            ) {
                toolbarFragment.updateUrlText(url)
            }
        }

        // 4. Start the app
        session[index].loadUri("https://duckduckgo.com")
    }

    override fun onGoCLicked(url: String) {
        if (url.startsWith("http")) {
            session[index].loadUri(url)
        } else {
            session[index].loadUri("https://$url")
        }
    }

    override fun onBackClicked() {
        session[index].goBack()
    }

    override fun onWorkspaceSwitch() {
        var oldIndex = index
        if (index == session.size - 1 || index < 0){
            index = 0
        } else if(index >= 0 && index < session.size - 1){
            index ++
        }

        session[oldIndex].setActive(false)
        session[index].setActive(true)

        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[index])
    }
}