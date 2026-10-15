package com.combs.layercut.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ProjectJsonTest {
    private fun sample(): Project {
        var p = Project.empty().copy(
            id = "p1",
            name = "Trip",
            canvas = CanvasAspect.SQUARE,
            export = ExportSettings(shortSide = 720, fps = 60, quality = Quality.MEDIUM, codec = VideoCodec.HEVC),
            watermark = Watermark(enabled = true, uri = "content://w", widthPx = 100, heightPx = 50),
        )
        val video = Clip(
            "v", "content://v", ClipType.VIDEO, 0, 500, 4_000, 10_000,
            speed = 1.5f, volume = 2f, fadeInMs = 300, widthPx = 1920, heightPx = 1080,
            transform = Transform(x = 0.2f, rotationDeg = 15f),
            keyframes = listOf(Keyframe(0, Transform()), Keyframe(2_000, Transform(scale = 2f))),
            crop = CropRect(left = 0.1f), quarterTurns = 1, flipH = true, fit = FitMode.FILL,
            filter = FilterPreset.SEPIA, adjustments = Adjustments(brightness = 0.2f),
            animIn = ClipAnimation(AnimationType.ZOOM, 400),
        )
        val title = Clip(
            "t", "", ClipType.TEXT, 0, 0, 2_000, null,
            text = TextSpec("Hello", colorArgb = 0xFFFF0000.toInt(), bold = false),
        )
        p = Timeline.addClip(p, "v0", video)
        p = Timeline.addClip(p, "v1", title)
        return p
    }

    @Test
    fun roundTripPreservesEverything() {
        val original = sample()
        assertEquals(original, ProjectJson.decode(ProjectJson.encode(original)))
    }

    @Test
    fun unknownKeysAreIgnored() {
        val text = ProjectJson.encode(Project.empty()).replaceFirst("{", "{\"futureField\":42,")
        assertEquals(Project.empty(), ProjectJson.decode(text))
    }

    @Test
    fun garbageIsReportedAsFormatError() {
        assertFailsWith<ProjectFormatException> { ProjectJson.decode("not json") }
        assertFailsWith<ProjectFormatException> { ProjectJson.decode("{}") }
    }

    @Test
    fun invalidValuesAreReportedAsFormatError() {
        val bad = ProjectJson.encode(sample()).replace("\"volume\":2.0", "\"volume\":99.0")
        assertFailsWith<ProjectFormatException> { ProjectJson.decode(bad) }
    }

    @Test
    fun newerSchemaIsRejected() {
        val future = ProjectJson.encode(Project.empty().copy(schemaVersion = Project.SCHEMA_VERSION + 1))
        assertFailsWith<ProjectFormatException> { ProjectJson.decode(future) }
    }
}
