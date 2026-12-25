package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.media.LookFilterPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class RenderStudioTab(val label: String, val enLabel: String, val icon: ImageVector) {
    RATIO("အချိုး", "Ratio", Icons.Rounded.AspectRatio),
    SIZE("အရွယ်", "Size", Icons.Rounded.PhotoSizeSelectLarge),
    MOVE("ရွှေ့", "Move", Icons.Rounded.OpenWith),
    ZOOM("ချဲ့", "Zoom", Icons.Rounded.ZoomIn),
    FILL("နောက်ခံ", "Fill", Icons.Rounded.BlurOn),
    MIRROR("မှန်ပြန်", "Mirror", Icons.Rounded.Flip),
    LOOK("အရောင်", "Look", Icons.Rounded.AutoFixHigh),
    OVERLAY("ပုံ/စာ", "Overlay", Icons.Rounded.Layers),
    MUSIC("တေးဂီတ", "Music", Icons.Rounded.MusicNote),
    EXTRAS("အခြား", "Extras", Icons.Rounded.Tune),
}

val STUDIO_COLOR_SWATCHES: List<Long> = listOf(
    0xFFFFFFFFL, // White
    0xFFFFD54FL, // Warm Yellow
    0xFFFF7043L, // Ember Coral
    0xFFFF2D2DL, // Vivid Red
    0xFF4FC3F7L, // Sky Cyan
    0xFF2979FFL, // Vivid Blue
    0xFF81C784L, // Mint Green
    0xFFCE93D8L, // Soft Purple
    0xFFFF8A80L, // Rose Red
    0xFF000000L, // Black
    0xFF212121L, // Charcoal
)

/**
 * Builds a Compose [ColorMatrix] matching the GLSL color look pipeline in `GlPartRenderer`
 * so the live filter grid & preview match the rendered MP4 output.
 */
fun buildLookColorMatrix(hueDegrees: Float, filter: LookFilterPreset): ColorMatrix {
    val satMatrix = ColorMatrix().apply { setToSaturation(filter.saturation) }

    val c = filter.contrast
    val b = filter.brightness * 255f
    val translate = (1f - c) * 127.5f + b
    val gradeMatrix = ColorMatrix(
        floatArrayOf(
            c * filter.tintR, 0f, 0f, 0f, translate,
            0f, c * filter.tintG, 0f, 0f, translate,
            0f, 0f, c * filter.tintB, 0f, translate,
            0f, 0f, 0f, 1f, 0f,
        )
    )
    val result = ColorMatrix()
    result.timesAssign(gradeMatrix)
    result.timesAssign(satMatrix)

    if (kotlin.math.abs(hueDegrees) > 0.5f) {
        val rad = hueDegrees * (PI.toFloat() / 180f)
        val cosVal = cos(rad)
        val sinVal = sin(rad)
        val lumR = 0.213f
        val lumG = 0.715f
        val lumB = 0.072f
        val hueMatrix = ColorMatrix(
            floatArrayOf(
                lumR + cosVal * (1 - lumR) + sinVal * (-lumR),
                lumG + cosVal * (-lumG) + sinVal * (-lumG),
                lumB + cosVal * (-lumB) + sinVal * (1 - lumB),
                0f, 0f,
                lumR + cosVal * (-lumR) + sinVal * (0.143f),
                lumG + cosVal * (1 - lumG) + sinVal * (0.140f),
                lumB + cosVal * (-lumB) + sinVal * (-0.283f),
                0f, 0f,
                lumR + cosVal * (-lumR) + sinVal * (-(1 - lumR)),
                lumG + cosVal * (-lumG) + sinVal * (lumG),
                lumB + cosVal * (1 - lumB) + sinVal * (lumB),
                0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        result.timesAssign(hueMatrix)
    }
    return result
}
