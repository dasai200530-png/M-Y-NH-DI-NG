package com.tetherlut.edit

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AdjustGroup { COLOR, BEAUTY }

enum class Adjust(
    val min: Float,
    val max: Float,
    val default: Float,
    val labelVi: String,
    val group: AdjustGroup = AdjustGroup.COLOR,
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
    SKIN_SMOOTH(0f, 100f, 0f, "Mịn da", AdjustGroup.BEAUTY),
    SKIN_WHITEN(0f, 100f, 0f, "Trắng da", AdjustGroup.BEAUTY),
    FACE_SLIM(0f, 100f, 0f, "Thon mặt", AdjustGroup.BEAUTY),
    CHIN_V(0f, 100f, 0f, "Cằm V", AdjustGroup.BEAUTY),
    EYE_ENLARGE(0f, 100f, 0f, "Mắt to", AdjustGroup.BEAUTY),
    NOSE_SLIM(0f, 100f, 0f, "Mũi nhỏ", AdjustGroup.BEAUTY),
    ;

    companion object {
        val color: List<Adjust> = entries.filter { it.group == AdjustGroup.COLOR }
        val beauty: List<Adjust> = entries.filter { it.group == AdjustGroup.BEAUTY }
    }
}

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
) {
    fun with(adjust: Adjust, value: Float): EditLayer =
        if (value.isNaN()) this else copy(values = values + (adjust to value.coerceIn(adjust.min, adjust.max)))

    fun without(adjust: Adjust): EditLayer = copy(values = values - adjust)

    fun withLut(ref: LutRef?): EditLayer = copy(lutId = ref)

    /** Per-face override of a BEAUTY item; face = 0-based face index. */
    fun withFace(face: Int, a: Adjust, v: Float): EditLayer =
        if (a.group != AdjustGroup.BEAUTY || v.isNaN()) {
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

    val isEmpty: Boolean get() = lutId == null && values.isEmpty() && faces.isEmpty()
}

data class EditParams(
    val lutId: String?,
    val values: Map<Adjust, Float>,
    val faces: Map<Int, Map<Adjust, Float>> = emptyMap(),
) {
    operator fun get(a: Adjust): Float = values[a] ?: a.default

    fun forFace(face: Int, a: Adjust): Float = faces[face]?.get(a) ?: get(a)

    companion object {
        val DEFAULT = EditParams(null, emptyMap())
    }
}

/** Later layers override earlier ones, per item. */
fun resolve(vararg layers: EditLayer): EditParams {
    var lutId: String? = null
    val values = mutableMapOf<Adjust, Float>()
    val faces = mutableMapOf<Int, MutableMap<Adjust, Float>>()
    for (layer in layers) {
        when (val ref = layer.lutId) {
            is LutRef.Use -> lutId = ref.id
            LutRef.None -> lutId = null
            null -> Unit
        }
        values.putAll(layer.values)
        for ((face, m) in layer.faces) faces.getOrPut(face) { mutableMapOf() }.putAll(m)
    }
    return EditParams(lutId, values, faces)
}

val EditJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}
