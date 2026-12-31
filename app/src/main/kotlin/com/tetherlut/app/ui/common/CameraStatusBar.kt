package com.tetherlut.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.camera.CameraHub
import com.tetherlut.app.usb.UsbCameraConnector
import com.tetherlut.ptp.CameraState

/** Thanh trạng thái máy ảnh: chỉ hiện khi có cắm máy ảnh hoặc có lỗi; có nút "Thử lại" khi lỗi. */
@Composable
fun CameraStatusBar(hub: CameraHub, modifier: Modifier = Modifier) {
    val state by hub.state.collectAsState()
    val problem by hub.problem.collectAsState()
    val lastError by hub.lastError.collectAsState()

    val isError = state is CameraState.Error
    // Khi chưa kết nối: lời nhắc "không thấy máy ảnh" là bình thường (không cắm) → không hiện thanh.
    val shownProblem = problem.takeIf { state is CameraState.Disconnected && it != UsbCameraConnector.NOT_FOUND_VI }
    val sticky = lastError.takeIf { !isError }
    if (state is CameraState.Disconnected && shownProblem == null && sticky == null) return

    val problemIsError = shownProblem != null && shownProblem != UsbCameraConnector.PENDING_VI
    val canRetry = isError || sticky != null || problemIsError
    Row(
        modifier
            .fillMaxWidth()
            .background(
                if (isError || problemIsError) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.secondaryContainer,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                statusText(state),
                fontWeight = if (isError) FontWeight.Bold else FontWeight.Normal,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            shownProblem?.let {
                Text(it, color = if (problemIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            sticky?.let { Text(stringResource(R.string.last_error, it), color = MaterialTheme.colorScheme.error) }
        }
        if (canRetry) TextButton(onClick = { hub.retry() }) { Text(stringResource(R.string.btn_retry)) }
    }
}

@Composable
private fun statusText(state: CameraState): String = when (state) {
    is CameraState.Disconnected -> stringResource(R.string.status_label, stringResource(R.string.status_disconnected))
    is CameraState.Connecting -> stringResource(R.string.status_label, stringResource(R.string.status_connecting, state.brand))
    is CameraState.Connected -> stringResource(R.string.status_label, stringResource(R.string.status_connected, state.brand))
    is CameraState.Receiving -> {
        val name = state.fileName
        val detail = if (state.total > 0) {
            val pct = (state.done * 100 / state.total).toInt().coerceIn(0, 100)
            if (name != null) stringResource(R.string.status_receiving_named, name, pct)
            else stringResource(R.string.status_receiving_pct, pct)
        } else {
            stringResource(R.string.status_receiving)
        }
        stringResource(R.string.status_label, detail)
    }
    is CameraState.Error -> stringResource(R.string.status_error, state.messageVi)
}
