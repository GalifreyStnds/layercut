package com.combs.layercut.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.combs.layercut.CompositionFactory
import com.combs.layercut.EditorViewModel
import com.combs.layercut.ExportState
import com.combs.layercut.PreviewController
import com.combs.layercut.R
import com.combs.layercut.core.CanvasAspect
import com.combs.layercut.core.formatTimecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val PREVIEW_SHORT_SIDE = 540
private val PREVIEW_MAX_HEIGHT = 280.dp
private const val REBUILD_DEBOUNCE_MS = 250L
private const val PLAYHEAD_POLL_MS = 33L
private val VISUAL_MIME_TYPES = arrayOf("video/*", "image/*")
private const val AUDIO_MIME = "audio/*"

@OptIn(UnstableApi::class)
@Composable
fun EditorScreen(viewModel: EditorViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var playheadMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    val durationMs = state.project.durationMs

    val preview = remember { PreviewController(context, onError = viewModel::reportPreviewFailure) }
    DisposableEffect(Unit) { onDispose { preview.release() } }

    // Rebuild the preview after edits settle. The delay keeps a drag from rebuilding on every frame.
    LaunchedEffect(state.project) {
        delay(REBUILD_DEBOUNCE_MS)
        playheadMs = playheadMs.coerceAtMost(durationMs)
        val composition = withContext(Dispatchers.Default) {
            CompositionFactory.build(context, state.project, PREVIEW_SHORT_SIDE)
        }
        preview.load(composition, durationMs, playheadMs, playWhenReady = playing)
    }

    LaunchedEffect(playing) {
        while (playing) {
            playheadMs = preview.positionMs
            if (playheadMs >= durationMs) playing = false
            delay(PLAYHEAD_POLL_MS)
        }
    }

    BackHandler(onBack = viewModel::closeProject)

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startExport()
    }
    val startExport: () -> Unit = {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else viewModel.startExport()
    }
    ExportDialog(state.export, onCancel = viewModel::cancelExport, onDismiss = viewModel::dismissExport)

    // Save whenever the app leaves the screen so nothing is lost if Android ends the process.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) viewModel.flush() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val message = state.message
    val messageText = message?.let { stringResource(it) }
    LaunchedEffect(message) {
        if (messageText != null) {
            snackbar.showSnackbar(messageText)
            viewModel.messageShown()
        }
    }

    val pickVisual = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.importVisual(uris, playheadMs)
    }

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAudio(uri, playheadMs)
    }

    val seek: (Long) -> Unit = { ms ->
        playheadMs = ms.coerceIn(0L, durationMs)
        preview.seekTo(playheadMs)
    }

    val timelineActions = TimelineActions(
        onSelectClip = viewModel::selectClip,
        onSelectTrack = viewModel::setActiveTrack,
        onSeek = seek,
        onGestureStart = viewModel::beginGesture,
        onTrimStartTo = viewModel::trimStartTo,
        onTrimEndTo = viewModel::trimEndTo,
        onMoveTo = viewModel::moveTo,
        onNudgeTrimStart = viewModel::nudgeTrimStart,
        onNudgeTrimEnd = viewModel::nudgeTrimEnd,
        onNudgeMove = viewModel::nudgeMove,
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.safeDrawingPadding(),
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PreviewSurface(preview, state.project.canvas, isEmpty = durationMs == 0L)

            TransportBar(
                playing = playing,
                playheadMs = playheadMs,
                durationMs = durationMs,
                onTogglePlay = {
                    if (playing) preview.pause() else preview.play()
                    playing = !playing
                },
                onSeek = seek,
            )

            Toolbar(
                onProjects = viewModel::closeProject,
                onExport = startExport,
                onAddMedia = { pickVisual.launch(VISUAL_MIME_TYPES) },
                onAddAudio = { pickAudio.launch(arrayOf(AUDIO_MIME)) },
                onSplit = { viewModel.splitSelected(playheadMs) },
                onDelete = viewModel::deleteSelected,
                onUndo = viewModel::undo,
            )

            TimelineView(
                project = state.project,
                selectedClipId = state.selectedClipId,
                activeTrackId = state.activeTrackId,
                playheadMs = playheadMs,
                actions = timelineActions,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewSurface(preview: PreviewController, canvas: CanvasAspect, isEmpty: Boolean) {
    val description = stringResource(R.string.preview_description)
    Box(
        Modifier
            .fillMaxWidth()
            .height(PREVIEW_MAX_HEIGHT)
            .background(Color.DarkGray),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx -> SurfaceView(ctx).also(preview::attach) },
            modifier = Modifier
                .aspectRatio(canvas.widthRatio.toFloat() / canvas.heightRatio)
                .background(Color.Black)
                .semantics { contentDescription = description },
        )
        if (isEmpty) {
            Text(
                text = stringResource(R.string.empty_hint),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun TransportBar(
    playing: Boolean,
    playheadMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val seekLabel = stringResource(R.string.seek_label)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onTogglePlay, enabled = durationMs > 0) {
            Text(stringResource(if (playing) R.string.pause else R.string.play))
        }
        Text(
            text = "${formatTimecode(playheadMs)} / ${formatTimecode(durationMs)}",
            style = MaterialTheme.typography.labelLarge,
        )
        Slider(
            value = playheadMs.toFloat(),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            enabled = durationMs > 0,
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = seekLabel },
        )
    }
}

@Composable
private fun Toolbar(
    onProjects: () -> Unit,
    onExport: () -> Unit,
    onAddMedia: () -> Unit,
    onAddAudio: () -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    onUndo: () -> Unit,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(onClick = onProjects) { Text(stringResource(R.string.projects)) }
        Button(onClick = onExport) { Text(stringResource(R.string.export)) }
        FilledTonalButton(onClick = onAddMedia) { Text(stringResource(R.string.add_media)) }
        FilledTonalButton(onClick = onAddAudio) { Text(stringResource(R.string.add_audio)) }
        FilledTonalButton(onClick = onSplit) { Text(stringResource(R.string.split)) }
        FilledTonalButton(onClick = onDelete) { Text(stringResource(R.string.delete_clip)) }
        FilledTonalButton(onClick = onUndo) { Text(stringResource(R.string.undo)) }
    }
}
