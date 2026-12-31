package com.tetherlut.app.ui.remote

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Timer10
import androidx.compose.material.icons.filled.Timer3
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.app.TetherApp
import com.tetherlut.app.remote.CameraEvents
import com.tetherlut.app.remote.CameraUse
import com.tetherlut.app.remote.LiveCamera
import com.tetherlut.app.ui.common.ButtonIcon
import com.tetherlut.edit.qr.QrReader
import com.tetherlut.edit.remote.CamStatus
import com.tetherlut.edit.remote.RemoteMsg
import com.tetherlut.edit.remote.RemotePair
import com.tetherlut.edit.remote.ShotKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Điện thoại cầm tay: ghép với máy quay rồi điều khiển. */
@Composable
fun RemoteControlScreen(onBack: () -> Unit, vm: RemoteControlViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    when (val s = state) {
        is ControlState.Pairing -> PairScreen(s.problem, onBack, vm::connect, vm::badCode)
        ControlState.Connecting -> Connecting(vm::leave)
        is ControlState.Paired -> Controls(s, vm, onBack)
    }
}

@Composable
private fun Connecting(onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator()
        Text("Đang nối với máy quay…")
        TextButton(onClick = onCancel) { Text("Thôi") }
    }
}

// --- Ghép máy ---

@Composable
private fun PairScreen(problem: String?, onBack: () -> Unit, onPair: (RemotePair) -> Unit, onBadCode: () -> Unit) {
    var typing by rememberSaveable { mutableStateOf(false) }
    PairLayout(problem, typing, { typing = it }, onBack, onPair) { m ->
        WithPermission(Manifest.permission.CAMERA, emptyList(), "Cần quyền Camera để quét mã trên máy quay. Hoặc bấm Gõ mã.") {
            Scanner(m, onPair, onBadCode)
        }
    }
}

@Composable
fun PairLayout(
    problem: String?,
    typing: Boolean,
    onTyping: (Boolean) -> Unit,
    onBack: () -> Unit,
    onPair: (RemotePair) -> Unit,
    scanner: @Composable (Modifier) -> Unit,
) = BlackScreen {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại", onBack)
            Text("Ghép với máy quay", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
        problem?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(12.dp),
            )
        }
        if (typing) {
            TypeCode(Modifier.weight(1f), onPair)
        } else {
            Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp).clip(MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
                scanner(Modifier.fillMaxSize())
            }
            Text(
                "Máy kia: mở TetherLUT › Hai điện thoại › Máy quay hoặc Máy ảnh Sony, rồi đưa mã QR vào khung.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        TextButton(onClick = { onTyping(!typing) }, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp)) {
            Text(if (typing) "Quét mã QR" else "Gõ mã")
        }
    }
}

@Composable
private fun TypeCode(modifier: Modifier, onPair: (RemotePair) -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val pair = RemotePair.typed(address, code)
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            address, { address = it }, Modifier.fillMaxWidth(),
            label = { Text("Địa chỉ trên máy quay") },
            placeholder = { Text("192.168.43.1:8790") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            code, { code = it }, Modifier.fillMaxWidth(),
            label = { Text("Mã 8 ký tự") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        Button(onClick = { pair?.let(onPair) }, enabled = pair != null, modifier = Modifier.fillMaxWidth()) { Text("Nối") }
    }
}

/** Camera của máy này chỉ để đọc mã QR. */
@Composable
private fun Scanner(modifier: Modifier, onPair: (RemotePair) -> Unit, onBadCode: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TetherApp
    val owner = LocalLifecycleOwner.current
    var frame by remember { mutableStateOf<Bitmap?>(null) }
    val found by rememberUpdatedState(onPair)
    val bad by rememberUpdatedState(onBadCode)
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(owner) {
        val camera = LiveCamera(
            app, CameraUse.SCAN,
            object : CameraEvents {
                private var done = false

                override fun onFrame(frame: Bitmap) {
                    view.post { frame.let { f -> setFrame(f) } }
                    if (done) return
                    val px = IntArray(frame.width * frame.height)
                    frame.getPixels(px, 0, frame.width, 0, 0, frame.width, frame.height)
                    val text = QrReader.decode(px, frame.width, frame.height) ?: return
                    val pair = RemotePair.parse(text)
                    if (pair != null) done = true
                    view.post { if (pair != null) found(pair) else bad() }
                }

                private fun setFrame(f: Bitmap) {
                    frame = f
                }

                override fun onProblem(textVi: String) = app.showMessage(textVi)
            },
            app::log,
        )
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) camera.start()
            if (e == Lifecycle.Event.ON_STOP) camera.stop()
        }
        owner.lifecycle.addObserver(o)
        onDispose {
            owner.lifecycle.removeObserver(o)
            camera.close()
        }
    }
    LiveView(frame, grid = false, modifier = modifier)
}

