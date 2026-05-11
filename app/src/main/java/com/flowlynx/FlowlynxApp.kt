package com.flowlynx

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.workspaces.Workspace
import com.flowlynx.browser.workspaces.WorkspaceSheet
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class FlowlynxApp(private val activity: AppCompatActivity) : ToolbarListener {

    private var session = mutableListOf<Workspace>()
    private var toolbarFragment: ToolbarFragment = ToolbarFragment()

    private val runtime = GeckoRuntime.create(activity)
    private var index = 0
    private var tabsIndex = 0

    fun onCreate(savedInstanceState: Bundle?) {
        // Setup the Engine
        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)

        session.add(index, Workspace("Test", "🥀", mutableListOf(), 0))

        session[0].tabs.add(0, Tab(createNewSession(), ""))
        session[0].tabs.add(1, Tab(createNewSession(), ""))

        geckoView.setSession(session[index].tabs[tabsIndex].session)

        // Connect to the Toolbar Fragment
        toolbarFragment = activity.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        // Start the app
        session[index].tabs[tabsIndex].session.loadUri("https://duckduckgo.com")
        session[index].tabs[tabsIndex].currentUrl = "https://duckduckgo.com"
        session[index].activeTabIndex = tabsIndex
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
                val tabIndex = session[0].tabs.indexOfFirst { it.session == sess }
                if (tabIndex != -1) {
                    // Save the URL to the correct tab's folder
                    session[index].tabs[tabIndex].currentUrl = url ?: ""
                }

                // B. ONLY update the screen's text box if this session is the active one!
                if (sess == session[index].tabs[tabsIndex].session) {
                    toolbarFragment.updateUrlText(url)
                }
            }
        }

        return newSession
    }

    override fun onGoCLicked(url: String) {
        if (url.startsWith("http")) {
            session[index].tabs[tabsIndex].session.loadUri(url)
            session[index].tabs[tabsIndex].currentUrl = url
        } else {
            session[index].tabs[tabsIndex].session.loadUri("https://$url")
            session[index].tabs[tabsIndex].currentUrl = "https://$url"
        }
    }

    override fun onBackClicked() {
        session[index].tabs[tabsIndex].session.goBack()
    }

    fun onTabsSwitch() {
        var oldIndex = 0
        if (tabsIndex == session[index].tabs.size - 1 || tabsIndex < 0){
            tabsIndex = 0
        } else if(tabsIndex >= 0 && tabsIndex < session[index].tabs.size - 1){
            oldIndex = tabsIndex
            tabsIndex ++
        }

        session[index].tabs[oldIndex].session.setActive(false)
        session[index].tabs[tabsIndex].session.setActive(true)

        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[index].tabs[tabsIndex].session)

        toolbarFragment.updateUrlText(session[index].tabs[tabsIndex].currentUrl)
        session[index].activeTabIndex = tabsIndex
    }

    override fun onTabsClick() {
        val sheet = TabsSheet(
            tabs = session[index].tabs,
            onTabSelected = { index ->
                onTabsSwitch()
            },
            onNewTabClicked = {
                onTabsCreation()
            }
        )
        sheet.show(activity.supportFragmentManager, "WorkspaceSheet")
    }

    override fun onMenuClick() {

    }

    override fun onWorkspaceClick() {

    }

    fun onTabsCreation() {
        val oldIndex = tabsIndex
        tabsIndex = session[index].tabs.size

        // Use the factory to safely create, open, and delegate the session!
        val brandNewSession = createNewSession()
        session[index].tabs.add(tabsIndex, Tab(brandNewSession, ""))

        session[index].tabs[oldIndex].session.setActive(false)
        session[index].tabs[tabsIndex].session.setActive(true)

        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[index].tabs[tabsIndex].session)

        toolbarFragment.updateUrlText(session[index].tabs[tabsIndex].currentUrl)
        session[index].activeTabIndex = tabsIndex
    }

    fun onWorkspaceCreation(){

    }
}