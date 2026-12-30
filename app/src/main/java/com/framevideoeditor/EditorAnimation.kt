package com.framevideoeditor

internal enum class EditChannel(val label: String, val range: ClosedFloatingPointRange<Float>, val neutral: Float) {
    Brightness("Brightness", -1f..1f, 0f),
    Contrast("Contrast", .5f..1.5f, 1f),
    Saturation("Saturation", 0f..2f, 1f),
    Exposure("Exposure", -1f..1f, 0f),
    Warmth("Warmth", -1f..1f, 0f),
    Highlights("Highlights", -1f..1f, 0f),
    ShadowLift("Shadow lift", -1f..1f, 0f),
    Tint("Tint", -1f..1f, 0f),
    Vibrance("Vibrance", -1f..1f, 0f),
    Midtones("Midtones", -1f..1f, 0f),
    Whites("Whites", -1f..1f, 0f),
    Blacks("Blacks", -1f..1f, 0f),
    Blur("Blur", 0f..1f, 0f),
    Vignette("Vignette", 0f..1f, 0f),
    Glow("Glow", 0f..1f, 0f),
    Shadows("Deep Shadows", 0f..1f, 0f),
    RgbSplit("RGB Split", 0f..1f, 0f),
    Mosaic("Mosaic", 0f..1f, 0f),
    Grain("Film grain", 0f..1f, 0f),
    Posterize("Posterize", 0f..1f, 0f),
    Glitch("Glitch", 0f..1f, 0f),
    Neon("Neon edges", 0f..1f, 0f),
    Scanlines("Scanlines", 0f..1f, 0f),
    Matte("Matte fade", 0f..1f, 0f),
    Sharpen("Sharpen", 0f..1f, 0f),
    Halftone("Halftone Dots", 0f..1f, 0f),
    Thermal("Thermal", 0f..1f, 0f),
    LightLeak("Light Leak", 0f..1f, 0f),
    Duotone("Duotone", 0f..1f, 0f),
    Fisheye("Fisheye", 0f..1f, 0f),
    InkOutline("Ink Outline", 0f..1f, 0f),
    WaveDistortion("Wave Distortion", 0f..1f, 0f),
    PrismMirror("Prism Mirror", 0f..1f, 0f),
    PixelStretch("Pixel Stretch", 0f..1f, 0f),
    GaussianBlur("Gaussian Blur", 0f..1f, 0f),
    DirectionalBlur("Directional Blur", 0f..1f, 0f),
    ZoomBlur("Zoom Blur", 0f..1f, 0f),
    SpinBlur("Spin Blur", 0f..1f, 0f),
    TurbulentDisplace("Turbulent Displace", 0f..1f, 0f),
    TiltShift("Tilt Shift", 0f..1f, 0f),
    Kaleidoscope("Kaleidoscope", 0f..1f, 0f),
    Dither("Dither", 0f..1f, 0f),
    Solarize("Solarize", 0f..1f, 0f),
    Threshold("Threshold", 0f..1f, 0f),
    HueShift("Hue Shift", 0f..1f, 0f),
    CrossProcess("Cross Process", 0f..1f, 0f),
    ChannelSwap("Channel Swap", 0f..1f, 0f),
    LightRays("Light Rays", 0f..1f, 0f),
    Spotlight("Spotlight", 0f..1f, 0f),
    PrismaticHalo("Prismatic Halo", 0f..1f, 0f),
    Emboss("Emboss", 0f..1f, 0f),
    CrtScreen("CRT Screen", 0f..1f, 0f),
    PaperTexture("Paper Texture", 0f..1f, 0f),
    Crosshatch("Crosshatch", 0f..1f, 0f),
    RippleRings("Circular Ripple", 0f..1f, 0f),
    Twirl("Twirl", 0f..1f, 0f),
    TileRepeat("Tile Repeat", 0f..1f, 0f),
    BrightnessContrast("Brightness / Contrast", 0f..1f, 0f),
    BumpMap("Bump Map", 0f..1f, 0f),
    ColorBalance("Color Balance", 0f..1f, 0f),
    ColorTemperature("Color Temperature", 0f..1f, 0f),
    ColorTune("Color Tune", 0f..1f, 0f),
    Colorize("Colorize", 0f..1f, 0f),
    ExposureGamma("Exposure / Gamma", 0f..1f, 0f),
    FourColorGradient("Four-color Gradient", 0f..1f, 0f),
    GradientMap("Gradient Map", 0f..1f, 0f),
    GradientOverlay("Gradient Overlay", 0f..1f, 0f),
    HighlightsShadows("Highlights and Shadows", 0f..1f, 0f),
    HotColor("Hot Color", 0f..1f, 0f),
    Invert("Invert", 0f..1f, 0f),
    PaletteMap("Palette Map", 0f..1f, 0f),
    ReplaceColor("Replace Color", 0f..1f, 0f),
    SaturationVibrance("Saturation / Vibrance", 0f..1f, 0f),
    SolidColor("Solid Color", 0f..1f, 0f),
    SpectralMap("Spectral Map", 0f..1f, 0f),
    DarkGlow("Dark Glow", 0f..1f, 0f),
    LightGlow("Light Glow", 0f..1f, 0f),
    LongShadow("Long Shadow", 0f..1f, 0f),
    RadialShadow("Radial Shadow", 0f..1f, 0f),
    Rays("Rays", 0f..1f, 0f),
    SoftGlow("Soft Glow", 0f..1f, 0f),
    CmykHalftoneDots("CMYK Halftone Dots", 0f..1f, 0f),
    ContourGradient("Contour Gradient", 0f..1f, 0f),
    ContourLines("Contour Lines", 0f..1f, 0f),
    DrawingProgress("Drawing Progress", 0f..1f, 0f),
    EdgeGlow("Edge Glow", 0f..1f, 0f),
    ElectricEdges("Electric Edges", 0f..1f, 0f),
    FindEdges("Find Edges", 0f..1f, 0f),
    GlowScan("Glow Scan", 0f..1f, 0f),
    HalftoneLines("Halftone Lines", 0f..1f, 0f),
    InnerGlow("Inner Glow", 0f..1f, 0f),
    RoughenEdges("Roughen Edges", 0f..1f, 0f),
    SmoothBevel("Smooth Bevel", 0f..1f, 0f),
    SmoothEdges("Smooth Edges", 0f..1f, 0f),
    StrokeColor("Stroke Color", 0f..1f, 0f),
    StrokeTaper("Stroke Taper", 0f..1f, 0f),
    BoxBlur("Box Blur", 0f..1f, 0f),
    ChromaticZoomBlur("Chromatic Zoom Blur", 0f..1f, 0f),
    InnerBlur("Inner Blur", 0f..1f, 0f),
    LensBlur("Lens Blur", 0f..1f, 0f),
    LinearStreaks("Linear Streaks", 0f..1f, 0f),
    MaskBlur("Mask Blur", 0f..1f, 0f),
    MotionBlur("Motion Blur", 0f..1f, 0f),
    SpinStreaks("Spin Streaks", 0f..1f, 0f),
    StreakStrips("Streak Strips", 0f..1f, 0f),
    UnsharpMask("Unsharp Mask", 0f..1f, 0f),
    WarpBlur("Warp Blur", 0f..1f, 0f),
    ZoomStreaks("Zoom Streaks", 0f..1f, 0f),
    SphereReorient("360° Reorient Sphere", 0f..1f, 0f),
    SphereViewer("360° Viewer", 0f..1f, 0f),
    Bend("Bend", 0f..1f, 0f),
    Curl("Curl", 0f..1f, 0f),
    DisplacementMap("Displacement Map", 0f..1f, 0f),
    FractalWarp("Fractal Warp", 0f..1f, 0f),
    Glass("Glass", 0f..1f, 0f),
    HexagonTileRotate("Hexagon Tile Rotate", 0f..1f, 0f),
    HexagonTileShift("Hexagon Tile Shift", 0f..1f, 0f),
    HexagonTiling("Hexagon Tiling", 0f..1f, 0f),
    InnerPinchBulge("Inner Pinch/Bulge", 0f..1f, 0f),
    MirrorDistortion("Mirror", 0f..1f, 0f),
    OminoGlass("Omino Glass", 0f..1f, 0f),
    PinchBulge("Pinch/Bulge", 0f..1f, 0f),
    Pixelate("Pixelate", 0f..1f, 0f),
    PolarCoordinates("Polar Coordinates", 0f..1f, 0f),
    ContourStrips("Contour Strips", 0f..1f, 0f),
    Dots("Dots", 0f..1f, 0f),
    EnergyBeam("Energy Beam", 0f..1f, 0f),
    FractalRidges("Fractal Ridges", 0f..1f, 0f),
    Grid("Grid", 0f..1f, 0f),
    Grunge("Grunge", 0f..1f, 0f),
    HexagonArray("Hexagon Array", 0f..1f, 0f),
    Iridescence("Iridescence", 0f..1f, 0f),
    LensFlare("Lens Flare", 0f..1f, 0f),
    Lightning("Lightning", 0f..1f, 0f),
    Noise("Noise", 0f..1f, 0f),
    OminoDiffusion("Omino Diffusion+", 0f..1f, 0f),
    RadialRays("Radial Rays", 0f..1f, 0f),
    Ribbon("Ribbon", 0f..1f, 0f),
    SimpleStarfield("Simple Starfield", 0f..1f, 0f),
    Star("Star", 0f..1f, 0f),
    Starfield("Starfield", 0f..1f, 0f),
    Stripes("Stripes", 0f..1f, 0f),
    Turbulence("Turbulence", 0f..1f, 0f),
    VoronoiCells("Voronoi Cells", 0f..1f, 0f),
    AutoShake("Auto-Shake", 0f..1f, 0f),
    MoveAlongPath("Move Along Path", 0f..1f, 0f),
    Offset("Offset", 0f..1f, 0f),
    Oscillate("Oscillate", 0f..1f, 0f),
    PulseSize("Pulse Size", 0f..1f, 0f),
    RandomDisplacement("Random Displacement", 0f..1f, 0f),
    RandomJitter("Random Jitter", 0f..1f, 0f),
    RasterTransform("Raster Transform", 0f..1f, 0f),
    ScaleAssist("Scale Assist", 0f..1f, 0f),
    Spin("Spin", 0f..1f, 0f),
    StretchAxis("Stretch Axis", 0f..1f, 0f),
    Swing("Swing", 0f..1f, 0f),
    GridRepeat("Grid Repeat", 0f..1f, 0f),
    LinearRepeat("Linear Repeat", 0f..1f, 0f),
    RadialRepeat("Radial Repeat", 0f..1f, 0f),
    Repeat("Repeat", 0f..1f, 0f),
    RepeatAlongPath("Repeat Along Path", 0f..1f, 0f),
    ScatterField("Scatter Field", 0f..1f, 0f),
    ScatterRepeat("Scatter Repeat", 0f..1f, 0f),
    AdvancedChromaKey("Advanced Chroma Key", 0f..1f, 0f),
    ChromaKeyFx("Chroma Key", 0f..1f, 0f),
    KeySpillCleaner("Key Spill Cleaner", 0f..1f, 0f),
    LumaKey("Luma Key", 0f..1f, 0f),
    LumaStamper("Luma Stamper", 0f..1f, 0f),
    MatteChoker("Matte Choker", 0f..1f, 0f),
    MatteFringe("Matte Fringe", 0f..1f, 0f),
    RadialWipe("Radial Wipe", 0f..1f, 0f),
    SolidMatte("Solid Matte", 0f..1f, 0f),
    Wipe("Wipe", 0f..1f, 0f),
    ModelBox("Box", 0f..1f, 0f),
    ModelCube("Cube", 0f..1f, 0f),
    ModelCylinder("Cylinder", 0f..1f, 0f),
    ModelEllipsoid("Ellipsoid", 0f..1f, 0f),
    FlipLayer("Flip Layer", 0f..1f, 0f),
    ModelHeart("Heart", 0f..1f, 0f),
    ModelHexagonalPrism("Hexagonal Prism", 0f..1f, 0f),
    ModelHollowBox("Hollow Box", 0f..1f, 0f),
    ModelOctahedron("Octahedron", 0f..1f, 0f),
    PageCurl("Page Curl", 0f..1f, 0f),
    ModelPyramid("Pyramid", 0f..1f, 0f),
    RasterExtrude("Raster Extrude", 0f..1f, 0f),
    ModelRing("Ring", 0f..1f, 0f),
    Spherize("Spherize", 0f..1f, 0f),
    StarPolyhedron("Star Polyhedron", 0f..1f, 0f),
    StarPrism("Star Prism", 0f..1f, 0f),
    ThreeAxisCross("Three-axis Cross", 0f..1f, 0f),
    ModelTorus("Torus", 0f..1f, 0f),
    Tunnel("Tunnel", 0f..1f, 0f),
    CountUpDown("Count Up/Down", 0f..1f, 0f),
    TextProgress("Text Progress", 0f..1f, 0f),
    TextRandomizer("Text Randomizer", 0f..1f, 0f),
    TextSpacing("Text Spacing", 0f..1f, 0f),
    TextTransform("Text Transform", 0f..1f, 0f),
    Timecode("Timecode", 0f..1f, 0f),
    Blink("Blink", 0f..1f, 0f),
    BlockDissolve("Block Dissolve", 0f..1f, 0f),
    Dissolve("Dissolve", 0f..1f, 0f),
    FadeInOut("Fade In/Out", 0f..1f, 0f),
    Feather("Feather", 0f..1f, 0f),
    Flicker("Flicker", 0f..1f, 0f),
    PulseOpacity("Pulse Opacity", 0f..1f, 0f),
    ChannelRemapHsv("Channel Remap (HSV)", 0f..1f, 0f),
    ChannelRemapRgb("Channel Remap (RGB)", 0f..1f, 0f),
    CopyBackground("Copy Background", 0f..1f, 0f),
    EchoKeyframes("Echo Keyframes", 0f..1f, 0f),
    FillBehind("Fill Behind", 0f..1f, 0f),
    MagnifyBackground("Magnify Background", 0f..1f, 0f),
    TimeQuantization("Time Quantization", 0f..1f, 0f),
    X("X tilt", -80f..80f, 0f),
    Y("Y tilt", -80f..80f, 0f),
    Z("Z rotation", -180f..180f, 0f),
    Mirror("Mirror", 0f..1f, 0f),
    PositionX("X position", -1f..1f, 0f),
    PositionY("Y position", -1f..1f, 0f),
    PositionZ("Z depth", -1f..1f, 0f),
    Filter("Filter", 0f..(VideoFilter.entries.lastIndex.toFloat()), 0f),
    ClipVolume("Clip volume", 0f..1f, 1f),
    MusicVolume("Music volume", 0f..1f, .8f),
    TextX("Text X", -.8f.. .8f, 0f),
    TextY("Text Y", -.8f.. .8f, 0f),
    TextScale("Text scale", .2f..2.5f, 1f),
    TextRotation("Text rotation", -180f..180f, 0f),
    TextOpacity("Text opacity", 0f..1f, 1f),
    LayerX("Layer X", -.8f.. .8f, 0f),
    LayerY("Layer Y", -.8f.. .8f, 0f),
    LayerScale("Layer scale", .25f..2.5f, 1f),
    LayerRotation("Layer rotation", -180f..180f, 0f),
    LayerOpacity("Layer opacity", 0f..1f, 1f),
    NullX("X position", -.8f.. .8f, 0f),
    NullY("Y position", -.8f.. .8f, 0f),
    NullDepth("Z depth", -1f..1f, 0f),
    NullTiltX("X tilt", -80f..80f, 0f),
    NullTiltY("Y tilt", -80f..80f, 0f),
    NullRotation("Z rotation", -180f..180f, 0f),
    KeyTolerance("Tolerance", 0f..1f, .35f),
    KeySoftness("Edge softness", 0f..1f, .2f),
    CutoutAmount("Removal strength", 0f..1f, 1f),
    CutoutFeather("Edge feather", 0f..1f, .35f),
    MaskX("Mask X", -1f..1f, 0f),
    MaskY("Mask Y", -1f..1f, 0f),
    MaskSize("Mask size", .1f..2f, .75f),
    MaskRotation("Mask angle", -180f..180f, 0f),
    MaskFeather("Mask feather", 0f..1f, .1f),
    CameraX("Pan X", -1f..1f, 0f),
    CameraY("Pan Y", -1f..1f, 0f),
    CameraZoom("Zoom", .5f..4f, 1f),
    CameraRoll("Roll", -180f..180f, 0f),
    ShapeX("Position X", -1f..1f, 0f),
    ShapeY("Position Y", -1f..1f, 0f),
    ShapeSize("Size", .08f..1.4f, .38f),
    ShapeRotation("Rotation", -180f..180f, 0f),
    ShapeOpacity("Opacity", 0f..1f, 1f),
    Opacity("Opacity", 0f..1f, 1f),
    Scale("Scale", .05f..4f, 1f),
    Speed("Speed", .25f..4f, 1f),
    OverlayX("Overlay X", -1f..1f, .5f),
    OverlayY("Overlay Y", -1f..1f, .5f),
    OverlayScale("Overlay scale", .05f..4f, 1f),
    OverlayRotation("Overlay rotation", -180f..180f, 0f),
    OverlayOpacity("Overlay opacity", 0f..1f, 1f);

