/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: AppUpdateInfo.kt
 * ============================================================================
 * (a) What this file is:
 *     A set of simple data containers and "status badges" used when the app
 *     checks for a new version and downloads the `.apk` installer file.
 *     Notice this file does NOT have `@Entity`, because update status is
 *     temporary on-screen state rather than something saved permanently in
 *     the phone's database.
 *
 * (b) How it connects to the rest of the app:
 *     The update checker converts raw internet responses (`UpdateModels.kt`)
 *     into `AppUpdateInfo`, and passes `UpdateCheckResult` / `DownloadState`
 *     to the Settings or About screen so the user sees "Checking...",
 *     a progress bar ("45%"), or "Up to date".
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: Class names, sealed class subtypes, and property names
 *       because the update manager and UI screens check these exact types in
 *       `when (...)` blocks.
 * ============================================================================
 */
package com.example.financehome.data.model

/**
 * Clean, app-ready summary of an available app update.
 *
 * Fields:
 * - [versionName]: Display version like `"1.4.2"`.
 * - [versionCode]: Whole-number build counter used to tell which version is newer.
 * - [releaseNotes]: Text describing what changed in this update.
 * - [downloadUrl]: Web link to download the `.apk` installer.
 * - [fileSizeBytes]: Size of the update file in bytes (1 MB is roughly 1,048,576 bytes).
 * - [isNewer]: `true` if the online version is newer than the currently installed app.
 */
data class AppUpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val releaseNotes: String,
    val downloadUrl: String,
    val fileSizeBytes: Long,
    val isNewer: Boolean
)

/**
 * Represents every possible stage of downloading an update file.
 * A `sealed class` is a closed checklist of states—the screen can safely check
 * all four cases (`Idle`, `Progress`, `Success`, `Error`) without missing any.
 */
sealed class DownloadState {
    /** Nothing is downloading right now. */
    object Idle : DownloadState()

    /**
     * Download is currently in progress.
     * - [percentage]: Whole number from 0 to 100 for a progress bar.
     * - [bytesDownloaded]: How many bytes have arrived so far.
     * - [totalBytes]: Total expected size of the file in bytes.
     */
    data class Progress(
        val percentage: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : DownloadState()

    /** Download finished! [apkFile] points to the saved installer file on the phone. */
    data class Success(val apkFile: java.io.File) : DownloadState()

    /** Something went wrong during download; [message] holds the plain-English error. */
    data class Error(val message: String) : DownloadState()
}

/**
 * Represents every possible outcome when checking if an update exists.
 */
sealed class UpdateCheckResult {
    /** Haven't checked for updates yet. */
    object Idle : UpdateCheckResult()

    /** Currently contacting the server to check for a newer release. */
    object Checking : UpdateCheckResult()

    /** A newer version was found; [updateInfo] contains all the details. */
    data class UpdateAvailable(val updateInfo: AppUpdateInfo) : UpdateCheckResult()

    /** No newer version exists; [currentVersion] confirms what the user is running. */
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()

    /** Could not check for updates (for example, no internet); [message] explains why. */
    data class Error(val message: String) : UpdateCheckResult()
}
