package com.flowlynx.browser.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardShortcutsTest {

    @Test
    fun `resolves standard desktop browser shortcuts for Ctrl and Meta`() {
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.NewTab,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_T, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.NewTab,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_T, meta = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.NewPrivateTab,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_N, ctrl = true, shift = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.NewPrivateTab,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_P, ctrl = true, shift = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.CloseTab,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_W, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.FocusUrlBar,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_L, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.FocusUrlBar,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_D, alt = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.FocusUrlBar,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_F6),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.Reload,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_R, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.Reload,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_F5),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.GoBack,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_DPAD_LEFT, alt = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.GoForward,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_DPAD_RIGHT, alt = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.NextTab,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_TAB, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.PreviousTab,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_TAB, ctrl = true, shift = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.ToggleZenSidebar,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_B, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.ToggleZenSidebar,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_S, ctrl = true, shift = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.OpenHistory,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_H, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.Escape,
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_ESCAPE),
        )
    }

    @Test
    fun `Ctrl+1 through Ctrl+9 resolve numbered tabs and Ctrl+9 jumps to last tab`() {
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.SelectTabByNumber(1),
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_1, ctrl = true),
        )
        assertEquals(
            KeyboardShortcuts.BrowserShortcut.SelectTabByNumber(9),
            KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_9, ctrl = true),
        )
        assertEquals(0, KeyboardShortcuts.resolveTabIndexForNumber(1, visibleCount = 4))
        assertEquals(3, KeyboardShortcuts.resolveTabIndexForNumber(4, visibleCount = 4))
        assertNull(KeyboardShortcuts.resolveTabIndexForNumber(5, visibleCount = 4))
        assertEquals(3, KeyboardShortcuts.resolveTabIndexForNumber(9, visibleCount = 4))
        assertNull(KeyboardShortcuts.resolveTabIndexForNumber(1, visibleCount = 0))
    }

    @Test
    fun `unmodified typing keys do not trigger browser shortcuts`() {
        assertNull(KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_T))
        assertNull(KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_L))
        assertNull(KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_W))
        assertNull(KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_1))
        assertNull(KeyboardShortcuts.resolve(KeyboardShortcuts.KEYCODE_DPAD_LEFT))
    }
}
