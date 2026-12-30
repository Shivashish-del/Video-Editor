package com.framevideoeditor

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect

internal enum class EffectCategory { Blur, Color, Light, Texture, Distort, DrawingEdge, Procedural, Motion, Repeat, Matte, Model, Text, Visibility, Other }

internal enum class FinishEffect(val label: String, val description: String, val category: EffectCategory) {
    Blur("Blur", "Soften the video.", EffectCategory.Blur),
    Vignette("Vignette", "Darken the edges.", EffectCategory.Light),
    Glow("Glow", "Spread light from bright areas.", EffectCategory.Light),
    Shadows("Deep Shadows", "Darken lowlights while keeping highlights bright.", EffectCategory.Color),
    RgbSplit("RGB Split", "Separate red and blue along edges.", EffectCategory.Distort),
    Mosaic("Mosaic", "Group pixels into square blocks.", EffectCategory.Texture),
    Grain("Film grain", "Add film texture.", EffectCategory.Texture),
    Posterize("Posterize", "Reduce colors to flat bands.", EffectCategory.Color),
    Glitch("Glitch", "Shift horizontal bands.", EffectCategory.Distort),
    Neon("Neon edges", "Light up high-contrast edges.", EffectCategory.Light),
    Scanlines("Scanlines", "Add a retro screen texture.", EffectCategory.Texture),
    Matte("Matte fade", "Lift shadows with a faded finish.", EffectCategory.Color),
    Sharpen("Sharpen", "Bring out fine edges.", EffectCategory.Texture),
    Halftone("Halftone Dots", "Turn tones into printed dots.", EffectCategory.Texture),
    Thermal("Thermal", "Map brightness to heat colors.", EffectCategory.Color),
    LightLeak("Light Leak", "Add a warm flare along the edge.", EffectCategory.Light),
    Duotone("Duotone", "Blend cool shadows with peach highlights.", EffectCategory.Color),
    Fisheye("Fisheye", "Bow the image around the center.", EffectCategory.Distort),
    InkOutline("Ink Outline", "Trace high-contrast edges in dark ink.", EffectCategory.Texture),
    WaveDistortion("Wave Distortion", "Ripple the frame in moving bands.", EffectCategory.Distort),
    PrismMirror("Prism Mirror", "Fold the image across two mirror axes.", EffectCategory.Distort),
    PixelStretch("Pixel Stretch", "Pull bands of color sideways.", EffectCategory.Distort),
    GaussianBlur("Gaussian Blur", "Soften detail evenly with Gaussian-weighted blur.", EffectCategory.Blur),
    DirectionalBlur("Directional Blur", "Smear detail along a diagonal.", EffectCategory.Blur),
    ZoomBlur("Zoom Blur", "Stretch detail outward from the center.", EffectCategory.Blur),
    SpinBlur("Spin Blur", "Smear detail in an arc around the center.", EffectCategory.Blur),
    TurbulentDisplace("Turbulent Displace", "Bend the frame with moving waves.", EffectCategory.Distort),
    TiltShift("Tilt Shift", "Keep a horizontal band in focus and soften the rest.", EffectCategory.Blur),
    Kaleidoscope("Kaleidoscope", "Reflect the frame into six repeating wedges.", EffectCategory.Distort),
    Dither("Dither", "Create patterned color steps.", EffectCategory.Texture),
    Solarize("Solarize", "Invert bright tones for a film-negative edge.", EffectCategory.Color),
    Threshold("Threshold", "Separate light and dark areas into two tones.", EffectCategory.Color),
    HueShift("Hue Shift", "Rotate colors around the color wheel.", EffectCategory.Color),
    CrossProcess("Cross Process", "Give shadows a cool cast and warm the highlights.", EffectCategory.Color),
    ChannelSwap("Channel Swap", "Exchange the red and blue channels.", EffectCategory.Color),
    LightRays("Light Rays", "Pull streaks from bright areas toward a light source.", EffectCategory.Light),
    Spotlight("Spotlight", "Light the center and darken the surrounding frame.", EffectCategory.Light),
    PrismaticHalo("Prismatic Halo", "Add a colored ring of light around the frame.", EffectCategory.Light),
    Emboss("Emboss", "Raise fine edges into a relief pattern.", EffectCategory.Texture),
    CrtScreen("CRT Screen", "Add colored phosphor and scan rows.", EffectCategory.Texture),
    PaperTexture("Paper Texture", "Overlay subtle paper fibers.", EffectCategory.Texture),
    Crosshatch("Crosshatch", "Shade dark areas with crossed ink lines.", EffectCategory.Texture),
    RippleRings("Circular Ripple", "Send circular ripples across the frame.", EffectCategory.Distort),
    Twirl("Twirl", "Twist the center while easing toward the edges.", EffectCategory.Distort),
    TileRepeat("Tile Repeat", "Repeat mirrored copies in a grid.", EffectCategory.Distort),
    BrightnessContrast("Brightness / Contrast", "Brighten and strengthen midtone contrast.", EffectCategory.Color),
    BumpMap("Bump Map", "Light an embossed surface from the clip’s tonal detail.", EffectCategory.Color),
    ColorBalance("Color Balance", "Tint shadows cool and shift highlights warmer.", EffectCategory.Color),
    ColorTemperature("Color Temperature", "Warm the white balance.", EffectCategory.Color),
    ColorTune("Color Tune", "Tighten the tone curve and enrich muted colors.", EffectCategory.Color),
    Colorize("Colorize", "Render the frame in a single hue.", EffectCategory.Color),
    ExposureGamma("Exposure / Gamma", "Raise exposure and shift midtone gamma.", EffectCategory.Color),
    FourColorGradient("Four-color Gradient", "Blend four corner colors across the frame.", EffectCategory.Color),
    GradientMap("Gradient Map", "Remap luma to a continuous color gradient.", EffectCategory.Color),
    GradientOverlay("Gradient Overlay", "Tint one side of the image with a soft gradient.", EffectCategory.Color),
    HighlightsShadows("Highlights and Shadows", "Lift shadows and soften highlights.", EffectCategory.Color),
    HotColor("Hot Color", "Heat up saturated areas and highlights.", EffectCategory.Color),
    Invert("Invert", "Invert all RGB channels.", EffectCategory.Color),
    PaletteMap("Palette Map", "Map brightness to distinct palette colors.", EffectCategory.Color),
    ReplaceColor("Replace Color", "Map greens to violet while keeping their brightness.", EffectCategory.Color),
    SaturationVibrance("Saturation / Vibrance", "Strengthen muted colors more than vivid ones.", EffectCategory.Color),
    SolidColor("Solid Color", "Cover the clip with a solid cyan tint.", EffectCategory.Color),
    SpectralMap("Spectral Map", "Map brightness across a rainbow.", EffectCategory.Color),
    DarkGlow("Dark Glow", "Spread a dark halo from low tones.", EffectCategory.Light),
    LightGlow("Light Glow", "Spread warm light from the brightest parts.", EffectCategory.Light),
    LongShadow("Long Shadow", "Cast a long diagonal shadow along bright edges.", EffectCategory.Light),
    RadialShadow("Radial Shadow", "Cast shadow outward from the center.", EffectCategory.Light),
    Rays("Rays", "Spread bright rays out from a central source.", EffectCategory.Light),
    SoftGlow("Soft Glow", "Blend in a soft, diffuse highlight bloom.", EffectCategory.Light),
    CmykHalftoneDots("CMYK Halftone Dots", "Screen colors in rotated printing dots.", EffectCategory.DrawingEdge),
    ContourGradient("Contour Gradient", "Trace detail with colored contour bands.", EffectCategory.DrawingEdge),
    ContourLines("Contour Lines", "Draw thin lines between brightness levels.", EffectCategory.DrawingEdge),
    DrawingProgress("Drawing Progress", "Reveal saved drawing paths along their length.", EffectCategory.DrawingEdge),
    EdgeGlow("Edge Glow", "Brighten the outline of high-contrast details.", EffectCategory.DrawingEdge),
    ElectricEdges("Electric Edges", "Run flickering highlights along edges.", EffectCategory.DrawingEdge),
    FindEdges("Find Edges", "Isolate outlines against a light background.", EffectCategory.DrawingEdge),
    GlowScan("Glow Scan", "Move a glowing band across edges.", EffectCategory.DrawingEdge),
    HalftoneLines("Halftone Lines", "Screen brightness in diagonal ink lines.", EffectCategory.DrawingEdge),
    InnerGlow("Inner Glow", "Light the inner side of brighter edges.", EffectCategory.DrawingEdge),
    RoughenEdges("Roughen Edges", "Disturb high-contrast edge detail.", EffectCategory.DrawingEdge),
    SmoothBevel("Smooth Bevel", "Give edges a smooth raised relief.", EffectCategory.DrawingEdge),
    SmoothEdges("Smooth Edges", "Soften detail near strong edges.", EffectCategory.DrawingEdge),
    StrokeColor("Stroke Color", "Tint saved drawing strokes cyan.", EffectCategory.DrawingEdge),
    StrokeTaper("Stroke Taper", "Narrow the end of saved drawing strokes.", EffectCategory.DrawingEdge),
    BoxBlur("Box Blur", "Average a uniform square neighborhood.", EffectCategory.Blur),
    ChromaticZoomBlur("Chromatic Zoom Blur", "Spread RGB channels at different zoom distances.", EffectCategory.Blur),
    InnerBlur("Inner Blur", "Soften the center and keep the edges sharper.", EffectCategory.Blur),
    LensBlur("Lens Blur", "Soften with a circular aperture.", EffectCategory.Blur),
    LinearStreaks("Linear Streaks", "Draw highlight streaks across a diagonal.", EffectCategory.Blur),
    MaskBlur("Mask Blur", "Blur the inside of a soft circular mask.", EffectCategory.Blur),
    MotionBlur("Motion Blur", "Simulate a trailing shutter with weighted directional samples.", EffectCategory.Blur),
    SpinStreaks("Spin Streaks", "Draw highlight arcs around the center.", EffectCategory.Blur),
    StreakStrips("Streak Strips", "Drag alternating horizontal bands.", EffectCategory.Blur),
    UnsharpMask("Unsharp Mask", "Bring out details by subtracting a softened copy.", EffectCategory.Blur),
    WarpBlur("Warp Blur", "Soften the clip along a curved flow.", EffectCategory.Blur),
    ZoomStreaks("Zoom Streaks", "Draw radial streaks from bright details.", EffectCategory.Blur),
    SphereReorient("360° Reorient Sphere", "Turn an equirectangular panorama on its sphere.", EffectCategory.Distort),
    SphereViewer("360° Viewer", "Project an equirectangular frame into a rectilinear view.", EffectCategory.Distort),
    Bend("Bend", "Curve the frame along the horizontal axis.", EffectCategory.Distort),
    Curl("Curl", "Roll one side into a curl.", EffectCategory.Distort),
    DisplacementMap("Displacement Map", "Displace the image using its own luma differences.", EffectCategory.Distort),
    FractalWarp("Fractal Warp", "Distort the frame with several scales of moving noise.", EffectCategory.Distort),
    Glass("Glass", "Refract detail through a small-scale glass pattern.", EffectCategory.Distort),
    HexagonTileRotate("Hexagon Tile Rotate", "Rotate the image within hexagonal cells.", EffectCategory.Distort),
    HexagonTileShift("Hexagon Tile Shift", "Shift alternating hexagonal cells.", EffectCategory.Distort),
    HexagonTiling("Hexagon Tiling", "Repeat the clip inside a hexagonal pattern.", EffectCategory.Distort),
    InnerPinchBulge("Inner Pinch/Bulge", "Distort detail in a small central region.", EffectCategory.Distort),
    MirrorDistortion("Mirror", "Reflect one half of the frame across the center.", EffectCategory.Distort),
    OminoGlass("Omino Glass", "Refract the center through a round glass lens.", EffectCategory.Distort),
    PinchBulge("Pinch/Bulge", "Bulge or pinch detail around the frame center.", EffectCategory.Distort),
    Pixelate("Pixelate", "Pixelate the inside of a circular region.", EffectCategory.Distort),
    PolarCoordinates("Polar Coordinates", "Wrap the rectangular frame around a polar center.", EffectCategory.Distort),
    ContourStrips("Contour Strips", "Trace animated ridges in a stepped ribbon.", EffectCategory.Procedural),
    Dots("Dots", "Scatter soft colored dots in a field.", EffectCategory.Procedural),
    EnergyBeam("Energy Beam", "Cross two glowing beams over the clip.", EffectCategory.Procedural),
    FractalRidges("Fractal Ridges", "Build raised ridges from layers of noise.", EffectCategory.Procedural),
    Grid("Grid", "Draw an evenly spaced line grid.", EffectCategory.Procedural),
    Grunge("Grunge", "Overlay uneven distressed texture.", EffectCategory.Procedural),
    HexagonArray("Hexagon Array", "Lay out a field of colored hexagons.", EffectCategory.Procedural),
    Iridescence("Iridescence", "Wash the frame in shifting pearl colors.", EffectCategory.Procedural),
    LensFlare("Lens Flare", "Add a bright source and a trail of optical ghosts.", EffectCategory.Procedural),
    Lightning("Lightning", "Draw a branching animated bolt.", EffectCategory.Procedural),
    Noise("Noise", "Add fine moving monochrome noise.", EffectCategory.Procedural),
    OminoDiffusion("Omino Diffusion+", "Diffuse pixels through shifting patches of noise.", EffectCategory.Procedural),
    RadialRays("Radial Rays", "Draw alternating rays from the center.", EffectCategory.Procedural),
    Ribbon("Ribbon", "Sweep overlapping colored ribbons across the frame.", EffectCategory.Procedural),
    SimpleStarfield("Simple Starfield", "Add a field of drifting stars.", EffectCategory.Procedural),
    Star("Star", "Add a single bright starburst.", EffectCategory.Procedural),
    Starfield("Starfield", "Layer drifting star fields at different depths.", EffectCategory.Procedural),
    Stripes("Stripes", "Overlay clean diagonal stripes.", EffectCategory.Procedural),
    Turbulence("Turbulence", "Overlay animated cloudy noise.", EffectCategory.Procedural),
    VoronoiCells("Voronoi Cells", "Color the cells around random points.", EffectCategory.Procedural),
    AutoShake("Auto-Shake", "Shake and rotate the frame with a repeating tremor.", EffectCategory.Motion),
    MoveAlongPath("Move Along Path", "Move the clip along a preset figure-eight path.", EffectCategory.Motion),
    Offset("Offset", "Shift and wrap the frame.", EffectCategory.Motion),
    Oscillate("Oscillate", "Rock the frame from side to side.", EffectCategory.Motion),
    PulseSize("Pulse Size", "Expand and contract the clip rhythmically.", EffectCategory.Motion),
    RandomDisplacement("Random Displacement", "Jump between seeded positions.", EffectCategory.Motion),
    RandomJitter("Random Jitter", "Apply fast, small random movements.", EffectCategory.Motion),
    RasterTransform("Raster Transform", "Rotate and scale a pixel-aligned copy.", EffectCategory.Motion),
    ScaleAssist("Scale Assist", "Keep the frame covered during a gentle scale move.", EffectCategory.Motion),
    Spin("Spin", "Rotate continuously around the center.", EffectCategory.Motion),
    StretchAxis("Stretch Axis", "Stretch along a diagonal axis.", EffectCategory.Motion),
    Swing("Swing", "Swing around a pivot above the clip.", EffectCategory.Motion),
    GridRepeat("Grid Repeat", "Tile copies in a regular grid.", EffectCategory.Repeat),
    LinearRepeat("Linear Repeat", "Place copies along a diagonal.", EffectCategory.Repeat),
    RadialRepeat("Radial Repeat", "Arrange copies in a circle.", EffectCategory.Repeat),
    Repeat("Repeat", "Repeat the clip in offset bands.", EffectCategory.Repeat),
    RepeatAlongPath("Repeat Along Path", "Repeat small copies along a preset heart path.", EffectCategory.Repeat),
    ScatterField("Scatter Field", "Place a copy inside each randomly offset cell.", EffectCategory.Repeat),
    ScatterRepeat("Scatter Repeat", "Scatter loose copies at seeded positions.", EffectCategory.Repeat),
    AdvancedChromaKey("Advanced Chroma Key", "Key the chosen color with a soft edge and spill suppression.", EffectCategory.Matte),
    ChromaKeyFx("Chroma Key", "Key out the chosen color.", EffectCategory.Matte),
    KeySpillCleaner("Key Spill Cleaner", "Reduce the selected key color’s spill.", EffectCategory.Matte),
    LumaKey("Luma Key", "Remove dark pixels using luminance.", EffectCategory.Matte),
    LumaStamper("Luma Stamper", "Turn luminance into a graded alpha matte.", EffectCategory.Matte),
    MatteChoker("Matte Choker", "Shrink an existing matte.", EffectCategory.Matte),
    MatteFringe("Matte Fringe", "Tint the edge of an existing matte.", EffectCategory.Matte),
    RadialWipe("Radial Wipe", "Wipe around the center.", EffectCategory.Matte),
    SolidMatte("Solid Matte", "Fill transparent areas with a solid color.", EffectCategory.Matte),
    Wipe("Wipe", "Wipe across the frame.", EffectCategory.Matte),
    ModelBox("Box", "Map footage onto a rotating rectangular box.", EffectCategory.Model),
    ModelCube("Cube", "Map footage onto a rotating cube.", EffectCategory.Model),
    ModelCylinder("Cylinder", "Wrap footage around a cylinder.", EffectCategory.Model),
    ModelEllipsoid("Ellipsoid", "Wrap footage around a stretched sphere.", EffectCategory.Model),
    FlipLayer("Flip Layer", "Flip the clip like a flat card.", EffectCategory.Model),
    ModelHeart("Heart", "Map footage onto a rounded heart.", EffectCategory.Model),
    ModelHexagonalPrism("Hexagonal Prism", "Map footage onto a six-sided prism.", EffectCategory.Model),
    ModelHollowBox("Hollow Box", "Map footage onto a hollow box.", EffectCategory.Model),
    ModelOctahedron("Octahedron", "Map footage onto a faceted octahedron.", EffectCategory.Model),
    PageCurl("Page Curl", "Curl a corner of the clip like a sheet of paper.", EffectCategory.Model),
    ModelPyramid("Pyramid", "Map footage onto a square-based pyramid.", EffectCategory.Model),
    RasterExtrude("Raster Extrude", "Use clip luminance to shape a shallow 3D relief.", EffectCategory.Model),
    ModelRing("Ring", "Wrap footage around a flat ring.", EffectCategory.Model),
    Spherize("Spherize", "Map the clip onto a sphere.", EffectCategory.Model),
    StarPolyhedron("Star Polyhedron", "Map footage onto a tapered 3D star.", EffectCategory.Model),
    StarPrism("Star Prism", "Extrude a star-shaped face.", EffectCategory.Model),
    ThreeAxisCross("Three-axis Cross", "Map footage onto three intersecting bars.", EffectCategory.Model),
    ModelTorus("Torus", "Wrap footage around a rounded torus.", EffectCategory.Model),
    Tunnel("Tunnel", "Map footage along the inside of a receding tunnel.", EffectCategory.Model),
    CountUpDown("Count Up/Down", "Animate a counter. Enter a range such as 100 → 0 in the text layer.", EffectCategory.Text),
    TextProgress("Text Progress", "Reveal the text one character at a time.", EffectCategory.Text),
    TextRandomizer("Text Randomizer", "Shuffle letters and digits before settling on the text.", EffectCategory.Text),
    TextSpacing("Text Spacing", "Spread letters and digits across the line.", EffectCategory.Text),
    TextTransform("Text Transform", "Animate the text position, size, and angle.", EffectCategory.Text),
    Timecode("Timecode", "Display elapsed time from the start of the text layer.", EffectCategory.Text),
    Blink("Blink", "Switch the clip visibility on and off slowly.", EffectCategory.Visibility),
    BlockDissolve("Block Dissolve", "Dissolve the image in square blocks.", EffectCategory.Visibility),
    Dissolve("Dissolve", "Dissolve the image in small grains.", EffectCategory.Visibility),
    FadeInOut("Fade In/Out", "Fade the image at both ends of its clip.", EffectCategory.Visibility),
    Feather("Feather", "Soften the image’s outer edges.", EffectCategory.Visibility),
    Flicker("Flicker", "Vary the clip visibility at uneven intervals.", EffectCategory.Visibility),
    PulseOpacity("Pulse Opacity", "Pulse smoothly between opacity levels.", EffectCategory.Visibility),
    ChannelRemapHsv("Channel Remap (HSV)", "Apply a preset mapping of hue, saturation, and value.", EffectCategory.Other),
    ChannelRemapRgb("Channel Remap (RGB)", "Cycle the red, green, and blue channels.", EffectCategory.Other),
    CopyBackground("Copy Background", "Fill transparent areas from the source clip.", EffectCategory.Other),
    EchoKeyframes("Echo Keyframes", "Blend recent frames into a motion trail.", EffectCategory.Other),
    FillBehind("Fill Behind", "Place the clip over a blurred copy of the source.", EffectCategory.Other),
    MagnifyBackground("Magnify Background", "Magnify the source through a round lens.", EffectCategory.Other),
    ParentingHelper("Parenting Helper", "Open the Null grouping controls.", EffectCategory.Other),
    TimeQuantization("Time Quantization", "Hold each frame for a set interval.", EffectCategory.Other)
}

