package com.tetherlut.app.film

/** Mã lỗi của Media3 (ExportException và PlaybackException) → câu người dùng hiểu và làm theo được. */
object FilmErrors {
    const val BEAUTY = "Điện thoại không làm đẹp được video này. Đóng bớt app khác rồi thử lại, hoặc đưa các thanh Làm đẹp về 0."

    /** Lỗi khi tạo video, theo `ExportException.errorCode`. */
    fun messageVi(code: Int): String = when (code) {
        2005 -> "Không tìm thấy một clip hoặc bài nhạc. Tệp đã bị xóa hoặc thẻ nhớ đã rút ra."
        2006 -> "App mất quyền đọc một clip. Bỏ clip đó rồi thêm lại."
        in 2000..2999 -> "Không đọc được một clip hoặc bài nhạc"
        in 3000..3999 -> "Điện thoại này không đọc nổi một clip (thường là 4K 60 hình/giây hoặc 10 bit). Quay XAVC S 1080p rồi thử lại."
        in 4000..4999 -> "Điện thoại không ghi được video cỡ này, đóng bớt app khác rồi thử lại"
        in 5000..5999 -> "Lỗi khi áp màu lên video, xem log"
        in 6000..6999 -> "Lỗi khi ghép âm thanh. Thử tắt tiếng clip hoặc đổi nhạc."
        in 7000..7999 -> "Không ghi được tệp video, kiểm tra bộ nhớ trống"
        else -> "Không dựng được video, xem log"
    }

    /** Lỗi khi xem thử, theo `PlaybackException.errorCode`; phim vẫn có thể tạo được. */
    fun previewVi(code: Int): String = when (code) {
        2005 -> "Không tìm thấy clip này. Tệp đã bị xóa hoặc thẻ nhớ đã rút ra."
        2006 -> "App mất quyền đọc clip này. Bỏ clip rồi thêm lại."
        in 2000..2999 -> "Không mở được clip này"
        else -> "Điện thoại không phát thử được clip này, vẫn xem được từng khung hình"
    }
}
