package com.tetherlut.app.ui.remote

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tetherlut.app.TetherApp
import com.tetherlut.app.remote.ShotNames
import com.tetherlut.app.remote.WifiSockets
import com.tetherlut.edit.remote.CamStatus
import com.tetherlut.edit.remote.LinkListener
import com.tetherlut.edit.remote.NotOurAppException
import com.tetherlut.edit.remote.Packet
import com.tetherlut.edit.remote.RemoteClient
import com.tetherlut.edit.remote.RemoteLink
import com.tetherlut.edit.remote.RemoteMsg
import com.tetherlut.edit.remote.RemotePair
import com.tetherlut.edit.remote.ShotInfo
import com.tetherlut.edit.remote.ShotKind
import com.tetherlut.edit.remote.ShotReceiver
import com.tetherlut.edit.remote.WrongCodeException
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

sealed interface ControlState {
    /** Chưa ghép; [problem] là lý do lần ghép trước không được. */
    data class Pairing(val problem: String? = null) : ControlState
    data object Connecting : ControlState

    /** Đã ghép; [online] = false khi đang tự nối lại. */
    data class Paired(val peer: String, val online: Boolean) : ControlState
}

/** Chép tệp gốc từ máy chụp về máy này. */
sealed interface SaveState {
    data class Loading(val progress: Float) : SaveState

    /** [uri] mở được bằng app xem video; null với ảnh (đã ở trong buổi). */
    data class Saved(val uri: Uri?) : SaveState
}

/** Một ảnh hoặc clip nằm ở máy chụp, như máy cầm tay biết. */
class RemoteShot(val info: ShotInfo, val preview: ByteArray?)

