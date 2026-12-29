package com.flowlynx.browser.workspaces

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowlynx.ui.theme.FlowlynxIcons
import com.flowlynx.ui.theme.FlowlynxMonoStyle
import com.flowlynx.ui.theme.Flowlynx_Theme
import kotlin.math.roundToInt

/** Active editable layer inside the 3-color Material 3 HCT picker. */
enum class PaletteSliceRole(val label: String) {
    PRIMARY("Primary"),
    SECONDARY("Secondary"),
    TERTIARY("Tertiary"),
}

private val CURATED_HCT_SEED_HEXES: List<Pair<String, String>> = listOf(
    "#4B44D6" to "Indigo",
    "#B5461B" to "Terracotta",
    "#1F6D45" to "Emerald",
    "#8C5600" to "Amber",
    "#B4275B" to "Rose",
    "#006A6A" to "Teal",
    "#0061A4" to "Cobalt",
    "#7B2CBF" to "Violet",
    "#386A20" to "Forest",
    "#5E5E68" to "Slate",
)

/**
 * Iconic Pixel / Material 3 **3-slice circle swatch**:
 * - Top half: Primary
 * - Bottom-left quarter: Secondary
 * - Bottom-right quarter: Tertiary
 */
@Composable
fun TriColorSwatchCircle(
    primaryColor: Color,
    secondaryColor: Color,
    tertiaryColor: Color,
    selected: Boolean,
    contentDescriptionText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    checkColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    checkBgColor: Color = MaterialTheme.colorScheme.primaryContainer,
) {
    val ringColor = MaterialTheme.colorScheme.onSurface
    val dividerColor = MaterialTheme.colorScheme.surface
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (selected) Modifier.border(3.dp, ringColor, CircleShape)
                else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), CircleShape),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = contentDescriptionText
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(if (selected) 3.dp else 1.dp).clip(CircleShape)) {
            val d = this.size.minDimension
            val arcSize = Size(d, d)
            val topLeft = Offset((this.size.width - d) / 2f, (this.size.height - d) / 2f)
            // Top semicircle: Primary
            drawArc(
                color = primaryColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = topLeft,
                size = arcSize,
            )
            // Bottom-left quarter: Secondary
            drawArc(
                color = secondaryColor,
                startAngle = 90f,
                sweepAngle = 90f,
                useCenter = true,
                topLeft = topLeft,
                size = arcSize,
            )
            // Bottom-right quarter: Tertiary
            drawArc(
                color = tertiaryColor,
                startAngle = 0f,
                sweepAngle = 90f,
                useCenter = true,
                topLeft = topLeft,
                size = arcSize,
            )
            // Crisp Material You slice seams
            val stroke = 1.2.dp.toPx()
            drawLine(
                color = dividerColor.copy(alpha = 0.7f),
                start = Offset(topLeft.x, topLeft.y + d / 2f),
                end = Offset(topLeft.x + d, topLeft.y + d / 2f),
                strokeWidth = stroke,
            )
            drawLine(
                color = dividerColor.copy(alpha = 0.7f),
                start = Offset(topLeft.x + d / 2f, topLeft.y + d / 2f),
                end = Offset(topLeft.x + d / 2f, topLeft.y + d),
                strokeWidth = stroke,
            )
        }
        if (selected) {
            Surface(
                modifier = Modifier.size(22.dp),
                shape = CircleShape,
                color = checkBgColor,
                contentColor = checkColor,
                shadowElevation = 2.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = FlowlynxIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

/**
 * Resolves a preset (`system` or curated hex) into its live 3-slice Material 3
 * circle swatch (including Android 12+ System Wallpaper dynamic colors).
 */
@Composable
fun TriColorPresetSwatch(
    preset: String,
    label: String,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    val context = LocalContext.current
    val dynamicScheme = remember(preset, darkTheme, context) {
        if (WorkspaceTheme.isSystemTheme(preset) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            null
        }
    }
    val slices = remember(preset, darkTheme) {
        WorkspaceTheme.swatchSlices(preset, isDark = darkTheme)
    }
    val primaryColor = dynamicScheme?.primary ?: Color(slices.primarySlice)
    val secondaryColor = dynamicScheme?.secondaryContainer ?: Color(slices.secondarySlice)
    val tertiaryColor = dynamicScheme?.tertiaryContainer ?: Color(slices.tertiarySlice)
    val tokens = remember(preset, darkTheme) {
        WorkspaceTheme.deriveTonalTokens(preset, isPrivate = false, isDark = darkTheme)
    }
    val checkBg = dynamicScheme?.primaryContainer ?: Color(tokens.primaryContainer)
    val checkFg = dynamicScheme?.onPrimaryContainer ?: Color(tokens.onPrimaryContainer)

    TriColorSwatchCircle(
        primaryColor = primaryColor,
        secondaryColor = secondaryColor,
        tertiaryColor = tertiaryColor,
        selected = selected,
        contentDescriptionText = label,
        onClick = onClick,
        modifier = modifier,
        size = size,
        checkColor = checkFg,
        checkBgColor = checkBg,
    )
}

/**
 * Trailing custom palette slot at the end of the swatch grid:
 * - Shows the user's live custom 3-slice palette (checked when active) once customized
 * - Otherwise shows a clean palette circle to open the 3-Color HCT Studio directly
 */
@Composable
fun CustomPaletteSwatchSlot(
    customTheme: String?,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
) {
    if (customTheme != null) {
        TriColorPresetSwatch(
            preset = customTheme,
            label = if (WorkspaceTheme.isTriColor(customTheme)) "Custom 3-color" else "Custom palette",
            selected = selected,
            darkTheme = darkTheme,
            onClick = onClick,
            modifier = modifier,
            size = size,
        )
    } else {
        Surface(
            onClick = onClick,
            modifier = modifier
                .size(size)
                .semantics {
                    contentDescription = "Customize 3 colors"
                    this.selected = false
                },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = FlowlynxIcons.Palette,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * Interactive perceptual **HCT (Hue + Chroma)** 3-color Material 3 palette studio:
 * - Tap any of the 3 slices (Primary, Secondary, Tertiary) on the swatch wheel or chips
 * - Smooth perceptual Hue (0–360°) & Chroma (0–100) sliders with live gradient rails
 * - Quick curated seed dots + optional Hex input & copy
 * - One-tap Auto-harmonize from Primary
 * - Live Mini-Browser Preview toggleable between Light and Dark modes with WCAG pass readout
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HctTriColorPickerCard(
    currentTheme: String,
    workspaceName: String,
    workspaceIconToken: String,
    initialDarkPreview: Boolean,
    extraExpressiveRadii: Boolean,
    onThemeChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = remember(currentTheme) { WorkspaceTheme.toTriColorSpec(currentTheme) }
    var activeSlice by remember { mutableStateOf(PaletteSliceRole.PRIMARY) }
    var previewDark by remember { mutableStateOf(initialDarkPreview) }

    fun hexForSlice(targetSpec: WorkspaceTheme.TriColorSpec, role: PaletteSliceRole): String = when (role) {
        PaletteSliceRole.PRIMARY -> targetSpec.primaryHex
        PaletteSliceRole.SECONDARY -> targetSpec.secondaryHex
        PaletteSliceRole.TERTIARY -> targetSpec.tertiaryHex
    }

    val activeHex = hexForSlice(spec, activeSlice)
    val activeArgb = WorkspaceTheme.parseHexToArgb(activeHex) ?: 0xFF4B44D6.toInt()
    val studioTone = 48.0

    fun vibrancyPercentFromArgb(argb: Int): Pair<Double, Double> {
        val hct = HctColorEngine.fromArgb(argb)
        val maxC = HctColorEngine.maxChroma(hct.hue, studioTone).coerceAtLeast(1.0)
        val pct = ((hct.chroma / maxC) * 100.0).coerceIn(0.0, 100.0)
        return hct.hue to pct
    }

    val initialPair = remember { vibrancyPercentFromArgb(activeArgb) }
    var hue by remember { mutableDoubleStateOf(initialPair.first) }
    // Normalized vibrancy (0..100% of reachable sRGB chroma at this hue) so
    // the slider has zero gamut-clipped dead zone and never snaps backward.
    var vibrancyPct by remember { mutableDoubleStateOf(initialPair.second) }
    var hexDraft by remember { mutableStateOf(activeHex) }
    var hexError by remember { mutableStateOf<String?>(null) }

    // Remember the exact user-chosen (hue, vibrancyPct) per slice+hex so
    // dragging never fights quantization and switching Primary/Secondary/Tertiary
    // restores the exact thumb positions the user left behind.
    val rememberedSliceHct = remember { mutableStateMapOf<PaletteSliceRole, Triple<String, Double, Double>>() }
    var lastEmittedTheme by remember { mutableStateOf<String?>(null) }

    fun syncFromSlice(role: PaletteSliceRole, hex: String) {
        val cached = rememberedSliceHct[role]
        if (cached != null && cached.first.equals(hex, ignoreCase = true)) {
            hue = cached.second
            vibrancyPct = cached.third
        } else {
            val argb = WorkspaceTheme.parseHexToArgb(hex) ?: 0xFF4B44D6.toInt()
            val (parsedHue, parsedPct) = vibrancyPercentFromArgb(argb)
            hue = parsedHue
            vibrancyPct = parsedPct
            rememberedSliceHct[role] = Triple(hex.uppercase(), parsedHue, parsedPct)
        }
        hexDraft = hex
        hexError = null
    }

    fun selectSlice(role: PaletteSliceRole) {
        activeSlice = role
        lastEmittedTheme = null
        syncFromSlice(role, hexForSlice(spec, role))
    }

    // Sync sliders only when currentTheme changes externally (preset tap, Match,
    // or manual Hex entry) — never overwrite in-flight drags or block slice switches.
    LaunchedEffect(currentTheme) {
        val sanitizedCurrent = WorkspaceTheme.sanitizeTheme(currentTheme)
        if (lastEmittedTheme != null && lastEmittedTheme == sanitizedCurrent) {
            lastEmittedTheme = null
            return@LaunchedEffect
        }
        lastEmittedTheme = null
        PaletteSliceRole.entries.forEach { role ->
            val expectedHex = hexForSlice(spec, role)
            val cached = rememberedSliceHct[role]
            if (cached != null && !cached.first.equals(expectedHex, ignoreCase = true)) {
                rememberedSliceHct.remove(role)
            }
        }
        syncFromSlice(activeSlice, hexForSlice(spec, activeSlice))
    }

    fun emitSliceHex(nextHex: String, rememberCurrentSlider: Boolean = false) {
        val normalized = WorkspaceTheme.normalizeHex(nextHex) ?: return
        val nextTheme = when (activeSlice) {
            PaletteSliceRole.PRIMARY -> WorkspaceTheme.formatTriColor(normalized, spec.secondaryHex, spec.tertiaryHex)
            PaletteSliceRole.SECONDARY -> WorkspaceTheme.formatTriColor(spec.primaryHex, normalized, spec.tertiaryHex)
            PaletteSliceRole.TERTIARY -> WorkspaceTheme.formatTriColor(spec.primaryHex, spec.secondaryHex, normalized)
        }
        if (rememberCurrentSlider) {
            rememberedSliceHct[activeSlice] = Triple(normalized.uppercase(), hue, vibrancyPct)
            lastEmittedTheme = WorkspaceTheme.sanitizeTheme(nextTheme)
        } else {
            rememberedSliceHct.remove(activeSlice)
            lastEmittedTheme = null
        }
        onThemeChanged(nextTheme)
    }

    val previewThemeToken = WorkspaceTheme.formatTriColor(spec.primaryHex, spec.secondaryHex, spec.tertiaryHex)
    val previewSlices = remember(previewThemeToken, previewDark) {
        WorkspaceTheme.swatchSlices(previewThemeToken, isDark = previewDark)
    }
    val maxReachableChroma = remember(hue) { HctColorEngine.maxChroma(hue, studioTone) }
    val resolvedChroma = (vibrancyPct / 100.0) * maxReachableChroma
    val hueStops = remember {
        (0..360 step 20).map { deg -> Color(HctColorEngine.toArgb(deg.toDouble(), 72.0, 58.0)) }
    }
    val chromaStops = remember(hue, maxReachableChroma) {
        listOf(
            Color(HctColorEngine.toArgb(hue, 0.0, 54.0)),
            Color(HctColorEngine.toArgb(hue, maxReachableChroma * 0.35, 54.0)),
            Color(HctColorEngine.toArgb(hue, maxReachableChroma * 0.7, 54.0)),
            Color(HctColorEngine.toArgb(hue, maxReachableChroma, 54.0)),
        )
    }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hct-tricolor-picker-card"),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header + Interactive 3-slice Material You wheel + Auto-harmonize
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Interactive tappable 3-slice wheel (tap top / bottom-left / bottom-right!)
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        .pointerInput(spec) {
                            detectTapGestures { offset ->
                                val tapped = when {
                                    offset.y < size.height / 2f -> PaletteSliceRole.PRIMARY
                                    offset.x < size.width / 2f -> PaletteSliceRole.SECONDARY
                                    else -> PaletteSliceRole.TERTIARY
                                }
                                selectSlice(tapped)
                            }
                        }
                        .testTag("hct-interactive-wheel")
                        .semantics { contentDescription = "Interactive 3-color swatch wheel. Tap top for Primary, bottom left for Secondary, bottom right for Tertiary." },
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(3.dp).clip(CircleShape)) {
                        val d = size.minDimension
                        val arcSize = Size(d, d)
                        val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                        drawArc(Color(previewSlices.primarySlice), 180f, 180f, true, tl, arcSize)
                        drawArc(Color(previewSlices.secondarySlice), 90f, 90f, true, tl, arcSize)
                        drawArc(Color(previewSlices.tertiarySlice), 0f, 90f, true, tl, arcSize)
                        val seam = 2.dp.toPx()
                        drawLine(Color.White.copy(alpha = 0.7f), Offset(tl.x, tl.y + d / 2f), Offset(tl.x + d, tl.y + d / 2f), seam)
                        drawLine(Color.White.copy(alpha = 0.7f), Offset(tl.x + d / 2f, tl.y + d / 2f), Offset(tl.x + d / 2f, tl.y + d), seam)
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "3-Color HCT Studio",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Tap any slice to tune Hue & Chroma. Light and Dark tones stay WCAG-safe automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 3 Slice Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PaletteSliceRole.entries.forEach { role ->
                    val isPicked = activeSlice == role
                    val dotColor = when (role) {
                        PaletteSliceRole.PRIMARY -> Color(previewSlices.primarySlice)
                        PaletteSliceRole.SECONDARY -> Color(previewSlices.secondarySlice)
                        PaletteSliceRole.TERTIARY -> Color(previewSlices.tertiarySlice)
                    }
                    Surface(
                        onClick = { selectSlice(role) },
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("hct-slice-${role.name.lowercase()}")
                            .semantics { selected = isPicked },
                        shape = CircleShape,
                        color = if (isPicked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (isPicked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        border = if (isPicked) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape),
                            )
                            Text(
                                text = role.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Auto-harmonize from Primary seed
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${activeSlice.label} · $activeHex",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = {
                        rememberedSliceHct.clear()
                        lastEmittedTheme = null
                        val pArgb = WorkspaceTheme.parseHexToArgb(spec.primaryHex) ?: 0xFF4B44D6.toInt()
                        val harmonized = HctColorEngine.harmonizeFromSeed(pArgb)
                        onThemeChanged(
                            WorkspaceTheme.formatTriColor(
                                WorkspaceTheme.argbToHex(harmonized.primaryArgb),
                                WorkspaceTheme.argbToHex(harmonized.secondaryArgb),
                                WorkspaceTheme.argbToHex(harmonized.tertiaryArgb),
                            ),
                        )
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp).testTag("hct-auto-harmonize"),
                ) {
                    Icon(FlowlynxIcons.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Match",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // Perceptual HCT Hue slider (0..360°)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Hue", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${hue.roundToInt()}°", style = FlowlynxMonoStyle, color = MaterialTheme.colorScheme.onSurface)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(hueStops)),
                )
                Slider(
                    value = hue.toFloat().coerceIn(0f, 359f),
                    onValueChange = { nextHue ->
                        hue = nextHue.toDouble()
                        val nextMaxC = HctColorEngine.maxChroma(hue, studioTone)
                        val nextC = (vibrancyPct / 100.0) * nextMaxC
                        val nextArgb = HctColorEngine.toArgb(hue, nextC, studioTone)
                        val nextHex = WorkspaceTheme.argbToHex(nextArgb)
                        hexDraft = nextHex
                        hexError = null
                        emitSliceHex(nextHex, rememberCurrentSlider = true)
                    },
                    valueRange = 0f..359f,
                    modifier = Modifier.fillMaxWidth().testTag("hct-hue-slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = Color(HctColorEngine.toArgb(hue, resolvedChroma, 50.0)),
                        activeTrackColor = Color(HctColorEngine.toArgb(hue, resolvedChroma, 50.0)),
                    ),
                )
            }

            // Perceptual HCT Chroma (Vibrancy) slider normalized to 0..100% of reachable gamut
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Chroma (Vibrancy)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${vibrancyPct.roundToInt()}%", style = FlowlynxMonoStyle, color = MaterialTheme.colorScheme.onSurface)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(chromaStops)),
                )
                Slider(
                    value = vibrancyPct.toFloat().coerceIn(0f, 100f),
                    onValueChange = { nextPct ->
                        vibrancyPct = nextPct.toDouble()
                        val nextC = (vibrancyPct / 100.0) * maxReachableChroma
                        val nextArgb = HctColorEngine.toArgb(hue, nextC, studioTone)
                        val nextHex = WorkspaceTheme.argbToHex(nextArgb)
                        hexDraft = nextHex
                        hexError = null
                        emitSliceHex(nextHex, rememberCurrentSlider = true)
                    },
                    valueRange = 0f..100f,
                    modifier = Modifier.fillMaxWidth().testTag("hct-chroma-slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = Color(HctColorEngine.toArgb(hue, resolvedChroma, 50.0)),
                        activeTrackColor = Color(HctColorEngine.toArgb(hue, resolvedChroma, 50.0)),
                    ),
                )
            }

            // Quick curated seed dots
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CURATED_HCT_SEED_HEXES.forEach { (seedHex, seedName) ->
                    val seedArgb = WorkspaceTheme.parseHexToArgb(seedHex) ?: 0xFF4B44D6.toInt()
                    val isDotActive = activeHex.equals(seedHex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(seedArgb))
                            .border(
                                width = if (isDotActive) 2.5.dp else 1.dp,
                                color = if (isDotActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape,
                            )
                            .clickable(role = Role.Button) {
                                val (seedHue, seedPct) = vibrancyPercentFromArgb(seedArgb)
                                hue = seedHue
                                vibrancyPct = seedPct
                                hexDraft = seedHex
                                hexError = null
                                if (activeSlice == PaletteSliceRole.PRIMARY) {
                                    rememberedSliceHct.clear()
                                    rememberedSliceHct[PaletteSliceRole.PRIMARY] = Triple(seedHex.uppercase(), seedHue, seedPct)
                                    val harmonized = HctColorEngine.harmonizeFromSeed(seedArgb)
                                    val nextTheme = WorkspaceTheme.formatTriColor(
                                        seedHex,
                                        WorkspaceTheme.argbToHex(harmonized.secondaryArgb),
                                        WorkspaceTheme.argbToHex(harmonized.tertiaryArgb),
                                    )
                                    lastEmittedTheme = WorkspaceTheme.sanitizeTheme(nextTheme)
                                    onThemeChanged(nextTheme)
                                } else {
                                    emitSliceHex(seedHex, rememberCurrentSlider = true)
                                }
                            }
                            .semantics { contentDescription = "Seed $seedName" },
                    )
                }
            }

            // Optional Hex input + Copy button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = hexDraft,
                    onValueChange = { input ->
                        hexDraft = input
                        val normalized = WorkspaceTheme.normalizeHex(input)
                        if (normalized != null) {
                            hexError = null
                            emitSliceHex(normalized)
                        } else if (input.trim().length >= 7) {
                            hexError = "Use #RRGGBB"
                        } else {
                            hexError = null
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("hct-hex-input"),
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    label = { Text("${activeSlice.label} hex (#RRGGBB)") },
                    isError = hexError != null,
                    supportingText = hexError?.let { err -> { Text(err) } },
                )
                FilledTonalButton(
                    onClick = { clipboard.setText(AnnotatedString(activeHex)) },
                    shape = CircleShape,
                    modifier = Modifier.height(44.dp),
                ) {
                    Icon(FlowlynxIcons.ContentCopy, contentDescription = "Copy hex", modifier = Modifier.size(16.dp))
                }
            }

            // Live Mini-Browser Preview (Light / Dark toggle)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "LIVE PREVIEW",
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { previewDark = !previewDark },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("hct-preview-mode-toggle"),
                    ) {
                        Icon(
                            imageVector = if (previewDark) FlowlynxIcons.DarkMode else FlowlynxIcons.LightMode,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (previewDark) "Dark" else "Light",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                LiveMiniBrowserPreview(
                    themeToken = previewThemeToken,
                    workspaceName = workspaceName.ifBlank { "Workspace" },
                    workspaceIconToken = workspaceIconToken,
                    darkPreview = previewDark,
                    extraExpressiveRadii = extraExpressiveRadii,
                )
            }

            // Built-in WCAG contrast guardrail summary (both Light & Dark)
            Text(
                text = "Light ${WorkspaceTheme.statusLabel(previewThemeToken, false)} · Dark ${WorkspaceTheme.statusLabel(previewThemeToken, true)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("hct-contrast-readout"),
            )
        }
    }
}

@Composable
private fun LiveMiniBrowserPreview(
    themeToken: String,
    workspaceName: String,
    workspaceIconToken: String,
    darkPreview: Boolean,
    extraExpressiveRadii: Boolean,
) {
    Flowlynx_Theme(
        workspaceTheme = themeToken,
        isPrivate = false,
        darkTheme = darkPreview,
        dynamicColor = false,
        extraExpressiveRadii = extraExpressiveRadii,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("hct-mini-browser-preview"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Top workspace + active tab + tertiary badge strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            com.flowlynx.ui.theme.WorkspaceGlyph(
                                token = workspaceIconToken,
                                isPrivate = false,
                                size = 14.dp,
                            )
                            Text(
                                text = workspaceName,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = "3 tabs",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        Text(
                            text = "New",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                }
                // Simulated page surface card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.45f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.tertiary),
                        )
                    }
                }
                // Mini floating URL pill
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = FlowlynxIcons.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "flowlynx.app",
                            style = FlowlynxMonoStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Text(
                                text = "+",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                }
            }
        }
    }
}
