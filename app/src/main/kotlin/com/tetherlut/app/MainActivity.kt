package com.tetherlut.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.tetherlut.R
import com.tetherlut.app.share.SharedFiles
import com.tetherlut.app.ui.AppNav
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.app.ui.theme.UiPrefs
import com.tetherlut.edit.store.SharedFile
import kotlinx.coroutines.launch

/** Hỏi trước khi thêm, vì tệp đến từ app khác. */
@Composable
private fun IncomingFileDialog(app: TetherApp) {
    val incoming by app.incoming.collectAsState()
    val file = incoming ?: return
    val what = if (file.file is SharedFile.Combo) "combo" else "LUT"
    AlertDialog(
        onDismissRequest = { app.incoming.value = null },
        title = { Text("Thêm $what vào app?") },
        text = { Text(file.name) },
        confirmButton = {
            TextButton(onClick = {
                app.incoming.value = null
                app.scope.launch { app.showMessage(SharedFiles.add(app, file)) }
            }) { Text("Thêm") }
        },
        dismissButton = { TextButton(onClick = { app.incoming.value = null }) { Text(stringResource(R.string.dialog_cancel)) } },
    )
}

class MainActivity : ComponentActivity() {
    private val app get() = application as TetherApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiPrefs.init(this)
        if (savedInstanceState == null) {
            app.camera.onNewUsbIntent(intent)
            openFile(intent)
        }
        // Thông báo cấp app (kết quả Lưu...): chỉ hiện khi Activity đang hiển thị, phần còn lại chờ trong kênh.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.messages.collect { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() }
            }
        }
        setContent {
            // Giữ màn hình sáng khi đang kết nối máy ảnh.
            val keepOn by app.camera.keepScreenOn.collectAsState()
            DisposableEffect(keepOn) {
                if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
            val sunlight by UiPrefs.sunlight.collectAsState()
            TetherTheme(sunlight = sunlight) {
                AppNav(app)
                IncomingFileDialog(app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        app.camera.onNewUsbIntent(intent)
        openFile(intent)
    }

    /** Combo hay LUT mở từ Zalo, trình duyệt, app Tệp. */
    private fun openFile(intent: Intent?) {
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        // Chỉ nhận content://: file:// có thể trỏ vào tệp riêng của chính app này.
        if (uri?.scheme == "content") app.openFile(uri)
    }

    override fun onResume() {
        super.onResume()
        app.camera.rescan()
    }
}
