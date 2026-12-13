package com.combs.layercut.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import com.combs.layercut.PreviewAudioEngine
import com.combs.layercut.PreviewController
import com.combs.layercut.R
import com.combs.layercut.core.CanvasAspect
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.Ripple
import com.combs.layercut.core.TrackKind
import com.combs.layercut.core.Layers
import com.combs.layercut.core.Project
import com.combs.layercut.core.previewKey
import com.combs.layercut.core.formatTimecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val PREVIEW_SHORT_SIDE = 540
private const val PREVIEW_FPS = 30
private const val REBUILD_DEBOUNCE_MS = 400L
private const val READY_TIMEOUT_MS = 15_000L
private const val PLAYHEAD_POLL_MS = 33L
private const val AUDIO_MIME = "audio/*"
private const val ZOOM_STEP = 1.5f
private const val MIN_ZOOM = 0.25f
private const val MAX_ZOOM = 8f
private val TIMELINE_HEIGHT = 188.dp
private val TIMELINE_HEIGHT_WITH_PANEL = 116.dp
private val PANEL_MAX_HEIGHT = 300.dp
// Narrow enough that a seventh tool peeks in on a phone, which shows the row scrolls.
private val TOOL_WIDTH = 60.dp

@OptIn(UnstableApi::class)
@Composable
fun EditorScreen(viewModel: EditorViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var playheadMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var openTool by remember { mutableStateOf<InspectorTab?>(null) }
    var showText by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    // True from the moment a rebuild starts until the preview is ready. Drives the spinner on the preview.
    var rebuilding by remember { mutableStateOf(false) }
    val durationMs = state.project.durationMs

    val preview = remember {
        PreviewController(
            context,
            onError = {
                rebuilding = false
                viewModel.reportPreviewFailure()
            },
            onReady = { rebuilding = false },
        )
    }
    val audio = remember { PreviewAudioEngine(context) }
    DisposableEffect(Unit) { onDispose { preview.release(); audio.release() } }
    // With no pictures the sound stays inside the preview composition, so the separate engine stays idle.
    val separateAudio = state.project.tracks.any { it.kind == TrackKind.VISUAL && it.clips.isNotEmpty() }
    LaunchedEffect(state.project, separateAudio) {
        if (separateAudio) audio.setProject(state.project) else audio.release()
    }

    // Placement edits (position, size, turn, opacity, animation) update the running preview at once.
    // Anything that changes which media plays rebuilds it after edits settle, so a drag does not
    // rebuild on every frame.
    var loadedKey by remember { mutableStateOf<Pair<Project, Int>?>(null) }
    LaunchedEffect(state.project, state.proxyVersion) {
        val key = state.project.previewKey() to state.proxyVersion
        if (loadedKey == key && preview.isLoaded) {
            preview.updatePlacement(Layers.from(state.project, includeBackdrops = false), state.project.watermark)
            return@LaunchedEffect
        }
        // A finished preview copy swaps in only while paused, so it never interrupts playback.
        val onlyCopyChanged = preview.isLoaded && loadedKey?.first == key.first
        if (onlyCopyChanged) snapshotFlow { playing }.first { !it }
        delay(REBUILD_DEBOUNCE_MS)
        playheadMs = playheadMs.coerceAtMost(durationMs)
        var loaded = false
        try {
            rebuilding = true
            val composition = withContext(Dispatchers.Default) {
                CompositionFactory.build(context, state.project, PREVIEW_SHORT_SIDE, exportFps = PREVIEW_FPS, preview = true)
            }
            loadedKey = key
            preview.load(composition, durationMs, playheadMs, playWhenReady = playing)
            loaded = true
            // The player reports ready through onReady. This timeout only stops a stuck load from locking the editor.
            if (composition != null) delay(READY_TIMEOUT_MS)
            rebuilding = false
        } finally {
            // Cancelled before the load began: nothing is coming to clear the overlay.
            if (!loaded) rebuilding = false
        }
    }

    LaunchedEffect(playing) { viewModel.setPreviewBusy(playing) }

    LaunchedEffect(playing) {
        while (playing) {
            playheadMs = preview.positionMs
            if (playheadMs >= durationMs) playing = false
            // The sound follows the picture, and waits whenever the picture stalls.
            if (separateAudio) audio.tick(playheadMs, playing && preview.isPlaying)
            delay(PLAYHEAD_POLL_MS)
        }
        audio.pauseAll()
    }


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
        if (separateAudio) audio.tick(playheadMs, playing = false)
    }

    val timelineActions = TimelineActions(
        onSelectClip = { id ->
            viewModel.selectClip(id)
            // Selecting a clip also makes its layer the one new media lands on.
            id?.let { state.project.findClip(it)?.first?.id }?.let(viewModel::setActiveTrack)
        },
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
        onAdd = { pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        onSelectGap = viewModel::selectGap,
        snapEdge = { clipId, edgeMs, thresholdMs -> viewModel.snapEdge(clipId, edgeMs, playheadMs, thresholdMs) },
        snapSpan = { clipId, startMs, durationMs, thresholdMs ->
            viewModel.snapSpan(clipId, startMs, durationMs, playheadMs, thresholdMs)
        },
    )
    val inspectorActions = InspectorActions(
        onAdjust = viewModel::adjustSelected,
        onSpeed = viewModel::setSpeedSelected,
        onTransform = { viewModel.transformSelected(playheadMs, it) },
        onAddKeyframe = { viewModel.addKeyframeSelected(playheadMs) },
        onRemoveKeyframe = { viewModel.removeKeyframeSelected(playheadMs) },
        onDetachAudio = viewModel::detachAudioSelected,
        onReset = viewModel::resetSelected,
    )

    val selected = state.selectedClipId?.let { state.project.findClip(it)?.second }
    // A tool panel only makes sense for the clip that opened it.
    LaunchedEffect(state.selectedClipId) { openTool = null }
    val panelTool = openTool.takeIf { selected != null && it in tabsFor(selected) }

    BackHandler {
        when {
            panelTool != null -> openTool = null
            selected != null -> viewModel.selectClip(null)
            else -> viewModel.closeProject()
        }
    }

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

    if (showExport) {
        ExportSheet(
            settings = state.project.export,
            onChange = { settings -> viewModel.editProject { it.copy(export = settings) } },
            onExport = {
                showExport = false
                startExport()
            },
            onDismiss = { showExport = false },
        )
    }

    val addMedia = { pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = Palette.Canvas,
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        modifier = Modifier.safeDrawingPadding(),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TopBar(
                onBack = viewModel::closeProject,
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onSettings = { showSettings = true },
                onExport = { showExport = true },
            )
            if (state.importing > 0) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.importing, state.importing),
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            if (state.proxiesPending > 0) {
                Text(
                    stringResource(R.string.proxy_optimizing, state.proxiesPending),
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                PreviewSurface(preview, state.project.canvas)
                if (durationMs == 0L) EmptyState(onAdd = addMedia)
                if (rebuilding) PreviewBusy(Modifier.align(Alignment.TopEnd))
            }
            TransportBar(
                playing = playing,
                playheadMs = playheadMs,
                durationMs = durationMs,
                onTogglePlay = {
                    if (playing) preview.pause() else preview.play()
                    playing = !playing
                },
                snapEnabled = state.snapEnabled,
                onToggleSnap = viewModel::toggleSnap,
                onZoomOut = { zoom = (zoom / ZOOM_STEP).coerceAtLeast(MIN_ZOOM) },
                onZoomIn = { zoom = (zoom * ZOOM_STEP).coerceAtMost(MAX_ZOOM) },
            )
            TimelineView(
                project = state.project,
                selectedClipId = state.selectedClipId,
                selectedGap = state.selectedGap,
                activeTrackId = state.activeTrackId,
                playheadMs = playheadMs,
                actions = timelineActions,
                zoom = zoom,
                modifier = Modifier.height(if (panelTool != null) TIMELINE_HEIGHT_WITH_PANEL else TIMELINE_HEIGHT),
            )
            if (selected != null && panelTool != null) {
                ToolPanel(panelTool, selected, playheadMs, inspectorActions, onDone = { openTool = null })
            } else {
                ToolStrip(
                    selected = selected,
                    gapSelected = state.selectedGap != null,
                    activeTrackHasGaps = state.project.tracks.firstOrNull { it.id == state.activeTrackId }
                        ?.let { Ripple.gaps(it).isNotEmpty() } == true,
                    recording = state.recording,
                    onOpenTool = { openTool = it },
                    onBack = { viewModel.selectClip(null) },
                    onDeleteGap = viewModel::deleteSelectedGap,
                    onCloseGaps = viewModel::closeGapsOnActiveTrack,
                    onRippleDelete = viewModel::rippleDeleteSelected,
                    onTrimStartToPlayhead = { viewModel.trimStartToPlayhead(playheadMs) },
                    onTrimEndToPlayhead = { viewModel.trimEndToPlayhead(playheadMs) },
                    onAddMedia = addMedia,
                    onAddAudio = { pickAudio.launch(arrayOf(AUDIO_MIME)) },
                    onAddText = { showText = true },
                    onAddSticker = { showStickers = true },
                    onRecord = toggleRecording,
                    onSplit = { viewModel.splitSelected(playheadMs) },
                    onDuplicate = viewModel::duplicateSelected,
                    onFreeze = { viewModel.freezeSelected(playheadMs) },
                    onDelete = viewModel::deleteSelected,
                )
            }
        }
    }
}

