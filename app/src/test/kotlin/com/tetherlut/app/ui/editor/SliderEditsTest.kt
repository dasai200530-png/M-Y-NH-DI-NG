package com.tetherlut.app.ui.editor

import com.tetherlut.app.ui.editor.SliderEdits.Action
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phát lại đúng thứ tự callback thật của AdjustSlider (detector pass Initial trước Slider pass Main). */
class SliderEditsTest {
    private val e = Adjust.EXPOSURE

    // Ảnh đã có lịch sử (sửa CONTRAST trước) để đếm số mục lịch sử của riêng thao tác đang thử.
    private val base: Session = SessionOps.edit(
        Session(
            id = "s",
            name = "Buổi",
            createdAtMs = 0,
            recipeLayer = EditLayer().with(e, 20f),
            scenes = listOf(Scene("c", "Cảnh 1", photoIds = listOf("p"))),
            photos = mapOf("p" to Photo("p", "p.jpg", "p.jpg", PhotoSource.LIBRARY, 1, 1)),
        ),
        EditTarget.PHOTO, "p",
    ) { it.with(Adjust.CONTRAST, 10f) }

    private fun Session.apply(actions: List<Action>) =
        actions.fold(this) { s, a -> EditorLogic.applyAction(s, EditTarget.PHOTO, "p", a) }

    private fun Session.historySize() = photos.getValue("p").history.states.size

    /** Lần chạm 1: Slider đổi giá trị và kết thúc khi nhả. */
    private fun SliderEdits.tap(v: Float): List<Action> {
        pressed()
        tapReleased()
        change(e, v)
        return finish()
    }

    /** Lần chạm 2 (chạm 2 lần): reset ở pass Initial, rồi (nếu Slider vẫn nhận nhả) change + finish. */
    private fun SliderEdits.secondTap(v: Float): List<Action> {
        pressed()
        val out = reset(e)
        assertFalse("Slider đổi giá trị sau reset phải bị bỏ qua", change(e, v))
        return out + finish()
    }

    @Test
    fun `cham 2 lan khi muc dang thua huong thi khong them lich su va khong de`() {
        val m = SliderEdits()
        val after = base.apply(m.tap(40f)).apply(m.secondTap(70f))
        val photo = after.photos.getValue("p")
        assertFalse(e in photo.layer.values)
        assertEquals(base.historySize(), after.historySize())
        assertTrue(m.fire(1).isEmpty())
    }

    @Test
    fun `cham 2 lan khi muc dang de thi ve bac tren voi dung mot muc lich su`() {
        val overridden = SessionOps.edit(base, EditTarget.PHOTO, "p") { it.with(e, 5f) }
        val m = SliderEdits()
        val after = overridden.apply(m.tap(40f)).apply(m.secondTap(70f))
        assertFalse(e in after.photos.getValue("p").layer.values)
        assertEquals(20f, EditorLogic.sliderValue(after, EditTarget.PHOTO, "p", e), 0f)
        assertEquals(overridden.historySize() + 1, after.historySize())
    }

    @Test
    fun `cham mot lan thi ghi tre dung mot muc lich su`() {
        val m = SliderEdits()
        val first = m.tap(40f)
        assertEquals(1, first.size)
        val later = first.single() as Action.CommitLater
        assertEquals(base, base.apply(first))
        val after = base.apply(m.fire(later.token))
        assertEquals(40f, after.photos.getValue("p").layer.values[e])
        assertEquals(base.historySize() + 1, after.historySize())
        assertTrue(m.fire(later.token).isEmpty())
    }

    @Test
    fun `keo thi ghi ngay khi tha tay`() {
        val m = SliderEdits()
        m.pressed()
        m.change(e, 10f)
        m.change(e, 30f)
        assertEquals(listOf(Action.Commit(e, 30f)), m.finish())
    }

    @Test
    fun `thao tac moi ghi ngay lan cham dang cho truoc`() {
        val m = SliderEdits()
        m.tap(40f)
        m.pressed()
        m.change(Adjust.SATURATION, 15f)
        assertEquals(listOf(Action.Commit(e, 40f), Action.Commit(Adjust.SATURATION, 15f)), m.finish())
        // Reset mục khác cũng ghi lần chạm đang chờ trước.
        m.tap(50f)
        m.pressed()
        assertEquals(listOf(Action.Commit(e, 50f), Action.Reset(Adjust.SATURATION)), m.reset(Adjust.SATURATION))
        // Thao tác sau reset không còn bị bỏ qua.
        m.pressed()
        assertTrue(m.change(e, 1f))
        assertEquals(listOf(Action.Commit(e, 1f)), m.finish())
    }

    @Test
    fun `thao tac duoc khoa theo mat va muc`() {
        val s = Adjust.SKIN_SMOOTH
        val m = SliderEdits()
        m.pressed()
        m.change(s, 30f, subject = 1)
        assertEquals(listOf(Action.Commit(s, 30f, subject = 1)), m.finish())
        // Chạm đơn ở mặt 1 rồi chạm 2 lần cùng mục ở "Tất cả": lần chạm của mặt 1 vẫn được ghi.
        m.pressed()
        m.tapReleased()
        m.change(s, 60f, subject = 1)
        m.finish()
        m.pressed()
        assertEquals(listOf(Action.Commit(s, 60f, subject = 1), Action.Reset(s)), m.reset(s))
        // Chạm 2 lần trên cùng mặt và mục: hủy lần chạm đầu.
        m.pressed()
        m.tapReleased()
        m.change(s, 80f, subject = 2)
        m.finish()
        m.pressed()
        assertEquals(listOf(Action.Reset(s, subject = 2)), m.reset(s, subject = 2))
    }

    @Test
    fun `flush ghi lan cham dang cho`() {
        val m = SliderEdits()
        m.tap(40f)
        assertEquals(listOf(Action.Commit(e, 40f)), m.flush())
        assertTrue(m.flush().isEmpty())
    }
}
