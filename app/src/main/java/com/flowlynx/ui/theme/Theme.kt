package com.flowlynx.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.workspaces.WorkspaceTheme

/**
 * Resolve effective dark-theme state from persisted [themeMode] (`system`,
 * `light`, `dark`) and [systemDark]. Invalid/absent tokens fall back to
 * [systemDark]. Private Mode always overrides to Obsidian-Violet dark in
 * [colorSchemeForWorkspace] and [WorkspaceTheme.deriveTonalTokens].
 */
fun resolveDarkTheme(themeMode: String?, systemDark: Boolean): Boolean =
    when (AppPreferences.sanitizeThemeMode(themeMode)) {
        AppPreferences.THEME_MODE_DARK -> true
        AppPreferences.THEME_MODE_LIGHT -> false
        else -> systemDark
    }

private fun WorkspaceTheme.TonalSurfaceTokens.toColorScheme(isDark: Boolean): ColorScheme {
    val primaryColor = Color(primary)
    val onPrimaryColor = Color(onPrimary)
    val primaryContainerColor = Color(primaryContainer)
    val onPrimaryContainerColor = Color(onPrimaryContainer)
    val secondaryColor = Color(secondary)
    val onSecondaryColor = Color(onSecondary)
    val secondaryContainerColor = Color(secondaryContainer)
    val onSecondaryContainerColor = Color(onSecondaryContainer)
    val tertiaryColor = Color(tertiary)
    val onTertiaryColor = Color(onTertiary)
    val tertiaryContainerColor = Color(tertiaryContainer)
    val onTertiaryContainerColor = Color(onTertiaryContainer)
    val surfaceColor = Color(surface)
    val surfaceLowestColor = Color(surfaceContainerLowest)
    val surfaceLowColor = Color(surfaceContainerLow)
    val surfaceMidColor = Color(surfaceContainer)
    val surfaceHighColor = Color(surfaceContainerHigh)
    val surfaceHighestColor = Color(surfaceContainerHighest)
    val onSurfaceColor = Color(onSurface)
    val onSurfaceVariantColor = Color(onSurfaceVariant)
    val outlineVariantColor = Color(outlineVariant)
    return if (isDark) {
        darkColorScheme(
            primary = primaryColor,
            onPrimary = onPrimaryColor,
            primaryContainer = primaryContainerColor,
            onPrimaryContainer = onPrimaryContainerColor,
            secondary = secondaryColor,
            onSecondary = onSecondaryColor,
            secondaryContainer = secondaryContainerColor,
            onSecondaryContainer = onSecondaryContainerColor,
            tertiary = tertiaryColor,
            onTertiary = onTertiaryColor,
            tertiaryContainer = tertiaryContainerColor,
            onTertiaryContainer = onTertiaryContainerColor,
            background = surfaceColor,
            onBackground = onSurfaceColor,
            surface = surfaceColor,
            onSurface = onSurfaceColor,
            surfaceVariant = surfaceHighColor,
            onSurfaceVariant = onSurfaceVariantColor,
            surfaceContainerLowest = surfaceLowestColor,
            surfaceContainerLow = surfaceLowColor,
            surfaceContainer = surfaceMidColor,
            surfaceContainerHigh = surfaceHighColor,
            surfaceContainerHighest = surfaceHighestColor,
            outline = onSurfaceVariantColor,
            outlineVariant = outlineVariantColor,
        )
    } else {
        lightColorScheme(
            primary = primaryColor,
            onPrimary = onPrimaryColor,
            primaryContainer = primaryContainerColor,
            onPrimaryContainer = onPrimaryContainerColor,
            secondary = secondaryColor,
            onSecondary = onSecondaryColor,
            secondaryContainer = secondaryContainerColor,
            onSecondaryContainer = onSecondaryContainerColor,
            tertiary = tertiaryColor,
            onTertiary = onTertiaryColor,
            tertiaryContainer = tertiaryContainerColor,
            onTertiaryContainer = onTertiaryContainerColor,
            background = surfaceColor,
            onBackground = onSurfaceColor,
            surface = surfaceColor,
            onSurface = onSurfaceColor,
            surfaceVariant = surfaceHighColor,
            onSurfaceVariant = onSurfaceVariantColor,
            surfaceContainerLowest = surfaceLowestColor,
            surfaceContainerLow = surfaceLowColor,
            surfaceContainer = surfaceMidColor,
            surfaceContainerHigh = surfaceHighColor,
            surfaceContainerHighest = surfaceHighestColor,
            outline = onSurfaceVariantColor,
            outlineVariant = outlineVariantColor,
        )
    }
}

