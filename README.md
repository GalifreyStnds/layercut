# LayerCut

Offline, lightweight, layered video editor for Android. Personal use. No accounts, no network, no AI.

## What it does

- Import video and images from the gallery picker. Audio files come from the file picker. Every pick, audio included, is copied into the project, so moving or deleting the original does not break it.
- Editor layout: preview, transport, a timeline with a fixed center playhead (drag the timeline to scrub), and a bottom tool strip that changes when a clip is selected.
- Three picture layers plus three audio layers. Trim, split, move, duplicate, drag between layers, undo.
- Per clip: speed, volume, fade in and out, mute, detach audio, position, size, rotation, opacity,
  keyframes, crop, 90 degree turns, flips, fit or fill or original size, blurred background,
  7 filters, brightness, contrast, saturation, enter and exit animations.
- Titles and emoji stickers. Freeze frame. Voiceover recording.
- Canvas shapes for social: 9:16, 4:5, 1:1, 4:3, 16:9.
- Watermark image in any corner with size and opacity.
- Projects save automatically and reopen from a project list.
- Export H.264 or HEVC with AAC audio, 720p to 4K, 24 to 60 fps, three quality levels.
  Saved to Movies/LayerCut in the gallery.

## Not included on purpose

Reverse, chroma key, masks, speed curves, beat sync, noise removal, auto captions, text to speech,
music library, stock media, any AI feature.

## Build

CI builds pushes to main, pull requests and manual runs, with a pinned Gradle (not the wrapper).
Download the `layercut-debug-apk` artifact from the latest green run on the Actions tab and install it.
Locally: open in Android Studio and run `./gradlew :core:test :app:installDebug`.

## Layout

| Path | Purpose |
|---|---|
| `core/` | Pure Kotlin: timeline model, edit rules, geometry, layer placement, filters, project JSON and storage. Unit tested. |
| `app/CompositionFactory.kt` | Builds one Media3 Composition per project. Used for preview and export. |
| `app/LayerCompositor.kt` | Places each layer on the canvas. Layer order comes from `core/Layers.kt`. |
| `app/ExportRunner.kt` | Renders with Transformer and saves to the gallery. |
| `app/EditorViewModel.kt` | Applies edits, undo, autosave, import, export state. |
| `app/ui/` | Compose screens: project list, editor, timeline, inspector, settings. |

## Known limits and risks to verify on a device

Export, preview and in and out animations work on a Galaxy S23 Ultra (December 2026). The items below are still unconfirmed.

1. **Layer order and placement.** Layer 3 should draw over layer 2 over layer 1. If the order is reversed
   or small overlays appear full screen, report it. The compositor is the place to fix.
2. **Fades after seeking.** Audio fades count from clip start. After a seek in preview they can be off.
   Export is linear and correct.
3. **Speed with fades.** Order of speed and fade processing is untested.
4. **Canvas background color** is always black.
5. **Long exports** need the app open and the screen on. There is no background service.
6. **Edits rebuild the preview** after a short pause. Long timelines may flicker.
7. **Deleting the app's data** removes imported media. Projects hold their own copies.
8. **Image rotation** from EXIF is probed for sizing. Whether the pipeline rotates the pixels the same way is untested.
9. **Android 8 and 9** ask for storage permission before export.
