package com.tetherlut.app.ui.remote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.tetherlut.edit.remote.CamStatus
import com.tetherlut.edit.remote.ShotKind
import java.util.Locale
import kotlinx.coroutines.delay

internal val RecRed = Color(0xFFE53935)
internal val Overlay = Color(0x99000000)

/** Chữ và số trên hai màn điều khiển từ xa. */
object RemoteText {
    /** 65 giây → "1:05", 3725 giây → "1:02:05". */
    fun clock(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    /** "0.6×", "1×", "2.5×". */
    fun zoom(z: Float): String {
        val t = Math.round(z * 10)
        return if (t % 10 == 0) "${t / 10}×" else "${t / 10}.${t % 10}×"
    }

    /** Các mức zoom một chạm mà camera này làm được; luôn có 1×. */
    fun zoomStops(min: Float, max: Float): List<Float> {
        val wide = if (min < 0.95f) listOf(min) else emptyList()
        return wide + listOf(1f, 2f, 5f).filter { it == 1f || it <= max + 0.01f }
    }

    /** Mức đang bật: mức lớn nhất không vượt quá zoom hiện tại. */
    fun activeStop(stops: List<Float>, zoom: Float): Float = stops.lastOrNull { it <= zoom + 0.05f } ?: stops.first()

    fun megabytes(bytes: Long): String = when {
        bytes < 1_000_000 -> "${(bytes / 1000).coerceAtLeast(1)} KB"
        bytes < 1_000_000_000 -> "${bytes / 1_000_000} MB"
        else -> String.format(Locale.US, "%.1f GB", bytes / 1e9)
    }

    /** Cảnh báo ngắn về máy quay để người cầm máy điều khiển biết sớm; null khi mọi thứ ổn. */
    fun warning(s: CamStatus): String? {
        val free = s.freeBytes
        return when {
            free != null && free < 1_000_000_000 -> "Máy quay sắp hết bộ nhớ (${megabytes(free)})"
            s.battery != null && s.battery!! <= 15 -> "Pin máy quay còn ${s.battery}%"
            s.cameraBattery != null && s.cameraBattery!! <= 15 -> "Pin máy ảnh còn ${s.cameraBattery}%"
            else -> null
        }
    }
}

/** Nút chụp: tròn trắng cho ảnh, chấm đỏ cho video, ô vuông khi đang quay hoặc đang đếm (bấm để dừng). */
@Composable
internal fun ShutterButton(status: CamStatus, enabled: Boolean, onShoot: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val stopping = status.recording || status.countdown > 0
    val label = when {
        status.countdown > 0 -> "Bỏ hẹn giờ"
        status.recording -> "Dừng quay"
        status.mode == ShotKind.VIDEO -> "Quay"
        else -> "Chụp"
    }
    val fade = if (enabled) 1f else 0.35f
    Box(
        modifier
            .size(80.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White.copy(alpha = fade), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = if (stopping) onStop else onShoot)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        when {
            status.busy -> CircularProgressIndicator(Modifier.size(40.dp), color = Color.White)
            stopping -> Box(Modifier.size(30.dp).background(RecRed.copy(alpha = fade), RoundedCornerShape(6.dp)))
            status.mode == ShotKind.VIDEO -> Box(Modifier.size(58.dp).background(RecRed.copy(alpha = fade), CircleShape))
            else -> Box(Modifier.size(62.dp).background(Color.White.copy(alpha = fade), CircleShape))
        }
    }
}

/** Hai chế độ Ảnh / Video. */
@Composable
internal fun ModeTabs(mode: ShotKind, enabled: Boolean, onMode: (ShotKind) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        for ((k, label) in listOf(ShotKind.PHOTO to "Ảnh", ShotKind.VIDEO to "Video")) {
            val on = k == mode
            Text(
                label,
                color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable(enabled = enabled && !on, role = Role.Tab) { onMode(k) }
                    .semantics { selected = on }
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            )
        }
    }
}

/** Nút tròn chỉ có icon trên nền mờ, vùng chạm 48 dp. */
@Composable
internal fun RoundIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (on) MaterialTheme.colorScheme.primary else Overlay)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = on
            },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White.copy(alpha = if (enabled) 1f else 0.35f)) }
}

