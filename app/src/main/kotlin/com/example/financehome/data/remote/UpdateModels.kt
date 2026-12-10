/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: UpdateModels.kt
 * ============================================================================
 * (a) What this file is:
 *     A set of blueprints ("data classes") that match the exact JSON text format
 *     sent back by the internet when the app checks if a newer version of
 *     FinanceHome is available to download.
 *
 * (b) How it connects to the rest of the app:
 *     When the app contacts GitHub Releases or an update server over the
 *     internet, a helper library called Gson reads the raw server text and
 *     automatically fills in the fields of these classes. Another part of the
 *     app then converts these into `AppUpdateInfo` (in `data/model/`) to show
 *     the "Update Available" popup.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Default fallback values (like `= 0` or `= 0L`) if you
 *       understand what happens when the server omits a field.
 *     - Leave alone: The `@SerializedName("...")` labels! They must match the
 *       exact spelling used by GitHub's API or your update JSON file, or the
 *       app will fail to read update info.
 * ============================================================================
 */
package com.example.financehome.data.remote

import com.google.gson.annotations.SerializedName

/**
 * Represents the top-level information GitHub sends for a published app release.
 *
 * Fields:
 * - [tagName]: Version tag on GitHub (for example, `"v1.4.2"`).
 * - [name]: Optional human-friendly release title. Defaults to `null` (blank).
 * - [body]: Optional release notes / changelog written in Markdown. Defaults to `null`.
 * - [publishedAt]: Optional date/time string when the release went live. Defaults to `null`.
 * - [assets]: Optional list of downloadable files attached to the release (such as the `.apk` installer).
 */
data class GithubReleaseResponse(
    @SerializedName("tag_name") val tagName: String,
    @SerializedName("name") val name: String? = null,
    @SerializedName("body") val body: String? = null,
    @SerializedName("published_at") val publishedAt: String? = null,
    @SerializedName("assets") val assets: List<GithubAssetResponse>? = null
)

/**
 * Represents one downloadable file attached to a GitHub release (usually the Android `.apk` file).
 *
 * Fields:
 * - [name]: File name (e.g., `"FinanceHome-v1.4.2.apk"`).
 * - [downloadUrl]: Direct web link (`browser_download_url`) to download the file.
 * - [size]: File size in bytes (used to show download progress).
 * - [contentType]: Optional file type label (e.g., `"application/vnd.android.package-archive"`). Defaults to `null`.
 */
data class GithubAssetResponse(
    @SerializedName("name") val name: String,
    @SerializedName("browser_download_url") val downloadUrl: String,
    @SerializedName("size") val size: Long,
    @SerializedName("content_type") val contentType: String? = null
)

/**
 * Represents a simpler, custom update manifest JSON file (an alternative to GitHub Releases).
 *
 * Fields:
 * - [versionName]: Human-readable version string (e.g., `"1.4.2"`).
 * - [versionCode]: Numeric build number used to compare versions; defaults to `0` if omitted.
 * - [downloadUrl]: Web link where the `.apk` file can be downloaded.
 * - [releaseNotes]: Optional "What's New" text; defaults to `null`.
 * - [fileSizeBytes]: Total file size in bytes; defaults to `0L` if omitted.
 */
data class GenericUpdateManifest(
    @SerializedName("versionName") val versionName: String,
    @SerializedName("versionCode") val versionCode: Int = 0,
    @SerializedName("downloadUrl") val downloadUrl: String,
    @SerializedName("releaseNotes") val releaseNotes: String? = null,
    @SerializedName("fileSizeBytes") val fileSizeBytes: Long = 0L
)
