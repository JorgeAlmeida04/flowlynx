package com.flowlynx.browser.workspaces

/**
 * Pure-JVM authority for v1.4.0 expanded built-in Material Rounded workspace
 * vector icons and lightweight custom UTF-8 emoji workspace icons.
 *
 * - Built-in vectors use either the 10 legacy short tokens (`♥`, `💼`, `🔬`,
 *   `💻`, `🏠`, `🚀`, `🎓`, `🛒`, `🎵`, `✨`) or `vec:<key>` tokens.
 * - Custom emoji icons use `emoji:<glyph>` (or any non-legacy single Unicode
 *   emoji glyph) with zero bitmap/gallery image storage overhead and clean
 *   UTF-8 serialization for JSON backup.
 * - Private workspaces always render the lock shield icon regardless of token.
 */
object WorkspaceIconPolicy {

    const val VECTOR_PREFIX: String = "vec:"
    const val CUSTOM_EMOJI_PREFIX: String = "emoji:"

    enum class IconCategory(val label: String) {
        ALL("All"),
        WORK_DEV("Work & Dev"),
        STUDY_READ("Study & Read"),
        MEDIA_FUN("Media & Fun"),
        LIFE_TRAVEL("Life & Travel"),
    }

    data class VectorCatalogEntry(
        val key: String,
        val label: String,
        val category: IconCategory,
    )

    val VECTOR_CATALOG: List<VectorCatalogEntry> = listOf(
        // Work & Dev
        VectorCatalogEntry("💼", "Work", IconCategory.WORK_DEV),
        VectorCatalogEntry("💻", "Dev", IconCategory.WORK_DEV),
        VectorCatalogEntry("🚀", "Launch", IconCategory.WORK_DEV),
        VectorCatalogEntry("vec:folder", "Projects", IconCategory.WORK_DEV),
        VectorCatalogEntry("vec:checklist", "Tasks", IconCategory.WORK_DEV),
        VectorCatalogEntry("vec:palette", "Design", IconCategory.WORK_DEV),
        // Study & Read
        VectorCatalogEntry("🎓", "Study", IconCategory.STUDY_READ),
        VectorCatalogEntry("🔬", "Research", IconCategory.STUDY_READ),
        VectorCatalogEntry("vec:book", "Reading", IconCategory.STUDY_READ),
        VectorCatalogEntry("vec:globe", "News", IconCategory.STUDY_READ),
        VectorCatalogEntry("vec:star", "Favorites", IconCategory.STUDY_READ),
        // Media & Fun
        VectorCatalogEntry("🎵", "Music", IconCategory.MEDIA_FUN),
        VectorCatalogEntry("vec:video", "Media", IconCategory.MEDIA_FUN),
        VectorCatalogEntry("vec:gaming", "Gaming", IconCategory.MEDIA_FUN),
        VectorCatalogEntry("✨", "Focus", IconCategory.MEDIA_FUN),
        VectorCatalogEntry("vec:bolt", "Quick", IconCategory.MEDIA_FUN),
        // Life & Travel
        VectorCatalogEntry("♥", "Personal", IconCategory.LIFE_TRAVEL),
        VectorCatalogEntry("🏠", "Home", IconCategory.LIFE_TRAVEL),
        VectorCatalogEntry("vec:travel", "Travel", IconCategory.LIFE_TRAVEL),
        VectorCatalogEntry("vec:finance", "Finance", IconCategory.LIFE_TRAVEL),
        VectorCatalogEntry("🛒", "Shopping", IconCategory.LIFE_TRAVEL),
        VectorCatalogEntry("vec:store", "Deals", IconCategory.LIFE_TRAVEL),
    )

    /** Curated lightweight UTF-8 emoji presets for one-tap custom emoji selection. */
    val CURATED_CUSTOM_EMOJIS: List<Pair<String, String>> = listOf(
        "🦊" to "Fox",
        "🎮" to "Gaming",
        "✈️" to "Travel",
        "💰" to "Finance",
        "📖" to "Reading",
        "☕" to "Coffee",
        "🎨" to "Art",
        "🎧" to "Audio",
        "🌿" to "Nature",
        "🔥" to "Hot",
        "🌙" to "Night",
        "🧠" to "Ideas",
        "📸" to "Photo",
        "🎬" to "Movies",
        "🍕" to "Food",
        "🎸" to "Guitar",
        "🛰️" to "Space",
        "💎" to "Gem",
        "🐾" to "Pets",
        "⚡" to "Spark",
        "🏆" to "Goals",
        "🧩" to "Puzzle",
        "🎯" to "Target",
        "🌸" to "Bloom",
    )

