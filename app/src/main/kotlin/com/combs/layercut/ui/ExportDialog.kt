package com.combs.layercut.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.combs.layercut.ExportState
import com.combs.layercut.R
import com.combs.layercut.core.ExportSettings

private const val PERCENT = 100
private const val VIDEO_MIME = "video/mp4"

/** Shows export progress, the result, or the failure. Nothing is drawn while idle. */
@Composable
fun ExportDialog(state: ExportState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    when (state) {
        ExportState.Idle -> Unit
        is ExportState.Running -> RunningDialog(state.progress, onCancel)
        is ExportState.Done -> DoneDialog(state.uri, onDismiss)
        ExportState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.export_title_failed)) },
            text = { Text(stringResource(R.string.export_body_failed)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        )
    }
}

/** Export quality, shown right before rendering so the settings are never a surprise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(settings: ExportSettings, onChange: (ExportSettings) -> Unit, onExport: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Heading(R.string.export_settings_title)
            ExportChoices(settings, onChange)
            Button(onClick = onExport, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(stringResource(R.string.export_now))
            }
        }
    }
}

@Composable
private fun DoneDialog(uri: Uri, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // The chooser lets another app read this one file, and copes with a phone that has no matching app.
    fun open(intent: Intent) {
        context.startActivity(Intent.createChooser(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_title_done)) },
        text = { Text(stringResource(R.string.export_body_done)) },
        confirmButton = {
            TextButton(onClick = { open(Intent(Intent.ACTION_SEND).setType(VIDEO_MIME).putExtra(Intent.EXTRA_STREAM, uri)) }) {
                Text(stringResource(R.string.share))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                TextButton(onClick = { open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, VIDEO_MIME)) }) {
                    Text(stringResource(R.string.play))
                }
            }
        },
    )
}

@Composable
private fun RunningDialog(progress: Float, onCancel: () -> Unit) {
    // Exports are long. Keep the screen on so the phone does not sleep mid-render.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val percent = (progress * PERCENT).toInt().coerceIn(0, PERCENT)
    val description = stringResource(R.string.export_progress, percent)
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.export_title_running)) },
        text = {
            Column {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = description },
                )
                Text(description)
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
