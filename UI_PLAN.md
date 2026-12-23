# Kotlin UI implementation plan

The app uses Kotlin, Jetpack Compose, Compose state, and Media3. Riverpod
and video_player are Flutter packages. Their roles here are handled by
Kotlin state holders and Media3 ExoPlayer.

## Intended project structure

Files with a planned annotation have not been implemented.

```
app/src/main/java/com/framevideoeditor/
  MainActivity.kt                 activity, editor, preview and export wiring
  EditorTheme.kt                  dark Compose theme
  HomeScreen.kt                   home, tabs, settings, project menus
  ProjectStore.kt                 project entries, draft save and duplicate
  ProjectSnapshot.kt              draft JSON format
  MediaPickerScreen.kt             import sheet and ordered selection
  ExportScreen.kt                  settings, progress and share sheet
  ToolOptions.kt                   editor tool menus
  TimelineScrubber.kt              center playhead, ruler and trim gestures
  ProjectTimeline.kt               project-wide source-time navigation
  Motion.kt                        text presets and easing
  CaptionPanel.kt                  caption track editor
  CaptionOverlay.kt                timed Media3 export captions
  CanvasRatio.kt                   persisted canvas ratios
  domain/                        existing timeline models and commands
  ui/                            planned screen extraction
    media/MediaPickerScreen.kt
    editor/EditorScreen.kt
    editor/TimelineTracks.kt
    editor/ToolDock.kt
    editor/ToolPanel.kt
    export/ExportSettingsScreen.kt
    export/ExportProgressScreen.kt
    export/ExportShareScreen.kt
    motion/MotionPanel.kt
    motion/CurveEditor.kt
  state/EditorState.kt             planned shared project state
app/src/test/java/com/framevideoeditor/
  existing timeline unit tests
```

## Sequence

1. Home and app shell. Grid, project menu, rename, settings and tabs.
2. Media picker. Device media tabs, ordered selection and import.
3. Editor. Responsive preview, transport, dock and contextual panels.
4. Timeline. Track state, center playhead, zoom, drag, trim, snap and haptics.
5. Export. Settings, progress and sharing with capability validation.
6. Tool panels. Edit, audio, text, stickers, overlays, captions, filters,
   adjustments, canvas, ratios, background, transitions and voiceover.
7. Motion. Keyframes, easing graph, presets, blending, visual adjustments,
   speed ramps and effect pack downloads.

Build after each screen. Use original styling and assets.
Show a preview or clear visual description for each changed screen.
All processing features must explicitly distinguish real execution from
placeholder state. Download packs require a real content source.

## Home v1 visual description

Before: basic vertical recent-project list, New project button, inline
duplicate and delete icons. The activity launched directly into the editor.

After: near-black home with Frame studio heading and settings gear.
A large cyan New project button sits above an adaptive grid of project
cards. Cards contain a movie placeholder, project title, date and an
overflow menu. Home, Templates and Profile appear in bottom navigation.
Rename opens a dialog and settings opens a rounded bottom sheet.

The adaptive grid changes its column count with available width.
Home opens the existing editor and Android Back returns to Home.

## Current limitations

Drafts persist edits and media references. Source media must remain
available through Android's document permissions. Undo history is session
state. Older metadata-only projects open as empty drafts.
Templates is a placeholder. Profile reports local project count.

## Changed screens and visual previews

- **Media Picker v1.** Android's document picker was the entire import flow.
  Now a dark Frame sheet has five tabs, a thumbnail grid with numbered
  badges, and a cyan Add button. Browse device opens Android's chooser.
- **Export v1.** The editor previously started export immediately.
  The new sheet has resolution chips, a bitrate slider, a progress bar,
  and a Share button after saving to Movies.
- **Editor v2.** The short tool dock becomes a scrollable row of labeled
  tools with a cyan selection. Menus show connected controls and dim
  options that need additional processing code.
- **Timeline v1.** A fixed white line now crosses a moving time ruler and
  cyan trim handles. The lower strip scrubs the selected clip. The
  existing clip and layer rows remain above it.
- **Motion v1.** The Motion panel adds duration and strength sliders
  above Slide, Zoom and Spin presets for text. A diamond next to the
  timeline header adds a text keyframe at the current time.
- **Home v2.** Placeholder cards become video thumbnails and duration
  labels for drafts with accessible source media. Tapping a card restores
  its clips and layers, and Duplicate copies that editing state.
- **Project Timeline v2.** The old ruler labels become a segmented
  source-time overview and slider that seeks across the clip sequence.
- **Export v2.** The settings sheet adds a 24–60 fps limit, codec chips,
  and an approximate video size at source speed.
- **Motion v2.** The three text presets expand to nine. Six easing
  choices appear above the preset row and apply to text keyframes.
- **Media Picker v2.** The empty Stock tab becomes a grid with Tidal
  Light and Afterglow, two original offline samples. In the video
  picker they are three-second clips. In the image picker they are stills.
- **Captions v1.** The toolbar shortcut becomes a CC row and editor with
  text, start and end fields. Captions appear near the bottom of the video.
- **Editor v3.** The duplicate headers become one editor bar. Portrait
  stacks the preview above the timeline, and landscape keeps the preview
  beside the timeline and tools.
- **Canvas v1.** The ratio label becomes a control. Source, 9:16, 16:9,
  1:1, 4:5, 4:3 and 21:9 update the preview shape and MP4 canvas.
- **Timeline v3.** The plus button opens a menu for video, image, text,
  captions, and audio.
- **Effects v2.** Effects gets its own dock category with Blur and Vignette
  sliders. Adjust now includes brightness, contrast and saturation with
  preview and export matrices.

## Remaining implementation

The import grid stages files selected through Android's chooser and
ships a small offline stock library. An online catalog and device-wide
media browsing inside Frame remain open.
Export offers MP4 with H.264 or HEVC when the device supports it. The
frame-rate limit drops frames from faster sources. Additional containers,
frame duplication, and older Android gallery export remain open.
Project navigation uses trimmed source time. Manual captions have their
own row and clip-relative timing. Automatic transcription, synchronized
layer editing and adding arbitrary tracks remain open.
Dimmed processing tools are UI placeholders. Layer blending, visual
effects beyond Blur and Vignette, voice recording, and downloads still
require their processing paths or content source.
