package com.flowlynx.browser.workspaces

import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Single testable contrast and opaque tonal token authority for per-workspace
 * themes (Material 3 Expressive V4 + story 2.4).
 *
 * Pure JVM: no Android/Compose/Gecko types so hex parsing, WCAG measurement,
 * tonal ladder derivation, and Auto-Fix stay unit-testable. Android surfaces
 * ([androidx.core.graphics.ColorUtils.calculateContrast]) use the same WCAG
 * relative-luminance formula implemented here in [calculateContrast].
 *
 * - `system` (case-insensitive, empty, or null) means inherited Android 12+
 *   dynamic palette with the V4 Indigo Bloom fallback.
 * - Curated V4 palettes are keyed by uppercase light-primary `#RRGGBB` in
 *   `WorkspaceEntity.theme` (no Room schema migration).
 * - Custom tints are stored as uppercase `#RRGGBB`; save is blocked while
 *   body text < 4.5:1 or large-text/icons < 3:1 in either light or dark mode.
 * - Private Mode always overrides both light/dark mode and workspace tint
 *   with the opaque Obsidian-Violet identity ([OBSIDIAN_VIOLET_PRIVATE]).
 */
object WorkspaceTheme {

    const val THEME_SYSTEM: String = "system"

    /** V4 Indigo Bloom default fallback (light). */
    const val SIGNATURE_LIGHT_PRIMARY_HEX: String = "#4B44D6"
    const val SIGNATURE_LIGHT_CONTAINER_HEX: String = "#E1DFFF"
    const val SIGNATURE_LIGHT_ON_HEX: String = "#FFFFFF"

    /** V4 Indigo Bloom default fallback (dark). */
    const val SIGNATURE_DARK_PRIMARY_HEX: String = "#C2C1FF"
    const val SIGNATURE_DARK_CONTAINER_HEX: String = "#342BB8"
    const val SIGNATURE_DARK_ON_HEX: String = "#1F128C"

    /** V4 Private Mode Obsidian-Violet secure identity (always dark). */
    const val PRIVATE_SURFACE_HEX: String = "#161122"
    const val PRIVATE_PRIMARY_HEX: String = "#D8B8FF"
    const val PRIVATE_PRIMARY_CONTAINER_HEX: String = "#452670"

    const val MIN_BODY_CONTRAST: Double = 4.5
    const val MIN_LARGE_CONTRAST: Double = 3.0

    /**
     * Complete opaque Material 3 Expressive tonal surface token set.
     * Every color is an opaque ARGB int (`alpha == 0xFF`) with zero blur.
     */
    data class TonalSurfaceTokens(
        val primary: Int,
        val onPrimary: Int,
        val primaryContainer: Int,
        val onPrimaryContainer: Int,
        val secondaryContainer: Int,
        val onSecondaryContainer: Int,
        val tertiaryContainer: Int,
        val onTertiaryContainer: Int,
        val surface: Int,
        val surfaceContainerLowest: Int,
        val surfaceContainerLow: Int,
        val surfaceContainer: Int,
        val surfaceContainerHigh: Int,
        val surfaceContainerHighest: Int,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val outlineVariant: Int,
        val secondary: Int = primary,
        val onSecondary: Int = onPrimary,
        val tertiary: Int = onTertiaryContainer,
        val onTertiary: Int = tertiaryContainer,
    ) {
        fun allArgbValues(): List<Int> = listOf(
            primary,
            onPrimary,
            primaryContainer,
            onPrimaryContainer,
            secondary,
            onSecondary,
            secondaryContainer,
            onSecondaryContainer,
            tertiary,
            onTertiary,
            tertiaryContainer,
            onTertiaryContainer,
            surface,
            surfaceContainerLowest,
            surfaceContainerLow,
            surfaceContainer,
            surfaceContainerHigh,
            surfaceContainerHighest,
            onSurface,
            onSurfaceVariant,
            outlineVariant,
        )
    }

    /** Pixel-style 3-slice swatch colors: top half (Primary), bottom-left (Secondary), bottom-right (Tertiary). */
    data class TriSliceColors(
        val primarySlice: Int,
        val secondarySlice: Int,
        val tertiarySlice: Int,
    )