    val overlay: Boolean get() = this in OverlayX..OverlayOpacity

    val effect: FinishEffect? get() = FinishEffect.entries.firstOrNull { it.name == name }
    val stepped: Boolean get() = this == Filter || this == Mirror
    val videoTransform: Boolean get() = this in X..PositionZ || this == Scale
    val layer: Boolean get() = this in LayerX..LayerOpacity
    val textEffect: Boolean get() = this in CountUpDown..Timecode
    val text: Boolean get() = this in TextX..TextOpacity
    val picture: Boolean get() = this in Brightness..TimeQuantization || this == Opacity
    val adjustment: Boolean get() = this in Brightness..Blacks
    val chroma: Boolean get() = this == KeyTolerance || this == KeySoftness
    val cutout: Boolean get() = this == CutoutAmount || this == CutoutFeather
    val shape: Boolean get() = this in ShapeX..ShapeOpacity
    val camera: Boolean get() = this in CameraX..CameraRoll
    val mask: Boolean get() = this in MaskX..MaskFeather
}

internal val videoEffectChannels by lazy {
    EditChannel.entries.filter { it.effect != null && !it.textEffect }
}

internal sealed class KeyEasing(val name: String, val label: String) {
    object Linear : KeyEasing("Linear", "Linear")
    object EaseIn : KeyEasing("EaseIn", "Ease in")
    object EaseOut : KeyEasing("EaseOut", "Ease out")
    object Smooth : KeyEasing("Smooth", "Ease in/out")
    object Hold : KeyEasing("Hold", "Hold")

