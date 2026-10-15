package com.combs.layercut.core

/**
 * The part of a project that decides which media the preview player must load.
 *
 * Two projects with equal keys differ only in where clips are drawn: position, size, turn, opacity,
 * keyframes, and animations. The preview can show those changes by updating the compositor, with no
 * rebuild. Anything else, such as a trim, move, filter, or volume change, produces a different key.
 */
fun Project.previewKey(): Project = copy(
    id = "",
    name = "",
    createdAtMs = 0L,
    updatedAtMs = 0L,
    export = ExportSettings(),
    tracks = tracks.map { track ->
        track.copy(
            clips = track.clips.map {
                it.copy(
                    transform = Transform(),
                    keyframes = emptyList(),
                    animIn = ClipAnimation(),
                    animOut = ClipAnimation(),
                )
            },
        )
    },
)
