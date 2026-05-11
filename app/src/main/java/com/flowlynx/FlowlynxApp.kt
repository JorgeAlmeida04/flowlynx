package com.flowlynx

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.flowlynx.browser.workspaces.Tab
import com.flowlynx.browser.workspaces.WorkspaceSheet
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class FlowlynxApp(private val activity: AppCompatActivity) : ToolbarListener {

    private var session = mutableListOf<Tab>()
    private var toolbarFragment: ToolbarFragment = ToolbarFragment()

    private val runtime = GeckoRuntime.create(activity)
    private var index = 0

    fun onCreate(savedInstanceState: Bundle?) {
        // Setup the Engine
        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)

        session.add(0, Tab(createNewSession(), ""))
        session.add(1, Tab(createNewSession(), ""))

        geckoView.setSession(session[index].session)

        // Connect to the Toolbar Fragment
        toolbarFragment = activity.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        // Start the app
        session[index].session.loadUri("https://duckduckgo.com")
        session[index].currentUrl = "https://duckduckgo.com"
    }

    private fun createNewSession(): GeckoSession {
        val newSession = GeckoSession()

        // 1. You MUST open the session with the runtime!
        newSession.open(runtime)

        // 2. Give this specific session its own delegate
        newSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                sess: GeckoSession,
                url: String?,
                p2: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                p3: Boolean
            ) {

                // A. Find EXACTLY which tab this session belongs to in our list
                val tabIndex = session.indexOfFirst { it.session == sess }
                if (tabIndex != -1) {
                    // Save the URL to the correct tab's folder
                    session[tabIndex].currentUrl = url ?: ""
                }

                // B. ONLY update the screen's text box if this session is the active one!
                if (sess == session[index].session) {
                    toolbarFragment.updateUrlText(url)
                }
            }
        }

        return newSession
    }

    override fun onGoCLicked(url: String) {
        if (url.startsWith("http")) {
            session[index].session.loadUri(url)
            session[index].currentUrl = url
        } else {
            session[index].session.loadUri("https://$url")
            session[index].currentUrl = "https://$url"
        }
    }

    override fun onBackClicked() {
        session[index].session.goBack()
    }

    override fun onWorkspaceSwitch() {
        var oldIndex = 0
        if (index == session.size - 1 || index < 0){
            index = 0
        } else if(index >= 0 && index < session.size - 1){
            oldIndex = index
            index ++
        }

        session[oldIndex].session.setActive(false)
        session[index].session.setActive(true)

        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[index].session)

        toolbarFragment.updateUrlText(session[index].currentUrl)
    }

    override fun onMenuClick() {
        val sheet = WorkspaceSheet(
            tabs = session,
            onWorkspaceSelected = { index ->
                onWorkspaceSwitch()
            },
            onNewWorkspaceClicked = {
                onWorkspaceCreation()
            }
        )
        sheet.show(activity.supportFragmentManager, "WorkspaceSheet")
    }

    override fun onWorkspaceCreation() {
        val oldIndex = index
        index = session.size

        // Use the factory to safely create, open, and delegate the session!
        val brandNewSession = createNewSession()
        session.add(index, Tab(brandNewSession, ""))

        session[oldIndex].session.setActive(false)
        session[index].session.setActive(true)

        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[index].session)

        toolbarFragment.updateUrlText(session[index].currentUrl)
    }
}