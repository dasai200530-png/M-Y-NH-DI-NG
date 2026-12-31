package com.tetherlut.app.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.tetherlut.app.ai.BackgroundChoice
import com.tetherlut.edit.background.Backgrounds
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tetherlut.R
import com.tetherlut.app.ai.GateResult
import com.tetherlut.app.ai.SuggestionRunner
import com.tetherlut.app.ui.icons.CloudOutlined
import com.tetherlut.edit.ai.GenerativeMode
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo

/** Lý do làm mờ nút cloud (chỉ chưa có khóa / mất mạng; chạm giới hạn thì hỏi lại thay vì làm mờ). */
internal fun gateReason(g: GateResult?): String? = when (g) {
    GateResult.NoKey -> SuggestionRunner.GATE_NO_KEY
    GateResult.Offline -> SuggestionRunner.GATE_OFFLINE
    else -> null
}

/**
 * Tab AI: "☁ AI gợi ý" (1–3 thẻ phương án, chạm để áp) và "☁ AI làm hết" (xác nhận → gợi ý → áp phương án đầu).
 * Không có ô gõ lời nhắc: lời nhắc gửi Gemini là chuỗi cố định.
 */
@Composable
fun AiPanel(vm: EditorViewModel, tools: ToolState, image: PreviewImage?) {
    val ai by vm.ai.collectAsState()
    val gate by vm.gate.collectAsState()
    val photoId by vm.photoId.collectAsState()
    val session by vm.session.collectAsState()
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    // Chế độ cloud đang tô bằng cọ (Xóa vật lớn / Trời xanh); null = không tô.
    var brushMode by remember { mutableStateOf<GenerativeMode?>(null) }
    val brushNow by rememberUpdatedState(brushMode)
    DisposableEffect(Unit) {
        onDispose { if (brushNow != null) tools.exit() }
    }

    // Kiểm cổng (giải mã Keystore) ngoài luồng chính: khi tab hiện và mỗi lần màn sửa tiếp tục.
    LaunchedEffect(Unit) { vm.refreshGate() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) vm.refreshGate() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val running = ai.running != null
    val reason = gateReason(gate)
    val canCall = gate != null && reason == null && !running
    val cards = if (ai.photoId == photoId) ai.options else emptyList()

    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CloudButton(R.string.ai_suggest, canCall, Modifier.weight(1f)) { vm.aiSuggest() }
            CloudButton(R.string.ai_all, canCall, Modifier.weight(1f)) { confirmAll = true }
        }
        reason?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
        }
        if (running) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                val label = when {
                    ai.running != AiRun.BACKGROUND -> R.string.ai_asking
                    ai.bgPhase == BgPhase.PERSON -> R.string.ai_bg_detecting
                    else -> R.string.ai_bg_working
                }
                Text(stringResource(label), modifier = Modifier.weight(1f))
                TextButton(onClick = vm::cancelAi) { Text(stringResource(R.string.ai_cancel)) }
            }
        } else if (cards.isEmpty()) {
            Text(stringResource(R.string.ai_suggest_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        }
        cards.forEachIndexed { i, option ->
            val selected = ai.applied == i
            Card(
                onClick = { vm.aiApply(i) },
                enabled = !running,
                border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(option.title, style = MaterialTheme.typography.titleSmall)
                    Text(option.explanation, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (cards.isNotEmpty()) {
            TextButton(onClick = vm::aiDiscard, enabled = ai.applied != null && !running) { Text(stringResource(R.string.ai_discard)) }
        }
        val photo = session?.photos?.get(photoId)
        FillSection(vm, tools, image, ai, canCall, brushMode.takeIf { tools.tool == BrushTool.ERASE }) { brushMode = it }
        if (vm.target == EditTarget.PHOTO) {
            BackgroundSection(vm, ai, reason == null && gate != null)
            CompareRow(vm, ai, photo)
        }
    }

    if (confirmAll) {
        AllDialog(
            onDismiss = { confirmAll = false },
            onConfirm = { clothes ->
                confirmAll = false
                vm.aiAll(clothes)
            },
        )
    }
    ai.limitAsk?.let { ask ->
        AlertDialog(
            onDismissRequest = vm::dismissLimit,
            title = { Text(stringResource(R.string.ai_limit_title)) },
            text = { Text(stringResource(R.string.ai_limit_body, ask.used, ask.limit)) },
            confirmButton = {
                TextButton(onClick = vm::confirmLimit) {
                    CloudMark()
                    Text(stringResource(R.string.ai_limit_go))
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissLimit) { Text(stringResource(R.string.ai_cancel)) } },
        )
    }
}

@Composable
private fun CloudMark() {
    Icon(CloudOutlined, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(4.dp))
}

@Composable
private fun CloudButton(label: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Icon(CloudOutlined, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label), maxLines = 1)
    }
}

/**
 * "AI thành phẩm": Xóa vật lớn / Trời xanh (tô bằng cọ) và Là phẳng quần áo (mặt nạ tự lấy). Sau khi có kết quả:
 * giữ "So sánh trước/sau" để xem bản không có mảnh AI, và "Bỏ".
 */
@Composable
private fun FillSection(
    vm: EditorViewModel,
    tools: ToolState,
    image: PreviewImage?,
    ai: AiUi,
    canCall: Boolean,
    brushMode: GenerativeMode?,
    setBrushMode: (GenerativeMode?) -> Unit,
) {
    val editingPhoto = vm.target == EditTarget.PHOTO
    if (!editingPhoto) return
    val running = ai.running != null
    Text(stringResource(R.string.ai_fill_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    if (brushMode == null) {
        Text(stringResource(R.string.ai_fill_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(GenerativeMode.REMOVE, GenerativeMode.SKY).forEach { mode ->
                OutlinedButton(
                    enabled = !running && image != null,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        tools.enter(BrushTool.ERASE)
                        setBrushMode(mode)
                    },
                ) { Text(mode.labelVi, maxLines = 1) }
            }
            CloudButton(R.string.ai_fill_clothes, canCall, Modifier.weight(1.4f)) { vm.aiClothes() }
        }
    } else {
        Text(stringResource(R.string.ai_fill_brush_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tool_brush_size), style = MaterialTheme.typography.bodyMedium)
            Slider(value = tools.size, onValueChange = { tools.size = it }, modifier = Modifier.weight(1f).padding(start = 12.dp))
        }
        val hasMask = tools.strokes.isNotEmpty() && image != null
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CloudButton(R.string.ai_fill_apply, canCall && hasMask, Modifier.weight(1f)) {
                if (image != null) {
                    val mask = BrushLogic.rasterize(tools.strokes.toList(), image.full.width, image.full.height)
                    if (BrushLogic.bounds(mask) != null) vm.aiFill(brushMode, mask)
                }
            }
            OutlinedButton(enabled = hasMask && !running, onClick = tools::clearMask) { Text(stringResource(R.string.ai_fill_clear)) }
            TextButton(
                enabled = !running,
                onClick = {
                    tools.exit()
                    setBrushMode(null)
                },
            ) { Text(stringResource(R.string.ai_fill_done)) }
        }
    }
    if (ai.running == AiRun.FILL) {
        Text(stringResource(R.string.ai_fill_working), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    }
}

/** "So sánh trước/sau" và "Bỏ" cho mảnh AI/đổi nền vừa thêm; chỉ khi mảnh vẫn còn trong lớp ảnh (hoàn tác/bỏ xong thì ẩn). */
@Composable
private fun CompareRow(vm: EditorViewModel, ai: AiUi, photo: Photo?) {
    val running = ai.running != null
    val last = ai.lastFill
    if (last != null && photo?.layer?.patches?.any { it.id == last.patchId } == true) {
        val source = remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        LaunchedEffect(pressed) { vm.aiCompare(pressed) }
        DisposableEffect(Unit) { onDispose { vm.aiCompare(false) } }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {}, interactionSource = source, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.ai_fill_compare), maxLines = 1)
            }
            TextButton(enabled = !running, onClick = vm::aiRemoveFill) { Text(stringResource(R.string.ai_fill_remove)) }
        }
    }
}

