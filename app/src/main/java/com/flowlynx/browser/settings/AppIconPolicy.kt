package com.flowlynx.browser.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.flowlynx.R

/**
 * Pure-JVM policy & catalog for Flowlynx's selectable launcher icons.
 *
 * Each of the 6 foregrounds (extracted transparent PNGs) ships with both:
 * - **Auto** (`dark = false`): colored glass gradient in light mode and obsidian dark in
 *   system dark mode via Android's `drawable/` + `drawable-night/` resource qualifiers.
 * - **Dark** (`dark = true`): explicit obsidian OLED dark background regardless of system
 *   launcher dark-mode behavior (ensuring dark icons work on every OEM launcher).
 */
object AppIconPolicy {
    const val ICON_DEFAULT = "default"
    const val ICON_RED = "red"
    const val ICON_TEAL = "teal"
    const val ICON_PURPLE = "purple"
    const val ICON_ORANGE = "orange"
    const val ICON_CLASSIC = "classic"

    const val MODE_AUTO = "auto"
    const val MODE_DARK = "dark"

    const val DEFAULT_ICON_VARIANT = ICON_DEFAULT
    const val DEFAULT_ICON_DARK = false

    data class AppIconSpec(
        val id: String,
        val autoAliasClass: String,
        val darkAliasClass: String,
        @StringRes val labelRes: Int,
        @DrawableRes val foregroundRes: Int,
        val standardGradientArgb: List<Long>,
        val darkGradientArgb: List<Long>,
    )

    val catalog: List<AppIconSpec> = listOf(
        AppIconSpec(
            id = ICON_DEFAULT,
            autoAliasClass = "com.flowlynx.MainActivityDefault",
            darkAliasClass = "com.flowlynx.MainActivityDefaultDark",
            labelRes = R.string.setting_app_icon_default,
            foregroundRes = R.drawable.ic_launcher_default_foreground,
            standardGradientArgb = listOf(0xFF2B5965, 0xFF1A3D4B, 0xFF0E2330),
            darkGradientArgb = listOf(0xFF101A20, 0xFF0A0F14, 0xFF06080B),
        ),
        AppIconSpec(
            id = ICON_RED,
            autoAliasClass = "com.flowlynx.MainActivityRed",
            darkAliasClass = "com.flowlynx.MainActivityRedDark",
            labelRes = R.string.setting_app_icon_red,
            foregroundRes = R.drawable.ic_launcher_red_foreground,
            standardGradientArgb = listOf(0xFF5B2B34, 0xFF3C1824, 0xFF210B16),
            darkGradientArgb = listOf(0xFF1B0E12, 0xFF10090C, 0xFF090608),
        ),
        AppIconSpec(
            id = ICON_TEAL,
            autoAliasClass = "com.flowlynx.MainActivityTeal",
            darkAliasClass = "com.flowlynx.MainActivityTealDark",
            labelRes = R.string.setting_app_icon_teal,
            foregroundRes = R.drawable.ic_launcher_teal_foreground,
            standardGradientArgb = listOf(0xFF26585A, 0xFF163B42, 0xFF0C212D),
            darkGradientArgb = listOf(0xFF0D1B1C, 0xFF091013, 0xFF06090B),
        ),
        AppIconSpec(
            id = ICON_PURPLE,
            autoAliasClass = "com.flowlynx.MainActivityPurple",
            darkAliasClass = "com.flowlynx.MainActivityPurpleDark",
            labelRes = R.string.setting_app_icon_purple,
            foregroundRes = R.drawable.ic_launcher_purple_foreground,
            standardGradientArgb = listOf(0xFF473972, 0xFF2D2354, 0xFF181235),
            darkGradientArgb = listOf(0xFF151122, 0xFF0D0B16, 0xFF08070D),
        ),
        AppIconSpec(
            id = ICON_ORANGE,
            autoAliasClass = "com.flowlynx.MainActivityOrange",
            darkAliasClass = "com.flowlynx.MainActivityOrangeDark",
            labelRes = R.string.setting_app_icon_orange,
            foregroundRes = R.drawable.ic_launcher_orange_foreground,
            standardGradientArgb = listOf(0xFF584936, 0xFF372D23, 0xFF1B1917),
            darkGradientArgb = listOf(0xFF1B1610, 0xFF100E0B, 0xFF090807),
        ),
        AppIconSpec(
            id = ICON_CLASSIC,
            autoAliasClass = "com.flowlynx.MainActivityClassic",
            darkAliasClass = "com.flowlynx.MainActivityClassicDark",
            labelRes = R.string.setting_app_icon_classic,
            foregroundRes = R.drawable.ic_launcher_classic_foreground,
            standardGradientArgb = listOf(0xFF295461, 0xFF183948, 0xFF0F2230),
            darkGradientArgb = listOf(0xFF10191F, 0xFF0A0F14, 0xFF06080B),
        ),
    )