// --- Điều khiển ---

@Composable
private fun Controls(paired: ControlState.Paired, vm: RemoteControlViewModel, onBack: () -> Unit) {
    KeepAwake()
    val status by vm.status.collectAsState()
    val frame by vm.frame.collectAsState()
    val shots by vm.shots.collectAsState()
    val saves by vm.saves.collectAsState()
    var timer by rememberSaveable { mutableStateOf(3) }
    var grid by rememberSaveable { mutableStateOf(true) }
    var turns by rememberSaveable { mutableStateOf(0) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    val open = shots.firstOrNull { it.info.id == viewing }
    if (open != null) {
        BackHandler { viewing = null }
        ShotLayout(
            shots.map { ShotUi(it.info.id, it.info.kind, it.info.bytes, it.info.durationMs, saves[it.info.id], it.info.onCard) }, open.info.id,
            onPick = { viewing = it },
            onBack = { viewing = null },
            onSave = { vm.fetch(open.info.id) },
            thumb = { id, m -> ShotImage(shots.firstOrNull { it.info.id == id }?.preview, 160, ContentScale.Crop, m) },
        ) { m -> ZoomBox(open.info.id, m) { ShotImage(open.preview, 2048, ContentScale.Fit, Modifier.fillMaxSize()) } }
        return
    }
    BackHandler(onBack = onBack)
    ControlLayout(
        ControlUi(paired.peer, paired.online, status, timer, grid, shots.firstOrNull()?.info?.id, shots.size),
        ControlActions(
            back = onBack,
            send = vm::send,
            timer = { timer = it },
            grid = { grid = !grid },
            openShot = { viewing = shots.firstOrNull()?.info?.id },
            turn = { turns = (turns + 1) % 4 },
        ),
        live = { m -> LiveView(frame, grid, m, if (status.external) turns else 0, status.external) { x, y -> vm.send(RemoteMsg.Focus(x, y)) } },
        thumb = { m -> ShotImage(shots.firstOrNull()?.preview, 200, ContentScale.Crop, m) },
    )
}

data class ControlUi(
    val peer: String,
    val online: Boolean,
    val status: CamStatus,
    val timerS: Int,
    val grid: Boolean,
    val lastShot: String?,
    val shotCount: Int,
)

class ControlActions(
    val back: () -> Unit = {},
    val send: (RemoteMsg) -> Unit = {},
    val timer: (Int) -> Unit = {},
    val grid: () -> Unit = {},
    val openShot: () -> Unit = {},
    val turn: () -> Unit = {},
)

/** Các mức hẹn giờ, bấm để đổi vòng. */
internal val TIMERS = listOf(0, 3, 10)

@Composable
fun ControlLayout(
    ui: ControlUi,
    actions: ControlActions,
    live: @Composable (Modifier) -> Unit,
    thumb: @Composable (Modifier) -> Unit,
) = BlackScreen {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) { LiveStage(ui, actions, live) }
                Column(
                    Modifier.fillMaxHeight().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    ModeTabs(ui.status.mode, ui.idle, { actions.send(RemoteMsg.SetMode(it)) })
                    Flip(ui, actions)
                    Shutter(ui, actions)
                    LastShot(ui, actions, thumb)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth()) { LiveStage(ui, actions, live) }
                ModeTabs(ui.status.mode, ui.idle, { actions.send(RemoteMsg.SetMode(it)) }, Modifier.padding(top = 10.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LastShot(ui, actions, thumb)
                    Shutter(ui, actions)
                    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) { Flip(ui, actions) }
                }
            }
        }
    }
}

