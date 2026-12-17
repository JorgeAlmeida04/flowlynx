package com.flowlynx.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Centralized Material Rounded vector iconography matching V4's Material Symbols Rounded.
 * Eliminates raw Unicode characters and inconsistent system emojis across all browser chrome.
 */
object FlowlynxIcons {
    val ArrowBack: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack
    val ArrowForward: ImageVector = Icons.AutoMirrored.Rounded.ArrowForward
    val ArrowUpward: ImageVector = Icons.Rounded.ArrowUpward
    val Add: ImageVector = Icons.Rounded.Add
    val BubbleChart: ImageVector = Icons.Rounded.BubbleChart
    val Check: ImageVector = Icons.Rounded.Check
    val Checklist: ImageVector = Icons.Rounded.Checklist
    val ChevronRight: ImageVector = Icons.Rounded.ChevronRight
    val Close: ImageVector = Icons.Rounded.Close
    val ContentCopy: ImageVector = Icons.Rounded.ContentCopy
    val CreateNewFolder: ImageVector = Icons.Rounded.CreateNewFolder
    val DarkMode: ImageVector = Icons.Rounded.DarkMode
    val Delete: ImageVector = Icons.Rounded.Delete
    val DeleteSweep: ImageVector = Icons.Rounded.DeleteSweep
    val DesktopWindows: ImageVector = Icons.Rounded.DesktopWindows
    val Download: ImageVector = Icons.Rounded.Download
    val DragIndicator: ImageVector = Icons.Rounded.DragIndicator
    val DriveFileMove: ImageVector = Icons.AutoMirrored.Rounded.DriveFileMove
    val Duplicate: ImageVector = Icons.Rounded.FileCopy
    val ExpandLess: ImageVector = Icons.Rounded.ExpandLess
    val ExpandMore: ImageVector = Icons.Rounded.ExpandMore
    val Explore: ImageVector = Icons.Rounded.Explore
    val Extension: ImageVector = Icons.Rounded.Extension
    val FolderOpen: ImageVector = Icons.Rounded.FolderOpen
    val History: ImageVector = Icons.Rounded.History
    val Language: ImageVector = Icons.Rounded.Language
    val LightMode: ImageVector = Icons.Rounded.LightMode
    val Lock: ImageVector = Icons.Rounded.Lock
    val MoreVert: ImageVector = Icons.Rounded.MoreVert
    val OpenInNew: ImageVector = Icons.AutoMirrored.Rounded.OpenInNew
    val Palette: ImageVector = Icons.Rounded.Palette
    val PushPin: ImageVector = Icons.Rounded.PushPin
    val Refresh: ImageVector = Icons.Rounded.Refresh
    val Search: ImageVector = Icons.Rounded.Search
    val Settings: ImageVector = Icons.Rounded.Settings
    val ShieldLock: ImageVector = Icons.Rounded.Shield
    val Star: ImageVector = Icons.Rounded.Star
    val Storefront: ImageVector = Icons.Rounded.Storefront
    val SwapHoriz: ImageVector = Icons.Rounded.SwapHoriz
    val Tune: ImageVector = Icons.Rounded.Tune

    /** Curated V4 5x2 workspace icon catalog (stored as short token in Workspace.emoji). */
    data class WorkspaceIconOption(
        val key: String,
        val label: String,
        val icon: ImageVector,
    )

    val workspaceIconCatalog: List<WorkspaceIconOption> = listOf(
        WorkspaceIconOption("♥", "Personal", Icons.Rounded.Favorite),
        WorkspaceIconOption("💼", "Work", Icons.Rounded.Work),
        WorkspaceIconOption("🔬", "Research", Icons.Rounded.Science),
        WorkspaceIconOption("💻", "Code", Icons.Rounded.Code),
        WorkspaceIconOption("🏠", "Home", Icons.Rounded.Home),
        WorkspaceIconOption("🚀", "Launch", Icons.Rounded.RocketLaunch),
        WorkspaceIconOption("🎓", "Study", Icons.Rounded.School),
        WorkspaceIconOption("🛒", "Shop", Icons.Rounded.ShoppingBag),
        WorkspaceIconOption("🎵", "Media", Icons.Rounded.MusicNote),
        WorkspaceIconOption("✨", "Focus", Icons.Rounded.AutoAwesome),
    )

    /**
     * Resolve a workspace's stored icon token (V4 icon key, legacy emoji, or blank)
     * into a crisp Material Rounded [ImageVector].
     */
    fun workspaceIcon(token: String?, isPrivate: Boolean = false): ImageVector {
        if (isPrivate) return ShieldLock
        val clean = token?.trim().orEmpty()
        return when (clean.lowercase()) {
            "favorite", "heart", "personal", "♥", "❤", "❤️" -> Icons.Rounded.Favorite
            "work", "briefcase", "💼" -> Icons.Rounded.Work
            "science", "research", "lab", "🔬", "🧪" -> Icons.Rounded.Science
            "code", "dev", "💻", "⌨️" -> Icons.Rounded.Code
            "home", "🏠", "🏡" -> Icons.Rounded.Home
            "rocket", "🚀" -> Icons.Rounded.RocketLaunch
            "school", "study", "📚", "🎓" -> Icons.Rounded.School
            "shopping", "shop", "🛒", "🛍️" -> Icons.Rounded.ShoppingBag
            "music", "media", "🎵", "🎧" -> Icons.Rounded.MusicNote
            "sparkles", "focus", "bolt", "✨", "⚡" -> Icons.Rounded.AutoAwesome
            "explore", "globe", "🌐", "🧭" -> Icons.Rounded.Explore
            "folder", "📁", "📂" -> Icons.Rounded.Folder
            "" -> Icons.Rounded.Bolt
            else -> Icons.Rounded.Work
        }
    }
}