internal enum class VideoFilter(
    val label: String, val red: FloatArray, val green: FloatArray, val blue: FloatArray
) {
    None("Original", floatArrayOf(1f, 0f, 0f, 0f), floatArrayOf(0f, 1f, 0f, 0f), floatArrayOf(0f, 0f, 1f, 0f)),
    Amber("Amber", floatArrayOf(1.12f, 0f, 0f, .035f), floatArrayOf(0f, 1.02f, 0f, .015f), floatArrayOf(0f, 0f, .82f, 0f)),
    Frost("Frost", floatArrayOf(.89f, 0f, 0f, .01f), floatArrayOf(0f, 1.02f, 0f, .015f), floatArrayOf(0f, 0f, 1.14f, .025f)),
    Punch("Punch", floatArrayOf(1.25f, -.12f, -.03f, -.04f), floatArrayOf(-.04f, 1.18f, -.04f, -.04f), floatArrayOf(-.04f, -.13f, 1.27f, -.04f)),
    SoftFilm("Soft Film", floatArrayOf(.85f, .08f, .02f, .055f), floatArrayOf(.06f, .82f, .02f, .045f), floatArrayOf(.06f, .09f, .77f, .04f)),
    BlackAndWhite("B&W", floatArrayOf(.213f, .715f, .072f, 0f), floatArrayOf(.213f, .715f, .072f, 0f), floatArrayOf(.213f, .715f, .072f, 0f)),
    Sepia("Sepia", floatArrayOf(.393f, .769f, .189f, 0f), floatArrayOf(.349f, .686f, .168f, 0f), floatArrayOf(.272f, .534f, .131f, 0f)),
    Negative("Negative", floatArrayOf(-1f, 0f, 0f, 1f), floatArrayOf(0f, -1f, 0f, 1f), floatArrayOf(0f, 0f, -1f, 1f));

    companion object {
        fun fromLabel(label: String) = entries.firstOrNull { it.label == label } ?: None
    }
}

