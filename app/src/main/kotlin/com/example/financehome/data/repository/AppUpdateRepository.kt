/**
 * WHAT THIS FILE IS:
 * This is the app's "Update Manager" (a Repository). In this app, a Repository acts like a
 * data manager sitting between the phone's storage/internet and the screens you see—screens
 * never talk directly to the internet or raw settings files; they ask a Repository instead.
 * Here, AppUpdateRepository checks the internet for newer versions of the app and downloads
 * the installer file (APK) safely into temporary storage.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Settings / Update screens call `checkForUpdate` and `downloadApk` to show update prompts
 *   and a live download progress bar.
 * - Uses `OkHttpClient` (internet connection library) and `Gson` (JSON text translator) to
 *   read release info from GitHub or a custom update link.
 * - Uses `VersionComparator` (in the `domain` folder) to decide if an online version is newer
 *   than the version currently installed on the phone (`BuildConfig.VERSION_NAME`).
 * - Stores small update settings (like auto-check on/off and GitHub repo name) in Android's
 *   `SharedPreferences` (a simple key-value notepad on the phone).
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: You can change `DEFAULT_REPO` (if you host your own GitHub copy) or human-readable
 *   fallback text messages inside quotes.
 * - LEAVE ALONE: `downloadClient` timeouts, APK verification checks (`PackageManager`), HTTP
 *   headers, and file paths inside `cacheDir` (changing these can break in-app updates).
 */
