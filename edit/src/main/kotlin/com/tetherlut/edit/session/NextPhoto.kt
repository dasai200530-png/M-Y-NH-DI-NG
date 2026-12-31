package com.tetherlut.edit.session

import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.effects.LocalMath
import com.tetherlut.edit.resolve
import kotlinx.serialization.Serializable

/** Ảnh chụp tiếp theo tự nhận chỉnh gì khi về máy. */
@Serializable
enum class NextMode {
    /** Như ảnh vừa chỉnh gần nhất (mặc định). */
    LIKE_PHOTO,

    /** Combo đã chọn; chỉnh ảnh khác không làm đổi. */
    COMBO,

    /** Không chỉnh gì. */
    ORIGINAL,
}

/**
 * "Ảnh sau": chỉnh gắn vào từng ảnh mới về ([incoming]); ảnh đã chụp không bao giờ đổi theo.
 *
 * Ở chế độ [NextMode.LIKE_PHOTO], ảnh làm mẫu ([sourceId]) là ảnh được chỉnh màu / làm đẹp / hiệu ứng gần nhất, không
 * có thì là ảnh mới nhất. Chỉ mang màu và các thanh chung ([Combos.look]): khung cắt, vùng chỉnh, chỉnh riêng từng
 * người không tự theo sang vì ở ảnh sau người đã đứng chỗ khác. Chọn một combo thì mang đủ mọi thứ combo có.
 *
 * [Session.lutLocked] khóa lựa chọn này: chế độ không đổi được và chỉnh của ảnh mẫu được chép lại thành bản cố định,
 * nên sửa ảnh nào sau đó cũng không ảnh hưởng tới ảnh sau.
 */
object NextPhoto {
    fun mode(s: Session): NextMode = s.nextMode ?: if (s.nextCombo != null) NextMode.COMBO else NextMode.LIKE_PHOTO

    /** Ảnh làm mẫu cho "Như ảnh này" ([except]: bỏ qua ảnh vừa về); null khi buổi chưa có ảnh nào khác. */
    fun sourceId(s: Session, except: String? = null): String? =
        s.nextFrom?.takeIf { it != except && it in s.photos }
            ?: s.photos.values.filter { it.id != except }
                .maxWithOrNull(compareBy({ it.addedAtMs }, { it.captureTimeMs }))?.id

    fun like(s: Session, photoId: String): Session =
        if (s.lutLocked || photoId !in s.photos) {
            s
        } else {
            s.copy(nextMode = NextMode.LIKE_PHOTO, nextFrom = photoId, nextLut = null, nextCombo = null, nextComboName = null)
        }

    fun combo(s: Session, name: String, combo: EditLayer): Session =
        if (s.lutLocked) {
            s
        } else {
            s.copy(
                nextMode = NextMode.COMBO, nextFrom = null,
                nextLut = combo.lutId, nextCombo = combo.copy(lutId = null), nextComboName = name,
            )
        }

    fun original(s: Session): Session =
        if (s.lutLocked) {
            s
        } else {
            s.copy(nextMode = NextMode.ORIGINAL, nextFrom = null, nextLut = null, nextCombo = null, nextComboName = null)
        }

    fun toggleLock(s: Session): Session {
        if (mode(s) != NextMode.LIKE_PHOTO) return s.copy(lutLocked = !s.lutLocked)
        if (s.lutLocked) return s.copy(lutLocked = false, nextMode = NextMode.LIKE_PHOTO, nextLut = null, nextCombo = null)
        val look = sourceId(s)?.let { Combos.look(s, it) }
        return s.copy(
            lutLocked = true, nextMode = NextMode.LIKE_PHOTO,
            nextLut = look?.lutId, nextCombo = look?.let { EditLayer(values = it.values) },
        )
    }

