package com.tetherlut.app.ui.tablet

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tetherlut.app.TetherApp
import com.tetherlut.app.tablet.TabletServerState
import com.tetherlut.app.tablet.TabletSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TabletViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TetherApp

    val state: StateFlow<TabletServerState> = app.tablet.state
    val clients: StateFlow<Int> = app.tablet.clients
    val selectedCount: StateFlow<Int> = app.tablet.selectedCount
    val shownCount: StateFlow<Int> = app.tablet.shownCount

    /** PIN; rỗng cho tới khi đọc xong (giao diện hiện chỗ giữ chỗ). */
    val pin: StateFlow<String> = app.tablet.pin
    val settings: StateFlow<TabletSettings> = app.tabletSettings.flow

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeName: StateFlow<String?> = app.repository.activeId
        .flatMapLatest { id -> if (id == null) flowOf(null) else app.repository.observe(id).map { it?.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _wifiPassword = MutableStateFlow<String?>(null)

    /** Mật khẩu Wi-Fi đã lưu; null cho tới khi đọc xong (đọc Keystore + tệp ngoài Main). Không bao giờ ghi log. */
    val wifiPassword: StateFlow<String?> = _wifiPassword.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                app.tabletSettings.ensureLoaded()
                _wifiPassword.value = app.wifiSecret.read().orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.log("Màn khách: không đọc được cài đặt Wi-Fi: ${e.javaClass.simpleName}")
                _wifiPassword.value = ""
            }
        }
    }

    fun setHideFlagged(hide: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                app.tabletSettings.update { it.copy(hideFlagged = hide) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.log("Màn khách: lỗi lưu cài đặt: ${e.javaClass.simpleName}")
            }
        }
    }

    /** Lưu tên + mật khẩu Wi-Fi (IO). Giá trị đã kiểm tra ở giao diện; kiểm lại ở đây. */
    fun saveWifi(ssid: String, password: String) {
        if (TabletUiLogic.ssidError(ssid) != null || TabletUiLogic.passwordError(password) != null) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                app.tabletSettings.update { it.copy(wifiSsid = ssid.trim()) }
                if (password.isEmpty()) app.wifiSecret.clear() else app.wifiSecret.write(password)
                _wifiPassword.value = password
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.log("Màn khách: lỗi lưu Wi-Fi: ${e.javaClass.simpleName}")
            }
        }
    }

    fun resetPin() = app.tablet.resetPin()
}
