package com.tetherlut.app.ui.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BlurCircular
import androidx.compose.material.icons.filled.BlurLinear
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brightness3
import androidx.compose.material.icons.filled.Brightness7
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.ChangeHistory
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Details
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FilterBAndW
import androidx.compose.material.icons.filled.FilterDrama
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.HdrStrong
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SentimentVerySatisfied
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.Vignette
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.filled.Woman
import androidx.compose.ui.graphics.vector.ImageVector
import com.tetherlut.edit.Adjust

/** Icon của một mục chỉnh trong hàng công cụ. */
val Adjust.icon: ImageVector
    get() = when (this) {
        Adjust.LUT_STRENGTH -> Icons.Filled.Palette
        Adjust.EXPOSURE -> Icons.Filled.Exposure
        Adjust.CONTRAST -> Icons.Filled.Contrast
        Adjust.HIGHLIGHTS -> Icons.Filled.LightMode
        Adjust.SHADOWS -> Icons.Filled.DarkMode
        Adjust.TEMPERATURE -> Icons.Filled.Thermostat
        Adjust.TINT -> Icons.Filled.InvertColors
        Adjust.SATURATION -> Icons.Filled.Opacity
        Adjust.VIBRANCE -> Icons.Filled.ColorLens
        Adjust.SHARPNESS -> Icons.Filled.ChangeHistory
        Adjust.NOISE_REDUCTION -> Icons.Filled.BlurLinear
        Adjust.SKIN_SMOOTH -> Icons.Filled.BlurOn
        Adjust.SKIN_EVEN -> Icons.Filled.Texture
        Adjust.SKIN_WHITEN -> Icons.Filled.WbSunny
        Adjust.FACE_SLIM -> Icons.Filled.Face
        Adjust.CHIN_V -> Icons.Filled.Details
        Adjust.EYE_ENLARGE -> Icons.Filled.Visibility
        Adjust.NOSE_SLIM -> Icons.Filled.Air
        Adjust.BODY_SLIM -> Icons.Filled.AccessibilityNew
        Adjust.WAIST_SLIM -> Icons.Filled.Woman
        Adjust.ARM_SLIM -> Icons.Filled.FitnessCenter
        Adjust.LEG_LENGTHEN -> Icons.Filled.Height
        Adjust.CLOTHES_SMOOTH -> Icons.Filled.Checkroom
        Adjust.TEETH_WHITEN -> Icons.Filled.SentimentVerySatisfied
        Adjust.EYE_BRIGHTEN -> Icons.Filled.Flare
        Adjust.GRAIN -> Icons.Filled.Grain
        Adjust.VIGNETTE -> Icons.Filled.Vignette
        Adjust.LIGHT_LEAK -> Icons.Filled.FlashOn
        Adjust.BG_BLUR -> Icons.Filled.BlurCircular
        Adjust.BLOOM -> Icons.Filled.WbTwilight
        Adjust.HALATION -> Icons.Filled.BrightnessHigh
        Adjust.BW -> Icons.Filled.FilterBAndW
        Adjust.BW_TONE -> Icons.Filled.Tonality
        Adjust.SPLIT_AMOUNT -> Icons.Filled.Gradient
        Adjust.SPLIT_SHADOW_HUE -> Icons.Filled.Brightness3
        Adjust.SPLIT_HIGHLIGHT_HUE -> Icons.Filled.Brightness7
        Adjust.CLARITY -> Icons.Filled.HdrStrong
        Adjust.DEHAZE -> Icons.Filled.FilterDrama
        else -> when { // HSL: ba mục của mỗi dải màu
            name.endsWith("_HUE") -> Icons.Filled.ColorLens
            name.endsWith("_SAT") -> Icons.Filled.Opacity
            else -> Icons.Filled.LightMode
        }
    }

/** Nhãn dưới icon, tối đa khoảng 11 chữ cái để nằm gọn một dòng. */
val Adjust.shortVi: String
    get() = when (this) {
        Adjust.TEMPERATURE -> "Nhiệt độ"
        Adjust.SATURATION -> "Bão hòa"
        Adjust.BW_TONE -> "Tông xám"
        Adjust.SPLIT_SHADOW_HUE -> "Màu tối"
        Adjust.SPLIT_HIGHLIGHT_HUE -> "Màu sáng"
        else -> labelVi.substringAfter(" · ")
    }

val BrushTool.icon: ImageVector
    get() = when (this) {
        BrushTool.PUSH -> Icons.Filled.PanTool
        BrushTool.RESTORE -> Icons.Filled.Restore
        BrushTool.HEAL -> Icons.Filled.Healing
        BrushTool.ERASE -> Icons.Filled.AutoFixHigh
    }

val BrushTool.shortVi: String
    get() = when (this) {
        BrushTool.PUSH -> "Cọ đẩy"
        BrushTool.RESTORE -> "Khôi phục"
        BrushTool.HEAL -> "Chấm mụn"
        BrushTool.ERASE -> "Xóa vật"
    }
