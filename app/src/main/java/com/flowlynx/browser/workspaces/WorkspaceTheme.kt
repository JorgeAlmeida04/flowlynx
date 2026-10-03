package com.flowlynx.browser.workspaces

import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Single testable contrast authority for per-workspace themes (story 2.4).
 *
 * Pure JVM: no Android/Gecko types so hex parsing, WCAG measurement, and the
 * Auto-Fix tone adjustment stay unit-testable. Android surfaces
 * ([androidx.core.graphics.ColorUtils.calculateContrast]) use the same WCAG
 * relative-luminance formula implemented here in [calculateContrast].
 *
 * - `system` (case-insensitive, empty, or null) means inherited dynamic
 *   palette with the signature-Purple fallback.
 * - Custom tints are stored as uppercase `#RRGGBB` in `WorkspaceEntity.theme`.
 * - Save is blocked while body text < 4.5:1 or large-text/icons < 3:1.
 */
object WorkspaceTheme {

    const val THEME_SYSTEM: String = "system"

    /** Signature-Purple fallback (light). */
    const val SIGNATURE_LIGHT_PRIMARY_HEX: String = "#7B2CBF"
    const val SIGNATURE_LIGHT_CONTAINER_HEX: String = "#EAD9FB"
    const val SIGNATURE_LIGHT_ON_HEX: String = "#FFFFFF"

    /** Signature-Purple fallback (dark). */
    const val SIGNATURE_DARK_PRIMARY_HEX: String = "#D0BCFF"
    const val SIGNATURE_DARK_CONTAINER_HEX: String = "#4F378B"
    const val SIGNATURE_DARK_ON_HEX: String = "#381E72"

    /** Private graphite-purple secure identity. */
    const val PRIVATE_LIGHT_SURFACE_HEX: String = "#F4EFFC"
    const val PRIVATE_LIGHT_PRIMARY_HEX: String = "#65558F"
    const val PRIVATE_DARK_SURFACE_HEX: String = "#14111D"
    const val PRIVATE_DARK_PRIMARY_HEX: String = "#CFBCFF"

    /** Preset row: inherited plus DESIGN tints (dev, purple, coral, amber). */
    val PRESETS: List<String> = listOf(
        THEME_SYSTEM,
        "#2E7D32",
        "#7B2CBF",
        "#E5484D",
        "#F5A524",
    )

    const val MIN_BODY_CONTRAST: Double = 4.5
    const val MIN_LARGE_CONTRAST: Double = 3.0

    private val HEX_PATTERN: Regex = Regex("^#[0-9A-Fa-f]{6}$")

    fun isSystemTheme(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.isEmpty() || trimmed.equals(THEME_SYSTEM, ignoreCase = true)
    }

    /** Uppercase `#RRGGBB`, or null when the input is not a valid hex tint. */
    fun normalizeHex(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (!HEX_PATTERN.matches(trimmed)) return null
        return "#" + trimmed.substring(1).uppercase()
    }

    fun isValidHex(raw: String?): Boolean = normalizeHex(raw) != null

    /** `system` for inherited/blank, uppercase hex for valid tints, `system` fallback otherwise. */
    fun sanitizeTheme(raw: String?): String {
        if (isSystemTheme(raw)) return THEME_SYSTEM
        return normalizeHex(raw) ?: THEME_SYSTEM
    }

    /** Opaque ARGB int for a `#RRGGBB` hex, or null when invalid. */
    fun parseHexToArgb(hex: String?): Int? {
        val normalized = normalizeHex(hex) ?: return null
        return try {
            val rgb = normalized.substring(1).toInt(16)
            (0xFF shl 24) or rgb
        } catch (_: Exception) {
            null
        }
    }

    fun argbToHex(argb: Int): String =
        "#" + ((argb and 0x00FFFFFF).toString(16).uppercase().padStart(6, '0'))