private val ControlUi.live get() = online && status.ready
private val ControlUi.idle get() = live && !status.busy && !status.recording && status.countdown == 0

@Composable
private fun Shutter(ui: ControlUi, actions: ControlActions) = ShutterButton(
    ui.status, ui.live && !ui.status.busy,
    onShoot = { actions.send(RemoteMsg.Shutter(ui.timerS)) },
    onStop = { actions.send(RemoteMsg.Stop) },
)

@Composable
private fun Flip(ui: ControlUi, actions: ControlActions) = if (ui.status.external) {
    RoundIcon(Icons.AutoMirrored.Filled.RotateRight, "Xoay khung hình", actions.turn)
} else {
    RoundIcon(
        Icons.Filled.Cameraswitch, "Đổi camera trước sau", { actions.send(RemoteMsg.Flip) }, enabled = ui.idle && ui.status.canFlip,
    )
}

/** Ảnh vừa chụp: hiện ngay, chạm để xem to. */
@Composable
private fun LastShot(ui: ControlUi, actions: ControlActions, thumb: @Composable (Modifier) -> Unit) {
    Box(
        Modifier
            .size(64.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = ui.lastShot != null, role = Role.Button, onClick = actions.openShot)
            .semantics { contentDescription = "Xem ảnh vừa chụp" },
        contentAlignment = Alignment.Center,
    ) {
        if (ui.lastShot == null) {
            Icon(Icons.Filled.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            thumb(Modifier.fillMaxSize())
            Text(
                "${ui.shotCount}",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomEnd).background(Overlay).padding(horizontal = 5.dp),
            )
        }
    }
}

