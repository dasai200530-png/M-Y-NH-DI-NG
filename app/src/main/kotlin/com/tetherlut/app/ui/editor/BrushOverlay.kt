package com.tetherlut.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.tetherlut.app.beauty.InpaintMask
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.RestoreDot
import com.tetherlut.edit.beauty.LegRemap
import com.tetherlut.edit.beauty.Vec2

enum class BrushTool {
    PUSH, RESTORE, ERASE,

    /** Chấm mụn: chạm lên nốt mụn/vết thâm, nhấc tay là vá ngay (cùng bộ vá với Xóa vật thể, vùng nhỏ). */
    HEAL;

    /** Công cụ tô vùng để vá (vẽ trên ảnh chưa làm đẹp, vì mảnh vá nằm ở ảnh gốc). */
    val masks: Boolean get() = this == ERASE || this == HEAL
}

/**
 * Trạng thái giao diện của các công cụ trên ảnh xem trước (không lưu): công cụ đang dùng, cỡ cọ, phóng/dời khung nhìn,
 * vùng tô của "Xóa vật thể" và chế độ chỉnh vạch điểm bắt đầu chân. [exit] đưa mọi thứ về mặc định (zoom về 1).
 */
@Stable
class ToolState {
    var tool by mutableStateOf<BrushTool?>(null)
        private set
    var size by mutableFloatStateOf(0.35f)
    var zoom by mutableFloatStateOf(1f)
        private set
    var panX by mutableFloatStateOf(0f)
        private set
    var panY by mutableFloatStateOf(0f)
        private set
    var legEditing by mutableStateOf(false)

    /**
     * Mảnh vá vừa tạo (id) đang chờ hiện trên ảnh xem trước: vùng tô đỏ chỉ được bỏ khi `PreviewImage.patchKey` đã chứa
     * id này, tức điểm ảnh đã vá đang có trên màn hình.
     */
    var pendingPatchId by mutableStateOf<String?>(null)

    /** Các nét tô vùng xóa (px ảnh xem trước). [revision] tăng mỗi khi một nét thêm điểm, để lớp vẽ vẽ lại. */
    val strokes = mutableStateListOf<MaskStroke>()
    var revision by mutableIntStateOf(0)
        private set

    fun enter(t: BrushTool) {
        if (tool != t) {
            strokes.clear()
            // Chấm mụn dùng cọ nhỏ; đổi sang công cụ khác thì trả lại cỡ cọ cũ.
            if (t == BrushTool.HEAL) {
                sizeBeforeHeal = size
                size = HEAL_SIZE
            } else if (tool == BrushTool.HEAL) {
                sizeBeforeHeal?.let { size = it }
            }
        }
        pendingPatchId = null
        legEditing = false
        tool = t // đổi cọ giữ nguyên phóng/dời; chỉ [exit] mới về 1
    }

    private var sizeBeforeHeal: Float? = null

    fun exit() {
        if (tool == BrushTool.HEAL) sizeBeforeHeal?.let { size = it }
        tool = null
        strokes.clear()
        pendingPatchId = null
        resetView()
    }

    /** Ảnh xem trước đã có mảnh vá đang chờ → bỏ vùng tô. */
    fun onPreviewPatches(patchKey: String) {
        val id = pendingPatchId ?: return
        if (patchKey.contains(id)) {
            pendingPatchId = null
            clearMask()
        }
    }

    fun setView(v: ViewTransform) {
        zoom = v.zoom
        panX = v.panX
        panY = v.panY
    }

    fun clearMask() {
        strokes.clear()
        revision++
    }

    internal fun touch() {
        revision++
    }

    private fun resetView() {
        zoom = 1f
        panX = 0f
        panY = 0f
    }
}

/** Cỡ cọ (0..1 của thanh) khi vào Chấm mụn: cọ nhỏ vừa một nốt mụn. */
const val HEAL_SIZE = 0.12f

private val MASK_RED = Color(0xFFE53935)

/**
 * Lớp chạm + vẽ của chế độ công cụ, phủ lên ảnh xem trước ([imageW]×[imageH] = kích thước ảnh đang hiển thị): một
 * ngón = dùng công cụ ([ToolState.tool]), hai ngón = phóng to/dời (không vuốt chuyển ảnh, không giữ-xem-gốc). Cọ đẩy:
 * nhấc tay → [onPush] một nét; cọ khôi phục: nhấc tay → [onRestore] các chấm dọc nét (ViewModel cắt theo chỗ còn
 * lại và báo); xóa vật thể: tô thêm vào [ToolState.strokes] (đỏ, mờ) trừ khi [busy] (đang chạy xóa). Nét chỉ bắt đầu
 * khi ngón đầu di chuyển hoặc nhấc lên mà không có ngón thứ hai, nên mở đầu hai ngón không để lại chấm đỏ.
 */
