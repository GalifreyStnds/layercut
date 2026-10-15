package com.combs.layercut.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.combs.layercut.ExportState
import com.combs.layercut.R

private const val PERCENT = 100

/** Shows export progress, the result, or the failure. Nothing is drawn while idle. */
@Composable
fun ExportDialog(state: ExportState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    when (state) {
        ExportState.Idle -> Unit
        is ExportState.Running -> RunningDialog(state.progress, onCancel)
        is ExportState.Done -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.export_title_done)) },
            text = { Text(stringResource(R.string.export_body_done)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        )
        ExportState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.export_title_failed)) },
            text = { Text(stringResource(R.string.export_body_failed)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        )
    }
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
