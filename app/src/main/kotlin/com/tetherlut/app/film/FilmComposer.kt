package com.tetherlut.app.film

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.tetherlut.edit.film.FilmClip
import com.tetherlut.edit.film.FilmProject
import com.tetherlut.edit.film.FilmRules
import com.tetherlut.edit.film.FilmSound
import java.io.File

/** Nhạc đã sẵn sàng để ghép: tệp thật, độ dài và chỗ bắt đầu trong tệp. */
class FilmTrack(val file: File, val fileMs: Long, val startMs: Long, val volume: Float)

/** Phim → [Composition] của Media3: một dãy clip và (nếu có) một dãy nhạc chạy song song. */
@OptIn(UnstableApi::class)
object FilmComposer {
    fun mediaItem(c: FilmClip): MediaItem = MediaItem.Builder()
        .setUri(Uri.parse(c.uri))
        .setMediaId(c.id)
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(c.inMs)
                // Dùng tới hết clip thì để trống, tránh hụt khung cuối khi độ dài đọc được bị làm tròn.
                .setEndPositionMs(if (c.outMs >= c.durationMs) C.TIME_END_OF_SOURCE else c.outMs)
                .build(),
        )
        .build()

    /** [beauty] = null khi phim không làm đẹp. [paint] cho màu, khung và logo của từng clip. */
    fun compose(p: FilmProject, track: FilmTrack?, beauty: FilmEffect.Beauty? = null, paint: (FilmClip) -> FilmPaint): Composition {
        val clips = p.clips.map { c ->
            val look = paint(c)
            val video = buildList<Effect> {
                if (c.speed != 1f) add(SpeedChangeEffect(c.speed))
                if (FilmRules.dropsFrames(c)) add(FrameDropEffect.createDefaultFrameDropEffect(FilmRules.FPS.toFloat()))
                add(FilmEffect(beauty) { look })
            }
            val audio = buildList<AudioProcessor> {
                if (!c.audible) return@buildList
                // Kéo giãn tiếng theo đúng tốc độ hình, giữ cao độ nên giọng không bị the thé hay ồm.
                if (c.speed != 1f) add(SonicAudioProcessor().apply { setSpeed(c.speed) })
                if (p.clipVolume != 1f) add(GainProcessor { p.clipVolume })
            }
            EditedMediaItem.Builder(mediaItem(c)).setRemoveAudio(!c.audible).setEffects(Effects(audio, video)).build()
        }
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(clips).build())
        if (track != null) {
            val total = p.totalMs
            val passes = FilmSound.passes(track.fileMs, track.startMs, total)
            val inside = track.startMs > 0
            val items = passes.map { m ->
                val item = MediaItem.Builder()
                    .setUri(Uri.fromFile(track.file))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(m.startMs).setEndPositionMs(m.startMs + m.lengthMs).build(),
                    )
                    .build()
                val gain = GainProcessor { ms -> FilmSound.musicGain(m.offsetMs + ms, total, inside, track.volume) }
                EditedMediaItem.Builder(item).setRemoveVideo(true).setEffects(Effects(listOf(gain), emptyList())).build()
            }
            if (items.isNotEmpty()) sequences += EditedMediaItemSequence.Builder(items).build()
        }
        return Composition.Builder(sequences)
            // Clip không tiếng nằm trước clip có tiếng: vẫn phải có đường tiếng ngay từ đầu.
            .experimentalSetForceAudioTrack(p.clips.any { it.audible })
            .setHdrMode(
                if (p.clips.any { it.hdr }) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL else Composition.HDR_MODE_KEEP_HDR,
            )
            .build()
    }
}
