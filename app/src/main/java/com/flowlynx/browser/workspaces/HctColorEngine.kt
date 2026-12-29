package com.flowlynx.browser.workspaces

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-JVM perceptual HCT-style (Hue, Chroma, Tone) Material 3 tri-color engine.
 *
 * Separates perceptual Hue (`0..360°`, Oklab angle), Chroma (`0..100`, perceptual
 * colorfulness), and Tone (`0..100`, CIE `L*` lightness locked to exact WCAG
 * relative luminance `Y`) so every derived Light and Dark Material 3 token
 * automatically hits contrast-safe tonal targets without muddy grays or
 * unreadable text.
 */
object HctColorEngine {

    private const val CHROMA_SCALE = 320.0

    data class HctColor(
        val hue: Double,
        val chroma: Double,
        val tone: Double,
    )

    data class TriColorSeeds(
        val primaryArgb: Int,
        val secondaryArgb: Int,
        val tertiaryArgb: Int,
    )

    /** Normalize hue into `[0.0, 360.0)`. */
    fun sanitizeHue(hue: Double): Double {
        if (!hue.isFinite()) return 255.0
        val mod = hue % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    /** Clamp perceptual chroma into `[0.0, 100.0]`. */
    fun sanitizeChroma(chroma: Double): Double =
        if (chroma.isFinite()) chroma.coerceIn(0.0, 100.0) else 48.0

    /** Clamp perceptual tone (`L*`) into `[0.0, 100.0]`. */
    fun sanitizeTone(tone: Double): Double =
        if (tone.isFinite()) tone.coerceIn(0.0, 100.0) else 50.0

    /** CIE `L*` tone (`0..100`) to WCAG relative luminance `Y` (`0..1`). */
    fun toneToLuminance(tone: Double): Double {
        val t = sanitizeTone(tone)
        return if (t <= 8.0) {
            t / 903.2962962962963
        } else {
            ((t + 16.0) / 116.0).pow(3.0)
        }
    }

    /** WCAG relative luminance `Y` (`0..1`) to CIE `L*` tone (`0..100`). */
    fun luminanceToTone(y: Double): Double {
        val clamped = y.coerceIn(0.0, 1.0)
        return if (clamped <= 216.0 / 24389.0) {
            clamped * 903.2962962962963
        } else {
            116.0 * cbrt(clamped) - 16.0
        }
    }

    private fun srgbToLinear(channel: Int): Double {
        val s = channel.coerceIn(0, 255) / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    private fun linearToSrgbByte(linear: Double): Int {
        val c = linear.coerceIn(0.0, 1.0)
        val s = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1.0 / 2.4) - 0.055
        return (s * 255.0).roundToInt().coerceIn(0, 255)
    }

    private fun oklabToLinearRgb(l: Double, a: Double, b: Double): Triple<Double, Double, Double> {
        val lCube = (l + 0.3963377774 * a + 0.2158037573 * b).let { it * it * it }
        val mCube = (l - 0.1055613458 * a - 0.0638541728 * b).let { it * it * it }
        val sCube = (l - 0.0894841775 * a - 1.2914855480 * b).let { it * it * it }

        val r = +4.0767416621 * lCube - 3.3077115913 * mCube + 0.2309699292 * sCube
        val g = -1.2684380046 * lCube + 2.6097574011 * mCube - 0.3413193965 * sCube
        val bl = -0.0041960863 * lCube - 0.7034186147 * mCube + 1.7076147010 * sCube
        return Triple(r, g, bl)
    }

    private fun isInSrgbGamut(r: Double, g: Double, b: Double): Boolean =
        r >= -1e-6 && r <= 1.0 + 1e-6 &&
            g >= -1e-6 && g <= 1.0 + 1e-6 &&
            b >= -1e-6 && b <= 1.0 + 1e-6

    private fun linearRgbLuminance(r: Double, g: Double, b: Double): Double =
        0.2126 * r + 0.7152 * g + 0.0722 * b

    /** Convert an opaque ARGB color into perceptual `(hue, chroma, tone)`. */
    fun fromArgb(argb: Int): HctColor {
        val r = srgbToLinear((argb shr 16) and 0xFF)
        val g = srgbToLinear((argb shr 8) and 0xFF)
        val b = srgbToLinear(argb and 0xFF)

        val y = linearRgbLuminance(r, g, b)
        val tone = luminanceToTone(y)

        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)

        val oa = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val ob = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s

        val rawC = hypot(oa, ob)
        val hue = if (rawC < 1e-5) 0.0 else sanitizeHue(atan2(ob, oa) * 180.0 / PI)
        val chroma = (rawC * CHROMA_SCALE).coerceIn(0.0, 100.0)
        return HctColor(hue = hue, chroma = chroma, tone = tone)
    }

