/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     A starter "template" screen left over from the initial Android project setup. It shows how
 *     a Compose screen watches a ViewModel's StateFlow and displays Loading, Success, or Error.
 *     (The real app's main screen with the 5 tabs is in Navigation.kt and ui/dashboard/.)
 * (b) How it connects to the rest of the app:
 *     - Reads live state from MainScreenViewModel.kt using collectAsStateWithLifecycle().
 *     - Uses FinanceHomeTheme (from ui/theme/Theme.kt) inside MainScreenPreview() so Android
 *       Studio can render a design preview without running the full app.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: button text ("OK"), spacing values (8.dp, 24.dp), or preview sample data.
 *     - Leave alone: function signatures if any tests or previews reference them.
 */
package com.example.financehome.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.example.financehome.R
import com.example.financehome.data.DefaultDataRepository
import com.example.financehome.ui.theme.FinanceHomeTheme

/**
 * Stateful starter composable that connects to [MainScreenViewModel] and switches between
 * a spinning loader, the main list, or an error message.
 *
 * @param onItemClick Callback triggered with a [NavKey] when an item is tapped.
 * @param modifier Standard Compose modifier for sizing/padding.
 * @param viewModel Data holder that supplies [MainScreenUiState].
 */
@Composable
fun MainScreen(
  onItemClick: (NavKey) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: MainScreenViewModel = viewModel { MainScreenViewModel(DefaultDataRepository()) },
) {
  // Watches the ViewModel's StateFlow safely while the screen is visible on phone.
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  when (val state = uiState) {
    MainScreenUiState.Loading -> {
      // Box centers the spinning progress indicator in the middle of the screen.
      Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
      ) {
        CircularProgressIndicator()
      }
    }
    is MainScreenUiState.Success -> {
      // Once data arrives, render the stateless UI version of MainScreen below.
      MainScreen(data = state.data, modifier = modifier)
    }
    is MainScreenUiState.Error -> {
      Text("Error loading data: ${state.throwable.message}")
    }
  }
}

/**
 * Stateless template layout showing a top app bar, a vertical list of greetings, and a button.
 *
 * @param data List of text names to display on screen.
 * @param modifier Standard Compose modifier.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreen(data: List<String>, modifier: Modifier = Modifier) {
  // Scaffold provides a standard top bar slot and safe innerPadding for the body below it.
  Scaffold(
    modifier = modifier,
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(stringResource(R.string.app_name)) },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          titleContentColor = MaterialTheme.colorScheme.primary
        )
      )
    }
  ) { innerPadding ->

    // App Content

    // Column stacks each item vertically from top to bottom with 8.dp gaps.
    Column(
      modifier = Modifier.padding(innerPadding),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      data.forEach { Greeting(it) }
      Button(
        modifier = Modifier.padding(24.dp, 24.dp),
        onClick = { /* Button clicked */ }
      ) {
        Text("OK")
      }

      // TODO: Extend app UI with more Jetpack Compose UI elements here

    }
  }
}

/**
 * Small reusable text widget that displays "Hello <name> !" using the theme's bodyLarge style.
 */
@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
  Text(
    text = "Hello $name !",
    modifier = modifier.padding(16.dp, 16.dp),
    style = MaterialTheme.typography.bodyLarge
  )
}

/**
 * Android Studio design-time preview wrapped in [FinanceHomeTheme] so you can inspect the layout
 * in the editor without launching an emulator.
 */
@Preview(showBackground = true, showSystemUi = true)
@Composable
fun MainScreenPreview() {
  FinanceHomeTheme { MainScreen(listOf("Android")) }
}

