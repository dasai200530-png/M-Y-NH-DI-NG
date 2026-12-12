package com.tetherlut.edit.ai

private const val CLOSING =
    "Only change the area that is white in the second image (the mask). " +
        "Keep every other pixel, and especially faces, skin, hair and the person's identity, exactly the same. " +
        "Return a single image with the same framing and size as the first image."

/** Fixed prompts of the cloud region edits (no free text anywhere). */
enum class GenerativeMode(val labelVi: String, val prompt: String) {
    REMOVE(
        "Xóa vật lớn",
        "Remove the object inside the masked area and fill it with a natural continuation of the surrounding background. $CLOSING",
    ),
    CLOTHES(
        "Là phẳng quần áo",
        "Smooth out the wrinkles and creases of the clothing inside the masked area, keeping its colour, pattern, fabric and shape natural. $CLOSING",
    ),
    SKY(
        "Trời xanh",
        "Replace the sky inside the masked area with a natural clear blue sky matching the scene's lighting. $CLOSING",
    ),
    BACKGROUND(
        "Hòa ánh sáng nền",
        "Relight the masked background so its lighting and colour blend naturally with the subject. $CLOSING",
    ),
}
