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
        toolbarFragment.updateToolbarButtons(session[index].emoji, session[index].tabs.size)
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

        newSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(sess: GeckoSession, title: String?) {
                for (workspace in session) {
                    val index = workspace.tabs.indexOfFirst { it.session == sess }
                    if (index != -1) {
                        workspace.tabs[index].title = title ?: ""
                        break
                    }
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

    fun onTabsSwitch(newTab: Int) {
        session[index].tabs[tabsIndex].session.setActive(false)
        session[index].tabs[newTab].session.setActive(true)

        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[index].tabs[newTab].session)

        toolbarFragment.updateUrlText(session[index].tabs[newTab].currentUrl)
        toolbarFragment.updateToolbarButtons(session[index].emoji, session[index].tabs.size)
        session[index].activeTabIndex = newTab
        tabsIndex = newTab
    }

    fun onWorkspaceSwitch(newIndex: Int) {
        session[index].tabs[tabsIndex].session.setActive(false)
        session[newIndex].tabs[session[newIndex].activeTabIndex].session.setActive(true)

        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[newIndex].tabs[session[newIndex].activeTabIndex].session)

        toolbarFragment.updateUrlText(session[newIndex].tabs[session[newIndex].activeTabIndex].currentUrl)
        toolbarFragment.updateToolbarButtons(session[newIndex].emoji, session[newIndex].tabs.size)
        tabsIndex = session[newIndex].activeTabIndex
        index = newIndex
    }

    override fun onTabsClick() {
        val sheet = TabsSheet(
            tabs = session[index].tabs,
            onTabSelected = { index ->
                onTabsSwitch(index)
            },
            onNewTabClicked = {
                onTabsCreation()
            },
            onTabClosed = { index ->
                onTabClose(index)
            }
        )
        sheet.show(activity.supportFragmentManager, "TabsSheet")
    }

    override fun onMenuClick() {

    }

    override fun onWorkspaceClick() {
        val sheet = WorkspaceSheet(
            workspaces = session,
            activeWorkspaceIndex = index,
            onWorkspaceSwitched = { index ->
                onWorkspaceSwitch(index)
            },
            onNewWorkspaceClicked = {
                onWorkspaceCreation()
            }
        )
        sheet.show(activity.supportFragmentManager, "WorkspacesSheet")
    }

    private fun onTabClose(tabInd: Int) {
        val activeWorkspace = session[index]
        val tabToClose = activeWorkspace.tabs[tabInd]
        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)

        tabToClose.session.close()

        activeWorkspace.tabs.removeAt(tabInd)

        if(activeWorkspace.tabs.isEmpty()){
            onTabsCreation()
        } else {
            // If they closed the tab they were actively looking at...
            if (tabInd == activeWorkspace.activeTabIndex) {
                // Fall back to the previous tab (or tab 0)
                activeWorkspace.activeTabIndex = maxOf(0, tabInd - 1)
                val newActiveTab = activeWorkspace.tabs[activeWorkspace.activeTabIndex]
                geckoView.setSession(newActiveTab.session)
                toolbarFragment.updateUrlText(newActiveTab.currentUrl)
            }
            // If they closed a tab to the left of the active one, shift the tracker down 1
            else if (tabInd < activeWorkspace.activeTabIndex) {
                activeWorkspace.activeTabIndex -= 1
            }
        }

        toolbarFragment.updateToolbarButtons(activeWorkspace.emoji, activeWorkspace.tabs.size)
    }

    private fun onTabsCreation() {
        val oldIndex = tabsIndex
        tabsIndex = session[index].tabs.size

        // Use the factory to safely create, open, and delegate the session!
        val brandNewSession = createNewSession()
        session[index].tabs.add(tabsIndex, Tab(brandNewSession, ""))

        session[index].tabs[oldIndex].session.setActive(false)
        session[index].tabs[tabsIndex].session.setActive(true)

        setUpNewTab()
    }

    private fun onWorkspaceCreation(){
        val oldIndex = index
        index = session.size

        val newWorkspace = Workspace("New Workspace", "☠️", mutableListOf(), 0)
        session.add(index, newWorkspace)

        val brandNewSession = createNewSession()
        newWorkspace.tabs.add(newWorkspace.activeTabIndex, Tab(brandNewSession, ""))

        session[oldIndex].tabs[tabsIndex].session.setActive(false)
        session[index].tabs[newWorkspace.activeTabIndex].session.setActive(true)

        tabsIndex = newWorkspace.activeTabIndex

        setUpNewTab()
    }

    private fun setUpNewTab() {
        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)
        geckoView.setSession(session[index].tabs[tabsIndex].session)

        toolbarFragment.updateUrlText(session[index].tabs[tabsIndex].currentUrl)
        toolbarFragment.updateToolbarButtons(session[index].emoji, session[index].tabs.size)
        session[index].activeTabIndex = tabsIndex
    }
}