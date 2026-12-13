package com.tetherlut.edit.video

import kotlinx.serialization.Serializable

enum class Transition { CROSSFADE, DIP_BLACK, SLIDE_UP }

/** Tâm cửa sổ mong muốn (chuẩn hoá 0..1) và độ phóng đầu/cuối. */
data class Motion(
    val zoomFrom: Float,
    val zoomTo: Float,
    val fromX: Float,
    val fromY: Float,
    val toX: Float,
    val toY: Float,
)

@Serializable
enum class VideoStyle(
    val labelVi: String,
    val transition: Transition,
    val transitionMs: Int,
    val perItemMs: Int,
    val motions: List<Motion>,
) {
    NHE_NHANG(
        "Nhẹ nhàng", Transition.CROSSFADE, 800, 3000,
        listOf(
            Motion(1.00f, 1.10f, 0.5f, 0.5f, 0.5f, 0.5f),
            Motion(1.10f, 1.00f, 0.5f, 0.5f, 0.5f, 0.5f),
        ),
    ),
    DIEN_ANH(
        "Điện ảnh", Transition.DIP_BLACK, 1000, 3500,
        listOf(
            Motion(1.05f, 1.15f, 0.35f, 0.5f, 0.65f, 0.5f),
            Motion(1.15f, 1.05f, 0.65f, 0.5f, 0.35f, 0.5f),
            Motion(1.05f, 1.12f, 0.5f, 0.40f, 0.5f, 0.60f),
        ),
    ),
    SOI_DONG(
        "Sôi động", Transition.SLIDE_UP, 450, 2000,
        listOf(
            Motion(1.00f, 1.08f, 0.5f, 0.5f, 0.5f, 0.5f),
            Motion(1.08f, 1.00f, 0.5f, 0.5f, 0.5f, 0.5f),
        ),
    ),
}