    companion object {
        val entries by lazy { listOf(Linear, EaseIn, EaseOut, Smooth, Hold) }
    }

    data class Custom(
        val x1: Float = .33f, val y1: Float = .1f,
        val x2: Float = .67f, val y2: Float = .9f
    ) : KeyEasing("Custom", "Custom") {
        init {
            require(x1 in 0f..1f && y1 in 0f..1f && x2 in 0f..1f && y2 in 0f..1f)
        }

        private fun axis(u: Double, a: Float, b: Float): Double {
            val v = 1.0 - u
            return 3 * v * v * u * a + 3 * v * u * u * b + u * u * u
        }

        // The horizontal coordinate is elapsed time, not the Bézier parameter.
        fun progress(time: Float): Float {
            if (time <= 0f || time >= 1f) return time.coerceIn(0f, 1f)
            var left = 0.0
            var right = 1.0
            repeat(27) {
                val middle = (left + right) * .5
                if (axis(middle, x1, x2) < time) left = middle else right = middle
            }
            return axis((left + right) * .5, y1, y2).toFloat()
        }
    }

    fun apply(t: Float): Float = when (this) {
        Linear -> t
        EaseIn -> t * t
        EaseOut -> t * (2f - t)
        Smooth -> t * t * (3f - 2f * t)
        Hold -> 0f
        is Custom -> progress(t)
    }
}

