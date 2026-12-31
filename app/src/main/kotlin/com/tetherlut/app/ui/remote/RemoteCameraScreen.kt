package com.tetherlut.app.ui.remote

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.app.ui.share.QrBitmap
import com.tetherlut.edit.qr.QrEncoder
import com.tetherlut.edit.remote.CamStatus
import com.tetherlut.edit.remote.RemoteCode
import com.tetherlut.edit.remote.RemoteMsg
import com.tetherlut.edit.remote.RemotePair
import com.tetherlut.edit.remote.ShotKind

/** Điện thoại đặt trên tripod. */
@Composable
fun RemoteCameraScreen(onBack: () -> Unit) {
    val optional = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    WithPermission(Manifest.permission.CAMERA, optional, "Máy quay cần quyền Camera để chụp, và Micro để quay có tiếng.") {
        CameraPhone(onBack)
    }
}

/** Máy ảnh cắm cáp vào điện thoại này; không cần quyền Camera vì không dùng camera điện thoại. */
@Composable
fun TetheredCameraScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    CameraPhone(onBack, viewModel { RemoteCameraViewModel(app, tethered = true) })
}

@Composable
private fun CameraPhone(onBack: () -> Unit, vm: RemoteCameraViewModel = viewModel()) {
    KeepAwake()
    val context = LocalContext.current
    val activity = remember(context) { generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) vm.start()
            // Xoay màn hình cũng dừng Activity, nhưng camera phải chạy tiếp (đang quay thì không đứt).
            if (e == Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations != true) vm.stop()
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    val host by vm.host.collectAsState()
    val status by vm.status.collectAsState()
    val frame by vm.frame.collectAsState()
    val shots by vm.shots.collectAsState()
    var dark by rememberSaveable { mutableStateOf(false) }
    var showCode by rememberSaveable { mutableStateOf(true) }
    var turns by rememberSaveable { mutableStateOf(0) }
    val peer = host.peer
    LaunchedEffect(peer != null) { if (peer != null) showCode = false }

    CameraPhoneLayout(
        CameraPhoneUi(status, peer, host.pair, shots, showCode),
        CameraPhoneActions(
            back = onBack,
            press = vm::press,
            dim = { dark = true },
            toggleCode = { showCode = !showCode },
            turn = { turns = (turns + 1) % 4 },
        ),
    ) { m -> LiveView(frame, grid = false, modifier = m, turns = turns, ownFocus = status.external) { x, y -> vm.press(RemoteMsg.Focus(x, y)) } }

    if (dark) DarkCover(activity, status) { dark = false }
}

/** Màn hình đen để đỡ tốn pin và đỡ chói khi quay lâu; camera vẫn chạy. Chạm để sáng lại. */
@Composable
private fun DarkCover(activity: Activity?, status: CamStatus, onWake: () -> Unit) {
    DisposableEffect(activity) {
        fun brightness(v: Float) = activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v } }
        brightness(0.01f)
        onDispose { brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
    BackHandler(onBack = onWake)
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onWake),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (status.recording) "Đang quay ${RemoteText.clock(status.recordedMs)}" else "Chạm để sáng lại",
            color = Color(0xFF6A6A6A),
        )
    }
}

data class CameraPhoneUi(
    val status: CamStatus,
    val peer: String?,
    val pair: RemotePair?,
    val shots: Int,
    val showCode: Boolean,
)

class CameraPhoneActions(
    val back: () -> Unit = {},
    val press: (RemoteMsg) -> Unit = {},
    val dim: () -> Unit = {},
    val toggleCode: () -> Unit = {},
    val turn: () -> Unit = {},
)

@Composable
fun CameraPhoneLayout(ui: CameraPhoneUi, actions: CameraPhoneActions, live: @Composable (Modifier) -> Unit) = BlackScreen {
    val s = ui.status
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) { Stage(ui, actions, live) }
                Column(
                    Modifier.fillMaxHeight().padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) { Buttons(s, actions) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { Stage(ui, actions, live) }
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) { Buttons(s, actions) }
            }
        }
    }
}

