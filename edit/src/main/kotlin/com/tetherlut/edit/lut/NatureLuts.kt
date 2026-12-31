package com.tetherlut.edit.lut

/**
 * Bộ LUT "Thiên nhiên". Mỗi kiểu chỉnh riêng từng dải màu (lá, trời, biển, nắng) nên cảnh đổi hẳn mà da người vẫn giữ
 * tông: dải da ([LookEngine]) không bị xoay màu, chỉ chịu ánh sáng chung của kiểu đó.
 */
object NatureLuts {
    val all: List<Pair<String, CubeLut>> by lazy { looks.map { (name, look) -> name to look.lut(name) } }

    private val looks: List<Pair<String, Look>> = listOf(
        "Rừng xanh" to Look(
            contrast = .25f, shadow = rgb(-.012f, .006f, .004f), highlight = rgb(.012f, .006f, -.012f),
            bands = listOf(Band(95f, 62f, turn = 20f, sat = 1.2f, light = -.06f), Band(215f, 50f, sat = .9f)),
        ),
        "Biển trong" to Look(
            contrast = .12f, highlight = rgb(0f, .006f, .01f),
            bands = listOf(Band(205f, 55f, turn = -14f, sat = 1.3f, light = .05f), Band(100f, 45f, sat = 1.05f)),
        ),
        "Trời xanh" to Look(
            contrast = .28f, sat = 1.04f,
            bands = listOf(Band(215f, 50f, turn = 4f, sat = 1.35f, light = -.09f), Band(100f, 50f, sat = 1.12f)),
        ),
        "Hoàng hôn" to Look(
            contrast = .2f, shadow = rgb(.02f, -.014f, .034f), highlight = rgb(.075f, .01f, -.075f),
            bands = listOf(Band(45f, 28f, turn = -6f, sat = 1.22f), Band(225f, 50f, turn = 14f, sat = .95f), Band(110f, 45f, turn = -14f, sat = .85f)),
        ),
        "Bình minh" to Look(
            contrast = -.12f, fade = .035f, shadow = rgb(.012f, .002f, .022f), highlight = rgb(.028f, .006f, .004f),
            bands = listOf(Band(215f, 55f, turn = 10f, sat = .82f, light = .04f), Band(100f, 50f, sat = .82f, light = .02f)),
        ),
        "Sương núi" to Look(
            contrast = -.2f, fade = .06f, sat = .86f, shadow = rgb(-.008f, .008f, .024f), highlight = rgb(-.006f, .002f, .012f),
            bands = listOf(Band(100f, 55f, turn = 14f, sat = .72f, light = .01f), Band(215f, 50f, sat = .8f)),
        ),
        "Mùa thu" to Look(
            contrast = .16f, highlight = rgb(.02f, .006f, -.02f), shadow = rgb(.01f, 0f, -.006f),
            bands = listOf(Band(90f, 58f, turn = -46f, sat = 1.12f, light = .01f), Band(215f, 50f, turn = -6f, sat = .82f)),
        ),
        "Đồng lúa" to Look(
            contrast = .14f, highlight = rgb(.026f, .014f, -.03f),
            bands = listOf(Band(80f, 45f, turn = -10f, sat = 1.25f, light = .05f), Band(210f, 50f, turn = -6f, sat = 1.1f)),
        ),
        "Đồng hoa" to Look(
            contrast = .1f, fade = .012f, sat = 1.06f,
            bands = listOf(Band(325f, 38f, sat = 1.3f, light = .02f), Band(280f, 30f, sat = 1.25f), Band(62f, 18f, sat = 1.2f), Band(110f, 45f, turn = 8f, sat = 1.12f, light = .05f), Band(215f, 45f, sat = 1.15f, light = .03f)),
        ),
        "Trời sao" to Look(
            contrast = .3f, dim = .03f, sat = .96f, shadow = rgb(-.014f, .002f, .036f), highlight = rgb(.012f, .006f, -.004f),
            bands = listOf(Band(225f, 60f, turn = 6f, sat = 1.25f), Band(100f, 50f, turn = 14f, sat = .7f, light = -.04f)),
        ),
    )
}
