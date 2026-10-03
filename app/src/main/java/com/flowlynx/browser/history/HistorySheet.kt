package com.flowlynx.browser.history

import android.annotation.SuppressLint
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.flowlynx.R
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton

/**
 * Spec 3.4 chronological history sheet for the active tab.
 *
 * Entries show ordinal position + domain labels only (never full URLs/query),
 * the current row is marked and selected, and tapping an entry navigates the
 * same session via delta-stepped goBack/goForward. History text is volatile:
 * carried in fragment arguments (never saved state, prefs, logs, or files).
 * Every target is >= 48 dp; sheet animation is gated on the reduced-motion
 * setting (0 ms motion when reduced motion is on).
 */
class HistorySheet : BottomSheetDialogFragment() {

    var snapshot: HistoryInspector.HistorySnapshot =
        HistoryInspector.HistorySnapshot(emptyList(), 0, 0)
        private set
    var onEntrySelected: (Int) -> Unit = {}
    var onDismissed: () -> Unit = {}

    private var density: Float = 1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let { snapshot = readSnapshot(it) }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        try {
            onDismissed()
        } catch (_: Exception) {
        }
    }

    override fun onStart() {
        super.onStart()
        // Reduced motion: no sheet animation.
        try {
            if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
                dialog?.window?.setWindowAnimations(0)
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("ResourceType")
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        density = resources.displayMetrics.density
        val ctx = requireContext()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val title = TextView(ctx).apply {
            text = try {
                getString(R.string.history_sheet_title)
            } catch (_: Exception) {
                "History"
            }
            textSize = 18f
            minHeight = dp(48)
            contentDescription = text
        }
        root.addView(title)
        val scroll = android.widget.ScrollView(ctx).apply {
            isSaveEnabled = false
        }
        val rows = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
        }
        scroll.addView(rows)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        if (snapshot.entries.isEmpty()) {
            val empty = TextView(ctx).apply {
                text = try {
                    getString(R.string.history_sheet_empty)
                } catch (_: Exception) {
                    "No history yet"
                }
                textSize = 14f
                minHeight = dp(48)
                contentDescription = text
            }
            rows.addView(empty)
        }
        snapshot.entries.forEachIndexed { index, entry ->
            val position = index + 1
            val isCurrent = index == snapshot.currentIndex
            val domain = entry.domain.ifEmpty {
                try {
                    getString(R.string.side_rail_new_tab)
                } catch (_: Exception) {
                    "New Tab"
                }
            }
            val label = if (isCurrent) {
                try {
                    getString(R.string.history_sheet_entry_current, position, domain)
                } catch (_: Exception) {
                    "$position. $domain (current)"
                }
            } else {
                try {
                    getString(R.string.history_sheet_entry, position, domain)
                } catch (_: Exception) {
                    "$position. $domain"
                }
            }
            val row = MaterialButton(ctx).apply {
                text = label
                textSize = 14f
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                minHeight = dp(48)
                isAllCaps = false
                isSelected = isCurrent
                contentDescription = try {
                    resources.getString(R.string.history_sheet_entry_desc, label)
                } catch (_: Exception) {
                    label
                }
            }
            // Every row stays selectable for TalkBack/keyboard; selecting the
            // current position is a delta-0 no-op that dismisses the sheet.
            row.setOnClickListener {
                dismissAllowingStateLoss()
                try {
                    onEntrySelected(index)
                } catch (_: Exception) {
                }
            }
            rows.addView(row)
        }
        // Volatile: history text never enters saved state.
        root.isSaveEnabled = false
        return root
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    companion object {
        private const val KEY_URLS = "history_sheet_urls"
        private const val KEY_DOMAINS = "history_sheet_domains"
        private const val KEY_ENGINE_INDICES = "history_sheet_engine_indices"
        private const val KEY_CURRENT_INDEX = "history_sheet_current_index"
        private const val KEY_CURRENT_ENGINE_OFFSET = "history_sheet_current_engine_offset"

        /** Rotation-safe construction: the snapshot travels in arguments. */
        fun newInstance(snapshot: HistoryInspector.HistorySnapshot): HistorySheet =
            HistorySheet().apply {
                this.snapshot = snapshot
                arguments = Bundle().apply {
                    putStringArrayList(KEY_URLS, ArrayList(snapshot.entries.map { it.url }))
                    putStringArrayList(KEY_DOMAINS, ArrayList(snapshot.entries.map { it.domain }))
                    putIntArray(KEY_ENGINE_INDICES, snapshot.entries.map { it.engineIndex }.toIntArray())
                    putInt(KEY_CURRENT_INDEX, snapshot.currentIndex)
                    putInt(KEY_CURRENT_ENGINE_OFFSET, snapshot.currentEngineOffset)
                }
            }

        private fun readSnapshot(args: Bundle): HistoryInspector.HistorySnapshot {
            return try {
                val urls = args.getStringArrayList(KEY_URLS) ?: return emptySnapshot()
                val domains = args.getStringArrayList(KEY_DOMAINS) ?: return emptySnapshot()
                val engineIndices = args.getIntArray(KEY_ENGINE_INDICES) ?: return emptySnapshot()
                if (urls.size != domains.size || urls.size != engineIndices.size) {
                    return emptySnapshot()
                }
                val entries = urls.indices.map { i ->
                    HistoryInspector.HistoryEntry(urls[i], domains[i], engineIndices[i])
                }
                HistoryInspector.HistorySnapshot(
                    entries = entries,
                    currentIndex = args.getInt(KEY_CURRENT_INDEX, 0),
                    currentEngineOffset = args.getInt(KEY_CURRENT_ENGINE_OFFSET, 0),
                )
            } catch (_: Exception) {
                emptySnapshot()
            }
        }

        private fun emptySnapshot(): HistoryInspector.HistorySnapshot =
            HistoryInspector.HistorySnapshot(emptyList(), 0, 0)
    }
}