    /** Backward-compatible 3-layer Material 3 custom palette spec serialized as `tri:#RRGGBB,#RRGGBB,#RRGGBB`. */
    data class TriColorSpec(
        val primaryHex: String,
        val secondaryHex: String,
        val tertiaryHex: String,
    ) {
        fun encode(): String = formatTriColor(primaryHex, secondaryHex, tertiaryHex)
    }

    const val TRI_COLOR_PREFIX: String = "tri:"

    /** Curated V4 expressive palette keyed by its uppercase light-primary `#RRGGBB`. */
    data class ExpressivePalette(
        val key: String,
        val label: String,
        val light: TonalSurfaceTokens,
        val dark: TonalSurfaceTokens,
    )

    val INDIGO_BLOOM: ExpressivePalette = ExpressivePalette(
        key = "#4B44D6",
        label = "Indigo Bloom",
        light = TonalSurfaceTokens(
            primary = 0xFF4B44D6.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFFE1DFFF.toInt(),
            onPrimaryContainer = 0xFF110862.toInt(),
            secondaryContainer = 0xFFE3E0F9.toInt(),
            onSecondaryContainer = 0xFF1A182D.toInt(),
            tertiaryContainer = 0xFFFFD8EC.toInt(),
            onTertiaryContainer = 0xFF331024.toInt(),
            surface = 0xFFFCF8FF.toInt(),
            surfaceContainerLowest = 0xFFFFFFFF.toInt(),
            surfaceContainerLow = 0xFFF5F2FC.toInt(),
            surfaceContainer = 0xFFEFECF7.toInt(),
            surfaceContainerHigh = 0xFFE9E6F2.toInt(),
            surfaceContainerHighest = 0xFFE2DFEC.toInt(),
            onSurface = 0xFF1B1B22.toInt(),
            onSurfaceVariant = 0xFF464652.toInt(),
            outlineVariant = 0xFFC7C5D3.toInt(),
        ),
        dark = TonalSurfaceTokens(
            primary = 0xFFC2C1FF.toInt(),
            onPrimary = 0xFF1F128C.toInt(),
            primaryContainer = 0xFF342BB8.toInt(),
            onPrimaryContainer = 0xFFE1DFFF.toInt(),
            secondaryContainer = 0xFF45435B.toInt(),
            onSecondaryContainer = 0xFFE3E0F9.toInt(),
            tertiaryContainer = 0xFF633B50.toInt(),
            onTertiaryContainer = 0xFFFFD8EC.toInt(),
            surface = 0xFF13131A.toInt(),
            surfaceContainerLowest = 0xFF0E0E14.toInt(),
            surfaceContainerLow = 0xFF1B1B22.toInt(),
            surfaceContainer = 0xFF202028.toInt(),
            surfaceContainerHigh = 0xFF2A2932.toInt(),
            surfaceContainerHighest = 0xFF35343E.toInt(),
            onSurface = 0xFFE4E1EC.toInt(),
            onSurfaceVariant = 0xFFC7C5D3.toInt(),
            outlineVariant = 0xFF464652.toInt(),
        ),
    )

    val TERRACOTTA_CORAL: ExpressivePalette = ExpressivePalette(
        key = "#B5461B",
        label = "Terracotta Coral",
        light = TonalSurfaceTokens(
            primary = 0xFFB5461B.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFFFFDBCE.toInt(),
            onPrimaryContainer = 0xFF3B0F00.toInt(),
            secondaryContainer = 0xFFF9DDD2.toInt(),
            onSecondaryContainer = 0xFF2B160D.toInt(),
            tertiaryContainer = 0xFFF1E2A3.toInt(),
            onTertiaryContainer = 0xFF221B00.toInt(),
            surface = 0xFFFFF8F6.toInt(),
            surfaceContainerLowest = 0xFFFFFFFF.toInt(),
            surfaceContainerLow = 0xFFFEF0EB.toInt(),
            surfaceContainer = 0xFFF8EAE4.toInt(),
            surfaceContainerHigh = 0xFFF2E3DC.toInt(),
            surfaceContainerHighest = 0xFFECDDD6.toInt(),
            onSurface = 0xFF231916.toInt(),
            onSurfaceVariant = 0xFF53433D.toInt(),
            outlineVariant = 0xFFD8C2B9.toInt(),
        ),
        dark = TonalSurfaceTokens(
            primary = 0xFFFFB599.toInt(),
            onPrimary = 0xFF5E1B00.toInt(),
            primaryContainer = 0xFF8A2F08.toInt(),
            onPrimaryContainer = 0xFFFFDBCE.toInt(),
            secondaryContainer = 0xFF5C4035.toInt(),
            onSecondaryContainer = 0xFFF9DDD2.toInt(),
            tertiaryContainer = 0xFF4E461A.toInt(),
            onTertiaryContainer = 0xFFF1E2A3.toInt(),
            surface = 0xFF1A110E.toInt(),
            surfaceContainerLowest = 0xFF140C09.toInt(),
            surfaceContainerLow = 0xFF231916.toInt(),
            surfaceContainer = 0xFF281E1A.toInt(),
            surfaceContainerHigh = 0xFF332824.toInt(),
            surfaceContainerHighest = 0xFF3E322D.toInt(),
            onSurface = 0xFFF1DFD8.toInt(),
            onSurfaceVariant = 0xFFD8C2B9.toInt(),
            outlineVariant = 0xFF53433D.toInt(),
        ),
    )