internal data class EditKeyframe(val timeMs: Long, val value: Float, val easing: KeyEasing = KeyEasing.Linear)
internal typealias EditCurves = Map<EditChannel, List<EditKeyframe>>

internal fun List<EditKeyframe>.valueAt(timeMs: Long, stepped: Boolean = false): Float {
    val result = binarySearchBy(timeMs) { it.timeMs }
    if (result >= 0) return this[result].value
    val right = -result - 1
    if (right == 0) return first().value
    if (right == size) return last().value
    val from = this[right - 1]
    if (stepped || from.easing == KeyEasing.Hold) return from.value
    val to = this[right]
    val fraction = from.easing.apply((timeMs - from.timeMs).toFloat() / (to.timeMs - from.timeMs))
    return from.value + (to.value - from.value) * fraction
}

internal fun EditCurves.value(channel: EditChannel, timeMs: Long, fallback: Float): Float =
    this[channel]?.takeIf { it.isNotEmpty() }?.valueAt(timeMs, channel.stepped) ?: fallback

internal fun EditCurves.withKey(channel: EditChannel, timeMs: Long, value: Float, startMs: Long, base: Float): EditCurves {
    val existing = this[channel].orEmpty()
    val initial = if (existing.isEmpty() && timeMs > startMs) listOf(EditKeyframe(startMs, base)) else existing
    val point = existing.firstOrNull { it.timeMs == timeMs }?.copy(value = value) ?: EditKeyframe(timeMs, value)
    return this + (channel to (initial.filterNot { it.timeMs == timeMs } + point).sortedBy { it.timeMs })
}

