package com.flowlynx.browser.menu

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/** Constructor-bound, RAM-only navigation. Activity removes it before state serialization. */
class BrowserSurfaceSheet(
    private val theme: String,
    private val private: Boolean,
    private val onDismissed: () -> Unit,
    private val fullHeight: Boolean = true,
    private val content: @Composable () -> Unit,
) : BottomSheetDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?) = super.onCreateDialog(savedInstanceState).also {
        if (private) it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        it.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val darkUi = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val lightBars = !private && !darkUi
        it.window?.let { win ->
            androidx.core.view.WindowCompat.getInsetsController(win, win.decorView).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) =
        ComposeView(requireContext()).apply {
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                Flowlynx_Theme(workspaceTheme = theme, isPrivate = private) {
                    SafeChromeOverlay(preferRight = false, avoidIme = false) {
                        Surface(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth()
                            .then(if (fullHeight) Modifier.fillMaxHeight() else Modifier.heightIn(max = maxHeight * 0.92f)),
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    TextButton(onClick = { dismiss() }, modifier = Modifier.heightIn(min = 48.dp)
                                        .semantics { contentDescription = "Dismiss panel" }) {
                                        Surface(Modifier.size(32.dp, 4.dp), shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.outline) {}
                                    }
                                }
                                content()
                            }
                        }
                    }
                }
            }
        }
    override fun onStart() {
        super.onStart()
        dialog?.findViewById<android.view.View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }
    override fun onDismiss(dialog: android.content.DialogInterface) { super.onDismiss(dialog); onDismissed() }
}

@Composable
fun MenuCommand(label: String, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Column(Modifier.fillMaxWidth().padding(4.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Summary reads are optional UI: a failed preference read must not crash navigation. */
@Composable
fun <T> preferenceSummary(flow: Flow<T>?, describe: (T) -> String): String {
    val describeCurrent by rememberUpdatedState(describe)
    val summaries = remember(flow) {
        flow?.map { describeCurrent(it) }?.catch { emit("Unavailable") } ?: flowOf("Unavailable")
    }
    return summaries.collectAsState(initial = "Loading…").value
}
