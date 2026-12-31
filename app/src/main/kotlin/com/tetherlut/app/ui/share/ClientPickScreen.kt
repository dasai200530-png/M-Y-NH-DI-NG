package com.tetherlut.app.ui.share

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.common.PhotoThumbnail
import com.tetherlut.edit.session.Session

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientPickScreen(
    app: TetherApp,
    onBack: () -> Unit,
    onCreated: (sessionId: String, shareId: String) -> Unit,
    vm: ClientPickViewModel = viewModel(),
) {
    val session by vm.session.collectAsState()
    val selected by vm.selected.collectAsState()
    val creating by vm.creating.collectAsState()
    val online by vm.online.collectAsState()
    val signedIn by vm.signedIn.collectAsState()
    val collageKeys by vm.collageKeys.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.created.collect { onCreated(vm.sessionId, it) } }
    var posting by remember { mutableStateOf<PostMedia?>(null) }
    posting?.let { SocialPostSheet(app, it) { posting = null } }
    val pickableKeys = session?.let { ClientPickLogic.pickable(it) }.orEmpty()
    LaunchedEffect(pickableKeys) { vm.selectAllIfUntouched(pickableKeys) }

    val s = session
    val keys = pickableKeys
    val chosen = keys.count { it in selected }
    val reason = ClientPickLogic.createDisabledReason(online, signedIn, chosen)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.share_pick_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(enabled = keys.isNotEmpty() && !creating, onClick = { vm.selectAll(keys) }) {
                        Text(stringResource(R.string.share_select_all))
                    }
                    TextButton(enabled = chosen > 0 && !creating, onClick = vm::clear) {
                        Text(stringResource(R.string.share_select_none))
                    }
                },
            )
        },
        bottomBar = {
            val files = s?.let { ClientPickLogic.savedUris(it, keys.filter { k -> k in selected }) }.orEmpty()
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                reason?.let {
                    Text("QR: $it", style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = { vm.create(keys) },
                    enabled = reason == null && !creating,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    if (creating) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.share_creating), modifier = Modifier.padding(start = 8.dp))
                    } else {
                        Icon(Icons.Filled.QrCode2, contentDescription = null)
                        Text(" " + stringResource(R.string.share_create, chosen), fontSize = 17.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { SendIntents.sendFiles(context, app, files, ClientPickLogic.ZALO_PACKAGE) },
                        enabled = files.isNotEmpty() && !creating,
                        modifier = Modifier.weight(1f).height(52.dp),
                        contentPadding = ButtonDefaults.TextButtonContentPadding,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null)
                        Text(" Zalo", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { SendIntents.sendFiles(context, app, files, null) },
                        enabled = files.isNotEmpty() && !creating,
                        modifier = Modifier.weight(1f).height(52.dp),
                        contentPadding = ButtonDefaults.TextButtonContentPadding,
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Text(" Gửi gần", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { posting = PostMedia(files) },
                        enabled = files.isNotEmpty() && !creating,
                        modifier = Modifier.weight(1f).height(52.dp),
                        contentPadding = ButtonDefaults.TextButtonContentPadding,
                    ) {
                        Icon(Icons.Filled.Campaign, contentDescription = null)
                        Text(" Đăng", maxLines = 1)
                    }
                }
                Text(
                    "Zalo và Gửi gần gửi thẳng file gốc, không cần mạng cho Drive. Trong Zalo chọn gửi dạng File để giữ ảnh HD. " +
                        "Đăng mở Facebook, Instagram, TikTok… với ảnh có sẵn.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
        if (s != null) ClientContactRow(app, s.id, s.clientPhone)
        ExportOptionsRow(app)
        if (s == null || keys.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.share_pick_empty))
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(keys, key = { it }) { key ->
                    PickCell(
                        app = app,
                        session = s,
                        itemKey = key,
                        collageKey = if (key.startsWith("c:")) collageKeys[key.substring(2)] else null,
                        checked = key in selected,
                        enabled = !creating,
                        onClick = { vm.toggle(key) },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun PickCell(
    app: TetherApp,
    session: Session,
    itemKey: String,
    collageKey: String?,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .alpha(if (checked) 1f else 0.85f)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        if (itemKey.startsWith("p:")) {
            PhotoThumbnail(app.thumbnails, session, itemKey.substring(2), Modifier.fillMaxSize())
        } else {
            val collage = session.collages.firstOrNull { it.id == itemKey.substring(2) }
            val thumb by produceState<Bitmap?>(null, itemKey, collageKey) {
                value = if (collage != null && collageKey != null) app.collageThumbnails.forCollage(session, collage, collageKey) else null
            }
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        if (checked) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
            Box(
                Modifier.align(Alignment.Center).size(44.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("✓", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
