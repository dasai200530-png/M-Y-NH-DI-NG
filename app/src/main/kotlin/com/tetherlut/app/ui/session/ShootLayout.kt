package com.tetherlut.app.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tetherlut.edit.session.Cull
import com.tetherlut.edit.session.NextMode

/** Một ô màu trong dải LUT; [id] null = "Gốc". */
data class LutTile(val id: String?, val name: String)

/** Những gì màn Chụp đang hiện. Không chứa kiểu của app để dựng thử được trong test. */
data class ShootUi(
    val sessionName: String,
    /** Mới nhất trước. */
    val order: List<String>,
    val hero: String,
    val saved: Set<String>,
    val marks: Map<String, Cull>,
    val luts: List<LutTile>,
    val currentLut: String?,
    val nextMode: NextMode,
    val likeLabel: String,
    val comboLabel: String,
    val combos: List<String>,
    val locked: Boolean,
    val save: ShootLogic.SaveLabel,
    val canSend: Boolean,
    val importing: Boolean = false,
    /** Dòng nhỏ trên ảnh khi đang phải chờ (vd. "Đang làm đẹp…"). */
    val busy: String? = null,
)

class ShootActions(
    val pick: (String) -> Unit = {},
    val edit: () -> Unit = {},
    val save: () -> Unit = {},
    val send: () -> Unit = {},
    val cull: (Cull) -> Unit = {},
    /** true = đang giữ nút so sánh: hiện ảnh gốc. */
    val compare: (Boolean) -> Unit = {},
    val lut: (String?) -> Unit = {},
    val like: () -> Unit = {},
    val openCombos: () -> Unit = {},
    val combo: (String) -> Unit = {},
    val original: () -> Unit = {},
    val lock: () -> Unit = {},
    val lutForAll: () -> Unit = {},
    val manage: () -> Unit = {},
    val import: () -> Unit = {},
    val collage: () -> Unit = {},
    val video: () -> Unit = {},
    val film: () -> Unit = {},
    val tablet: () -> Unit = {},
    val remote: () -> Unit = {},
)

/** Các ô có ảnh thật; tách ra để test dựng bố cục bằng ảnh giả. */
class ShootSlots(
    val hero: @Composable (Modifier) -> Unit,
    val thumb: @Composable (photoId: String, Modifier) -> Unit,
    val lut: @Composable (lutId: String?, Modifier) -> Unit,
)

/**
 * Bố cục màn Chụp, vừa một màn hình, không cuộn dọc.
 * Dọc: ảnh to, dải ảnh, dải màu, "Ảnh sau", hàng Sửa / LƯU / Gửi.
 * Ngang (từ 600 dp): dải ảnh bên trái, ảnh to ở giữa, bảng màu và nút bên phải.
 */
@Composable
fun ShootLayout(ui: ShootUi, actions: ShootActions, slots: ShootSlots, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val short = maxHeight < 480.dp
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            val panel = (maxWidth * 0.3f).coerceIn(280.dp, 380.dp)
            Row(Modifier.fillMaxSize()) {
                FilmColumn(ui, actions, slots, Modifier.width(88.dp).fillMaxHeight())
                Hero(ui, actions, slots, Modifier.weight(1f).fillMaxHeight())
                SidePanel(ui, actions, slots, short, Modifier.width(panel).fillMaxHeight())
            }
        } else {
            val wide = maxWidth >= 400.dp // hẹp hơn thì bỏ icon để thấy đủ ba nút "Ảnh sau"
            // Màn hình thấp (chia đôi màn hình): bớt dải ảnh để ảnh to còn chỗ.
            Column(Modifier.fillMaxSize()) {
                Hero(ui, actions, slots, Modifier.weight(1f).fillMaxWidth())
                if (!short) FilmRow(ui, actions, slots)
                LutRow(ui, actions, slots)
                NextRow(ui, actions, icons = wide)
                ActionRow(ui, actions, Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp))
            }
        }
    }
}