internal data class VideoLook(
    val strengths: Map<FinishEffect, Float> = emptyMap(),
    val blur: Float = 0f,
    val vignette: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val filter: VideoFilter = VideoFilter.None,
    val adjustments: Map<EditChannel, Float> = emptyMap(),
    val opacity: Float = 1f,
    val tones: ToneCurves = emptyMap()
) {
    fun withoutEffects() = copy(strengths = emptyMap(), blur = 0f, vignette = 0f)
}

internal const val FRAME_VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexCoord;
void main() {
    gl_Position = aFramePosition;
    vTexCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

private const val FINISH_FRAGMENT_SHADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uFrame;
uniform vec2 uSize;
uniform float uGlow;
uniform float uShadows;
uniform float uRgbSplit;
uniform float uMosaic;
uniform float uBlur;
uniform float uVignette;
uniform vec3 uExtraEffects;
uniform vec3 uStyle;
uniform vec3 uDetail;
uniform vec4 uCreative;
uniform vec4 uWarp;
uniform vec4 uBlurs;
uniform vec3 uStylized;
uniform float uClipOpacity;
uniform vec4 uColorStyles;
uniform vec4 uLightStyles;
uniform vec4 uTextureStyles;
uniform vec3 uDistortStyles;
uniform float uTime;
uniform vec3 uKeyColor;
uniform vec3 uKeySettings;
uniform sampler2D uBackdrop;
uniform float uBackdropAspect;
uniform sampler2D uPersonMask;
uniform vec2 uRemoval;
uniform vec3 uMaskStyle;
uniform vec4 uMaskPose;
uniform vec3 uAdjust;
uniform sampler2D uToneTable;
uniform float uToneEnabled;
uniform vec4 uGrade;
uniform vec4 uTonal;
uniform float uVibrance;
uniform vec4 uFilterR;
uniform vec4 uFilterG;
uniform vec4 uFilterB;
uniform vec3 uLuma;
// CATALOG_UNIFORMS
// MOTION_UNIFORMS
// OUTPUT_UNIFORMS
varying vec2 vTexCoord;

vec3 highlights(vec2 uv) {
    vec3 color = texture2D(uFrame, uv).rgb;
    return color * smoothstep(0.35, 0.85, dot(color, uLuma));
}

// The product of two normalized one-dimensional Gaussian kernels.
float gaussianWeight(float tap) {
    if (tap == 0.0) return 0.402620;
    if (tap == 1.0) return 0.244201;
    return 0.054489;
}

vec4 gaussianBlur(vec2 uv, vec2 spacing) {
    vec4 result = vec4(0.0);
    for (int y = -2; y <= 2; y++) {
        for (int x = -2; x <= 2; x++) {
            vec2 tap = vec2(float(x), float(y));
            float weight = gaussianWeight(abs(tap.x)) * gaussianWeight(abs(tap.y));
            result += texture2D(uFrame, uv + tap * spacing) * weight;
        }
    }
    return result;
}

vec4 directionalBlur(vec2 uv, vec2 stride) {
    vec4 result = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        float tap = float(i);
        result += texture2D(uFrame, uv + stride * tap) * (5.0 - abs(tap));
    }
    return result / 25.0;
}

