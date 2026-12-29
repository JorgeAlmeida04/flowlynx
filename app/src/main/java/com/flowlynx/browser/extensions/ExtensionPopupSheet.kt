package com.flowlynx.browser.extensions

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.flowlynx.browser.panels.ExpressivePanelEntry
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.browser.workspaces.WorkspaceTheme
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.flowlynx.ui.theme.LocalFlowlynxRadii
import com.flowlynx.ui.theme.OutfitFontFamily
import com.flowlynx.ui.theme.PrivateModeBadge
import com.flowlynx.ui.theme.resolveDarkTheme
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Spec 5.3 / CAP-7 single bounded extension action popup surface in Jetpack Compose.
 *
 * One bottom sheet hosting exactly one popup view (the `GeckoView` created,
 * opened, and owned by `MainActivity` on the shared runtime). The popup
 * container is bounded at 60% of the viewport height (`ExtensionPopupGuard.popupMaxHeightPx`)
 * so long popup content never grows the sheet; title and Close stay reachable
 * at 200% font scale via the outer scroll. No popup preview or state is
 * persisted; teardown runs through [onDismissed] exactly once per dismissal.
 */
class ExtensionPopupSheet(
    private val popupTitle: String,
    private val closeLabel: String,
    private val onDismissed: () -> Unit = {},
    private val workspaceTheme: String = WorkspaceTheme.THEME_SYSTEM,
    private val isPrivate: Boolean = false,
    private val themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
    private val extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
) : BottomSheetDialogFragment() {

    private var popupView: View? = null
    private var popupHost: FrameLayout? = null

    /** Attach the engine-bound popup view before showing. Never persisted. */
    fun setPopupView(view: View) {
        popupView = view
        val host = popupHost
        if (host != null) {
            attachPopupToHost(host, view)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?) = super.onCreateDialog(savedInstanceState).also { dialog ->
        if (isPrivate) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val resolvedDark = resolveDarkTheme(themeMode, systemDark)
        val lightBars = !isPrivate && !resolvedDark
        dialog.window?.let { win ->
            androidx.core.view.WindowCompat.getInsetsController(win, win.decorView).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
        try {
            if (!OverviewMotion.enabled(requireContext())) {
                dialog?.window?.setWindowAnimations(0)
            }
        } catch (_: Exception) {
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val maxHeightPx = ExtensionPopupGuard.popupMaxHeightPx(
            resources.displayMetrics.heightPixels,
        )
        return ComposeView(requireContext()).apply {
            isSaveEnabled = false
            isSaveFromParentEnabled = false
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                Flowlynx_Theme(
                    workspaceTheme = workspaceTheme,
                    isPrivate = isPrivate,
                    themeMode = themeMode,
                    extraExpressiveRadii = extraExpressiveRadii,
                ) {
                    val radii = LocalFlowlynxRadii.current
                    val maxHeightDp = with(LocalDensity.current) {
                        maxHeightPx.toDp().coerceAtLeast(48.dp)
                    }
                    SafeChromeOverlay(preferRight = false, avoidIme = false) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .testTag("extension-popup-sheet"),
                            shape = RoundedCornerShape(topStart = radii.sheet, topEnd = radii.sheet),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            ExpressivePanelEntry(Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        Modifier.fillMaxWidth().heightIn(min = 24.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Surface(
                                            Modifier.size(36.dp, 4.dp),
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                        ) {}
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = popupTitle,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontFamily = OutfitFontFamily,
                                                fontWeight = FontWeight.ExtraBold,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (isPrivate) {
                                            PrivateModeBadge()
                                        }
                                        Surface(
                                            onClick = { dismissAllowingStateLoss() },
                                            modifier = Modifier
                                                .size(36.dp)
                                                .testTag("extension-popup-header-close")
                                                .semantics { contentDescription = closeLabel },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(FlowlynxIcons.Close, null, Modifier.size(18.dp))
                                            }
                                        }
                                    }

                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(maxHeightDp)
                                            .semantics { contentDescription = popupTitle },
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        PopupHostAndroidView()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun PopupHostAndroidView() {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    isSaveEnabled = false
                    contentDescription = popupTitle
                    popupHost = this
                    popupView?.let { attachPopupToHost(this, it) }
                }
            },
            update = { host ->
                popupHost = host
                val current = popupView
                if (current != null && current.parent !== host) {
                    attachPopupToHost(host, current)
                }
            },
        )
    }

    private fun attachPopupToHost(host: FrameLayout, view: View) {
        try {
            (view.parent as? ViewGroup)?.removeView(view)
        } catch (_: Exception) {
        }
        host.removeAllViews()
        host.addView(view, popupLayoutParams())
    }

    override fun onDestroyView() {
        try {
            popupHost?.removeAllViews()
        } catch (_: Exception) {
        }
        popupHost = null
        // The view itself is owned by MainActivity (deactivate/detach/close
        // there); drop only the sheet's reference so no stale view leaks.
        popupView = null
        super.onDestroyView()
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        super.onDismiss(dialog)
        try {
            onDismissed()
        } catch (_: Exception) {
        }
    }

    private fun popupLayoutParams(): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
}
