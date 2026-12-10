/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     A tiny navigation "address card" used by Android's Navigation 3 template. It represents the
 *     main route key of the app.
 * (b) How it connects to the rest of the app:
 *     - Works alongside the template screen files (such as MainScreen.kt) as a typed route marker
 *       that implements NavKey and can be saved across app restarts via "@Serializable".
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Leave this file alone unless you are adding new Navigation 3 route objects.
 */
package com.example.financehome

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Route key representing the main destination in a Navigation 3 back stack.
 * "data object" means there is only one shared instance of this route, and "@Serializable"
 * allows Android to save and restore it if the system temporarily closes the app in the background.
 */
@Serializable data object Main : NavKey