vec4 zoomBlur(vec2 uv, float amount) {
    vec2 direction = (vec2(0.5) - uv) * amount;
    vec4 result = vec4(0.0);
    for (int i = 0; i <= 8; i++) {
        result += texture2D(uFrame, uv + direction * (float(i) / 8.0));
    }
    return result / 9.0;
}

vec4 spinBlur(vec2 uv, float amount) {
    vec2 offset = (uv - 0.5) * uSize;
    vec4 result = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        float tap = float(i);
        float angle = amount * tap;
        float c = cos(angle);
        float s = sin(angle);
        vec2 rotated = vec2(c * offset.x - s * offset.y, s * offset.x + c * offset.y);
        result += texture2D(uFrame, 0.5 + rotated / uSize) * (5.0 - abs(tap));
    }
    return result / 25.0;
}

float ditherCell(vec2 cell) {
    return 2.0 * cell.x + 3.0 * cell.y - 4.0 * cell.x * cell.y;
}

vec2 distortStyles(vec2 uv, vec2 scale) {
    if (uDistortStyles.x > 0.0) {
        vec2 centered = (uv - 0.5) / scale;
        float radius = length(centered);
        float wave = sin(radius * 43.0 - uTime * 5.0);
        uv += centered * (wave * 0.038 * uDistortStyles.x / max(radius, 0.07)) * scale;
    }
    if (uDistortStyles.y > 0.0) {
        vec2 point = (uv - 0.5) / scale;
        float falloff = 1.0 - smoothstep(0.1, 0.76, length(point));
        float angle = 5.0 * falloff * uDistortStyles.y;
        float c = cos(angle);
        float s = sin(angle);
        uv = 0.5 + vec2(point.x * c - point.y * s, point.x * s + point.y * c) * scale;
    }
    if (uDistortStyles.z > 0.0) {
        vec2 mirrored = 1.0 - abs(mod(uv * 3.0, 2.0) - 1.0);
        uv = mix(uv, mirrored, uDistortStyles.z);
    }
    return uv;
}

vec3 colorStyles(vec3 color) {
    if (uColorStyles.x > 0.0) {
        vec3 bounded = clamp(color, 0.0, 1.0);
        vec3 solarized = mix(bounded, 1.0 - bounded, smoothstep(vec3(0.53), vec3(0.58), bounded));
        color = mix(color, solarized, uColorStyles.x);
    }
    if (uColorStyles.y > 0.0) {
        float tone = dot(color, uLuma);
        color = mix(color, vec3(smoothstep(0.42, 0.46, tone)), uColorStyles.y);
    }
    if (uColorStyles.z > 0.0) {
        const vec3 axis = vec3(0.57735027);
        float angle = 2.0943951 * uColorStyles.z;
        float c = cos(angle);
        float s = sin(angle);
        color = max(color * c + cross(axis, color) * s + axis * dot(axis, color) * (1.0 - c), 0.0);
    }
    if (uColorStyles.w > 0.0) {
        vec3 bounded = clamp(color, 0.0, 1.0);
        vec3 processed = vec3(
            smoothstep(0.12, 0.93, bounded.r),
            smoothstep(0.0, 0.86, bounded.g) * 0.93 + 0.04,
            0.14 + bounded.b * 0.66
        );
        color = mix(color, processed, uColorStyles.w);
    }
    return mix(color, color.bgr, uLightStyles.w);
}

