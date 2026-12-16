package com.flowlynx.browser.ime

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession

/**
 * Marks text input started inside [content] as non-personalized while [enabled],
 * which switches supporting keyboards (Gboard, SwiftKey, etc.) into their
 * private/incognito keyboard mode via
 * [EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING].
 *
 * Compose's KeyboardOptions does not expose raw EditorInfo flags, so this
 * intercepts the platform text-input session and ORs the flag into the
 * outgoing EditorInfo before the input method binds.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PrivateKeyboardGuard(
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    InterceptPlatformTextInput(PrivateImeInterceptor, content)
}

@OptIn(ExperimentalComposeUiApi::class)
private object PrivateImeInterceptor : PlatformTextInputInterceptor {
    override suspend fun interceptStartInputMethod(
        request: PlatformTextInputMethodRequest,
        nextSession: PlatformTextInputSession,
    ): Nothing = nextSession.startInputMethod(PrivateImeRequest(request))
}

@OptIn(ExperimentalComposeUiApi::class)
private class PrivateImeRequest(
    private val delegate: PlatformTextInputMethodRequest,
) : PlatformTextInputMethodRequest {
    override fun createInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        val connection = delegate.createInputConnection(outAttrs)
        outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        return connection
    }
}
