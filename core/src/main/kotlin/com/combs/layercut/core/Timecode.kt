package com.combs.layercut.core

/** Formats milliseconds as m:ss.t (tenths). Negative input is treated as zero. */
fun formatTimecode(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60_000
    val seconds = (safe % 60_000) / 1_000
    val tenths = (safe % 1_000) / 100
    return "%d:%02d.%d".format(minutes, seconds, tenths)
}
