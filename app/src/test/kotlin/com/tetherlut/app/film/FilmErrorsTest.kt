package com.tetherlut.app.film

import androidx.media3.common.PlaybackException
import androidx.media3.transformer.ExportException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bảng mã phải khớp hằng số thật của Media3; đổi phiên bản thư viện mà lệch thì test này báo. */
class FilmErrorsTest {
    @Test
    fun `loi tao phim noi dung viec can lam`() {
        assertTrue("thẻ nhớ" in FilmErrors.messageVi(ExportException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertTrue("quyền" in FilmErrors.messageVi(ExportException.ERROR_CODE_IO_NO_PERMISSION))
        assertTrue("1080p" in FilmErrors.messageVi(ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertTrue("không ghi được" in FilmErrors.messageVi(ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED))
        assertTrue("màu" in FilmErrors.messageVi(ExportException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED))
        assertTrue("âm thanh" in FilmErrors.messageVi(ExportException.ERROR_CODE_AUDIO_PROCESSING_FAILED))
        assertTrue("bộ nhớ" in FilmErrors.messageVi(ExportException.ERROR_CODE_MUXING_FAILED))
        assertEquals("Không dựng được video, xem log", FilmErrors.messageVi(ExportException.ERROR_CODE_UNSPECIFIED))
    }

    @Test
    fun `loi phat thu khong lam nguoi dung tuong hong phim`() {
        assertTrue("thẻ nhớ" in FilmErrors.previewVi(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertTrue("quyền" in FilmErrors.previewVi(PlaybackException.ERROR_CODE_IO_NO_PERMISSION))
        assertTrue("từng khung hình" in FilmErrors.previewVi(PlaybackException.ERROR_CODE_DECODING_FAILED))
    }
}
