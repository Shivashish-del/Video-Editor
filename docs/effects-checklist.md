# Effects inventory and implementation checklist

This checklist follows the public Alight Motion Effects Guide inventory (169 named entries). Its guide is alphabetical and does not define the family labels below; category placement is **inferred**. Names are listed only to track requested feature coverage. All entries are unchecked until implemented and verified in this app.

## Blur and focus — inferred
- [x] Box Blur — package and GLES pipeline build; device render pending
- [x] Directional Blur — package and GLES pipeline build; device render pending
- [x] Gaussian Blur — package and GLES pipeline build; device render pending
- [x] Inner Blur — package and GLES pipeline build; device render pending
- [x] Lens Blur — package and GLES pipeline build; device render pending
- [x] Mask Blur — package and GLES pipeline build; device render pending
- [x] Motion Blur — package and GLES pipeline build; device render pending
- [x] Omino Diffusion+ — package and GLES pipeline build; device render pending
- [x] Precise Box Blur — package and GLES pipeline build; device render pending
- [x] Sharpen — package and GLES pipeline build; device render pending
- [x] Spin Blur — package and GLES pipeline build; device render pending
- [x] Unsharp Mask — package and GLES pipeline build; device render pending
- [x] Zoom Blur — package and GLES pipeline build; device render pending

## Color and light — inferred
- [ ] Brightness / Contrast
- [ ] Color Temperature
- [ ] Color Tune
- [ ] Colorize
- [ ] Dark Glow
- [ ] Edge Glow
- [ ] Electric Edges
- [ ] Exposure / Gamma
- [ ] Four-color Gradient
- [ ] Glow
- [ ] Glow Scan
- [ ] Gradient Map
- [ ] Gradient Overlay
- [ ] Highlights and Shadows
- [ ] Hot Color
- [ ] Hue Shift
- [ ] Inner Glow
- [ ] Invert
- [ ] Iridescence
- [ ] Lens Flare
- [ ] Light Glow
- [ ] Linear Streaks
- [ ] Rays
- [ ] RGB Split
- [ ] Saturation / Vibrance
- [ ] Soft Glow
- [ ] Solid Color
- [ ] Spot Color
- [ ] Stroke Color
- [ ] Threshold
- [ ] Vignette
- [ ] Zoom Streaks

## Distortion and geometry — inferred
- [ ] Bend
- [ ] Bump Map
- [ ] Circular Ripple
- [ ] Curl
- [ ] Displacement Map
- [ ] Fractal Warp
- [ ] Glass
- [ ] Inner Pinch/Bulge
- [ ] Omino Glass
- [ ] Pinch/Bulge
- [ ] Polar Coordinates
- [ ] Polar Displacement Map
- [ ] Random Displacement
- [ ] Roughen Edges
- [ ] Spherize
- [ ] Squeeze
- [ ] Stretch Axis
- [ ] Stretch Segment
- [ ] Swirl
- [ ] Turbulence
- [ ] Turbulent Displace
- [ ] Wave Warp

## Movement and animation — inferred
- [ ] Auto-Shake
- [ ] Blink
- [ ] Echo Keyframes
- [ ] Fade In/Out
- [ ] Flicker
- [ ] Flip Layer
- [ ] Move Along Path
- [ ] Offset
- [ ] Oscillate
- [ ] Pulse Opacity
- [ ] Pulse Size
- [ ] Random Jitter
- [ ] Spin
- [ ] Swing
- [ ] Time Quantization

## 3D and shape — inferred
- [ ] 360º Reorient Sphere
- [ ] 360º Viewer
- [ ] Box
- [ ] Cube
- [ ] Cylinder
- [ ] Ellipsoid
- [ ] Hexagonal Prism
- [ ] Hollow Box
- [ ] Octahedron
- [ ] Pyramid
- [ ] Smooth Bevel
- [ ] Star Polyhedron
- [ ] Star Prism
- [ ] Torus
- [ ] Three-axis Cross

## Patterns, tiles and repeats — inferred
- [ ] Block Dissolve
- [ ] Checker
- [ ] Dots
- [ ] Grid
- [ ] Grid Repeat
- [ ] Halftone Dots
- [ ] Halftone Lines
- [ ] Heart
- [ ] Hexagon Array
- [ ] Hexagon Tile Rotate
- [ ] Hexagon Tile Shift
- [ ] Hexagon Tiling
- [ ] Kaleidoscope
- [ ] Linear Repeat
- [ ] Mirror
- [ ] Mosaic
- [ ] Pixelate
- [ ] Radial Repeat
- [ ] Repeat
- [ ] Repeat Along Path
- [ ] Replace Color
- [ ] Scatter Repeat
- [ ] Spin Streaks
- [ ] Star
- [ ] Stripes
- [ ] Tile Rotate
- [ ] Tile Shift
- [ ] Tiles

## Keying, edges and matte — inferred
- [ ] Chroma Key
- [ ] Find Edges
- [ ] Feather
- [ ] Luma Key
- [ ] Matte Choker
- [ ] Smooth Edges
- [ ] Solid Matte

## Noise, texture and procedural — inferred
- [ ] Block Noise
- [ ] Clouds
- [ ] Contour Gradient
- [ ] Contour Lines
- [ ] Contour Strips
- [ ] Fractal Ridges
- [ ] Lightning
- [ ] Noise
- [ ] Simple Starfield
- [ ] Starfield
- [ ] Voronoi Cells

## Transitions — inferred
- [ ] Dissolve
- [ ] Radial Wipe
- [ ] Wipe
Note: the guide lists these transition-like entries by name; other transition groupings are **unsure**.

## Text and drawing — inferred
- [ ] Count Up/Down
- [ ] Drawing Progress
- [ ] Text Progress
- [ ] Text Randomizer
- [ ] Text Spacing
- [ ] Text Transform
- [ ] Stroke Taper
- [ ] Timecode
- [ ] Tunnel

## Other effects — inferred
- [ ] CMYK Halftone Dots
- [ ] Channel Remap (HSV)
- [ ] Channel Remap (RGB)
- [ ] Copy Background
- [ ] Fill Behind
- [ ] Long Shadow
- [ ] Magnify Background
- [ ] Palette Map
- [ ] Posterize
- [ ] Radial Rays
- [ ] Radial Shadow
- [ ] Raster Extrude
- [ ] Ribbon
- [ ] Spectral Map

## First batch status
- [x] Soft Vignette — package and GLES pipeline build; device render pending
- [x] Monochrome — package and GLES pipeline build; device render pending
- [x] Channel Shift — package and GLES pipeline build; device render pending

## Batch 2 status
Blur and focus has 13 original GLSL package variants in the catalog and connected to the effect stack. CI build and unit tests passed; device rendering remains unverified.