package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.BuildConfig
import com.example.financehome.data.model.AppUpdateInfo
import com.example.financehome.data.model.DownloadState
import com.example.financehome.data.remote.GenericUpdateManifest
import com.example.financehome.data.remote.GithubReleaseResponse
import com.example.financehome.domain.VersionComparator
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton Repository (one shared instance across the whole app) that checks for new app
 * releases online, downloads the `.apk` installer file with live progress updates, and remembers
 * update preferences on the phone.
 *
 * Inputs injected automatically by Hilt (Android's dependency supplier):
 * - [context]: gives access to the phone's cache folder, installed-app info, and `SharedPreferences`.
 * - [okHttpClient]: the shared internet client used for fast API/manifest lookups.
 */
@Singleton
class AppUpdateRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    // Opens a private key-value notepad ("finance_home_updater_prefs") on the phone for update settings.
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_home_updater_prefs", Context.MODE_PRIVATE)
    // Tool that converts JSON text from the internet into Kotlin data objects.
    private val gson = Gson()

    /**
     * Dedicated streaming client for downloading large APK files:
     * - Long timeouts (10 minutes) so slow mobile/Wi-Fi connections never drop mid-download
     * - No HttpLoggingInterceptor(Level.BODY), which buffers the entire 28MB in memory and freezes progress
     * - Automatic SSL and HTTP redirect following
     */
    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(45, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(10, TimeUnit.MINUTES)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * Saved setting keys and the default GitHub repository (`owner/repo`) where updates live.
     */
    companion object {
        private const val KEY_UPDATE_REPO = "update_repo"
        private const val KEY_AUTO_CHECK = "auto_check_updates"
        private const val KEY_LAST_CHECK_TIME = "last_check_time"
        // Default GitHub location checked for new releases; safe to change if you fork the app.
        const val DEFAULT_REPO = "psethmalone/FinancialApp"
    }

    /** Returns the saved GitHub repo or update URL, falling back to [DEFAULT_REPO]. */
    fun getUpdateRepo(): String {
        return prefs.getString(KEY_UPDATE_REPO, DEFAULT_REPO) ?: DEFAULT_REPO
    }

    /** Saves a new GitHub repo or custom update URL after trimming extra spaces. */
    fun setUpdateRepo(repo: String) {
        prefs.edit().putString(KEY_UPDATE_REPO, repo.trim()).apply()
    }

    /** Returns `true` if the app should automatically check for updates on launch (default: `true`). */
    fun isAutoCheckEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_CHECK, true)
    }

    /** Turns automatic update checking on or off and saves the choice to phone storage. */
    fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
    }

    /** Returns the timestamp (in milliseconds) of the last update check, or `0L` if never checked. */
    fun getLastCheckTime(): Long {
        return prefs.getLong(KEY_LAST_CHECK_TIME, 0L)
    }

    /**
     * Cleans up user-typed GitHub URLs (like `https://github.com/user/repo.git`) into the short
     * `owner/repo` format needed by GitHub's release endpoints.
     */
    fun cleanGithubRepo(input: String): String {
        val trimmed = input.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.github.com/")
            .removePrefix("github.com/")
            .removeSuffix(".git")
            .trim('/')
        val segments = trimmed.split('/')
        return if (segments.size >= 2) {
            "${segments[0]}/${segments[1]}"
        } else {
            trimmed
        }
    }

    /**
     * Checks remote source (GitHub Releases or JSON manifest) for a newer app version.
     *
     * Marked `suspend` and switched to `Dispatchers.IO` so network calls run in the background
     * without freezing the screen.
     *
     * @param repoOrUrlOverride Optional temporary repo/URL to test instead of the saved setting.
     * @return `Result.success(AppUpdateInfo)` if checked cleanly, or `Result.failure(error)` on failure.
     */
    suspend fun checkForUpdate(repoOrUrlOverride: String? = null): Result<AppUpdateInfo?> =
        withContext(Dispatchers.IO) {
            try {
                // Record the check time now so the UI knows when we last checked.
                val source = (repoOrUrlOverride ?: getUpdateRepo()).trim()
                prefs.edit().putLong(KEY_LAST_CHECK_TIME, System.currentTimeMillis()).apply()

                // Decide whether to talk to GitHub Releases or download a custom JSON manifest URL.
                val isGithub = source.contains("github.com", ignoreCase = true) || !source.startsWith("http")
                if (isGithub) {
                    checkGithubRelease(cleanGithubRepo(source))
                } else {
                    checkCustomUrl(source)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Looks up the latest GitHub release, trying GitHub's JSON API first and falling back to a
     * direct web redirect if the API rate-limit is reached or fails.
     */
    private fun checkGithubRelease(repo: String): Result<AppUpdateInfo?> {
        val cleanRepo = cleanGithubRepo(repo)
        val apiUrl = "https://api.github.com/repos/$cleanRepo/releases/latest"

        // Strategy 1: Attempt GitHub API request
        try {
            val request = Request.Builder()
                .url(apiUrl)
                .addHeader("Accept", "application/vnd.github.v3+json")
                .addHeader("User-Agent", "FinanceHome-Android-App")
                .build()

            val response = okHttpClient.newCall(request).execute()
            if (response.isSuccessful) {
                val json = response.body?.string()
                if (json != null) {
                    // Convert the JSON response into our GithubReleaseResponse model and find the .apk file.
                    val release = gson.fromJson(json, GithubReleaseResponse::class.java)
                    val apkAsset = release.assets?.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                    if (apkAsset != null) {
                        // Strip leading "v" (e.g. "v1.2.3" -> "1.2.3") and compare against installed version.
                        val remoteVersionName = release.tagName.removePrefix("v").removePrefix("V")
                        val isNewer = VersionComparator.isRemoteNewer(remoteVersionName, BuildConfig.VERSION_NAME)
                        return Result.success(
                            AppUpdateInfo(
                                versionName = remoteVersionName,
                                versionCode = 0,
                                releaseNotes = release.body?.takeIf { it.isNotBlank() }
                                    ?: release.name
                                    ?: "Version $remoteVersionName is available.",
                                downloadUrl = apkAsset.downloadUrl,
                                fileSizeBytes = apkAsset.size,
                                isNewer = isNewer
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // API failed or timed out — seamlessly try direct redirect fallback
        }

        // Strategy 2: Direct GitHub redirect fallback (no 60 req/hr rate limiting, always works!)
        return checkGithubDirectRedirect(cleanRepo)
    }

    /**
     * Fallback when GitHub's API is unavailable: sends a lightweight HEAD request to `/releases/latest`
     * with redirects disabled so GitHub's "Location" header tells us the newest version tag.
     */
    private fun checkGithubDirectRedirect(cleanRepo: String): Result<AppUpdateInfo?> {
        try {
            val directClient = okHttpClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

            val url = "https://github.com/$cleanRepo/releases/latest"
            val request = Request.Builder()
                .url(url)
                .head()
                .addHeader("User-Agent", "FinanceHome-Android-App")
                .build()

            val response = directClient.newCall(request).execute()
            val redirectLocation = response.header("Location")
            if (redirectLocation != null && (response.code in 300..399)) {
                val tagName = redirectLocation.substringAfterLast("/")
                val remoteVersionName = tagName.removePrefix("v").removePrefix("V")
                val isNewer = VersionComparator.isRemoteNewer(remoteVersionName, BuildConfig.VERSION_NAME)
                val downloadUrl = resolveExpandedAssetApkUrl(cleanRepo, tagName)
                    ?: "https://github.com/$cleanRepo/releases/download/$tagName/app-debug.apk"
                return Result.success(
                    AppUpdateInfo(
                        versionName = remoteVersionName,
                        versionCode = 0,
                        releaseNotes = "New version $remoteVersionName is ready on GitHub.",
                        downloadUrl = downloadUrl,
                        fileSizeBytes = 0L,
                        isNewer = isNewer
                    )
                )
            }
            return Result.failure(Exception("Could not query latest release from GitHub (status ${response.code})."))
        } catch (e: Exception) {
            return Result.failure(e)
        }
    }

    /**
     * Fetches GitHub's `expanded_assets` HTML snippet for [tagName] and extracts the exact `.apk`
     * download link so non-standard APK filenames still resolve cleanly.
     */
    private fun resolveExpandedAssetApkUrl(cleanRepo: String, tagName: String): String? {
        return try {
            val assetsUrl = "https://github.com/$cleanRepo/releases/expanded_assets/$tagName"
            val req = Request.Builder()
                .url(assetsUrl)
                .addHeader("User-Agent", "FinanceHome-Android-App")
                .build()
            val resp = okHttpClient.newCall(req).execute()
            if (!resp.isSuccessful) return null
            val html = resp.body?.string() ?: return null
            val apkHref = Regex("""href="([^"]*?/releases/download/[^"]+?\.apk)"""", RegexOption.IGNORE_CASE)
                .find(html)
                ?.groupValues
                ?.getOrNull(1)
                ?: return null
            if (apkHref.startsWith("http")) apkHref else "https://github.com$apkHref"
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Fetches a custom JSON manifest file from [url] (for self-hosted updates outside GitHub)
     * and compares its `versionCode` / `versionName` against the installed app.
     */
    private fun checkCustomUrl(url: String): Result<AppUpdateInfo?> {
        val request = Request.Builder()
            .url(url)
            .addHeader("User-Agent", "FinanceHome-Android-App")
            .build()

        val response = okHttpClient.newCall(request).execute()
        if (!response.isSuccessful) {
            return Result.failure(Exception("Server returned error ${response.code}: ${response.message}"))
        }

        val json = response.body?.string()
            ?: return Result.failure(Exception("Empty response received from server"))

        val manifest = gson.fromJson(json, GenericUpdateManifest::class.java)
        val isNewer = if (manifest.versionCode > 0) {
            manifest.versionCode > BuildConfig.VERSION_CODE
        } else {
            VersionComparator.isRemoteNewer(manifest.versionName, BuildConfig.VERSION_NAME)
        }

        val info = AppUpdateInfo(
            versionName = manifest.versionName,
            versionCode = manifest.versionCode,
            releaseNotes = manifest.releaseNotes ?: "Update available.",
            downloadUrl = manifest.downloadUrl,
            fileSizeBytes = manifest.fileSizeBytes,
            isNewer = isNewer
        )

        return Result.success(info)
    }

    /**
     * Downloads the APK file to local app cache with verified integrity and chunked streaming.
     *
     * Returns a Kotlin `Flow<DownloadState>`—think of a `Flow` like a live stream of status updates
     * (`Idle`, `Progress(percentage)`, `Success(file)`, or `Error`) that the UI listens to as the
     * file downloads in 16 KB chunks on a background thread (`Dispatchers.IO`).
     */
    fun downloadApk(downloadUrl: String): Flow<DownloadState> = flow {
        emit(DownloadState.Idle)
        try {
            // Prepare a clean destination file inside the app's temporary cache folder.
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val destFile = File(updatesDir, "app-update.apk")
            if (destFile.exists()) {
                destFile.delete()
            }

            val request = Request.Builder()
                .url(downloadUrl)
                .addHeader("User-Agent", "FinanceHome-Android-App")
                .build()

            val response = downloadClient.newCall(request).execute()
            if (!response.isSuccessful) {
                emit(DownloadState.Error("Download failed with HTTP ${response.code}"))
                return@flow
            }

            val responseBody = response.body
                ?: throw IllegalStateException("Empty response body from download")

            val totalBytes = responseBody.contentLength()
            var downloadedBytes = 0L

            // Stream the download in 16 KB chunks so memory usage stays tiny and progress updates smoothly.
            val buffer = ByteArray(16384)
            var bytesRead: Int
            val inputStream: InputStream = responseBody.byteStream()
            val outputStream = FileOutputStream(destFile)

            var lastReportedPercent = -1

            // `.use { ... }` automatically closes the file and network streams even if an error occurs.
            try {
                outputStream.use { out ->
                    inputStream.use { `in` ->
                        while (`in`.read(buffer).also { bytesRead = it } != -1) {
                            currentCoroutineContext().ensureActive()
                            out.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead

                            val percent = if (totalBytes > 0) {
                                ((downloadedBytes * 100) / totalBytes).toInt()
                            } else {
                                0
                            }

                            // Only emit a new progress update when the whole percentage number actually changes.
                            if (percent != lastReportedPercent) {
                                lastReportedPercent = percent
                                emit(
                                    DownloadState.Progress(
                                        percentage = percent,
                                        bytesDownloaded = downloadedBytes,
                                        totalBytes = totalBytes
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                // Clean up partial download when the user cancels in-flight, then rethrow cancellation.
                destFile.delete()
                throw ce
            }

            // Verify completed size if Content-Length was provided
            if (totalBytes > 0 && downloadedBytes < totalBytes) {
                destFile.delete()
                emit(DownloadState.Error("Download interrupted ($downloadedBytes / $totalBytes bytes). Please retry."))
                return@flow
            }

            // Verify package integrity using Android's PackageManager
            val packageInfo = context.packageManager.getPackageArchiveInfo(destFile.absolutePath, 0)
            if (packageInfo == null) {
                destFile.delete()
                emit(DownloadState.Error("Downloaded update is invalid or corrupted. Please retry."))
                return@flow
            }

            emit(DownloadState.Success(destFile))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            emit(DownloadState.Error(e.localizedMessage ?: "Unknown download error"))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Checks if a valid APK update file is already cached from an earlier download.
     * If [expectedVersionName] is supplied and doesn't match the cached file, deletes the stale APK.
     */
    fun getCachedApk(expectedVersionName: String? = null): File? {
        val file = File(context.cacheDir, "updates/app-update.apk")
        if (!file.exists() || file.length() == 0L) return null
        val pkgInfo = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0) ?: return null
        if (expectedVersionName != null) {
            val cleanExpected = expectedVersionName.removePrefix("v").removePrefix("V").trim()
            val cleanActual = (pkgInfo.versionName ?: "").removePrefix("v").removePrefix("V").trim()
            if (cleanExpected.isNotEmpty() && cleanActual.isNotEmpty() && cleanExpected != cleanActual) {
                file.delete()
                return null
            }
        }
        return file
    }

    /** Deletes any cached update installer file to free up temporary storage space. */
    fun clearCachedApk() {
        val file = File(context.cacheDir, "updates/app-update.apk")
        if (file.exists()) {
            file.delete()
        }
    }
}
