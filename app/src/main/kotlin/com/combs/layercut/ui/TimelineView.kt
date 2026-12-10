package com.combs.layercut.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.combs.layercut.R
import com.combs.layercut.core.AnimationType
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipAnimation
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.Gap
import com.combs.layercut.core.Project
import com.combs.layercut.core.Ripple
import com.combs.layercut.core.Track
import com.combs.layercut.core.TrackKind
import com.combs.layercut.core.formatTimecode
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val BASE_DP_PER_SECOND = 60f
private const val MS_PER_SECOND = 1000f
private const val NUDGE_MS = 500L
private const val MAX_THUMBNAIL_TILES = 60
private const val THUMBNAIL_PX = 160
private const val THUMBNAIL_TIME_STEP_MS = 500L
private const val MIN_TICK_SPACING_DP = 64f
private const val NO_SCROLL = -1
private val TICK_STEPS_SECONDS = listOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600)
private val LANE_HEIGHT = 52.dp
private val CLIP_HEIGHT = 44.dp
private val RULER_HEIGHT = 24.dp
private val HANDLE_WIDTH = 20.dp
private val PLAYHEAD_WIDTH = 2.dp
private val ADD_BUTTON_SIZE = 40.dp

/** Timeline scale in dp per second. Changes with zoom. */
private val LocalDpPerSecond = compositionLocalOf { BASE_DP_PER_SECOND }

/** Time of the snap point a drag is locked to, or null. Drawn as a guide line across the lanes. */
private val LocalSnapGuide = compositionLocalOf<MutableState<Long?>> { mutableStateOf(null) }

/** How close, in dp, an edge must be to an edit point before it snaps. */
private const val SNAP_THRESHOLD_DP = 10f
private val GUIDE_WIDTH = 2.dp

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
    val onAdd: () -> Unit,
    val onSelectGap: (Gap) -> Unit,
    /** Snap point near a dragged edge, or null. */
    val snapEdge: (clipId: String, edgeMs: Long, thresholdMs: Long) -> Long?,
    /** Snapped start and the point it locked to for a dragged clip, or null. */
    val snapSpan: (clipId: String, startMs: Long, durationMs: Long, thresholdMs: Long) -> Pair<Long, Long>?,
)

/**
 * The timeline. The playhead stays fixed in the middle of the view and the tracks slide under it.
 * Dragging the timeline moves the playhead, and playback scrolls the timeline.
 */
