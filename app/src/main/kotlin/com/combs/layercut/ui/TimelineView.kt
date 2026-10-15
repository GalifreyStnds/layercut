package com.combs.layercut.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.combs.layercut.R
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.Project
import com.combs.layercut.core.Track
import com.combs.layercut.core.TrackKind
import com.combs.layercut.core.formatTimecode
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val BASE_DP_PER_SECOND = 60f
private const val MS_PER_SECOND = 1000f
private const val TRAILING_SPACE_MS = 5_000L
private const val MIN_TIMELINE_MS = 10_000L
private const val NUDGE_MS = 500L
private val LANE_HEIGHT = 56.dp
private val CLIP_HEIGHT = 48.dp
private val LABEL_WIDTH = 72.dp
private val HANDLE_WIDTH = 24.dp
private val PLAYHEAD_WIDTH = 2.dp

/** Timeline scale in dp per second. Changes with zoom. */
private val LocalDpPerSecond = compositionLocalOf { BASE_DP_PER_SECOND }

/** Everything the timeline can ask the editor to do. Keeps the composable free of business logic. */
data class TimelineActions(
    val onSelectClip: (String?) -> Unit,
    val onSelectTrack: (String) -> Unit,
    val onSeek: (Long) -> Unit,
    val onGestureStart: () -> Unit,
    val onTrimStartTo: (clipId: String, newStartMs: Long) -> Unit,
    val onTrimEndTo: (clipId: String, newEndMs: Long) -> Unit,
    val onMoveTo: (clipId: String, newStartMs: Long) -> Unit,
    val onMoveToTrack: (clipId: String, newStartMs: Long, trackId: String) -> Unit,
    val onNudgeTrimStart: (clipId: String, newStartMs: Long) -> Unit,
    val onNudgeTrimEnd: (clipId: String, newEndMs: Long) -> Unit,
    val onNudgeMove: (clipId: String, newStartMs: Long) -> Unit,
)

@Composable
fun TimelineView(
    project: Project,
    selectedClipId: String?,
    activeTrackId: String,
    playheadMs: Long,
    actions: TimelineActions,
    modifier: Modifier = Modifier,
    zoom: Float = 1f,
) {
    val dps = BASE_DP_PER_SECOND * zoom
    CompositionLocalProvider(LocalDpPerSecond provides dps) {
        TimelineBody(project, selectedClipId, activeTrackId, playheadMs, actions, modifier)
    }
}

@Composable
private fun TimelineBody(
    project: Project,
    selectedClipId: String?,
    activeTrackId: String,
    playheadMs: Long,
    actions: TimelineActions,
    modifier: Modifier,
) {
    val dps = LocalDpPerSecond.current
    val scroll = rememberScrollState()
    val contentMs = maxOf(project.durationMs + TRAILING_SPACE_MS, MIN_TIMELINE_MS)
    val contentWidth = msToDp(contentMs, dps)
    // Top layer first, so the stack reads like the picture. Audio sits at the bottom.
    val rows = project.tracks.withIndex().sortedByDescending { it.index }

    Row(modifier.fillMaxWidth()) {
        Column {
            rows.forEach { (_, track) ->
                TrackLabel(project, track, track.id == activeTrackId) { actions.onSelectTrack(track.id) }
            }
        }
        Box(Modifier.horizontalScroll(scroll)) {
            Column(Modifier.width(contentWidth)) {
                rows.forEach { (_, track) ->
                    val peerIds = rows.filter { it.value.kind == track.kind }.map { it.value.id }
                    Lane(track, selectedClipId, actions, contentWidth, peerIds)
                }
            }
            Box(
                Modifier
                    .offset(x = msToDp(playheadMs, dps))
                    .width(PLAYHEAD_WIDTH)
                    .height(LANE_HEIGHT * rows.size)
                    .background(MaterialTheme.colorScheme.tertiary),
            )
        }
    }
}

