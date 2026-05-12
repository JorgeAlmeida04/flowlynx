package com.flowlynx.browser.toolbar

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import androidx.fragment.app.Fragment
import com.flowlynx.R
import com.google.android.material.textfield.TextInputEditText

class ToolbarFragment : Fragment(R.layout.tool_bar) {
    var listener: ToolbarListener? = null

    private lateinit var urlBar: TextInputEditText

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        urlBar = view.findViewById(R.id.url_bar)
        val btnTabs = view.findViewById<Button>(R.id.btn_tabs)
        val btnWorkspaces = view.findViewById<Button>(R.id.btn_workspace)
        val btnBack = view.findViewById<Button>(R.id.btn_back)

        urlBar.setOnEditorActionListener { _, actionId, _ ->
            if(actionId == EditorInfo.IME_ACTION_GO) {
                val urlToLoad = urlBar.text.toString()
                listener?.onGoCLicked(urlToLoad)
                true
            } else {
                false
            }
        }

        btnTabs.setOnClickListener {
            listener?.onTabsClick()
        }

        btnWorkspaces.setOnClickListener {
            listener?.onWorkspaceClick()
        }

        btnBack.setOnClickListener {
            listener?.onBackClicked()
        }
    }

    fun updateUrlText(url: String?) {
        urlBar.setText(url)
    }

    fun updateToolbarButtons(emoji: String, tabCount: Int) {
        view?.findViewById<Button>(R.id.btn_workspace)?.text = emoji
        view?.findViewById<Button>(R.id.btn_tabs)?.text = tabCount.toString()
    }
}