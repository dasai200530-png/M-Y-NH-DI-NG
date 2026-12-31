package com.tetherlut.app.ui.video

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Phát thử nhạc trong màn Video. Gọi từ luồng chính; không phát được thì im lặng chứ không làm hỏng màn hình. */
class MusicPlayer(context: Context, private val log: (String) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener {
            // Có cuộc gọi hay app khác phát: dừng hẳn, báo lại để nút trên màn hình đổi theo.
            if (it < 0) {
                interrupted = true
                val end = ended
                stop()
                end?.invoke()
            }
        }
        .build()
    private var player: MediaPlayer? = null
    private var ended: (() -> Unit)? = null

    /** Lần phát gần nhất bị app khác hay cuộc gọi chen ngang: đừng tự phát lại. */
    var interrupted = false
        private set

    /** Vị trí đang phát trong file, null khi không phát. */
    val positionMs: Int? get() = player?.let { p -> runCatching { if (p.isPlaying) p.currentPosition else null }.getOrNull() }

    /** Trả false khi không phát được file này. */
    suspend fun play(file: File, startMs: Long, volume: Float = 1f, onEnd: () -> Unit = {}): Boolean {
        stop()
        val p = MediaPlayer()
        player = p
        ended = onEnd
        interrupted = false
        return try {
            p.setAudioAttributes(attributes)
            withContext(Dispatchers.IO) {
                p.setDataSource(file.path)
                p.prepare()
            }
            // Trong lúc chờ mở file, người dùng có thể đã bấm dừng.
            if (player !== p) return false
            p.setOnCompletionListener {
                if (player === p) stop()
                onEnd()
            }
            if (startMs > 0) p.seekTo(startMs, MediaPlayer.SEEK_CLOSEST)
            p.setVolume(volume, volume)
            audio?.requestAudioFocus(focus)
            p.start()
            true
        } catch (e: Exception) {
            if (player === p) player = null
            p.release()
            if (e is kotlinx.coroutines.CancellationException) throw e
            log("Nhạc: không phát thử được ${e.javaClass.simpleName}")
            false
        }
    }

    fun setVolume(v: Float) {
        runCatching { player?.setVolume(v, v) }
    }

    fun seek(ms: Long) {
        runCatching { player?.seekTo(ms, MediaPlayer.SEEK_CLOSEST) }
    }

    fun stop() {
        val p = player ?: return
        player = null
        ended = null
        runCatching { p.release() }
        audio?.abandonAudioFocusRequest(focus)
    }
}