@Composable
fun BrushOverlay(
    tools: ToolState,
    imageW: Int,
    imageH: Int,
    busy: Boolean,
    legs: LegRemap?,
    onPush: (PushStroke) -> Unit,
    onRestore: (List<RestoreDot>) -> Unit,
    onHeal: (InpaintMask) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var pushStart by remember { mutableStateOf<Offset?>(null) }
    val trail = remember { mutableStateListOf<Offset>() }
    val push by rememberUpdatedState(onPush)
    val restore by rememberUpdatedState(onRestore)
    val heal by rememberUpdatedState(onHeal)
    val isBusy by rememberUpdatedState(busy)
    val curLegs by rememberUpdatedState(legs)

    fun transform() = ViewTransform(viewSize.width, viewSize.height, imageW, imageH, tools.zoom, tools.panX, tools.panY)
    fun radiusScreen() = BrushLogic.radiusScreenPx(tools.size, density)

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it }
            .pointerInput(tools, imageW, imageH) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tool = tools.tool ?: return@awaitEachGesture
                    if (viewSize.width <= 0 || viewSize.height <= 0 || imageW <= 0 || imageH <= 0) return@awaitEachGesture
                    val rImg = radiusScreen() / transform().scale // bán kính cọ (px ảnh) cố định suốt một nét
                    val pts = ArrayList<Vec2>()
                    var erase: MaskStroke? = null
                    var started = false
                    val painting = !(tool.masks && isBusy)

                    fun add(pos: Offset) {
                        pts += transform().toImage(pos.x, pos.y)
                        if (erase != null) tools.touch()
                    }

                    fun start() {
                        if (started || !painting) return
                        started = true
                        if (tool.masks) {
                            erase = MaskStroke(rImg, pts).also { tools.strokes.add(it) }
                        }
                        add(down.position)
                    }

                    if (painting) {
                        finger = down.position
                        pushStart = down.position
                        trail.clear()
                        trail.add(down.position)
                    }
                    var multi = false
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            if (!multi) {
                                // Hai ngón: hủy nét đang làm (chưa ghi), chuyển sang phóng/dời tới khi nhả hết.
                                multi = true
                                erase?.let { tools.strokes.remove(it); tools.touch() }
                                erase = null
                                finger = null
                                pushStart = null
                                trail.clear()
                            }
                            val centroid = event.calculateCentroid()
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            if (centroid.isSpecified) {
                                val next = transform().withGesture(
                                    Vec2(centroid.x - pan.x, centroid.y - pan.y), Vec2(centroid.x, centroid.y), zoom,
                                )
                                tools.setView(next)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (!multi && painting && pressed.size == 1) {
                            val c = pressed.first()
                            if (c.positionChanged()) {
                                start()
                                add(c.position)
                                finger = c.position
                                if (tool == BrushTool.RESTORE) trail.add(c.position)
                                c.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (!multi && painting) {
                        start() // chạm một lần không di chuyển: một chấm
                        when (tool) {
                            BrushTool.PUSH -> if (pts.size >= 2) {
                                BrushLogic.pushStroke(pts.first(), pts.last(), rImg, imageW, imageH, curLegs)?.let { push(it) }
                            }
                            BrushTool.RESTORE -> {
                                val dots = BrushLogic.restoreDots(pts, rImg, imageW, imageH, legs = curLegs)
                                if (dots.isNotEmpty()) restore(dots)
                            }
                            BrushTool.ERASE -> Unit
                            BrushTool.HEAL -> {
                                val mask = BrushLogic.rasterize(tools.strokes.toList(), imageW, imageH)
                                if (BrushLogic.bounds(mask) != null) heal(mask)
                            }
                        }
                    }
                    finger = null
                    pushStart = null
                    trail.clear()
                }
            },
    ) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = 0.45f
                compositingStrategy = CompositingStrategy.Offscreen
            },
        ) {
            val t = ViewTransform(size.width.toInt(), size.height.toInt(), imageW, imageH, tools.zoom, tools.panX, tools.panY)
            if (t.imageW <= 0 || t.imageH <= 0 || t.viewW <= 0 || t.viewH <= 0) return@Canvas
            // Vùng tô (xóa vật thể): vẽ đặc rồi làm mờ cả lớp một lần nên nét chồng nhau không đậm lên.
            if (tools.revision < 0) return@Canvas // chỉ để đăng ký quan sát: nét đang tô thêm điểm
            for (s in tools.strokes.toList()) {
                val screenR = s.r * t.scale
                val pts = s.points
                if (pts.isEmpty()) continue
                if (pts.size == 1) {
                    val c = t.toScreen(pts[0].x, pts[0].y)
                    drawCircle(MASK_RED, radius = screenR, center = Offset(c.x, c.y))
                } else {
                    val path = androidx.compose.ui.graphics.Path()
                    pts.forEachIndexed { i, p ->
                        val c = t.toScreen(p.x, p.y)
                        if (i == 0) path.moveTo(c.x, c.y) else path.lineTo(c.x, c.y)
                    }
                    drawPath(path, MASK_RED, style = Stroke(2f * screenR, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        // Lớp cọ: vòng tròn dưới ngón tay (và vệt/đường kéo).
        Canvas(Modifier.fillMaxSize()) {
            val f = finger ?: return@Canvas
            val r = radiusScreen()
            val tool = tools.tool
            if (tool == BrushTool.RESTORE && trail.size > 1) {
                val path = androidx.compose.ui.graphics.Path()
                trail.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
                drawPath(path, Color(0x6643A047), style = Stroke(2f * r, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            pushStart?.let { s ->
                if (tool == BrushTool.PUSH) {
                    // Điểm cuối thật của nét bị kẹp ở PUSH_CLAMP R: vẽ đúng chỗ đó, không phải chỗ ngón tay.
                    val d = f - s
                    val len = d.getDistance()
                    val cap = BrushLogic.PUSH_CLAMP * r
                    val end = if (len > cap && len > 0f) s + d * (cap / len) else f
                    drawLine(Color.White, s, end, strokeWidth = 3f)
                    drawCircle(Color.White, radius = r, center = s, style = Stroke(2f))
                    drawCircle(Color.White, radius = 6f, center = end)
                }
            }
            drawCircle(Color.Black.copy(alpha = 0.6f), radius = r + 1.5f, center = f, style = Stroke(4f))
            drawCircle(Color.White, radius = r, center = f, style = Stroke(2.5f))
        }
    }
}
