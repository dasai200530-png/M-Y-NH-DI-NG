package com.tetherlut.app.ui.editor

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.app.ui.theme.TetherTheme
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.crop.CropAspect
import com.tetherlut.edit.crop.PhotoCrop
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.session.ComboPart
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.lut.LutGroup
import com.tetherlut.edit.resolve
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Dựng màn Sửa ảnh thật (Compose) với ảnh vẽ giả: đủ sáu thẻ trên các cỡ màn hình, mỗi lúc một thanh kéo, và đúng thứ tự
 * thao tác của thanh kéo. Thông số nằm trong [layer], kéo thanh là đổi luôn.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class EditorLayoutTest {
    private val compose = createComposeRule()

    /** Activity rỗng cho Compose; đăng ký ở đây để không phải thêm vào manifest của APK. */
    private val registerActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(registerActivity).around(compose)

    private val calls = mutableListOf<String>()
    private lateinit var root: View

    private var layer by mutableStateOf(
        EditLayer().with(Adjust.SKIN_SMOOTH, 35f).with(Adjust.EXPOSURE, 20f).with(Adjust.HSL_RED_SAT, 30f)
            .with(Adjust.LUT_STRENGTH, 80f).withLut(com.tetherlut.edit.LutRef.Use("2")),
    )
    private var tab by mutableStateOf(EditorTab.BEAUTY)
    private var comparing by mutableStateOf(false)
    private var face by mutableStateOf<Int?>(null)
    private var erasing by mutableStateOf<Float?>(null)
    private var masks by mutableStateOf(emptyList<LocalMask>())
    private var region by mutableStateOf<Int?>(null)
    private val tools = ToolState()
    private val picks = PanelPicks()

    /** Hai khuôn mặt nhìn thẳng: mũi nằm giữa hai mép mặt, các điểm khác không cần cho phần giao diện. */
    private val twoFaces = List(2) {
        FaceData(
            FloatArray(FaceMesh.COUNT * 2) { 0.5f }.also {
                it[2 * FaceMesh.FACE_EDGE_R] = 0.3f
                it[2 * FaceMesh.FACE_EDGE_L] = 0.7f
            },
        )
    }

    private fun scan(status: AnalysisStatus = AnalysisStatus.DONE, faces: List<FaceData> = twoFaces) = FaceScan(
        "p", status,
        if (status == AnalysisStatus.DONE) {
            PhotoAnalysis(imageW = 100, imageH = 100, faces = faces, maskW = 4, maskH = 4) to CategoryMask(4, 4, ByteArray(16))
        } else {
            null
        },
    )

    private val sliders = object : EditSliders {
        override fun drag(a: Adjust, v: Float) {
            if (calls.lastOrNull() != "drag $a") calls += "drag $a"
            layer = layer.with(a, v)
        }

        override fun commitDrag() {
            calls += "commit"
        }

        override fun sliderPressed() {
            calls += "press"
        }

        override fun sliderTapped() {
            calls += "tap"
        }

        override fun reset(a: Adjust) {
            calls += "reset $a"
            layer = layer.without(a)
        }
    }

    private val locals = object : LocalEdits {
        override fun addLocal(mask: LocalMask) {
            masks = masks + mask
        }

        override fun dragLocal(index: Int, mask: LocalMask) = Unit

        override fun commitLocal(index: Int, mask: LocalMask) {
            masks = masks.mapIndexed { i, m -> if (i == index) mask else m }
        }

        override fun removeLocal(index: Int) {
            masks = masks.filterIndexed { i, _ -> i != index }
        }
    }

    private val library = LutSnapshot(
        listOf(LutGroup("g1", "Phố"), LutGroup("g2", "Cưới")),
        listOf("Ấm áp", "Mát lạnh", "Film nhạt", "Tương phản", "Đen trắng", "Hoàng hôn phố cổ").mapIndexed { i, n ->
            LutEntry("${i + 1}", n, if (i < 4) "g1" else "g2", favorite = i == 0, contentHash = "h")
        },
    )

    private val image = PreviewImage("p", bitmap(0xFFFFB870.toInt()), bitmap(0xFFFFB870.toInt()))

    private fun bitmap(color: Int) = Bitmap.createBitmap(60, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun show(editingPhoto: Boolean = true, sunlight: Boolean = false, scan: FaceScan = scan()) {
        compose.setContent {
            root = LocalView.current
            TetherTheme(sunlight) {
                EditorLayout(
                    EditorUi(
                        title = "Ảnh 48/48 · Cảnh 1",
                        tabs = EditorTab.forTarget(editingPhoto),
                        tab = tab,
                        history = if (editingPhoto) EditorUi.History(canUndo = true, canRedo = false) else null,
                        comparing = comparing,
                        showCompare = tab != EditorTab.CROP,
                        subject = if (tab == EditorTab.BEAUTY && editingPhoto) SubjectPick("Tất cả", listOf("Mặt 1", "Mặt 2"), face) else null,
                    ),
                    EditorActions(
                        back = { calls += "back" },
                        undo = { calls += "undo" },
                        redo = { calls += "redo" },
                        save = { calls += "save" },
                        post = { calls += "post" },
                        tab = { tab = it },
                        compare = { comparing = it },
                        subject = { face = it },
                    ),
                    photo = { m -> Box(m, contentAlignment = Alignment.Center) { FakePhoto(Modifier.fillMaxHeight().aspectRatio(2f / 3)) } },
                    panel = { Panel(editingPhoto, scan) },
                )
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Panel(editingPhoto: Boolean, scan: FaceScan) {
        val scope = SliderScope(resolve(layer), sliders) { a, _ -> a in layer.values }
        when (tab) {
            EditorTab.COMBO -> ComboPanel(
                ComboUi(
                    listOf("Phố chiều", "Đêm"), next = true, locked = false, canApplyScene = true, parts = ComboPart.entries,
                    leftOut = listOf("cọ đẩy"), extras = mapOf("Đêm" to listOf("2 vùng")),
                ),
                ComboActions(
                    { calls += "apply $it" }, { calls += "delete $it" }, { n, p -> calls += "save $n $p" }, { calls += "next" }, { calls += "scene" },
                    { calls += "share $it" }, { calls += "import" },
                ),
            )
            EditorTab.COLOR -> ColorPanel(
                scope, ColorUi(library, missing = false, overridden = true, inherited = null, image = image, matching = false),
                thumb = { _, e -> bitmap(if (e?.name == "Đen trắng") 0xFF888888.toInt() else 0xFFFF9E80.toInt()) },
                onPick = { calls += "lut $it" }, onOpenLuts = { calls += "luts" }, onMatch = { _, _ -> },
            )
            EditorTab.ADJUST -> AdjustPanel(scope, editingPhoto, picks, { calls += "resetHsl" }) {
                LocalPanel(locals, masks, region, 1.5f, picks["local"], { picks["local"] = it }, { region = it })
            }
            EditorTab.BEAUTY -> BeautyPanel(
                scope, BeautyUi(scan, face, null, editingPhoto, erasing = erasing, imageSize = 60 to 90), tools, picks,
                BeautyActions(erase = { calls += "erase" }, cancelErase = { calls += "cancel" }),
            )
            EditorTab.CROP -> EditorPanel { CropPanel(PhotoCrop(), CropAspect.FOUR_FIVE, { calls += "aspect $it" }, {}, {}, {}) }
            EditorTab.MORE -> MorePanel(scope, picks, null, { calls += "preset ${it.nameVi}" }) { NoteText("AI") }
        }
    }

    private fun shot(name: String) {
        val dir = System.getProperty("tetherlut.shotDir").orEmpty().ifEmpty { return }
        compose.waitForIdle()
        val view = root.rootView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    /** Mọi thẻ đều có nút chính trong màn hình, ảnh còn to, và không quá một thanh kéo. */
    private fun allTabs(prefix: String, minPhoto: Float) {
        val screen = compose.onRoot().getBoundsInRoot()
        val labels = screen.height >= 480.dp
        for (t in EditorTab.entries) {
            compose.runOnUiThread { tab = t }
            compose.waitForIdle()
            shot("$prefix-${t.name.lowercase()}")
            compose.onNodeWithText("LƯU").assertIsDisplayed()
            compose.onNodeWithContentDescription("Hoàn tác").assertIsDisplayed()
            for (other in EditorTab.entries) {
                val node = if (labels) compose.onNodeWithText(other.labelVi) else compose.onNodeWithContentDescription(other.labelVi)
                node.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                assertTrue(node.getBoundsInRoot().bottom <= screen.bottom)
            }
            val sliders = compose.onAllNodes(slider).fetchSemanticsNodes().size
            assertTrue("thẻ $t có $sliders thanh kéo", sliders <= 1)
            if (t != EditorTab.CROP) {
                val compare = compose.onNodeWithContentDescription("Trước / Sau").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                assertTrue("thẻ $t: ảnh quá nhỏ", compare.getBoundsInRoot().bottom >= screen.height * minPhoto)
            }
        }
    }

    @Test
    fun `dien thoai doc`() {
        show()
        allTabs("dt", 0.5f)
    }

    @Test
    @Config(qualifiers = "w360dp-h600dp-port-320dpi")
    fun `dien thoai nho`() {
        show()
        allTabs("nho", 0.45f)
    }

    @Test
    @Config(qualifiers = "w384dp-h780dp-port-420dpi")
    fun `che do ngoai nang chu to`() {
        show(sunlight = true)
        allTabs("nang", 0.45f)
    }

    @Test
    @Config(qualifiers = "w1280dp-h750dp-land-240dpi")
    fun `may tinh bang ngang`() {
        show()
        allTabs("tablet", 0.9f)
        compose.runOnUiThread { tab = EditorTab.BEAUTY }
        compose.waitForIdle()
        val compare = compose.onNodeWithContentDescription("Trước / Sau").getBoundsInRoot()
        assertTrue("bảng nằm bên phải ảnh", compose.onNode(slider).getBoundsInRoot().left > compare.right)
    }

    @Test
    @Config(qualifiers = "w840dp-h360dp-land-420dpi")
    fun `dien thoai ngang`() {
        show()
        allTabs("ngang", 0.8f)
    }

    @Test
    fun `chon icon thi doi thanh keo, keo thanh dung thu tu`() {
        show()
        compose.onNode(hasText("Mịn da") and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("35").assertIsDisplayed()
        tap("Thon mặt")
        compose.onNodeWithText("35").assertDoesNotExist()
        compose.onAllNodes(slider).assertCountEquals(1)
        // Khung semantics của Slider rộng hơn thanh thật 10 dp mỗi bên, nên bắt đầu kéo từ 40 px.
        compose.onNode(slider).performTouchInput { swipeRight(startX = 40f, endX = centerX) }
        compose.waitForIdle()
        assertEquals(listOf("press", "drag FACE_SLIM", "commit"), calls)
        assertTrue(layer.values.getValue(Adjust.FACE_SLIM) in 40f..60f)
        calls.clear()
        compose.onNode(slider).performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals("reset FACE_SLIM", calls.last())
        assertFalse(Adjust.FACE_SLIM in layer.values)
    }

    @Test
    fun `thanh hien gia tri rieng cua mat dang chon`() {
        layer = layer.withFace(1, Adjust.SKIN_SMOOTH, 70f)
        show()
        compose.onNodeWithText("Tất cả").performClick()
        compose.onNodeWithText("Mặt 2").performClick()
        assertEquals(1, face)
        compose.onNodeWithText("70").assertIsDisplayed()
    }

    @Test
    fun `khong co mat thi khoa thanh dang mat, min da van mo`() {
        show(scan = scan(faces = emptyList()))
        compose.onNode(slider).assertIsEnabled()
        tap("Thon mặt")
        compose.onNode(slider).assertIsNotEnabled()
        tap("Da & áo")
        tap("Là phẳng áo")
        compose.onNode(slider).assertIsEnabled()
    }

    @Test
    fun `cham mun nam trong muc Mat va thoat khi doi icon hoac doi muc`() {
        show()
        tap("Chấm mụn")
        compose.waitForIdle()
        assertEquals(BrushTool.HEAL, tools.tool)
        compose.onNodeWithText("Cỡ cọ").assertIsDisplayed()
        shot("cham-mun")
        tap("Mịn da")
        compose.waitForIdle()
        assertNull(tools.tool)
        tap("Chấm mụn")
        tap("Dáng")
        compose.waitForIdle()
        assertNull(tools.tool)
    }

    @Test
    fun `xoa vat, to roi moi bam duoc Xoa, dang chay thi co Huy`() {
        show()
        tap("Công cụ")
        tap("Xóa vật")
        compose.waitForIdle()
        compose.onNodeWithText("Xóa").assertIsNotEnabled()
        compose.runOnUiThread {
            tools.strokes += MaskStroke(8f, listOf(Vec2(30f, 40f)))
        }
        compose.waitForIdle()
        shot("xoa-vat")
        compose.onNodeWithText("Xóa").performScrollTo().performClick()
        assertEquals(listOf("erase"), calls)
        compose.runOnUiThread { erasing = 0.42f }
        compose.waitForIdle()
        compose.onNodeWithText("Đang xóa… 42%").assertIsDisplayed()
        compose.onNodeWithText("Hủy").performClick()
        assertEquals(listOf("erase", "cancel"), calls)
        compose.onNodeWithText("Xóa").assertDoesNotExist()
        compose.onNodeWithText("Xong").assertIsNotEnabled()
    }

    @Test
    fun `truoc sau, giu thi tha ra la ve, cham nhanh thi giu lai toi lan sau`() {
        show()
        val button = compose.onNodeWithContentDescription("Trước / Sau")
        button.performTouchInput { down(center) }
        compose.waitForIdle()
        assertTrue(comparing)
        Thread.sleep(300)
        button.performTouchInput { up() }
        compose.waitForIdle()
        assertFalse("giữ rồi thả", comparing)
        button.performClick()
        compose.waitForIdle()
        assertTrue("chạm nhanh", comparing)
        compose.onNodeWithText("Ảnh gốc").assertIsDisplayed()
        button.performClick()
        compose.waitForIdle()
        assertFalse(comparing)
    }

    @Test
    fun `combo, ap, giu lau de xoa, cho anh sau, ca canh`() {
        tab = EditorTab.COMBO
        show()
        tap("Phố chiều")
        tap("Cho ảnh sau")
        tap("Cả cảnh")
        assertEquals(listOf("apply Phố chiều", "next", "scene"), calls)
        compose.onNodeWithText("Đêm").performTouchInput { longClick() }
        compose.onNodeWithText("Xóa").performClick()
        assertEquals("delete Đêm", calls.last())
    }

    @Test
    fun `hop luu combo chon phan luu kem`() {
        // Ô nhập chữ nằm trong hộp thoại thì Robolectric không bao giờ thấy màn hình đứng yên, nên thử phần giữa của hộp.
        var name by mutableStateOf("")
        var parts by mutableStateOf(setOf(ComboPart.LOCALS, ComboPart.PEOPLE))
        val ui = ComboUi(listOf("Đêm"), parts = ComboPart.entries, leftOut = listOf("cọ đẩy"))
        compose.setContent {
            root = LocalView.current
            TetherTheme(false) { androidx.compose.material3.Surface { SaveComboForm(ui, name, { name = it }, parts, { parts = it }) } }
        }
        compose.onNodeWithText("Không lưu được: cọ đẩy. Chúng gắn với đúng tấm ảnh này.").assertExists()
        shot("luu-combo")
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Đêm")
        compose.onNodeWithText("Đã có combo tên này, lưu là thay combo cũ.").assertExists()
        compose.onNodeWithText("Riêng từng người").performClick()
        compose.waitForIdle()
        assertEquals("Đêm", name)
        assertEquals(setOf(ComboPart.LOCALS), parts)
    }

    @Test
    fun `chia se, nhap va xem combo gom gi`() {
        tab = EditorTab.COMBO
        show()
        compose.onNodeWithText("Nhập").performScrollTo().performClick()
        assertEquals("import", calls.last())
        compose.onNodeWithText("Chia sẻ").performScrollTo().performClick()
        compose.onAllNodes(hasText("Đêm") and hasClickAction())[1].performClick()
        assertEquals("share Đêm", calls.last())
        compose.onNode(hasText("Đêm") and hasClickAction()).performTouchInput { longClick() }
        compose.onNodeWithText("Gồm màu, các thanh chỉnh, 2 vùng.", substring = true).assertIsDisplayed()
    }

    @Test
    fun `vung hinh khac, phu mau, tu ve`() {
        tab = EditorTab.ADJUST
        show()
        tap("Theo vùng")
        compose.onNodeWithText("Chữ nhật").performScrollTo().performClick()
        compose.onNodeWithText("Phủ màu").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Trời").performScrollTo().performClick()
        assertEquals(205f, masks.single().colorHue)
        assertEquals(40f, masks.single().color)
        shot("phu-mau")
        compose.onNodeWithText("Xoay").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Tự vẽ").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, region)
        compose.onNodeWithText("Tẩy").assertIsNotEnabled()
        compose.onAllNodes(slider).assertCountEquals(1)
        shot("tu-ve")
        tap("Khoanh")
        compose.onAllNodes(slider).assertCountEquals(0)
        // Chưa vẽ gì mà bấm Xong thì không để lại vùng rỗng.
        tap("Xong")
        compose.waitForIdle()
        assertEquals(1, masks.size)
        assertNull(region)
    }

    @Test
    fun `chinh theo tung mau va theo vung`() {
        tab = EditorTab.ADJUST
        show()
        compose.onNodeWithText("20").assertIsDisplayed()
        tap("Từng màu")
        tap("Bão hòa")
        compose.onNodeWithText("30").assertIsDisplayed()
        shot("tung-mau")
        compose.onNodeWithContentDescription("Xanh dương").performClick()
        compose.onNodeWithText("30").assertDoesNotExist()
        tap("Đặt lại")
        assertEquals("resetHsl", calls.last())
        tap("Theo vùng")
        compose.onAllNodes(slider).assertCountEquals(0)
        tap("Vùng tròn")
        compose.waitForIdle()
        assertEquals(0, region)
        compose.onAllNodes(slider).assertCountEquals(1)
        shot("theo-vung")
        compose.onNodeWithText("Phía ngoài").performScrollTo().performClick()
        assertTrue(masks.single().invert)
        compose.onNodeWithText("Xóa vùng").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(masks.isEmpty())
        assertNull(region)
    }

    @Test
    fun `mau, loc theo nhom, mot o duoc chon`() {
        tab = EditorTab.COLOR
        show()
        compose.onNode(hasText("Mát lạnh") and hasClickAction()).assertIsSelected()
        tap("Cưới")
        compose.onNodeWithText("Mát lạnh").assertDoesNotExist()
        tap("Đen trắng")
        assertEquals("lut Use(id=5)", calls.last())
        compose.onNodeWithText("Thêm LUT").performScrollTo().performClick()
        assertEquals("luts", calls.last())
    }

    @Test
    fun `the them, mau hieu ung va tung nhom`() {
        tab = EditorTab.MORE
        show()
        tap("Điện ảnh")
        assertEquals("preset Điện ảnh", calls.last())
        tap("Màu phim")
        tap("Màu tối")
        compose.onNodeWithText("210").assertIsDisplayed()
        shot("mau-phim")
        compose.onNodeWithText("Xóa phông").performScrollTo().performClick()
        compose.onAllNodes(slider).assertCountEquals(1)
    }

    @Test
    fun `sua canh khong co Combo, Cat, hoan tac, Luu`() {
        show(editingPhoto = false)
        for (t in listOf("Combo", "Cắt", "LƯU", "Chấm mụn")) compose.onNodeWithText(t).assertDoesNotExist()
        compose.onNodeWithContentDescription("Hoàn tác").assertDoesNotExist()
        for (t in listOf("Màu", "Chỉnh", "Làm đẹp", "Thêm")) compose.onNodeWithText(t).assertIsDisplayed()
        tap("Chỉnh")
        compose.onNodeWithText("Theo vùng").assertDoesNotExist()
    }

    @Test
    fun `thanh hai chieu co so 0 o giua`() {
        tab = EditorTab.ADJUST
        layer = layer.with(Adjust.EXPOSURE, 0f)
        show()
        val info = compose.onNode(slider).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(ProgressBarRangeInfo(0f, -100f..100f), info)
    }

    @Test
    fun `nho muc dang chon khi xoay may`() {
        val before = PanelPicks(mapOf("a.b" to 3, "c" to 1))
        val saved = with(PanelPicks.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(before) }!!
        val after = PanelPicks.Saver.restore(saved)!!
        assertEquals(listOf(3, 1, 0), listOf(after["a.b"], after["c"], after["x"]))
    }
}

private const val PHONE = "w412dp-h850dp-port-420dpi"

@androidx.compose.runtime.Composable
private fun FakePhoto(modifier: Modifier) {
    Canvas(modifier) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFFFFB870), Color(0xFF6A4B50))))
        drawRect(Color(0xFF4A3640), Offset(0f, size.height * 0.4f), Size(size.width * 0.3f, size.height * 0.6f))
        drawCircle(Color(0xFFFFC9A0), size.width * 0.13f, Offset(size.width / 2, size.height * 0.35f))
        drawRect(Color(0xFFFFFBE0), Offset(size.width * 0.33f, size.height * 0.46f), Size(size.width * 0.34f, size.height * 0.45f))
    }
}
