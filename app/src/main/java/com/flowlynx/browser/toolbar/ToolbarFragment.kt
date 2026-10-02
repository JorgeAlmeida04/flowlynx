package com.flowlynx.browser.toolbar

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.fragment.app.Fragment
import com.flowlynx.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

class ToolbarFragment : Fragment(R.layout.tool_bar) {
    var listener: ToolbarListener? = null

    private lateinit var urlBar: TextInputEditText
    private var pendingUrl: String? = null
    private var pendingEmoji: String? = null
    private var pendingTabCount: Int? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        urlBar = view.findViewById(R.id.url_bar)
        val btnTabs = view.findViewById<MaterialButton>(R.id.btn_tabs)
        val btnWorkspaces = view.findViewById<MaterialButton>(R.id.btn_workspace)
        val btnBack = view.findViewById<MaterialButton>(R.id.btn_back)
        val btnForward = view.findViewById<MaterialButton>(R.id.btn_forward)
        val btnMenu = view.findViewById<MaterialButton>(R.id.btn_menu)

        pendingUrl?.let {
            urlBar.setText(it)
            pendingUrl = null
        }
        if (pendingEmoji != null || pendingTabCount != null) {
            pendingEmoji?.let { emoji ->
                btnWorkspaces.text = emoji
            }
            pendingTabCount?.let { count ->
                btnTabs.text = count.toString()
            }
            pendingEmoji = null
            pendingTabCount = null
        }

        urlBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                val urlToLoad = urlBar.text.toString()
                listener?.onGoCLicked(urlToLoad)
                urlBar.clearFocus()
                try {
                    val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.hideSoftInputFromWindow(urlBar.windowToken, 0)
                } catch (_: Exception) {
                }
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

        btnForward.setOnClickListener {
            listener?.onForwardClicked()
        }

        btnMenu.setOnClickListener {
            listener?.onMenuClick()
        }
    }

    override fun onDestroyView() {
        listener = null
        super.onDestroyView()
    }

    fun focusUrlInput() {
        if (::urlBar.isInitialized) {
            urlBar.post {
                urlBar.requestFocus()
                try {
                    urlBar.selectAll()
                } catch (_: Exception) {
                }
                try {
                    val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showSoftInput(urlBar, InputMethodManager.SHOW_IMPLICIT)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun updateUrlText(url: String?) {
        if (::urlBar.isInitialized) {
            val current = urlBar.text?.toString()
            if (current != (url ?: "")) {
                urlBar.setText(url)
            }
        } else {
            pendingUrl = url
        }
    }

    fun updateToolbarButtons(emoji: String, tabCount: Int) {
        val workspaceButton = view?.findViewById<MaterialButton>(R.id.btn_workspace)
        val tabsButton = view?.findViewById<MaterialButton>(R.id.btn_tabs)
        if (workspaceButton != null && tabsButton != null) {
            workspaceButton.text = emoji
            tabsButton.text = tabCount.toString()
        } else {
            pendingEmoji = emoji
            pendingTabCount = tabCount
        }
    }
}
