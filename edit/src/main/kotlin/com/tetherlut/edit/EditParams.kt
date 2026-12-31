package com.tetherlut.edit

import com.tetherlut.edit.crop.PhotoCrop
import com.tetherlut.edit.effects.LocalMask
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AdjustGroup { COLOR, BEAUTY, EFFECT }

enum class Adjust(
    val min: Float,
    val max: Float,
    val default: Float,
    val labelVi: String,
    val group: AdjustGroup = AdjustGroup.COLOR,
    val scope: BeautyScope? = null,
) {
    LUT_STRENGTH(0f, 100f, 100f, "Cường độ LUT"),
    EXPOSURE(-100f, 100f, 0f, "Phơi sáng"),
    CONTRAST(-100f, 100f, 0f, "Tương phản"),
    HIGHLIGHTS(-100f, 100f, 0f, "Vùng sáng"),
    SHADOWS(-100f, 100f, 0f, "Vùng tối"),
    TEMPERATURE(-100f, 100f, 0f, "Nhiệt độ màu"),
    TINT(-100f, 100f, 0f, "Tông màu"),
    SATURATION(-100f, 100f, 0f, "Độ bão hòa"),
    VIBRANCE(-100f, 100f, 0f, "Độ rực"),
    SHARPNESS(0f, 100f, 0f, "Độ nét"),
    NOISE_REDUCTION(0f, 100f, 0f, "Giảm nhiễu"),
    SKIN_SMOOTH(0f, 100f, 0f, "Mịn da", AdjustGroup.BEAUTY, BeautyScope.FACE),
    SKIN_WHITEN(0f, 100f, 0f, "Trắng da", AdjustGroup.BEAUTY, BeautyScope.FACE),
    FACE_SLIM(0f, 100f, 0f, "Thon mặt", AdjustGroup.BEAUTY, BeautyScope.FACE),
    CHIN_V(0f, 100f, 0f, "Cằm V", AdjustGroup.BEAUTY, BeautyScope.FACE),
    EYE_ENLARGE(0f, 100f, 0f, "Mắt to", AdjustGroup.BEAUTY, BeautyScope.FACE),
    NOSE_SLIM(0f, 100f, 0f, "Mũi nhỏ", AdjustGroup.BEAUTY, BeautyScope.FACE),
    BODY_SLIM(0f, 100f, 0f, "Thon người", AdjustGroup.BEAUTY, BeautyScope.PERSON),
    WAIST_SLIM(0f, 100f, 0f, "Thon eo", AdjustGroup.BEAUTY, BeautyScope.PERSON),
    ARM_SLIM(0f, 100f, 0f, "Thon tay", AdjustGroup.BEAUTY, BeautyScope.PERSON),
    LEG_LENGTHEN(0f, 100f, 0f, "Kéo chân", AdjustGroup.BEAUTY, BeautyScope.GLOBAL),
    CLOTHES_SMOOTH(0f, 100f, 0f, "Là phẳng áo", AdjustGroup.BEAUTY, BeautyScope.GLOBAL),
    TEETH_WHITEN(0f, 100f, 0f, "Trắng răng", AdjustGroup.BEAUTY, BeautyScope.FACE),
    EYE_BRIGHTEN(0f, 100f, 0f, "Sáng mắt", AdjustGroup.BEAUTY, BeautyScope.FACE),
    SKIN_EVEN(0f, 100f, 0f, "Đều màu", AdjustGroup.BEAUTY, BeautyScope.FACE),
    GRAIN(0f, 100f, 0f, "Hạt film", AdjustGroup.EFFECT),
    VIGNETTE(-100f, 100f, 0f, "Tối góc", AdjustGroup.EFFECT),
    LIGHT_LEAK(0f, 100f, 0f, "Lóa sáng", AdjustGroup.EFFECT),
    BG_BLUR(0f, 100f, 0f, "Xóa phông", AdjustGroup.EFFECT),
    BLOOM(0f, 100f, 0f, "Phát sáng", AdjustGroup.EFFECT),
    HALATION(0f, 100f, 0f, "Viền sáng", AdjustGroup.EFFECT),
    BW(0f, 100f, 0f, "Đen trắng", AdjustGroup.EFFECT),
    BW_TONE(-100f, 100f, 0f, "Tông đen trắng", AdjustGroup.EFFECT),
    SPLIT_AMOUNT(0f, 100f, 0f, "Tách tông", AdjustGroup.EFFECT),
    SPLIT_SHADOW_HUE(0f, 360f, 210f, "Màu vùng tối", AdjustGroup.EFFECT),
    SPLIT_HIGHLIGHT_HUE(0f, 360f, 40f, "Màu vùng sáng", AdjustGroup.EFFECT),
    CLARITY(-100f, 100f, 0f, "Rõ nét", AdjustGroup.EFFECT),
    DEHAZE(-100f, 100f, 0f, "Khử mờ", AdjustGroup.EFFECT),
    // HSL theo 8 dải màu (nhóm COLOR, cùng pipeline màu; giao diện hiện riêng ở mục HSL).
    HSL_RED_HUE(-100f, 100f, 0f, "Đỏ · Sắc độ"),
    HSL_RED_SAT(-100f, 100f, 0f, "Đỏ · Bão hòa"),
    HSL_RED_LUM(-100f, 100f, 0f, "Đỏ · Độ sáng"),
    HSL_ORANGE_HUE(-100f, 100f, 0f, "Cam · Sắc độ"),
    HSL_ORANGE_SAT(-100f, 100f, 0f, "Cam · Bão hòa"),
    HSL_ORANGE_LUM(-100f, 100f, 0f, "Cam · Độ sáng"),
    HSL_YELLOW_HUE(-100f, 100f, 0f, "Vàng · Sắc độ"),
    HSL_YELLOW_SAT(-100f, 100f, 0f, "Vàng · Bão hòa"),
    HSL_YELLOW_LUM(-100f, 100f, 0f, "Vàng · Độ sáng"),
    HSL_GREEN_HUE(-100f, 100f, 0f, "Xanh lá · Sắc độ"),
    HSL_GREEN_SAT(-100f, 100f, 0f, "Xanh lá · Bão hòa"),
    HSL_GREEN_LUM(-100f, 100f, 0f, "Xanh lá · Độ sáng"),
    HSL_AQUA_HUE(-100f, 100f, 0f, "Xanh ngọc · Sắc độ"),
    HSL_AQUA_SAT(-100f, 100f, 0f, "Xanh ngọc · Bão hòa"),
    HSL_AQUA_LUM(-100f, 100f, 0f, "Xanh ngọc · Độ sáng"),
    HSL_BLUE_HUE(-100f, 100f, 0f, "Xanh dương · Sắc độ"),
    HSL_BLUE_SAT(-100f, 100f, 0f, "Xanh dương · Bão hòa"),
    HSL_BLUE_LUM(-100f, 100f, 0f, "Xanh dương · Độ sáng"),
    HSL_PURPLE_HUE(-100f, 100f, 0f, "Tím · Sắc độ"),
    HSL_PURPLE_SAT(-100f, 100f, 0f, "Tím · Bão hòa"),
    HSL_PURPLE_LUM(-100f, 100f, 0f, "Tím · Độ sáng"),
    HSL_MAGENTA_HUE(-100f, 100f, 0f, "Hồng · Sắc độ"),
    HSL_MAGENTA_SAT(-100f, 100f, 0f, "Hồng · Bão hòa"),
    HSL_MAGENTA_LUM(-100f, 100f, 0f, "Hồng · Độ sáng"),
    ;

    companion object {
        val color: List<Adjust> = entries.filter { it.group == AdjustGroup.COLOR }
        val hsl: List<Adjust> = entries.filter { it.name.startsWith("HSL_") }
        /** Thanh chỉnh màu cơ bản (không gồm HSL). */
        val basicColor: List<Adjust> = color.filter { !it.name.startsWith("HSL_") }
        val beauty: List<Adjust> = entries.filter { it.group == AdjustGroup.BEAUTY }
        val effects: List<Adjust> = entries.filter { it.group == AdjustGroup.EFFECT }
    }
}