    val EMERALD_MOSS: ExpressivePalette = ExpressivePalette(
        key = "#1F6D45",
        label = "Emerald Moss",
        light = TonalSurfaceTokens(
            primary = 0xFF1F6D45.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFFA7F5C5.toInt(),
            onPrimaryContainer = 0xFF002110.toInt(),
            secondaryContainer = 0xFFCFE9D7.toInt(),
            onSecondaryContainer = 0xFF0B2014.toInt(),
            tertiaryContainer = 0xFFC4E7FF.toInt(),
            onTertiaryContainer = 0xFF001E2E.toInt(),
            surface = 0xFFF5FBF6.toInt(),
            surfaceContainerLowest = 0xFFFFFFFF.toInt(),
            surfaceContainerLow = 0xFFEFF5F0.toInt(),
            surfaceContainer = 0xFFE9EFEA.toInt(),
            surfaceContainerHigh = 0xFFE3EAE4.toInt(),
            surfaceContainerHighest = 0xFFDDE4DE.toInt(),
            onSurface = 0xFF171D19.toInt(),
            onSurfaceVariant = 0xFF404943.toInt(),
            outlineVariant = 0xFFC0C9C2.toInt(),
        ),
        dark = TonalSurfaceTokens(
            primary = 0xFF8BD8AA.toInt(),
            onPrimary = 0xFF00391E.toInt(),
            primaryContainer = 0xFF00522E.toInt(),
            onPrimaryContainer = 0xFFA7F5C5.toInt(),
            secondaryContainer = 0xFF364B3E.toInt(),
            onSecondaryContainer = 0xFFCFE9D7.toInt(),
            tertiaryContainer = 0xFF244B5E.toInt(),
            onTertiaryContainer = 0xFFC4E7FF.toInt(),
            surface = 0xFF0F1511.toInt(),
            surfaceContainerLowest = 0xFF0A100C.toInt(),
            surfaceContainerLow = 0xFF171D19.toInt(),
            surfaceContainer = 0xFF1B211D.toInt(),
            surfaceContainerHigh = 0xFF262C27.toInt(),
            surfaceContainerHighest = 0xFF303732.toInt(),
            onSurface = 0xFFDFE4DF.toInt(),
            onSurfaceVariant = 0xFFC0C9C2.toInt(),
            outlineVariant = 0xFF404943.toInt(),
        ),
    )

