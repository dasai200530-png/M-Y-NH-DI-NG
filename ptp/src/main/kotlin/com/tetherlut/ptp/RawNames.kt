package com.tetherlut.ptp

object RawNames {
    val RAW_EXTENSIONS: Set<String> = setOf("ARW", "CR2", "CR3", "NEF", "NRW")
    private val JPEG_EXTENSIONS = setOf("JPG", "JPEG")

    private fun ext(name: String): String =
        if (name.contains('.')) name.substringAfterLast('.').uppercase() else ""

    fun isRaw(name: String): Boolean = ext(name) in RAW_EXTENSIONS
    fun isJpeg(name: String): Boolean = ext(name) in JPEG_EXTENSIONS
    fun baseName(name: String): String = name.substringBeforeLast('.')
}

/** `DSC01234.JPG` -> `DSC01234.ARW`; tên không có đuôi .JPG thì null. */
fun rawNameForSony(jpegName: String): String? {
    if (!jpegName.endsWith(".JPG", ignoreCase = true)) return null
    return RawNames.baseName(jpegName) + ".ARW"
}

/** Ghép JPEG với RAW cùng baseName; chờ RAW tối đa [waitMs]. Khoá JPEG là đối tượng bất kỳ. */
class RawPairer(private val clock: () -> Long, private val waitMs: Long = 2000) {
    private class Pending(val key: Any, val name: String, val arrivedAt: Long)

    private val jpegs = ArrayList<Pending>()
    private class RawEntry(val name: String, val arrivedAt: Long)

    private val raws = HashMap<String, RawEntry>()

    private fun evictOldRaws(now: Long) {
        raws.values.removeAll { now - it.arrivedAt > RAW_TTL_MS }
    }

    fun onJpeg(key: Any, name: String) {
        val now = clock()
        evictOldRaws(now)
        jpegs.add(Pending(key, name, now))
    }

    fun onRaw(name: String) {
        val now = clock()
        evictOldRaws(now)
        raws[RawNames.baseName(name).lowercase()] = RawEntry(name, now)
    }

    /** FIFO nghiêm ngặt: chỉ nhả JPEG từ đầu hàng; JPEG đầu còn chờ thì giữ các JPEG sau. */
    fun ready(): List<Pair<Any, String?>> {
        val now = clock()
        evictOldRaws(now)
        val out = ArrayList<Pair<Any, String?>>()
        while (jpegs.isNotEmpty()) {
            val p = jpegs.first()
            val raw = raws.remove(RawNames.baseName(p.name).lowercase())
            if (raw != null) {
                out.add(p.key to raw.name)
            } else if (now - p.arrivedAt > waitMs) {
                out.add(p.key to null)
            } else {
                break
            }
            jpegs.removeAt(0)
        }
        return out
    }

    private companion object {
        const val RAW_TTL_MS = 60_000L
    }
}
