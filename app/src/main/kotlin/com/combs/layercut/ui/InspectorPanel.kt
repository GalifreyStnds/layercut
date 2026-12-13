package com.combs.layercut.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.combs.layercut.R
import com.combs.layercut.core.Adjustments
import com.combs.layercut.core.AnimationType
import com.combs.layercut.core.Clip
import com.combs.layercut.core.ClipAnimation
import com.combs.layercut.core.ClipMath
import com.combs.layercut.core.ClipType
import com.combs.layercut.core.CropRect
import com.combs.layercut.core.FilterPreset
import com.combs.layercut.core.FitMode
import com.combs.layercut.core.TextSpec
import com.combs.layercut.core.Transform
import kotlin.math.roundToInt

private const val PERCENT = 100
private const val MS_PER_SECOND = 1000f
private const val MAX_FADE_MS = 5_000f
private const val MAX_ANIM_MS = 2_000f
private const val MAX_CROP_SIDE = 0.45f
private const val MAX_MOVE_OFFSET = 1.5f
private const val MAX_SCALE = 5f
private const val MIN_SCALE = 0.1f
private const val MAX_ROTATION = 180f
private const val KEYFRAME_REMOVE_WINDOW_MS = 250L
private val SPEED_CHOICES = listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 5f, 10f)

/** Tabs in the clip inspector. Which ones show depends on what the clip is. */
enum class InspectorTab(@StringRes val label: Int) {
    SPEED(R.string.tab_speed),
    AUDIO(R.string.tab_audio),
    MOVE(R.string.tab_move),
    CROP(R.string.tab_crop),
    LOOK(R.string.tab_look),
    ANIMATE(R.string.tab_animate),
    TEXT(R.string.tab_text),
}

fun tabsFor(clip: Clip): List<InspectorTab> = when (clip.type) {
    ClipType.VIDEO -> listOf(
        InspectorTab.SPEED, InspectorTab.AUDIO, InspectorTab.MOVE, InspectorTab.CROP, InspectorTab.LOOK, InspectorTab.ANIMATE,
    )
    ClipType.IMAGE -> listOf(InspectorTab.MOVE, InspectorTab.CROP, InspectorTab.LOOK, InspectorTab.ANIMATE)
    ClipType.TEXT -> listOf(InspectorTab.TEXT, InspectorTab.MOVE, InspectorTab.ANIMATE)
    ClipType.AUDIO -> listOf(InspectorTab.SPEED, InspectorTab.AUDIO)
}

/** What the inspector can ask the editor to do. */
data class InspectorActions(
    val onAdjust: ((Clip) -> Clip) -> Unit,
    val onSpeed: (Float) -> Unit,
    val onTransform: (Transform) -> Unit,
    val onAddKeyframe: () -> Unit,
    val onRemoveKeyframe: () -> Unit,
    val onDetachAudio: () -> Unit,
    val onReset: ((Clip) -> Clip) -> Unit,
)

/** What "Reset" does for a tool, or null when the tool offers none. */
fun resetFor(tab: InspectorTab): ((Clip) -> Clip)? = when (tab) {
    InspectorTab.MOVE -> { clip ->
        val centred = clip.copy(transform = Transform(), keyframes = emptyList())
        // Text keeps its own fit; the panel does not offer fit controls for it.
        if (clip.type == ClipType.TEXT) centred else centred.copy(fit = FitMode.FIT, blurBackground = false)
    }
    InspectorTab.CROP -> { clip -> clip.copy(crop = CropRect(), quarterTurns = 0, flipH = false, flipV = false) }
    InspectorTab.LOOK -> { clip -> clip.copy(filter = FilterPreset.NONE, adjustments = Adjustments()) }
    else -> null
}