    val AMBER_CITRUS: ExpressivePalette = ExpressivePalette(
        key = "#8C5600",
        label = "Amber Citrus",
        light = TonalSurfaceTokens(
            primary = 0xFF8C5600.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFFFFDCAD.toInt(),
            onPrimaryContainer = 0xFF2D1800.toInt(),
            secondaryContainer = 0xFFF5E0C3.toInt(),
            onSecondaryContainer = 0xFF271906.toInt(),
            tertiaryContainer = 0xFFD3ECB6.toInt(),
            onTertiaryContainer = 0xFF112002.toInt(),
            surface = 0xFFFFF8F2.toInt(),
            surfaceContainerLowest = 0xFFFFFFFF.toInt(),
            surfaceContainerLow = 0xFFFDF1E4.toInt(),
            surfaceContainer = 0xFFF7EBDE.toInt(),
            surfaceContainerHigh = 0xFFF1E5D8.toInt(),
            surfaceContainerHighest = 0xFFEBDFD2.toInt(),
            onSurface = 0xFF211B13.toInt(),
            onSurfaceVariant = 0xFF4F4539.toInt(),
            outlineVariant = 0xFFD3C4B4.toInt(),
        ),
        dark = TonalSurfaceTokens(
            primary = 0xFFFFB957.toInt(),
            onPrimary = 0xFF4A2B00.toInt(),
            primaryContainer = 0xFF6A3F00.toInt(),
            onPrimaryContainer = 0xFFFFDCAD.toInt(),
            secondaryContainer = 0xFF57442B.toInt(),
            onSecondaryContainer = 0xFFF5E0C3.toInt(),
            tertiaryContainer = 0xFF394D25.toInt(),
            onTertiaryContainer = 0xFFD3ECB6.toInt(),
            surface = 0xFF18120B.toInt(),
            surfaceContainerLowest = 0xFF120D07.toInt(),
            surfaceContainerLow = 0xFF211B13.toInt(),
            surfaceContainer = 0xFF251F17.toInt(),
            surfaceContainerHigh = 0xFF302921.toInt(),
            surfaceContainerHighest = 0xFF3B342B.toInt(),
            onSurface = 0xFFEEE0D3.toInt(),
            onSurfaceVariant = 0xFFD3C4B4.toInt(),
            outlineVariant = 0xFF4F4539.toInt(),
        ),
    )

    val ROSE_BERRY: ExpressivePalette = ExpressivePalette(
        key = "#B4275B",
        label = "Rose Berry",
        light = TonalSurfaceTokens(
            primary = 0xFFB4275B.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFFFFD9E2.toInt(),
            onPrimaryContainer = 0xFF3E001A.toInt(),
            secondaryContainer = 0xFFFBDCE3.toInt(),
            onSecondaryContainer = 0xFF2B151B.toInt(),
            tertiaryContainer = 0xFFFFDEC1.toInt(),
            onTertiaryContainer = 0xFF2C1600.toInt(),
            surface = 0xFFFFF8F9.toInt(),
            surfaceContainerLowest = 0xFFFFFFFF.toInt(),
            surfaceContainerLow = 0xFFFEF0F3.toInt(),
            surfaceContainer = 0xFFF8EAED.toInt(),
            surfaceContainerHigh = 0xFFF2E3E7.toInt(),
            surfaceContainerHighest = 0xFFECDDE1.toInt(),
            onSurface = 0xFF22191B.toInt(),
            onSurfaceVariant = 0xFF524347.toInt(),
            outlineVariant = 0xFFD7C1C6.toInt(),
        ),
        dark = TonalSurfaceTokens(
            primary = 0xFFFFB1C6.toInt(),
            onPrimary = 0xFF65002B.toInt(),
            primaryContainer = 0xFF8F0B42.toInt(),
            onPrimaryContainer = 0xFFFFD9E2.toInt(),
            secondaryContainer = 0xFF5B3F46.toInt(),
            onSecondaryContainer = 0xFFFBDCE3.toInt(),
            tertiaryContainer = 0xFF5E4125.toInt(),
            onTertiaryContainer = 0xFFFFDEC1.toInt(),
            surface = 0xFF1A1113.toInt(),
            surfaceContainerLowest = 0xFF140C0E.toInt(),
            surfaceContainerLow = 0xFF22191B.toInt(),
            surfaceContainer = 0xFF271D20.toInt(),
            surfaceContainerHigh = 0xFF32272A.toInt(),
            surfaceContainerHighest = 0xFF3D3235.toInt(),
            onSurface = 0xFFF0DFE2.toInt(),
            onSurfaceVariant = 0xFFD7C1C6.toInt(),
            outlineVariant = 0xFF524347.toInt(),
        ),
    )

