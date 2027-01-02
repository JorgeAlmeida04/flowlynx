package com.flowlynx.browser.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppIconPolicyTest {
    @Test
    fun catalogHasSixUniqueIconsAndTwelveUniqueAliases() {
        assertEquals(6, AppIconPolicy.catalog.size)
        assertEquals(6, AppIconPolicy.catalog.map { it.id }.toSet().size)
        assertEquals(12, AppIconPolicy.allAliasClasses.size)
        assertEquals(12, AppIconPolicy.allAliasClasses.toSet().size)
    }

    @Test
    fun sanitizeVariantFallsBackToDefaultOnUnknownOrBlank() {
        assertEquals(AppIconPolicy.ICON_DEFAULT, AppIconPolicy.sanitizeVariant(null))
        assertEquals(AppIconPolicy.ICON_DEFAULT, AppIconPolicy.sanitizeVariant(""))
        assertEquals(AppIconPolicy.ICON_DEFAULT, AppIconPolicy.sanitizeVariant("neon-pink"))
        assertEquals(AppIconPolicy.ICON_RED, AppIconPolicy.sanitizeVariant(" RED "))
        assertEquals(AppIconPolicy.ICON_TEAL, AppIconPolicy.sanitizeVariant("teal"))
        assertEquals(AppIconPolicy.ICON_PURPLE, AppIconPolicy.sanitizeVariant("Purple"))
        assertEquals(AppIconPolicy.ICON_ORANGE, AppIconPolicy.sanitizeVariant("orange"))
        assertEquals(AppIconPolicy.ICON_CLASSIC, AppIconPolicy.sanitizeVariant("classic"))
    }

    @Test
    fun aliasSelectionCoversEveryIconInAutoAndDarkModes() {
        for (spec in AppIconPolicy.catalog) {
            assertEquals(spec.autoAliasClass, AppIconPolicy.aliasFor(spec.id, dark = false))
            assertEquals(spec.darkAliasClass, AppIconPolicy.aliasFor(spec.id, dark = true))
        }
    }

    @Test
    fun switchPlanEnablesTargetAndDisablesAllElevenOthers() {
        val plan = AppIconPolicy.buildSwitchPlan(AppIconPolicy.ICON_PURPLE, dark = true)
        assertEquals("com.flowlynx.MainActivityPurpleDark", plan.enableAlias)
        assertEquals(11, plan.disableAliases.size)
        assertFalse(plan.enableAlias in plan.disableAliases)
        assertTrue("com.flowlynx.MainActivityDefault" in plan.disableAliases)
        assertTrue("com.flowlynx.MainActivityPurple" in plan.disableAliases)
    }

    @Test
    fun onlyDefaultAutoAliasIsEnabledByDefaultInManifest() {
        assertEquals("com.flowlynx.MainActivityDefault", AppIconPolicy.defaultEnabledAliasClass)
        assertTrue(AppIconPolicy.isEnabledByDefault("com.flowlynx.MainActivityDefault"))
        for (alias in AppIconPolicy.allAliasClasses) {
            if (alias != "com.flowlynx.MainActivityDefault") {
                assertFalse(AppIconPolicy.isEnabledByDefault(alias))
            }
        }
    }

    @Test
    fun resolveIconDarkSurface_autoFollowsResolvedAppThemeAndDarkLocksObsidian() {
        assertFalse(AppIconPolicy.resolveIconDarkSurface(iconDark = false, resolvedAppDark = false))
        assertTrue(AppIconPolicy.resolveIconDarkSurface(iconDark = false, resolvedAppDark = true))
        assertTrue(AppIconPolicy.resolveIconDarkSurface(iconDark = true, resolvedAppDark = false))
        assertTrue(AppIconPolicy.resolveIconDarkSurface(iconDark = true, resolvedAppDark = true))
    }

    @Test
    fun gradientArgbFor_adaptsToVariantModeAndResolvedAppTheme() {
        for (spec in AppIconPolicy.catalog) {
            assertEquals(
                spec.standardGradientArgb,
                AppIconPolicy.gradientArgbFor(spec.id, iconDark = false, resolvedAppDark = false),
            )
            assertEquals(
                spec.darkGradientArgb,
                AppIconPolicy.gradientArgbFor(spec.id, iconDark = false, resolvedAppDark = true),
            )
            assertEquals(
                spec.darkGradientArgb,
                AppIconPolicy.gradientArgbFor(spec.id, iconDark = true, resolvedAppDark = false),
            )
            assertEquals(
                spec.darkGradientArgb,
                AppIconPolicy.gradientArgbFor(spec.id, iconDark = true, resolvedAppDark = true),
            )
        }
        val defaultSpec = AppIconPolicy.specFor(AppIconPolicy.ICON_DEFAULT)
        assertEquals(
            defaultSpec.standardGradientArgb,
            AppIconPolicy.gradientArgbFor("unknown-variant", iconDark = false, resolvedAppDark = false),
        )
    }

    @Test
    fun ringColorsArgbFor_providesDistinctOpaqueLightAndDarkAccentsPerVariant() {
        val lightRings = AppIconPolicy.catalog.map {
            AppIconPolicy.ringColorsArgbFor(it.id, resolvedAppDark = false)
        }
        val darkRings = AppIconPolicy.catalog.map {
            AppIconPolicy.ringColorsArgbFor(it.id, resolvedAppDark = true)
        }
        assertEquals(AppIconPolicy.catalog.size, lightRings.toSet().size)
        assertEquals(AppIconPolicy.catalog.size, darkRings.toSet().size)
        for ((light, dark) in lightRings.zip(darkRings)) {
            assertTrue((light.first ushr 24) == 0xFFL)
            assertTrue((light.second ushr 24) == 0xFFL)
            assertTrue((dark.first ushr 24) == 0xFFL)
            assertTrue((dark.second ushr 24) == 0xFFL)
            assertTrue(light.first != dark.first)
        }
    }
}
