package com.combs.layercut

import android.util.Log
import org.json.JSONObject

/**
 * Structured JSON logging. Every entry carries timestamp, level, message, service and request ID.
 * Never pass URIs, file names, or anything user-identifying as a field.
 */
object AppLog {
    private const val TAG = "LayerCut"
    private const val SERVICE = "layercut"
    private const val NO_REQUEST = "-"

    fun info(message: String, requestId: String = NO_REQUEST, vararg fields: Pair<String, Any?>) {
        Log.i(TAG, entry("INFO", message, requestId, fields))
    }

    fun warn(message: String, requestId: String = NO_REQUEST, vararg fields: Pair<String, Any?>) {
        Log.w(TAG, entry("WARN", message, requestId, fields))
    }

    fun error(message: String, throwable: Throwable, requestId: String = NO_REQUEST, vararg fields: Pair<String, Any?>) {
        Log.e(TAG, entry("ERROR", message, requestId, fields), throwable)
    }

    private fun entry(level: String, message: String, requestId: String, fields: Array<out Pair<String, Any?>>): String =
        JSONObject().apply {
            put("timestamp", System.currentTimeMillis())
            put("level", level)
            put("message", message)
            put("service", SERVICE)
            put("requestId", requestId)
            fields.forEach { (key, value) -> put(key, value) }
        }.toString()
}
