package com.tetherlut.edit.lut

/**
 * LUT phỏng theo chất màu của máy Fuji, Leica, Canon, xếp theo thứ định chụp. Đây là bản tự làm theo mô tả công khai của
 * từng kiểu màu (Film Simulation, Leica Looks, Picture Style), không phải tệp của hãng nên chỉ gần giống, và tên nào cũng
 * có chữ "kiểu". Làm cho ảnh JPEG thường.
 */
object CameraLuts {
    class Pack(val groupId: String, val groupName: String, val luts: List<Pair<String, CubeLut>>)

    /** Các kiểu này trơn nên 25 nút mỗi cạnh là đủ, tệp nhỏ bằng nửa loại 33. */
    private const val SIZE = 25

    val packs: List<Pack> by lazy {
        looks.map { (group, list) -> Pack(group.first, group.second, list.map { (name, look) -> name to look.lut(name, SIZE) }) }
    }

    private fun skin(turn: Float = 0f, sat: Float = 1f, light: Float = 0f) = Band(LookEngine.SKIN_AT, LookEngine.SKIN_REACH, turn, sat, light)

    private val looks: List<Pair<Pair<String, String>, List<Pair<String, Look>>>> = listOf(
        (LutLibrary.NATURE_GROUP to "Thiên nhiên") to listOf(
            "Velvia kiểu Fuji" to Look(
                contrast = .3f, sat = 1.2f, skin = skin(sat = .88f),
                bands = listOf(Band(110f, 55f, sat = 1.15f, light = -.03f), Band(220f, 50f, sat = 1.2f, light = -.06f), Band(330f, 35f, sat = 1.12f)),
            ),
            "Phong cảnh kiểu Canon" to Look(
                contrast = .18f, sat = 1.05f,
                bands = listOf(Band(225f, 50f, turn = 4f, sat = 1.3f, light = -.07f), Band(115f, 60f, turn = 4f, sat = 1.28f, light = .04f)),
            ),
            "Emerald kiểu Canon" to Look(
                contrast = .1f, bright = .03f,
                bands = listOf(Band(195f, 60f, turn = -18f, sat = 1.3f, light = .02f), Band(115f, 50f, turn = 12f, sat = 1.12f)),
            ),
            "Teal kiểu Leica" to Look(
                contrast = .15f, sat = .92f, shadow = rgb(-.02f, .01f, .02f), highlight = rgb(.004f, .002f, -.004f),
                bands = listOf(Band(225f, 55f, turn = -22f, sat = .95f), Band(105f, 50f, turn = 26f, sat = .8f)),
            ),
            "Brass kiểu Leica" to Look(
                contrast = .12f, shadow = rgb(.01f, .002f, -.01f), highlight = rgb(.05f, .02f, -.045f),
                bands = listOf(Band(50f, 30f, sat = 1.15f), Band(225f, 50f, sat = .75f), Band(110f, 50f, turn = -14f, sat = .85f)),
            ),
        ),
        ("cam-women" to "Chân dung nữ") to listOf(
            "Chân dung kiểu Canon" to Look(
                bright = .07f, highlight = rgb(.012f, 0f, .004f), skin = skin(turn = -5f, sat = .97f, light = .02f),
                bands = listOf(Band(110f, 50f, sat = .95f, light = .02f)),
            ),
            "Astia kiểu Fuji" to Look(
                contrast = -.08f, bright = .05f, highlight = rgb(.008f, .002f, .004f), skin = skin(turn = -2f, sat = .92f, light = .01f),
                bands = listOf(Band(110f, 50f, sat = 1.12f, light = .02f), Band(220f, 50f, sat = 1.15f)),
            ),
            "Pro Neg kiểu Fuji" to Look(contrast = -.14f, fade = .012f, bright = .03f, sat = .82f, skin = skin(sat = 1.06f)),
            "Contemporary kiểu Leica" to Look(
                contrast = .08f, bright = .09f, shadow = rgb(.012f, .001f, .003f), highlight = rgb(.01f, 0f, 0f), skin = skin(turn = -3f, sat = .96f),
                bands = listOf(Band(110f, 50f, sat = .88f)),
            ),
        ),
        ("cam-men" to "Chân dung nam") to listOf(
            "Classic Chrome kiểu Fuji" to Look(
                contrast = .16f, sat = .78f, shadow = rgb(-.008f, .003f, .01f), skin = skin(sat = 1.08f),
                bands = listOf(Band(215f, 50f, turn = -12f, sat = .85f, light = -.03f), Band(100f, 50f, turn = -6f, sat = .8f)),
            ),
            "Classic kiểu Leica" to Look(contrast = .28f, fade = .012f, sat = .86f, shadow = rgb(.006f, .002f, 0f), highlight = rgb(.022f, .012f, -.014f)),
            "Pro Neg Hi kiểu Fuji" to Look(contrast = .2f, sat = .84f, shadow = rgb(-.004f, 0f, .008f), skin = skin(sat = 1.04f)),
            "Chi tiết kiểu Canon" to Look(contrast = .24f, sat = 1.06f, dim = .02f, skin = skin(sat = .92f)),
        ),
        ("cam-street" to "Phố") to listOf(
            "Classic Neg kiểu Fuji" to Look(
                contrast = .3f, fade = .02f, sat = .92f, shadow = rgb(-.014f, .01f, .012f), highlight = rgb(.02f, .002f, -.006f),
                bands = listOf(Band(110f, 50f, turn = 16f, sat = .85f), Band(350f, 24f, turn = 4f, sat = 1.15f), Band(220f, 50f, turn = -12f)),
            ),
            "Eternal kiểu Leica" to Look(contrast = .32f, sat = 1.16f, shadow = rgb(.014f, -.008f, .016f), highlight = rgb(.014f, -.006f, .008f), skin = skin(sat = .88f)),
            "Bleach kiểu Leica" to Look(contrast = .2f, sat = .6f, shadow = rgb(-.006f, .002f, .016f), highlight = rgb(-.008f, .002f, .014f), skin = skin(sat = 1.2f)),
            "Tiêu chuẩn kiểu Canon" to Look(
                contrast = .2f, sat = 1.1f, highlight = rgb(.01f, .002f, -.002f), skin = skin(turn = -2f, sat = .94f),
                bands = listOf(Band(225f, 50f, sat = 1.08f, light = -.02f)),
            ),
        ),
        ("cam-night" to "Đêm, trong nhà") to listOf(
            "Eterna kiểu Fuji" to Look(contrast = -.2f, fade = .03f, sat = .72f, shadow = rgb(-.006f, .008f, .008f), skin = skin(sat = 1.1f)),
            "Nostalgic Neg kiểu Fuji" to Look(
                contrast = .12f, fade = .012f, shadow = rgb(.014f, .003f, -.004f), highlight = rgb(.055f, .022f, -.045f),
                bands = listOf(Band(50f, 30f, sat = 1.12f), Band(225f, 50f, sat = .85f)),
            ),
            "Bleach Bypass kiểu Fuji" to Look(contrast = .42f, sat = .5f, skin = skin(sat = 1.2f)),
            "Twilight kiểu Canon" to Look(
                contrast = .14f, shadow = rgb(.014f, -.012f, .03f), highlight = rgb(.02f, -.004f, .01f),
                bands = listOf(Band(225f, 55f, turn = 16f, sat = 1.12f), Band(45f, 26f, turn = -6f, sat = 1.1f)),
            ),
            "Trung tính kiểu Canon" to Look(contrast = -.18f, sat = .84f, skin = skin(sat = 1.06f)),
        ),
        ("cam-food" to "Đồ ăn, tiệc cưới") to listOf(
            "Provia kiểu Fuji" to Look(contrast = .18f, sat = 1.06f, skin = skin(sat = .96f), bands = listOf(Band(220f, 50f, sat = 1.1f, light = -.03f), Band(110f, 50f, sat = 1.08f))),
            "Clear kiểu Canon" to Look(contrast = .1f, bright = .06f, sat = 1.08f, shadow = rgb(-.004f, 0f, .006f), skin = skin(sat = .93f), bands = listOf(Band(355f, 24f, sat = 1.12f), Band(60f, 24f, sat = 1.12f, light = .02f))),
            "Natural kiểu Leica" to Look(contrast = .06f, bright = .04f, sat = .9f, highlight = rgb(.014f, .006f, -.012f), skin = skin(sat = 1.05f), bands = listOf(Band(55f, 24f, sat = 1.1f))),
        ),
        ("cam-mono" to "Đen trắng") to listOf(
            "ACROS kiểu Fuji" to Look(contrast = .22f, mono = rgb(.28f, .62f, .1f)),
            "Monochrom kiểu Leica" to Look(contrast = .42f, mono = rgb(.33f, .57f, .1f)),
            "Blue kiểu Leica" to Look(contrast = .2f, mono = rgb(.25f, .65f, .1f), shadow = rgb(-.1f, -.01f, .15f), highlight = rgb(-.05f, .005f, .05f)),
        ),
    )
}
