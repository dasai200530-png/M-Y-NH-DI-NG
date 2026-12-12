package com.tetherlut.app.ui.editor

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
fun AiPanel(vm: EditorViewModel) {
    val ai by vm.ai.collectAsState()
    val gate by vm.gate.collectAsState()
    val photoId by vm.photoId.collectAsState()
    var confirmAll by rememberSaveable { mutableStateOf(false) }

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
                Text(stringResource(R.string.ai_asking), modifier = Modifier.weight(1f))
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
    }

    if (confirmAll) {
        AllDialog(
            clothesAvailable = vm.clothesStep != null,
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
            confirmButton = { TextButton(onClick = vm::confirmLimit) { Text(stringResource(R.string.ai_limit_go)) } },
            dismissButton = { TextButton(onClick = vm::dismissLimit) { Text(stringResource(R.string.ai_cancel)) } },
        )
    }
}

@Composable
private fun CloudButton(label: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Icon(Icons.Outlined.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label), maxLines = 1)
    }
}

/** Xác nhận "AI làm hết": nói rõ sẽ gửi ảnh thu nhỏ; ô quần áo hiện nhưng khóa khi chưa có bước cloud quần áo. */
@Composable
private fun AllDialog(clothesAvailable: Boolean, onDismiss: () -> Unit, onConfirm: (clothes: Boolean) -> Unit) {
    var clothes by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_all_title)) },
        text = {
            Column {
                Text(stringResource(R.string.ai_all_body))
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = clothes && clothesAvailable, enabled = clothesAvailable, onCheckedChange = { clothes = it })
                    Column {
                        Text(stringResource(R.string.ai_clothes_check), style = MaterialTheme.typography.bodyMedium)
                        if (!clothesAvailable) {
                            Text(stringResource(R.string.ai_clothes_soon), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(clothes && clothesAvailable) }) {
                Icon(Icons.Outlined.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("☁ " + stringResource(R.string.ai_send))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ai_cancel)) } },
    )
}