/** A small spinner on the preview while it rebuilds. The editor stays usable: a newer edit restarts the rebuild. */
@Composable
private fun PreviewBusy(modifier: Modifier) {
    val label = stringResource(R.string.preview_updating)
    CircularProgressIndicator(
        color = Palette.Accent,
        strokeWidth = 3.dp,
        modifier = modifier.padding(12.dp).size(24.dp).semantics {
            contentDescription = label
            liveRegion = LiveRegionMode.Polite
        },
    )
}

@Composable
private fun TopBar(onBack: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onSettings: () -> Unit, onExport: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(EditorIcons.Back, contentDescription = stringResource(R.string.projects)) }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onUndo) { Icon(EditorIcons.Undo, contentDescription = stringResource(R.string.undo)) }
        IconButton(onClick = onRedo) { Icon(EditorIcons.Redo, contentDescription = stringResource(R.string.redo)) }
        IconButton(onClick = onSettings) { Icon(EditorIcons.Settings, contentDescription = stringResource(R.string.settings)) }
        Button(onClick = onExport, shape = CircleShape, modifier = Modifier.padding(end = 8.dp)) {
            Icon(EditorIcons.Export, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.export), modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewSurface(preview: PreviewController, canvas: CanvasAspect) {
    val description = stringResource(R.string.preview_description)
    AndroidView(
        factory = { ctx -> SurfaceView(ctx).also(preview::attach) },
        // The drawing buffer keeps one size per canvas shape and Android scales it to the view. A paused
        // player draws no new frame when its surface changes size, so opening a tool panel left it black.
        update = { view ->
            val shortest = minOf(canvas.widthRatio, canvas.heightRatio)
            view.holder.setFixedSize(
                PREVIEW_SHORT_SIDE * canvas.widthRatio / shortest,
                PREVIEW_SHORT_SIDE * canvas.heightRatio / shortest,
            )
        },
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .aspectRatio(canvas.widthRatio.toFloat() / canvas.heightRatio)
            .background(Color.Black)
            .semantics { contentDescription = description },
    )
}

/** Shown over the preview before anything has been added. */
@Composable
private fun EmptyState(onAdd: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAdd, shape = CircleShape) {
            Icon(EditorIcons.Media, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.add_media), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun TransportBar(
    playing: Boolean,
    playheadMs: Long,
    durationMs: Long,
    snapEnabled: Boolean,
    onToggleSnap: () -> Unit,
    onTogglePlay: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
) {
    val playLabel = stringResource(if (playing) R.string.pause else R.string.play)
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f)) {
            Text(formatTimecode(playheadMs), style = MaterialTheme.typography.labelLarge)
            Text(
                " / ${formatTimecode(durationMs)}",
                style = MaterialTheme.typography.labelLarge,
                color = Palette.TextSecondary,
            )
        }
        Surface(
            onClick = onTogglePlay,
            enabled = durationMs > 0,
            shape = CircleShape,
            color = Color.White,
            contentColor = Color.Black,
            modifier = Modifier.size(40.dp).semantics { contentDescription = playLabel },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(if (playing) EditorIcons.Pause else EditorIcons.Play, contentDescription = null)
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleSnap) {
                Icon(
                    EditorIcons.Magnet,
                    contentDescription = stringResource(if (snapEnabled) R.string.snap_on else R.string.snap_off),
                    tint = if (snapEnabled) Palette.Accent else Palette.TextSecondary,
                )
            }
            IconButton(onClick = onZoomOut) { Icon(EditorIcons.Remove, contentDescription = stringResource(R.string.zoom_out)) }
            IconButton(onClick = onZoomIn) { Icon(EditorIcons.Add, contentDescription = stringResource(R.string.zoom_in)) }
        }
    }
}

