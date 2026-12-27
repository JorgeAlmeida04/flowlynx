package com.flowlynx.browser.onboarding

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowlynx.R
import com.flowlynx.browser.panels.ExpressiveCardDivider
import com.flowlynx.browser.panels.ExpressiveSwitchRow
import com.flowlynx.browser.panels.ExpressiveTonalCard
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.rememberOverviewMotionEnabled
import com.flowlynx.browser.toolbar.ZenSidebarPolicy
import com.flowlynx.browser.workspaces.WorkspaceTheme
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.Flowlynx_Theme
import com.flowlynx.ui.theme.resolveDarkTheme

/**
 * v1.1.0 Fast Setup full-screen onboarding flow (10–15 seconds).
 *
 * Wraps itself in [Flowlynx_Theme] bound to the user's live workspace-color pick
 * so tapping a dual-ring palette swatch immediately re-tints the entire flow.
 * Slab phones automatically skip the Tab Manager step (`WELCOME -> QUICK_SETUP`);
 * tablets and foldables include `TAB_MANAGER`. Tapping Skip applies all defaults
 * (including uBlock Origin ON + Private Tabs allowed).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FastSetupOverlay(
    themeMode: String,
    extraExpressiveRadii: Boolean,
    initialWorkspaceTheme: String,
    wideTabSettingState: ZenSidebarPolicy.WideTabSettingState,
    isSettingUp: Boolean,
    onSkip: () -> Unit,
    onFinish: (FastSetupPolicy.SetupSelections) -> Unit,
    modifier: Modifier = Modifier,
) {
    val steps = remember(wideTabSettingState) {
        FastSetupPolicy.stepsForDevice(wideTabSettingState)
    }
    var currentStep by remember { mutableStateOf(FastSetupPolicy.Step.WELCOME) }
    var selections by remember(initialWorkspaceTheme) {
        mutableStateOf(
            FastSetupPolicy.defaultSelections().copy(
                workspaceTheme = WorkspaceTheme.sanitizeTheme(initialWorkspaceTheme),
            ),
        )
    }

    val motionEnabled = rememberOverviewMotionEnabled()
    val darkTheme = resolveDarkTheme(themeMode, isSystemInDarkTheme())
    val previousStep = FastSetupPolicy.previousStep(steps, currentStep)
    val nextStep = FastSetupPolicy.nextStep(steps, currentStep)
    val isLast = FastSetupPolicy.isLastStep(steps, currentStep)

    BackHandler(enabled = !isSettingUp) {
        if (previousStep != null) {
            currentStep = previousStep
        }
    }

    Flowlynx_Theme(
        themeMode = themeMode,
        workspaceTheme = selections.workspaceTheme,
        extraExpressiveRadii = extraExpressiveRadii,
    ) {
        Surface(
            modifier = modifier
                .fillMaxSize()
                .testTag("fast-setup-overlay"),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 540.dp)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Top bar: step progress pills + persistent Skip button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val activeIndex = steps.indexOf(currentStep).coerceAtLeast(0)
                            steps.forEachIndexed { index, _ ->
                                val active = index == activeIndex
                                val completed = index < activeIndex
                                Box(
                                    modifier = Modifier
                                        .height(7.dp)
                                        .width(if (active) 26.dp else 10.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                active -> MaterialTheme.colorScheme.primary
                                                completed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                                else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                            },
                                        ),
                                )
                            }
                        }

                        TextButton(
                            onClick = onSkip,
                            enabled = !isSettingUp,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("fast-setup-skip"),
                        ) {
                            Text(
                                text = stringResource(R.string.fast_setup_skip),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }

                    // Main step content (scrollable so small viewports / large font scales never clip)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        AnimatedContent(
                            targetState = currentStep,
                            transitionSpec = {
                                if (!motionEnabled) {
                                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                } else {
                                    val forward = steps.indexOf(targetState) >= steps.indexOf(initialState)
                                    val enter = slideInHorizontally(
                                        animationSpec = tween(240, easing = OverviewMotion.EMPHASIZED_DECELERATE),
                                        initialOffsetX = { if (forward) it / 4 else -it / 4 },
                                    ) + fadeIn(tween(220, easing = OverviewMotion.EMPHASIZED_DECELERATE))
                                    val exit = slideOutHorizontally(
                                        animationSpec = tween(160, easing = OverviewMotion.EMPHASIZED_ACCELERATE),
                                        targetOffsetX = { if (forward) -it / 6 else it / 6 },
                                    ) + fadeOut(tween(150, easing = OverviewMotion.EMPHASIZED_ACCELERATE))
                                    enter togetherWith exit
                                }
                            },
                            label = "fast-setup-step",
                        ) { step ->
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                when (step) {
                                    FastSetupPolicy.Step.WELCOME -> WelcomeStepContent(
                                        selectedTheme = selections.workspaceTheme,
                                        darkTheme = darkTheme,
                                        enabled = !isSettingUp,
                                        onSelectTheme = { nextTheme ->
                                            selections = selections.copy(workspaceTheme = nextTheme)
                                        },
                                    )

                                    FastSetupPolicy.Step.QUICK_SETUP -> QuickSetupStepContent(
                                        selectedSearchUrl = selections.searchEngineUrl,
                                        ublockEnabled = selections.enableUblock,
                                        enabled = !isSettingUp,
                                        onSelectSearch = { nextSearch ->
                                            selections = selections.copy(searchEngineUrl = nextSearch)
                                        },
                                        onUblockChange = { nextUblock ->
                                            selections = selections.copy(enableUblock = nextUblock)
                                        },
                                    )

                                    FastSetupPolicy.Step.TAB_MANAGER -> TabManagerStepContent(
                                        selectedMode = selections.wideTabLayoutMode,
                                        wideTabSettingState = wideTabSettingState,
                                        enabled = !isSettingUp,
                                        onSelectMode = { nextMode ->
                                            selections = selections.copy(wideTabLayoutMode = nextMode)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Bottom navigation row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (previousStep != null) {
                            FilledTonalButton(
                                onClick = { currentStep = previousStep },
                                enabled = !isSettingUp,
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("fast-setup-back"),
                            ) {
                                Text(stringResource(R.string.fast_setup_back))
                            }
                        }
                        Button(
                            onClick = {
                                if (isLast) {
                                    onFinish(selections)
                                } else if (nextStep != null) {
                                    currentStep = nextStep
                                }
                            },
                            enabled = !isSettingUp,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .testTag("fast-setup-primary-button"),
                        ) {
                            if (isSettingUp) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.2.dp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(stringResource(R.string.fast_setup_setting_up))
                            } else {
                                Text(
                                    text = stringResource(
                                        if (isLast) R.string.fast_setup_start_browsing else R.string.fast_setup_next,
                                    ),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomeStepContent(
    selectedTheme: String,
    darkTheme: Boolean,
    enabled: Boolean,
    onSelectTheme: (String) -> Unit,
) {
    val context = LocalContext.current
    val systemDynamicScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.fast_setup_welcome_title),
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.fast_setup_welcome_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // Ultra-brief 2-feature overview: Floating Bubble + Workspaces
    ExpressiveTonalCard(
        cornerRadius = 26.dp,
        verticalSpacing = 8.dp,
    ) {
        SetupFeatureHintRow(
            icon = FlowlynxIcons.BubbleChart,
            title = stringResource(R.string.fast_setup_bubble_title),
            summary = stringResource(R.string.fast_setup_bubble_summary),
        )
        ExpressiveCardDivider()
        SetupFeatureHintRow(
            icon = FlowlynxIcons.FolderOpen,
            title = stringResource(R.string.fast_setup_workspaces_title),
            summary = stringResource(R.string.fast_setup_workspaces_summary),
        )
    }

    // Live Workspace Color dual-ring swatches
    ExpressiveTonalCard(
        modifier = Modifier.testTag("fast-setup-color-card"),
        cornerRadius = 26.dp,
        verticalSpacing = 12.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.fast_setup_workspace_color_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = WorkspaceTheme.presetLabel(selectedTheme) ?: stringResource(R.string.fast_setup_workspace_color_default),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WorkspaceTheme.PRESETS.forEachIndexed { index, preset ->
                val picked = WorkspaceTheme.sanitizeTheme(selectedTheme) == preset
                val tokens = WorkspaceTheme.deriveTonalTokens(preset, isPrivate = false, isDark = darkTheme)
                val outerColor = if (index == 0 && systemDynamicScheme != null) {
                    systemDynamicScheme.primary
                } else {
                    Color(tokens.primary)
                }
                val innerColor = if (index == 0 && systemDynamicScheme != null) {
                    systemDynamicScheme.primaryContainer
                } else {
                    Color(tokens.primaryContainer)
                }
                val checkColor = if (index == 0 && systemDynamicScheme != null) {
                    systemDynamicScheme.onPrimaryContainer
                } else {
                    Color(tokens.onPrimaryContainer)
                }
                val swatchLabel = WorkspaceTheme.presetLabel(preset)
                    ?: WorkspaceTheme.PRESET_LABELS.getOrElse(index) { preset }

                Surface(
                    onClick = { if (enabled) onSelectTheme(preset) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("fast-setup-color-$preset")
                        .semantics {
                            contentDescription = swatchLabel
                            selected = picked
                        },
                    shape = CircleShape,
                    color = outerColor,
                    border = if (picked) BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface) else null,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .background(innerColor, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (picked) {
                                Icon(
                                    imageVector = FlowlynxIcons.Check,
                                    contentDescription = null,
                                    tint = checkColor,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickSetupStepContent(
    selectedSearchUrl: String,
    ublockEnabled: Boolean,
    enabled: Boolean,
    onSelectSearch: (String) -> Unit,
    onUblockChange: (Boolean) -> Unit,
) {
    val searchOptions = listOf(
        Triple(AppPreferences.SEARCH_DUCKDUCKGO, "DuckDuckGo", stringResource(R.string.fast_setup_search_ddg_note)),
        Triple(AppPreferences.SEARCH_STARTPAGE, "Startpage", stringResource(R.string.fast_setup_search_startpage_note)),
        Triple(AppPreferences.SEARCH_GOOGLE, "Google", stringResource(R.string.fast_setup_search_google_note)),
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.fast_setup_essentials_title),
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.fast_setup_essentials_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // Search engine card
    ExpressiveTonalCard(
        modifier = Modifier.testTag("fast-setup-search-card"),
        cornerRadius = 26.dp,
        verticalSpacing = 10.dp,
    ) {
        Text(
            text = stringResource(R.string.fast_setup_search_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            searchOptions.forEach { (url, label, note) ->
                val isSelected = selectedSearchUrl == url
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("fast-setup-search-${label.lowercase()}")
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelectSearch(url) },
                        ),
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(selected = isSelected, onClick = null)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                            )
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // uBlock Origin card with Extensions puzzle-icon cue
    ExpressiveTonalCard(
        modifier = Modifier.testTag("fast-setup-ublock-card"),
        cornerRadius = 26.dp,
        verticalSpacing = 10.dp,
    ) {
        ExpressiveSwitchRow(
            title = stringResource(R.string.fast_setup_ublock_title),
            summary = stringResource(R.string.fast_setup_ublock_summary),
            checked = ublockEnabled,
            enabled = enabled,
            onCheckedChange = onUblockChange,
            badge = if (ublockEnabled) "ON" else "OFF",
            modifier = Modifier.testTag("fast-setup-ublock-switch"),
        )
        ExpressiveCardDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.size(32.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = FlowlynxIcons.Extension,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.fast_setup_ublock_extensions_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TabManagerStepContent(
    selectedMode: String,
    wideTabSettingState: ZenSidebarPolicy.WideTabSettingState,
    enabled: Boolean,
    onSelectMode: (String) -> Unit,
) {
    val options = listOf(
        Triple(
            AppPreferences.WIDE_TAB_LAYOUT_CARD_VIEW,
            stringResource(R.string.setting_wide_tab_layout_card_view),
            stringResource(R.string.fast_setup_tab_card_view_summary),
        ),
        Triple(
            AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
            stringResource(R.string.setting_wide_tab_layout_zen_sidebar),
            stringResource(R.string.fast_setup_tab_zen_sidebar_summary),
        ),
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.fast_setup_tab_manager_title),
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(
                if (wideTabSettingState == ZenSidebarPolicy.WideTabSettingState.CLOSED_FOLDABLE_HINT) {
                    R.string.setting_wide_tab_layout_summary_foldable_closed
                } else {
                    R.string.fast_setup_tab_manager_subtitle
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    ExpressiveTonalCard(
        modifier = Modifier.testTag("fast-setup-tab-manager-card"),
        cornerRadius = 26.dp,
        verticalSpacing = 10.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            options.forEach { (mode, title, summary) ->
                val isSelected = AppPreferences.resolveWideTabLayoutMode(selectedMode) == mode
                val tag = if (mode == AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR) {
                    "fast-setup-tab-zen-sidebar"
                } else {
                    "fast-setup-tab-card-view"
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .testTag(tag)
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelectMode(mode) },
                        ),
                    shape = RoundedCornerShape(20.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = isSelected, onClick = null)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        Icon(
                            imageVector = FlowlynxIcons.DesktopWindows,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupFeatureHintRow(
    icon: ImageVector,
    title: String,
    summary: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            modifier = Modifier.size(42.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