    val allAliasClasses: List<String> =
        catalog.flatMap { listOf(it.autoAliasClass, it.darkAliasClass) }

    val defaultEnabledAliasClass: String =
        aliasFor(DEFAULT_ICON_VARIANT, DEFAULT_ICON_DARK)

    fun isEnabledByDefault(aliasClass: String): Boolean =
        aliasClass == defaultEnabledAliasClass

    fun sanitizeVariant(raw: String?): String = when (raw?.trim()?.lowercase()) {
        ICON_RED -> ICON_RED
        ICON_TEAL -> ICON_TEAL
        ICON_PURPLE -> ICON_PURPLE
        ICON_ORANGE -> ICON_ORANGE
        ICON_CLASSIC -> ICON_CLASSIC
        else -> ICON_DEFAULT
    }

    fun specFor(variant: String?): AppIconSpec {
        val safe = sanitizeVariant(variant)
        return catalog.first { it.id == safe }
    }

    fun aliasFor(variant: String?, dark: Boolean): String {
        val spec = specFor(variant)
        return if (dark) spec.darkAliasClass else spec.autoAliasClass
    }

    /**
     * Ordered transition plan: enable the target alias FIRST so at least one
     * LAUNCHER entry is always active, then disable every other alias.
     */
    data class SwitchPlan(
        val enableAlias: String,
        val disableAliases: List<String>,
    )

    fun buildSwitchPlan(variant: String?, dark: Boolean): SwitchPlan {
        val target = aliasFor(variant, dark)
        return SwitchPlan(
            enableAlias = target,
            disableAliases = allAliasClasses.filter { it != target },
        )
    }
}

/**
 * Applies the chosen launcher `<activity-alias>` via [PackageManager].
 *
 * Selections are staged while the user browses icons in Settings and committed when the
 * Activity stops (`onStop` without config change). Android 14+ can close the foreground
 * task immediately when its active `<activity-alias>` is disabled even with `DONT_KILL_APP`,
 * so deferring until backgrounding keeps Settings completely smooth while updating the
 * launcher icon the moment the user returns home.
 */
object AppIconManager {
    @Volatile
    private var pendingSelection: Pair<String, Boolean>? = null

    fun stage(variant: String?, dark: Boolean) {
        pendingSelection = AppIconPolicy.sanitizeVariant(variant) to dark
    }

    fun applyPending(context: Context): Boolean {
        val pending = pendingSelection ?: return false
        pendingSelection = null
        return apply(context, pending.first, pending.second)
    }

    fun apply(context: Context, variant: String?, dark: Boolean): Boolean {
        return try {
            val pm = context.packageManager
            val pkg = context.packageName
            val plan = AppIconPolicy.buildSwitchPlan(variant, dark)
            val targetEnabled = isAliasCurrentlyEnabled(pm, pkg, plan.enableAlias)
            val enabledOthers = plan.disableAliases.filter { isAliasCurrentlyEnabled(pm, pkg, it) }
            if (targetEnabled && enabledOthers.isEmpty()) {
                return false
            }
            // Enable the target alias first so Android launchers never see zero launcher icons.
            if (!targetEnabled) {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, plan.enableAlias),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            for (other in enabledOthers) {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, other),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isAliasCurrentlyEnabled(
        pm: PackageManager,
        pkg: String,
        aliasClass: String,
    ): Boolean {
        val state = pm.getComponentEnabledSetting(ComponentName(pkg, aliasClass))
        return when (state) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
            else -> AppIconPolicy.isEnabledByDefault(aliasClass)
        }
    }
}
