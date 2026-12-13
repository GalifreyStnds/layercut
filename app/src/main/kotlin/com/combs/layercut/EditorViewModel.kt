package com.combs.layercut

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipMath
import com.combs.layercut.core.FitMode
import com.combs.layercut.core.TextSpec
import com.combs.layercut.core.Track
import com.combs.layercut.core.Transform
import com.combs.layercut.core.Watermark
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.Gap
import com.combs.layercut.core.Project
import com.combs.layercut.core.Ripple
import com.combs.layercut.core.ProjectFormatException
import com.combs.layercut.core.ProjectStore
import com.combs.layercut.core.ProjectSummary
import com.combs.layercut.core.Timeline
import com.combs.layercut.core.TimelineException
import com.combs.layercut.core.TrackKind
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where an export stands. The editor shows a dialog for every state except [Idle]. */
sealed interface ExportState {
    data object Idle : ExportState

    data class Running(val progress: Float) : ExportState

    data class Done(val uri: Uri) : ExportState

    data object Failed : ExportState
}

data class EditorUiState(
    val project: Project = Project.empty(),
    val inEditor: Boolean = false,
    val recording: Boolean = false,
    val importing: Int = 0,
    /** Videos still being shrunk into preview copies. */
    val proxiesPending: Int = 0,
    /** Counts finished preview copies, so the editor reloads the preview when one lands. */
    val proxyVersion: Int = 0,
    val export: ExportState = ExportState.Idle,
    val projects: List<ProjectSummary> = emptyList(),
    val selectedClipId: String? = null,
    val activeTrackId: String = BASE_TRACK_ID,
    /** An empty stretch the user tapped. Mutually exclusive with [selectedClipId]. */
    val selectedGap: Gap? = null,
    /** Whether dragging clips and edges snaps to nearby edit points. */
    val snapEnabled: Boolean = true,
    @StringRes val message: Int? = null,
) {
    companion object {
        const val BASE_TRACK_ID = Project.BASE_TRACK_ID
    }
}

