package com.tetherlut.app.tablet

import com.tetherlut.edit.tablet.LanAddress
import com.tetherlut.edit.tablet.NetIf
import com.tetherlut.edit.tablet.TabletAuthStore
import com.tetherlut.edit.tablet.TabletHub
import com.tetherlut.edit.tablet.TabletIdle
import com.tetherlut.edit.tablet.TabletServer
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TabletServerState {
    data object Off : TabletServerState

    data object NoNetwork : TabletServerState

    data class Running(val url: String, val ip: String, val port: Int) : TabletServerState

    data class Failed(val reasonVi: String) : TabletServerState
}

/**
 * Vòng đời máy chủ màn khách: chọn địa chỉ mạng nội bộ, mở/đóng máy chủ khi địa chỉ đổi, tự dừng khi không có
 * máy tính bảng nào nối. Mọi việc nặng chạy ngoài Main; lỗi một vòng chỉ ghi log. Log không chứa PIN/token.
 */
class TabletController(
    private val scope: CoroutineScope,
    private val auth: TabletAuthStore,
    private val hub: TabletHub,
    private val bridge: TabletBridge,
    private val server: TabletServer,
    private val interfaces: () -> List<NetIf>,
    private val now: () -> Long,
    private val log: (String) -> Unit,
    private val tickMs: Long = TICK_MS,
) {
    private val _state = MutableStateFlow<TabletServerState>(TabletServerState.Off)
    val state: StateFlow<TabletServerState> = _state.asStateFlow()

    /** Số máy tính bảng đang nối. */
    val clients: StateFlow<Int> get() = server.clients

    /** Số ảnh khách đang chọn trên máy tính bảng. */
    val selectedCount: StateFlow<Int> =
        hub.snapshot.map { it.selected.size }.stateIn(scope, SharingStarted.Eagerly, 0)

    /** Số ảnh đang hiện trên màn khách (Buổi đang mở). */
    val shownCount: StateFlow<Int> =
        hub.snapshot.map { it.items.size }.stateIn(scope, SharingStarted.Eagerly, 0)

    private val _pin = MutableStateFlow("")

    /** PIN hiện tại; rỗng cho tới khi đọc xong từ đĩa (ngoài Main). */
    val pin: StateFlow<String> = _pin.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { loadPin() }
    }

    private fun loadPin() {
        try {
            _pin.value = auth.state().pin
        } catch (e: Exception) {
            log("Màn khách: không đọc được PIN: ${e.javaClass.simpleName}")
        }
    }

    /** PIN mới, thu hồi mọi máy tính bảng đã vào và ngắt kết nối hiện tại. */
    fun resetPin() {
        scope.launch(Dispatchers.IO) {
            try {
                _pin.value = auth.resetPin().pin
                server.disconnectAll()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Màn khách: đổi PIN lỗi: ${e.javaClass.simpleName}")
            }
        }
    }

    /** Dịch vụ không bật được (ví dụ không được phép chạy foreground). */
    fun reportFailure(reasonVi: String) {
        _state.value = TabletServerState.Failed(reasonVi)
    }

    /** Chạy tới khi bị hủy; [onIdle] gọi khi quá hạn không có máy tính bảng nào nối. */
    suspend fun run(onIdle: () -> Unit) {
        val bridgeJob = bridge.start(hub)
        var runningIp: String? = null
        var lastActive = now()
        try {
            loadPinSuspending()
            while (true) {
                try {
                    runningIp = tick(runningIp) { lastActive = now() }
                    if (server.clients.value > 0) lastActive = now()
                    if (TabletIdle.shouldStop(server.clients.value, lastActive, now())) {
                        log("Màn khách: không có máy tính bảng nào, tự dừng")
                        lastActive = now()
                        onIdle()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    log("Màn khách: lỗi vòng kiểm tra: ${e.javaClass.simpleName}")
                }
                delay(tickMs)
            }
        } finally {
            bridgeJob.cancel()
            try {
                server.stop()
            } catch (e: Throwable) {
                log("Màn khách: lỗi dừng máy chủ: ${e.javaClass.simpleName}")
            }
            _state.value = TabletServerState.Off
        }
    }

    private suspend fun loadPinSuspending() {
        if (_pin.value.isEmpty()) withContext(Dispatchers.IO) { loadPin() }
    }

    /** Một vòng: trả IP máy chủ đang bind (null nếu không chạy). [markActive] gọi khi vừa mở máy chủ mới. */
    private suspend fun tick(runningIp: String?, markActive: () -> Unit): String? {
        val pick = withContext(Dispatchers.IO) { LanAddress.pick(interfaces()) }
        if (pick == null) {
            if (runningIp != null) log("Màn khách: mất mạng nội bộ, dừng máy chủ")
            if (runningIp != null || _state.value != TabletServerState.NoNetwork) {
                withContext(Dispatchers.IO) { server.stop() }
            }
            _state.value = TabletServerState.NoNetwork
            return null
        }
        val ip = pick.ipv4
        if (ip == runningIp) return runningIp
        // Phòng thủ: chỉ bind vào IPv4 riêng thật sự, không bao giờ 0.0.0.0 / loopback / link-local.
        if (!isBindable(ip)) {
            log("Màn khách: bỏ qua địa chỉ không hợp lệ")
            _state.value = TabletServerState.Failed(OPEN_FAIL)
            return null
        }
        return try {
            val port = withContext(Dispatchers.IO) { server.start(ip, PORTS) }
            markActive()
            _state.value = TabletServerState.Running(LanAddress.url(ip, port), ip, port)
            log("Màn khách: máy chủ chạy trên cổng $port")
            ip
        } catch (e: IOException) {
            log("Màn khách: không mở được cổng: ${e.javaClass.simpleName}")
            _state.value = TabletServerState.Failed(OPEN_FAIL)
            null
        }
    }

    private fun isBindable(ip: String): Boolean =
        ip != "0.0.0.0" && LanAddress.isPrivate(ip) && !ip.startsWith("127.") && !ip.startsWith("169.254.")

    companion object {
        const val TICK_MS = 10_000L
        val PORTS = 8765..8775
        const val OPEN_FAIL = "Không mở được cổng 8765–8775"
    }
}

/** Giao diện mạng hiện có (chỉ IPv4); lỗi từng giao diện chỉ bỏ giao diện đó. */
fun systemNetIfs(): List<NetIf> {
    val out = ArrayList<NetIf>()
    try {
        for (ni in java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()) {
            try {
                val up = ni.isUp
                val loop = ni.isLoopback
                for (a in ni.inetAddresses.toList()) {
                    if (a is java.net.Inet4Address) a.hostAddress?.let { out.add(NetIf(ni.name, it, up, loop)) }
                }
            } catch (e: java.net.SocketException) {
                continue
            }
        }
    } catch (e: Exception) {
        return emptyList()
    }
    return out
}