@Composable
private fun Buttons(s: CamStatus, actions: CameraPhoneActions) {
    val idle = s.ready && !s.busy && !s.recording && s.countdown == 0
    if (s.external) RoundIcon(Icons.AutoMirrored.Filled.RotateRight, "Xoay khung hình", actions.turn)
    else RoundIcon(Icons.Filled.Cameraswitch, "Đổi camera trước sau", { actions.press(RemoteMsg.Flip) }, enabled = idle && s.canFlip)
    ShutterButton(
        s, s.ready && !s.busy,
        onShoot = { actions.press(RemoteMsg.Shutter()) },
        onStop = { actions.press(RemoteMsg.Stop) },
    )
    val other = if (s.mode == ShotKind.PHOTO) ShotKind.VIDEO else ShotKind.PHOTO
    ModeButton(s.mode, idle) { actions.press(RemoteMsg.SetMode(other)) }
}

/** Một nút đổi qua lại Ảnh / Video, vừa bề ngang của cột nút khi máy nằm ngang. */
@Composable
private fun ModeButton(mode: ShotKind, enabled: Boolean, onClick: () -> Unit) {
    Text(
        if (mode == ShotKind.PHOTO) "Ảnh" else "Video",
        color = Color.White,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .widthIn(min = 64.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
    )
}

@Composable
private fun Stage(ui: CameraPhoneUi, actions: CameraPhoneActions, live: @Composable (Modifier) -> Unit) {
    val s = ui.status
    Box(Modifier.fillMaxSize()) {
        live(Modifier.fillMaxSize())
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại", actions.back)
            Box(Modifier.weight(1f)) {
                when {
                    s.recording -> Pill(RemoteText.clock(s.recordedMs), dot = RecRed)
                    ui.peer != null -> Pill("Đã nối ${ui.peer}", dot = Color(0xFF4CAF50))
                    else -> Pill("Chờ máy điều khiển", dot = Color(0xFFFFB300))
                }
            }
            RoundIcon(Icons.Filled.Brightness2, "Tối màn hình", actions.dim)
            RoundIcon(if (ui.showCode) Icons.Filled.Close else Icons.Filled.QrCode2, if (ui.showCode) "Ẩn mã" else "Mã ghép", actions.toggleCode)
        }
        Countdown(s.countdown, 160, Modifier.align(Alignment.Center))
        if (ui.showCode && s.countdown == 0 && !s.recording) PairCard(ui.pair, Modifier.align(Alignment.Center).padding(top = 64.dp))
        Column(
            Modifier.align(Alignment.BottomCenter).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            s.note?.let { Note(it) }
            if (ui.shots > 0) Pill("Đã lưu ${ui.shots}")
        }
    }
}

/** Mã để máy cầm tay quét; địa chỉ và mã chữ để gõ tay khi camera máy kia không quét được. Máy nằm ngang thì xếp ngang. */
@Composable
private fun PairCard(pair: RemotePair?, modifier: Modifier) = BoxWithConstraints(modifier.padding(12.dp)) {
    val card = Modifier.clip(MaterialTheme.shapes.large).background(Color(0xF2121212)).padding(18.dp)
    if (pair == null) {
        Column(card, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Chưa có Wi-Fi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Nối Wi-Fi, hoặc bật Điểm phát sóng trên máy này rồi cho máy kia nối vào. Mã sẽ tự hiện.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return@BoxWithConstraints
    }
    val qr: Bitmap? = remember(pair) { runCatching { QrBitmap.render(QrEncoder.encode(pair.qrText()), 640) }.getOrNull() }
    val image: @Composable () -> Unit = {
        qr?.let { Image(it.asImageBitmap(), "Mã QR ghép máy", Modifier.size(200.dp), filterQuality = FilterQuality.None) }
    }
    val title: @Composable () -> Unit = {
        Text("Quét bằng máy điều khiển", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
    val typed: @Composable () -> Unit = {
        Text("Hoặc gõ: ${pair.host}:${pair.port}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(RemoteCode.pretty(pair.code), fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
    }
    if (maxWidth > maxHeight) {
        Row(card, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            image()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                title()
                typed()
            }
        }
    } else {
        Column(
            card.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            title()
            image()
            typed()
        }
    }
}