/** Where a BEAUTY item applies: per face, per detected person, or the whole photo. COLOR items have no scope. */
enum class BeautyScope { FACE, PERSON, GLOBAL }

/** One push-brush stroke: centre in (W,H) coordinates, radius and displacement as fractions of the long edge. */
@Serializable
data class PushStroke(val cx: Float, val cy: Float, val r: Float, val vx: Float, val vy: Float)

/** One restore dot (undoes warps under it): centre in (W,H) coordinates, radius as a fraction of the long edge. */
@Serializable
data class RestoreDot(val cx: Float, val cy: Float, val r: Float)

/** An inpainting patch: file id plus its frame in the rotated source image, normalized 0..1. */
@Serializable
data class PatchRef(val id: String, val x: Float, val y: Float, val w: Float, val h: Float)

@Serializable
sealed interface LutRef {
    @Serializable
    @SerialName("use")
    data class Use(val id: String) : LutRef

    @Serializable
    @SerialName("none")
    data object None : LutRef
}

/** One editing level. A null lutId / missing value means "inherit from the level above". */
@Serializable
data class EditLayer(
    val lutId: LutRef? = null,
    val values: Map<Adjust, Float> = emptyMap(),
    val faces: Map<Int, Map<Adjust, Float>> = emptyMap(),
    val people: Map<Int, Map<Adjust, Float>> = emptyMap(),
    val legStart: Float? = null,
    val pushes: List<PushStroke> = emptyList(),
    val restores: List<RestoreDot> = emptyList(),
    val patches: List<PatchRef> = emptyList(),
    /** Cắt và xoay thẳng; chỉ có nghĩa ở bậc ảnh (như nét đẩy). */
    val crop: PhotoCrop? = null,
    /** Vùng chỉnh cục bộ (tối đa 4). Ảnh chưa có vùng riêng thì theo combo của cả buổi. */
    val locals: List<LocalMask> = emptyList(),
    /** Bậc này đã tự quyết về vùng: [locals] trống nghĩa là không có vùng nào, không lấy của bậc trên. */
    val ownLocals: Boolean = false,
    /** Chỉnh riêng từng mặt / từng người và điểm chân đang có là do combo mang tới, đổi combo thì thay theo. */
    val fromCombo: Boolean = false,
) {
    fun with(adjust: Adjust, value: Float): EditLayer =
        if (value.isNaN()) this else copy(values = values + (adjust to value.coerceIn(adjust.min, adjust.max)))

    fun without(adjust: Adjust): EditLayer = copy(values = values - adjust)

    fun withLut(ref: LutRef?): EditLayer = copy(lutId = ref)

    /** Per-face override of a FACE-scope item; face = 0-based face index. */
    fun withFace(face: Int, a: Adjust, v: Float): EditLayer =
        if (a.scope != BeautyScope.FACE || v.isNaN()) {
            this
        } else {
            val cur = faces[face] ?: emptyMap()
            copy(faces = faces + (face to (cur + (a to v.coerceIn(a.min, a.max)))))
        }

    fun withoutFace(face: Int, a: Adjust): EditLayer {
        val cur = faces[face] ?: return this
        val left = cur - a
        return copy(faces = if (left.isEmpty()) faces - face else faces + (face to left))
    }

    /** Per-person override of a PERSON-scope item; person = 0-based body index. */
    fun withPerson(person: Int, a: Adjust, v: Float): EditLayer =
        if (a.scope != BeautyScope.PERSON || v.isNaN()) {
            this
        } else {
            val cur = people[person] ?: emptyMap()
            copy(people = people + (person to (cur + (a to v.coerceIn(a.min, a.max)))))
        }

    fun withoutPerson(person: Int, a: Adjust): EditLayer {
        val cur = people[person] ?: return this
        val left = cur - a
        return copy(people = if (left.isEmpty()) people - person else people + (person to left))
    }

    val isEmpty: Boolean
        get() = lutId == null && values.isEmpty() && faces.isEmpty() && people.isEmpty() && legStart == null &&
            pushes.isEmpty() && restores.isEmpty() && patches.isEmpty() && crop == null && locals.isEmpty() && !ownLocals
}