/** The controls for one tool of the selected clip. */
@Composable
fun InspectorTabContent(tab: InspectorTab, clip: Clip, playheadMs: Long, actions: InspectorActions) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (tab) {
            InspectorTab.SPEED -> SpeedTab(clip, actions)
            InspectorTab.AUDIO -> AudioTab(clip, actions)
            InspectorTab.MOVE -> MoveTab(clip, playheadMs, actions)
            InspectorTab.CROP -> CropTab(clip, actions)
            InspectorTab.LOOK -> LookTab(clip, actions)
            InspectorTab.ANIMATE -> AnimateTab(clip, actions)
            InspectorTab.TEXT -> TextTab(clip, actions)
        }
    }
}

@Composable
private fun SpeedTab(clip: Clip, actions: InspectorActions) {
    ChipRow {
        SPEED_CHOICES.forEach { speed ->
            ChoiceChip(speedText(speed), clip.speed == speed) { actions.onSpeed(speed) }
        }
    }
}

private fun speedText(speed: Float): String = if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"

@Composable
private fun AudioTab(clip: Clip, actions: InspectorActions) {
    LabeledSlider(
        stringResource(R.string.volume_label, (clip.volume * PERCENT).roundToInt()),
        clip.volume, 0f..Clip.MAX_VOLUME,
        { v -> actions.onAdjust { it.copy(volume = v) } },
    )
    LabeledSlider(
        stringResource(R.string.fade_in_label, seconds(clip.fadeInMs)),
        clip.fadeInMs.toFloat(), 0f..MAX_FADE_MS.coerceAtMost(clip.durationMs.toFloat()),
        { v -> actions.onAdjust { it.copy(fadeInMs = v.toLong()) } },
    )
    LabeledSlider(
        stringResource(R.string.fade_out_label, seconds(clip.fadeOutMs)),
        clip.fadeOutMs.toFloat(), 0f..MAX_FADE_MS.coerceAtMost(clip.durationMs.toFloat()),
        { v -> actions.onAdjust { it.copy(fadeOutMs = v.toLong()) } },
    )
    if (clip.type == ClipType.VIDEO) {
        LabeledSwitch(stringResource(R.string.mute_clip), clip.muted) { m -> actions.onAdjust { it.copy(muted = m) } }
        FilledTonalButton(onClick = actions.onDetachAudio, enabled = !clip.muted) {
            Text(stringResource(R.string.detach_audio))
        }
    }
}

@Composable
private fun MoveTab(clip: Clip, playheadMs: Long, actions: InspectorActions) {
    val local = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.durationMs)
    val t = ClipMath.sample(clip, local)
    LabeledSlider(
        stringResource(R.string.pos_x), t.x, -MAX_MOVE_OFFSET..MAX_MOVE_OFFSET,
        { actions.onTransform(t.copy(x = it)) },
    )
    LabeledSlider(
        stringResource(R.string.pos_y), t.y, -MAX_MOVE_OFFSET..MAX_MOVE_OFFSET,
        { actions.onTransform(t.copy(y = it)) },
    )
    LabeledSlider(
        stringResource(R.string.scale_label, (t.scale * PERCENT).roundToInt()), t.scale, MIN_SCALE..MAX_SCALE,
        { actions.onTransform(t.copy(scale = it)) },
    )
    LabeledSlider(
        stringResource(R.string.rotation_label, t.rotationDeg.roundToInt()), t.rotationDeg, -MAX_ROTATION..MAX_ROTATION,
        { actions.onTransform(t.copy(rotationDeg = it)) },
    )
    LabeledSlider(
        stringResource(R.string.opacity_label, (t.opacity * PERCENT).roundToInt()), t.opacity, 0f..1f,
        { actions.onTransform(t.copy(opacity = it)) },
    )
    KeyframeControls(clip, local, actions)
    if (clip.type != ClipType.TEXT) FitControls(clip, actions)
}

