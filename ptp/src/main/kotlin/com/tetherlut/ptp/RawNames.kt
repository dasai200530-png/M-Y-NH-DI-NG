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
    private val raws = HashMap<String, String>()

    fun onJpeg(key: Any, name: String) {
        jpegs.add(Pending(key, name, clock()))
    }

    fun onRaw(name: String) {
        raws[RawNames.baseName(name).lowercase()] = name
    }

    fun ready(): List<Pair<Any, String?>> {
        val now = clock()
        val out = ArrayList<Pair<Any, String?>>()
        val it = jpegs.iterator()
        while (it.hasNext()) {
            val p = it.next()
            val raw = raws.remove(RawNames.baseName(p.name).lowercase())
            if (raw != null) {
                out.add(p.key to raw)
                it.remove()
            } else if (now - p.arrivedAt > waitMs) {
                out.add(p.key to null)
                it.remove()
            }
        }
        return out
    }
}
