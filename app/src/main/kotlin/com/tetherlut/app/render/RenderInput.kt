package com.tetherlut.app.render

import com.tetherlut.edit.EditParams
import com.tetherlut.edit.beauty.BeautyPlan
import com.tetherlut.edit.beauty.PersonMask
import com.tetherlut.edit.lut.CubeLut

/**
 * Everything a renderer needs for one image: color params (the effects sliders are in them too), optional LUT,
 * optional beauty plan (null = none) and the person mask for the background blur (null = that effect is skipped).
 */
data class RenderInput(val params: EditParams, val lut: CubeLut?, val beauty: BeautyPlan?, val person: PersonMask? = null) {
    /** The beauty plan if it changes anything, else null (then the plain single color pass is used). */
    internal val activeBeauty: BeautyPlan? get() = beauty?.takeUnless { it.isIdentity }
}
