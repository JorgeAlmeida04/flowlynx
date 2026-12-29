package com.flowlynx.browser.release

import android.content.Context
import android.content.Intent
import com.flowlynx.BuildConfig
import java.io.File

/**
 * Clean compile-and-runtime seam to `:direct-updater`.
 *
 * When compiled with `-Pflowlynx.enableDirectApkUpdater=false` (future `play`
 * and `foss` flavors), `:direct-updater` is omitted from the dependency graph
 * and every installer entry point safely becomes a no-op with zero
 * `REQUEST_INSTALL_PACKAGES` permission in the merged manifest.
 */
object DirectUpdateBridge {

    private const val INSTALLER_CLASS = "com.flowlynx.directupdater.DirectApkInstaller"

    fun isEnabledForContext(context: Context): Boolean =
        UpdateCheckPolicy.isDirectUpdaterAllowed(
            buildConfigEnabled = BuildConfig.ENABLE_DIRECT_APK_UPDATER,
            installerPackageName = GitHubReleaseChecker.detectInstallerPackageName(context),
        ) && runCatching { Class.forName(INSTALLER_CLASS) != null }.getOrDefault(false)

    fun canRequestPackageInstalls(context: Context): Boolean {
        if (!isEnabledForContext(context)) return false
        return runCatching {
            val clazz = Class.forName(INSTALLER_CLASS)
            val method = clazz.getMethod("canRequestPackageInstalls", Context::class.java)
            method.invoke(null, context) as? Boolean ?: false
        }.getOrDefault(false)
    }

    fun createInstallPermissionSettingsIntent(context: Context): Intent? {
        if (!isEnabledForContext(context)) return null
        return runCatching {
            val clazz = Class.forName(INSTALLER_CLASS)
            val method = clazz.getMethod("createInstallPermissionSettingsIntent", Context::class.java)
            method.invoke(null, context) as? Intent
        }.getOrNull()
    }

    fun createInstallApkIntent(context: Context, apkFile: File): Intent? {
        if (!isEnabledForContext(context)) return null
        return runCatching {
            val clazz = Class.forName(INSTALLER_CLASS)
            val method = clazz.getMethod("createInstallApkIntent", Context::class.java, File::class.java)
            method.invoke(null, context, apkFile) as? Intent
        }.getOrNull()
    }

    fun sweepStaleUpdates(context: Context, keepFileName: String? = null) {
        if (!BuildConfig.ENABLE_DIRECT_APK_UPDATER) return
        runCatching {
            val clazz = Class.forName(INSTALLER_CLASS)
            val method = clazz.getMethod("sweepStaleUpdates", Context::class.java, String::class.java)
            method.invoke(null, context, keepFileName)
        }
    }
}
