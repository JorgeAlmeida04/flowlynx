package com.flowlynx.ui.theme

import androidx.compose.ui.graphics.vector.ImageVector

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
    val Language: ImageVector get() = FlowlynxIconVectors.Language
    val LightMode: ImageVector get() = FlowlynxIconVectors.LightMode
    val Lock: ImageVector get() = FlowlynxIconVectors.Lock
    val MoreVert: ImageVector get() = FlowlynxIconVectors.MoreVert
    val MusicNote: ImageVector get() = FlowlynxIconVectors.MusicNote
    val OpenInNew: ImageVector get() = FlowlynxIconVectors.OpenInNew
    val Palette: ImageVector get() = FlowlynxIconVectors.Palette
    val PushPin: ImageVector get() = FlowlynxIconVectors.PushPin
    val Refresh: ImageVector get() = FlowlynxIconVectors.Refresh
    val Search: ImageVector get() = FlowlynxIconVectors.Search
    val Settings: ImageVector get() = FlowlynxIconVectors.Settings
    val ShieldLock: ImageVector get() = FlowlynxIconVectors.Shield
    val Star: ImageVector get() = FlowlynxIconVectors.Star
    val Storefront: ImageVector get() = FlowlynxIconVectors.Storefront
    val SwapHoriz: ImageVector get() = FlowlynxIconVectors.SwapHoriz
    val Tune: ImageVector get() = FlowlynxIconVectors.Tune

    /** Curated V4 5x2 workspace icon catalog (stored as short token in Workspace.emoji). */
    data class WorkspaceIconOption(
        val key: String,
        val label: String,
        val icon: ImageVector,
    )

    val workspaceIconCatalog: List<WorkspaceIconOption> by lazy {
        listOf(
            WorkspaceIconOption("♥", "Personal", FlowlynxIconVectors.Favorite),
            WorkspaceIconOption("💼", "Work", FlowlynxIconVectors.Work),
            WorkspaceIconOption("🔬", "Research", FlowlynxIconVectors.Science),
            WorkspaceIconOption("💻", "Code", FlowlynxIconVectors.Code),
            WorkspaceIconOption("🏠", "Home", FlowlynxIconVectors.Home),
            WorkspaceIconOption("🚀", "Launch", FlowlynxIconVectors.RocketLaunch),
            WorkspaceIconOption("🎓", "Study", FlowlynxIconVectors.School),
            WorkspaceIconOption("🛒", "Shop", FlowlynxIconVectors.ShoppingBag),
            WorkspaceIconOption("🎵", "Media", FlowlynxIconVectors.MusicNote),
            WorkspaceIconOption("✨", "Focus", FlowlynxIconVectors.AutoAwesome),
        )
    }

    /**
     * Resolve a workspace's stored icon token (V4 icon key, legacy emoji, or blank)
     * into a crisp Material Rounded [ImageVector].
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
            "explore", "globe", "🌐", "🧭" -> FlowlynxIconVectors.Explore
            "folder", "📁", "📂" -> FlowlynxIconVectors.Folder
            "" -> FlowlynxIconVectors.Bolt
            else -> FlowlynxIconVectors.Work
        }
    }
}