@Composable
private fun KeyframeControls(clip: Clip, localMs: Long, actions: InspectorActions) {
    Text(stringResource(R.string.keyframe_count, clip.keyframes.size))
    ChipRow {
        Button(onClick = actions.onAddKeyframe) { Text(stringResource(R.string.add_keyframe)) }
        val nearby = clip.keyframes.any { kotlin.math.abs(it.timeMs - localMs) <= KEYFRAME_REMOVE_WINDOW_MS }
        FilledTonalButton(onClick = actions.onRemoveKeyframe, enabled = nearby) {
            Text(stringResource(R.string.remove_keyframe))
        }
    }
}

@Composable
private fun FitControls(clip: Clip, actions: InspectorActions) {
    ChipRow {
        ChoiceChip(stringResource(R.string.fit_fit), clip.fit == FitMode.FIT) { actions.onAdjust { it.copy(fit = FitMode.FIT) } }
        ChoiceChip(stringResource(R.string.fit_fill), clip.fit == FitMode.FILL) { actions.onAdjust { it.copy(fit = FitMode.FILL) } }
        ChoiceChip(stringResource(R.string.fit_native), clip.fit == FitMode.NATIVE) {
            actions.onAdjust { it.copy(fit = FitMode.NATIVE) }
        }
    }
    LabeledSwitch(stringResource(R.string.blur_bg), clip.blurBackground) { b -> actions.onAdjust { it.copy(blurBackground = b) } }
}

@Composable
private fun CropTab(clip: Clip, actions: InspectorActions) {
    fun crop(change: (CropRect) -> CropRect) = actions.onAdjust { it.copy(crop = change(it.crop)) }
    LabeledSlider(stringResource(R.string.crop_left), clip.crop.left, 0f..MAX_CROP_SIDE) { v -> crop { it.copy(left = v) } }
    LabeledSlider(stringResource(R.string.crop_right), clip.crop.right, 0f..MAX_CROP_SIDE) { v -> crop { it.copy(right = v) } }
    LabeledSlider(stringResource(R.string.crop_top), clip.crop.top, 0f..MAX_CROP_SIDE) { v -> crop { it.copy(top = v) } }
    LabeledSlider(stringResource(R.string.crop_bottom), clip.crop.bottom, 0f..MAX_CROP_SIDE) { v -> crop { it.copy(bottom = v) } }
    ChipRow {
        FilledTonalButton(onClick = { actions.onAdjust { it.copy(quarterTurns = (it.quarterTurns + 1) % 4) } }) {
            Text(stringResource(R.string.rotate_90))
        }
        ChoiceChip(stringResource(R.string.flip_h), clip.flipH) { actions.onAdjust { it.copy(flipH = !it.flipH) } }
        ChoiceChip(stringResource(R.string.flip_v), clip.flipV) { actions.onAdjust { it.copy(flipV = !it.flipV) } }
    }
}

@Composable
private fun LookTab(clip: Clip, actions: InspectorActions) {
    ChipRow {
        FilterPreset.entries.forEach { preset ->
            ChoiceChip(stringResource(filterLabel(preset)), clip.filter == preset) {
                actions.onAdjust { it.copy(filter = preset) }
            }
        }
    }
    val a = clip.adjustments
    LabeledSlider(stringResource(R.string.brightness), a.brightness, -1f..1f) { v ->
        actions.onAdjust { it.copy(adjustments = it.adjustments.copy(brightness = v)) }
    }
    LabeledSlider(stringResource(R.string.contrast), a.contrast, -1f..1f) { v ->
        actions.onAdjust { it.copy(adjustments = it.adjustments.copy(contrast = v)) }
    }
    LabeledSlider(stringResource(R.string.saturation), a.saturation, -1f..1f) { v ->
        actions.onAdjust { it.copy(adjustments = it.adjustments.copy(saturation = v)) }
    }
}

@Composable
private fun AnimateTab(clip: Clip, actions: InspectorActions) {
    // One end at a time: two stacked pickers pushed the second one below the panel's fold.
    var opening by remember(clip.id) { mutableStateOf(true) }
    ChipRow {
        ChoiceChip(stringResource(R.string.anim_in), opening) { opening = true }
        ChoiceChip(stringResource(R.string.anim_out), !opening) { opening = false }
    }
    if (opening) {
        AnimationPicker(clip.animIn) { next -> actions.onAdjust { it.copy(animIn = next) } }
    } else {
        AnimationPicker(clip.animOut) { next -> actions.onAdjust { it.copy(animOut = next) } }
    }
}