    private fun channel(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    fun relativeLuminance(argb: Int): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    /** WCAG contrast ratio, same formula as `ColorUtils.calculateContrast`. */
    fun calculateContrast(foreground: Int, background: Int): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun lerp(a: Int, b: Int, t: Double): Int =
        (a + ((b - a) * t)).toInt().coerceIn(0, 255)

    /** Linear blend of two opaque ARGB colors: `t=0` keeps [a], `t=1` keeps [b]. */
    fun mix(a: Int, b: Int, t: Double): Int {
        val ar = (a shr 16) and 0xFF
        val ag = (a shr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b shr 16) and 0xFF
        val bg = (b shr 8) and 0xFF
        val bb = b and 0xFF
        return (0xFF shl 24) or
            (lerp(ar, br, t) shl 16) or
            (lerp(ag, bg, t) shl 8) or
            lerp(ab, bb, t)
    }

    /** Best body-text color (black or white) for [background]. */
    fun bestOnColor(background: Int): Int {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        return if (calculateContrast(black, background) >= calculateContrast(white, background)) {
            black
        } else {
            white
        }
    }

    data class DerivedSurfaces(
        val primary: Int,
        val onPrimary: Int,
        val container: Int,
        val onContainer: Int,
        val bodyRatio: Double,
        val largeRatio: Double,
        val passes: Boolean,
        val isDark: Boolean,
    )

    /**
     * HCT-style derivation (approximated with tonal blends so it stays pure
     * JVM). `system` resolves to the signature-Purple fallback pair.
     * Custom seeds: the light primary deepens toward black and the dark
     * primary lifts toward white (Material-style T40/T80 tones) so the
     * primary keeps large-text/icons contrast on its container; on-colors
     * are tonal (dark seed on light containers, light tint on dark ones).
     * Ratios: body = on-container on container (>= 4.5:1), large =
     * primary on container (>= 3:1).
     */
    fun deriveSurfaces(theme: String?, isDark: Boolean): DerivedSurfaces {
        if (isSystemTheme(theme)) {
            val primary = parseHexToArgb(
                if (isDark) SIGNATURE_DARK_PRIMARY_HEX else SIGNATURE_LIGHT_PRIMARY_HEX,
            )!!
            val container = parseHexToArgb(
                if (isDark) SIGNATURE_DARK_CONTAINER_HEX else SIGNATURE_LIGHT_CONTAINER_HEX,
            )!!
            val onPrimary = parseHexToArgb(
                if (isDark) SIGNATURE_DARK_ON_HEX else SIGNATURE_LIGHT_ON_HEX,
            )!!
            val onContainer = bestOnColor(container)
            val body = calculateContrast(onContainer, container)
            val large = calculateContrast(primary, container)
            return DerivedSurfaces(
                primary = primary,
                onPrimary = onPrimary,
                container = container,
                onContainer = onContainer,
                bodyRatio = body,
                largeRatio = large,
                passes = body >= MIN_BODY_CONTRAST && large >= MIN_LARGE_CONTRAST,
                isDark = isDark,
            )
        }
        val seed = parseHexToArgb(theme) ?: parseHexToArgb(SIGNATURE_LIGHT_PRIMARY_HEX)!!
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val primary: Int
        val container: Int
        val onContainer: Int
        if (isDark) {
            primary = mix(seed, white, 0.5)
            container = mix(seed, 0xFF14111D.toInt(), 0.6)
            onContainer = mix(seed, white, 0.85)
        } else {
            primary = mix(seed, black, 0.35)
            container = mix(seed, white, 0.88)
            onContainer = mix(seed, black, 0.8)
        }
        val onPrimary = bestOnColor(primary)
        val body = calculateContrast(onContainer, container)
        val large = calculateContrast(primary, container)
        return DerivedSurfaces(
            primary = primary,
            onPrimary = onPrimary,
            container = container,
            onContainer = onContainer,
            bodyRatio = body,
            largeRatio = large,
            passes = body >= MIN_BODY_CONTRAST && large >= MIN_LARGE_CONTRAST,
            isDark = isDark,
        )
    }

    fun passesGate(theme: String?, isDark: Boolean): Boolean =
        deriveSurfaces(theme, isDark).passes

    /**
     * Auto-Fix to an accessible tone: shifts the seed toward black (light
     * mode) or white (dark mode) until both the light and dark derived pairs
     * pass, then returns the first passing `#RRGGBB`. Falls back to black or
     * white, which always pass with the optimal on-color.
     */
    fun autoFixToAccessibleTone(seedHex: String?): String {
        val seed = parseHexToArgb(seedHex) ?: parseHexToArgb(SIGNATURE_LIGHT_PRIMARY_HEX)!!
        for (step in 0..20) {
            val t = step / 20.0
            val lightCandidate = mix(seed, 0xFF000000.toInt(), t * 0.6)
            if (deriveSurfaces(argbToHex(lightCandidate), false).passes &&
                deriveSurfaces(argbToHex(lightCandidate), true).passes
            ) {
                return argbToHex(lightCandidate)
            }
            val darkCandidate = mix(seed, 0xFFFFFFFF.toInt(), t * 0.6)
            if (deriveSurfaces(argbToHex(darkCandidate), false).passes &&
                deriveSurfaces(argbToHex(darkCandidate), true).passes
            ) {
                return argbToHex(darkCandidate)
            }
        }
        val blackHex = "#000000"
        if (deriveSurfaces(blackHex, false).passes && deriveSurfaces(blackHex, true).passes) {
            return blackHex
        }
        val whiteHex = "#FFFFFF"
        if (deriveSurfaces(whiteHex, false).passes && deriveSurfaces(whiteHex, true).passes) {
            return whiteHex
        }
        return blackHex
    }

    /** Accessible status line: measured ratios plus Pass/Fail (both modes). */
    fun statusLabel(theme: String?, isDark: Boolean): String {
        val surfaces = deriveSurfaces(theme, isDark)
        val verdict = if (surfaces.passes) "Pass" else "Fail"
        return java.lang.String.format(
            Locale.US,
            "Contrast %.1f:1 body, %.1f:1 large — %s",
            surfaces.bodyRatio,
            surfaces.largeRatio,
            verdict,
        )
    }
}