vec3 lightStyles(vec3 color, vec2 uv, vec2 scale) {
    if (uLightStyles.x > 0.0) {
        vec2 ray = (vec2(0.72, 0.65) - uv) * 0.36;
        vec3 glow = vec3(0.0);
        for (int i = 1; i <= 6; i++) {
            glow += highlights(uv + ray * (float(i) / 6.0)) * (7.0 - float(i));
        }
        color += glow * (0.035 * uLightStyles.x);
    }
    if (uLightStyles.y > 0.0) {
        float radius = length((vTexCoord - 0.5) / scale);
        float beam = 1.0 - smoothstep(0.08, 0.60, radius);
        color *= mix(1.0, 0.34 + 1.01 * beam, uLightStyles.y);
    }
    if (uLightStyles.z > 0.0) {
        vec2 point = (vTexCoord - 0.5) / scale;
        float radius = length(point);
        vec3 band = 1.0 - smoothstep(vec3(0.015), vec3(0.10), abs(vec3(radius) - vec3(0.31, 0.36, 0.42)));
        color += band * (0.32 * uLightStyles.z);
    }
    return color;
}

vec3 textureStyles(vec3 color, vec2 uv, float shortSide) {
    if (uTextureStyles.x > 0.0) {
        vec2 stride = vec2(0.006, 0.006) * shortSide / uSize;
        float relief = dot(texture2D(uFrame, uv + stride).rgb - texture2D(uFrame, uv - stride).rgb, uLuma);
        color = mix(color, vec3(clamp(0.46 + 1.7 * relief, 0.0, 1.0)), uTextureStyles.x);
    }
    if (uTextureStyles.y > 0.0) {
        vec2 cells = floor(vTexCoord * uSize / max(1.0, shortSide / 360.0));
        float phosphorIndex = mod(cells.x, 3.0);
        vec3 phosphor = 1.0 - step(vec3(0.1), abs(vec3(phosphorIndex) - vec3(0.0, 1.0, 2.0)));
        float scan = mix(0.62, 1.0, mod(cells.y, 2.0));
        color *= mix(vec3(1.0), (0.60 + 0.50 * phosphor) * scan, uTextureStyles.y);
    }
    if (uTextureStyles.z > 0.0) {
        vec2 fiber = mod(floor(vTexCoord * uSize / shortSide * vec2(245.0, 370.0)), 173.0);
        float grain = fract(sin(dot(fiber, vec2(12.3, 78.2))) * 2048.0);
        vec3 paper = color * vec3(0.96, 0.90, 0.78) + (grain - 0.42) * 0.18;
        color = mix(color, max(paper, 0.0), uTextureStyles.z);
    }
    if (uTextureStyles.w > 0.0) {
        float tone = dot(color, uLuma);
        vec2 cell = vTexCoord * uSize / shortSide * 79.0;
        float descending = step(0.71, fract(cell.x + cell.y)) * (1.0 - smoothstep(0.40, 0.66, tone));
        float ascending = step(0.68, fract(cell.x - cell.y)) * (1.0 - smoothstep(0.13, 0.36, tone));
        vec3 paper = mix(vec3(0.23, 0.20, 0.17), vec3(0.97, 0.90, 0.77), clamp(tone * 1.2 + 0.23, 0.0, 1.0));
        vec3 ink = paper * (1.0 - 0.78 * max(descending, ascending));
        color = mix(color, ink, uTextureStyles.w);
    }
    return color;
}

// CATALOG_FUNCTIONS
// MOTION_FUNCTIONS
// OUTPUT_FUNCTIONS

