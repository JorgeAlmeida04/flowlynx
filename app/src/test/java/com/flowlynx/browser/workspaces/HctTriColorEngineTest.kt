package com.flowlynx.browser.workspaces

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Pure-JVM tests for PR 1: Material 3 Tri-Color Engine & HCT Math.
 */
class HctTriColorEngineTest {

    @Test
    fun hctTone_tracksPerceptualLuminanceAcrossFullSweep() {
        for (hue in 0 until 360 step 30) {
            for (tone in listOf(10.0, 30.0, 50.0, 80.0, 90.0)) {
                val argb = HctColorEngine.toArgb(hue.toDouble(), chroma = 45.0, tone = tone)
                assertEquals(0xFF, (argb ushr 24) and 0xFF)
                val back = HctColorEngine.fromArgb(argb)
                assertTrue(
                    "Hue $hue tone $tone drifted to ${back.tone}",
                    abs(back.tone - tone) <= 2.0,
                )
            }
        }
    }

    @Test
    fun triColorDerivation_passesWcagContrastAndMonotonicSurfacesAcrossAllHues() {
        for (hue in 0 until 360 step 15) {
            for (chroma in listOf(10.0, 48.0, 90.0)) {
                val seeds = HctColorEngine.harmonizeFromHueChroma(hue.toDouble(), chroma)
                val themeToken = WorkspaceTheme.formatTriColor(
                    WorkspaceTheme.argbToHex(seeds.primaryArgb),
                    WorkspaceTheme.argbToHex(seeds.secondaryArgb),
                    WorkspaceTheme.argbToHex(seeds.tertiaryArgb),
                )
                assertTrue("Light gate failed for $themeToken", WorkspaceTheme.passesGate(themeToken, false))
                assertTrue("Dark gate failed for $themeToken", WorkspaceTheme.passesGate(themeToken, true))

                val light = WorkspaceTheme.deriveTonalTokens(themeToken, isPrivate = false, isDark = false)
                val dark = WorkspaceTheme.deriveTonalTokens(themeToken, isPrivate = false, isDark = true)

                for (tokens in listOf(light, dark)) {
                    for (argb in tokens.allArgbValues()) {
                        assertEquals(0xFF, (argb ushr 24) and 0xFF)
                    }
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onPrimary, tokens.primary) >= 4.5)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onPrimaryContainer, tokens.primaryContainer) >= 4.5)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.primary, tokens.primaryContainer) >= 3.0)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onSecondary, tokens.secondary) >= 4.5)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onSecondaryContainer, tokens.secondaryContainer) >= 4.5)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onTertiary, tokens.tertiary) >= 4.5)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onTertiaryContainer, tokens.tertiaryContainer) >= 4.5)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onSurface, tokens.surfaceContainerHighest) >= 4.5)
                    assertTrue(WorkspaceTheme.calculateContrast(tokens.onSurfaceVariant, tokens.surfaceContainerHighest) >= 4.5)
                }

                // Monotonic 5-step surface ladders.
                assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainerLowest) > WorkspaceTheme.relativeLuminance(light.surfaceContainerLow))
                assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainerLow) > WorkspaceTheme.relativeLuminance(light.surfaceContainer))
                assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainer) > WorkspaceTheme.relativeLuminance(light.surfaceContainerHigh))
                assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainerHigh) > WorkspaceTheme.relativeLuminance(light.surfaceContainerHighest))

                assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainerLowest) < WorkspaceTheme.relativeLuminance(dark.surfaceContainerLow))
                assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainerLow) < WorkspaceTheme.relativeLuminance(dark.surfaceContainer))
                assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainer) < WorkspaceTheme.relativeLuminance(dark.surfaceContainerHigh))
                assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainerHigh) < WorkspaceTheme.relativeLuminance(dark.surfaceContainerHighest))
            }
        }
    }

    @Test
    fun independentSliceOverrides_changeOnlyTargetLayer() {
        val base = WorkspaceTheme.formatTriColor("#4B44D6", "#2E7D32", "#C62828")
        val altTertiary = WorkspaceTheme.formatTriColor("#4B44D6", "#2E7D32", "#00838F")

        val baseLight = WorkspaceTheme.deriveTonalTokens(base, isPrivate = false, isDark = false)
        val altLight = WorkspaceTheme.deriveTonalTokens(altTertiary, isPrivate = false, isDark = false)

        assertEquals(baseLight.primary, altLight.primary)
        assertEquals(baseLight.primaryContainer, altLight.primaryContainer)
        assertEquals(baseLight.secondary, altLight.secondary)
        assertEquals(baseLight.secondaryContainer, altLight.secondaryContainer)
        assertNotEquals(baseLight.tertiary, altLight.tertiary)
        assertNotEquals(baseLight.tertiaryContainer, altLight.tertiaryContainer)
    }

    @Test
    fun triColorSerialization_isBackwardCompatibleAndRejectsMalformedInputs() {
        val raw = "  tri:#4b44d6,#1f6d45,#b4275b  "
        val parsed = WorkspaceTheme.parseTriColor(raw)
        assertNotNull(parsed)
        assertEquals("#4B44D6", parsed?.primaryHex)
        assertEquals("#1F6D45", parsed?.secondaryHex)
        assertEquals("#B4275B", parsed?.tertiaryHex)
        assertEquals("tri:#4B44D6,#1F6D45,#B4275B", WorkspaceTheme.sanitizeTheme(raw))
        assertNull(WorkspaceManager.validateTheme(raw))
        assertTrue(WorkspaceManager.themeStatusLabel(raw, false).contains("3-color"))

        // Malformed tri-color tokens reject cleanly.
        assertNull(WorkspaceTheme.parseTriColor("tri:#4B44D6,#1F6D45"))
        assertNull(WorkspaceTheme.parseTriColor("tri:#4B44D6,#GGG,#B4275B"))
        assertFalse(WorkspaceTheme.isValidTheme("tri:invalid"))
        assertEquals(WorkspaceManager.ERROR_BAD_THEME, WorkspaceManager.validateTheme("tri:#123,#456,#789"))

        // Private mode still unconditionally enforces Obsidian-Violet even on tri-color themes.
        assertEquals(
            WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE,
            WorkspaceTheme.deriveTonalTokens(raw, isPrivate = true, isDark = false),
        )
        assertEquals(
            WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE,
            WorkspaceTheme.deriveTonalTokens(raw, isPrivate = true, isDark = true),
        )
    }

    @Test
    fun maxChroma_mapsFullVibrancySliderToReachableSrgbGamutWithoutDeadZone() {
        for (deg in 0 until 360 step 15) {
            val maxC = HctColorEngine.maxChroma(deg.toDouble(), 48.0)
            assertTrue("Expected positive maxChroma at hue=$deg, got $maxC", maxC in 15.0..100.0)
            val atMax = HctColorEngine.toArgb(deg.toDouble(), maxC, 48.0)
            val roundTrip = HctColorEngine.fromArgb(atMax)
            // Chroma at 100% vibrancy stays near maxC (never jumping backward from 100 to 57).
            assertTrue(
                "Expected round-trip chroma near maxC=$maxC at hue=$deg, got ${roundTrip.chroma}",
                kotlin.math.abs(roundTrip.chroma - maxC) <= 4.0,
            )
        }
    }
}