@Composable
private fun TrackLabel(project: Project, track: Track, isActive: Boolean, onClick: () -> Unit) {
    val name = trackName(project, track)
    val description = if (isActive) {
        stringResource(R.string.active_track_selected, name)
    } else {
        stringResource(R.string.active_track_select, name)
    }
    Box(
        Modifier
            .width(LABEL_WIDTH)
            .height(LANE_HEIGHT)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description; selected = isActive }
            .background(if (isActive) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // The active layer is shown by both background and a leading marker, never by color alone.
        Text(
            text = if (isActive) "> $name" else name,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun trackName(project: Project, track: Track): String =
    if (track.kind == TrackKind.AUDIO) {
        stringResource(R.string.audio_label)
    } else {
        stringResource(R.string.layer_label, project.tracks.filter { it.kind == TrackKind.VISUAL }.indexOf(track) + 1)
    }

@Composable
private fun Lane(track: Track, selectedClipId: String?, actions: TimelineActions, width: Dp, peerIds: List<String>) {
    val densityScale = LocalDensity.current.density
    val dps = LocalDpPerSecond.current
    Box(
        Modifier
            .width(width)
            .height(LANE_HEIGHT)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .pointerInput(dps) {
                detectTapGestures { offset ->
                    actions.onSelectClip(null)
                    actions.onSeek(pxToMs(offset.x, densityScale, dps))
                }
            },
    ) {
        track.clips.forEach { clip ->
            ClipBlock(clip, clip.id == selectedClipId, actions, peerIds, peerIds.indexOf(track.id))
        }
    }
}

@Composable
private fun ClipBlock(clip: Clip, isSelected: Boolean, actions: TimelineActions, peerIds: List<String>, ownIndex: Int) {
    val densityScale = LocalDensity.current.density
    val dps = LocalDpPerSecond.current
    var dragDy by remember { mutableFloatStateOf(0f) }
    val latest by rememberUpdatedState(clip)
    val typeName = typeName(clip.type)
    val description = stringResource(
        R.string.clip_description, typeName, formatTimecode(clip.durationMs), formatTimecode(clip.timelineStartMs),
    )
    val nudgeActions = nudgeActions(clip, actions)

    Box(
        Modifier
            .offset(x = msToDp(clip.timelineStartMs, dps), y = (LANE_HEIGHT - CLIP_HEIGHT) / 2 + (dragDy / densityScale).dp)
            .width(msToDp(clip.durationMs, dps))
            .height(CLIP_HEIGHT)
            .semantics { contentDescription = description; selected = isSelected; customActions = nudgeActions },
    ) {
        Surface(
            color = clipColor(clip.type),
            shape = RoundedCornerShape(6.dp),
            border = if (isSelected) BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface) else null,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clickable { actions.onSelectClip(clip.id) }
                .pointerInput(clip.id, dps, ownIndex, peerIds) {
                    var originMs = 0L
                    var totalPx = 0f
                    // Moving between layers is committed when the finger lifts, so the clip is not rebuilt mid-drag.
                    val finishDrag = {
                        val lanes = (dragDy / densityScale / LANE_HEIGHT.value).roundToInt()
                        val target = (ownIndex + lanes).coerceIn(0, peerIds.lastIndex)
                        if (target != ownIndex) actions.onMoveToTrack(clip.id, latest.timelineStartMs, peerIds[target])
                        dragDy = 0f
                    }
                    detectDragGestures(
                        onDragStart = {
                            actions.onSelectClip(clip.id)
                            actions.onGestureStart()
                            originMs = latest.timelineStartMs
                            totalPx = 0f
                            dragDy = 0f
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            totalPx += drag.x
                            dragDy += drag.y
                            actions.onMoveTo(clip.id, originMs + pxToMs(totalPx, densityScale, dps))
                        },
                        onDragEnd = { finishDrag() },
                        onDragCancel = { dragDy = 0f },
                    )
                },
        ) {
            Text(
                text = typeName,
                style = MaterialTheme.typography.labelSmall,
                color = Color.Black,
                maxLines = 1,
                modifier = Modifier.padding(start = HANDLE_WIDTH / 2 + 4.dp, top = 4.dp),
            )
        }
        if (isSelected) {
            TrimHandle(
                alignment = Alignment.CenterStart,
                descriptionRes = R.string.handle_trim_start,
                edgeMs = { latest.timelineStartMs },
                onGestureStart = actions.onGestureStart,
                onEdgeTo = { actions.onTrimStartTo(clip.id, it) },
            )
            TrimHandle(
                alignment = Alignment.CenterEnd,
                descriptionRes = R.string.handle_trim_end,
                edgeMs = { latest.timelineEndMs },
                onGestureStart = actions.onGestureStart,
                onEdgeTo = { actions.onTrimEndTo(clip.id, it) },
            )
        }
    }
}

/**
 * A drag handle on one edge of the selected clip. The edge moves to where it started plus the total
 * drag, so a drag that hits a limit and comes back resumes smoothly.
 */
@Composable
private fun BoxScope.TrimHandle(
    alignment: Alignment,
    @StringRes descriptionRes: Int,
    edgeMs: () -> Long,
    onGestureStart: () -> Unit,
    onEdgeTo: (Long) -> Unit,
) {
    val densityScale = LocalDensity.current.density
    val dps = LocalDpPerSecond.current
    val description = stringResource(descriptionRes)
    Box(
        Modifier
            .align(alignment)
            .width(HANDLE_WIDTH)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
            .semantics { contentDescription = description }
            .pointerInput(dps) {
                var originMs = 0L
                var totalPx = 0f
                detectDragGestures(
                    onDragStart = {
                        onGestureStart()
                        originMs = edgeMs()
                        totalPx = 0f
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        totalPx += drag.x
                        onEdgeTo(originMs + pxToMs(totalPx, densityScale, dps))
                    },
                )
            },
    )
}

/** Screen-reader alternatives to dragging. Each moves an edge or the whole clip by half a second. */
@Composable
private fun nudgeActions(clip: Clip, actions: TimelineActions): List<CustomAccessibilityAction> {
    val startEarlier = stringResource(R.string.action_trim_start_earlier)
    val startLater = stringResource(R.string.action_trim_start_later)
    val endEarlier = stringResource(R.string.action_trim_end_earlier)
    val endLater = stringResource(R.string.action_trim_end_later)
    val moveEarlier = stringResource(R.string.action_move_earlier)
    val moveLater = stringResource(R.string.action_move_later)
    return listOf(
        CustomAccessibilityAction(startEarlier) { actions.onNudgeTrimStart(clip.id, clip.timelineStartMs - NUDGE_MS); true },
        CustomAccessibilityAction(startLater) { actions.onNudgeTrimStart(clip.id, clip.timelineStartMs + NUDGE_MS); true },
        CustomAccessibilityAction(endEarlier) { actions.onNudgeTrimEnd(clip.id, clip.timelineEndMs - NUDGE_MS); true },
        CustomAccessibilityAction(endLater) { actions.onNudgeTrimEnd(clip.id, clip.timelineEndMs + NUDGE_MS); true },
        CustomAccessibilityAction(moveEarlier) { actions.onNudgeMove(clip.id, clip.timelineStartMs - NUDGE_MS); true },
        CustomAccessibilityAction(moveLater) { actions.onNudgeMove(clip.id, clip.timelineStartMs + NUDGE_MS); true },
    )
}

@Composable
private fun typeName(type: ClipType): String = stringResource(
    when (type) {
        ClipType.VIDEO -> R.string.type_video
        ClipType.IMAGE -> R.string.type_image
        ClipType.AUDIO -> R.string.type_audio
        ClipType.TEXT -> R.string.type_text
    },
)

/** Clip fills are light enough for black text. Type is also written on each clip, never color alone. */
private fun clipColor(type: ClipType): Color = when (type) {
    ClipType.VIDEO -> Color(0xFF8AB4F8)
    ClipType.IMAGE -> Color(0xFF81C995)
    ClipType.AUDIO -> Color(0xFFFDD663)
    ClipType.TEXT -> Color(0xFFF28B82)
}

private fun msToDp(ms: Long, dpPerSecond: Float): Dp = (ms / MS_PER_SECOND * dpPerSecond).dp

private fun pxToMs(px: Float, densityScale: Float, dpPerSecond: Float): Long =
    (px / densityScale / dpPerSecond * MS_PER_SECOND).roundToLong()
