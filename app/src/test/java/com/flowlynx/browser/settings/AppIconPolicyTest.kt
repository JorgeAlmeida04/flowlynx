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
}