/** Always-dark Private Mode Obsidian-Violet ColorScheme. */
private val PrivateObsidianVioletScheme: ColorScheme =
    WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE.toColorScheme(isDark = true)

/**
 * Resolve the full 17-role opaque Material 3 Expressive [ColorScheme] for one
 * workspace:
 * - Private workspaces always return the always-dark Obsidian-Violet scheme,
 *   overriding both [darkTheme] and [theme].
 * - Inherited (`system`) themes use Android 12+ dynamic color when available,
 *   otherwise V4 Indigo Bloom light/dark.
 * - Curated 6 V4 palettes return their exact 17-role light/dark tokens.
 * - Custom `#RRGGBB` seeds return an opaque 17-role tonal ladder tinted by the seed.
 */
fun colorSchemeForWorkspace(
    theme: String?,
    isPrivate: Boolean,
    darkTheme: Boolean,
    dynamicAvailable: Boolean,
    dynamicLight: ColorScheme? = null,
    dynamicDark: ColorScheme? = null,
): ColorScheme {
    if (isPrivate) return PrivateObsidianVioletScheme
    if (WorkspaceTheme.isSystemTheme(theme) && dynamicAvailable) {
        if (darkTheme && dynamicDark != null) return dynamicDark
        if (!darkTheme && dynamicLight != null) return dynamicLight
    }
    return WorkspaceTheme.deriveTonalTokens(theme = theme, isPrivate = false, isDark = darkTheme)
        .toColorScheme(isDark = darkTheme)
}

/** Opaque ARGB primaryContainer tint for pills/toolbar/sheets (`#452670` in Private Mode). */
fun containerTintForTheme(theme: String?, isPrivate: Boolean, darkTheme: Boolean): Int =
    WorkspaceTheme.deriveTonalTokens(theme = theme, isPrivate = isPrivate, isDark = darkTheme)
        .primaryContainer

/** Opaque ARGB surface color for backdrops and native sheet windows (`#161122` in Private Mode). */
fun surfaceColorForTheme(theme: String?, isPrivate: Boolean, darkTheme: Boolean): Int =
    WorkspaceTheme.deriveTonalTokens(theme = theme, isPrivate = isPrivate, isDark = darkTheme)
        .surface

/**
 * Opaque Obsidian-Violet status badge identifying active Private Mode chrome.
 * Uses explicit Obsidian-Violet tokens so it stays visually distinct even in
 * creation dialogs launched from a standard workspace.
 */
@Composable
fun PrivateModeBadge(
    modifier: Modifier = Modifier,
    label: String = "PRIVATE",
) {
    Surface(
        modifier = modifier
            .testTag("private-mode-badge")
            .semantics(mergeDescendants = true) { contentDescription = "Private mode" },
        shape = CircleShape,
        color = PrivateObsidianPrimaryContainer,
        contentColor = PrivateObsidianOnPrimaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = FlowlynxIcons.ShieldLock,
                contentDescription = null,
                tint = PrivateObsidianOnPrimaryContainer,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                ),
                color = PrivateObsidianOnPrimaryContainer,
                maxLines = 1,
            )
        }
    }
}

/**
 * Effective resolved dark-UI state of the enclosing [Flowlynx_Theme] (`true` in Dark mode
 * or Private mode; `null` outside [Flowlynx_Theme]).
 */
val LocalFlowlynxDarkTheme = compositionLocalOf<Boolean?> { null }

@Composable
fun Flowlynx_Theme(
    themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
    darkTheme: Boolean = resolveDarkTheme(themeMode, isSystemInDarkTheme()),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    workspaceTheme: String = WorkspaceTheme.THEME_SYSTEM,
    isPrivate: Boolean = false,
    extraExpressiveRadii: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dynamicAvailable = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamicScheme = if (
        !isPrivate &&
        WorkspaceTheme.isSystemTheme(workspaceTheme) &&
        dynamicColor &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
    val colorScheme = colorSchemeForWorkspace(
        theme = workspaceTheme,
        isPrivate = isPrivate,
        darkTheme = darkTheme,
        dynamicAvailable = dynamicAvailable,
        dynamicLight = if (!darkTheme) dynamicScheme else null,
        dynamicDark = if (darkTheme) dynamicScheme else null,
    )
    val radii = FlowlynxRadii.forExtraExpressive(extraExpressiveRadii)
    val effectiveDarkTheme = isPrivate || darkTheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = flowlynxShapes(radii),
        content = {
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onSurface,
                LocalFlowlynxRadii provides radii,
                LocalFlowlynxDarkTheme provides effectiveDarkTheme,
            ) { content() }
        },
    )
}
