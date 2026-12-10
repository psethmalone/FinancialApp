/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     This is the very first piece of FinanceHome code that Android runs when the app starts
 *     (even before any screen appears). Think of it as turning on the building's main power
 *     before opening the front door.
 * (b) How it connects to the rest of the app:
 *     - It turns on Hilt ("@HiltAndroidApp"), which is the app's automatic "parts supplier"
 *       (Dependency Injection). Hilt reads files like DatabaseModule.kt and NetworkModule.kt
 *       and hands out shared tools (like the database or internet client) to screens that need them.
 *     - It calls CrashHandler.init(this) in util/CrashHandler.kt so that if the app ever crashes,
 *       the error message is saved to your phone and shown in a helpful popup next time you open
 *       MainActivity.kt.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Leave this file alone unless you are adding another app-wide startup tool.
 *     - Never remove "@HiltAndroidApp" or ": Application()", or the app's screens will crash on launch.
 */
package com.example.financehome

import android.app.Application
import com.example.financehome.util.CrashHandler
import dagger.hilt.android.HiltAndroidApp

/**
 * The app-wide startup class registered in AndroidManifest.xml.
 *
 * "@HiltAndroidApp" tells the Dagger/Hilt library to build the central container that creates
 * and shares singletons (one-of-a-kind objects like the database) across the whole app.
 */
@HiltAndroidApp
class FinanceHomeApplication : Application() {
    /**
     * Runs automatically one time when Android creates the app process.
     * Calls super.onCreate() so Android finishes its own setup, then initializes CrashHandler.
     */
    override fun onCreate() {
        super.onCreate()
        // Install our global crash safety net before any screen loads, so unexpected errors
        // get recorded instead of disappearing silently.
        CrashHandler.init(this)
    }
}