@Composable
internal fun Pill(text: String, modifier: Modifier = Modifier, dot: Color? = null) {
    Row(
        modifier.clip(CircleShape).background(Overlay).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        dot?.let { Box(Modifier.size(10.dp).background(it, CircleShape)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Câu hướng dẫn dài vài dòng (chưa cắm cáp, chưa có khung hình...). */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) = Text(
    text,
    color = Color.White,
    textAlign = TextAlign.Center,
    modifier = modifier.background(Overlay, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
)

/** Số đếm ngược thật to, đọc được từ xa. */
@Composable
internal fun Countdown(left: Int, size: Int, modifier: Modifier = Modifier) {
    if (left <= 0) return
    Text(
        "$left",
        color = Color.White,
        fontSize = size.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier.background(Overlay, RoundedCornerShape(24.dp)).padding(horizontal = 28.dp),
    )
}

/**
 * Khung hình sống nằm gọn trong chỗ trống, đúng tỉ lệ ảnh sẽ chụp. [onFocus] nhận điểm chạm 0..1 trên khung hình.
 * [turns]: số lần xoay 90° theo chiều kim đồng hồ (máy ảnh dựng dọc vẫn gửi khung hình nằm ngang).
 * [ownFocus]: máy ảnh lấy nét ở vùng nó tự chọn, nên không vẽ khung ở chỗ chạm mà chỉ báo đang lấy nét.
 */
@Composable
internal fun LiveView(
    frame: Bitmap?,
    grid: Boolean,
    modifier: Modifier = Modifier,
    turns: Int = 0,
    ownFocus: Boolean = false,
    onFocus: ((Float, Float) -> Unit)? = null,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (frame == null) return@BoxWithConstraints
        val sideways = turns % 2 != 0
        val ratio = if (sideways) frame.height.toFloat() / frame.width else frame.width.toFloat() / frame.height
        val fitWidth: Dp = minOf(maxWidth, maxHeight * ratio)
        val fitHeight = fitWidth / ratio
        var touched by remember { mutableStateOf<Offset?>(null) }
        val focus by rememberUpdatedState(onFocus)
        LaunchedEffect(touched) {
            if (touched != null) {
                delay(1_200)
                touched = null
            }
        }
        Box(
            Modifier.size(fitWidth, fitHeight).pointerInput(onFocus != null) {
                if (onFocus == null) return@pointerInput
                detectTapGestures { p ->
                    touched = Offset(p.x / size.width, p.y / size.height)
                    focus?.invoke((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
                }
            },
        ) {
            Image(
                frame.asImageBitmap(), "Khung hình trực tiếp",
                if (turns == 0) Modifier.fillMaxSize()
                else Modifier.align(Alignment.Center).rotate(90f * turns)
                    .requiredSize(if (sideways) fitHeight else fitWidth, if (sideways) fitWidth else fitHeight),
                contentScale = ContentScale.FillBounds,
            )
            if (grid) GridLines(Modifier.fillMaxSize())
            if (touched != null && ownFocus) Pill("Máy ảnh lấy nét", Modifier.align(Alignment.Center), dot = MaterialTheme.colorScheme.primary)
            touched?.takeUnless { ownFocus }?.let {
                Box(
                    Modifier
                        .offset(fitWidth * it.x - 32.dp, fitHeight * it.y - 32.dp)
                        .size(64.dp)
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)),
                )
            }
        }
    }
}

/** Lưới 1/3 để đặt người lệch khung cho đẹp. */
@Composable
private fun GridLines(modifier: Modifier) = Canvas(modifier) {
    val c = Color.White.copy(alpha = 0.45f)
    for (i in 1..2) {
        val x = size.width * i / 3
        val y = size.height * i / 3
        drawLine(c, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
        drawLine(c, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
    }
}

/** Nền đen chữ trắng cho cả màn, chừa chỗ cho tai thỏ và thanh điều hướng. */
@Composable
internal fun BlackScreen(content: @Composable () -> Unit) = Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
}

/** Màn hình không tự tắt khi màn này đang mở. */
@Composable
internal fun KeepAwake() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private fun granted(context: Context, p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

/**
 * Hỏi quyền rồi mới hiện [content]. Chỉ [required] là bắt buộc; [optional] bị từ chối thì vẫn dùng được (quay không tiếng).
 */
@Composable
internal fun WithPermission(required: String, optional: List<String>, whyVi: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var ok by remember { mutableStateOf(granted(context, required)) }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        ok = granted(context, required)
        asked = true
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        ok = granted(context, required)
    }
    LaunchedEffect(Unit) {
        val missing = (listOf(required) + optional).filterNot { granted(context, it) }
        if (missing.isEmpty()) ok = true else ask.launch(missing.toTypedArray())
    }
    if (ok) return content()
    if (!asked) return
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Filled.Videocam, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(whyVi, textAlign = TextAlign.Center)
        Button(onClick = { ask.launch((listOf(required) + optional).toTypedArray()) }) { Text("Cho phép") }
        // Từ chối hai lần thì Android không hỏi nữa, chỉ bật được trong Cài đặt của máy.
        OutlinedButton(
            onClick = {
                settings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            },
        ) { Text("Mở cài đặt quyền") }
    }
}