    val OCEAN_TEAL: ExpressivePalette = ExpressivePalette(
        key = "#006A6A",
        label = "Ocean Teal",
        light = TonalSurfaceTokens(
            primary = 0xFF006A6A.toInt(),
            onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFF91F4F4.toInt(),
            onPrimaryContainer = 0xFF002020.toInt(),
            secondaryContainer = 0xFFCCE8E7.toInt(),
            onSecondaryContainer = 0xFF052020.toInt(),
            tertiaryContainer = 0xFFD0E4FF.toInt(),
            onTertiaryContainer = 0xFF001D35.toInt(),
            surface = 0xFFF4FBFB.toInt(),
            surfaceContainerLowest = 0xFFFFFFFF.toInt(),
            surfaceContainerLow = 0xFFEEF5F5.toInt(),
            surfaceContainer = 0xFFE8EFEF.toInt(),
            surfaceContainerHigh = 0xFFE2E9E9.toInt(),
            surfaceContainerHighest = 0xFFDCE3E3.toInt(),
            onSurface = 0xFF161D1D.toInt(),
            onSurfaceVariant = 0xFF3F4949.toInt(),
            outlineVariant = 0xFFBFC9C9.toInt(),
        ),
        dark = TonalSurfaceTokens(
            primary = 0xFF72D7D7.toInt(),
            onPrimary = 0xFF003737.toInt(),
            primaryContainer = 0xFF004F4F.toInt(),
            onPrimaryContainer = 0xFF91F4F4.toInt(),
            secondaryContainer = 0xFF324B4B.toInt(),
            onSecondaryContainer = 0xFFCCE8E7.toInt(),
            tertiaryContainer = 0xFF304963.toInt(),
            onTertiaryContainer = 0xFFD0E4FF.toInt(),
            surface = 0xFF0E1515.toInt(),
            surfaceContainerLowest = 0xFF091010.toInt(),
            surfaceContainerLow = 0xFF161D1D.toInt(),
            surfaceContainer = 0xFF1A2121.toInt(),
            surfaceContainerHigh = 0xFF252B2B.toInt(),
            surfaceContainerHighest = 0xFF2F3636.toInt(),
            onSurface = 0xFFDDE4E4.toInt(),
            onSurfaceVariant = 0xFFBFC9C9.toInt(),
            outlineVariant = 0xFF3F4949.toInt(),
        ),
    )

    /** Always-dark Private Mode Obsidian-Violet token set (overrides light/dark & workspace palette). */
    val OBSIDIAN_VIOLET_PRIVATE: TonalSurfaceTokens = TonalSurfaceTokens(
        primary = 0xFFD8B8FF.toInt(),
        onPrimary = 0xFF2D0C57.toInt(),
        primaryContainer = 0xFF452670.toInt(),
        onPrimaryContainer = 0xFFF2E2FF.toInt(),
        secondaryContainer = 0xFF34294A.toInt(),
        onSecondaryContainer = 0xFFE6D8FA.toInt(),
        tertiaryContainer = 0xFF552A4A.toInt(),
        onTertiaryContainer = 0xFFFFD6F1.toInt(),
        surface = 0xFF161122.toInt(),
        surfaceContainerLowest = 0xFF100C1A.toInt(),
        surfaceContainerLow = 0xFF1D172B.toInt(),
        surfaceContainer = 0xFF231C34.toInt(),
        surfaceContainerHigh = 0xFF261E38.toInt(),
        surfaceContainerHighest = 0xFF322848.toInt(),
        onSurface = 0xFFEFE8FA.toInt(),
        onSurfaceVariant = 0xFFC5B8DC.toInt(),
        outlineVariant = 0xFF4B3E66.toInt(),
    )

    val CURATED_PALETTES: List<ExpressivePalette> = listOf(
        INDIGO_BLOOM,
        TERRACOTTA_CORAL,
        EMERALD_MOSS,
        AMBER_CITRUS,
        ROSE_BERRY,
        OCEAN_TEAL,
    )

    private val PALETTES_BY_KEY: Map<String, ExpressivePalette> =
        CURATED_PALETTES.associateBy { it.key }

    /** Preset row: inherited system theme plus the 6 curated V4 palettes. */
    val PRESETS: List<String> = listOf(THEME_SYSTEM) + CURATED_PALETTES.map { it.key }

    /** Accessible preset labels aligned 1:1 with [PRESETS]. */
    val PRESET_LABELS: List<String> = listOf("System theme") + CURATED_PALETTES.map { it.label }

