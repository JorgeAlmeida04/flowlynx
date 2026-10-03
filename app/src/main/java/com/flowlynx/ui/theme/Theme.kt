package com.flowlynx.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.flowlynx.browser.workspaces.WorkspaceTheme

/** Signature Purple fallback schemes when dynamic color is unavailable. */
private val SignatureLightScheme = lightColorScheme(
    primary = SignaturePurpleLight,
    onPrimary = SignaturePurpleLightOn,
    primaryContainer = SignaturePurpleLightContainer,
    onPrimaryContainer = SignaturePurpleLight,
    secondary = SignaturePurpleLight,
    tertiary = SignaturePurpleLight,
)

private val SignatureDarkScheme = darkColorScheme(
    primary = SignaturePurpleDark,
    onPrimary = SignaturePurpleDarkOn,
    primaryContainer = SignaturePurpleDarkContainer,
    onPrimaryContainer = SignaturePurpleDark,
    secondary = SignaturePurpleDark,
    tertiary = SignaturePurpleDark,
)

/** Private graphite-purple secure identity schemes. */
private val PrivateLightScheme = lightColorScheme(
    primary = PrivateLightPrimary,
    onPrimary = Color.White,
    primaryContainer = PrivateLightSurface,
    onPrimaryContainer = PrivateLightPrimary,
    surface = PrivateLightSurface,
    secondary = PrivateLightPrimary,
    tertiary = PrivateLightPrimary,
)

private val PrivateDarkScheme = darkColorScheme(
    primary = PrivateDarkPrimary,
    onPrimary = Color(0xFF381E72),
    primaryContainer = PrivateDarkSurface,
    onPrimaryContainer = PrivateDarkPrimary,
    surface = PrivateDarkSurface,
    secondary = PrivateDarkPrimary,
    tertiary = PrivateDarkPrimary,
)

/**
 * Resolve the color scheme for one workspace: private workspaces always use
 * the distinct graphite-purple secure identity; inherited (`system`) themes
 * use the Android 12+ dynamic palette when available, otherwise the
 * signature Purple fallback; custom `#RRGGBB` tints derive HCT-style
 * light/dark surfaces via [WorkspaceTheme]. API 31 dynamic calls stay
 * guarded so minSdk 30 is intact.
 */
fun colorSchemeForWorkspace(
    theme: String?,
    isPrivate: Boolean,
    darkTheme: Boolean,
    dynamicAvailable: Boolean,
    dynamicLight: androidx.compose.material3.ColorScheme? = null,
    dynamicDark: androidx.compose.material3.ColorScheme? = null,
): androidx.compose.material3.ColorScheme {
    if (isPrivate) return if (darkTheme) PrivateDarkScheme else PrivateLightScheme
    if (WorkspaceTheme.isSystemTheme(theme)) {
        if (dynamicAvailable) {
            if (darkTheme && dynamicDark != null) return dynamicDark
            if (!darkTheme && dynamicLight != null) return dynamicLight
        }
        return if (darkTheme) SignatureDarkScheme else SignatureLightScheme
    }
    val surfaces = WorkspaceTheme.deriveSurfaces(theme, darkTheme)
    val primary = Color(surfaces.primary)
    val onPrimary = Color(surfaces.onPrimary)
    val container = Color(surfaces.container)
    val onContainer = Color(surfaces.onContainer)
    return if (darkTheme) {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = onContainer,
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = onContainer,
        )
    }
}

/** Opaque ARGB container tint for pills/toolbar/sheets (light/dark recalculated). */
fun containerTintForTheme(theme: String?, isPrivate: Boolean, darkTheme: Boolean): Int {
    if (isPrivate) {
        return if (darkTheme) 0xFF14111D.toInt() else 0xFFF4EFFC.toInt()
    }
    if (!WorkspaceTheme.isSystemTheme(theme) && !WorkspaceTheme.isValidHex(theme)) {
        return WorkspaceTheme.deriveSurfaces(WorkspaceTheme.THEME_SYSTEM, darkTheme).container
    }
    return WorkspaceTheme.deriveSurfaces(theme, darkTheme).container
}

@Composable
fun Flowlynx_Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    workspaceTheme: String = WorkspaceTheme.THEME_SYSTEM,
    isPrivate: Boolean = false,
    content: @Composable () -> Unit
) {
    val dynamicAvailable = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = when {
        isPrivate -> if (darkTheme) PrivateDarkScheme else PrivateLightScheme
        WorkspaceTheme.isSystemTheme(workspaceTheme) && dynamicAvailable -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        WorkspaceTheme.isSystemTheme(workspaceTheme) && darkTheme -> SignatureDarkScheme
        WorkspaceTheme.isSystemTheme(workspaceTheme) -> SignatureLightScheme
        else -> {
            val surfaces = WorkspaceTheme.deriveSurfaces(workspaceTheme, darkTheme)
            val primary = Color(surfaces.primary)
            val onPrimary = Color(surfaces.onPrimary)
            val container = Color(surfaces.container)
            val onContainer = Color(surfaces.onContainer)
            if (darkTheme) {
                darkColorScheme(
                    primary = primary,
                    onPrimary = onPrimary,
                    primaryContainer = container,
                    onPrimaryContainer = onContainer,
                )
            } else {
                lightColorScheme(
                    primary = primary,
                    onPrimary = onPrimary,
                    primaryContainer = container,
                    onPrimaryContainer = onContainer,
                )
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
