/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     The "New Update Available" popup dialog shown inside the app when a newer APK version is
 *     found (for example from GitHub releases). It displays release notes, shows a live download
 *     progress bar, and launches the Android installer when the download finishes.
 * (b) How it connects to the rest of the app:
 *     - Reads [AppUpdateInfo] and [DownloadState] from data/model/ and current version info from
 *       BuildConfig.VERSION_NAME.
 *     - Calls [AppInstaller] (in domain/AppInstaller.kt) to check if Android allows installing
 *       APKs from FinanceHome and to trigger the system package installer.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: visible dialog text ("Update Available", "Download & Install", "Install Now",
 *       "Later", "Retry"), spacing, corner roundness (RoundedCornerShape), and max height (160.dp).
 *     - Leave alone: the [DownloadState] `when` branches and [AppInstaller] permission/install calls.
 */
package com.example.financehome.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.BuildConfig
import com.example.financehome.data.model.AppUpdateInfo
import com.example.financehome.data.model.DownloadState
import com.example.financehome.domain.AppInstaller
import java.io.File
import java.util.Locale

/**
 * Popup dialog guiding the user through viewing release notes, downloading an app update APK,
 * and launching Android's installer.
 *
 * @param updateInfo Version number, file size, and release notes for the available update.
 * @param downloadState Current step of the download (Idle, Progress, Success, or Error).
 * @param onStartDownload Callback to begin or retry downloading the APK.
 * @param onDismiss Callback to close the dialog (blocked while an active download is in progress).
 * @param modifier Standard Compose modifier.
 */
@Composable
fun UpdateDialog(
    updateInfo: AppUpdateInfo,
    downloadState: DownloadState,
    onStartDownload: () -> Unit,
    onDismiss: () -> Unit,
    onCancelDownload: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // LocalContext gives us the Android Context needed for Toasts and starting the installer screen.
    val context = LocalContext.current
    // Remembers scroll position inside the release notes box.
    val scrollState = rememberScrollState()

    AlertDialog(
        onDismissRequest = {
            // Allow dismissing into the background even during download so the user is never trapped.
            onDismiss()
        },
        icon = {
            // Circular badge behind the top system-update icon.
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
        },
        title = {
            // Column stacks the main heading above the "New version vs Current version" subtitle.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Update Available",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Version ${updateInfo.versionName}  •  Current: v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            // Column stacks file size, scrollable release notes, and current download status vertically.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (updateInfo.fileSizeBytes > 0) {
                    Text(
                        text = "Size: ${formatFileSize(updateInfo.fileSizeBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Release notes box
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .padding(12.dp)
                            .verticalScroll(scrollState)
                    ) {
                        Text(
                            text = "Release Notes:",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = updateInfo.releaseNotes.ifBlank { "Performance improvements and bug fixes." },
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 18.sp
                        )
                    }
                }

                // Download Progress / Status
                // Changes the middle status area based on which DownloadState we are currently in.
                when (downloadState) {
                    is DownloadState.Idle -> {
                        // Ready to download
                    }
                    is DownloadState.Progress -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Convert 0..100 percentage into a 0.0..1.0 fraction for the progress bar.
                            LinearProgressIndicator(
                                progress = { (downloadState.percentage / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            // Row places the percentage on the left and downloaded MB on the right.
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Downloading... ${downloadState.percentage}%",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                if (downloadState.totalBytes > 0) {
                                    Text(
                                        text = "${formatFileSize(downloadState.bytesDownloaded)} / ${formatFileSize(downloadState.totalBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    is DownloadState.Success -> {
                        Text(
                            text = "✓ Download complete. Tap Install below.",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    is DownloadState.Error -> {
                        Text(
                            text = "Error: ${downloadState.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            // Confirm button adapts its label and action to match the current download state.
            when (downloadState) {
                is DownloadState.Idle -> {
                    Button(
                        onClick = onStartDownload,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download & Install")
                    }
                }
                is DownloadState.Progress -> {
                    // Disabled button so the user can't trigger duplicate downloads mid-stream.
                    Button(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Downloading...")
                    }
                }
                is DownloadState.Success -> {
                    Button(
                        onClick = {
                            // Android requires user permission to install APKs outside Google Play.
                            // If not yet allowed, guide the user to Settings; otherwise install now.
                            if (!AppInstaller.canInstallPackages(context)) {
                                android.widget.Toast.makeText(
                                    context,
                                    "Please allow 'Install unknown apps' for FinanceHome, then return to complete installation",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                                context.startActivity(AppInstaller.getInstallPermissionIntent(context))
                            } else {
                                AppInstaller.installApk(context, downloadState.apkFile)
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Install Now")
                    }
                }
                is DownloadState.Error -> {
                    Button(
                        onClick = onStartDownload,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Retry")
                    }
                }
            }
        },
        dismissButton = {
            if (downloadState is DownloadState.Progress) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text("Background")
                    }
                    if (onCancelDownload != null) {
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Later")
                }
            }
        },
        modifier = modifier
    )
}

/**
 * Turns a raw byte count (like 15728640) into a human-friendly size string (like "15.0 MB").
 *
 * @param bytes File size in bytes.
 */
fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}
