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

## Effects implementation status

`docs/effects-checklist.md` inventories 169 named entries from the public Effects Guide, with inferred family groupings. The online and bundled catalogs contain 159 original shader packages: 13 blur/focus, 32 color/light entries plus the sample Monochrome package, 22 distortion/geometry, 14 movement/animation, 28 patterns, 7 keying/matte, 11 procedural, 14 other, 14 3D/shape shader overlays, and 3 transition prototypes. The Effects panel supports package download, offline use, deletion, slider controls and stacking. The package renderer passes presentation time to `uTime` shaders. Eight text modes are wired into the text layer for preview and export.

Six checklist entries remain pending integration: Time Quantization, Dissolve/Radial Wipe/Wipe as adjacent-clip transitions, Stroke Taper, and Tunnel. Effect-parameter keyframing is also not implemented. The latest local Android debug build and JVM unit tests pass; shader compilation on a device and rendered device checks remain pending.


## XML project import

Use **More → Import XML** to select an Alight Motion scene/project XML. Import reads the canvas size/background and text layer content/timing; the first text layer becomes the editable text overlay and additional text layers become timed captions. When the XML has media layers, select their referenced video, image, and audio files in the same order as the XML layers. Video and image layers are added with their XML timing, and the first audio layer is selected as music. Shapes and effects are reported but not converted. Embedded `.alight` bundles and full Alight Motion project compatibility are not supported. XML parsing disables external entities and rejects files larger than 10 MB.
