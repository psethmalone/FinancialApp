/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: DataRepository.kt
 * ============================================================================
 * (a) What this file is:
 *     A simple starter/template "data repository" file left over from the app's
 *     initial project setup. In Android apps, a "Repository" is the middleman
 *     that fetches data from storage or the internet and hands it cleanly to
 *     the screens.
 *
 * (b) How it connects to the rest of the app:
 *     Most of the real financial data in this app is served directly through
 *     AppDatabase and the DAOs in `data/local/`. This file defines a lightweight
 *     example interface (`DataRepository`) and a sample implementation
 *     (`DefaultDataRepository`).
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Nothing here needs editing for normal app features,
 *       though changing `"Android"` in the sample list only changes what this
 *       placeholder emits.
 *     - Leave alone: Keep the `interface DataRepository` name and `val data`
 *       signature intact in case any template tests reference it.
 * ============================================================================
 */
package com.example.financehome.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * A blueprint (interface) describing any repository that provides a live stream
 * (`Flow`) of text items (`List<String>`).
 */
interface DataRepository {
  // A `Flow` is like a live conveyor belt: whenever new data is ready, it
  // automatically pushes an updated list to whatever screen is listening.
  val data: Flow<List<String>>
}

/**
 * Default placeholder implementation of [DataRepository] that sends out a
 * single fixed list containing `"Android"`.
 */
class DefaultDataRepository : DataRepository {
  // `flow { emit(...) }` creates a simple stream that immediately sends one list.
  override val data: Flow<List<String>> = flow { emit(listOf("Android")) }
}