/** The row of tools under the timeline. What it offers depends on whether a clip is selected. */
@Composable
private fun ToolStrip(
    selected: Clip?,
    gapSelected: Boolean,
    activeTrackHasGaps: Boolean,
    recording: Boolean,
    onOpenTool: (InspectorTab) -> Unit,
    onBack: () -> Unit,
    onDeleteGap: () -> Unit,
    onCloseGaps: () -> Unit,
    onRippleDelete: () -> Unit,
    onTrimStartToPlayhead: () -> Unit,
    onTrimEndToPlayhead: () -> Unit,
    onAddMedia: () -> Unit,
    onAddAudio: () -> Unit,
    onAddText: () -> Unit,
    onAddSticker: () -> Unit,
    onRecord: () -> Unit,
    onSplit: () -> Unit,
    onDuplicate: () -> Unit,
    onFreeze: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.Panel)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 6.dp),
    ) {
        if (selected == null && gapSelected) {
            ToolButton(EditorIcons.Back, R.string.tool_back, onBack)
            ToolButton(EditorIcons.Delete, R.string.delete_gap, onDeleteGap, tint = Palette.Danger)
        } else if (selected == null) {
            if (activeTrackHasGaps) ToolButton(EditorIcons.CloseGaps, R.string.close_gaps, onCloseGaps)
            ToolButton(EditorIcons.Media, R.string.tool_media, onAddMedia)
            ToolButton(EditorIcons.Audio, R.string.type_audio, onAddAudio)
            ToolButton(EditorIcons.Text, R.string.type_text, onAddText)
            ToolButton(EditorIcons.Sticker, R.string.sticker_item, onAddSticker)
            ToolButton(
                if (recording) EditorIcons.Stop else EditorIcons.Mic,
                if (recording) R.string.stop_recording else R.string.voiceover,
                onRecord,
                tint = if (recording) Palette.Danger else Color.Unspecified,
            )
        } else {
            ToolButton(EditorIcons.Back, R.string.tool_back_short, onBack)
            ToolButton(EditorIcons.Split, R.string.split, onSplit)
            ToolMenu(
                EditorIcons.TrimStart,
                R.string.tool_trim,
                listOf(R.string.trim_start_playhead to onTrimStartToPlayhead, R.string.trim_end_playhead to onTrimEndToPlayhead),
            )
            ToolMenu(
                EditorIcons.Delete,
                R.string.delete_clip,
                listOf(R.string.delete_clip to onDelete, R.string.ripple_delete to onRippleDelete),
                tint = Palette.Danger,
            )
            tabsFor(selected).forEach { tab -> ToolButton(tab.icon, tab.toolLabel, { onOpenTool(tab) }) }
            ToolButton(EditorIcons.Copy, R.string.duplicate, onDuplicate)
            if (selected.type == ClipType.VIDEO) ToolButton(EditorIcons.Freeze, R.string.freeze, onFreeze)
        }
    }
}

