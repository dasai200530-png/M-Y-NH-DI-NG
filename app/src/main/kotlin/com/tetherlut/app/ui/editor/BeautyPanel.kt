package com.tetherlut.app.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.BeautyScope
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Session

/** Câu trạng thái phân tích khuôn mặt của ảnh đang mở (null = không cần báo). */
@Composable
fun faceStatusText(scan: FaceScan?): String? = when {
    scan == null -> null
    scan.status == AnalysisStatus.RUNNING -> stringResource(R.string.face_detecting)
    scan.status == AnalysisStatus.FAILED -> stringResource(R.string.face_failed)
    scan.faceCount == 0 -> stringResource(R.string.face_none)
    else -> null
}

/**
 * Tab Làm đẹp: trạng thái phân tích, hàng chọn "Tất cả" · "Mặt 1" · … (chỉ khi sửa ảnh) và 6 thanh làm đẹp
 * (kéo/thả/chạm 2 lần như tab Chỉnh). Khi chọn một mặt, thanh hiện giá trị hiệu lực của mặt đó, nhãn đậm nếu mặt
 * đó đè. Phân tích lỗi → khóa cả 6 thanh; ảnh không có mặt → khóa 4 thanh tác động lên mặt. Mặt đang chọn nghiêng
 * (hoặc ở "Tất cả" mọi mặt nghiêng) → báo "Mặt nghiêng – không bóp mặt", các thanh vẫn mở.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeautyPanel(vm: EditorViewModel, s: Session, photoId: String, p: EditParams, scan: FaceScan?, face: Int?) {
    val current = scan?.takeIf { it.photoId == photoId }
    val faceCount = current?.faceCount ?: 0
    val editingPhoto = vm.target == EditTarget.PHOTO
    val selected = face?.takeIf { editingPhoto && it < faceCount }
    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
        faceStatusText(current)?.let { text ->
            Text(
                text,
                color = if (current?.status == AnalysisStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        // Mặt nghiêng không bị bóp: 4 thanh dáng mặt vẫn kéo được (giá trị vẫn lưu) nhưng không áp cho mặt đó.
        if (current != null && BeautyLogic.showTurnedNotice(current.turnedFaces, selected)) {
            Text(
                stringResource(R.string.face_turned),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (editingPhoto && faceCount > 0) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = selected == null, onClick = { vm.selectFace(null) }, label = { Text(stringResource(R.string.face_all)) })
                for (k in 0 until faceCount) {
                    FilterChip(
                        selected = selected == k,
                        onClick = { vm.selectFace(k) },
                        label = { Text(stringResource(R.string.face_n, k + 1)) },
                    )
                }
            }
        }
        Adjust.beauty.filter { it.scope == BeautyScope.FACE }.forEach { a ->
            // Bậc cảnh/công thức áp cho cả các ảnh khác nên chỉ khóa theo ảnh đang mở khi sửa chính ảnh đó.
            val enabled = !editingPhoto ||
                (current?.status != AnalysisStatus.FAILED && BeautyLogic.faceEnabled(a, faceCount))
            AdjustSlider(
                adjust = a,
                value = if (selected == null) p[a] else p.forFace(selected, a),
                overridden = runCatching { BeautyLogic.isOverridden(s, vm.target, photoId, selected, a) }.getOrDefault(false),
                onChange = { vm.drag(a, it) },
                onChangeFinished = vm::commitDrag,
                onPress = vm::sliderPressed,
                onTap = vm::sliderTapped,
                onReset = { vm.reset(a) },
                enabled = enabled,
            )
        }
    }
}