/** Máy cầm tay: nối tới máy chụp, hiện khung hình, gửi lệnh, tự nối lại khi rớt mạng. */
class RemoteControlViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TetherApp

    private val _state = MutableStateFlow<ControlState>(ControlState.Pairing())
    val state: StateFlow<ControlState> = _state.asStateFlow()
    private val _status = MutableStateFlow(CamStatus())
    val status: StateFlow<CamStatus> = _status.asStateFlow()
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame.asStateFlow()

    /** Mới nhất đứng đầu. */
    private val _shots = MutableStateFlow<List<RemoteShot>>(emptyList())
    val shots: StateFlow<List<RemoteShot>> = _shots.asStateFlow()
    private val _saves = MutableStateFlow<Map<String, SaveState>>(emptyMap())
    val saves: StateFlow<Map<String, SaveState>> = _saves.asStateFlow()

    private var job: Job? = null

    init {
        // Tệp dở của lần app bị tắt ngang (chép tệp, chụp ảnh đều để tạm ở đây).
        app.scope.launch(Dispatchers.IO) {
            val old = System.currentTimeMillis() - 6 * 3_600_000
            File(app.cacheDir, "remote").listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        }
    }

    @Volatile
    private var link: RemoteLink? = null

    fun connect(pair: RemotePair) {
        if (job?.isActive == true) return
        _state.value = ControlState.Connecting
        job = viewModelScope.launch(Dispatchers.IO) { keepConnected(pair) }
    }

    fun badCode() {
        if (job?.isActive != true) _state.value = ControlState.Pairing("Mã này không phải của máy quay TetherLUT")
    }

    fun send(msg: RemoteMsg) {
        link?.send(msg)
    }

    /** Thôi ghép, về màn quét mã. */
    fun leave() {
        job?.cancel()
        job = null
        drop()
        _state.value = ControlState.Pairing()
        _shots.value = emptyList()
        _saves.value = emptyMap()
        _frame.value = null
    }

    override fun onCleared() = drop()

    private fun drop() {
        val old = link ?: return
        link = null
        app.scope.launch(Dispatchers.IO) { old.close() }
    }

    fun fetch(shotId: String) {
        val l = link ?: return app.showMessage("Đang mất kết nối với máy quay")
        if (_saves.value[shotId] is SaveState.Loading) return
        _saves.update { it + (shotId to SaveState.Loading(0f)) }
        l.send(RemoteMsg.Fetch(shotId))
    }

    private suspend fun keepConnected(pair: RemotePair) {
        var tries = 0
        val name = WifiSockets.deviceName(app)
        while (true) {
            val ear = Ear()
            val l = try {
                RemoteClient.connect(pair, name, ear, app::log, WifiSockets.openers(app))
            } catch (e: WrongCodeException) {
                return fail("Sai mã, hoặc máy quay vừa đổi mã. Quét lại mã trên máy quay.")
            } catch (e: NotOurAppException) {
                return fail("Địa chỉ này không phải máy quay TetherLUT")
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (_state.value is ControlState.Connecting && ++tries >= FIRST_TRIES) {
                    app.log("Điều khiển từ xa: không nối được: ${e.javaClass.simpleName}")
                    return fail("Không thấy máy quay. Hai máy phải chung một Wi-Fi hoặc điểm phát sóng.")
                }
                delay(RETRY_MS)
                continue
            }
            try {
                currentCoroutineContext().ensureActive() // người dùng thoát trong lúc đang nối
                link = l
                _state.value = ControlState.Paired(l.peerName, true)
                app.log("Điều khiển từ xa: đã nối máy quay")
                ear.closed.await()
            } finally {
                l.close()
            }
            if (link === l) link = null
            // Tệp đang chép dở phải xin lại từ đầu.
            _saves.update { m -> m.filterValues { it !is SaveState.Loading } }
            _status.update { it.copy(ready = false, countdown = 0) }
            _state.value = ControlState.Paired(l.peerName, false)
            delay(RETRY_MS)
        }
    }

    private fun fail(textVi: String) {
        _state.value = ControlState.Pairing(textVi)
    }

    /** Nghe một kết nối. Gọi trên luồng đọc của kết nối đó, lần lượt từng gói. */
    private inner class Ear : LinkListener {
        val closed = CompletableDeferred<Unit>()
        private val receiver = ShotReceiver(File(app.cacheDir, "remote"))
        private var shownPercent = -1

        override fun onClosed(link: RemoteLink) {
            receiver.abort()
            closed.complete(Unit)
        }

        override fun onPacket(link: RemoteLink, packet: Packet) {
            when (packet) {
                is Packet.Frame -> {
                    // Giải nén ngay ở đây rồi mới báo đã hiện: máy này chậm thì máy chụp tự gửi thưa lại.
                    BitmapFactory.decodeByteArray(packet.jpeg, 0, packet.jpeg.size)?.let { _frame.value = it }
                    link.send(RemoteMsg.FrameAck(packet.id))
                }
                is Packet.Preview -> _shots.update { all ->
                    all.map { if (it.info.id == packet.shotId) RemoteShot(it.info, packet.jpeg) else it }
                }
                is Packet.Chunk -> onChunk(packet.bytes)
                is Packet.Control -> onMessage(link, packet.msg)
            }
        }

        private fun onMessage(link: RemoteLink, msg: RemoteMsg) {
            when (msg) {
                is RemoteMsg.Status -> _status.value = msg.status
                is RemoteMsg.Problem -> app.showMessage(msg.textVi)
                is RemoteMsg.Shot -> {
                    _shots.update { all -> if (all.any { it.info.id == msg.shot.id }) all else listOf(RemoteShot(msg.shot, null)) + all }
                    if (_shots.value.any { it.info.id == msg.shot.id && it.preview == null }) link.send(RemoteMsg.WantPreview(msg.shot.id))
                }
                is RemoteMsg.FileStart -> try {
                    receiver.start(msg.shotId, msg.bytes)
                } catch (e: IOException) {
                    giveUp(msg.shotId, e)
                }
                is RemoteMsg.FileEnd -> onFileEnd(msg)
                else -> Unit
            }
        }

        private fun onChunk(bytes: ByteArray) {
            val id = receiver.shotId ?: return
            try {
                receiver.chunk(bytes)
            } catch (e: IOException) {
                return giveUp(id, e)
            }
            val percent = (receiver.progress * 100).toInt()
            if (percent != shownPercent) {
                shownPercent = percent
                _saves.update { it + (id to SaveState.Loading(receiver.progress)) }
            }
        }

        private fun onFileEnd(msg: RemoteMsg.FileEnd) {
            shownPercent = -1
            val file = try {
                if (receiver.shotId == msg.shotId) receiver.end(msg.ok) else null
            } catch (e: IOException) {
                return giveUp(msg.shotId, e)
            }
            val info = _shots.value.firstOrNull { it.info.id == msg.shotId }?.info
            if (file == null || info == null) {
                file?.delete()
                // Đã báo lỗi ghi ở trên thì không báo lần nữa.
                if (_saves.value[msg.shotId] is SaveState.Loading) giveUp(msg.shotId, null)
                return
            }
            app.scope.launch(Dispatchers.IO) { keep(info, file) }
        }

        private fun giveUp(id: String, e: IOException?) {
            _saves.update { it - id }
            app.log("Điều khiển từ xa: chép tệp lỗi: ${e?.message ?: "máy quay không gửi được"}")
            app.showMessage(if (e == null) "Máy quay không còn tệp này" else "Không chép được, kiểm tra bộ nhớ trống")
        }
    }

    private suspend fun keep(info: ShotInfo, file: File) {
        try {
            val uri = if (info.kind == ShotKind.PHOTO) {
                app.shotKeeper.photo(file, ShotNames.safe(info.name, "jpg"), info.takenAtMs)
                null
            } else {
                app.shotKeeper.clip(file, ShotNames.safe(info.name, "mp4"), info.takenAtMs, info.durationMs)
            }
            _saves.update { it + (info.id to SaveState.Saved(uri)) }
            app.showMessage(if (uri == null) "Đã lưu ảnh vào buổi đang mở và Thư viện" else "Đã lưu clip vào Thư viện")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            app.log("Điều khiển từ xa: không lưu được: $e")
            _saves.update { it - info.id }
            app.showMessage("Không lưu được vào máy này")
        } finally {
            file.delete()
        }
    }

    private companion object {
        const val FIRST_TRIES = 2
        const val RETRY_MS = 1_200L
    }
}