    private val BUILT_IN_VECTOR_KEYS_LOWER: Set<String> = buildSet {
        VECTOR_CATALOG.forEach { add(it.key.lowercase()) }
        // Legacy aliases recognized by FlowlynxIcons.workspaceIcon
        addAll(
            listOf(
                "favorite", "heart", "personal", "❤", "❤️",
                "work", "briefcase",
                "science", "research", "lab", "🧪",
                "code", "dev", "⌨️",
                "home", "🏡",
                "rocket",
                "school", "study", "📚",
                "shopping", "shop", "🛍️",
                "music", "media",
                "sparkles", "focus", "bolt",
                "explore", "globe", "🌐", "🧭",
                "folder", "📁", "📂",
            ),
        )
    }

    /** True when [raw] resolves to a built-in Material Rounded vector icon. */
    fun isBuiltInVectorKey(raw: String?): Boolean {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return true
        if (clean.startsWith(CUSTOM_EMOJI_PREFIX, ignoreCase = true)) return false
        return clean.lowercase() in BUILT_IN_VECTOR_KEYS_LOWER
    }

    /**
     * Validate a single Unicode emoji glyph (supports variation selectors and
     * skin-tone modifiers; rejects ASCII alphanumerics, whitespace, and
     * multi-emoji strings).
     */
    fun isValidSingleEmojiGlyph(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return false
        if (trimmed.length > 8) return false
        val kept = ArrayList<Int>()
        var i = 0
        while (i < trimmed.length) {
            val codePoint = Character.codePointAt(trimmed, i)
            if (codePoint != 0xFE0E && codePoint != 0xFE0F &&
                codePoint !in 0x1F3FB..0x1F3FF
            ) {
                kept.add(codePoint)
            }
            i += Character.charCount(codePoint)
        }
        if (kept.size != 1) return false
        val only = kept[0]
        if (only < 0x80 && only.toChar().isLetterOrDigit()) return false
        return true
    }

    /**
     * Validate any stored workspace icon token:
     * - blank (falls back to default vector),
     * - any registered built-in vector key (`vec:*` or legacy short keys),
     * - `emoji:<single-emoji>`,
     * - or a direct single Unicode emoji glyph.
     */
    fun isValidIconToken(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        if (trimmed.startsWith(VECTOR_PREFIX, ignoreCase = true)) {
            return trimmed.lowercase() in BUILT_IN_VECTOR_KEYS_LOWER
        }
        if (trimmed.startsWith(CUSTOM_EMOJI_PREFIX, ignoreCase = true)) {
            val glyph = trimmed.substring(CUSTOM_EMOJI_PREFIX.length)
            return isValidSingleEmojiGlyph(glyph)
        }
        return isValidSingleEmojiGlyph(trimmed)
    }

    /** Format a custom emoji glyph as `emoji:<glyph>`, or null if invalid. */
    fun formatCustomEmojiToken(glyph: String?): String? {
        val clean = glyph?.trim().orEmpty()
        val unwrapped = if (clean.startsWith(CUSTOM_EMOJI_PREFIX, ignoreCase = true)) {
            clean.substring(CUSTOM_EMOJI_PREFIX.length).trim()
        } else {
            clean
        }
        return if (isValidSingleEmojiGlyph(unwrapped)) "$CUSTOM_EMOJI_PREFIX$unwrapped" else null
    }

    /**
     * If [token] represents a custom UTF-8 emoji (either `emoji:<glyph>` or a
     * non-built-in single emoji glyph) and the workspace is not private, returns
     * the renderable emoji string; otherwise returns null (render built-in vector).
     */
    fun resolveCustomEmoji(token: String?, isPrivate: Boolean = false): String? {
        if (isPrivate) return null
        val trimmed = token?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith(CUSTOM_EMOJI_PREFIX, ignoreCase = true)) {
            val glyph = trimmed.substring(CUSTOM_EMOJI_PREFIX.length).trim()
            return glyph.takeIf { isValidSingleEmojiGlyph(it) }
        }
        if (trimmed.startsWith(VECTOR_PREFIX, ignoreCase = true)) return null
        if (trimmed.lowercase() in BUILT_IN_VECTOR_KEYS_LOWER) return null
        return trimmed.takeIf { isValidSingleEmojiGlyph(it) }
    }

    /** Sanitize any persisted icon token, falling back cleanly to `""` (default vector) if invalid. */
    fun sanitizeIconToken(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith(VECTOR_PREFIX, ignoreCase = true)) {
            val lower = trimmed.lowercase()
            return if (lower in BUILT_IN_VECTOR_KEYS_LOWER) lower else ""
        }
        if (trimmed.startsWith(CUSTOM_EMOJI_PREFIX, ignoreCase = true)) {
            return formatCustomEmojiToken(trimmed) ?: ""
        }
        return if (isValidSingleEmojiGlyph(trimmed)) trimmed else ""
    }

    /** Accessible fallback display prefix (empty for `vec:` keys so text labels stay clean). */
    fun textBadgeForToken(token: String?): String {
        val custom = resolveCustomEmoji(token, isPrivate = false)
        if (custom != null) return custom
        val clean = token?.trim().orEmpty()
        if (clean.isEmpty() || clean.startsWith(VECTOR_PREFIX, ignoreCase = true)) return "•"
        return clean
    }
}