void main() {
    vec2 uv = vTexCoord;
    float shortSide = min(uSize.x, uSize.y);
    if (uExtraEffects.z > 0.0) {
        float band = floor(uv.y * 28.0);
        float phase = fract(sin(band * 9.7 + floor(uTime * 8.0)) * 613.9);
        uv.x += (phase - 0.5) * uExtraEffects.z * 0.18 * step(0.77, phase);
    }
    if (uWarp.x > 0.0) {
        uv.x += sin(uv.y * 35.0 + uTime * 4.0) * 0.09 * uWarp.x * (4.0 * uv.x * (1.0 - uv.x));
    }
    if (uWarp.y > 0.0) {
        uv = mix(uv, 0.5 + abs(uv - 0.5), uWarp.y);
    }
    if (uWarp.z > 0.0) {
        float band = floor(uv.y * 28.0);
        float reach = 0.4 + 0.1 * sin(band * 8.9);
        uv.x = mix(uv.x, min(uv.x, reach), uWarp.z);
    }
    if (uWarp.w > 0.0) {
        vec2 wiggle = vec2(
            sin(uv.y * 19.0 + sin(uv.x * 13.0 + uTime * 1.7) * 1.6),
            cos(uv.x * 17.0 + sin(uv.y * 11.0 - uTime * 1.2) * 1.4)
        );
        uv += wiggle * (0.075 * uWarp.w * shortSide) / uSize;
    }
    if (uStylized.y > 0.0) {
        vec2 offset = (uv - 0.5) * uSize;
        float radius = length(offset);
        if (radius > 0.001) {
            const float wedge = 1.04719755;
            float angle = atan(offset.y, offset.x);
            float folded = abs(mod(angle + 0.5 * wedge, wedge) - 0.5 * wedge);
            vec2 wedgeUv = 0.5 + vec2(cos(folded), sin(folded)) * radius / uSize;
            uv = mix(uv, wedgeUv, uStylized.y);
        }
    }
    if (any(greaterThan(uDistortStyles, vec3(0.0)))) uv = distortStyles(uv, shortSide / uSize);
    if (uMosaic > 0.0) {
        float cell = max(1.0, shortSide * uMosaic * 0.065);
        uv = (floor(uv * uSize / cell) + 0.5) * cell / uSize;
    }
    if (uCreative.z > 0.0) {
        vec2 point = (uv - 0.5) * 2.0;
        float radius = min(1.0, dot(point, point) * 0.5);
        uv = 0.5 + 0.5 * point * (1.0 - 0.65 * uCreative.z * (1.0 - radius));
    }
    // MOTION_WARP
    // CATALOG_WARP
    vec4 color = texture2D(uFrame, uv);
    // MOTION_SAMPLE
    if (uBlur > 0.0) {
        vec2 stepSize = shortSide / uSize * (0.001 + 0.017 * uBlur);
        vec2 x = vec2(stepSize.x, 0.0);
        vec2 y = vec2(0.0, stepSize.y);
        color = (4.0 * color
            + 2.0 * (texture2D(uFrame, uv + x) + texture2D(uFrame, uv - x)
                   + texture2D(uFrame, uv + y) + texture2D(uFrame, uv - y))
            + texture2D(uFrame, uv + x + y) + texture2D(uFrame, uv + x - y)
            + texture2D(uFrame, uv - x + y) + texture2D(uFrame, uv - x - y)) / 16.0;
    }
    vec2 frameScale = shortSide / uSize;
    if (uBlurs.x > 0.0) {
        color = mix(color, gaussianBlur(uv, frameScale * (0.018 * uBlurs.x)), uBlurs.x);
    }
    if (uBlurs.y > 0.0) {
        color = mix(color, directionalBlur(uv, frameScale * vec2(0.022, 0.012) * uBlurs.y), uBlurs.y);
    }
    if (uBlurs.z > 0.0) color = mix(color, zoomBlur(uv, 0.55 * uBlurs.z), uBlurs.z);
    if (uBlurs.w > 0.0) color = mix(color, spinBlur(uv, 0.17 * uBlurs.w), uBlurs.w);
    if (uStylized.x > 0.0) {
        float defocus = smoothstep(0.12, 0.43, abs(vTexCoord.y - 0.5)) * uStylized.x;
        if (defocus > 0.0) color = mix(color, gaussianBlur(uv, frameScale * (0.027 * defocus)), defocus);
    }
    if (uRgbSplit > 0.0) {
        vec2 shift = vec2(shortSide / uSize.x * uRgbSplit * 0.032, 0.0);
        color.r = texture2D(uFrame, uv + shift).r;
        color.b = texture2D(uFrame, uv - shift).b;
    }
    if (uShadows > 0.0) {
        float shadow = 1.0 - smoothstep(0.0, 0.65, dot(color.rgb, uLuma));
        color.rgb *= 1.0 - 0.85 * uShadows * shadow;
    }
    if (uGlow > 0.0) {
        vec2 radius = shortSide / uSize * mix(0.004, 0.025, uGlow);
        vec3 bloom = highlights(uv + vec2(radius.x, 0.0))
                   + highlights(uv - vec2(radius.x, 0.0))
                   + highlights(uv + vec2(0.0, radius.y))
                   + highlights(uv - vec2(0.0, radius.y))
                   + highlights(uv + radius * 0.7071)
                   + highlights(uv - radius * 0.7071)
                   + highlights(uv + vec2(radius.x, -radius.y) * 0.7071)
                   + highlights(uv + vec2(-radius.x, radius.y) * 0.7071);
        color.rgb += bloom * (0.10 * uGlow);
    }
    color.rgb = mix(vec3(dot(color.rgb, uLuma)), color.rgb, uAdjust.z);
    color.rgb = max(vec3(0.0), (color.rgb - 0.5) * uAdjust.y + 0.5 + uAdjust.x);
    color.rgb *= exp2(uGrade.x * 1.5) * vec3(1.0 + 0.23 * uGrade.y, 1.0, 1.0 - 0.25 * uGrade.y);
    float tone = dot(color.rgb, uLuma);
    float grade = 0.23 * uGrade.z * smoothstep(0.30, 1.0, tone)
        + 0.20 * uGrade.w * (1.0 - smoothstep(0.0, 0.55, tone));
    color.rgb = max(vec3(0.0), color.rgb + grade);
    color.rgb *= vec3(1.0 + 0.12 * uTonal.x, 1.0 - 0.22 * uTonal.x, 1.0 + 0.12 * uTonal.x);
    tone = dot(color.rgb, uLuma);
    float midtone = clamp(tone, 0.0, 1.0);
    float endpoints = 0.22 * uTonal.z * smoothstep(0.65, 1.0, tone)
        + 0.15 * uTonal.w * (1.0 - smoothstep(0.0, 0.25, tone));
    color.rgb = max(vec3(0.0), color.rgb + 0.18 * uTonal.y * (4.0 * midtone * (1.0 - midtone)) + endpoints);
    float luma = dot(color.rgb, uLuma);
    float highest = max(max(color.r, color.g), color.b);
    float lowest = min(min(color.r, color.g), color.b);
    float chroma = (highest - lowest) / max(highest, 0.001);
    float vibrance = uVibrance * (1.0 - clamp(chroma, 0.0, 1.0)) * 1.15;
    color.rgb = max(vec3(0.0), mix(vec3(luma), color.rgb, max(0.0, 1.0 + vibrance)));
    if (uToneEnabled > 0.5) {
        vec3 coord = (clamp(color.rgb, 0.0, 1.0) * 255.0 + 0.5) / 256.0;
        color.rgb = vec3(texture2D(uToneTable, vec2(coord.r, 0.5)).r,
                         texture2D(uToneTable, vec2(coord.g, 0.5)).g,
                         texture2D(uToneTable, vec2(coord.b, 0.5)).b);
    }
    vec4 rgb = vec4(color.rgb, 1.0);
    color.rgb = max(vec3(0.0), vec3(dot(rgb, uFilterR), dot(rgb, uFilterG), dot(rgb, uFilterB)));
    if (any(greaterThan(uColorStyles, vec4(0.0))) || uLightStyles.w > 0.0) color.rgb = colorStyles(color.rgb);
    if (any(greaterThan(uLightStyles.xyz, vec3(0.0)))) color.rgb = lightStyles(color.rgb, uv, frameScale);
    if (any(greaterThan(uTextureStyles, vec4(0.0)))) color.rgb = textureStyles(color.rgb, uv, shortSide);
    if (uVignette > 0.0) {
        float distanceFromCenter = length((vTexCoord - 0.5) * 1.4142);
        color.rgb *= 1.0 - 0.9 * uVignette * smoothstep(0.28, 1.0, distanceFromCenter);
    }
    if (uExtraEffects.y > 0.0) {
        float bands = mix(24.0, 3.0, uExtraEffects.y);
        color.rgb = mix(color.rgb, floor(color.rgb * bands + 0.5) / bands, uExtraEffects.y);
    }
    if (uStylized.z > 0.0) {
        float cellSize = max(1.0, shortSide / 240.0);
        vec2 cell = mod(floor(vTexCoord * uSize / cellSize), 4.0);
        float threshold = (4.0 * ditherCell(mod(cell, 2.0)) + ditherCell(floor(cell * 0.5)) + 0.5) / 16.0;
        float levels = mix(10.0, 3.0, uStylized.z);
        vec3 dithered = floor(clamp(color.rgb, 0.0, 1.0) * levels + threshold) / levels;
        color.rgb = mix(color.rgb, dithered, uStylized.z);
    }
    if (uExtraEffects.x > 0.0) {
        vec2 pixel = mod(floor(vTexCoord * uSize), 256.0);
        float noise = fract(sin(dot(pixel, vec2(12.9898, 78.233)) + uTime) * 4095.3) - 0.5;
        color.rgb = max(vec3(0.0), color.rgb + noise * uExtraEffects.x * 0.20);
    }
    if (uStyle.x > 0.0) {
        vec2 radius = vec2(0.0025) * shortSide / uSize;
        float edgeX = dot(texture2D(uFrame, uv + vec2(radius.x, 0.0)).rgb
            - texture2D(uFrame, uv - vec2(radius.x, 0.0)).rgb, uLuma);
        float edgeY = dot(texture2D(uFrame, uv + vec2(0.0, radius.y)).rgb
            - texture2D(uFrame, uv - vec2(0.0, radius.y)).rgb, uLuma);
        color.rgb = color.rgb * (1.0 - 0.45 * uStyle.x) + vec3(0.18, 0.9, 1.0)
            * uStyle.x * smoothstep(0.02, 0.36, length(vec2(edgeX, edgeY)));
    }
    if (uStyle.y > 0.0) {
        color.rgb *= 1.0 - 0.55 * uStyle.y * smoothstep(0.62, 0.94, fract(vTexCoord.y * 160.0));
    }
    if (uStyle.z > 0.0) {
        color.rgb = mix(color.rgb, color.rgb * 0.68 + 0.12, uStyle.z);
    }
    if (uDetail.x > 0.0) {
        vec2 stepSize = 1.5 / uSize;
        vec3 center = texture2D(uFrame, uv).rgb;
        vec3 adjacent = (texture2D(uFrame, uv + vec2(stepSize.x, 0.0)).rgb
            + texture2D(uFrame, uv - vec2(stepSize.x, 0.0)).rgb
            + texture2D(uFrame, uv + vec2(0.0, stepSize.y)).rgb
            + texture2D(uFrame, uv - vec2(0.0, stepSize.y)).rgb) * 0.25;
        color.rgb = max(vec3(0.0), color.rgb + (center - adjacent) * uDetail.x * 2.0);
    }
    if (uDetail.y > 0.0) {
        float tone = clamp(dot(color.rgb, uLuma), 0.0, 1.0);
        vec2 cell = fract(vTexCoord * uSize / shortSide * 86.0) - 0.5;
        float radius = 0.08 + 0.54 * sqrt(1.0 - tone);
        float paper = smoothstep(radius - 0.04, radius + 0.04, length(cell));
        color.rgb = mix(color.rgb, mix(vec3(0.03, 0.035, 0.04), vec3(0.92, 0.91, 0.83), paper), uDetail.y);
    }
    if (uDetail.z > 0.0) {
        float heat = clamp(dot(color.rgb, uLuma), 0.0, 1.0);
        vec3 thermal = mix(vec3(0.02, 0.08, 0.35), vec3(0.95, 0.05, 0.16), smoothstep(0.0, 0.5, heat));
        thermal = mix(thermal, vec3(1.0, 0.95, 0.22), smoothstep(0.45, 1.0, heat));
        color.rgb = mix(color.rgb, thermal, uDetail.z);
    }
    if (uCreative.x > 0.0) {
        vec2 edge = (vTexCoord - vec2(-0.03, 0.66)) * vec2(1.5, 0.9);
        float flare = 1.0 - smoothstep(0.02, 0.72, length(edge));
        color.rgb += vec3(1.0, 0.33, 0.08) * (0.85 * flare * uCreative.x);
    }
    if (uCreative.y > 0.0) {
        float light = clamp(dot(color.rgb, uLuma), 0.0, 1.0);
        vec3 duotone = mix(vec3(0.01, 0.035, 0.13), vec3(1.0, 0.56, 0.28), light);
        color.rgb = mix(color.rgb, duotone, uCreative.y);
    }
    if (uCreative.w > 0.0) {
        vec2 stepSize = shortSide / uSize * 0.006;
        float gx = dot(texture2D(uFrame, uv + vec2(stepSize.x, 0.0)).rgb -
            texture2D(uFrame, uv - vec2(stepSize.x, 0.0)).rgb, uLuma);
        float gy = dot(texture2D(uFrame, uv + vec2(0.0, stepSize.y)).rgb -
            texture2D(uFrame, uv - vec2(0.0, stepSize.y)).rgb, uLuma);
        float edge = smoothstep(0.025, 0.19, length(vec2(gx, gy)));
        color.rgb = mix(color.rgb, vec3(0.012, 0.018, 0.026), uCreative.w * edge);
    }
    // CATALOG_FINISH
    // MOTION_FINISH
    if (uKeySettings.x > 0.0 || uRemoval.x > 0.0) {
        float keep;
        if (uRemoval.x > 0.0) {
            float confidence = texture2D(uPersonMask, vec2(vTexCoord.x, 1.0 - vTexCoord.y)).r;
            float feather = mix(0.02, 0.45, uRemoval.y);
            keep = mix(1.0, smoothstep(0.5 - feather, 0.5 + feather, confidence), uRemoval.x);
        } else {
            vec3 source = max(vec3(0.0), texture2D(uFrame, vTexCoord).rgb);
            vec3 hue = source / max(dot(source, vec3(1.0)), 0.001);
            vec3 key = uKeyColor / dot(uKeyColor, vec3(1.0));
            float cutoff = mix(0.025, 0.54, uKeySettings.y);
            keep = smoothstep(cutoff, cutoff + mix(0.003, 0.25, uKeySettings.z), distance(hue, key));
        }
        vec3 backdrop = vec3(0.0);
        if (uBackdropAspect > 0.0) {
            float relative = (uSize.x / uSize.y) / uBackdropAspect;
            vec2 crop = vec2(min(1.0, relative), min(1.0, 1.0 / relative));
            vec2 bgUV = (vec2(vTexCoord.x, 1.0 - vTexCoord.y) - 0.5) * crop + 0.5;
            vec4 background = texture2D(uBackdrop, bgUV);
            backdrop = pow(background.rgb, vec3(2.2)) * background.a;
        }
        color = vec4(mix(backdrop, color.rgb, keep), 1.0);
    }
    if (uMaskStyle.x > 0.0) {
        vec2 fromCenter = (vTexCoord - 0.5 - 0.5 * uMaskPose.xy) * uSize / shortSide;
        float angle = radians(uMaskPose.w);
        float c = cos(angle);
        float s = sin(angle);
        vec2 point = vec2(c * fromCenter.x + s * fromCenter.y, -s * fromCenter.x + c * fromCenter.y);
        float distanceFromEdge;
        if (uMaskStyle.x < 1.5) {
            distanceFromEdge = length(point / vec2(1.2, 1.0));
        } else if (uMaskStyle.x < 2.5) {
            distanceFromEdge = max(abs(point.x) / 1.3, abs(point.y));
        } else {
            distanceFromEdge = abs(point.x) + abs(point.y);
        }
        float radius = 0.5 * uMaskPose.z;
        float feather = uMaskStyle.y * radius + 1.0 / shortSide;
        float inside = 1.0 - smoothstep(max(0.0, radius - feather), radius, distanceFromEdge);
        color.rgb *= mix(inside, 1.0 - inside, uMaskStyle.z);
    }
    // MOTION_MATTE
    // OUTPUT_APPLY
    gl_FragColor = color * uClipOpacity;
}
"""

// The player updates one immutable look across threads. Export gets its own snapshot.
@UnstableApi
internal class FinishEffects(initialLook: VideoLook = VideoLook(), private val previewMaskIntervalUs: Long = 0L,
                             private val catalogEnabled: Boolean = false,
                             private val motionCatalog: Set<EffectCategory> = emptySet(),
                             private val outputCatalog: Set<EffectCategory> = emptySet()) : GlEffect {
    @Volatile var effectDurationSeconds: Float = 2f
    @Volatile var effectClockAt: (Long) -> Float = { it / 1_000_000f }
    @Volatile var lookAt: (Long) -> VideoLook = { initialLook }
    @Volatile var keyAt: (Long) -> ChromaKey = { ChromaKey() }
    @Volatile var removalAt: (Long) -> BackgroundRemoval = { BackgroundRemoval() }
    @Volatile var clipMaskAt: (Long) -> ClipMask = { ClipMask() }
    @Volatile var maskSource = ""

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = try {
        FinishShader(context, useHdr)
    } catch (error: GlUtil.GlException) {
        throw VideoFrameProcessingException(error)
    }

    private inner class FinishShader(context: Context, useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {
        private var toneTexture = 0
        private var uploadedTones: ToneCurves = emptyMap()
        private val backdrop = BackdropTexture(context)
        private val personMask = PersonMask(previewMaskIntervalUs)
        private var inputWidth = 0
        private var inputHeight = 0
        private val program = GlProgram(FRAME_VERTEX_SHADER, (if (catalogEnabled) FINISH_FRAGMENT_SHADER.withEffectCatalog() else FINISH_FRAGMENT_SHADER)
            .withMotionCatalog(motionCatalog).withOutputCatalog(outputCatalog)).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4)
            setFloatsUniform(
                "uLuma",
                if (useHdr) floatArrayOf(0.2627f, 0.6780f, 0.0593f)
                else floatArrayOf(0.2126f, 0.7152f, 0.0722f)
            )
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            this.inputWidth = inputWidth
            this.inputHeight = inputHeight
            personMask.invalidate()
            program.setFloatsUniform("uSize", floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()))
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val current = lookAt(presentationTimeUs)
            val values = current.strengths
            val key = keyAt(presentationTimeUs)
            val removal = removalAt(presentationTimeUs)
            val clipMask = clipMaskAt(presentationTimeUs)
            val removeAmount = if (removal.enabled) removal.amount else 0f
            try {
                val mask = if (removeAmount > 0f) personMask.texture(inputTexId, inputWidth, inputHeight, presentationTimeUs, maskSource)
                    else { personMask.invalidate(); inputTexId }
                backdrop.load(if (removal.enabled) removal.backdrop else if (key.enabled) key.backdrop else null)
                if (current.tones != uploadedTones) {
                    if (current.tones.isNotEmpty()) {
                        val bitmap = android.graphics.Bitmap.createBitmap(current.tones.lookupPixels(), 256, 1,
                            android.graphics.Bitmap.Config.ARGB_8888)
                        try {
                            if (toneTexture == 0) toneTexture = GlUtil.createTexture(bitmap)
                            else {
                                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, toneTexture)
                                android.opengl.GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
                            }
                        } finally { bitmap.recycle() }
                    }
                    uploadedTones = current.tones
                }
                program.use()
                program.setSamplerTexIdUniform("uToneTable", if (toneTexture == 0) inputTexId else toneTexture, 3)
                program.setFloatUniform("uToneEnabled", if (uploadedTones.isEmpty()) 0f else 1f)
                program.setSamplerTexIdUniform("uFrame", inputTexId, 0)
                program.setSamplerTexIdUniform("uBackdrop", if (backdrop.id != 0) backdrop.id else inputTexId, 1)
                program.setSamplerTexIdUniform("uPersonMask", mask, 2)
                program.setFloatsUniform("uRemoval", floatArrayOf(removeAmount, removal.feather))
                program.setFloatUniform("uBackdropAspect", if (backdrop.id != 0) backdrop.aspect else 0f)
                program.setFloatsUniform("uKeyColor", key.color.rgb)
                program.setFloatsUniform("uKeySettings", floatArrayOf(if (key.enabled) 1f else 0f, key.tolerance, key.softness))
                program.setFloatsUniform("uExtraEffects", floatArrayOf(values[FinishEffect.Grain] ?: 0f,
                    values[FinishEffect.Posterize] ?: 0f, values[FinishEffect.Glitch] ?: 0f))
                program.setFloatsUniform("uStyle", floatArrayOf(values[FinishEffect.Neon] ?: 0f,
                    values[FinishEffect.Scanlines] ?: 0f, values[FinishEffect.Matte] ?: 0f))
                program.setFloatsUniform("uDetail", floatArrayOf(values[FinishEffect.Sharpen] ?: 0f,
                    values[FinishEffect.Halftone] ?: 0f, values[FinishEffect.Thermal] ?: 0f))
                program.setFloatsUniform("uWarp", floatArrayOf(values[FinishEffect.WaveDistortion] ?: 0f,
                    values[FinishEffect.PrismMirror] ?: 0f, values[FinishEffect.PixelStretch] ?: 0f,
                    values[FinishEffect.TurbulentDisplace] ?: 0f))
                program.setFloatsUniform("uBlurs", floatArrayOf(values[FinishEffect.GaussianBlur] ?: 0f,
                    values[FinishEffect.DirectionalBlur] ?: 0f, values[FinishEffect.ZoomBlur] ?: 0f,
                    values[FinishEffect.SpinBlur] ?: 0f))
                program.setFloatUniform("uClipOpacity", current.opacity.coerceIn(0f, 1f))
                program.setFloatsUniform("uColorStyles", floatArrayOf(values[FinishEffect.Solarize] ?: 0f,
                    values[FinishEffect.Threshold] ?: 0f, values[FinishEffect.HueShift] ?: 0f, values[FinishEffect.CrossProcess] ?: 0f))
                program.setFloatsUniform("uLightStyles", floatArrayOf(values[FinishEffect.LightRays] ?: 0f,
                    values[FinishEffect.Spotlight] ?: 0f, values[FinishEffect.PrismaticHalo] ?: 0f, values[FinishEffect.ChannelSwap] ?: 0f))
                program.setFloatsUniform("uTextureStyles", floatArrayOf(values[FinishEffect.Emboss] ?: 0f,
                    values[FinishEffect.CrtScreen] ?: 0f, values[FinishEffect.PaperTexture] ?: 0f, values[FinishEffect.Crosshatch] ?: 0f))
                program.setFloatsUniform("uDistortStyles", floatArrayOf(values[FinishEffect.RippleRings] ?: 0f,
                    values[FinishEffect.Twirl] ?: 0f, values[FinishEffect.TileRepeat] ?: 0f))
                program.setFloatsUniform("uStylized", floatArrayOf(values[FinishEffect.TiltShift] ?: 0f,
                    values[FinishEffect.Kaleidoscope] ?: 0f, values[FinishEffect.Dither] ?: 0f))
                program.setFloatsUniform("uCreative", floatArrayOf(values[FinishEffect.LightLeak] ?: 0f,
                    values[FinishEffect.Duotone] ?: 0f, values[FinishEffect.Fisheye] ?: 0f, values[FinishEffect.InkOutline] ?: 0f))
                program.setFloatsUniform("uMaskStyle", floatArrayOf(clipMask.shape.shaderId, clipMask.feather, if (clipMask.inverted) 1f else 0f))
                program.setFloatsUniform("uMaskPose", floatArrayOf(clipMask.x, clipMask.y, clipMask.size, clipMask.rotation))
                program.setFloatUniform("uTime", (presentationTimeUs % 20_000_000L) / 1_000_000f)
                program.setFloatUniform("uGlow", values[FinishEffect.Glow] ?: 0f)
                program.setFloatUniform("uShadows", values[FinishEffect.Shadows] ?: 0f)
                program.setFloatUniform("uRgbSplit", values[FinishEffect.RgbSplit] ?: 0f)
                program.setFloatUniform("uMosaic", values[FinishEffect.Mosaic] ?: 0f)
                program.setFloatUniform("uBlur", current.blur)
                program.setFloatUniform("uVignette", current.vignette)
                program.setFloatsUniform("uAdjust", floatArrayOf(current.brightness * 0.5f, current.contrast, current.saturation))
                program.setFloatsUniform("uGrade", floatArrayOf(current.value(EditChannel.Exposure), current.value(EditChannel.Warmth),
                    current.value(EditChannel.Highlights), current.value(EditChannel.ShadowLift)))
                if (catalogEnabled) program.bindCatalogEffects(values)
                if (motionCatalog.isNotEmpty() || outputCatalog.isNotEmpty()) {
                    val seconds = effectClockAt(presentationTimeUs)
                    if (motionCatalog.isNotEmpty()) program.bindMotionCatalog(motionCatalog, values, seconds)
                    if (outputCatalog.isNotEmpty()) program.bindOutputCatalog(outputCatalog, current, seconds, effectDurationSeconds)
                }
                program.setFloatsUniform("uTonal", floatArrayOf(current.value(EditChannel.Tint), current.value(EditChannel.Midtones),
                    current.value(EditChannel.Whites), current.value(EditChannel.Blacks)))
                program.setFloatUniform("uVibrance", current.value(EditChannel.Vibrance))
                program.setFloatsUniform("uFilterR", current.filter.red)
                program.setFloatsUniform("uFilterG", current.filter.green)
                program.setFloatsUniform("uFilterB", current.filter.blue)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (error: Exception) {
                throw VideoFrameProcessingException(error, presentationTimeUs)
            }
        }

        override fun release() {
            try {
                if (toneTexture != 0) GlUtil.deleteTexture(toneTexture)
                backdrop.release()
                personMask.release()
                program.delete()
            } catch (error: GlUtil.GlException) {
                throw VideoFrameProcessingException(error)
            } finally {
                super.release()
            }
        }
    }
}