    /**
     * Find an in-gamut linear RGB triple for `(hueRad, oklabChroma)` whose exact
     * WCAG relative luminance matches [targetY], or null if out of sRGB gamut.
     */
    private fun solveAtLuminance(
        cosH: Double,
        sinH: Double,
        oklabC: Double,
        targetY: Double,
    ): Triple<Double, Double, Double>? {
        val a = oklabC * cosH
        val b = oklabC * sinH
        var lo = 0.0
        var hi = 1.0
        var best: Triple<Double, Double, Double>? = null
        for (i in 0 until 20) {
            val mid = (lo + hi) * 0.5
            val rgb = oklabToLinearRgb(mid, a, b)
            val y = linearRgbLuminance(rgb.first, rgb.second, rgb.third)
            if (y < targetY) {
                lo = mid
            } else {
                hi = mid
            }
            best = rgb
        }
        val solved = best ?: return null
        return if (isInSrgbGamut(solved.first, solved.second, solved.third)) solved else null
    }

    /**
     * Convert perceptual `(hue, chroma, tone)` into an opaque in-gamut sRGB ARGB
     * color, clamping chroma cleanly inside sRGB while holding perceptual [tone]
     * (`L*` luminance) constant.
     */
    fun toArgb(hue: Double, chroma: Double, tone: Double): Int {
        val t = sanitizeTone(tone)
        if (t <= 0.05) return 0xFF000000.toInt()
        if (t >= 99.95) return 0xFFFFFFFF.toInt()

        val targetY = toneToLuminance(t)
        val c = sanitizeChroma(chroma)
        if (c <= 0.1) {
            val g = linearToSrgbByte(targetY)
            return (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }

        val rad = sanitizeHue(hue) * PI / 180.0
        val cosH = cos(rad)
        val sinH = sin(rad)
        val desiredOklabC = c / CHROMA_SCALE

        // Fast path: requested chroma already fits inside sRGB at this exact tone.
        solveAtLuminance(cosH, sinH, desiredOklabC, targetY)?.let { (r, g, b) ->
            return (0xFF shl 24) or
                (linearToSrgbByte(r) shl 16) or
                (linearToSrgbByte(g) shl 8) or
                linearToSrgbByte(b)
        }

        // Binary search maximum in-gamut chroma at this exact hue and tone.
        var lo = 0.0
        var hi = desiredOklabC
        var best = Triple(targetY, targetY, targetY)
        for (i in 0 until 16) {
            val mid = (lo + hi) * 0.5
            val solved = solveAtLuminance(cosH, sinH, mid, targetY)
            if (solved != null) {
                best = solved
                lo = mid
            } else {
                hi = mid
            }
        }
        return (0xFF shl 24) or
            (linearToSrgbByte(best.first) shl 16) or
            (linearToSrgbByte(best.second) shl 8) or
            linearToSrgbByte(best.third)
    }

    /**
     * Compute the maximum in-gamut sRGB perceptual chroma (`0..100`) reachable
     * at the given `(hue, tone)`. Used by UI vibrancy sliders so 0..100% maps
     * linearly across real visible colors with zero clipped dead zone.
     */
    fun maxChroma(hue: Double, tone: Double): Double {
        val t = sanitizeTone(tone)
        if (t <= 0.05 || t >= 99.95) return 0.0
        val targetY = toneToLuminance(t)
        val rad = sanitizeHue(hue) * PI / 180.0
        val cosH = cos(rad)
        val sinH = sin(rad)
        var lo = 0.0
        var hi = 100.0 / CHROMA_SCALE
        for (i in 0 until 16) {
            val mid = (lo + hi) * 0.5
            if (solveAtLuminance(cosH, sinH, mid, targetY) != null) {
                lo = mid
            } else {
                hi = mid
            }
        }
        return (lo * CHROMA_SCALE).coerceIn(1.0, 100.0)
    }

    /**
     * Generate a harmonious Material 3 **Primary / Secondary / Tertiary** seed trio
     * from a single primary seed color (or Hue + Chroma).
     */
    fun harmonizeFromSeed(primarySeedArgb: Int): TriColorSeeds {
        val base = fromArgb(primarySeedArgb)
        return harmonizeFromHueChroma(base.hue, base.chroma)
    }

    /** Generate a harmonious Primary / Secondary / Tertiary seed trio from Hue & Chroma. */
    fun harmonizeFromHueChroma(hue: Double, chroma: Double): TriColorSeeds {
        val h = sanitizeHue(hue)
        val c = sanitizeChroma(chroma)
        val primaryC = c.coerceAtLeast(18.0)
        val secondaryC = (primaryC * 0.38).coerceIn(10.0, 32.0)
        val tertiaryH = sanitizeHue(h + 60.0)
        val tertiaryC = (primaryC * 0.68).coerceIn(22.0, 72.0)
        return TriColorSeeds(
            primaryArgb = toArgb(h, primaryC, 46.0),
            secondaryArgb = toArgb(h, secondaryC, 50.0),
            tertiaryArgb = toArgb(tertiaryH, tertiaryC, 48.0),
        )
    }

    private fun ensureContrastOn(preferred: Int, background: Int, minRatio: Double): Int {
        if (WorkspaceTheme.calculateContrast(preferred, background) >= minRatio) return preferred
        return WorkspaceTheme.bestOnColor(background)
    }

    /**
     * Derive a complete WCAG-safe opaque Material 3 [WorkspaceTheme.TonalSurfaceTokens]
     * ladder from independent Primary, Secondary, and Tertiary seeds in Light or Dark mode.
     */
    fun deriveTriColorTokens(
        primarySeedArgb: Int,
        secondarySeedArgb: Int,
        tertiarySeedArgb: Int,
        isDark: Boolean,
    ): WorkspaceTheme.TonalSurfaceTokens {
        val p = fromArgb(primarySeedArgb)
        val s = fromArgb(secondarySeedArgb)
        val t = fromArgb(tertiarySeedArgb)

        val pChroma = p.chroma.coerceAtLeast(14.0)
        val sChroma = s.chroma.coerceAtLeast(10.0)
        val tChroma = t.chroma.coerceAtLeast(14.0)
        val neutralChroma = (p.chroma * 0.10).coerceIn(2.5, 9.0)
        val neutralVariantChroma = (p.chroma * 0.16).coerceIn(4.0, 14.0)

        return if (isDark) {
            val primary = toArgb(p.hue, pChroma.coerceAtMost(82.0), 80.0)
            val onPrimary = ensureContrastOn(toArgb(p.hue, pChroma, 20.0), primary, WorkspaceTheme.MIN_BODY_CONTRAST)
            val primaryContainer = toArgb(p.hue, pChroma.coerceAtMost(78.0), 30.0)
            val onPrimaryContainer = ensureContrastOn(toArgb(p.hue, pChroma * 0.85, 90.0), primaryContainer, WorkspaceTheme.MIN_BODY_CONTRAST)

            val secondary = toArgb(s.hue, sChroma.coerceAtMost(72.0), 80.0)
            val onSecondary = ensureContrastOn(toArgb(s.hue, sChroma, 20.0), secondary, WorkspaceTheme.MIN_BODY_CONTRAST)
            val secondaryContainer = toArgb(s.hue, sChroma.coerceAtMost(64.0), 30.0)
            val onSecondaryContainer = ensureContrastOn(toArgb(s.hue, sChroma * 0.8, 90.0), secondaryContainer, WorkspaceTheme.MIN_BODY_CONTRAST)

            val tertiary = toArgb(t.hue, tChroma.coerceAtMost(80.0), 80.0)
            val onTertiary = ensureContrastOn(toArgb(t.hue, tChroma, 20.0), tertiary, WorkspaceTheme.MIN_BODY_CONTRAST)
            val tertiaryContainer = toArgb(t.hue, tChroma.coerceAtMost(74.0), 30.0)
            val onTertiaryContainer = ensureContrastOn(toArgb(t.hue, tChroma * 0.85, 90.0), tertiaryContainer, WorkspaceTheme.MIN_BODY_CONTRAST)

            val surfaceContainerLowest = toArgb(p.hue, neutralChroma, 4.0)
            val surface = toArgb(p.hue, neutralChroma, 6.5)
            val surfaceContainerLow = toArgb(p.hue, neutralChroma, 10.0)
            val surfaceContainer = toArgb(p.hue, neutralChroma, 12.5)
            val surfaceContainerHigh = toArgb(p.hue, neutralChroma, 17.0)
            val surfaceContainerHighest = toArgb(p.hue, neutralChroma, 22.0)

            val onSurface = ensureContrastOn(toArgb(p.hue, neutralChroma, 90.0), surfaceContainerHighest, WorkspaceTheme.MIN_BODY_CONTRAST)
            val onSurfaceVariant = ensureContrastOn(toArgb(p.hue, neutralVariantChroma, 80.0), surfaceContainerHighest, WorkspaceTheme.MIN_BODY_CONTRAST)
            val outlineVariant = toArgb(p.hue, neutralVariantChroma, 30.0)

            WorkspaceTheme.TonalSurfaceTokens(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                surface = surface,
                surfaceContainerLowest = surfaceContainerLowest,
                surfaceContainerLow = surfaceContainerLow,
                surfaceContainer = surfaceContainer,
                surfaceContainerHigh = surfaceContainerHigh,
                surfaceContainerHighest = surfaceContainerHighest,
                onSurface = onSurface,
                onSurfaceVariant = onSurfaceVariant,
                outlineVariant = outlineVariant,
                secondary = secondary,
                onSecondary = onSecondary,
                tertiary = tertiary,
                onTertiary = onTertiary,
            )
        } else {
            val primary = toArgb(p.hue, pChroma.coerceAtMost(84.0), 40.0)
            val onPrimary = ensureContrastOn(toArgb(p.hue, pChroma * 0.2, 100.0), primary, WorkspaceTheme.MIN_BODY_CONTRAST)
            val primaryContainer = toArgb(p.hue, pChroma.coerceAtMost(78.0), 90.0)
            val onPrimaryContainer = ensureContrastOn(toArgb(p.hue, pChroma, 10.0), primaryContainer, WorkspaceTheme.MIN_BODY_CONTRAST)

            val secondary = toArgb(s.hue, sChroma.coerceAtMost(74.0), 40.0)
            val onSecondary = ensureContrastOn(toArgb(s.hue, sChroma * 0.2, 100.0), secondary, WorkspaceTheme.MIN_BODY_CONTRAST)
            val secondaryContainer = toArgb(s.hue, sChroma.coerceAtMost(64.0), 90.0)
            val onSecondaryContainer = ensureContrastOn(toArgb(s.hue, sChroma, 10.0), secondaryContainer, WorkspaceTheme.MIN_BODY_CONTRAST)

            val tertiary = toArgb(t.hue, tChroma.coerceAtMost(80.0), 40.0)
            val onTertiary = ensureContrastOn(toArgb(t.hue, tChroma * 0.2, 100.0), tertiary, WorkspaceTheme.MIN_BODY_CONTRAST)
            val tertiaryContainer = toArgb(t.hue, tChroma.coerceAtMost(74.0), 90.0)
            val onTertiaryContainer = ensureContrastOn(toArgb(t.hue, tChroma, 10.0), tertiaryContainer, WorkspaceTheme.MIN_BODY_CONTRAST)

            val surfaceContainerLowest = toArgb(p.hue, neutralChroma, 100.0)
            val surface = toArgb(p.hue, neutralChroma, 98.0)
            val surfaceContainerLow = toArgb(p.hue, neutralChroma, 96.0)
            val surfaceContainer = toArgb(p.hue, neutralChroma, 94.0)
            val surfaceContainerHigh = toArgb(p.hue, neutralChroma, 92.0)
            val surfaceContainerHighest = toArgb(p.hue, neutralChroma, 90.0)

            val onSurface = ensureContrastOn(toArgb(p.hue, neutralChroma, 10.0), surfaceContainerHighest, WorkspaceTheme.MIN_BODY_CONTRAST)
            val onSurfaceVariant = ensureContrastOn(toArgb(p.hue, neutralVariantChroma, 30.0), surfaceContainerHighest, WorkspaceTheme.MIN_BODY_CONTRAST)
            val outlineVariant = toArgb(p.hue, neutralVariantChroma, 80.0)

            WorkspaceTheme.TonalSurfaceTokens(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                surface = surface,
                surfaceContainerLowest = surfaceContainerLowest,
                surfaceContainerLow = surfaceContainerLow,
                surfaceContainer = surfaceContainer,
                surfaceContainerHigh = surfaceContainerHigh,
                surfaceContainerHighest = surfaceContainerHighest,
                onSurface = onSurface,
                onSurfaceVariant = onSurfaceVariant,
                outlineVariant = outlineVariant,
                secondary = secondary,
                onSecondary = onSecondary,
                tertiary = tertiary,
                onTertiary = onTertiary,
            )
        }
    }
}