/** A tool that offers a short list of related actions. */
@Composable
private fun ToolMenu(
    icon: ImageVector,
    @StringRes label: Int,
    actions: List<Pair<Int, () -> Unit>>,
    tint: Color = Color.Unspecified,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(icon, label, { open = true }, tint)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { (text, action) ->
                DropdownMenuItem(
                    text = { Text(stringResource(text)) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    @StringRes label: Int,
    onClick: () -> Unit,
    tint: Color = Color.Unspecified,
) {
    val text = stringResource(label)
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.width(TOOL_WIDTH),
    ) {
        Column(
            Modifier.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint.takeIf { it != Color.Unspecified } ?: Palette.TextPrimary)
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = tint.takeIf { it != Color.Unspecified } ?: Palette.TextSecondary,
                maxLines = 2,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Settings for one tool. A check mark closes it. */
@Composable
private fun ToolPanel(
    tab: InspectorTab,
    clip: Clip,
    playheadMs: Long,
    actions: InspectorActions,
    onDone: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Palette.Panel)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(tab.toolLabel), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            resetFor(tab)?.let { reset ->
                TextButton(onClick = { actions.onReset(reset) }, enabled = reset(clip) != clip) {
                    Text(stringResource(R.string.reset))
                }
            }
            IconButton(onClick = onDone) { Icon(EditorIcons.Check, contentDescription = stringResource(R.string.tool_done)) }
        }
        Box(Modifier.heightIn(max = PANEL_MAX_HEIGHT).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) {
            InspectorTabContent(tab, clip, playheadMs, actions)
        }
    }
}

private val InspectorTab.icon: ImageVector
    get() = when (this) {
        InspectorTab.SPEED -> EditorIcons.Speed
        InspectorTab.AUDIO -> EditorIcons.Volume
        InspectorTab.MOVE -> EditorIcons.Move
        InspectorTab.CROP -> EditorIcons.Crop
        InspectorTab.LOOK -> EditorIcons.Filter
        InspectorTab.ANIMATE -> EditorIcons.Animate
        InspectorTab.TEXT -> EditorIcons.Text
    }

@get:StringRes
private val InspectorTab.toolLabel: Int
    get() = if (this == InspectorTab.AUDIO) R.string.tab_audio_volume else label
