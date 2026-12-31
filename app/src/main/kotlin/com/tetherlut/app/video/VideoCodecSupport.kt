package com.tetherlut.app.video

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import com.tetherlut.edit.video.VideoSize

object VideoCodecSupport {
    /** 1080×1920 nếu có bộ mã hóa H.264 nhận Surface và kích thước đó, nếu không 720×1280, nếu không null. */
    fun chooseSize(): VideoSize? {
        val avc = MediaFormat.MIMETYPE_VIDEO_AVC
        val usable = try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(avc, ignoreCase = true) } &&
                    try {
                        info.getCapabilitiesForType(avc).colorFormats
                            .contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    } catch (e: IllegalArgumentException) {
                        false
                    }
            }
        } catch (e: Exception) {
            emptyList()
        }
        return VideoSize.choose { w, h ->
            usable.any { info ->
                try {
                    info.getCapabilitiesForType(avc).videoCapabilities?.isSizeSupported(w, h) == true
                } catch (e: IllegalArgumentException) {
                    false
                }
            }
        }
    }
}
