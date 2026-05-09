package com.flowlynx

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.FragmentManager
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.flowlynx.browser.workspaces.Workspace
import com.flowlynx.browser.workspaces.WorkspaceSheet
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class FlowlynxApp(private val activity: AppCompatActivity) : ToolbarListener {

    private var session = mutableListOf<Workspace>()
    private var toolbarFragment: ToolbarFragment = ToolbarFragment()
    private var index = 0

    fun onCreate(savedInstanceState: Bundle?) {
        // 1. Setup the Engine
        val geckoView = activity.findViewById<GeckoView>(R.id.my_geckoview)

        session.add(0, Workspace(GeckoSession()))
        session.add(1, Workspace(GeckoSession()))

        val runtime = GeckoRuntime.create(activity)
        session[0].session.open(runtime)
        session[1].session.open(runtime)
        geckoView.setSession(session[index].session)

        // 2. Connect to the Toolbar Fragment
        toolbarFragment = activity.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        // 3. Setup the Navigation Delegate
        session[index].session.navigationDelegate = object : GeckoSession.NavigationDelegate {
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
        session[index].session.loadUri("https://duckduckgo.com")
        session[index].currentUrl = "https://duckduckgo.com"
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
            workspaces = session,
            onWorkspaceSelected = { index ->
                index
            },
            onNewWorkspaceClicked = {
                Workspace(GeckoSession(), "")
            }
        )
        sheet.show(activity.supportFragmentManager, "WorkspaceSheet")
    }
}