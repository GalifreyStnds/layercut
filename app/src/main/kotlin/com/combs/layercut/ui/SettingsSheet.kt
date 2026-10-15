package com.combs.layercut.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.combs.layercut.R
import com.combs.layercut.core.CanvasAspect
import com.combs.layercut.core.Corner
import com.combs.layercut.core.ExportSettings
import com.combs.layercut.core.Project
import com.combs.layercut.core.Quality
import com.combs.layercut.core.VideoCodec
import com.combs.layercut.core.Watermark
import kotlin.math.roundToInt

private const val PERCENT = 100

/** Canvas shape, watermark, and export quality for the whole project. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    project: Project,
    onChange: ((Project) -> Project) -> Unit,
    onPickWatermark: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Heading(R.string.canvas_title)
            CanvasChoices(project.canvas) { aspect -> onChange { it.copy(canvas = aspect) } }
            Heading(R.string.watermark_title)
            WatermarkControls(project.watermark, onPickWatermark) { w -> onChange { it.copy(watermark = w) } }
            Heading(R.string.export_settings_title)
            ExportChoices(project.export) { e -> onChange { it.copy(export = e) } }
        }
    }
}

@Composable
private fun Heading(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun CanvasChoices(current: CanvasAspect, onPick: (CanvasAspect) -> Unit) {
    ChipRow {
        CanvasAspect.entries.forEach { aspect ->
            ChoiceChip(stringResource(canvasLabel(aspect)), aspect == current) { onPick(aspect) }
        }
    }
}

@Composable
private fun WatermarkControls(current: Watermark, onPick: () -> Unit, onChange: (Watermark) -> Unit) {
    FilledTonalButton(onClick = onPick) { Text(stringResource(R.string.pick_watermark)) }
    if (current.uri.isEmpty()) return
    LabeledSwitch(stringResource(R.string.watermark_on), current.enabled) { onChange(current.copy(enabled = it)) }
    ChipRow {
        Corner.entries.forEach { corner ->
            ChoiceChip(stringResource(cornerLabel(corner)), current.corner == corner) { onChange(current.copy(corner = corner)) }
        }
    }
    LabeledSlider(
        stringResource(R.string.watermark_size, (current.widthFraction * PERCENT).roundToInt()),
        current.widthFraction, Watermark.MIN_WIDTH..Watermark.MAX_WIDTH,
        { onChange(current.copy(widthFraction = it)) },
    )
    LabeledSlider(
        stringResource(R.string.opacity_label, (current.opacity * PERCENT).roundToInt()),
        current.opacity, 0f..1f,
        { onChange(current.copy(opacity = it)) },
    )
}

@Composable
private fun ExportChoices(current: ExportSettings, onChange: (ExportSettings) -> Unit) {
    Text(stringResource(R.string.resolution))
    ChipRow {
        ExportSettings.SHORT_SIDE_OPTIONS.forEach { side ->
            ChoiceChip("${side}p", side == current.shortSide) { onChange(current.copy(shortSide = side)) }
        }
    }
    Text(stringResource(R.string.frame_rate))
    ChipRow {
        ExportSettings.FPS_OPTIONS.forEach { fps ->
            ChoiceChip("$fps", fps == current.fps) { onChange(current.copy(fps = fps)) }
        }
    }
    Text(stringResource(R.string.quality))
    ChipRow {
        Quality.entries.forEach { q ->
            ChoiceChip(stringResource(qualityLabel(q)), q == current.quality) { onChange(current.copy(quality = q)) }
        }
    }
    Text(stringResource(R.string.codec))
    ChipRow {
        ChoiceChip(stringResource(R.string.codec_h264), current.codec == VideoCodec.H264) {
            onChange(current.copy(codec = VideoCodec.H264))
        }
        ChoiceChip(stringResource(R.string.codec_hevc), current.codec == VideoCodec.HEVC) {
            onChange(current.copy(codec = VideoCodec.HEVC))
        }
    }
}

@StringRes
private fun canvasLabel(aspect: CanvasAspect): Int = when (aspect) {
    CanvasAspect.PORTRAIT_9_16 -> R.string.canvas_9_16
    CanvasAspect.PORTRAIT_4_5 -> R.string.canvas_4_5
    CanvasAspect.SQUARE -> R.string.canvas_1_1
    CanvasAspect.LANDSCAPE_4_3 -> R.string.canvas_4_3
    CanvasAspect.LANDSCAPE_16_9 -> R.string.canvas_16_9
}

@StringRes
private fun cornerLabel(corner: Corner): Int = when (corner) {
    Corner.TOP_LEFT -> R.string.corner_tl
    Corner.TOP_RIGHT -> R.string.corner_tr
    Corner.BOTTOM_LEFT -> R.string.corner_bl
    Corner.BOTTOM_RIGHT -> R.string.corner_br
}

@StringRes
private fun qualityLabel(quality: Quality): Int = when (quality) {
    Quality.LOW -> R.string.quality_low
    Quality.MEDIUM -> R.string.quality_medium
    Quality.HIGH -> R.string.quality_high
}
