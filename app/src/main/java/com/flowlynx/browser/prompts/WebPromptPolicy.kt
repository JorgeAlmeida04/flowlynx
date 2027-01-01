package com.flowlynx.browser.prompts

import com.flowlynx.browser.storage.ExternalIntentRouting

/**
 * Pure-JVM policy for GeckoSession web prompts (Web Share API `navigator.share`,
 * JS alert/confirm/prompt, `<select>` choices, before-unload, repost confirmation).
 *
 * Kept free of Android/Gecko imports so payload sanitization, URL scheme checks,
 * and choice flattening stay deterministically unit-tested. Never logs user text
 * or URLs.
 */
object WebPromptPolicy {

    const val MAX_TITLE_CHARS = 200
    const val MAX_TEXT_CHARS = 4000
    const val MAX_PROMPT_MESSAGE_CHARS = 2000

    /**
     * Sanitized Web Share payload ready for Android's `Intent.ACTION_SEND`.
     * [safeUri] is always validated `http(s)` (or null if absent/rejected).
     */
    data class SharePayload(
        val subject: String?,
        val textBody: String,
        val safeUri: String?,
    )

    /** Pure representation of a GeckoView `<select>` / choice prompt option. */
    data class ChoiceEntry(
        val id: String,
        val label: String,
        val selected: Boolean = false,
        val disabled: Boolean = false,
        val separator: Boolean = false,
        val isGroupHeader: Boolean = false,
        val children: List<ChoiceEntry> = emptyList(),
    )

    /** Flattened selectable item for native single/multi choice dialogs. */
    data class FlatChoice(
        val id: String,
        val label: String,
        val selected: Boolean,
        val disabled: Boolean,
    )

    /**
     * Build a safe Android share payload from a Web Share API request
     * (`navigator.share({ title, text, url })`).
     *
     * - Allows only valid `http://` or `https://` URLs (query parameters such as
     *   YouTube `?v=...` are preserved, while `javascript:`, `file:`, `content:`,
     *   `intent:`, `data:`, and embedded-userinfo URLs are stripped).
     * - Deduplicates URL when `text` already contains it.
     * - Returns `null` when nothing safe/non-blank remains to share.
     */
    fun buildSharePayload(
        rawTitle: String?,
        rawText: String?,
        rawUri: String?,
    ): SharePayload? {
        val subject = sanitizeSingleLine(rawTitle, MAX_TITLE_CHARS)
        val text = sanitizeMultiline(rawText, MAX_TEXT_CHARS)
        val safeUri = ExternalIntentRouting.validateExternalUrl(rawUri)

        val body = when {
            text != null && safeUri != null -> {
                if (text.contains(safeUri)) text else "$text\n$safeUri"
            }
            safeUri != null -> safeUri
            text != null -> text
            subject != null -> subject
            else -> return null
        }

        val finalSubject = subject?.takeUnless { it == body }
        return SharePayload(
            subject = finalSubject,
            textBody = body,
            safeUri = safeUri,
        )
    }

    /** Clean single-line prompt title (strips control chars, collapses spaces). */
    fun sanitizeSingleLine(raw: String?, maxChars: Int = MAX_TITLE_CHARS): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = buildString(raw.length) {
            var lastSpace = false
            for (ch in raw) {
                if (ch.isISOControl() || ch.isWhitespace()) {
                    if (!lastSpace && isNotEmpty()) {
                        append(' ')
                        lastSpace = true
                    }
                } else {
                    append(ch)
                    lastSpace = false
                }
            }
        }.trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars - 1).trimEnd() + "\u2026"
    }

    /** Clean multiline message/share text (preserves newlines, strips unsafe control chars). */
    fun sanitizeMultiline(raw: String?, maxChars: Int = MAX_PROMPT_MESSAGE_CHARS): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = buildString(raw.length) {
            for (ch in raw) {
                when {
                    ch == '\n' || ch == '\t' -> append(ch)
                    ch == '\r' -> Unit
                    ch.isISOControl() -> Unit
                    else -> append(ch)
                }
            }
        }.trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars - 1).trimEnd() + "\u2026"
    }

    /**
     * Flatten nested `<optgroup>` / choice trees into selectable items,
     * prefixing child labels with their group name when present and skipping
     * decorative separators.
     */
    fun flattenChoices(entries: List<ChoiceEntry>): List<FlatChoice> {
        val out = mutableListOf<FlatChoice>()
        fun walk(items: List<ChoiceEntry>, groupPrefix: String?) {
            for (entry in items) {
                if (entry.separator) continue
                val cleanLabel = sanitizeSingleLine(entry.label, MAX_TITLE_CHARS) ?: ""
                if (entry.children.isNotEmpty()) {
                    val nextPrefix = cleanLabel.takeIf { it.isNotEmpty() } ?: groupPrefix
                    walk(entry.children, nextPrefix)
                } else if (!entry.isGroupHeader && entry.id.isNotEmpty()) {
                    val display = if (groupPrefix != null && cleanLabel.isNotEmpty()) {
                        "$groupPrefix — $cleanLabel"
                    } else {
                        cleanLabel.ifEmpty { entry.id }
                    }
                    out.add(
                        FlatChoice(
                            id = entry.id,
                            label = display,
                            selected = entry.selected,
                            disabled = entry.disabled,
                        ),
                    )
                }
            }
        }
        walk(entries, null)
        return out
    }
}