internal fun VideoLook.withValue(channel: EditChannel, value: Float): VideoLook = when (channel) {
    EditChannel.Opacity -> copy(opacity = value)
    EditChannel.Brightness -> copy(brightness = value)
    EditChannel.Contrast -> copy(contrast = value)
    EditChannel.Saturation -> copy(saturation = value)
    EditChannel.Blur -> copy(blur = value)
    EditChannel.Vignette -> copy(vignette = value)
    EditChannel.Filter -> copy(filter = VideoFilter.entries[value.toInt().coerceIn(VideoFilter.entries.indices)])
    else -> if (channel.adjustment) {
        copy(adjustments = if (value == channel.neutral) adjustments - channel else adjustments + (channel to value))
    } else channel.effect?.let { copy(strengths = if (value == 0f) strengths - it else strengths + (it to value)) } ?: this
}

internal fun VideoLook.value(channel: EditChannel): Float = when (channel) {
    EditChannel.Opacity -> opacity
    EditChannel.Brightness -> brightness
    EditChannel.Contrast -> contrast
    EditChannel.Saturation -> saturation
    EditChannel.Blur -> blur
    EditChannel.Vignette -> vignette
    EditChannel.Filter -> filter.ordinal.toFloat()
    else -> if (channel.adjustment) adjustments[channel] ?: channel.neutral else strengths[channel.effect] ?: 0f
}