/** Owns the edit. All timeline changes go through [Timeline] so the rules live in one tested place. */
@OptIn(FlowPreview::class)
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val store = ProjectStore(File(application.filesDir, PROJECTS_DIR))
    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()

    init {
        refreshProjects()
        // Autosave shortly after edits settle. A new project is saved immediately when created.
        viewModelScope.launch {
            _state.map { it.project }.distinctUntilChanged().drop(1).debounce(AUTOSAVE_DEBOUNCE_MS)
                .collect { if (_state.value.inEditor) persist(it) }
        }
    }

    // Project library

    fun refreshProjects() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { store.list { AppLog.warn("project_skipped") } }
            _state.update { it.copy(projects = list) }
        }
    }

    fun newProject() {
        val now = System.currentTimeMillis()
        val project = Project.empty().copy(id = newId(), name = defaultName(now), createdAtMs = now, updatedAtMs = now)
        undoStack.clear()
        redoStack.clear()
        _state.update { it.copy(project = project, inEditor = true, selectedClipId = null, activeTrackId = EditorUiState.BASE_TRACK_ID) }
        viewModelScope.launch { persist(project) }
    }

    fun openProject(id: String) {
        viewModelScope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { store.load(id) }
            } catch (e: ProjectFormatException) {
                AppLog.error("project_load_failed", e)
                null
            }
            if (loaded == null) {
                postMessage(R.string.msg_project_open_failed)
                return@launch
            }
            undoStack.clear()
            redoStack.clear()
            _state.update {
                it.copy(project = loaded.withStandardTracks(), inEditor = true, selectedClipId = null, activeTrackId = EditorUiState.BASE_TRACK_ID)
            }
            ensureProxies()
        }
    }

    /** Saves and returns to the project list. */
    fun closeProject() {
        val project = _state.value.project
        viewModelScope.launch {
            persist(project)
            _state.update { it.copy(inEditor = false, selectedClipId = null) }
            refreshProjects()
        }
    }

    /** Saves right now. Call when the app leaves the screen. */
    fun flush() {
        val current = _state.value
        if (current.inEditor) viewModelScope.launch { persist(current.project) }
    }

    fun renameProject(id: String, name: String) {
        val clean = name.trim().take(MAX_NAME_LENGTH)
        if (clean.isEmpty()) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.load(id)?.let { store.save(it.copy(name = clean)) } }
            } catch (e: ProjectFormatException) {
                AppLog.error("project_rename_failed", e)
            } catch (e: IOException) {
                AppLog.error("project_rename_failed", e)
                postMessage(R.string.msg_save_failed)
            }
            refreshProjects()
        }
    }

    fun deleteProject(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.delete(id) }
            refreshProjects()
        }
    }

    /** The folder for media this project owns, such as freeze frames and voiceovers. */
    fun mediaDir(): File = store.mediaDir(_state.value.project.id)

    // Export

    private var exportJob: Job? = null

    /** Renders the project and saves it to the gallery. Progress and the result arrive through [EditorUiState.export]. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun startExport() {
        if (exportJob?.isActive == true) return
        val project = _state.value.project
        if (project.durationMs == 0L) {
            postMessage(R.string.msg_nothing_to_export)
            return
        }
        val requestId = newId()
        AppLog.info("export_started", requestId, "shortSide" to project.export.shortSide, "fps" to project.export.fps)
        _state.update { it.copy(export = ExportState.Running(0f)) }
        exportJob = viewModelScope.launch {
            try {
                val uri = ExportRunner(getApplication()).export(project) { progress ->
                    _state.update { s -> if (s.export is ExportState.Running) s.copy(export = ExportState.Running(progress)) else s }
                }
                AppLog.info("export_finished", requestId)
                _state.update { it.copy(export = ExportState.Done(uri)) }
            } catch (e: CancellationException) {
                _state.update { it.copy(export = ExportState.Idle) }
                throw e
            } catch (e: ExportFailedException) {
                AppLog.error("export_failed", e, requestId)
                _state.update { it.copy(export = ExportState.Failed) }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    fun dismissExport() = _state.update { it.copy(export = ExportState.Idle) }

    // Clip editing from the inspector

    private var lastAdjustAtMs = 0L

    /** True when this change follows another within the coalescing window, so a slider drag undoes as one step. */
    private fun coalescing(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        val joined = now - lastAdjustAtMs < ADJUST_COALESCE_MS
        lastAdjustAtMs = now
        return joined
    }

    fun adjustSelected(change: (Clip) -> Clip) {
        val id = _state.value.selectedClipId ?: return
        val joined = coalescing()
        edit(pushUndo = !joined, silent = true) { Timeline.updateClip(it, id, change) }
    }

    /** Puts one tool's settings back to their defaults, always as its own undo step. */
    fun resetSelected(reset: (Clip) -> Clip) {
        val id = _state.value.selectedClipId ?: return
        lastAdjustAtMs = 0L
        edit { Timeline.updateClip(it, id, reset) }
    }

    fun setSpeedSelected(speed: Float) {
        val id = requireSelection() ?: return
        edit { Timeline.setSpeed(it, id, speed) }
    }

    fun transformSelected(playheadMs: Long, transform: Transform) {
        val (_, clip) = selectedClip() ?: return
        val local = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
        val joined = coalescing()
        edit(pushUndo = !joined, silent = true) { Timeline.applyTransformAt(it, clip.id, local, transform) }
    }

    fun addKeyframeSelected(playheadMs: Long) {
        val (_, clip) = selectedClip() ?: return
        val local = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
        edit { Timeline.upsertKeyframe(it, clip.id, local, ClipMath.sample(clip, local)) }
    }

    fun removeKeyframeSelected(playheadMs: Long) {
        val (_, clip) = selectedClip() ?: return
        val local = playheadMs - clip.timelineStartMs
        val nearest = clip.keyframes.minByOrNull { kotlin.math.abs(it.timeMs - local) } ?: return
        edit { Timeline.removeKeyframe(it, clip.id, nearest.timeMs) }
    }

    fun duplicateSelected() {
        val id = requireSelection() ?: return
        edit { Timeline.duplicateClip(it, id) { newId() } }
    }

    fun detachAudioSelected() {
        val id = requireSelection() ?: return
        edit { Timeline.detachAudio(it, id) { newId() } }
    }

    fun freezeSelected(playheadMs: Long) {
        val (_, clip) = selectedClip() ?: return
        if (clip.type != ClipType.VIDEO) {
            postMessage(R.string.msg_freeze_video_only)
            return
        }
        viewModelScope.launch {
            val local = playheadMs - clip.timelineStartMs
            val sourceMs = clip.sourceInMs + Math.round(local * clip.speed.toDouble())
            val file = File(mediaDir(), "freeze-${newId()}.png")
            val saved = MediaProbe.saveFrame(getApplication(), Uri.parse(clip.uri), sourceMs * US_PER_MS, file)
            if (!saved) {
                postMessage(R.string.msg_freeze_failed)
                return@launch
            }
            edit { Timeline.insertFreezeFrame(it, clip.id, playheadMs, FREEZE_MS, Uri.fromFile(file).toString()) { newId() } }
        }
    }

    fun moveToTrack(clipId: String, startMs: Long, trackId: String) =
        edit(pushUndo = false) { Timeline.moveClip(it, clipId, startMs, trackId) }

    private fun selectedClip(): Pair<Track, Clip>? {
        val id = requireSelection() ?: return null
        return _state.value.project.findClip(id)
    }

    // Text, stickers, voiceover

    fun addText(text: String, playheadMs: Long) = addTextClip(TextSpec(text), playheadMs)

    fun addSticker(emoji: String, playheadMs: Long) = addTextClip(TextSpec(emoji, sizeFraction = STICKER_SIZE), playheadMs)

    private fun addTextClip(spec: TextSpec, playheadMs: Long) {
        val clip = Clip(newId(), "", ClipType.TEXT, 0, 0, TEXT_DURATION_MS, null, fit = FitMode.NATIVE, text = spec)
        val active = _state.value.activeTrackId
        val onOverlay = _state.value.project.tracks.any { it.id == active && it.kind == TrackKind.VISUAL } &&
            active != EditorUiState.BASE_TRACK_ID
        placeOn(if (onOverlay) active else TEXT_TRACK_ID, clip, playheadMs)
        _state.update { it.copy(selectedClipId = clip.id) }
    }

    private var voiceFile: File? = null
    private var voiceStartMs = 0L
    private val voiceRecorder by lazy { VoiceRecorder(getApplication()) }

    /** Starts recording at the playhead, or stops and adds the take to the audio track. */
    fun toggleRecording(playheadMs: Long) {
        if (!_state.value.recording) {
            val file = File(mediaDir(), "voice-${newId()}.m4a")
            if (voiceRecorder.start(file)) {
                voiceFile = file
                voiceStartMs = playheadMs
                _state.update { it.copy(recording = true) }
            } else {
                postMessage(R.string.msg_record_failed)
            }
            return
        }
        _state.update { it.copy(recording = false) }
        val file = voiceFile
        val captured = voiceRecorder.stop()
        viewModelScope.launch {
            val length = if (captured && file != null) MediaProbe.durationMs(getApplication(), Uri.fromFile(file)) else null
            if (file == null || length == null) {
                postMessage(R.string.msg_record_failed)
                return@launch
            }
            val clip = Clip(newId(), Uri.fromFile(file).toString(), ClipType.AUDIO, 0, 0, length, length)
            placeOn(audioTargetTrack(voiceStartMs, length), clip, voiceStartMs)
        }
    }

    fun micPermissionDenied() = postMessage(R.string.msg_mic_needed)

    // Project settings

    /** Applies a project-level change such as canvas, export, or watermark settings. */
    fun editProject(change: (Project) -> Project) {
        val current = _state.value.project
        try {
            val next = change(current)
            if (next != current) {
                if (!coalescing()) pushUndo(current)
                _state.update { it.copy(project = next) }
            }
        } catch (e: IllegalArgumentException) {
            AppLog.warn("settings_rejected", fields = arrayOf("reason" to e.message))
            postMessage(R.string.msg_edit_rejected)
        }
    }

    fun setWatermark(uri: Uri) {
        viewModelScope.launch {
            val mime = getApplication<Application>().contentResolver.getType(uri).orEmpty()
            val local = copyIntoProject(uri, mime)
            val info = local?.let { MediaProbe.image(getApplication(), it) }
            if (local == null || info == null) {
                postMessage(R.string.msg_import_failed)
                return@launch
            }
            editProject { it.copy(watermark = Watermark(enabled = true, uri = local.toString(), widthPx = info.widthPx, heightPx = info.heightPx)) }
        }
    }

    // Selection

    fun selectClip(clipId: String?) = _state.update { it.copy(selectedClipId = clipId, selectedGap = null) }

    fun selectGap(gap: Gap) = _state.update {
        it.copy(selectedClipId = null, selectedGap = gap, activeTrackId = gap.trackId)
    }

    fun toggleSnap() = _state.update { it.copy(snapEnabled = !it.snapEnabled) }

    /** Premiere-style: removes the selected gap and pulls everything after it left. */
    fun deleteSelectedGap() {
        val gap = _state.value.selectedGap ?: return
        if (edit { Ripple.deleteGap(it, gap.trackId, gap.startMs) }) _state.update { it.copy(selectedGap = null) }
    }

    /** Packs the active track so no gaps remain. */
    fun closeGapsOnActiveTrack() {
        val trackId = _state.value.activeTrackId
        if (edit { Ripple.closeAllGaps(it, trackId) }) _state.update { it.copy(selectedGap = null) }
    }

    /** Deletes the selected clip and closes the hole it leaves. */
    fun rippleDeleteSelected() {
        val id = requireSelection() ?: return
        if (edit { Ripple.rippleDelete(it, id) }) _state.update { it.copy(selectedClipId = null) }
    }

    fun trimStartToPlayhead(playheadMs: Long) {
        val id = requireSelection() ?: return
        edit { Ripple.trimStartToPlayhead(it, id, playheadMs) }
    }

    fun trimEndToPlayhead(playheadMs: Long) {
        val id = requireSelection() ?: return
        edit { Ripple.trimEndToPlayhead(it, id, playheadMs) }
    }

    /** Snap point near [valueMs] for a dragged edge, or null when snapping is off or nothing is close. */
    fun snapEdge(clipId: String, valueMs: Long, playheadMs: Long, thresholdMs: Long): Long? {
        if (!_state.value.snapEnabled) return null
        return Ripple.snap(valueMs, Ripple.snapPoints(_state.value.project, playheadMs, clipId), thresholdMs)
    }

    /** Snapped start and the point it snapped to for a dragged clip, or null. */
    fun snapSpan(clipId: String, startMs: Long, durationMs: Long, playheadMs: Long, thresholdMs: Long): Pair<Long, Long>? {
        if (!_state.value.snapEnabled) return null
        return Ripple.snapSpan(startMs, durationMs, Ripple.snapPoints(_state.value.project, playheadMs, clipId), thresholdMs)
    }

    fun setActiveTrack(trackId: String) = _state.update { it.copy(activeTrackId = trackId) }

    fun messageShown() = _state.update { it.copy(message = null) }

    // Gestures

    /** Call once when a drag begins so the whole drag undoes as one step. */
    fun beginGesture() = pushUndo(_state.value.project)

    fun trimStartTo(clipId: String, newStartMs: Long) =
        edit(pushUndo = false, silent = true) { Timeline.trimStart(it, clipId, newStartMs) }

    fun trimEndTo(clipId: String, newEndMs: Long) =
        edit(pushUndo = false, silent = true) { Timeline.trimEnd(it, clipId, newEndMs) }

    fun moveTo(clipId: String, newStartMs: Long) =
        edit(pushUndo = false, silent = true) { Timeline.moveClip(it, clipId, newStartMs) }

    /** Discrete edits from accessibility actions. Each is its own undo step and reports rejection. */
    fun nudgeTrimStart(clipId: String, newStartMs: Long) = edit { Timeline.trimStart(it, clipId, newStartMs) }

    fun nudgeTrimEnd(clipId: String, newEndMs: Long) = edit { Timeline.trimEnd(it, clipId, newEndMs) }

    fun nudgeMove(clipId: String, newStartMs: Long) = edit { Timeline.moveClip(it, clipId, newStartMs) }

    fun splitSelected(playheadMs: Long) {
        val id = requireSelection() ?: return
        edit { Timeline.splitClip(it, id, playheadMs) { newId() } }
    }

    fun deleteSelected() {
        val id = requireSelection() ?: return
        if (edit { Timeline.removeClip(it, id) }) _state.update { it.copy(selectedClipId = null) }
    }

    fun undo() = restore(undoStack, redoStack)

    fun redo() = restore(redoStack, undoStack)

    /** Steps one entry from [from] to the project, keeping the replaced one on [to]. */
    private fun restore(from: ArrayDeque<Project>, to: ArrayDeque<Project>) {
        val target = from.removeLastOrNull() ?: return
        to.addLast(_state.value.project)
        // The next slider move must start its own undo step, not join one from before this jump.
        lastAdjustAtMs = 0L
        _state.update { current ->
            val selectionSurvives = current.selectedClipId?.let { target.findClip(it) != null } == true
            current.copy(project = target, selectedGap = null, selectedClipId = current.selectedClipId.takeIf { selectionSurvives })
        }
    }

    // Import

    /**
     * Imports gallery picks. Each file is copied into the project so it survives restarts, gallery
     * cleanups, and the photo picker's short-lived access. Overlay layers place at the playhead when free.
     */
    fun importVisual(uris: List<Uri>, playheadMs: Long) {
        viewModelScope.launch {
            val requestId = newId()
            AppLog.info("import_started", requestId, "count" to uris.size, "kind" to "visual")
            _state.update { it.copy(importing = it.importing + uris.size) }
            var failures = 0
            for (uri in uris) {
                val clip = buildVisualClip(uri)
                if (clip == null) failures++ else placeOnActiveTrack(clip, playheadMs)
                _state.update { it.copy(importing = (it.importing - 1).coerceAtLeast(0)) }
            }
            if (failures > 0) postMessage(R.string.msg_import_failed)
            AppLog.info("import_finished", requestId, "failed" to failures)
            ensureProxies()
        }
    }

    private var proxyJob: Job? = null
    private val previewBusy = MutableStateFlow(false)

    /** Tells the proxy queue to hold off while the preview is playing, so the two do not fight over the phone's video chips. */
    fun setPreviewBusy(busy: Boolean) {
        previewBusy.value = busy
    }

    /**
     * Shrinks large videos into small preview copies, one at a time, in the background. The editor
     * reloads its preview each time one finishes. Exports always use the original files.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun ensureProxies() {
        if (proxyJob?.isActive == true) return
        proxyJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val store = ProxyStore(app)
            val generator = ProxyGenerator(app, store)
            while (true) {
                val todo = withContext(Dispatchers.IO) { pendingProxySources(store) }
                _state.update { it.copy(proxiesPending = todo.size) }
                val next = todo.firstOrNull() ?: break
                previewBusy.first { busy -> !busy }
                // A failed attempt is recorded by the generator, so the same file is never retried in a loop.
                if (generator.generate(next)) _state.update { it.copy(proxyVersion = it.proxyVersion + 1) }
            }
        }
    }

    private fun pendingProxySources(store: ProxyStore): List<String> =
        _state.value.project.tracks
            .flatMap { it.clips }
            .filter { it.type == ClipType.VIDEO && store.needsProxy(it.widthPx, it.heightPx) }
            .map { it.uri }
            .distinct()
            .filter { store.existing(it) == null && !store.hasFailed(it) }

    fun importAudio(uri: Uri, playheadMs: Long) {
        viewModelScope.launch {
            val requestId = newId()
            AppLog.info("import_started", requestId, "count" to 1, "kind" to "audio")
            // Copied like pictures, so moving or deleting the original file cannot break the project.
            val mime = getApplication<Application>().contentResolver.getType(uri) ?: "audio/*"
            val local = copyIntoProject(uri, mime)
            val length = local?.let { MediaProbe.durationMs(getApplication(), it) }
            if (local == null || length == null) {
                postMessage(R.string.msg_import_failed)
                return@launch
            }
            val clip = Clip(newId(), local.toString(), ClipType.AUDIO, 0, 0, length, length)
            placeOn(audioTargetTrack(playheadMs, length), clip, playheadMs)
            AppLog.info("import_finished", requestId, "failed" to 0)
        }
    }

    fun reportPreviewFailure() = postMessage(R.string.msg_preview_failed)

    private suspend fun buildVisualClip(picked: Uri): Clip? {
        val context = getApplication<Application>()
        val mime = context.contentResolver.getType(picked).orEmpty()
        val isVideo = mime.startsWith("video/")
        if (!isVideo && !mime.startsWith("image/")) return null
        val local = copyIntoProject(picked, mime) ?: return null
        return if (isVideo) {
            val info = MediaProbe.video(context, local) ?: return null
            val length = info.durationMs ?: return null
            Clip(
                newId(), local.toString(), ClipType.VIDEO, 0, 0, length, length,
                widthPx = info.widthPx, heightPx = info.heightPx,
            )
        } else {
            val info = MediaProbe.image(context, local) ?: return null
            Clip(
                newId(), local.toString(), ClipType.IMAGE, 0, 0, DEFAULT_IMAGE_DURATION_MS, null,
                widthPx = info.widthPx, heightPx = info.heightPx,
            )
        }
    }

    /** Copies a picked file into the project's media folder. Returns null if it cannot be read or stored. */
    private suspend fun copyIntoProject(source: Uri, mime: String): Uri? = withContext(Dispatchers.IO) {
        val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
        val target = File(mediaDir(), "import-${newId()}.$extension")
        try {
            val input = getApplication<Application>().contentResolver.openInputStream(source) ?: return@withContext null
            input.use { stream -> target.outputStream().use { stream.copyTo(it) } }
            Uri.fromFile(target)
        } catch (e: IOException) {
            AppLog.error("import_copy_failed", e)
            target.delete()
            null
        }
    }

    /**
     * Which audio layer new sound lands on: the selected one, else the first layer with room at [startMs],
     * so a voiceover over music goes to its own layer instead of being pushed to the end.
     */
    private fun audioTargetTrack(startMs: Long, lengthMs: Long): String {
        val state = _state.value
        val audioTracks = state.project.tracks.filter { it.kind == TrackKind.AUDIO }
        state.activeTrackId.takeIf { id -> audioTracks.any { it.id == id } }?.let { return it }
        val free = audioTracks.firstOrNull { Timeline.findFreeStart(it, startMs, lengthMs) == startMs }
        return (free ?: audioTracks.first()).id
    }

    private fun placeOnActiveTrack(clip: Clip, playheadMs: Long) {
        val trackId = _state.value.activeTrackId
        placeOn(trackId, clip, if (trackId == EditorUiState.BASE_TRACK_ID) null else playheadMs)
    }

    private fun placeOn(trackId: String, clip: Clip, preferredStartMs: Long?) {
        val placedAtPreferred = preferredStartMs != null &&
            edit(silent = true) { Timeline.addClip(it, trackId, clip, preferredStartMs) }
        if (placedAtPreferred) return
        edit { Timeline.addClip(it, trackId, clip) }
    }

    private fun requireSelection(): String? {
        val id = _state.value.selectedClipId
        if (id == null) postMessage(R.string.msg_select_clip_first)
        return id
    }

    /** Applies [op]. Returns true when the edit was accepted. Rejected edits leave the project untouched. */
    private fun edit(pushUndo: Boolean = true, silent: Boolean = false, op: (Project) -> Project): Boolean {
        val current = _state.value.project
        return try {
            val next = op(current)
            if (pushUndo) pushUndo(current)
            _state.update { it.copy(project = next) }
            true
        } catch (e: TimelineException) {
            // Silent edits come from drags that fire many times a second, so they skip the on-screen
            // message. They still log, so a control that seems dead can be traced in Logcat.
            AppLog.warn("edit_rejected", fields = arrayOf("reason" to e.message, "silent" to silent))
            if (!silent) postMessage(R.string.msg_edit_rejected)
            false
        }
    }

    private suspend fun persist(project: Project) {
        if (project.id.isEmpty()) return
        val stamped = project.copy(updatedAtMs = System.currentTimeMillis())
        try {
            withContext(Dispatchers.IO) { store.save(stamped) }
        } catch (e: IOException) {
            AppLog.error("project_save_failed", e)
            postMessage(R.string.msg_save_failed)
        }
    }

    private fun defaultName(nowMs: Long): String =
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            .format(java.util.Date(nowMs))

    private fun pushUndo(project: Project) {
        undoStack.addLast(project)
        // A new edit starts a new branch of history.
        redoStack.clear()
        if (undoStack.size > MAX_UNDO_STEPS) undoStack.removeFirst()
    }

    private fun postMessage(@StringRes message: Int) = _state.update { it.copy(message = message) }

    private fun newId(): String = UUID.randomUUID().toString()

    private companion object {
        const val PROJECTS_DIR = "projects"
        const val DEFAULT_IMAGE_DURATION_MS = 3_000L
        const val MAX_UNDO_STEPS = 50
        const val AUTOSAVE_DEBOUNCE_MS = 800L
        const val MAX_NAME_LENGTH = 80
        const val ADJUST_COALESCE_MS = 700L
        const val FREEZE_MS = 2_000L
        const val TEXT_DURATION_MS = 3_000L
        const val STICKER_SIZE = 0.15f
        const val TEXT_TRACK_ID = Project.TEXT_TRACK_ID
        const val US_PER_MS = 1_000L
    }
}
