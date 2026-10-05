package com.flowlynx.browser.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.storage.AppPreferences

/**
 * Spec 6.1 search-provider surface: DuckDuckGo (default), Startpage, Google,
 * a SearXNG endpoint, plus one custom template.
 *
 * The dialog owns persistence: this row only edits a pending valid template
 * and reports it via [onPendingChange]. Invalid custom/SearXNG input shows an
 * inline error and never updates the pending value, so Cancel (no write)
 * preserves the prior valid choice. [onValidityChange] mirrors whether the
 * currently visible selection is committable so the host can disable Save
 * while an error is shown (an invalid visible field can never be saved).
 * Raw queries never pass through here — templates only, never search input.
 */
@Composable
fun SearchSettingsRow(
    initialTemplate: String,
    onPendingChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onValidityChange: (Boolean) -> Unit = {},
) {
    var selected by remember(initialTemplate) {
        mutableStateOf(providerFor(initialTemplate))
    }
    var customText by remember(initialTemplate) {
        mutableStateOf(
            if (providerFor(initialTemplate) == SearchProvider.CUSTOM) initialTemplate
            else AppPreferences.SEARCH_DUCKDUCKGO,
        )
    }
    var searxngText by remember(initialTemplate) {
        mutableStateOf(endpointHintFor(initialTemplate))
    }
    var customError by remember { mutableStateOf<String?>(null) }
    var searxngError by remember { mutableStateOf<String?>(null) }

    fun commitIfValid(provider: SearchProvider) {
        when (provider) {
            SearchProvider.DUCKDUCKGO -> {
                customError = null
                searxngError = null
                onPendingChange(AppPreferences.SEARCH_DUCKDUCKGO)
                onValidityChange(true)
            }
            SearchProvider.STARTPAGE -> {
                customError = null
                searxngError = null
                onPendingChange(AppPreferences.SEARCH_STARTPAGE)
                onValidityChange(true)
            }
            SearchProvider.GOOGLE -> {
                customError = null
                searxngError = null
                onPendingChange(AppPreferences.SEARCH_GOOGLE)
                onValidityChange(true)
            }
            SearchProvider.SEARXNG -> {
                val template = searxngTemplateUpdate(searxngText)
                if (template != null) {
                    searxngError = null
                    onPendingChange(template)
                    onValidityChange(true)
                } else {
                    searxngError = "Enter a valid http(s) endpoint, e.g. https://search.example.com"
                    onValidityChange(false)
                }
            }
            SearchProvider.CUSTOM -> {
                val sanitized = customTemplateUpdate(customText)
                if (sanitized != null) {
                    customError = null
                    onPendingChange(sanitized)
                    onValidityChange(true)
                } else {
                    customError = "Enter a valid http(s) URL with exactly one %s and no credentials"
                    onValidityChange(false)
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(
            text = "Search provider",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "DuckDuckGo is the default. Custom templates need exactly one %s.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(Modifier.selectableGroup()) {
            for (provider in SearchProvider.entries) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .selectable(
                            selected = selected == provider,
                            onClick = {
                                selected = provider
                                commitIfValid(provider)
                            },
                            role = Role.RadioButton,
                        )
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = selected == provider,
                        onClick = null,
                    )
                    Text(
                        text = provider.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        if (selected == SearchProvider.SEARXNG) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = searxngText,
                onValueChange = { next ->
                    searxngText = next
                    val template = searxngTemplateUpdate(next)
                    if (template != null) {
                        searxngError = null
                        onPendingChange(template)
                        onValidityChange(true)
                    } else {
                        searxngError = "Enter a valid http(s) endpoint, e.g. https://search.example.com"
                        onValidityChange(false)
                    }
                },
                label = { Text("SearXNG endpoint") },
                placeholder = { Text("https://search.example.com") },
                singleLine = true,
                isError = searxngError != null,
                supportingText = searxngError?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { commitIfValid(SearchProvider.SEARXNG) },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (selected == SearchProvider.CUSTOM) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = customText,
                onValueChange = { next ->
                    customText = next
                    val sanitized = customTemplateUpdate(next)
                    if (sanitized != null) {
                        customError = null
                        onPendingChange(sanitized)
                        onValidityChange(true)
                    } else {
                        customError = "Enter a valid http(s) URL with exactly one %s and no credentials"
                        onValidityChange(false)
                    }
                },
                label = { Text("Custom template") },
                placeholder = { Text("https://search.example.com/?q=%s") },
                singleLine = true,
                isError = customError != null,
                supportingText = customError?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { commitIfValid(SearchProvider.CUSTOM) },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Pure pending update for the custom-template field: the sanitized template,
 * or null when [input] is invalid (caller keeps the prior pending value and
 * shows the inline error instead).
 */
fun customTemplateUpdate(input: String): String? =
    AppPreferences.sanitizeSearchTemplate(input)

/**
 * Pure pending update for the SearXNG endpoint field: the expanded template,
 * or null when [input] is invalid (caller keeps the prior pending value and
 * shows the inline error instead).
 */
fun searxngTemplateUpdate(input: String): String? =
    AppPreferences.searxngTemplateFor(input)

/** Search provider options in display order. */
enum class SearchProvider(val label: String) {
    DUCKDUCKGO("DuckDuckGo"),
    STARTPAGE("Startpage"),
    GOOGLE("Google"),
    SEARXNG("SearXNG endpoint"),
    CUSTOM("Custom template"),
}

/** Classify a stored template into its provider bucket. */
fun providerFor(template: String?): SearchProvider {
    val resolved = AppPreferences.resolveSearchTemplate(template)
    return when (resolved) {
        AppPreferences.SEARCH_DUCKDUCKGO -> SearchProvider.DUCKDUCKGO
        AppPreferences.SEARCH_STARTPAGE -> SearchProvider.STARTPAGE
        AppPreferences.SEARCH_GOOGLE -> SearchProvider.GOOGLE
        else -> {
            // SearXNG-expanded templates end in /search?q=%s; anything else
            // the user stored is the generic custom slot. (A custom template
            // that coincides still round-trips through the endpoint field.)
            if (resolved.endsWith("/search?q=%s")) {
                SearchProvider.SEARXNG
            } else {
                SearchProvider.CUSTOM
            }
        }
    }
}

/**
 * Prefill hint for the SearXNG endpoint field: strips the derived
 * `/search?q=%s` suffix when the stored template looks SearXNG-derived,
 * else empty.
 */
fun endpointHintFor(template: String?): String {
    val resolved = AppPreferences.resolveSearchTemplate(template)
    if (providerFor(resolved) != SearchProvider.SEARXNG) return ""
    return resolved.removeSuffix("/search?q=%s")
}
