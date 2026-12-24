package com.tetherlut.app.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.edit.qr.QrEncoder

/** QR toàn màn hình của một thư mục chia sẻ; chỉ giữ màn hình sáng khi màn này đang hiện. */
@Composable
fun QrScreen(app: TetherApp, sessionId: String, shareId: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val status by app.driveSync.status.collectAsState()
    val share = remember(status.revision, sessionId, shareId) {
        app.driveSync.shares(sessionId).firstOrNull { it.id == shareId }
    }
    val needsReauth by app.driveAuth.needsReauth.collectAsState()
    val days = app.driveSettings.flow.collectAsState().value.retentionDays
    // Chỉ đọc bộ nhớ: nếu ảnh của share không thể sao chép thì nói lý do thay vì chờ mãi.
    val problem = remember(status.revision, needsReauth, sessionId, shareId) {
        app.driveSync.shareProblem(sessionId, shareId)
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (share == null) {
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.share_gone))
            Spacer(Modifier.weight(1f))
            Button(onClick = onDone) { Text(stringResource(R.string.share_done)) }
            return@Column
        }
        val link = ClientPickLogic.shareLink(share)
        val (copied, total) = ClientPickLogic.progress(share)
        BoxWithConstraints(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight) * 0.8f
            val sidePx = with(LocalDensity.current) { side.roundToPx() }
            val bitmap: Bitmap? = remember(link, sidePx) {
                runCatching { QrBitmap.render(QrEncoder.encode(link), sidePx) }.getOrNull()
            }
            bitmap?.let {
                // Không làm mịn: giữ các ô QR sắc nét.
                Image(it.asImageBitmap(), null, Modifier.size(side), filterQuality = FilterQuality.None)
            }
        }
        Text(stringResource(R.string.share_scan), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.share_progress, copied, total, ClientPickLogic.itemNoun(share.itemKeys)), style = MaterialTheme.typography.titleMedium)
        if (total > 0 && copied < total) {
            LinearProgressIndicator(
                progress = { copied.toFloat() / total },
                modifier = Modifier.fillMaxWidth(0.7f).padding(vertical = 6.dp),
            )
        }
        problem?.let {
            Text(
                stringResource(R.string.share_problem, it),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        val left = ClientPickLogic.daysLeft(share, System.currentTimeMillis(), days)
        Text(stringResource(R.string.share_expires, left), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { SendIntents.sendText(context, app, link, ClientPickLogic.ZALO_PACKAGE) },
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null)
                Text(" Zalo", maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("link", link))
                    Toast.makeText(context, R.string.share_link_copied, Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null)
                Text(" Copy link", maxLines = 1)
            }
            OutlinedButton(
                onClick = { SendIntents.sendText(context, app, link, null) },
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Text(" Khác", maxLines = 1)
            }
        }
        val sessions by app.repository.sessions.collectAsState()
        val phone = sessions.firstOrNull { it.id == sessionId }?.clientPhone
        if (phone != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { openSms(context, app, phone, link) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.Filled.Sms, contentDescription = null)
                Text(" Nhắn link cho ${ClientContact.pretty(phone)}", maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.share_done)) }
    }
}
