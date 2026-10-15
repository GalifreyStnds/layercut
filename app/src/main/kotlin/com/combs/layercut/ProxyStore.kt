package com.combs.layercut

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * Finds the small, fast-seeking preview copy of a video. Proxies live in app storage, are named after
 * the source, and are never used for export. A source with no proxy simply previews from the original.
 */
class ProxyStore(context: Context) {
    private val dir = File(context.filesDir, PROXY_DIR)

    /** Where the proxy for [sourceUri] is or will be written. */
    fun fileFor(sourceUri: String): File = File(dir, "${hash(sourceUri)}.mp4")

    /** The finished proxy for [sourceUri], or null when none exists yet. */
    fun existing(sourceUri: String): Uri? =
        fileFor(sourceUri).takeIf { it.isFile && it.length() > 0 }?.let(Uri::fromFile)

    /** True when an earlier attempt failed, so the same file is not retried on every launch. */
    fun hasFailed(sourceUri: String): Boolean = marker(sourceUri).isFile

    fun markFailed(sourceUri: String) {
        dir.mkdirs()
        marker(sourceUri).createNewFile()
    }

    /** Large sources are worth a proxy. Small ones already decode fast. */
    fun needsProxy(widthPx: Int, heightPx: Int): Boolean =
        widthPx > 0 && heightPx > 0 && minOf(widthPx, heightPx) > PROXY_TRIGGER_SHORT_SIDE

    private fun marker(sourceUri: String) = File(dir, "${hash(sourceUri)}.failed")

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val PROXY_SHORT_SIDE = 480
        private const val PROXY_DIR = "proxies"
        private const val PROXY_TRIGGER_SHORT_SIDE = 600
    }
}