data class EditParams(
    val lutId: String?,
    val values: Map<Adjust, Float>,
    val faces: Map<Int, Map<Adjust, Float>> = emptyMap(),
    val people: Map<Int, Map<Adjust, Float>> = emptyMap(),
    val legStart: Float? = null,
    val pushes: List<PushStroke> = emptyList(),
    val restores: List<RestoreDot> = emptyList(),
    val patches: List<PatchRef> = emptyList(),
    val crop: PhotoCrop? = null,
    val locals: List<LocalMask> = emptyList(),
) {
    /** Có cắt hoặc xoay thật (khung khác cả ảnh hoặc góc khác 0). */
    val activeCrop: PhotoCrop? get() = crop?.takeUnless { it.isIdentity }

    operator fun get(a: Adjust): Float = values[a] ?: a.default

    fun forFace(face: Int, a: Adjust): Float = faces[face]?.get(a) ?: get(a)

    fun forPerson(person: Int, a: Adjust): Float = people[person]?.get(a) ?: get(a)

    companion object {
        val DEFAULT = EditParams(null, emptyMap())
    }
}

/**
 * Later layers override earlier ones, per item. Brush data (pushes, restores, patches) only has meaning on the
 * photo level, so it is taken from the last layer alone. Local masks come from the last layer that decides on them.
 */
fun resolve(vararg layers: EditLayer): EditParams {
    var lutId: String? = null
    val values = mutableMapOf<Adjust, Float>()
    val faces = mutableMapOf<Int, MutableMap<Adjust, Float>>()
    val people = mutableMapOf<Int, MutableMap<Adjust, Float>>()
    var legStart: Float? = null
    var locals = emptyList<LocalMask>()
    for (layer in layers) {
        when (val ref = layer.lutId) {
            is LutRef.Use -> lutId = ref.id
            LutRef.None -> lutId = null
            null -> Unit
        }
        values.putAll(layer.values)
        for ((face, m) in layer.faces) faces.getOrPut(face) { mutableMapOf() }.putAll(m)
        for ((person, m) in layer.people) people.getOrPut(person) { mutableMapOf() }.putAll(m)
        layer.legStart?.let { legStart = it }
        if (layer.locals.isNotEmpty() || layer.ownLocals) locals = layer.locals
    }
    val photo = layers.lastOrNull()
    return EditParams(
        lutId, values, faces, people, legStart,
        photo?.pushes ?: emptyList(), photo?.restores ?: emptyList(), photo?.patches ?: emptyList(),
        photo?.crop, locals,
    )
}

val EditJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}
