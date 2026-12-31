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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.clickable
import com.flowlynx.browser.input.rememberFlowlynxHaptics
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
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

    private fun syncPopupDialogWindow(win: android.view.Window?, resolvedDark: Boolean) {
        val window = win ?: return
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val lightBars = !isPrivate && !resolvedDark
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.42f)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val resolvedDark = resolveDarkTheme(themeMode, systemDark)
        val dialog = object : BottomSheetDialog(requireContext(), getTheme()) {
            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                syncPopupDialogWindow(window, resolvedDark)
                findViewById<View>(com.google.android.material.R.id.container)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<View>(com.google.android.material.R.id.coordinator)?.apply {
                    fitsSystemWindows = false
                    setPadding(0, 0, 0, 0)
                }
                findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.apply {
                    background = null
                    elevation = 0f
                    outlineProvider = null
                    setPadding(0, 0, 0, 0)
                    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this, null)
                }
            }
        }
        if (isPrivate) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        syncPopupDialogWindow(dialog.window, resolvedDark)
        return dialog
    }

    override fun onStart() {
        super.onStart()
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val resolvedDark = resolveDarkTheme(themeMode, systemDark)
        syncPopupDialogWindow(dialog?.window, resolvedDark)
        dialog?.window?.decorView?.post {
            if (isAdded) syncPopupDialogWindow(dialog?.window, resolvedDark)
        }
        dialog?.findViewById<View>(com.google.android.material.R.id.container)?.fitsSystemWindows = false
        dialog?.findViewById<View>(com.google.android.material.R.id.coordinator)?.fitsSystemWindows = false
        dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.apply {
            background = null
            elevation = 0f
            outlineProvider = null
            setPadding(0, 0, 0, 0)
        }
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            isDraggable = true
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
        try {
            if (!OverviewMotion.enabled(requireContext())) {
                dialog?.window?.setWindowAnimations(0)
            } else {
                dialog?.window?.setWindowAnimations(com.flowlynx.R.style.Animation_Flowlynx_Drawer)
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
                    val haptics = rememberFlowlynxHaptics()
                    val maxHeightDp = with(LocalDensity.current) {
                        maxHeightPx.toDp().coerceAtLeast(48.dp)
                    }
                    // Wrap content height directly so design_bottom_sheet matches the drawer's exact
                    // bounds with zero ghost outline or dead touch area above the sheet.
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                            .testTag("extension-popup-sheet"),
                        shape = RoundedCornerShape(topStart = radii.sheet, topEnd = radii.sheet),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .nestedScroll(rememberNestedScrollInteropConnection())
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 24.dp)
                                    .clickable(
                                        role = Role.Button,
                                        onClick = { dismissAllowingStateLoss() },
                                    )
                                    .semantics { contentDescription = closeLabel },
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    Modifier.size(38.dp, 4.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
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
                                    onClick = {
                                        haptics.tap()
                                        dismissAllowingStateLoss()
                                    },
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
