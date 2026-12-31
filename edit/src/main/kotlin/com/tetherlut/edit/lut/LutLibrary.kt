package com.tetherlut.edit.lut

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.TextSearch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

@Serializable
data class LutGroup(val id: String, val name: String)

@Serializable
data class LutEntry(
    val id: String,
    val name: String,
    val groupId: String,
    val favorite: Boolean = false,
    val contentHash: String,
)

data class ImportResult(val added: List<LutEntry>, val errors: List<String>)

@Serializable
private data class LutIndex(
    val groups: List<LutGroup>,
    val entries: List<LutEntry>,
    /** Các bộ LUT kèm app đã chép vào thư viện: mỗi bộ chỉ thêm một lần, người dùng xóa thì không hiện lại. */
    val packs: List<String> = emptyList(),
)

/**
 * Thư viện LUT: `dir/luts.json` (nhóm + mục) và `dir/<id>.cube`. An toàn đa luồng: mọi hàm public đồng bộ
 * trên chính đối tượng (danh sách trả về là bản bất biến).
 */
class LutLibrary(
    private val dir: File,
    private val cacheBudgetBytes: Long = DEFAULT_CACHE_BUDGET_BYTES,
) {
    var groups: List<LutGroup> = emptyList()
        @Synchronized get
        private set
    var entries: List<LutEntry> = emptyList()
        @Synchronized get
        private set

    private var packs: List<String> = emptyList()

    /** LRU theo thứ tự truy cập; tổng byte float (`data.size * 4`) không vượt [cacheBudgetBytes]. */
    private val cache = LinkedHashMap<String, CubeLut>(16, 0.75f, true)

    /** Tổng byte dữ liệu float của các LUT đang giữ trong cache. */
    var cachedBytes: Long = 0
        @Synchronized get
        private set

    private val indexFile get() = File(dir, "luts.json")

    @Synchronized
    fun load() {
        cache.clear()
        cachedBytes = 0
        if (indexFile.isFile) {
            val index = EditJson.decodeFromString<LutIndex>(indexFile.readText(Charsets.UTF_8))
            groups = index.groups
            entries = index.entries
            packs = index.packs
            if (addPacks()) save()
            return
        }
        dir.mkdirs()
        groups = listOf(LutGroup(BUILTIN_GROUP, "Có sẵn"), LutGroup(UNGROUPED_GROUP, "Chưa phân nhóm"))
        entries = emptyList()
        val built = BuiltInLuts.all.map { (name, lut) ->
            writeCube(lut.toCubeText().toByteArray(Charsets.UTF_8), name, BUILTIN_GROUP)
        }
        entries = built
        packs = emptyList()
        addPacks()
        save()
    }

    /**
     * Chép các bộ LUT kèm app chưa có trong thư viện (cả khi nâng cấp từ bản cũ). Mỗi bộ chỉ thêm một lần. Trả true nếu
     * có thêm.
     */
    private fun addPacks(): Boolean {
        var changed = false
        if (NATURE_GROUP !in packs) {
            addPack(NATURE_GROUP, NATURE_GROUP, "Thiên nhiên", NatureLuts.all)
            changed = true
        }
        if (CAMERA_PACK !in packs) {
            CameraLuts.packs.forEach { addPack(CAMERA_PACK, it.groupId, it.groupName, it.luts) }
            changed = true
        }
        return changed
    }

    private fun addPack(pack: String, groupId: String, groupName: String, luts: List<Pair<String, CubeLut>>) {
        if (groups.none { it.id == groupId }) {
            // Nhóm kèm app đứng ngay sau "Có sẵn", theo đúng thứ tự khai báo, trước nhóm của người dùng.
            val after = groups.indexOfLast { it.id == BUILTIN_GROUP || it.id == NATURE_GROUP || it.id.startsWith(CAMERA_PREFIX) } + 1
            groups = groups.toMutableList().also { it.add(after, LutGroup(groupId, groupName)) }
        }
        entries = entries + luts.map { (name, lut) -> writeCube(lut.toCubeText().toByteArray(Charsets.UTF_8), name, groupId) }
        if (pack !in packs) packs = packs + pack
    }

    @Synchronized
    fun importCube(fileName: String, bytes: ByteArray, groupId: String): LutEntry {
        require(groups.any { it.id == groupId }) { "Nhóm không tồn tại: $groupId" }
        val lut = CubeParser.parse(String(bytes, Charsets.UTF_8))
        val name = lut.title?.takeIf { it.isNotBlank() } ?: baseName(fileName)
        val entry = writeCube(bytes, name, groupId)
        entries = entries + entry
        save()
        return entry
    }

    /** Nội dung tệp .cube của LUT [id], để gửi kèm combo. null khi LUT đã xóa. */
    @Synchronized
    fun bytes(id: String): ByteArray? =
        if (entries.none { it.id == id }) null else File(dir, "$id.cube").takeIf { it.isFile }?.readBytes()

    /** LUT đi kèm combo: máy đã có đúng LUT này thì dùng lại, chưa có thì thêm vào nhóm [group] (tạo nếu chưa có). */
    @Synchronized
    fun importShared(name: String, bytes: ByteArray, group: String): LutEntry {
        val hash = sha16(bytes)
        entries.firstOrNull { it.contentHash == hash }?.let { return it }
        CubeParser.parse(String(bytes, Charsets.UTF_8))
        val target = groupByName(group) ?: createGroup(group)
        val entry = writeCube(bytes, name.ifBlank { "LUT" }, target.id)
        entries = entries + entry
        save()
        return entry
    }

    @Synchronized
    fun importZip(input: InputStream, groupId: String): ImportResult {
        val added = ArrayList<LutEntry>()
        val errors = ArrayList<String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val path = e.name.replace('\\', '/')
                val segments = path.split('/').filter { it.isNotEmpty() && it != "." }
                val file = segments.lastOrNull() ?: continue
                if (segments.any { it == "__MACOSX" || it.startsWith(".") && it != ".." }) continue
                if (!file.endsWith(".cube", ignoreCase = true)) continue
                try {
                    val bytes = readLimited(zip)
                    added += importCube(file, bytes, groupId)
                } catch (ex: LutFormatException) {
                    errors += "$file: ${ex.messageVi}"
                }
            }
        }
        return ImportResult(added, errors)
    }

    @Synchronized
    fun createGroup(name: String): LutGroup {
        val g = LutGroup(UUID.randomUUID().toString(), name.trim())
        groups = groups + g
        save()
        return g
    }

    /** Nhóm có tên đúng bằng [name] (so khớp nguyên văn), null nếu chưa có. */
    @Synchronized
    fun groupByName(name: String): LutGroup? = groups.firstOrNull { it.name == name }

    @Synchronized
    fun renameGroup(id: String, name: String) {
        groups = groups.map { if (it.id == id) it.copy(name = name.trim()) else it }
        save()
    }

    @Synchronized
    fun deleteGroup(id: String) {
        require(id != UNGROUPED_GROUP) { "Không thể xóa nhóm Chưa phân nhóm." }
        groups = groups.filter { it.id != id }
        entries = entries.map { if (it.groupId == id) it.copy(groupId = UNGROUPED_GROUP) else it }
        save()
    }

    @Synchronized
    fun moveGroup(id: String, toIndex: Int) {
        val g = groups.firstOrNull { it.id == id } ?: return
        val rest = groups.filter { it.id != id }
        groups = rest.toMutableList().also { it.add(toIndex.coerceIn(0, rest.size), g) }
        save()
    }

    @Synchronized
    fun rename(id: String, name: String) = updateEntry(id) { it.copy(name = name.trim()) }

    @Synchronized
    fun move(id: String, groupId: String) {
        require(groups.any { it.id == groupId }) { "Nhóm không tồn tại: $groupId" }
        updateEntry(id) { it.copy(groupId = groupId) }
    }

    @Synchronized
    fun setFavorite(id: String, favorite: Boolean) = updateEntry(id) { it.copy(favorite = favorite) }

    @Synchronized
    fun delete(id: String) {
        if (entries.none { it.id == id }) return
        entries = entries.filter { it.id != id }
        uncache(id)
        save()
        File(dir, "$id.cube").delete()
    }

    @Synchronized
    fun get(id: String): CubeLut? {
        cache[id]?.let { return it }
        if (entries.none { it.id == id }) return null
        val f = File(dir, "$id.cube")
        if (!f.isFile) return null
        val lut = try {
            CubeParser.parse(f.readText(Charsets.UTF_8))
        } catch (_: LutFormatException) {
            return null
        }
        cache[id] = lut
        cachedBytes += lutBytes(lut)
        val iter = cache.entries.iterator()
        while (cachedBytes > cacheBudgetBytes && iter.hasNext()) {
            val eldest = iter.next()
            cachedBytes -= lutBytes(eldest.value)
            iter.remove()
        }
        return lut
    }

    private fun uncache(id: String) {
        cache.remove(id)?.let { cachedBytes -= lutBytes(it) }
    }

    private fun lutBytes(lut: CubeLut): Long = lut.data.size * 4L

    @Synchronized
    fun search(query: String): List<LutEntry> = entries.filter { TextSearch.matches(query, it.name) }

    /** Yêu thích trước, rồi theo tên (bỏ dấu). `groupId = null` lấy tất cả nhóm. */
    @Synchronized
    fun ordered(groupId: String?): List<LutEntry> =
        entries.filter { groupId == null || it.groupId == groupId }
            .sortedWith(compareByDescending<LutEntry> { it.favorite }.thenBy { TextSearch.normalize(it.name) })

    private fun updateEntry(id: String, f: (LutEntry) -> LutEntry) {
        entries = entries.map { if (it.id == id) f(it) else it }
        save()
    }

    private fun writeCube(bytes: ByteArray, name: String, groupId: String): LutEntry {
        val id = UUID.randomUUID().toString()
        AtomicFiles.write(File(dir, "$id.cube"), bytes)
        return LutEntry(id, name, groupId, false, sha16(bytes))
    }

    private fun save() {
        AtomicFiles.writeText(indexFile, EditJson.encodeToString(LutIndex(groups, entries, packs)))
    }

    private fun sha16(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)

    private fun baseName(fileName: String): String =
        fileName.replace('\\', '/').substringAfterLast('/').substringBeforeLast('.')

    private fun readLimited(zip: ZipInputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_CUBE_BYTES) throw LutFormatException("Tệp LUT quá lớn.")
        }
        return out.toByteArray()
    }

    companion object {
        const val BUILTIN_GROUP = "builtin"
        const val NATURE_GROUP = "nature"
        private const val CAMERA_PACK = "camera-1"
        private const val CAMERA_PREFIX = "cam-"
        const val UNGROUPED_GROUP = "ungrouped"
        private const val MAX_CUBE_BYTES = 64 * 1024 * 1024
        const val DEFAULT_CACHE_BUDGET_BYTES = 48L * 1024 * 1024
    }
}
