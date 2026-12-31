package com.tetherlut.app.ui.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tetherlut.edit.Adjust
import kotlin.math.roundToInt

/**
 * Một thanh chỉnh: nhãn (đậm khi bậc đang sửa đặt mục này), giá trị, thanh kéo.
 * Kéo → [onChange] (chỉ xem trước); thả tay → [onChangeFinished] (ghi một lần); chạm 2 lần → [onReset].
 * [onPress]/[onTap] báo chạm xuống / nhả một lần chạm đứng yên (xem [detectSliderTaps]).
 * `enabled = false`: thanh bị khóa (mờ, không báo thao tác nào).
 */
@Composable
fun AdjustSlider(
    adjust: Adjust,
    value: Float,
    overridden: Boolean,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
    onPress: () -> Unit,
    onTap: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    labelExtra: (@Composable () -> Unit)? = null,
) {
    val press by rememberUpdatedState(onPress)
    val tap by rememberUpdatedState(onTap)
    val reset by rememberUpdatedState(onReset)
    val active by rememberUpdatedState(enabled)
    val textColor = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .pointerInput(Unit) {
                detectSliderTaps(
                    onPress = { if (active) press() },
                    onTap = { if (active) tap() },
                    onDoubleTap = { if (active) reset() },
                )
            },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                adjust.labelVi,
                color = textColor,
                fontWeight = if (overridden) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyMedium,
                modifier = if (labelExtra == null) Modifier.weight(1f) else Modifier,
            )
            if (labelExtra != null) {
                Spacer(Modifier.width(8.dp))
                labelExtra()
                Spacer(Modifier.weight(1f))
            }
            Text(
                value.roundToInt().toString(),
                color = textColor,
                fontWeight = if (overridden) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Slider(
            value = value.coerceIn(adjust.min, adjust.max),
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = adjust.min..adjust.max,
            enabled = enabled,
        )
    }
}

/**
 * Nghe ở pass Initial (trước Slider bên trong, vốn đổi giá trị khi nhả một lần chạm ở pass Main):
 * chạm xuống → [onPress]; nhả một lần chạm đứng yên → [onTap] (trước khi Slider báo giá trị);
 * lần nhả thứ hai của chạm 2 lần → consume lần nhả (Slider coi như bị hủy: không đổi giá trị, không
 * `onValueChangeFinished`) rồi [onDoubleTap]. Thứ tự này là thứ tự [SliderEdits] mong đợi.
 */
internal suspend fun PointerInputScope.detectSliderTaps(onPress: () -> Unit, onTap: () -> Unit, onDoubleTap: () -> Unit) {
    var lastTapUp = 0L
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        onPress()
        val up = waitForUpOrCancellation(PointerEventPass.Initial)
        if (up == null || up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis ||
            (up.position - down.position).getDistance() >= viewConfiguration.touchSlop
        ) {
            lastTapUp = 0L
        } else if (lastTapUp != 0L && down.uptimeMillis - lastTapUp < viewConfiguration.doubleTapTimeoutMillis) {
            lastTapUp = 0L
            up.consume()
            onDoubleTap()
        } else {
            lastTapUp = up.uptimeMillis
            onTap()
        }
    }
}

