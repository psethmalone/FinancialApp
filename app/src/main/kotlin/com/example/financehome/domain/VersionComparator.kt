/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file compares app version numbers (like "1.4.2" vs "1.5.0" or "v2.0.1-beta") to decide
 * whether a newly released update is actually newer than the version currently installed on your phone.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Keeping version-comparison logic in a tiny, pure Kotlin file outside of UI screens means it
 * doesn't depend on Android screen widgets and can be unit-tested quickly and reused anywhere.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - The app update checker (ViewModel / Repository) calls `VersionComparator.isRemoteNewer(remote, current)`
 *   before showing an "Update Available" banner or downloading a new APK with `AppInstaller`.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Nothing normally needs editing here unless your version format changes from `major.minor.patch`.
 * - LEAVE ALONE: `package`, `object VersionComparator`, and `isRemoteNewer` signature.
 */
package com.example.financehome.domain

/**
 * Pure utility object for comparing semantic version strings (such as "v1.2.3").
 */
object VersionComparator {

    /**
     * Compares [remote] version string (from GitHub / server) against [current] installed version string.
     * Returns `true` only if [remote] is strictly newer than [current].
     *
     * Calls [cleanVersion] on both strings first so prefixes like "v" or suffixes like "-beta"
     * do not confuse the numeric comparison.
     */
    fun isRemoteNewer(remote: String, current: String): Boolean {
        // Strip prefixes/suffixes and split into numeric pieces like ["1", "4", "2"].
        val cleanRemote = cleanVersion(remote)
        val cleanCurrent = cleanVersion(current)

        if (cleanRemote.isEmpty() || cleanCurrent.isEmpty()) return false

        // Turn text pieces into numbers (if a piece isn't a number, treat it as 0).
        val remoteParts = cleanRemote.map { it.toIntOrNull() ?: 0 }
        val currentParts = cleanCurrent.map { it.toIntOrNull() ?: 0 }

        // Compare from left to right (major, then minor, then patch), padding shorter versions with 0.
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        // All parts were equal, so remote is not newer.
        return false
    }

    /**
     * Strips leading "v"/"V" and trailing "-beta" or "+build" tags, then splits on dots (".").
     */
    private fun cleanVersion(version: String): List<String> {
        val trimmed = version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split("-")[0]
            .split("+")[0]
        return trimmed.split(".").filter { it.isNotEmpty() }
    }
}