@Composable
fun TimelineView(
    project: Project,
    selectedClipId: String?,
    selectedGap: Gap?,
    activeTrackId: String,
    playheadMs: Long,
    actions: TimelineActions,
    modifier: Modifier = Modifier,
    zoom: Float = 1f,
) {
    val dps = BASE_DP_PER_SECOND * zoom
    val guide = remember { mutableStateOf<Long?>(null) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(guide) {
        snapshotFlow { guide.value }.collect { if (it != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    CompositionLocalProvider(LocalDpPerSecond provides dps, LocalSnapGuide provides guide) {
        TimelineBody(project, selectedClipId, selectedGap, activeTrackId, playheadMs, actions, modifier)
    }
}

@Composable
private fun TimelineBody(
    project: Project,
    selectedClipId: String?,
    selectedGap: Gap?,
    activeTrackId: String,
    playheadMs: Long,
    actions: TimelineActions,
    modifier: Modifier,
) {
    val dps = LocalDpPerSecond.current
    val density = LocalDensity.current.density
    val scroll = rememberScrollState()
    val contentWidth = msToDp(project.durationMs, dps)
    // Top picture layer first, so the stack reads like the picture. Audio layers sit below, in order.
    val rows = project.tracks.filter { it.kind == TrackKind.VISUAL }.asReversed() +
        project.tracks.filter { it.kind == TrackKind.AUDIO }
    val latestSeek by rememberUpdatedState(actions.onSeek)
    // The scroll position this code last set itself. Scroll changes that match it are not the user's.
    val selfScrollPx = remember { intArrayOf(NO_SCROLL) }

    // Follow the playhead: playback and button seeks scroll the timeline to the matching spot.
    LaunchedEffect(playheadMs, dps, project.durationMs) {
        // A finger or a fling is moving the timeline. It owns the position until it settles.
        if (scroll.isScrollInProgress) return@LaunchedEffect
        val target = msToPx(playheadMs, density, dps).coerceIn(0, scroll.maxValue)
        if (target != scroll.value) {
            selfScrollPx[0] = target
            scroll.scrollTo(target)
        }
    }
    // Dragging or flinging the timeline moves the playhead.
    LaunchedEffect(dps, density) {
        snapshotFlow { scroll.value }.collect { px ->
            if (scroll.isScrollInProgress && px != selfScrollPx[0]) latestSeek(pxToMs(px.toFloat(), density, dps))
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth().background(Palette.Panel)) {
        val sidePadding = maxWidth / 2
        Row(Modifier.fillMaxSize().horizontalScroll(scroll)) {
            Spacer(Modifier.width(sidePadding))
            Column(Modifier.width(contentWidth).fillMaxHeight()) {
                Ruler(project.durationMs, contentWidth)
                Box(Modifier.weight(1f)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        val peers = { kind: TrackKind -> rows.filter { it.kind == kind }.map { it.id } }
                        rows.forEach { track ->
                            val gap = selectedGap?.takeIf { it.trackId == track.id }
                            Lane(project, track, track.id == activeTrackId, selectedClipId, gap, actions, contentWidth, peers(track.kind))
                        }
                    }
                    SnapGuideLine()
                }
            }
            Spacer(Modifier.width(sidePadding))
        }
        Playhead(Modifier.align(Alignment.TopCenter))
        AddButton(actions.onAdd, Modifier.align(Alignment.CenterEnd).padding(end = 8.dp))
    }
}

@Composable
private fun Playhead(modifier: Modifier) {
    val description = stringResource(R.string.playhead_label)
    Box(
        modifier
            .fillMaxHeight()
            .width(PLAYHEAD_WIDTH)
            .background(Color.White)
            .semantics { contentDescription = description },
    )
}

@Composable
private fun AddButton(onClick: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.add_media)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.White,
        contentColor = Color.Black,
        shadowElevation = 4.dp,
        modifier = modifier.size(ADD_BUTTON_SIZE).semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(EditorIcons.Add, contentDescription = null) }
    }
}

/** Second marks along the top of the timeline. Spacing adapts to zoom so labels never crowd. */
@Composable
private fun Ruler(durationMs: Long, width: Dp) {
    val dps = LocalDpPerSecond.current
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = Palette.TextSecondary, fontSize = 10.sp)
    val stepSeconds = TICK_STEPS_SECONDS.firstOrNull { it * dps >= MIN_TICK_SPACING_DP } ?: TICK_STEPS_SECONDS.last()
    Canvas(Modifier.width(width).height(RULER_HEIGHT)) {
        val totalSeconds = ceil(durationMs / MS_PER_SECOND).toInt()
        var second = 0
        while (second <= totalSeconds) {
            val x = second * dps.dp.toPx()
            drawLine(Palette.Divider, Offset(x, size.height - 6.dp.toPx()), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            // Measured without a width limit, so a label near the edge never wraps or fails to lay out.
            drawText(measurer.measure(clockLabel(second), style), topLeft = Offset(x + 3.dp.toPx(), 2.dp.toPx()))
            second += stepSeconds
        }
    }
}

private fun clockLabel(seconds: Int): String = "%d:%02d".format(seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)

private const val SECONDS_PER_MINUTE = 60

@Composable
private fun Lane(
    project: Project,
    track: Track,
    isActive: Boolean,
    selectedClipId: String?,
    selectedGap: Gap?,
    actions: TimelineActions,
    width: Dp,
    peerIds: List<String>,
) {
    val density = LocalDensity.current.density
    val dps = LocalDpPerSecond.current
    val latestTrack by rememberUpdatedState(track)
    val name = trackName(project, track)
    val description = if (isActive) stringResource(R.string.active_track_selected, name) else stringResource(R.string.active_track_select, name)
    Box(
        Modifier
            .width(width)
            .height(LANE_HEIGHT)
            .background(if (isActive) Palette.LaneActive else Palette.Lane)
            .semantics { contentDescription = description; selected = isActive }
            .pointerInput(track.id, dps) {
                detectTapGestures { offset ->
                    val gap = Ripple.gapAt(latestTrack, pxToMs(offset.x, density, dps))
                    if (gap != null) {
                        actions.onSelectGap(gap)
                    } else {
                        actions.onSelectClip(null)
                        actions.onSelectTrack(latestTrack.id)
                    }
                }
            },
    ) {
        if (selectedGap != null) GapBlock(selectedGap)
        track.clips.forEach { clip ->
            ClipBlock(clip, clip.id == selectedClipId, actions, peerIds, peerIds.indexOf(track.id))
        }
    }
}

/** Highlights the selected gap so it reads as a thing that can be deleted. */
@Composable
private fun GapBlock(gap: Gap) {
    val dps = LocalDpPerSecond.current
    val description = stringResource(R.string.gap_label, formatTimecode(gap.lengthMs))
    Box(
        Modifier
            .offset(x = msToDp(gap.startMs, dps), y = (LANE_HEIGHT - CLIP_HEIGHT) / 2)
            .width(msToDp(gap.lengthMs, dps))
            .height(CLIP_HEIGHT)
            .clip(RoundedCornerShape(8.dp))
            .background(Palette.Accent.copy(alpha = 0.18f))
            .border(2.dp, Palette.Accent, RoundedCornerShape(8.dp))
            .semantics { contentDescription = description; selected = true },
    )
}

/** Vertical line at the snap point a drag is locked to. Shape and position carry the meaning, not colour alone. */
@Composable
private fun BoxScope.SnapGuideLine() {
    val dps = LocalDpPerSecond.current
    val atMs = LocalSnapGuide.current.value ?: return
    Box(
        Modifier
            .offset(x = msToDp(atMs, dps) - GUIDE_WIDTH / 2)
            .width(GUIDE_WIDTH)
            .fillMaxHeight()
            .background(Palette.Accent),
    )
}

@Composable
private fun trackName(project: Project, track: Track): String =
    if (track.kind == TrackKind.AUDIO) {
        stringResource(R.string.audio_layer_label, project.tracks.filter { it.kind == TrackKind.AUDIO }.indexOf(track) + 1)
    } else {
        stringResource(R.string.layer_label, project.tracks.filter { it.kind == TrackKind.VISUAL }.indexOf(track) + 1)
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
    val width = msToDp(clip.durationMs, dps)
    val guide = LocalSnapGuide.current
    val thresholdMs = snapThresholdMs(dps)

    Box(
        Modifier
            .offset(x = msToDp(clip.timelineStartMs, dps), y = (LANE_HEIGHT - CLIP_HEIGHT) / 2 + (dragDy / densityScale).dp)
            .width(width)
            .height(CLIP_HEIGHT)
            .semantics { contentDescription = description; selected = isSelected; customActions = nudgeActions },
    ) {
        Surface(
            color = clipColor(clip.type),
            shape = RoundedCornerShape(8.dp),
            border = if (isSelected) BorderStroke(2.dp, Color.White) else null,
            modifier = Modifier
                .fillMaxSize()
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
                        guide.value = null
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
                            val desired = originMs + pxToMs(totalPx, densityScale, dps)
                            val snapped = actions.snapSpan(clip.id, desired, latest.durationMs, thresholdMs)
                            guide.value = snapped?.second
                            actions.onMoveTo(clip.id, snapped?.first ?: desired)
                        },
                        onDragEnd = { finishDrag() },
                        onDragCancel = { dragDy = 0f; guide.value = null },
                    )
                },
        ) {
            ClipFace(clip, width)
            Ramps(clip)
        }
        if (isSelected) {
            TrimHandle(
                alignment = Alignment.CenterStart,
                descriptionRes = R.string.handle_trim_start,
                edgeMs = { latest.timelineStartMs },
                onGestureStart = actions.onGestureStart,
                onEdgeTo = { actions.onTrimStartTo(clip.id, it) },
                snapEdge = { actions.snapEdge(clip.id, it, thresholdMs) },
            )
            TrimHandle(
                alignment = Alignment.CenterEnd,
                descriptionRes = R.string.handle_trim_end,
                edgeMs = { latest.timelineEndMs },
                onGestureStart = actions.onGestureStart,
                onEdgeTo = { actions.onTrimEndTo(clip.id, it) },
                snapEdge = { actions.snapEdge(clip.id, it, thresholdMs) },
            )
        }
    }
}