internal fun VideoLook.withoutAdjustments(): VideoLook =
    copy(brightness = 0f, contrast = 1f, saturation = 1f, adjustments = emptyMap(), tones = emptyMap())

internal fun VideoTransform.withValue(channel: EditChannel, value: Float): VideoTransform = when (channel) {
    EditChannel.X -> copy(x = value)
    EditChannel.Y -> copy(y = value)
    EditChannel.Z -> copy(z = value)
    EditChannel.Mirror -> copy(mirrored = value >= .5f)
    EditChannel.PositionX -> copy(positionX = value)
    EditChannel.PositionY -> copy(positionY = value)
    EditChannel.Scale -> copy(scale = value)
    EditChannel.PositionZ -> copy(positionZ = value)
    else -> this
}

internal fun VideoTransform.value(channel: EditChannel): Float = when (channel) {
    EditChannel.X -> x
    EditChannel.Y -> y
    EditChannel.Z -> z
    EditChannel.Mirror -> if (mirrored) 1f else 0f
    EditChannel.PositionX -> positionX
    EditChannel.PositionY -> positionY
    EditChannel.Scale -> scale
    EditChannel.PositionZ -> positionZ
    else -> 0f
}

internal fun VideoLook.at(curves: EditCurves, timeMs: Long): VideoLook =
    curves.entries.fold(this) { look, (channel, keys) -> look.withValue(channel, keys.valueAt(timeMs, channel.stepped)) }