/**
 * "Đổi nền": 6 nền dựng sẵn, "Ảnh trong máy…" (Photo Picker) và "Xóa nền" (= Trắng). Ô "☁ Hòa ánh sáng nền bằng AI"
 * mặc định tắt và chỉ dùng một lần (tự bỏ tick sau mỗi lần đổi nền và khi đổi ảnh); khi tick, lần đổi nền kế tiếp mới gửi ảnh đã ghép lên Gemini. Chưa có khóa/mất mạng → ô mờ (lý do ở
 * đầu tab) nhưng đổi nền trên máy vẫn chạy.
 */
@Composable
private fun BackgroundSection(vm: EditorViewModel, ai: AiUi, cloudAvailable: Boolean) {
    val cloud = ai.bgCloud && cloudAvailable
    val cloudNow by rememberUpdatedState(cloud)
    val running = ai.running != null
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.aiBackground(BackgroundChoice.Gallery(uri.toString()), cloudNow)
    }
    Text(stringResource(R.string.ai_bg_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    Text(stringResource(if (cloud) R.string.ai_bg_hint_cloud else R.string.ai_bg_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
    Backgrounds.builtIn.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { bg ->
                Column(
                    Modifier.weight(1f).clickable(enabled = !running) { vm.aiBackground(BackgroundChoice.BuiltIn(bg), cloud) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(36.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                            .clip(RoundedCornerShape(6.dp))
                            .background(Brush.verticalGradient(listOf(Color(bg.top), Color(bg.bottom)))),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (cloud) Icon(CloudOutlined, contentDescription = null, modifier = Modifier.size(12.dp))
                        Text(bg.nameVi, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            enabled = !running,
            modifier = Modifier.weight(1f),
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        ) {
            if (cloud) CloudMark()
            Text(stringResource(R.string.ai_bg_gallery), maxLines = 1)
        }
        OutlinedButton(
            enabled = !running,
            modifier = Modifier.weight(1f),
            onClick = { vm.aiBackground(BackgroundChoice.BuiltIn(Backgrounds.remove), cloud) },
        ) {
            if (cloud) CloudMark()
            Text(stringResource(R.string.ai_bg_remove), maxLines = 1)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = cloud, enabled = cloudAvailable && !running, onCheckedChange = vm::setBgCloud)
        Icon(CloudOutlined, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.ai_bg_cloud), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
    if (cloud) Text(stringResource(R.string.ai_bg_cloud_hint), style = MaterialTheme.typography.bodySmall)
}

/** Xác nhận "AI làm hết": nói rõ sẽ gửi ảnh thu nhỏ; ô quần áo gửi thêm vùng quần áo. */
@Composable
private fun AllDialog(onDismiss: () -> Unit, onConfirm: (clothes: Boolean) -> Unit) {
    var clothes by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_all_title)) },
        text = {
            Column {
                Text(stringResource(R.string.ai_all_body))
                if (clothes) Text(stringResource(R.string.ai_all_body_clothes), modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = clothes, onCheckedChange = { clothes = it })
                    Text(stringResource(R.string.ai_clothes_check), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(clothes) }) {
                Icon(CloudOutlined, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("☁ " + stringResource(R.string.ai_send))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ai_cancel)) } },
    )
}
