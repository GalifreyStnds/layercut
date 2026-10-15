package com.combs.layercut.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/** Output frame shapes for the common social platforms. */
enum class CanvasAspect(val widthRatio: Int, val heightRatio: Int, val label: String) {
    PORTRAIT_9_16(9, 16, "9:16"),
    PORTRAIT_4_5(4, 5, "4:5"),
    SQUARE(1, 1, "1:1"),
    LANDSCAPE_4_3(4, 3, "4:3"),
    LANDSCAPE_16_9(16, 9, "16:9");

    /** Pixel size for a canvas whose shorter side is [shortSide]. Both sides come out even for the encoder. */
    fun pixelSize(shortSide: Int): Pair<Int, Int> {
        val short = makeEven(shortSide)
        val longSide = makeEven((short.toLong() * max(widthRatio, heightRatio) / min(widthRatio, heightRatio)).toInt())
        return when {
            widthRatio < heightRatio -> short to longSide
            widthRatio > heightRatio -> longSide to short
            else -> short to short
        }
    }

    private fun makeEven(value: Int): Int = value - value % 2
}

enum class Quality(val bitsPerPixel: Double) { LOW(0.05), MEDIUM(0.08), HIGH(0.12) }

enum class VideoCodec(val bitrateFactor: Double) { H264(1.0), HEVC(0.7) }

@Serializable
data class ExportSettings(
    val shortSide: Int = 1080,
    val fps: Int = 30,
    val quality: Quality = Quality.HIGH,
    val codec: VideoCodec = VideoCodec.H264,
) {
    init {
        require(shortSide in SHORT_SIDE_OPTIONS) { "Unsupported resolution." }
        require(fps in FPS_OPTIONS) { "Unsupported frame rate." }
    }

    /** Target video bitrate in bits per second for a frame of [width] by [height]. */
    fun videoBitrate(width: Int, height: Int): Int =
        (width.toDouble() * height * fps * quality.bitsPerPixel * codec.bitrateFactor).roundToInt()

    companion object {
        val SHORT_SIDE_OPTIONS = listOf(720, 1080, 1440, 2160)
        val FPS_OPTIONS = listOf(24, 25, 30, 50, 60)
    }
}

enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

/** Where a watermark sits on the canvas, as an overlay scale and a canvas-normalized center. */
data class WatermarkPlacement(val scale: Float, val x: Float, val y: Float)

/** A small image stamped on every export. Size is a fraction of canvas width. */
@Serializable
data class Watermark(
    val enabled: Boolean = false,
    val uri: String = "",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val corner: Corner = Corner.BOTTOM_RIGHT,
    val widthFraction: Float = 0.15f,
    val opacity: Float = 0.8f,
    val marginFraction: Float = 0.03f,
) {
    init {
        require(widthFraction in MIN_WIDTH..MAX_WIDTH) { "Watermark size is out of range." }
        require(opacity in 0f..1f) { "Watermark opacity must be between 0 and 1." }
        require(marginFraction in 0f..MAX_MARGIN) { "Watermark margin is out of range." }
    }

    val isUsable: Boolean get() = enabled && uri.isNotEmpty() && widthPx > 0 && heightPx > 0

    /** Computes scale and position for a canvas of [canvasW] by [canvasH]. Assumes [isUsable]. */
    fun placement(canvasW: Int, canvasH: Int): WatermarkPlacement {
        val targetWidthPx = widthFraction * canvasW
        val targetHeightPx = targetWidthPx * heightPx / widthPx
        val marginPx = marginFraction * canvasW
        val halfWidth = targetWidthPx / canvasW
        val halfHeight = targetHeightPx / canvasH
        val edgeX = 1f - 2f * marginPx / canvasW
        val edgeY = 1f - 2f * marginPx / canvasH
        val right = corner == Corner.TOP_RIGHT || corner == Corner.BOTTOM_RIGHT
        val top = corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT
        val x = if (right) edgeX - halfWidth else -(edgeX - halfWidth)
        val y = if (top) edgeY - halfHeight else -(edgeY - halfHeight)
        return WatermarkPlacement(scale = targetWidthPx / widthPx, x = x, y = y)
    }

    companion object {
        const val MIN_WIDTH = 0.05f
        const val MAX_WIDTH = 0.5f
        const val MAX_MARGIN = 0.2f
    }
}