    /** Look up curated V4 palette by `#RRGGBB` key (case-insensitive), or null if not curated. */
    fun paletteFor(theme: String?): ExpressivePalette? =
        normalizeHex(theme)?.let { PALETTES_BY_KEY[it] }

    /** Human-readable preset label for `system` or any curated V4 palette; null for custom/invalid. */
    fun presetLabel(theme: String?): String? {
        if (isSystemTheme(theme)) return "System theme"
        return paletteFor(theme)?.label
    }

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

    /** Parse `tri:#RRGGBB,#RRGGBB,#RRGGBB` into normalized uppercase [TriColorSpec], or null. */
    fun parseTriColor(raw: String?): TriColorSpec? {
        val trimmed = raw?.trim().orEmpty()
        if (!trimmed.startsWith(TRI_COLOR_PREFIX, ignoreCase = true)) return null
        val parts = trimmed.substring(TRI_COLOR_PREFIX.length).split(",")
        if (parts.size != 3) return null
        val p = normalizeHex(parts[0]) ?: return null
        val s = normalizeHex(parts[1]) ?: return null
        val t = normalizeHex(parts[2]) ?: return null
        return TriColorSpec(primaryHex = p, secondaryHex = s, tertiaryHex = t)
    }

    /** Format three validated `#RRGGBB` hex seeds into `tri:#RRGGBB,#RRGGBB,#RRGGBB`. */
    fun formatTriColor(primaryHex: String, secondaryHex: String, tertiaryHex: String): String {
        val p = normalizeHex(primaryHex) ?: SIGNATURE_LIGHT_PRIMARY_HEX
        val s = normalizeHex(secondaryHex) ?: p
        val t = normalizeHex(tertiaryHex) ?: p
        return "$TRI_COLOR_PREFIX$p,$s,$t"
    }

    fun isTriColor(raw: String?): Boolean = parseTriColor(raw) != null

    /** True for `system`, single `#RRGGBB`, or `tri:#RRGGBB,#RRGGBB,#RRGGBB`. */
    fun isValidTheme(raw: String?): Boolean =
        isSystemTheme(raw) || isValidHex(raw) || isTriColor(raw)

    /**
     * Resolve any theme token (`system`, curated preset, legacy `#RRGGBB`, or
     * `tri:...`) into an editable 3-layer [TriColorSpec] so users can immediately
     * customize individual Primary / Secondary / Tertiary slices in the HCT picker.
     */
    fun toTriColorSpec(theme: String?): TriColorSpec {
        parseTriColor(theme)?.let { return it }
        paletteFor(theme)?.let { palette ->
            return TriColorSpec(
                primaryHex = argbToHex(palette.light.primary),
                secondaryHex = argbToHex(palette.light.secondaryContainer),
                tertiaryHex = argbToHex(palette.light.tertiaryContainer),
            )
        }
        val seedArgb = parseHexToArgb(theme) ?: parseHexToArgb(SIGNATURE_LIGHT_PRIMARY_HEX)!!
        val harmonized = HctColorEngine.harmonizeFromSeed(seedArgb)
        return TriColorSpec(
            primaryHex = argbToHex(harmonized.primaryArgb),
            secondaryHex = argbToHex(harmonized.secondaryArgb),
            tertiaryHex = argbToHex(harmonized.tertiaryArgb),
        )
    }

    /**
     * Iconic Pixel-style 3-slice swatch colors for any theme token:
     * - top half: Primary accent
     * - bottom-left: Secondary container/accent
     * - bottom-right: Tertiary expressive accent
     */
    fun swatchSlices(theme: String?, isDark: Boolean): TriSliceColors {
        val tokens = deriveTonalTokens(theme = theme, isPrivate = false, isDark = isDark)
        return TriSliceColors(
            primarySlice = tokens.primary,
            secondarySlice = if (isDark) tokens.secondaryContainer else tokens.secondaryContainer,
            tertiarySlice = if (isDark) tokens.tertiary else tokens.tertiaryContainer,
        )
    }

