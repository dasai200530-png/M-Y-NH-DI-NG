package com.tetherlut.app.ui.remote

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.ToneGenerator
import android.net.Uri
import android.os.BatteryManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tetherlut.app.TetherApp
import com.tetherlut.app.camera.StoredShot
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.remote.CameraEvents
import com.tetherlut.app.remote.CameraUse
import com.tetherlut.app.remote.LiveCamera
import com.tetherlut.app.remote.LiveRig
import com.tetherlut.app.remote.ShotNames
import com.tetherlut.app.remote.TetherRig
import com.tetherlut.app.remote.WifiSockets
import com.tetherlut.app.tablet.systemNetIfs
import com.tetherlut.edit.remote.CamStatus
import com.tetherlut.edit.remote.LinkListener
import com.tetherlut.edit.remote.Packet
import com.tetherlut.edit.remote.RemoteCode
import com.tetherlut.edit.remote.RemoteHost
import com.tetherlut.edit.remote.RemoteLink
import com.tetherlut.edit.remote.RemoteMsg
import com.tetherlut.edit.remote.RemotePair
import com.tetherlut.edit.remote.ShootDesk
import com.tetherlut.edit.remote.ShotInfo
import com.tetherlut.edit.remote.ShotKind
import com.tetherlut.edit.tablet.LanAddress
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Máy chụp đang chờ ở đâu, và ai đang điều khiển. */
data class HostState(
    /** null khi chưa có Wi-Fi hay điểm phát sóng. */
    val pair: RemotePair? = null,
    val peer: String? = null,
)