@Composable
private fun LiveStage(ui: ControlUi, actions: ControlActions, live: @Composable (Modifier) -> Unit) {
    val s = ui.status
    Box(Modifier.fillMaxSize()) {
        live(Modifier.fillMaxSize())
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại", actions.back)
            Spacer(Modifier.weight(1f))
            if (s.hasTorch) {
                RoundIcon(
                    if (s.torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, "Đèn máy quay",
                    { actions.send(RemoteMsg.Torch(!s.torch)) }, on = s.torch, enabled = ui.live,
                )
            }
            RoundIcon(Icons.Filled.GridOn, "Lưới", actions.grid, on = ui.grid)
            RoundIcon(
                when (ui.timerS) {
                    3 -> Icons.Filled.Timer3
                    10 -> Icons.Filled.Timer10
                    else -> Icons.Filled.Timer
                },
                if (ui.timerS == 0) "Hẹn giờ: tắt" else "Hẹn giờ ${ui.timerS} giây",
                { actions.timer(TIMERS[(TIMERS.indexOf(ui.timerS) + 1) % TIMERS.size]) },
                on = ui.timerS > 0,
            )
        }
        // Hàng riêng dưới các nút: tên máy và câu báo mất mạng không bị cắt trên màn hình hẹp.
        Box(Modifier.align(Alignment.TopCenter).padding(top = 64.dp, start = 12.dp, end = 12.dp)) {
            when {
                !ui.online -> Pill("Mất kết nối, đang nối lại…", dot = RecRed)
                s.recording -> Pill(RemoteText.clock(s.recordedMs), dot = RecRed)
                else -> Pill(listOfNotNull(ui.peer, s.battery?.let { "$it%" }, s.cameraBattery?.let { "Máy ảnh $it%" }).joinToString(" · "), dot = Color(0xFF4CAF50))
            }
        }
        Countdown(s.countdown, 96, Modifier.align(Alignment.Center))
        if (ui.online && !s.ready) {
            Note(
                s.note ?: "Máy quay đang chuẩn bị camera.\nNếu lâu quá, mở lại app trên máy quay.",
                Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (ui.live) s.note?.let { Note(it) }
            RemoteText.warning(s)?.let { Pill(it, dot = Color(0xFFFFB300)) }
            if (ui.live) ZoomStops(s) { actions.send(RemoteMsg.Zoom(it)) }
        }
    }
}

@Composable
private fun ZoomStops(s: CamStatus, onZoom: (Float) -> Unit) {
    val stops = RemoteText.zoomStops(s.minZoom, s.maxZoom)
    if (stops.size < 2) return
    val active = RemoteText.activeStop(stops, s.zoom)
    Row(Modifier.clip(CircleShape).background(Overlay).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (z in stops) {
            val on = z == active
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable(role = Role.Button) { onZoom(z) }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) { Text(RemoteText.zoom(z), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

// --- Xem ảnh vừa chụp ---

data class ShotUi(val id: String, val kind: ShotKind, val bytes: Long, val durationMs: Long, val save: SaveState?, val onCard: Boolean = false)

@Composable
fun ShotLayout(
    shots: List<ShotUi>,
    openId: String,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    thumb: @Composable (String, Modifier) -> Unit,
    image: @Composable (Modifier) -> Unit,
) = BlackScreen {
    val index = shots.indexOfFirst { it.id == openId }
    val shot = shots.getOrNull(index) ?: return@BlackScreen
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Về khung hình", onBack)
            val length = if (shot.kind == ShotKind.VIDEO) " · ${RemoteText.clock(shot.durationMs)}" else ""
            Text(
                "${if (shot.kind == ShotKind.VIDEO) "Clip" else "Ảnh"} ${shots.size - index}/${shots.size}$length",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { image(Modifier.fillMaxSize()) }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(shots, key = { it.id }) { s ->
                val on = s.id == openId
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small) else Modifier)
                        .clickable { onPick(s.id) }
                        .semantics { selected = on },
                ) {
                    thumb(s.id, Modifier.fillMaxSize().aspectRatio(1f))
                    if (s.kind == ShotKind.VIDEO) Icon(Icons.Filled.PlayArrow, "Clip", Modifier.align(Alignment.Center), tint = Color.White)
                }
            }
        }
        SaveBar(shot, onSave)
    }
}

@Composable
private fun SaveBar(shot: ShotUi, onSave: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (shot.onCard) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.SdCard, null, tint = MaterialTheme.colorScheme.primary)
                Text("Clip nằm trong thẻ máy ảnh")
            }
            return@Column
        }
        when (val save = shot.save) {
            is SaveState.Loading -> {
                LinearProgressIndicator(progress = { save.progress }, modifier = Modifier.fillMaxWidth())
                Text("Đang chép ${(save.progress * 100).toInt()}% của ${RemoteText.megabytes(shot.bytes)}")
            }
            is SaveState.Saved -> if (save.uri != null) {
                Button(onClick = { play(context, save.uri) }, modifier = Modifier.widthIn(min = 220.dp)) {
                    ButtonIcon(Icons.Filled.PlayArrow)
                    Text("Xem clip")
                }
            } else {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Đã lưu về máy này")
                }
            }
            null -> Button(onClick = onSave, modifier = Modifier.widthIn(min = 220.dp)) {
                ButtonIcon(Icons.Filled.Download)
                Text("Lưu về máy này (${RemoteText.megabytes(shot.bytes)})")
            }
        }
    }
}

private fun play(context: android.content.Context, uri: Uri) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Máy chưa có app xem video, mở trong Thư viện", Toast.LENGTH_LONG).show()
    }
}

/** Ảnh xem nhanh đã nhận; chưa nhận xong thì hiện vòng chờ. */
@Composable
private fun ShotImage(jpeg: ByteArray?, edge: Int, scale: ContentScale, modifier: Modifier) {
    val bitmap by produceState<Bitmap?>(null, jpeg, edge) {
        value = jpeg?.let {
            withContext(Dispatchers.Default) {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(it, 0, it.size, o)
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= edge) sample *= 2
                BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = scale)
        else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

/** Chụm hai ngón để soi mắt, nét. Đổi ảnh thì về cỡ ban đầu. */
@Composable
private fun ZoomBox(key: String, modifier: Modifier, content: @Composable () -> Unit) {
    var scale by remember(key) { mutableFloatStateOf(1f) }
    var shift by remember(key) { mutableStateOf(Offset.Zero) }
    Box(
        modifier.clipToBounds().pointerInput(key) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                val maxX = size.width * (scale - 1) / 2
                val maxY = size.height * (scale - 1) / 2
                shift = Offset((shift.x + pan.x).coerceIn(-maxX, maxX), (shift.y + pan.y).coerceIn(-maxY, maxY))
            }
        },
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = shift.x
                translationY = shift.y
            },
        ) { content() }
    }
}
