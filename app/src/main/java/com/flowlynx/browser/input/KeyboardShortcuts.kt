package com.flowlynx.browser.input

/**
 * Pure-JVM hardware keyboard shortcut resolver for GoogleBooks, Chromebooks,
 * and Android tablets with external keyboards (PR 3).
 *
 * Uses raw Android `KeyEvent.KEYCODE_*` numeric constants so every combo is
 * deterministically unit-tested on the JVM without Robolectric.
 */
object KeyboardShortcuts {

    // Stable Android KeyEvent.KEYCODE_* integer values
    const val KEYCODE_0 = 7
    const val KEYCODE_1 = 8
    const val KEYCODE_2 = 9
    const val KEYCODE_3 = 10
    const val KEYCODE_4 = 11
    const val KEYCODE_5 = 12
    const val KEYCODE_6 = 13
    const val KEYCODE_7 = 14
    const val KEYCODE_8 = 15
    const val KEYCODE_9 = 16
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_B = 30
    const val KEYCODE_D = 32
    const val KEYCODE_H = 36
    const val KEYCODE_L = 40
    const val KEYCODE_N = 42
    const val KEYCODE_P = 44
    const val KEYCODE_R = 46
    const val KEYCODE_S = 47
    const val KEYCODE_T = 48
    const val KEYCODE_V = 50
    const val KEYCODE_W = 51
    const val KEYCODE_TAB = 61
    const val KEYCODE_LEFT_BRACKET = 71
    const val KEYCODE_RIGHT_BRACKET = 72
    const val KEYCODE_PAGE_UP = 92
    const val KEYCODE_PAGE_DOWN = 93
    const val KEYCODE_ESCAPE = 111
    const val KEYCODE_F5 = 135
    const val KEYCODE_F6 = 136

    sealed class BrowserShortcut {
        data object NewTab : BrowserShortcut()
        data object NewPrivateTab : BrowserShortcut()
        data object CloseTab : BrowserShortcut()
        data object FocusUrlBar : BrowserShortcut()
        data object Reload : BrowserShortcut()
        data object GoBack : BrowserShortcut()
        data object GoForward : BrowserShortcut()
        data object NextTab : BrowserShortcut()
        data object PreviousTab : BrowserShortcut()
        data class SelectTabByNumber(val number: Int) : BrowserShortcut()
        data object ToggleZenSidebar : BrowserShortcut()
        data object OpenSplitView : BrowserShortcut()
        data object OpenHistory : BrowserShortcut()
        data object Escape : BrowserShortcut()
    }

    /**
     * Resolve a hardware key press into a browser-level shortcut, or null when
     * the event belongs to normal text entry / web content.
     *
     * Accepts either `Ctrl` (Windows/Linux/ChromeOS) or `Meta` (Cmd on Mac/ChromeOS
     * keyboards) as the primary browser modifier.
     */
    fun resolve(
        keyCode: Int,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        meta: Boolean = false,
    ): BrowserShortcut? {
        val primary = ctrl || meta

        // Function & Escape keys (no Ctrl/Alt/Meta required)
        if (!primary && !alt && !shift) {
            return when (keyCode) {
                KEYCODE_F5 -> BrowserShortcut.Reload
                KEYCODE_F6 -> BrowserShortcut.FocusUrlBar
                KEYCODE_ESCAPE -> BrowserShortcut.Escape
                else -> null
            }
        }

        // Alt-based navigation & address bar shortcuts (standard Chrome/Firefox/Edge)
        if (alt && !primary && !shift) {
            return when (keyCode) {
                KEYCODE_DPAD_LEFT -> BrowserShortcut.GoBack
                KEYCODE_DPAD_RIGHT -> BrowserShortcut.GoForward
                KEYCODE_D -> BrowserShortcut.FocusUrlBar
                else -> null
            }
        }

        if (!primary || alt) return null

        // Primary + Shift combinations
        if (shift) {
            return when (keyCode) {
                KEYCODE_N, KEYCODE_P -> BrowserShortcut.NewPrivateTab
                KEYCODE_TAB -> BrowserShortcut.PreviousTab
                KEYCODE_S -> BrowserShortcut.ToggleZenSidebar
                KEYCODE_V -> BrowserShortcut.OpenSplitView
                KEYCODE_R -> BrowserShortcut.Reload
                else -> null
            }
        }

        // Primary (Ctrl / Meta) without Shift/Alt
        return when (keyCode) {
            KEYCODE_T -> BrowserShortcut.NewTab
            KEYCODE_W -> BrowserShortcut.CloseTab
            KEYCODE_L -> BrowserShortcut.FocusUrlBar
            KEYCODE_R -> BrowserShortcut.Reload
            KEYCODE_H -> BrowserShortcut.OpenHistory
            KEYCODE_B -> BrowserShortcut.ToggleZenSidebar
            KEYCODE_TAB, KEYCODE_PAGE_DOWN -> BrowserShortcut.NextTab
            KEYCODE_PAGE_UP -> BrowserShortcut.PreviousTab
            KEYCODE_LEFT_BRACKET -> BrowserShortcut.GoBack
            KEYCODE_RIGHT_BRACKET -> BrowserShortcut.GoForward
            in KEYCODE_1..KEYCODE_9 -> BrowserShortcut.SelectTabByNumber(keyCode - KEYCODE_0)
            else -> null
        }
    }

    /**
     * Map `Ctrl+1..8` to visible tab index `0..7` (if present), and `Ctrl+9` to
     * the last visible tab (matching Chrome, Firefox, and Zen Browser).
     */
    fun resolveTabIndexForNumber(number: Int, visibleCount: Int): Int? {
        if (visibleCount <= 0) return null
        return when (number) {
            in 1..8 -> (number - 1).takeIf { it < visibleCount }
            9 -> visibleCount - 1
            else -> null
        }
    }
}
