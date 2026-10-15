# LayerCut

Offline, lightweight, layered video editor for Android. Personal use. No accounts, no network, no AI.

## Status

Stage 1 of 4. Import, layered timeline, trim, split, move, undo, and live preview.
Export, watermark, and social presets are Stage 2 and 3.

| Stage | Contents | State |
|---|---|---|
| 1 | Import video and images, 3 visual tracks plus 1 audio track, trim, split, move, undo, preview | Written, not yet built on a device |
| 2 | Export 1080p H.264 with AAC, save to gallery via MediaStore, watermark overlay | Not started |
| 3 | Social presets, speed, volume, fades, rotate, crop, fit/fill/blur background | Not started |
| 4 | Text, stickers, filters, transitions, keyframes | Not started |

## Build

1. Open this folder in Android Studio (current stable). It creates `local.properties` and the Gradle wrapper.
2. Run the core tests first: `./gradlew :core:test`
3. Run the app on a physical device, API 26 or higher: `./gradlew :app:installDebug`

If Android Studio flags a version, bump `gradle/libs.versions.toml`. Media3 is the one to watch, since the
Transformer and CompositionPlayer APIs are marked unstable and change between releases.

## Layout

| Path | Purpose |
|---|---|
| `core/` | Pure Kotlin timeline model and edit rules. No Android dependencies. Unit tested. |
| `app/CompositionFactory.kt` | Turns the project into a Media3 Composition. One sequence per track. |
| `app/PreviewController.kt` | Plays the Composition. Rebuilt after each settled edit. |
| `app/EditorViewModel.kt` | Applies edits through `Timeline`, owns undo, imports media. |
| `app/ui/` | Compose screen and timeline. |

Preview and export will use the same Composition, so what you see is what renders.

## Rules the timeline enforces

- Visual tracks hold video and images. The audio track holds audio.
- Clips on one track cannot overlap. Different tracks can.
- Minimum clip length is 100 ms.
- Video and audio trims stay inside the source. Images can be any length.
- A rejected edit changes nothing.

## Known risks to verify on a device

These could not be checked in the workspace that produced this code. It had no Android SDK and
no access to Maven repositories, so nothing in `app/` was compiled and no test was run.

1. **Compile errors.** The app module has never been built. Expect small fixes.
2. **Layer order.** `CompositionFactory.FIRST_SEQUENCE_IS_BOTTOM` is a guess. Put an image on Layer 2 over a
   video on Layer 1. If the image is hidden, flip the flag.
3. **Overlay sizing.** Overlays fill the whole frame by default. Small overlays and picture in picture need
   per-layer sizing. That arrives in Stage 3.
4. **Image layers with sound.** Image-only layers declare no audio. Video layers declare audio. Confirm that
   mixed content previews without errors.
5. **Preview rebuild.** The player is rebuilt after every settled edit. Watch for flicker on long timelines.
6. **Picked file access.** Photo picker access lasts for the session. A project does not survive an app restart.
   Saving projects is not built.

## Not built yet

Save and load projects, export, watermark, presets, speed, volume, fades, text, stickers, filters,
transitions, keyframes, zoom of the timeline.

## Privacy

No INTERNET permission. No analytics. Logs are structured JSON and never contain file names or URIs.
