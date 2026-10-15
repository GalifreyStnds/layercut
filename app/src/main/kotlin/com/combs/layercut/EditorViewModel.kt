package com.combs.layercut

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.Project
import com.combs.layercut.core.Timeline
import com.combs.layercut.core.TimelineException
import com.combs.layercut.core.TrackKind
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditorUiState(
    val project: Project = Project.empty(),
    val selectedClipId: String? = null,
    val activeTrackId: String = BASE_TRACK_ID,
    @StringRes val message: Int? = null,
) {
    companion object {
        const val BASE_TRACK_ID = "v0"
    }
}

/** Owns the edit. All timeline changes go through [Timeline] so the rules live in one tested place. */
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val undoStack = ArrayDeque<Project>()

    fun selectClip(clipId: String?) = _state.update { it.copy(selectedClipId = clipId) }

    fun setActiveTrack(trackId: String) = _state.update { it.copy(activeTrackId = trackId) }

    fun messageShown() = _state.update { it.copy(message = null) }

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
        val id = _state.value.selectedClipId
        if (id == null) {
            postMessage(R.string.msg_select_clip_first)
            return
        }
        edit { Timeline.splitClip(it, id, playheadMs) { newId() } }
    }

    fun deleteSelected() {
        val id = _state.value.selectedClipId
        if (id == null) {
            postMessage(R.string.msg_select_clip_first)
            return
        }
        if (edit { Timeline.removeClip(it, id) }) _state.update { it.copy(selectedClipId = null) }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        _state.update { current ->
            val selectionSurvives = current.selectedClipId?.let { previous.findClip(it) != null } == true
            current.copy(project = previous, selectedClipId = current.selectedClipId.takeIf { selectionSurvives })
        }
    }

    /** Imports photo-picker results. Overlay layers place at the playhead when free, else at the track end. */
    fun importVisual(uris: List<Uri>, playheadMs: Long) {
        viewModelScope.launch {
            val requestId = newId()
            AppLog.info("import_started", requestId, "count" to uris.size, "kind" to "visual")
            var failures = 0
            for (uri in uris) {
                val clip = buildVisualClip(uri)
                if (clip == null) failures++ else placeOnActiveTrack(clip, playheadMs)
            }
            if (failures > 0) postMessage(R.string.msg_import_failed)
            AppLog.info("import_finished", requestId, "failed" to failures)
        }
    }

    fun importAudio(uri: Uri, playheadMs: Long) {
        viewModelScope.launch {
            val requestId = newId()
            AppLog.info("import_started", requestId, "count" to 1, "kind" to "audio")
            val length = MediaProbe.durationMs(getApplication(), uri)
            if (length == null) {
                postMessage(R.string.msg_import_failed)
                return@launch
            }
            val clip = Clip(newId(), uri.toString(), ClipType.AUDIO, 0, 0, length, length)
            val audioTrack = _state.value.project.tracks.first { it.kind == TrackKind.AUDIO }
            placeOn(audioTrack.id, clip, playheadMs)
            AppLog.info("import_finished", requestId, "failed" to 0)
        }
    }

    fun reportPreviewFailure() = postMessage(R.string.msg_preview_failed)

    private suspend fun buildVisualClip(uri: Uri): Clip? {
        val context = getApplication<Application>()
        val mime = context.contentResolver.getType(uri).orEmpty()
        return when {
            mime.startsWith("video/") -> {
                val length = MediaProbe.durationMs(context, uri) ?: return null
                Clip(newId(), uri.toString(), ClipType.VIDEO, 0, 0, length, length)
            }
            mime.startsWith("image/") ->
                Clip(newId(), uri.toString(), ClipType.IMAGE, 0, 0, DEFAULT_IMAGE_DURATION_MS, null)
            else -> null
        }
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

    /** Applies [op]. Returns true when the edit was accepted. Rejected edits leave the project untouched. */
    private fun edit(pushUndo: Boolean = true, silent: Boolean = false, op: (Project) -> Project): Boolean {
        val current = _state.value.project
        return try {
            val next = op(current)
            if (pushUndo) pushUndo(current)
            _state.update { it.copy(project = next) }
            true
        } catch (e: TimelineException) {
            if (!silent) {
                AppLog.warn("edit_rejected", fields = arrayOf("reason" to e.message))
                postMessage(R.string.msg_edit_rejected)
            }
            false
        }
    }

    private fun pushUndo(project: Project) {
        undoStack.addLast(project)
        if (undoStack.size > MAX_UNDO_STEPS) undoStack.removeFirst()
    }

    private fun postMessage(@StringRes message: Int) = _state.update { it.copy(message = message) }

    private fun newId(): String = UUID.randomUUID().toString()

    private companion object {
        const val DEFAULT_IMAGE_DURATION_MS = 3_000L
        const val MAX_UNDO_STEPS = 50
    }
}