@Composable
private fun AnimationPicker(current: ClipAnimation, onChange: (ClipAnimation) -> Unit) {
    ChipRow {
        AnimationType.entries.forEach { type ->
            ChoiceChip(stringResource(animationLabel(type)), current.type == type) { onChange(current.copy(type = type)) }
        }
    }
    LabeledSlider(
        stringResource(R.string.anim_length, seconds(current.durationMs)),
        current.durationMs.toFloat(), 0f..MAX_ANIM_MS,
        { onChange(current.copy(durationMs = it.toLong())) },
    )
}

@Composable
private fun TextTab(clip: Clip, actions: InspectorActions) {
    val spec = clip.text ?: return
    fun edit(change: (TextSpec) -> TextSpec) = actions.onAdjust { c -> c.copy(text = c.text?.let(change)) }
    OutlinedTextField(
        value = spec.text,
        onValueChange = { v -> if (v.isNotEmpty()) edit { it.copy(text = v) } },
        label = { Text(stringResource(R.string.text_content)) },
        modifier = Modifier.fillMaxWidth(),
    )
    LabeledSlider(stringResource(R.string.text_size), spec.sizeFraction, 0.03f..0.4f) { v -> edit { it.copy(sizeFraction = v) } }
    ChipRow {
        TEXT_COLORS.forEach { (label, argb) ->
            ChoiceChip(stringResource(label), spec.colorArgb == argb) { edit { it.copy(colorArgb = argb) } }
        }
    }
    LabeledSwitch(stringResource(R.string.text_bold), spec.bold) { b -> edit { it.copy(bold = b) } }
    LabeledSwitch(stringResource(R.string.text_background), spec.backgroundArgb != 0) { on ->
        edit { it.copy(backgroundArgb = if (on) BACKGROUND_ARGB else 0) }
    }
}

private const val BACKGROUND_ARGB = 0xB3000000.toInt()

private val TEXT_COLORS = listOf(
    R.string.color_white to 0xFFFFFFFF.toInt(),
    R.string.color_black to 0xFF000000.toInt(),
    R.string.color_yellow to 0xFFFFEB3B.toInt(),
    R.string.color_red to 0xFFF44336.toInt(),
    R.string.color_blue to 0xFF2196F3.toInt(),
    R.string.color_green to 0xFF4CAF50.toInt(),
)

private fun seconds(ms: Long): String = String.format(java.util.Locale.US, "%.1f", ms / MS_PER_SECOND)

@StringRes
private fun filterLabel(preset: FilterPreset): Int = when (preset) {
    FilterPreset.NONE -> R.string.filter_none
    FilterPreset.BLACK_WHITE -> R.string.filter_bw
    FilterPreset.SEPIA -> R.string.filter_sepia
    FilterPreset.WARM -> R.string.filter_warm
    FilterPreset.COOL -> R.string.filter_cool
    FilterPreset.VIVID -> R.string.filter_vivid
    FilterPreset.FADED -> R.string.filter_faded
    FilterPreset.INVERT -> R.string.filter_invert
}

@StringRes
private fun animationLabel(type: AnimationType): Int = when (type) {
    AnimationType.NONE -> R.string.anim_none
    AnimationType.FADE -> R.string.anim_fade
    AnimationType.ZOOM -> R.string.anim_zoom
    AnimationType.SLIDE_LEFT -> R.string.anim_slide_left
    AnimationType.SLIDE_RIGHT -> R.string.anim_slide_right
    AnimationType.SLIDE_UP -> R.string.anim_slide_up
    AnimationType.SLIDE_DOWN -> R.string.anim_slide_down
}