// --- Ảnh to ---

@Composable
private fun Hero(ui: ShootUi, actions: ShootActions, slots: ShootSlots, modifier: Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceDim)) {
        slots.hero(Modifier.fillMaxSize().clickable(onClickLabel = "Sửa ảnh", onClick = actions.edit))
        HeroInfo(ui, Modifier.align(Alignment.TopStart).padding(8.dp))
        Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompareButton(actions.compare)
            MoreMenu(ui, actions)
        }
        val mark = ui.marks[ui.hero]
        RoundButton(
            Icons.Filled.Close, "Bỏ", { actions.cull(Cull.REJECT) },
            Modifier.align(Alignment.BottomStart).padding(8.dp),
            on = mark == Cull.REJECT, onColor = REJECT_RED,
        )
        RoundButton(
            Icons.Filled.ThumbUp, "Giữ", { actions.cull(Cull.KEEP) },
            Modifier.align(Alignment.BottomEnd).padding(8.dp),
            on = mark == Cull.KEEP, onColor = SAVED_GREEN,
        )
        ui.busy?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).overlayPill(),
            )
        }
    }
}

@Composable
private fun HeroInfo(ui: ShootUi, modifier: Modifier) {
    Column(modifier.widthIn(max = 190.dp).overlayPill()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Ảnh ${ShootLogic.number(ui.order, ui.hero)}/${ui.order.size}",
                style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1,
            )
            if (ui.hero in ui.saved) SavedTick(16)
        }
        Text(
            ui.sessionName,
            style = MaterialTheme.typography.labelSmall, color = Color(0xFFD0D0D0),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Giữ để xem ảnh gốc, thả ra về ảnh đã chỉnh. */
@Composable
private fun CompareButton(onHold: (Boolean) -> Unit) {
    val hold by rememberUpdatedState(onHold)
    var down by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (down) MaterialTheme.colorScheme.primary else OVERLAY)
            .semantics {
                contentDescription = "Giữ để xem ảnh gốc"
                role = Role.Button
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    down = true
                    hold(true)
                    try {
                        tryAwaitRelease()
                    } finally {
                        down = false
                        hold(false)
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.Compare, null, tint = Color.White) }
}

@Composable
private fun MoreMenu(ui: ShootUi, actions: ShootActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        RoundButton(Icons.Filled.MoreVert, "Thêm", { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun item(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) = DropdownMenuItem(
                text = { Text(label) },
                leadingIcon = { Icon(icon, null) },
                enabled = enabled,
                onClick = {
                    open = false
                    onClick()
                },
            )
            item(Icons.Filled.Collections, "Cả buổi", onClick = actions.manage)
            item(Icons.Filled.AddPhotoAlternate, if (ui.importing) "Đang nhập…" else "Nhập ảnh", !ui.importing, actions.import)
            item(Icons.Filled.Palette, "Màu này cho cả buổi", !ui.locked, actions.lutForAll)
            item(Icons.Filled.Dashboard, "Ghép ảnh", onClick = actions.collage)
            item(Icons.Filled.Movie, "Video từ ảnh", ui.canSend, actions.video)
            item(Icons.Filled.Videocam, "Phim từ clip", onClick = actions.film)
            item(Icons.Filled.TabletAndroid, "Màn khách", onClick = actions.tablet)
            item(Icons.Filled.SettingsRemote, "Hai điện thoại", onClick = actions.remote)
        }
    }
}

// --- Dải ảnh ---

@Composable
private fun FilmRow(ui: ShootUi, actions: ShootActions, slots: ShootSlots) {
    val state = rememberLazyListState()
    LaunchedEffect(ui.order.first()) { state.scrollToItem(0) }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(ui.order.take(FILM_MAX), key = { it }) { id -> FilmCell(ui, actions, slots, id, Modifier.size(56.dp)) }
    }
}

