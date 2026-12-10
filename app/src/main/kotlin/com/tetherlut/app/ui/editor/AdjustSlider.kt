package com.tetherlut.app.ui.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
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
 */
@Composable
fun AdjustSlider(
    adjust: Adjust,
    value: Float,
    overridden: Boolean,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reset by rememberUpdatedState(onReset)
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).pointerInput(Unit) { detectDoubleTapPassive { reset() } }) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                adjust.labelVi,
                fontWeight = if (overridden) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                value.roundToInt().toString(),
                fontWeight = if (overridden) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Slider(
            value = value.coerceIn(adjust.min, adjust.max),
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = adjust.min..adjust.max,
        )
    }
}

/**
 * Nhận chạm 2 lần mà không lấy mất sự kiện của Slider bên trong (nghe ở pass Initial, không consume).
 * Lần chạm thứ hai được nhận trước khi Slider xử lý nhả tay, nên `onDoubleTap` chạy trước `onValueChangeFinished`.
 */
internal suspend fun PointerInputScope.detectDoubleTapPassive(onDoubleTap: () -> Unit) {
    var lastTapUp = 0L
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val up = waitForUpOrCancellation(PointerEventPass.Initial)
        if (up == null || up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis ||
            (up.position - down.position).getDistance() >= viewConfiguration.touchSlop
        ) {
            lastTapUp = 0L
        } else if (lastTapUp != 0L && down.uptimeMillis - lastTapUp < viewConfiguration.doubleTapTimeoutMillis) {
            lastTapUp = 0L
            onDoubleTap()
        } else {
            lastTapUp = up.uptimeMillis
        }
    }
}