/** Máy đặt trên tripod: chạy camera, chờ máy cầm tay, làm theo lệnh. Sống qua xoay màn hình, tắt khi rời màn. */
class RemoteCameraViewModel @JvmOverloads constructor(
    application: Application,
    /** Chụp bằng máy ảnh cắm cáp vào máy này thay cho camera điện thoại. */
    tethered: Boolean = false,
    /** Địa chỉ của máy này trong Wi-Fi hoặc điểm phát sóng; null khi chưa có mạng. */
    private val myIp: () -> String? = { LanAddress.pick(systemNetIfs())?.ipv4 },
) : AndroidViewModel(application), CameraEvents, LinkListener {
    private val app = application as TetherApp

    /** Một ảnh, clip đã lưu ở máy này, mở lại được khi máy cầm tay xin. */
    private class Kept(val info: ShotInfo, val open: () -> InputStream, val preview: () -> Bitmap?)

    private val _host = MutableStateFlow(HostState())
    val host: StateFlow<HostState> = _host.asStateFlow()
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame.asStateFlow()
    private val _shots = MutableStateFlow(0)

    /** Số ảnh và clip đã chụp trong lần mở này. */
    val shots: StateFlow<Int> = _shots.asStateFlow()

    private val rig: LiveRig =
        if (tethered) TetherRig(app.camera, this, viewModelScope, app::log) else LiveCamera(application, CameraUse.SHOOT, this, app::log)
    private val tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 90)
    } catch (e: RuntimeException) {
        null // máy hết kênh âm thanh: vẫn đếm trên màn hình
    }
    private val desk = ShootDesk(rig, viewModelScope) { left ->
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, if (left == 1) 400 else 120)
    }
    val status: StateFlow<CamStatus> = desk.status

    private val code = RemoteCode.create()
    private val server = RemoteHost(WifiSockets.deviceName(application), { code }, this, app::log)
    private val kept = LinkedHashMap<String, Kept>()

    @Volatile
    private var link: RemoteLink? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { keepServing() }
        viewModelScope.launch {
            while (isActive) {
                desk.update { it.copy(battery = battery(), freeBytes = app.filesDir.usableSpace) }
                delay(30_000)
            }
        }
        viewModelScope.launch {
            desk.status.collect { link?.send(RemoteMsg.Status(it)) }
        }
    }

    fun start() = rig.start()

    fun stop() = rig.stop()

    /** Nút trên chính máy chụp đi chung đường với lệnh từ xa. */
    fun press(msg: RemoteMsg) = desk.handle(msg)

    override fun onCleared() {
        rig.close()
        tone?.release()
        // Đóng socket ngoài main thread; viewModelScope lúc này đã hủy.
        app.scope.launch(Dispatchers.IO) { server.stop() }
    }

    /** Mở cổng trên địa chỉ Wi-Fi hiện tại; đổi mạng hay bật điểm phát sóng sau khi vào màn này thì tự mở lại. */
    private suspend fun keepServing() {
        var on: String? = null
        // Mở lại sau khi rớt mạng phải đúng cổng cũ, vì máy cầm tay đang tự nối lại vào cổng đó.
        var lastPort: Int? = null
        while (true) {
            val ip = myIp()
            if (ip != on) {
                try {
                    val port = if (ip == null) null else server.start(ip, listOfNotNull(lastPort) + RemotePair.PORTS).also { lastPort = it }
                    if (port == null) server.stop()
                    on = ip
                    _host.update { it.copy(pair = if (ip != null && port != null) RemotePair(ip, port, code) else null) }
                    app.log(if (ip == null) "Máy quay từ xa: chưa có mạng" else "Máy quay từ xa: chờ ở $ip:$port")
                } catch (e: IOException) {
                    _host.update { it.copy(pair = null) }
                    app.log("Máy quay từ xa: không mở được cổng: ${e.message}")
                }
            }
            delay(3_000)
        }
    }

    // --- Máy cầm tay ---

    override fun onOpen(link: RemoteLink) {
        synchronized(kept) {
            this.link = link
            _host.update { it.copy(peer = link.peerName) }
        }
        app.log("Máy quay từ xa: máy điều khiển đã nối")
        // Nối lại sau khi rớt mạng: gửi lại trạng thái và danh sách đã chụp, để không sót ảnh nào.
        link.send(RemoteMsg.Status(desk.status.value))
        synchronized(kept) { kept.values.map { it.info } }.takeLast(RESEND).forEach { link.send(RemoteMsg.Shot(it)) }
    }

    override fun onClosed(link: RemoteLink) {
        synchronized(kept) {
            if (this.link !== link) return // đã có kết nối mới thay
            this.link = null
            _host.update { it.copy(peer = null) }
        }
        app.log("Máy quay từ xa: máy điều khiển đã ngắt")
    }

    override fun onPacket(link: RemoteLink, packet: Packet) {
        when (val msg = (packet as? Packet.Control)?.msg ?: return) {
            is RemoteMsg.WantPreview -> sendPreview(link, msg.shotId)
            is RemoteMsg.Fetch -> {
                val k = synchronized(kept) { kept[msg.shotId] }
                if (k == null) link.send(RemoteMsg.FileEnd(msg.shotId, false)) else link.sendFile(k.info.id, k.info.bytes, k.open)
            }
            else -> viewModelScope.launch { desk.handle(msg) }
        }
    }

    private fun sendPreview(link: RemoteLink, id: String) {
        val k = synchronized(kept) { kept[id] } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                k.preview()?.let { link.sendPreview(id, jpeg(it, 85)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                app.log("Máy quay từ xa: không dựng được ảnh xem nhanh: ${e.javaClass.simpleName}")
            }
        }
    }

    // --- Camera ---

    override fun onFrame(frame: Bitmap) {
        _frame.value = frame
        val l = link ?: return
        if (l.wantsFrame) l.offerFrame(jpeg(frame, 60))
    }

    override fun onStatus(change: (CamStatus) -> CamStatus) = desk.update(change)

    override fun onPhoto(file: File?) {
        desk.onPhotoDone()
        val takenAt = System.currentTimeMillis()
        if (file == null) return
        // Phạm vi cả app: rời màn ngay sau khi bấm vẫn lưu xong ảnh.
        app.scope.launch(Dispatchers.IO) {
            try {
                val name = "TetherLUT_${ShotNames.stamp(takenAt)}.jpg"
                val k = app.shotKeeper.photo(file, name, takenAt)
                if (!k.inGallery) problem("Ảnh đã vào buổi nhưng chưa chép được vào Thư viện")
                add(
                    Kept(
                        ShotInfo(UUID.randomUUID().toString(), ShotKind.PHOTO, k.file.name, k.file.length(), takenAt),
                        { k.file.inputStream() },
                        { ImageLoader.decodeSampled(k.file, PREVIEW_EDGE) },
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                app.log("Máy quay từ xa: không lưu được ảnh: $e")
                problem("Không lưu được ảnh vừa chụp")
            } finally {
                file.delete()
            }
        }
    }

    override fun onRecording(ms: Long) = desk.onRecording(ms)

    override fun onRecorded(uri: Uri?, name: String, bytes: Long, ms: Long) {
        desk.onRecordingEnded()
        if (uri == null) return
        app.log("Máy quay từ xa: đã lưu clip $name, ${ms / 1000} giây")
        val resolver = app.contentResolver
        app.scope.launch(Dispatchers.IO) {
            // Cỡ tệp thật (CameraX còn ghi thêm phần đầu tệp sau con số thống kê).
            val size = try {
                resolver.openFileDescriptor(uri, "r")?.use { it.statSize }?.takeIf { it > 0 }
            } catch (e: Exception) {
                null
            } ?: bytes
            add(
                Kept(
                    ShotInfo(UUID.randomUUID().toString(), ShotKind.VIDEO, name, size, System.currentTimeMillis() - ms, ms),
                    { resolver.openInputStream(uri) ?: throw FileNotFoundException() },
                    { clipFrame(uri) },
                ),
            )
        }
    }

    override fun onProblem(textVi: String) = problem(textVi)

    // --- Máy ảnh cắm cáp ---

    override fun onCameraFrame(jpeg: ByteArray) {
        // Máy ảnh đã gửi sẵn JPEG: chuyển nguyên cho máy cầm tay, khỏi nén lại.
        link?.let { if (it.wantsFrame) it.offerFrame(jpeg) }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.let { _frame.value = it }
    }

    override fun onCameraShot(shot: StoredShot) = add(
        Kept(
            ShotInfo(UUID.randomUUID().toString(), ShotKind.PHOTO, shot.name, shot.file.length(), shot.takenAtMs),
            { shot.file.inputStream() },
            { ImageLoader.decodeSampled(shot.file, PREVIEW_EDGE) },
        ),
    )

    override fun onCameraClip(ms: Long, lastFrame: ByteArray?) = add(
        Kept(
            ShotInfo(UUID.randomUUID().toString(), ShotKind.VIDEO, "Clip", 0, System.currentTimeMillis() - ms, ms, onCard = true),
            { throw FileNotFoundException("clip nằm trong thẻ máy ảnh") },
            { lastFrame?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } },
        ),
    )

    private fun problem(textVi: String) {
        app.showMessage(textVi)
        link?.send(RemoteMsg.Problem(textVi))
    }

    private fun add(k: Kept) {
        synchronized(kept) { kept[k.info.id] = k }
        _shots.value = synchronized(kept) { kept.size }
        link?.send(RemoteMsg.Shot(k.info))
    }

    private fun clipFrame(uri: Uri): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(app, uri)
            r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, PREVIEW_EDGE, PREVIEW_EDGE)
        } finally {
            r.release()
        }
    }

    private fun battery(): Int? = (app.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager)
        ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 1..100 }

    private fun jpeg(b: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream(b.width * b.height / 6).also { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    private companion object {
        const val PREVIEW_EDGE = 1600
        const val RESEND = 60
    }
}