    /** `system` for inherited/blank, uppercase hex or `tri:...` for valid tints, `system` fallback otherwise. */
    fun sanitizeTheme(raw: String?): String {
        if (isSystemTheme(raw)) return THEME_SYSTEM
        parseTriColor(raw)?.let { return it.encode() }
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

    private fun accessibleOnColor(preferred: Int, background: Int): Int =
        if (calculateContrast(preferred, background) >= MIN_BODY_CONTRAST) {
            preferred
        } else {
            bestOnColor(background)
        }

    /**
     * Resolve the full 17-role opaque [TonalSurfaceTokens] for a workspace:
     * - [isPrivate] = true always returns [OBSIDIAN_VIOLET_PRIVATE] regardless of
     *   [theme] or [isDark].
     * - `system`/blank/invalid inputs resolve to [INDIGO_BLOOM] light or dark.
     * - Curated 6 hex keys resolve to their exact V4 light or dark tokens.
     * - Arbitrary valid `#RRGGBB` seeds tint the neutral 5-step surface ladder
     *   by 3–8% toward the seed while keeping the primary/container contrast
     *   derivation aligned with [deriveSurfaces].
     */
    fun deriveTonalTokens(
        theme: String?,
        isPrivate: Boolean,
        isDark: Boolean,
    ): TonalSurfaceTokens {
        if (isPrivate) return OBSIDIAN_VIOLET_PRIVATE
        if (isSystemTheme(theme)) {
            return if (isDark) INDIGO_BLOOM.dark else INDIGO_BLOOM.light
        }
        parseTriColor(theme)?.let { tri ->
            val p = parseHexToArgb(tri.primaryHex) ?: parseHexToArgb(SIGNATURE_LIGHT_PRIMARY_HEX)!!
            val s = parseHexToArgb(tri.secondaryHex) ?: p
            val t = parseHexToArgb(tri.tertiaryHex) ?: p
            return HctColorEngine.deriveTriColorTokens(
                primarySeedArgb = p,
                secondarySeedArgb = s,
                tertiarySeedArgb = t,
                isDark = isDark,
            )
        }
        paletteFor(theme)?.let { palette ->
            return if (isDark) palette.dark else palette.light
        }
        val seed = parseHexToArgb(theme)
            ?: return if (isDark) INDIGO_BLOOM.dark else INDIGO_BLOOM.light

        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        if (isDark) {
            val primary = mix(seed, white, 0.5)
            val onPrimary = bestOnColor(primary)
            val primaryContainer = mix(seed, 0xFF14111D.toInt(), 0.6)
            val onPrimaryContainer = mix(seed, white, 0.85)
            val secondaryContainer = mix(0xFF383745.toInt(), seed, 0.14)
            val onSecondaryContainer = accessibleOnColor(
                mix(0xFFE6E3F4.toInt(), seed, 0.08),
                secondaryContainer,
            )
            val tertiaryContainer = mix(0xFF4D3849.toInt(), seed, 0.14)
            val onTertiaryContainer = accessibleOnColor(
                mix(0xFFF6E2F0.toInt(), seed, 0.08),
                tertiaryContainer,
            )
            val surfaceContainerLowest = mix(0xFF0E0E14.toInt(), seed, 0.03)
            val surface = mix(0xFF13131A.toInt(), seed, 0.04)
            val surfaceContainerLow = mix(0xFF1B1B22.toInt(), seed, 0.05)
            val surfaceContainer = mix(0xFF202028.toInt(), seed, 0.06)
            val surfaceContainerHigh = mix(0xFF2A2932.toInt(), seed, 0.07)
            val surfaceContainerHighest = mix(0xFF35343E.toInt(), seed, 0.08)
            val onSurface = accessibleOnColor(
                mix(0xFFE4E1EC.toInt(), seed, 0.05),
                surfaceContainerHighest,
            )
            val onSurfaceVariant = accessibleOnColor(
                mix(0xFFC7C5D3.toInt(), seed, 0.06),
                surfaceContainerHighest,
            )
            val outlineVariant = mix(0xFF464652.toInt(), seed, 0.08)
            return TonalSurfaceTokens(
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
            )
        } else {
            val primary = mix(seed, black, 0.35)
            val onPrimary = bestOnColor(primary)
            val primaryContainer = mix(seed, white, 0.88)
            val onPrimaryContainer = mix(seed, black, 0.8)
            val secondaryContainer = mix(0xFFE6E3F0.toInt(), seed, 0.14)
            val onSecondaryContainer = accessibleOnColor(
                mix(0xFF1A182D.toInt(), seed, 0.10),
                secondaryContainer,
            )
            val tertiaryContainer = mix(0xFFEDE2EE.toInt(), seed, 0.16)
            val onTertiaryContainer = accessibleOnColor(
                mix(0xFF2B1525.toInt(), seed, 0.10),
                tertiaryContainer,
            )
            val surfaceContainerLowest = mix(0xFFFFFFFF.toInt(), seed, 0.03)
            val surface = mix(0xFFFAF8FC.toInt(), seed, 0.03)
            val surfaceContainerLow = mix(0xFFF4F2F8.toInt(), seed, 0.04)
            val surfaceContainer = mix(0xFFEEEBF4.toInt(), seed, 0.05)
            val surfaceContainerHigh = mix(0xFFE8E5F0.toInt(), seed, 0.06)
            val surfaceContainerHighest = mix(0xFFE2DFEC.toInt(), seed, 0.08)
            val onSurface = accessibleOnColor(
                mix(0xFF1B1B22.toInt(), seed, 0.05),
                surfaceContainerHighest,
            )
            val onSurfaceVariant = accessibleOnColor(
                mix(0xFF464652.toInt(), seed, 0.06),
                surfaceContainerHighest,
            )
            val outlineVariant = mix(0xFFC7C5D3.toInt(), seed, 0.08)
            return TonalSurfaceTokens(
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
            )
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
     * Primary/container contrast measurement aligned with [deriveTonalTokens].
     * Ratios: body = on-container on container (>= 4.5:1), large = primary on
     * container (>= 3:1).
     */
    fun deriveSurfaces(theme: String?, isDark: Boolean): DerivedSurfaces {
        val tokens = deriveTonalTokens(theme = theme, isPrivate = false, isDark = isDark)
        val body = calculateContrast(tokens.onPrimaryContainer, tokens.primaryContainer)
        val large = calculateContrast(tokens.primary, tokens.primaryContainer)
        return DerivedSurfaces(
            primary = tokens.primary,
            onPrimary = tokens.onPrimary,
            container = tokens.primaryContainer,
            onContainer = tokens.onPrimaryContainer,
            bodyRatio = body,
            largeRatio = large,
            passes = body >= MIN_BODY_CONTRAST && large >= MIN_LARGE_CONTRAST,
            isDark = isDark,
        )
    }

    fun passesGate(theme: String?, isDark: Boolean): Boolean =
        deriveSurfaces(theme, isDark).passes

    /**
     * Auto-Fix to an accessible tone: no-op for `system`; for hex seeds,
     * shifts toward black or white until both the light and dark derived pairs
     * pass, then returns the first passing `#RRGGBB`.
     */
    fun autoFixToAccessibleTone(seedHex: String?): String {
        if (isSystemTheme(seedHex)) return THEME_SYSTEM
        parseTriColor(seedHex)?.let { tri ->
            val encoded = tri.encode()
            if (passesGate(encoded, false) && passesGate(encoded, true)) return encoded
            val fixedPrimary = autoFixToAccessibleTone(tri.primaryHex)
            return formatTriColor(fixedPrimary, tri.secondaryHex, tri.tertiaryHex)
        }
        val normalized = normalizeHex(seedHex)
        if (normalized != null && passesGate(normalized, false) && passesGate(normalized, true)) {
            return normalized
        }
        val seed = parseHexToArgb(normalized) ?: parseHexToArgb(SIGNATURE_LIGHT_PRIMARY_HEX)!!
        for (step in 0..20) {
            val t = step / 20.0
            val lightCandidate = mix(seed, 0xFF000000.toInt(), t * 0.6)
            val lightHex = argbToHex(lightCandidate)
            if (deriveSurfaces(lightHex, false).passes && deriveSurfaces(lightHex, true).passes) {
                return lightHex
            }
            val darkCandidate = mix(seed, 0xFFFFFFFF.toInt(), t * 0.6)
            val darkHex = argbToHex(darkCandidate)
            if (deriveSurfaces(darkHex, false).passes && deriveSurfaces(darkHex, true).passes) {
                return darkHex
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
        return SIGNATURE_LIGHT_PRIMARY_HEX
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
