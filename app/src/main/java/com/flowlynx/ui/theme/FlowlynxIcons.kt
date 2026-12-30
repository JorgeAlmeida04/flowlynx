package com.flowlynx.ui.theme

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.flowlynx.browser.workspaces.WorkspaceIconPolicy

/**
 * Centralized Material Rounded vector iconography matching V4's Material Symbols Rounded.
 * Backed by [FlowlynxIconVectors] (vendored subset of Material Rounded icons) so the app
 * avoids shipping ~40 MB of unused material-icons-extended DEX bytecode.
 */
object FlowlynxIcons {
    val ArrowBack: ImageVector get() = FlowlynxIconVectors.ArrowBack
    val ArrowForward: ImageVector get() = FlowlynxIconVectors.ArrowForward
    val ArrowUpward: ImageVector get() = FlowlynxIconVectors.ArrowUpward
    val Add: ImageVector get() = FlowlynxIconVectors.Add
    val AutoAwesome: ImageVector get() = FlowlynxIconVectors.AutoAwesome
    val BubbleChart: ImageVector get() = FlowlynxIconVectors.BubbleChart
    val Check: ImageVector get() = FlowlynxIconVectors.Check
    val Checklist: ImageVector get() = FlowlynxIconVectors.Checklist
    val ChevronRight: ImageVector get() = FlowlynxIconVectors.ChevronRight
    val Close: ImageVector get() = FlowlynxIconVectors.Close
    val ContentCopy: ImageVector get() = FlowlynxIconVectors.ContentCopy
    val CreateNewFolder: ImageVector get() = FlowlynxIconVectors.CreateNewFolder
    val DarkMode: ImageVector get() = FlowlynxIconVectors.DarkMode
    val Delete: ImageVector get() = FlowlynxIconVectors.Delete
    val DeleteSweep: ImageVector get() = FlowlynxIconVectors.DeleteSweep
    val Description: ImageVector get() = FlowlynxIconVectors.Description
    val DesktopWindows: ImageVector get() = FlowlynxIconVectors.DesktopWindows
    val Download: ImageVector get() = FlowlynxIconVectors.Download
    val DragIndicator: ImageVector get() = FlowlynxIconVectors.DragIndicator
    val DriveFileMove: ImageVector get() = FlowlynxIconVectors.DriveFileMove
    val Duplicate: ImageVector get() = FlowlynxIconVectors.FileCopy
    val ExpandLess: ImageVector get() = FlowlynxIconVectors.ExpandLess
    val ExpandMore: ImageVector get() = FlowlynxIconVectors.ExpandMore
    val Explore: ImageVector get() = FlowlynxIconVectors.Explore
    val Extension: ImageVector get() = FlowlynxIconVectors.Extension
    val FolderOpen: ImageVector get() = FlowlynxIconVectors.FolderOpen
    val History: ImageVector get() = FlowlynxIconVectors.History
    val Image: ImageVector get() = FlowlynxIconVectors.Image
    val Language: ImageVector get() = FlowlynxIconVectors.Language
    val LightMode: ImageVector get() = FlowlynxIconVectors.LightMode
    val Lock: ImageVector get() = FlowlynxIconVectors.Lock
    val MoreVert: ImageVector get() = FlowlynxIconVectors.MoreVert
    val Movie: ImageVector get() = FlowlynxIconVectors.Movie
    val MusicNote: ImageVector get() = FlowlynxIconVectors.MusicNote
    val Notifications: ImageVector get() = FlowlynxIconVectors.Notifications
    val OpenInNew: ImageVector get() = FlowlynxIconVectors.OpenInNew
    val Palette: ImageVector get() = FlowlynxIconVectors.Palette
    val PushPin: ImageVector get() = FlowlynxIconVectors.PushPin
    val Refresh: ImageVector get() = FlowlynxIconVectors.Refresh
    val Search: ImageVector get() = FlowlynxIconVectors.Search
    val Settings: ImageVector get() = FlowlynxIconVectors.Settings
    val Share: ImageVector get() = FlowlynxIconVectors.Share
    val ShieldLock: ImageVector get() = FlowlynxIconVectors.Shield
    val Star: ImageVector get() = FlowlynxIconVectors.Star
    val Storefront: ImageVector get() = FlowlynxIconVectors.Storefront
    val SwapHoriz: ImageVector get() = FlowlynxIconVectors.SwapHoriz
    val Tune: ImageVector get() = FlowlynxIconVectors.Tune

