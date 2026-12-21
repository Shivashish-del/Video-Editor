# Frame Video Editor

Kotlin + Jetpack Compose + AndroidX Media3 offline video editor.

## Current status

Stage 1 foundation is in place. The editor includes the CapCut-style workspace, multi-clip timeline, trim and split operations, text and image layers, audio controls, speed, adjustment tools, undo/redo and Media3 export.

The domain model represents projects, canvas settings, multi-track timelines, clips, keyframes and an empty effects registry. Effects are intentionally excluded from this phase.

## Build

Run:
```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The GitHub Actions workflow produces Frame-Video-Editor-debug under the Actions run artifacts.

## Stage 2 foundation complete

The timeline now has trim validation, snapping, zoom, playhead scrubbing, interactive trim boundaries, ripple/reorder primitives and full-screen preview. Gesture instrumentation and final multi-track polish remain part of the next UI pass.

## Stage 3 started

Stage 3 models now cover transforms, speed curves, masks and audio settings. Effects remain excluded and are available only through the empty registry extension point.

Timeline math now includes validated trim ranges, nearest-edge snapping and a zoomable time-to-pixel viewport. The editor timeline will use these primitives for draggable handles and magnetic playhead behavior.

## Stage 2 in progress

Stage 2 now has validated trim ranges, timeline snapping and zoom math, plus undoable trim, split, delete and reorder commands.

## Next stages

1. Project home screen with persistent Room metadata and crash recovery
2. Multi-track timeline gestures, edge handles and snapping
3. Audio, transform, masks and keyframe editing
4. Captions, stickers, adjustments and canvas tools
5. Export settings, proxies, performance and polish