/** A wedge at each end of a clip that fades or animates, as wide as the effect lasts. */
@Composable
private fun Ramps(clip: Clip) {
    fun length(fadeMs: Long, anim: ClipAnimation): Long =
        maxOf(fadeMs, if (anim.type == AnimationType.NONE) 0L else anim.durationMs.coerceAtMost(clip.durationMs / 2))
    val inMs = length(clip.fadeInMs, clip.animIn)
    val outMs = length(clip.fadeOutMs, clip.animOut)
    if (inMs <= 0L && outMs <= 0L) return
    Canvas(Modifier.fillMaxSize()) {
        fun wedge(edge: Float, tip: Float) {
            val shade = Path().apply { moveTo(edge, 0f); lineTo(tip, 0f); lineTo(edge, size.height); close() }
            drawPath(shade, Color(0x99000000))
            drawLine(Color.White, Offset(edge, size.height), Offset(tip, 0f), strokeWidth = 2.dp.toPx())
        }
        fun widthOf(ms: Long) = size.width * (ms.toFloat() / clip.durationMs).coerceAtMost(1f)
        if (inMs > 0L) wedge(0f, widthOf(inMs))
        if (outMs > 0L) wedge(size.width, size.width - widthOf(outMs))
    }
}

/** What shows inside a clip: a strip of frames for pictures, a label for sound and text. */
@Composable
private fun ClipFace(clip: Clip, width: Dp) {
    when (clip.type) {
        ClipType.VIDEO, ClipType.IMAGE -> {
            ThumbnailStrip(clip, width)
            Box(Modifier.fillMaxSize().padding(start = 6.dp, bottom = 3.dp), contentAlignment = Alignment.BottomStart) {
                Text(
                    text = formatDuration(clip.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                )
            }
        }
        ClipType.AUDIO -> ClipLabel(stringResource(R.string.type_audio), EditorIcons.Audio)
        ClipType.TEXT -> ClipLabel(clip.text?.text.orEmpty(), EditorIcons.Text)
    }
}

@Composable
private fun ClipLabel(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
private fun ThumbnailStrip(clip: Clip, width: Dp) {
    val tiles = ceil(width.value / CLIP_HEIGHT.value).toInt().coerceIn(1, MAX_THUMBNAIL_TILES)
    val isVideo = clip.type == ClipType.VIDEO
    Row(Modifier.fillMaxSize()) {
        repeat(tiles) { index ->
            val offsetMs = if (isVideo) (clip.sourceSpanMs * (index + 0.5) / tiles).toLong() else 0L
            val atMs = (clip.sourceInMs + offsetMs) / THUMBNAIL_TIME_STEP_MS * THUMBNAIL_TIME_STEP_MS
            val bitmap by rememberThumbnail(clip.uri, isVideo, atMs, THUMBNAIL_PX)
            val picture = bitmap
            if (picture != null) {
                Image(
                    bitmap = picture,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            } else {
                Box(Modifier.weight(1f).fillMaxHeight())
            }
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
    snapEdge: (Long) -> Long?,
) {
    val densityScale = LocalDensity.current.density
    val dps = LocalDpPerSecond.current
    val guide = LocalSnapGuide.current
    val latestSnap by rememberUpdatedState(snapEdge)
    val description = stringResource(descriptionRes)
    Box(
        Modifier
            .align(alignment)
            .width(HANDLE_WIDTH)
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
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
                        val desired = originMs + pxToMs(totalPx, densityScale, dps)
                        val snapped = latestSnap(desired)
                        guide.value = snapped
                        onEdgeTo(snapped ?: desired)
                    },
                    onDragEnd = { guide.value = null },
                    onDragCancel = { guide.value = null },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(2.dp).height(16.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(1.dp)))
    }
}

private fun snapThresholdMs(dps: Float): Long = (SNAP_THRESHOLD_DP / dps * MS_PER_SECOND).roundToLong()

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

/** Fill behind a clip. Pictures cover it with frames. Sound and text are told apart by icon and label, not only colour. */
private fun clipColor(type: ClipType): Color = when (type) {
    ClipType.VIDEO -> Color(0xFF2A3447)
    ClipType.IMAGE -> Color(0xFF2A3447)
    ClipType.AUDIO -> Color(0xFF1F5F66)
    ClipType.TEXT -> Color(0xFF7A4B1E)
}

private fun formatDuration(ms: Long): String = "%.1fs".format(java.util.Locale.US, ms / MS_PER_SECOND)

private fun msToDp(ms: Long, dpPerSecond: Float): Dp = (ms / MS_PER_SECOND * dpPerSecond).dp

private fun msToPx(ms: Long, densityScale: Float, dpPerSecond: Float): Int =
    (ms / MS_PER_SECOND * dpPerSecond * densityScale).roundToInt()

private fun pxToMs(px: Float, densityScale: Float, dpPerSecond: Float): Long =
    (px / densityScale / dpPerSecond * MS_PER_SECOND).roundToLong()
