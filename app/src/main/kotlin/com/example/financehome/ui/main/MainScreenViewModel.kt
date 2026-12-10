/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     The starter template ViewModel paired with MainScreen.kt. A ViewModel acts as the "middle
 *     manager" between raw data (a Repository) and the visual screen: it prepares data for display
 *     and survives screen rotations without losing state.
 * (b) How it connects to the rest of the app:
 *     - Reads a stream of items from [DataRepository], converts it into a live [StateFlow] of
 *       [MainScreenUiState] (Loading, Success, or Error), and hands it to MainScreen.kt.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Leave this file alone unless you are modifying the starter MainScreen.kt template.
 */
package com.example.financehome.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.DataRepository
import com.example.financehome.ui.main.MainScreenUiState.Success
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * ViewModel for the starter [MainScreen] template.
 *
 * @param dataRepository Source that streams list data to be shown on screen.
 */
class MainScreenViewModel(dataRepository: DataRepository) : ViewModel() {
  /**
   * A [StateFlow] that automatically pushes Loading -> Success (or Error) updates to the UI
   * whenever [DataRepository.data] emits new values.
   */
  val uiState: StateFlow<MainScreenUiState> =
    dataRepository.data
      // Wrap each emitted list inside MainScreenUiState.Success.
      .map<List<String>, MainScreenUiState>(::Success)
      // If reading fails, convert the crash into a safe Error state instead of crashing the app.
      .catch { emit(MainScreenUiState.Error(it)) }
      // Keep the stream active for 5 seconds after the screen leaves view, starting in Loading.
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MainScreenUiState.Loading)
}

/**
 * Represents the three possible states of [MainScreen]: still loading, failed with an error,
 * or succeeded with data ready to display.
 */
sealed interface MainScreenUiState {
  /** Shown while waiting for the first data emission. */
  object Loading : MainScreenUiState

  /** Shown if an exception occurred while loading data. */
  data class Error(val throwable: Throwable) : MainScreenUiState

  /** Shown once data is ready to display on screen. */
  data class Success(val data: List<String>) : MainScreenUiState
}