@Composable
private fun FilmColumn(ui: ShootUi, actions: ShootActions, slots: ShootSlots, modifier: Modifier) {
    val state = rememberLazyListState()
    LaunchedEffect(ui.order.first()) { state.scrollToItem(0) }
    LazyColumn(modifier, state, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ui.order.take(FILM_MAX), key = { it }) { id ->
            FilmCell(ui, actions, slots, id, Modifier.fillMaxWidth().aspectRatio(1f))
        }
    }
}

@Composable
private fun FilmCell(ui: ShootUi, actions: ShootActions, slots: ShootSlots, id: String, modifier: Modifier) {
    val on = id == ui.hero
    Box(
        modifier
            .clip(MaterialTheme.shapes.small)
            .selectedBorder(on)
            .clickable { actions.pick(id) }
            .semantics {
                selected = on
                contentDescription = "Ảnh ${ShootLogic.number(ui.order, id)}"
            },
    ) {
        slots.thumb(id, Modifier.fillMaxSize().alpha(if (ui.marks[id] == Cull.REJECT) 0.35f else 1f))
        if (id in ui.saved) SavedTick(16, Modifier.align(Alignment.TopEnd).padding(3.dp))
    }
}

// --- Dải màu ---

@Composable
private fun LutRow(ui: ShootUi, actions: ShootActions, slots: ShootSlots) {
    LazyRow(
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(ui.luts, key = { it.id ?: "goc" }) { t -> LutCell(ui, actions, slots, t, Modifier.width(66.dp)) }
    }
}

@Composable
private fun LutCell(ui: ShootUi, actions: ShootActions, slots: ShootSlots, tile: LutTile, modifier: Modifier) {
    val on = tile.id == ui.currentLut
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
            .selectedBorder(on)
            .clickable { actions.lut(tile.id) }
            .semantics { selected = on },
    ) {
        slots.lut(tile.id, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            tile.name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 3.dp),
        )
    }
}

// --- Ảnh sau ---

@Composable
private fun NextRow(ui: ShootUi, actions: ShootActions, icons: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel("Ảnh sau")
            LikeChip(ui, actions, icon = icons)
            ComboChip(ui, actions, icon = icons)
            OriginalChip(ui, actions)
        }
        LockButton(ui, actions)
    }
}

@Composable
private fun LikeChip(ui: ShootUi, actions: ShootActions, modifier: Modifier = Modifier, icon: Boolean = true) =
    NextChip(Icons.Filled.Repeat.takeIf { icon }, ui.likeLabel, ui.nextMode == NextMode.LIKE_PHOTO, !ui.locked, actions.like, modifier)

@Composable
private fun OriginalChip(ui: ShootUi, actions: ShootActions, modifier: Modifier = Modifier) =
    NextChip(null, "Gốc", ui.nextMode == NextMode.ORIGINAL, !ui.locked, actions.original, modifier)

@Composable
private fun ComboChip(ui: ShootUi, actions: ShootActions, modifier: Modifier = Modifier, icon: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        NextChip(
            Icons.Filled.Style.takeIf { icon }, ui.comboLabel, ui.nextMode == NextMode.COMBO, !ui.locked,
            onClick = {
                actions.openCombos()
                open = true
            },
            modifier = modifier,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (ui.combos.isEmpty()) {
                DropdownMenuItem(text = { Text("Chưa có combo. Bấm Sửa rồi chọn Lưu combo.") }, enabled = false, onClick = {})
            }
            ui.combos.forEach { name ->
                DropdownMenuItem(
                    text = { Text(name) },
                    leadingIcon = {
                        val on = ui.nextMode == NextMode.COMBO && name == ui.comboLabel
                        Icon(if (on) Icons.Filled.CheckCircle else Icons.Filled.Style, null)
                    },
                    onClick = {
                        open = false
                        actions.combo(name)
                    },
                )
            }
        }
    }
}

