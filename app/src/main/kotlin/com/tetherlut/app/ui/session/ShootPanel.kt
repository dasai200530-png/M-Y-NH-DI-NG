package com.tetherlut.app.ui.session

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.LargePhoto
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.app.ui.common.rememberLargePhoto
import com.tetherlut.app.ui.editor.PhotoSaving
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.session.NextLut
import com.tetherlut.edit.session.Session

/** Logic thuần của khu Chụp (test được). */
object ShootLogic {
    /** Ảnh theo thứ tự về máy, mới nhất trước (ảnh vừa chụp luôn ở đầu, kể cả khi giờ trong máy ảnh sai). */
    fun newestFirst(s: Session): List<String> =
        s.photos.values.sortedWith(compareByDescending<com.tetherlut.edit.session.Photo> { it.addedAtMs }.thenByDescending { it.captureTimeMs })
            .map { it.id }

    /** LUT đang dùng cho cả buổi (null = Gốc). */
    fun sessionLut(s: Session): String? = (s.recipeLayer.lutId as? LutRef.Use)?.id

    /** LUT hiện là "màu ảnh tiếp theo" (null = Gốc). */
    fun nextLutId(s: Session): String? = (NextLut.shown(s) as? LutRef.Use)?.id

    /** Tên chỉnh gắn vào ảnh chụp tiếp theo: tên combo, "như ảnh đã chỉnh" hoặc chỉ màu. */
    fun nextComboLabel(s: Session): String = when {
        s.nextCombo == null -> "Chỉ màu, chưa gắn combo"
        s.nextComboName != null -> s.nextComboName!!
        else -> "Như ảnh đã chỉnh"
    }

    /** Dải LUT: yêu thích trước, rồi theo tên. */
    fun lutStrip(entries: List<LutEntry>): List<LutEntry> =
        entries.sortedWith(compareByDescending<LutEntry> { it.favorite }.thenBy { it.name.lowercase() })

    enum class SaveLabel(val vi: String) { SAVE("LƯU"), SAVING("Đang lưu…"), SAVED("Đã Lưu"), RESAVE("Lưu lại") }

    fun saveLabel(s: Session, id: String, saving: Set<String>, changedSinceSave: Set<String>): SaveLabel = when {
        id in saving -> SaveLabel.SAVING
        s.photos[id]?.saved == null -> SaveLabel.SAVE
        id in changedSinceSave -> SaveLabel.RESAVE
        else -> SaveLabel.SAVED
    }
}

/**
 * Khu Chụp ở đầu màn buổi: ảnh mới nhất hiện to (tự nhảy sang ảnh mới khi máy ảnh gửi về), dải ảnh gần đây,
 * dải LUT một chạm cho cả buổi và nút LƯU to.
 */
@Composable
fun ShootPanel(
    app: TetherApp,
    session: Session,
    vm: SessionViewModel,
    onEdit: (photoId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val order = remember(session.photos) { ShootLogic.newestFirst(session) }
    if (order.isEmpty()) return
    val newest = order.first()
    var picked by remember(session.id) { mutableStateOf<String?>(null) }
    // Ảnh mới về: quay lại theo ảnh mới nhất.
    LaunchedEffect(newest) { picked = null }
    val hero = picked?.takeIf { it in session.photos } ?: newest
    val saving by PhotoSaving.saving.collectAsState()
    val changed by vm.unsaved.collectAsState()
    val luts by vm.luts.collectAsState()
    val strip = remember(luts) { ShootLogic.lutStrip(luts) }
    val currentLut = ShootLogic.nextLutId(session)
    val locked = session.lutLocked
    val film = rememberLazyListState()
    LaunchedEffect(newest) { film.scrollToItem(0) }

    Column(modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LargePhoto(
            rememberLargePhoto(app.thumbnails, session, hero),
            session.photos[hero]?.displayName,
            // Chừa chỗ cho dải ảnh và nút LƯU; ảnh dọc và máy tính bảng nằm ngang không đẩy chúng ra khỏi màn hình.
            maxHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clip(MaterialTheme.shapes.large)
                .clickable { onEdit(hero) },
        ) {
            if (session.photos[hero]?.saved != null) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Đã Lưu",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp),
                )
            }
            Text(
                "${order.indexOf(hero) + 1}/${order.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
        }

        LazyRow(state = film, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(order.take(FILM_MAX), key = { it }) { id ->
                val selected = id == hero
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(MaterialTheme.shapes.small)
                        .then(
                            if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                            else Modifier,
                        )
                        .clickable { picked = id },
                ) {
                    PhotoThumbnail(app.thumbnails, session, id, Modifier.fillMaxSize())
                    if (session.photos[id]?.saved != null) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(16.dp),
                        )
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            val name = currentLut?.let { id -> luts.firstOrNull { it.id == id }?.name ?: "LUT đã xóa" } ?: "Gốc"
            Column(Modifier.weight(1f)) {
                Text("Màu ảnh tiếp theo", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            TextButton(onClick = vm::applyLutToAll, enabled = !locked) { Text("Áp cả buổi") }
            IconButton(onClick = vm::toggleLutLock) {
                Icon(
                    if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                    contentDescription = if (locked) "Mở khóa màu" else "Khóa màu",
                    tint = if (locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(end = 8.dp)) {
            item(key = "goc") { LutChip("Gốc", currentLut == null, !locked) { vm.chooseNextLut(null, hero) } }
            items(strip, key = { it.id }) { e ->
                LutChip(e.name, e.id == currentLut, !locked) { vm.chooseNextLut(e.id, hero) }
            }
        }

        ComboNextRow(session, vm)

        val label = ShootLogic.saveLabel(session, hero, saving, changed)
        Button(
            onClick = { PhotoSaving.save(app, session.id, hero) },
            enabled = label == ShootLogic.SaveLabel.SAVE || label == ShootLogic.SaveLabel.RESAVE,
            modifier = Modifier.fillMaxWidth().height(60.dp),
            shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(if (label == ShootLogic.SaveLabel.SAVED) Icons.Filled.CheckCircle else Icons.Filled.Save, null)
            Text(label.vi, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun LutChip(name: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        enabled = enabled,
        onClick = onClick,
        label = { Text(name, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier.height(40.dp),
    )
}

private const val FILM_MAX = 40

/** Hàng "Chỉnh ảnh tiếp theo": combo gắn vào ảnh mới về, chọn từ combo đã lưu hoặc bỏ. */
@Composable
private fun ComboNextRow(session: Session, vm: SessionViewModel) {
    val combos by vm.recipes.collectAsState()
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Chỉnh ảnh tiếp theo", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                ShootLogic.nextComboLabel(session),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (session.nextCombo != null) TextButton(onClick = vm::clearNextCombo) { Text("Bỏ") }
        Box {
            TextButton(onClick = {
                vm.refreshRecipes()
                open = true
            }) { Text("Chọn combo ▾") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (combos.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text("Chưa có combo, lưu ở màn sửa ảnh") },
                        enabled = false,
                        onClick = { open = false },
                    )
                }
                combos.forEach { r ->
                    DropdownMenuItem(
                        text = { Text((if (r.name == session.nextComboName) "✓ " else "") + r.name) },
                        onClick = {
                            open = false
                            vm.useComboForNext(r)
                        },
                    )
                }
            }
        }
    }
}