    /** Categorized v1.4.0 Material Rounded workspace vector icon catalog. */
    data class WorkspaceIconOption(
        val key: String,
        val label: String,
        val icon: ImageVector,
        val category: WorkspaceIconPolicy.IconCategory = WorkspaceIconPolicy.IconCategory.WORK_DEV,
    )

    val workspaceIconCatalog: List<WorkspaceIconOption> by lazy {
        WorkspaceIconPolicy.VECTOR_CATALOG.map { entry ->
            WorkspaceIconOption(
                key = entry.key,
                label = entry.label,
                icon = workspaceIcon(entry.key, isPrivate = false),
                category = entry.category,
            )
        }
    }

    /**
     * Resolve a workspace's stored icon token (built-in `vec:*` key, legacy token,
     * or blank) into a crisp Material Rounded [ImageVector].
     */
    fun workspaceIcon(token: String?, isPrivate: Boolean = false): ImageVector {
        if (isPrivate) return ShieldLock
        val clean = token?.trim().orEmpty()
        return when (clean.lowercase()) {
            "favorite", "heart", "personal", "♥", "❤", "❤️" -> FlowlynxIconVectors.Favorite
            "work", "briefcase", "💼" -> FlowlynxIconVectors.Work
            "science", "research", "lab", "🔬", "🧪" -> FlowlynxIconVectors.Science
            "code", "dev", "💻", "⌨️" -> FlowlynxIconVectors.Code
            "home", "🏠", "🏡" -> FlowlynxIconVectors.Home
            "rocket", "🚀" -> FlowlynxIconVectors.RocketLaunch
            "school", "study", "📚", "🎓" -> FlowlynxIconVectors.School
            "shopping", "shop", "🛒", "🛍️" -> FlowlynxIconVectors.ShoppingBag
            "music", "media", "🎵", "🎧" -> FlowlynxIconVectors.MusicNote
            "sparkles", "focus", "bolt", "✨", "⚡" -> FlowlynxIconVectors.AutoAwesome
            "explore", "globe", "🌐", "🧭", "vec:globe" -> FlowlynxIconVectors.Explore
            "folder", "📁", "📂", "vec:folder" -> FlowlynxIconVectors.Folder
            "vec:checklist" -> FlowlynxIconVectors.Checklist
            "vec:palette" -> FlowlynxIconVectors.Palette
            "vec:book" -> FlowlynxIconVectors.MenuBook
            "vec:star" -> FlowlynxIconVectors.Star
            "vec:video" -> FlowlynxIconVectors.Movie
            "vec:gaming" -> FlowlynxIconVectors.SportsEsports
            "vec:bolt" -> FlowlynxIconVectors.Bolt
            "vec:travel" -> FlowlynxIconVectors.Flight
            "vec:finance" -> FlowlynxIconVectors.AccountBalanceWallet
            "vec:store" -> FlowlynxIconVectors.Storefront
            "" -> FlowlynxIconVectors.Bolt
            else -> FlowlynxIconVectors.Work
        }
    }
}

/**
 * Unified workspace icon renderer supporting both built-in Material Rounded vectors
 * and lightweight custom UTF-8 emoji workspace icons (with Private Mode shield lock).
 */
@Composable
fun WorkspaceGlyph(
    token: String?,
    isPrivate: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    contentDescription: String? = null,
) {
    val customEmoji = WorkspaceIconPolicy.resolveCustomEmoji(token, isPrivate = isPrivate)
    if (customEmoji != null) {
        Text(
            text = customEmoji,
            fontSize = (size.value * 0.82f).sp,
            lineHeight = (size.value * 1.05f).sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = modifier.then(
                if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription }
                else Modifier,
            ),
        )
    } else {
        Icon(
            imageVector = FlowlynxIcons.workspaceIcon(token, isPrivate),
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier.size(size),
        )
    }
}
