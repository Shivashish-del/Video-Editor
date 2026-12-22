# Frame Video Editor

Kotlin + Jetpack Compose + AndroidX Media3 offline video editor.

## Current status

Stage 1 foundation is in place. The editor includes the CapCut-style workspace, multi-clip timeline, trim and split operations, text and image layers, audio controls, speed, adjustment tools, undo/redo and Media3 export.

The domain model represents projects, canvas settings, multi-track timelines, clips, keyframes and an empty effects registry. Effects are intentionally excluded from this phase.

## Build

Use Gradle 8.9 and Android SDK 35 as in CI. Run the last command with a connected Android device or emulator.

```sh
gradle :app:testDebugUnitTest :app:assembleDebug
gradle :app:connectedDebugAndroidTest
```

The GitHub Actions workflow produces Frame-Video-Editor-debug under the Actions run artifacts.

## Stage 2 interaction checks

Import a video in the editor and scroll to the scrubber. Drag a gold edge to change the selected clip’s in or out point. Release to save a single edit. Check that the white playhead stays centered and the source time stays unchanged. Undo and redo should restore both endpoints and the paused time.

Drag away from the edges to scrub under the playhead. Scrubbing snaps within 10 pixels of either boundary. Pinch to zoom around the playhead. Previous and next frame use the reported frame rate, so variable-rate footage needs separate timestamp verification.

Use the full-screen button beside playback, then Close or Android Back to return. Check that video still renders in the editor. Long-press a video card and drag to reorder. Delete a middle card and check the remaining sequence closes the gap. Repeat both edits with undo and redo.

The text, overlay and audio rows select tools or layers. Independent timed overlay tracks and cross-track ripple editing remain incomplete. The Android tests use a generated 10-second clip and simulate the picker result. Device checks are still needed for the system picker and rendered frames.

## Stage 3 in progress

Stage 3 has working audio controls, speed ramps, text and image transform keyframes, null grouping/depth, video composition scale/rotation, and circle/rounded-rectangle masks for video and each image layer. These features are wired into preview and export, and mask/null edits are included in undo snapshots. Android device interaction and rendered export behavior still need verification. Effects remain excluded and available only through the empty registry extension point.

## Next stages

1. Project home screen with persistent Room metadata and crash recovery
2. Multi-track timeline gestures, edge handles and snapping
3. Audio, transform, masks and keyframe editing
4. Captions, stickers, adjustments and canvas tools
5. Export settings, proxies, performance and polish

## Stage 4 in progress

Timed caption cues can be added at the playhead, edited directly, trimmed on the timeline, and rendered in preview and export. Sticker layers support positioning, scale, rotation, opacity, masks, animation and export. Adjustment presets include grayscale, sepia and negative. Canvas controls provide 9:16, 16:9, 1:1, 4:5 and 4:3 formats with solid backgrounds, applied in preview and export. Android interaction and rendered export still need device verification.

## Stage 5 in progress

Export offers 720p or 1080p output and Compact (4 Mbps), Standard (8 Mbps), or High (12 Mbps) video bitrate presets through the Media3 encoder settings. The Adjust panel can generate a local 540p, 2 Mbps proxy and switch preview playback between the proxy and original; final export keeps using original media. Proxy generation and switching need Android runtime verification. Device-based performance checks remain pending.

## Effects work started

`docs/effects-checklist.md` tracks the 169 named Effects Guide entries with inferred family groupings. The Effects panel reads an HTTPS catalog, falls back to a bundled catalog, filters by category, downloads the shader/settings/thumbnail package to app-private storage with progress, and can delete installed packages. Installed packages are available offline. The first three sample packages and all 13 Blur and Focus packages use an original GLES fragment shader; installed effects can be applied, adjusted with sliders, stacked, reordered, removed, and sent to Media3 preview and export. Keyframe animation for effect parameters and device rendering verification remain pending. Catalog cards show package preview art, while the processed video preview displays active effects.
