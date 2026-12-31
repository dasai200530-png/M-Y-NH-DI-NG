package com.tetherlut.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.tetherlut.app.ui.AppNav
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.app.ui.theme.UiPrefs
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as TetherApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiPrefs.init(this)
        if (savedInstanceState == null) app.camera.onNewUsbIntent(intent)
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
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        app.camera.onNewUsbIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        app.camera.rescan()
    }
}
