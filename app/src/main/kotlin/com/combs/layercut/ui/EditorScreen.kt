package com.combs.layercut.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.combs.layercut.CompositionFactory
import com.combs.layercut.EditorViewModel
import com.combs.layercut.PreviewController
import com.combs.layercut.R
import com.combs.layercut.core.CanvasAspect
import com.combs.layercut.core.formatTimecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val PREVIEW_SHORT_SIDE = 540
private val PREVIEW_HEIGHT = 280.dp
private const val REBUILD_DEBOUNCE_MS = 250L
private const val PLAYHEAD_POLL_MS = 33L
private const val AUDIO_MIME = "audio/*"
private const val ZOOM_STEP = 1.5f
private const val MIN_ZOOM = 0.25f
private const val MAX_ZOOM = 8f

@OptIn(UnstableApi::class)
@Composable
fun EditorScreen(viewModel: EditorViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var playheadMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var showText by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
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

    val pickVisual = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) viewModel.importVisual(uris, playheadMs)
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAudio(uri, playheadMs)
    }
    val pickWatermark = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.setWatermark(uri)
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.toggleRecording(playheadMs) else viewModel.micPermissionDenied()
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startExport()
    }

    fun has(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    val startExport = {
        val needsStorage = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !has(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (needsStorage) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else viewModel.startExport()
    }
    val toggleRecording = {
        if (state.recording || has(Manifest.permission.RECORD_AUDIO)) {
            viewModel.toggleRecording(playheadMs)
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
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
        onMoveToTrack = viewModel::moveToTrack,
        onNudgeTrimStart = viewModel::nudgeTrimStart,
        onNudgeTrimEnd = viewModel::nudgeTrimEnd,
        onNudgeMove = viewModel::nudgeMove,
    )
    val inspectorActions = InspectorActions(
        onAdjust = viewModel::adjustSelected,
        onSpeed = viewModel::setSpeedSelected,
        onTransform = { viewModel.transformSelected(playheadMs, it) },
        onAddKeyframe = { viewModel.addKeyframeSelected(playheadMs) },
        onRemoveKeyframe = { viewModel.removeKeyframeSelected(playheadMs) },
        onDetachAudio = viewModel::detachAudioSelected,
    )
    val selected = state.selectedClipId?.let { state.project.findClip(it)?.second }

    ExportDialog(state.export, onCancel = viewModel::cancelExport, onDismiss = viewModel::dismissExport)
    if (showText) {
        AddTextDialog(
            onAdd = {
                viewModel.addText(it, playheadMs)
                showText = false
            },
            onDismiss = { showText = false },
        )
    }
    if (showStickers) {
        StickerDialog(
            onPick = {
                viewModel.addSticker(it, playheadMs)
                showStickers = false
            },
            onDismiss = { showStickers = false },
        )
    }
    if (showSettings) {
        SettingsSheet(
            project = state.project,
            onChange = viewModel::editProject,
            onPickWatermark = {
                pickWatermark.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDismiss = { showSettings = false },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.safeDrawingPadding(),
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.importing > 0) {
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.importing, state.importing))
            }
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

            ProjectToolbar(
                recording = state.recording,
                onProjects = viewModel::closeProject,
                onAddMedia = { pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                onAddAudio = { pickAudio.launch(arrayOf(AUDIO_MIME)) },
                onAddText = { showText = true },
                onAddSticker = { showStickers = true },
                onRecord = toggleRecording,
                onSettings = { showSettings = true },
                onExport = startExport,
            )
            EditToolbar(
                onSplit = { viewModel.splitSelected(playheadMs) },
                onDuplicate = viewModel::duplicateSelected,
                onFreeze = { viewModel.freezeSelected(playheadMs) },
                onDelete = viewModel::deleteSelected,
                onUndo = viewModel::undo,
                onZoomOut = { zoom = (zoom / ZOOM_STEP).coerceAtLeast(MIN_ZOOM) },
                onZoomIn = { zoom = (zoom * ZOOM_STEP).coerceAtMost(MAX_ZOOM) },
            )

            TimelineView(
                project = state.project,
                selectedClipId = state.selectedClipId,
                activeTrackId = state.activeTrackId,
                playheadMs = playheadMs,
                actions = timelineActions,
                zoom = zoom,
            )

            if (selected != null) Inspector(selected, playheadMs, inspectorActions)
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
            .height(PREVIEW_HEIGHT)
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
private fun ProjectToolbar(
    recording: Boolean,
    onProjects: () -> Unit,
    onAddMedia: () -> Unit,
    onAddAudio: () -> Unit,
    onAddText: () -> Unit,
    onAddSticker: () -> Unit,
    onRecord: () -> Unit,
    onSettings: () -> Unit,
    onExport: () -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onProjects) { Text(stringResource(R.string.projects)) }
        FilledTonalButton(onClick = onAddMedia) { Text(stringResource(R.string.add_media)) }
        FilledTonalButton(onClick = onAddAudio) { Text(stringResource(R.string.add_audio)) }
        FilledTonalButton(onClick = onAddText) { Text(stringResource(R.string.add_text)) }
        FilledTonalButton(onClick = onAddSticker) { Text(stringResource(R.string.add_sticker)) }
        FilledTonalButton(onClick = onRecord) {
            Text(stringResource(if (recording) R.string.stop_recording else R.string.voiceover))
        }
        FilledTonalButton(onClick = onSettings) { Text(stringResource(R.string.settings)) }
        Button(onClick = onExport) { Text(stringResource(R.string.export)) }
    }
}

@Composable
private fun EditToolbar(
    onSplit: () -> Unit,
    onDuplicate: () -> Unit,
    onFreeze: () -> Unit,
    onDelete: () -> Unit,
    onUndo: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onSplit) { Text(stringResource(R.string.split)) }
        FilledTonalButton(onClick = onDuplicate) { Text(stringResource(R.string.duplicate)) }
        FilledTonalButton(onClick = onFreeze) { Text(stringResource(R.string.freeze)) }
        FilledTonalButton(onClick = onDelete) { Text(stringResource(R.string.delete_clip)) }
        FilledTonalButton(onClick = onUndo) { Text(stringResource(R.string.undo)) }
        FilledTonalButton(onClick = onZoomOut) { Text(stringResource(R.string.zoom_out)) }
        FilledTonalButton(onClick = onZoomIn) { Text(stringResource(R.string.zoom_in)) }
    }
}
