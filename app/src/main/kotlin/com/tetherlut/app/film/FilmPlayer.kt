package com.tetherlut.app.film

import android.content.Context
import android.graphics.Bitmap
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.FilmSpot

/** Phát thử phim ngay trên màn hình với đúng màu và khung sẽ xuất. Chỉ gọi từ luồng chính. */
@OptIn(UnstableApi::class)
class FilmPlayer(private val context: Context, private val log: (String) -> Unit) {
    interface Events {
        /** Khung hình đầu tiên đã lên màn hình. */
        fun onShown()

        /** Đang phát clip thứ [index]. */
        fun onClip(index: Int)
        fun onEnd()

        /** Phát lỗi, theo `PlaybackException.errorCode`. */
        fun onError(code: Int)
    }

    private var exo: ExoPlayer? = null
    private var film = FilmProject()
    private var view: TextureView? = null

    val running: Boolean get() = exo != null

    /** Khung TextureView của màn hình; null khi màn đã đóng. */
    fun attach(v: TextureView?) {
        view = v
        exo?.setVideoTextureView(v)
    }

    /** [paint] được hỏi ở mỗi khung hình nên đổi màu lúc đang phát thấy ngay. [alone] = không có nhạc phát cùng. */
    fun start(p: FilmProject, from: FilmSpot, alone: Boolean, beauty: FilmEffect.Beauty?, paint: () -> FilmPaint, events: Events) {
        stop()
        film = p
        val player = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true)).build()
        exo = player
        val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        // Có nhạc thì MusicPlayer giữ audio focus; cả hai cùng xin sẽ tự ngắt nhau.
        player.setAudioAttributes(sound, alone)
        player.setHandleAudioBecomingNoisy(true)
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() = guard { events.onShown() }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = guard {
                apply(player, film.clips.getOrNull(player.currentMediaItemIndex) ?: return@guard)
                events.onClip(player.currentMediaItemIndex)
            }

            override fun onPlaybackStateChanged(playbackState: Int) = guard {
                if (playbackState == Player.STATE_ENDED) events.onEnd()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = guard {
                // Cuộc gọi đến hoặc rút tai nghe: coi như bấm dừng.
                if (!playWhenReady) events.onEnd()
            }

            override fun onPlayerError(error: PlaybackException) = guard {
                log("Phim: phát thử lỗi ${error.errorCodeName} (${error.cause?.javaClass?.simpleName})")
                events.onError(error.errorCode)
            }

            private inline fun guard(block: () -> Unit) {
                if (exo === player) block()
            }
        })
        player.setVideoEffects(listOf(FilmEffect(beauty, paint)))
        player.setMediaItems(p.clips.map(FilmComposer::mediaItem), from.index, from.sourceMs - p.clips[from.index].inMs)
        apply(player, p.clips[from.index])
        player.setVideoTextureView(view)
        player.prepare()
        player.play()
    }

    private fun apply(player: ExoPlayer, c: FilmClip) {
        player.setPlaybackSpeed(c.speed)
        player.volume = if (c.audible) film.clipVolume else 0f
    }

    /** Đổi độ to tiếng clip khi đang phát. */
    fun setClipVolume(v: Float) {
        film = film.copy(clipVolume = v)
        val player = exo ?: return
        apply(player, film.clips.getOrNull(player.currentMediaItemIndex) ?: return)
    }

    /** Chỗ đang phát. */
    fun spot(): FilmSpot? {
        val player = exo ?: return null
        val c = film.clips.getOrNull(player.currentMediaItemIndex) ?: return null
        return FilmSpot(player.currentMediaItemIndex, (c.inMs + player.currentPosition).coerceIn(c.inMs, c.outMs))
    }

    /** Hình đang hiện, để màn hình không nháy về khung cũ lúc dừng. */
    fun grab(): Bitmap? = runCatching { view?.takeIf { it.isAvailable }?.bitmap }.getOrNull()

    fun stop() {
        val player = exo ?: return
        exo = null
        runCatching { player.release() }.onFailure { log("Phim: đóng trình phát lỗi ${it.javaClass.simpleName}") }
    }
}
