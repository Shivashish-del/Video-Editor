package com.framevideoeditor

internal enum class BlendGroup(val label: String) {
    Darken("Darken"), Lighten("Lighten"), Contrast("Contrast"),
    Difference("Difference"), Color("Color"), Mask("Mask")
}

internal enum class LayerBlend(val id: Int, val label: String, val group: BlendGroup? = null) {
    Normal(0, "Normal"),
    Darken(1, "Darken", BlendGroup.Darken),
    Multiply(2, "Multiply", BlendGroup.Darken),
    ColorBurn(3, "Color Burn", BlendGroup.Darken),
    Lighten(4, "Lighten", BlendGroup.Lighten),
    Screen(5, "Screen", BlendGroup.Lighten),
    Add(6, "Add", BlendGroup.Lighten),
    ColorDodge(7, "Color Dodge", BlendGroup.Lighten),
    Overlay(8, "Overlay", BlendGroup.Contrast),
    SoftLight(9, "Soft Light", BlendGroup.Contrast),
    HardLight(10, "Hard Light", BlendGroup.Contrast),
    Difference(11, "Difference", BlendGroup.Difference),
    Exclusion(12, "Exclusion", BlendGroup.Difference),
    Subtract(13, "Subtract", BlendGroup.Difference),
    Hue(14, "Hue", BlendGroup.Color),
    Saturation(15, "Saturation", BlendGroup.Color),
    Color(16, "Color", BlendGroup.Color),
    Luminosity(17, "Luminosity", BlendGroup.Color),
    AlphaMask(18, "Alpha Mask", BlendGroup.Mask),
    InvertedAlpha(19, "Inverted Alpha", BlendGroup.Mask);

    companion object {
        fun fromSaved(name: String) = entries.firstOrNull { it.name == name } ?: Normal
    }
}
