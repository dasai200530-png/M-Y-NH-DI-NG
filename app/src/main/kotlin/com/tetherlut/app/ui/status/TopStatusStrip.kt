package com.tetherlut.app.ui.status

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.NetworkCell
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SignalWifiOff
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ai.NetKind

/**
 * Thanh trạng thái trên cùng, luôn hiện ở các màn chính: máy ảnh, ảnh chờ Lưu, mạng, Drive.
 * Khi mất kết nối máy ảnh có dòng cảnh báo đỏ và nút xem cách cắm OTG.
 */
@Composable
fun TopStatusStrip(app: TetherApp, modifier: Modifier = Modifier) {
    val hub = app.camera
    val state by hub.state.collectAsState()
    val problem by hub.problem.collectAsState()
    val lastError by hub.lastError.collectAsState()
    val wasConnected by hub.wasConnected.collectAsState()
    val sessions by app.repository.sessions.collectAsState()
    val activeId by app.repository.activeId.collectAsState()
    val online by app.network.online.collectAsState()
    val kind by app.network.kind.collectAsState()
    val drive by app.driveSync.status.collectAsState()
    val signedIn by app.driveAuth.signedIn.collectAsState()

    val cam = StatusStripLogic.camera(state, problem, lastError, wasConnected)
    val pending = StatusStripLogic.pendingPhotos(sessions.firstOrNull { it.id == activeId })
    val net = StatusStripLogic.network(online, kind)
    val driveChip = StatusStripLogic.drive(drive, signedIn)
    var showGuide by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusPill(Icons.Filled.PhotoCamera, cam.label, cam.tone) { showGuide = true }
            StatusPill(Icons.Filled.PhotoLibrary, "$pending chờ", if (pending > 0) Tone.WARN else Tone.IDLE)
            val netIcon = when (kind) {
                NetKind.NONE -> Icons.Filled.SignalWifiOff
                NetKind.CELL -> Icons.Filled.NetworkCell
                else -> Icons.Filled.Wifi
            }
            StatusPill(netIcon, net.label, net.tone)
            driveChip?.let { StatusPill(Icons.Filled.CloudUpload, it.label, it.tone) }
        }
        cam.alert?.let { alert ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    alert,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { showGuide = true }) { Text("Cách cắm") }
                if (cam.canRetry) TextButton(onClick = { hub.retry() }) { Text("Thử lại") }
            }
        }
    }

    if (showGuide) {
        AlertDialog(
            onDismissRequest = { showGuide = false },
            icon = { Icon(Icons.Filled.Usb, null) },
            title = { Text("Cắm máy ảnh qua OTG") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cam.alert?.let { Text(it, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold) }
                    OTG_STEPS.forEachIndexed { i, step -> Text("${i + 1}. $step") }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGuide = false; hub.retry() }) { Text("Thử lại") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showGuide = false
                    if (wasConnected && state is com.tetherlut.ptp.CameraState.Disconnected) hub.dismissUnplugged()
                }) { Text(if (wasConnected) "Đã rút có chủ ý" else "Đóng") }
            },
        )
    }
}

private val OTG_STEPS = listOf(
    "Cắm đầu OTG vào điện thoại trước, rồi mới cắm cáp máy ảnh vào đầu OTG.",
    "Bật máy ảnh. Trong menu USB của máy chọn PC Remote, PTP hoặc Kết nối máy tính (tùy hãng).",
    "Oppo, Realme: Cài đặt → Cài đặt bổ sung → bật Kết nối OTG. Máy tự tắt OTG sau một lúc không dùng.",
    "Khi điện thoại hỏi quyền dùng USB, chọn Cho phép (tick Luôn mở cho thiết bị này).",
    "Vẫn không nhận: rút ra cắm lại, thử cáp khác, rồi bấm Thử lại.",
)

@Composable
private fun StatusPill(icon: ImageVector, label: String, tone: Tone, onClick: (() -> Unit)? = null) {
    val color = toneColor(tone)
    Row(
        Modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(color.copy(alpha = 0.14f))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
private fun toneColor(tone: Tone): Color = when (tone) {
    Tone.OK -> Color(0xFF4CD964)
    Tone.BUSY -> MaterialTheme.colorScheme.primary
    Tone.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.WARN -> Color(0xFFFFB020)
    Tone.ERROR -> MaterialTheme.colorScheme.error
}
