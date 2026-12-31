package com.tetherlut.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Sáu thẻ dưới cùng của màn sửa. Sửa cảnh / cả buổi không có Combo và Cắt ([photoOnly]). */
enum class EditorTab(val labelVi: String, val icon: ImageVector, val photoOnly: Boolean = false) {
    COMBO("Combo", Icons.Filled.Style, photoOnly = true),
    COLOR("Màu", Icons.Filled.Palette),
    ADJUST("Chỉnh", Icons.Filled.Tune),
    BEAUTY("Làm đẹp", Icons.Filled.FaceRetouchingNatural),
    CROP("Cắt", Icons.Filled.Crop, photoOnly = true),
    MORE("Thêm", Icons.Filled.AutoAwesome),
    ;

    companion object {
        fun forTarget(photo: Boolean): List<EditorTab> = entries.filter { photo || !it.photoOnly }
    }
}

/** Viên chọn mặt / người trên góc ảnh. [selected] null = [all]. */
data class SubjectPick(val all: String, val options: List<String>, val selected: Int?)

data class EditorUi(
    val title: String,
    val tabs: List<EditorTab>,
    val tab: EditorTab,
    /** null = bậc này không có hoàn tác và không có nút Lưu (sửa cảnh, sửa cả buổi). */
    val history: History?,
    val saveLabel: String = "LƯU",
    val canSave: Boolean = true,
    /** Đang hiện ảnh gốc vì nút Trước / Sau. */
    val comparing: Boolean = false,
    val showCompare: Boolean = true,
    val subject: SubjectPick? = null,
) {
    data class History(val canUndo: Boolean, val canRedo: Boolean)
}

class EditorActions(
    val back: () -> Unit = {},
    val undo: () -> Unit = {},
    val redo: () -> Unit = {},
    val save: () -> Unit = {},
    val post: () -> Unit = {},
    val tab: (EditorTab) -> Unit = {},
    val compare: (Boolean) -> Unit = {},
    val subject: (Int?) -> Unit = {},
)

/**
 * Bố cục màn sửa ảnh. Dọc: thanh trên, ảnh, bảng của thẻ đang mở (một thanh kéo + hàng icon), sáu thẻ.
 * Ngang (từ 600 dp): ảnh bên trái, bảng và thẻ bên phải.
 */
@Composable
fun EditorLayout(
    ui: EditorUi,
    actions: EditorActions,
    modifier: Modifier = Modifier,
    photo: @Composable (Modifier) -> Unit,
    panel: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val short = maxHeight < 480.dp
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight
        CompositionLocalProvider(LocalEditorWide provides wide, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            if (wide) {
                val side = (maxWidth * 0.34f).coerceIn(300.dp, 420.dp)
                Column(Modifier.fillMaxSize()) {
                    if (!short) TopRow(ui, actions)
                    Row(Modifier.weight(1f)) {
                        PhotoArea(ui, actions, Modifier.weight(1f).fillMaxHeight(), photo)
                        Column(Modifier.width(side).fillMaxHeight()) {
                            if (short) TopRow(ui, actions)
                            Box(Modifier.weight(1f)) { panel() }
                            TabsRow(ui, actions, labels = !short)
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    TopRow(ui, actions)
                    PhotoArea(ui, actions, Modifier.weight(1f).fillMaxWidth(), photo)
                    // Ảnh luôn được ít nhất hơn nửa phần còn lại; bảng dài thì cuộn bên trong.
                    Box(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * 0.4f)) { panel() }
                    TabsRow(ui, actions, labels = !short)
                }
            }
        }
    }
}

@Composable
private fun TopRow(ui: EditorUi, actions: EditorActions) =
    TopRow(ui.title, ui.history, ui.saveLabel, ui.canSave, actions.back, actions.undo, actions.redo, actions.save, actions.post)

