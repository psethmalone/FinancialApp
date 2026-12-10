/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     FinanceHome's central "font and text-size guide" (Typography). It defines the default
 *     text styles—like font size, line height, weight, and letter spacing—that Material
 *     components use across the app.
 * (b) How it connects to the rest of the app:
 *     - Theme.kt passes this [Typography] object into MaterialTheme(typography = Typography, ...).
 *     - Any screen that writes `style = MaterialTheme.typography.bodyLarge` automatically picks
 *       up the settings defined right here.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - VERY SAFE TO EDIT: You can change fontSize (like 16.sp -> 17.sp), lineHeight, fontWeight,
 *       or uncomment the titleLarge / labelSmall examples below to customize headings and labels
 *       across the whole app at once.
 *     - Leave alone: the variable name "val Typography = Typography(...)" so Theme.kt keeps finding it.
 */
package com.example.financehome.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Set of Material typography styles to start with
/**
 * Shared Material 3 typography scale passed into [FinanceHomeTheme] in Theme.kt.
 * Any style not explicitly overridden here falls back to Material 3's built-in defaults.
 */
val Typography =
  Typography(
    // Standard paragraph / body text style used throughout screens when bodyLarge is selected.
    bodyLarge =
      TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
      )
    /* Other default text styles to override
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
    */
  )
