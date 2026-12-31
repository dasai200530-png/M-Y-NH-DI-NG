package com.tetherlut.app.ui.session

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tetherlut.app.TetherApp
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.ui.common.AnalyzeForPhoto
import com.tetherlut.app.ui.common.ButtonIcon
import com.tetherlut.app.ui.common.LutThumbnail
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.app.ui.common.rememberLargePhoto
import com.tetherlut.app.ui.common.rememberOriginalPhoto
import com.tetherlut.app.ui.editor.PhotoSaving
import com.tetherlut.app.ui.share.ClientPickLogic
import com.tetherlut.app.ui.tablet.TabletStatusLine
import com.tetherlut.edit.session.NextPhoto
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps

/** Các màn mà màn Chụp mở ra. */
class ShootNav(
    val edit: (photoId: String) -> Unit,
    val send: () -> Unit,
    val manage: () -> Unit,
    val import: () -> Unit,
    val collage: () -> Unit,
    val video: () -> Unit,
    val film: () -> Unit,
    val tablet: () -> Unit,
    val remote: () -> Unit,
)

/**
 * Màn Chụp: ảnh mới nhất hiện to (tự nhảy sang ảnh mới khi máy ảnh gửi về), đổi màu một chạm, chọn chỉnh cho ảnh sau,
 * lưu và gửi. Bố cục ở [ShootLayout].
 */
@Composable
fun ShootScreen(app: TetherApp, session: Session, vm: SessionViewModel, nav: ShootNav, modifier: Modifier = Modifier) {
    val importing by vm.importing.collectAsState()
    Column(modifier.fillMaxSize()) {
        TabletStatusLine(app, session.id)
        val order = remember(session.photos) { ShootLogic.newestFirst(session) }
        if (order.isEmpty()) {
            EmptyShoot(importing, nav)
        } else {
            Shoot(app, session, vm, nav, order, importing)
        }
    }
}

@Composable
private fun Shoot(app: TetherApp, session: Session, vm: SessionViewModel, nav: ShootNav, order: List<String>, importing: Boolean) {
    val newest = order.first()
    // Nhớ ảnh đang xem kèm ảnh mới nhất lúc chọn: có ảnh mới về là tự quay lại ảnh mới nhất.
    var picked by rememberSaveable(session.id) { mutableStateOf("") }
    var pickedWhen by rememberSaveable(session.id) { mutableStateOf("") }
    val hero = picked.takeIf { pickedWhen == newest && it in session.photos } ?: newest
    val saving by PhotoSaving.saving.collectAsState()
    val changed by vm.unsaved.collectAsState()
    val luts by vm.luts.collectAsState()
    val combos by vm.recipes.collectAsState()
    val analysis by app.analysis.status.collectAsState()
    var comparing by remember(hero) { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refreshLuts() } // LUT vừa thêm hay xóa ở Thư viện

    AnalyzeForPhoto(app.thumbnails, session, hero)
    val original = rememberOriginalPhoto(app.thumbnails, session, hero, comparing)

    val ui = ShootUi(
        sessionName = session.name,
        order = order,
        hero = hero,
        saved = remember(session.photos) { session.photos.values.filter { it.saved != null }.map { it.id }.toSet() },
        marks = remember(session.photos) { session.photos.values.mapNotNull { p -> p.cull?.let { p.id to it } }.toMap() },
        luts = remember(luts) { listOf(LutTile(null, "Gốc")) + ShootLogic.lutStrip(luts).map { LutTile(it.id, it.name) } },
        currentLut = SessionOps.resolvedParams(session, hero).lutId,
        nextMode = NextPhoto.mode(session),
        likeLabel = ShootLogic.likeLabel(session, hero, order),
        comboLabel = ShootLogic.comboLabel(session),
        combos = combos.map { it.name },
        locked = session.lutLocked,
        save = ShootLogic.saveLabel(session, hero, saving, changed),
        canSend = ClientPickLogic.pickable(session).isNotEmpty(),
        importing = importing,
        busy = when {
            original != null -> "Ảnh gốc"
            comparing -> "Đang mở ảnh gốc…"
            analysis[hero] == AnalysisStatus.RUNNING -> "Đang làm đẹp…"
            else -> null
        },
    )
    val actions = ShootActions(
        pick = {
            picked = it
            pickedWhen = newest
        },
        edit = { nav.edit(hero) },
        save = { PhotoSaving.save(app, session.id, hero) },
        send = nav.send,
        cull = { vm.toggleCull(hero, it) },
        compare = { comparing = it },
        lut = { vm.chooseLut(hero, it) },
        like = { vm.nextLike(hero, ShootLogic.number(order, hero)) },
        openCombos = vm::refreshRecipes,
        combo = { name -> combos.firstOrNull { it.name == name }?.let(vm::nextCombo) },
        original = vm::nextOriginal,
        lock = vm::toggleNextLock,
        lutForAll = { vm.lutForAll(hero) },
        manage = nav.manage,
        import = nav.import,
        collage = nav.collage,
        video = nav.video,
        film = nav.film,
        tablet = nav.tablet,
        remote = nav.remote,
    )
    val slots = ShootSlots(
        hero = { m ->
            val edited = rememberLargePhoto(app.thumbnails, session, hero)
            Box(m, contentAlignment = Alignment.Center) {
                (original ?: edited)?.let {
                    Image(
                        it.asImageBitmap(),
                        contentDescription = session.photos[hero]?.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } ?: CircularProgressIndicator()
            }
        },
        thumb = { id, m -> PhotoThumbnail(app.thumbnails, session, id, m) },
        lut = { id, m -> LutThumbnail(app.thumbnails, session, hero, id, m) },
    )
    ShootLayout(ui, actions, slots)
}

@Composable
private fun EmptyShoot(importing: Boolean, nav: ShootNav) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Filled.PhotoCamera, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "Cắm máy ảnh rồi chụp, ảnh sẽ hiện ngay ở đây.",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = nav.import, enabled = !importing) {
            ButtonIcon(Icons.Filled.AddPhotoAlternate)
            Text(if (importing) "Đang nhập…" else "Nhập ảnh có sẵn")
        }
        OutlinedButton(onClick = nav.film) {
            ButtonIcon(Icons.Filled.Videocam)
            Text("Dựng phim từ clip")
        }
        OutlinedButton(onClick = nav.remote) {
            ButtonIcon(Icons.Filled.SettingsRemote)
            Text("Hai điện thoại")
        }
        OutlinedButton(onClick = nav.manage) {
            ButtonIcon(Icons.Filled.Collections)
            Text("Cả buổi")
        }
    }
}
