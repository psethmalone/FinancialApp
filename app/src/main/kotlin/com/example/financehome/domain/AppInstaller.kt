/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file handles the Android system steps needed to install a downloaded app update (`.apk` file)
 * directly from inside the app—checking if the user allowed "Install unknown apps" and launching
 * Android's built-in package installer screen.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS:
 * Keeping Android Intent and FileProvider plumbing out of UI composables keeps screens focused on
 * displaying buttons/progress bars, while this helper handles OS version differences safely.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Called by the Settings / In-App Update flow after `VersionComparator.isRemoteNewer` confirms
 *   a new update is ready and the `.apk` file has finished downloading.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Generally nothing here needs beginner edits.
 * - LEAVE ALONE: `FileProvider` authority string (`"${context.packageName}.fileprovider"`),
 *   Intent flags, and Android SDK version checks (`Build.VERSION.SDK_INT`), which are required
 *   for Android security and compatibility.
 */
package com.example.financehome.domain

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Helper object that checks Android install permissions and launches the system APK installer.
 */
object AppInstaller {

    /**
     * Checks if the app currently has Android permission to install unknown apps.
     * Always returns `true` on Android 7.1 (Nougat) and below, because Android 8.0 (Oreo)
     * introduced per-app install toggles.
     */
    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    /**
     * Creates an Android `Intent` (a launchable system action) that takes the user straight
     * to the "Install unknown apps" toggle for this application in Android Settings.
     */
    fun getInstallPermissionIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            // Older Android versions use the general Security Settings page.
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /**
     * Creates an Android `Intent` to open Android's package installer for the downloaded [apkFile].
     * Uses `FileProvider` so the system installer can safely read a private file owned by this app.
     */
    fun getInstallApkIntent(context: Context, apkFile: File): Intent {
        // Convert the raw File into a secure content:// URI using the FileProvider declared in AndroidManifest.xml.
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            // Grant temporary read permission so Android's installer can read the APK.
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }

        // Explicitly grant URI read permissions to all candidate package installer activities
        try {
            val resInfoList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            for (resolveInfo in resInfoList) {
                context.grantUriPermission(
                    resolveInfo.activityInfo.packageName,
                    apkUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        } catch (_: Exception) {
            // Ignore query failures; intent flags will still carry permissions
        }

        return intent
    }

    /**
     * Launches Android's package installer screen for [apkFile].
     * Calls [getInstallApkIntent] to build the secure installer action, then starts it.
     */
    fun installApk(context: Context, apkFile: File) {
        val intent = getInstallApkIntent(context, apkFile)
        context.startActivity(intent)
    }
}