    /**
     * Ảnh [photoId] vừa được thêm vào buổi nhận chỉnh của "ảnh sau". Chỉ ghi phần khác với những gì ảnh đã thừa hưởng
     * từ buổi và cảnh. Ảnh đã có chỉnh riêng thì giữ nguyên. Không ghi lịch sử (ảnh mới chưa có gì để hoàn tác).
     */
    fun incoming(s: Session, photoId: String): Session {
        val p = s.photos[photoId] ?: return s
        val mode = mode(s)
        // Đang khóa thì ảnh mẫu đứng yên; không khóa thì ảnh vừa về (mang đúng chỉnh của ảnh mẫu) thành ảnh mẫu mới.
        val next = if (mode == NextMode.LIKE_PHOTO && !s.lutLocked) s.copy(nextFrom = photoId) else s
        if (!p.layer.isEmpty) return next
        val look = when (mode) {
            NextMode.ORIGINAL -> EditLayer(lutId = LutRef.None)
            NextMode.COMBO -> fixedLook(s)
            NextMode.LIKE_PHOTO -> (if (s.lutLocked) fixedLook(s) else null)
                ?: sourceId(s, except = photoId)?.let { Combos.look(s, it) }
        } ?: return next
        val inherited = resolve(s.recipeLayer, SessionOps.sceneOf(s, photoId).layer)
        val values = (inherited.values.keys + look.values.keys)
            .associateWith { look.values[it] ?: it.default }
            .filter { (a, v) -> v != inherited[a] }
        val lut = look.lutId?.takeIf { (it as? LutRef.Use)?.id != inherited.lutId }
        val layer = EditLayer(
            lutId = lut, values = values, faces = look.faces, people = look.people, legStart = look.legStart, crop = look.crop,
            locals = look.locals.take(LocalMath.MAX_LOCALS).map { it.copy(fromCombo = true) },
            ownLocals = mode != NextMode.LIKE_PHOTO && look.locals.isEmpty() && inherited.locals.isNotEmpty(),
            fromCombo = look.faces.isNotEmpty() || look.people.isNotEmpty() || look.legStart != null,
        )
        if (layer.copy(fromCombo = false).isEmpty) return next
        return next.copy(photos = s.photos + (photoId to p.copy(layer = layer)))
    }

    /** Đổi LUT của riêng ảnh [photoId] (một mục hoàn tác); ảnh sau có theo hay không là do chế độ đang chọn. */
    fun chooseLut(s: Session, photoId: String, ref: LutRef): Session {
        val p = s.photos[photoId] ?: return s
        if (p.layer.lutId == ref) return s
        return SessionOps.edit(s, EditTarget.PHOTO, photoId) { it.withLut(ref) }
    }

    /**
     * Màu của ảnh [photoId] cho cả buổi: thành LUT của buổi, bỏ LUT riêng của từng ảnh và từng cảnh, bỏ tên combo cả
     * buổi (màu không còn đúng combo). Đang khóa thì không đổi gì.
     */
    fun lutForAll(s: Session, photoId: String): Session {
        if (s.lutLocked || photoId !in s.photos) return s
        val id = SessionOps.resolvedParams(s, photoId).lutId
        return s.copy(
            recipeName = null,
            recipeLayer = s.recipeLayer.copy(lutId = id?.let { LutRef.Use(it) }),
            scenes = s.scenes.map { it.copy(layer = it.layer.copy(lutId = null)) },
            photos = s.photos.mapValues { (_, p) -> p.copy(layer = p.layer.copy(lutId = null)) },
        )
    }

    /** Ảnh [photoId] vừa đổi từ [before] sang [after]: phần mang theo được có đổi thì nó thành ảnh mẫu. */
    internal fun touched(before: Session, after: Session, photoId: String): Session {
        if (after.lutLocked || after.nextFrom == photoId || mode(after) != NextMode.LIKE_PHOTO) return after
        val a = before.photos[photoId]?.layer ?: return after
        val b = after.photos[photoId]?.layer ?: return after
        return if (a.values == b.values && a.lutId == b.lutId) after else after.copy(nextFrom = photoId)
    }

    private fun fixedLook(s: Session): EditLayer? = s.nextCombo?.copy(lutId = s.nextLut)
}