@Composable
internal fun TopRow(
    title: String,
    history: EditorUi.History?,
    saveLabel: String,
    canSave: Boolean,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    /** null = màn này không có nút Đăng ở trên. */
    onPost: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại") }
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        val h = history ?: return@Row
        IconButton(enabled = h.canUndo, onClick = onUndo) { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Hoàn tác") }
        IconButton(enabled = h.canRedo, onClick = onRedo) { Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Làm lại") }
        if (onPost != null) IconButton(enabled = canSave, onClick = onPost) { Icon(Icons.Filled.Campaign, contentDescription = "Đăng") }
        Button(
            onClick = onSave,
            enabled = canSave,
            contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier.padding(start = 4.dp, end = 6.dp).height(44.dp),
        ) { Text(saveLabel, fontWeight = FontWeight.Bold, maxLines = 1) }
    }
}

@Composable
private fun PhotoArea(ui: EditorUi, actions: EditorActions, modifier: Modifier, photo: @Composable (Modifier) -> Unit) {
    Box(modifier.background(Color.Black)) {
        photo(Modifier.fillMaxSize())
        ui.subject?.let { SubjectPill(it, actions.subject, Modifier.align(Alignment.TopStart).padding(8.dp)) }
        if (ui.showCompare) CompareToggle(ui.comparing, actions.compare, Modifier.align(Alignment.BottomEnd).padding(10.dp))
    }
}

/** "Trước / Sau": giữ để xem ảnh gốc, thả ra là về; chạm nhanh thì giữ nguyên ảnh gốc tới lần chạm sau. */
@Composable
internal fun CompareToggle(on: Boolean, onCompare: (Boolean) -> Unit, modifier: Modifier, original: String = "Ảnh gốc") {
    val current by rememberUpdatedState(on)
    val change by rememberUpdatedState(onCompare)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(if (on) Color.White else colors.primary)
            .semantics {
                contentDescription = "Trước / Sau"
                role = Role.Switch
                selected = on
                onClick {
                    change(!current)
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val was = current
                    val start = System.nanoTime()
                    change(true)
                    val released = tryAwaitRelease()
                    val quick = System.nanoTime() - start < QUICK_TAP_MS * 1_000_000
                    if (was || !quick || !released) change(false)
                })
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val color = if (on) Color.Black else colors.onPrimary
        Icon(Icons.Filled.Compare, null, tint = color, modifier = Modifier.size(20.dp))
        Text(if (on) original else "Trước / Sau", color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
private fun SubjectPill(pick: SubjectPick, onPick: (Int?) -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .height(48.dp)
                .clip(CircleShape)
                .background(Color(0xCC2A2A2E))
                .clickable(role = Role.DropdownList) { open = true }
                .padding(start = 16.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val label = pick.selected?.let { pick.options.getOrNull(it) } ?: pick.all
            Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Chọn người", tint = Color.White)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            fun choose(i: Int?) {
                open = false
                onPick(i)
            }
            DropdownMenuItem(text = { Text(pick.all) }, onClick = { choose(null) })
            pick.options.forEachIndexed { i, label -> DropdownMenuItem(text = { Text(label) }, onClick = { choose(i) }) }
        }
    }
}

@Composable
private fun TabsRow(ui: EditorUi, actions: EditorActions, labels: Boolean) =
    TabsRow(ui.tabs.map { it.labelVi to it.icon }, ui.tabs.indexOf(ui.tab), labels) { actions.tab(ui.tabs[it]) }

/** Hàng thẻ dưới cùng của các màn sửa. */
@Composable
internal fun TabsRow(tabs: List<Pair<String, ImageVector>>, selectedIndex: Int, labels: Boolean, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(colors.surfaceContainer)) {
        tabs.forEachIndexed { i, (label, icon) ->
            val on = i == selectedIndex
            val color = if (on) colors.primary else colors.onSurfaceVariant
            Column(
                Modifier
                    .weight(1f)
                    .height(if (labels) 60.dp else 48.dp)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .semantics {
                        selected = on
                        if (!labels) contentDescription = label
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
                if (labels) {
                    Text(
                        label,
                        color = color,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private const val QUICK_TAP_MS = 250L
