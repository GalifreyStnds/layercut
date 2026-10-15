package com.combs.layercut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import java.io.File
import java.io.IOException

/**
 * Tiny generated PNGs that stand in for layers with no user media: a transparent one for the clock
 * layer and a solid one for the background. They are cached on disk by size and colour.
 */
class GeneratedImages(context: Context) {
    private val directory = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }

    /** A fully transparent image. */
    fun transparent(): Uri = solid(TRANSPARENT_SIZE_PX, TRANSPARENT_SIZE_PX, Color.TRANSPARENT)

    /** A solid image. An alpha of zero means "unset" and renders as opaque black, since video has no transparency. */
    fun solid(widthPx: Int, heightPx: Int, argb: Int): Uri {
        val color = if (Color.alpha(argb) == 0 && argb != Color.TRANSPARENT) Color.BLACK else argb
        val file = File(directory, "fill_${widthPx}x${heightPx}_${Integer.toHexString(color)}.png")
        if (!file.isFile || file.length() == 0L) write(file, widthPx, heightPx, color)
        return Uri.fromFile(file)
    }

    private fun write(file: File, widthPx: Int, heightPx: Int, color: Int) {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            val partial = File(file.parentFile, "${file.name}.tmp")
            partial.outputStream().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)) {
                    throw IOException("Could not encode a generated image.")
                }
            }
            if (!partial.renameTo(file)) throw IOException("Could not store a generated image.")
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val CACHE_DIR = "generated"
        const val TRANSPARENT_SIZE_PX = 2
        const val PNG_QUALITY = 100
    }
}
