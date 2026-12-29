package com.flowlynx.directupdater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Direct-distribution APK installer isolated inside `:direct-updater`.
 *
 * Keeps `REQUEST_INSTALL_PACKAGES` and the `FileProvider` authority completely
 * out of `app/src/main/AndroidManifest.xml` so Play Store (`.aab`) and FOSS
 * builds compile them out cleanly.
 */
object DirectApkInstaller {

    const val UPDATES_CACHE_DIR = "updates"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    @JvmStatic
    fun canRequestPackageInstalls(context: Context): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    @JvmStatic
    fun createInstallPermissionSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @JvmStatic
    fun createInstallApkIntent(context: Context, apkFile: File): Intent {
        val authority = "${context.packageName}.directupdate.provider"
        val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @JvmStatic
    fun sweepStaleUpdates(context: Context, keepFileName: String? = null) {
        runCatching {
            val dir = File(context.cacheDir, UPDATES_CACHE_DIR)
            if (!dir.isDirectory) return
            dir.listFiles()?.forEach { child ->
                if (keepFileName == null || child.name != keepFileName) {
                    runCatching { child.delete() }
                }
            }
        }
    }
}
