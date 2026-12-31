package com.tetherlut.app.ui.share

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tetherlut.app.TetherApp
import com.tetherlut.edit.logo.ExportCrop
import com.tetherlut.edit.logo.LogoPosition
import com.tetherlut.edit.store.LogoSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bốn góc hay dùng cho logo trên màn Gửi (đủ 9 vị trí vẫn ở Cài đặt → Logo). */
internal val QUICK_LOGO_CORNERS = listOf(
    LogoPosition.TOP_LEFT to "↖ Trên trái",
    LogoPosition.TOP_RIGHT to "↗ Trên phải",
    LogoPosition.BOTTOM_LEFT to "↙ Dưới trái",
    LogoPosition.BOTTOM_RIGHT to "↘ Dưới phải",
)

/**
 * Hàng "Logo & khung" trên màn Gửi: bật/tắt logo, chọn góc, chọn khung cắt Gốc / 4:5 / 9:16.
 * Đổi ở đây là đổi cài đặt chung, áp cho lần Lưu ảnh tiếp theo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportOptionsRow(app: TetherApp) {
    var logo by remember { mutableStateOf<LogoSettings?>(null) }
    val revision by app.logoRevision.collectAsState()
    LaunchedEffect(revision) { logo = withContext(Dispatchers.IO) { app.settings.get().logo } }
    val current = logo ?: return

    fun persist(change: (LogoSettings) -> LogoSettings) {
        logo = change(current)
        app.scope.launch(Dispatchers.IO) {
            app.settings.update { it.copy(logo = change(it.logo)) }
            app.logoRevision.value++
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (current.fileHash != null) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = current.onSave,
                    onClick = { persist { it.copy(onSave = !it.onSave) } },
                    label = { Text(if (current.onSave) "Logo: bật" else "Logo: tắt") },
                    leadingIcon = { Icon(Icons.Filled.BrandingWatermark, null, Modifier.size(18.dp)) },
                )
                if (current.onSave) {
                    QUICK_LOGO_CORNERS.forEach { (pos, label) ->
                        FilterChip(
                            selected = current.position == pos,
                            onClick = { persist { it.copy(position = pos) } },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Crop, null, Modifier.size(20.dp))
            ExportCrop.entries.forEach { crop ->
                FilterChip(
                    selected = current.crop == crop,
                    onClick = { persist { it.copy(crop = crop) } },
                    label = { Text(crop.labelVi) },
                )
            }
        }
        Text(
            "Áp cho ảnh lưu từ giờ; ảnh đã lưu sẽ hiện là \"Chưa lưu\" để lưu lại.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