@Composable
private fun NextChip(
    icon: ImageVector?,
    label: String,
    on: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val color = if (on) colors.onPrimaryContainer else colors.onSurface
    Row(
        modifier
            .height(44.dp)
            .alpha(if (enabled || on) 1f else 0.38f)
            .clip(CircleShape)
            .background(if (on) colors.primaryContainer else colors.surfaceContainerHigh)
            .then(if (on) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, tint = color, modifier = Modifier.size(18.dp)) }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge, color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp),
        )
    }
}

@Composable
private fun LockButton(ui: ShootUi, actions: ShootActions) {
    IconButton(onClick = actions.lock) {
        Icon(
            if (ui.locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
            contentDescription = if (ui.locked) "Mở khóa ảnh sau" else "Khóa ảnh sau",
            tint = if (ui.locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// --- Nút chính ---

@Composable
private fun ActionRow(ui: ShootUi, actions: ShootActions, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SideAction(Icons.Filled.Tune, "Sửa", true, actions.edit)
        Button(
            onClick = actions.save,
            enabled = ui.save == ShootLogic.SaveLabel.SAVE || ui.save == ShootLogic.SaveLabel.RESAVE,
            shape = MaterialTheme.shapes.large,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.weight(1f).fillMaxHeight(),
        ) {
            Icon(if (ui.save == ShootLogic.SaveLabel.SAVED) Icons.Filled.CheckCircle else Icons.Filled.Save, null)
            Spacer(Modifier.width(8.dp))
            Text(ui.save.vi, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        SideAction(Icons.AutoMirrored.Filled.Send, "Gửi", ui.canSend, actions.send)
    }
}

@Composable
private fun RowScope.SideAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface
    Column(
        Modifier
            .width(64.dp)
            .fillMaxHeight()
            .alpha(if (enabled) 1f else 0.38f)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

// --- Bảng bên phải khi nằm ngang ---

/** [short]: điện thoại xoay ngang, "Ảnh sau" cuộn cùng bảng màu để bảng màu còn chỗ; hàng nút luôn đứng yên. */
@Composable
private fun SidePanel(ui: ShootUi, actions: ShootActions, slots: ShootSlots, short: Boolean, modifier: Modifier) {
    Column(modifier.padding(horizontal = 12.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionLabel("Màu")
            ui.luts.chunked(LUT_COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { LutCell(ui, actions, slots, it, Modifier.weight(1f)) }
                    repeat(LUT_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (short) NextPanel(ui, actions)
        }
        if (!short) NextPanel(ui, actions)
        ActionRow(ui, actions, Modifier.padding(top = 8.dp, bottom = 10.dp))
    }
}

@Composable
private fun NextPanel(ui: ShootUi, actions: ShootActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Ảnh sau", Modifier.weight(1f))
            LockButton(ui, actions)
        }
        LikeChip(ui, actions, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { ComboChip(ui, actions, Modifier.fillMaxWidth()) }
            OriginalChip(ui, actions)
        }
    }
}

// --- Mảnh nhỏ dùng chung ---

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, maxLines = 1)

@Composable
private fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    onColor: Color = Color.Unspecified,
) {
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (on) onColor else OVERLAY)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = Color.White) }
}

@Composable
private fun SavedTick(size: Int, modifier: Modifier = Modifier) = Icon(
    Icons.Filled.CheckCircle,
    contentDescription = "Đã Lưu",
    tint = MaterialTheme.colorScheme.primary,
    modifier = modifier.size(size.dp).background(Color.White, CircleShape),
)

@Composable
private fun Modifier.selectedBorder(on: Boolean): Modifier =
    if (on) border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small) else this

@Composable
private fun Modifier.overlayPill(): Modifier =
    clip(MaterialTheme.shapes.medium).background(OVERLAY).padding(horizontal = 12.dp, vertical = 6.dp)

private const val FILM_MAX = 40
private const val LUT_COLUMNS = 3
private val OVERLAY = Color(0x99000000)
private val REJECT_RED = Color(0xFFC62828)
