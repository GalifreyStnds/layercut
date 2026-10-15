package com.combs.layercut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.combs.layercut.core.TextSpec
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Draws titles and stickers into transparent PNG files. The video pipeline treats them as images.
 * Files are cached by content, so an unchanged title is drawn once.
 */
class TextRenderer(context: Context) {
    private val directory = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }

    /** Returns the PNG for [spec] sized for a canvas whose short side is [shortSide] pixels. */
    fun render(spec: TextSpec, canvasWidth: Int, shortSide: Int): Uri {
        val file = File(directory, "${cacheKey(spec, canvasWidth, shortSide)}.png")
        if (!file.isFile || file.length() == 0L) draw(spec, canvasWidth, shortSide, file)
        return Uri.fromFile(file)
    }

    private fun draw(spec: TextSpec, canvasWidth: Int, shortSide: Int, target: File) {
        val textSize = spec.sizeFraction * shortSide
        val padding = (textSize * PADDING_FACTOR).roundToInt()
        val maxTextWidth = (canvasWidth * MAX_WIDTH_FRACTION).roundToInt() - 2 * padding
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.colorArgb
            this.textSize = textSize
            typeface = if (spec.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val wanted = ceil(Layout.getDesiredWidth(spec.text, paint)).toInt()
        val textWidth = wanted.coerceIn(1, maxTextWidth.coerceAtLeast(1))
        val layout = StaticLayout.Builder.obtain(spec.text, 0, spec.text.length, paint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val width = (textWidth + 2 * padding).coerceAtLeast(MIN_SIDE_PX)
        val height = (layout.height + 2 * padding).coerceAtLeast(MIN_SIDE_PX)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            if (spec.backgroundArgb != 0) {
                val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.backgroundArgb }
                val radius = textSize * CORNER_FACTOR
                canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, background)
            }
            canvas.translate(padding.toFloat(), padding.toFloat())
            layout.draw(canvas)
            val temp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(temp).use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
            if (!temp.renameTo(target)) error("Could not store rendered text.")
        } finally {
            bitmap.recycle()
        }
    }

    private fun cacheKey(spec: TextSpec, canvasWidth: Int, shortSide: Int): String =
        listOf(spec.text, spec.sizeFraction, spec.colorArgb, spec.backgroundArgb, spec.bold, canvasWidth, shortSide)
            .joinToString("|")
            .hashCode()
            .toUInt()
            .toString(HEX_RADIX)

    private companion object {
        const val CACHE_DIR = "text"
        const val PADDING_FACTOR = 0.25f
        const val CORNER_FACTOR = 0.3f
        const val MAX_WIDTH_FRACTION = 0.92f
        const val MIN_SIDE_PX = 8
        const val PNG_QUALITY = 100
        const val HEX_RADIX = 16
    }
}
