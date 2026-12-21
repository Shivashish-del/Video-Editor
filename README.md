# Frame Video Editor

A dark-themed, offline-first Android video editor built with Kotlin, Jetpack Compose, and AndroidX Media3.

## Current implementation

- Import a video through Android's system document picker.
- Preview with ExoPlayer (play/pause and seek).
- Choose trim start and end points.
- Export the selected range as MP4 with Media3 Transformer.
- Save the exported MP4 to Movies/FrameEditor.

## Build

The GitHub Actions workflow at `.github/workflows/android.yml` builds a debug APK on pushes to `main` and uploads it as the `Frame-Video-Editor-debug` artifact.

To build locally, use JDK 17, Gradle 8.9, and Android SDK platform 35:

```bash
gradle :app:assembleDebug
```

## Planned work

Split/delete sections, multi-clip merge and reordering, text overlays, background music and volume controls, export resolution selection, and export progress reporting are not implemented yet.

This is an early development build, not a release-ready editor. Device testing is still required.


Build validation: Media3 export and timeline implementation update.

CI validation branch for current editor feature set.