internal fun VideoTransform.at(curves: EditCurves, timeMs: Long): VideoTransform =
    curves.entries.fold(this) { transform, (channel, keys) -> transform.withValue(channel, keys.valueAt(timeMs, channel.stepped)) }

internal fun StickerTransform.at(curves: EditCurves, timeMs: Long) = copy(
    x = curves.value(EditChannel.LayerX, timeMs, x),
    y = curves.value(EditChannel.LayerY, timeMs, y),
    scale = curves.value(EditChannel.LayerScale, timeMs, scale),
    rotation = curves.value(EditChannel.LayerRotation, timeMs, rotation),
    opacity = curves.value(EditChannel.LayerOpacity, timeMs, opacity)
)

internal fun EffectKeyframe.at(curves: EditCurves, timeMs: Long) = copy(
    x = curves.value(EditChannel.TextX, timeMs, x),
    y = curves.value(EditChannel.TextY, timeMs, y),
    scale = curves.value(EditChannel.TextScale, timeMs, scale),
    rotation = curves.value(EditChannel.TextRotation, timeMs, rotation),
    opacity = curves.value(EditChannel.TextOpacity, timeMs, opacity)
)

internal data class LayerRig(val x: Float, val y: Float, val depth: Float, val tiltX: Float, val tiltY: Float, val rotation: Float) {
    fun forMember(linked: Boolean): LayerRig = if (linked) this else Identity

    fun videoTransform() = VideoTransform(
        x = tiltX, y = tiltY, z = rotation, positionX = x * .5f, positionY = y * .5f, positionZ = depth
    )

    companion object {
        val Identity = LayerRig(0f, 0f, 0f, 0f, 0f, 0f)
    }

    fun at(curves: EditCurves, timeMs: Long) = LayerRig(
        curves.value(EditChannel.NullX, timeMs, x), curves.value(EditChannel.NullY, timeMs, y),
        curves.value(EditChannel.NullDepth, timeMs, depth), curves.value(EditChannel.NullTiltX, timeMs, tiltX),
        curves.value(EditChannel.NullTiltY, timeMs, tiltY), curves.value(EditChannel.NullRotation, timeMs, rotation)
    )

    fun vertexTransform(timeIndependent: FloatArray): FloatArray {
        if (tiltX == 0f && tiltY == 0f) return timeIndependent
        // Overlay shaders sample through an inverse 2D transform. Project the tilted plane
        // orthographically before converting coordinates back to the bitmap.
        val x = Math.toRadians(tiltX.toDouble())
        val y = Math.toRadians(tiltY.toDouble())
        val cosX = kotlin.math.cos(x)
        val cosY = kotlin.math.cos(y)
        val inverse = FloatArray(16)
        android.opengl.Matrix.setIdentityM(inverse, 0)
        inverse[0] = (1.0 / cosY).toFloat()
        inverse[4] = (-kotlin.math.sin(x) * kotlin.math.sin(y) / (cosX * cosY)).toFloat()
        inverse[5] = (1.0 / cosX).toFloat()
        return FloatArray(16).also { android.opengl.Matrix.multiplyMM(it, 0, timeIndependent, 0, inverse, 0) }
    }
}
