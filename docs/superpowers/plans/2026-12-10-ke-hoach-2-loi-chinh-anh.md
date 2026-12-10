# Kế hoạch 2: Lõi chỉnh ảnh (dùng được không cần máy ảnh)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** App mở vào danh sách Buổi. Trong mỗi Buổi: nhập ảnh từ thư viện (hoặc nhận từ máy ảnh), app tự chia Cảnh, chỉnh màu 3 bậc (Công thức → Cảnh → Ảnh) bằng LUT có nhóm và 10 thanh chỉnh, giữ ngón tay xem ảnh gốc, hoàn tác/làm lại, Lưu JPEG độ phân giải đầy đủ vào thư viện ảnh.

**Architecture:** Thêm module Kotlin thuần `edit` (JVM, kiểm thử bằng JUnit 5), chứa toàn bộ mô hình dữ liệu, quy tắc chia cảnh, gộp thông số 3 bậc, lịch sử hoàn tác, thư viện LUT, lưu trữ JSON, và **`ColorMath` – bản tham chiếu CPU của công thức màu**. Module `app` thêm bộ dựng ảnh GPU (OpenGL ES 3.0, LUT là texture 3D), dùng **một shader duy nhất** cho cả xem trước và xuất (xuất theo khối). Shader phải khớp `ColorMath`; app tự kiểm tra độ khớp trên máy thật lúc khởi động và ghi log. Màn hình spike của kế hoạch 1 được thay bằng các màn hình mới; ảnh từ máy ảnh đi vào Buổi đang mở.

**Tech Stack:** Như kế hoạch 1 (Kotlin 2.0.21, AGP 8.7.3, Gradle 8.14.3, Compose BOM 2024.12.01, JDK 17, coroutines 1.9.0), thêm: plugin `org.jetbrains.kotlin.plugin.serialization` 2.0.21, `org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3`, `androidx.navigation:navigation-compose:2.8.5`, OpenGL ES 3.0 (`android.opengl.GLES30`, EGL14).

**Spec:** `docs/superpowers/specs/2026-12-10-trinh-chinh-anh-ai-design.md` mục 5.1–5.5, 5.10, 5.11, 6 bước 1. Phần còn hiệu lực của `docs/superpowers/specs/2026-12-10-app-tether-lut-qr-design.md`: 5.4 (LUT, EXIF), 5.5 (tên RAW), 5.7 (vòng đời), 5.9 (ổn định).

Ngoài phạm vi kế hoạch này (đã có kế hoạch riêng theo spec mục 6): tab Làm đẹp, Hiệu ứng, AI (chỉ hiện nhãn "Sắp có"), Khách chọn, Drive/QR, máy tính bảng, video.

## Global Constraints

- Thư mục dự án `/home/user/tetherlut`, package gốc `com.tetherlut`. Module mới `edit`, package `com.tetherlut.edit`. Module `edit` **không phụ thuộc Android SDK** (như `ptp`).
- minSdk 28, compileSdk/targetSdk 35. Giao diện tiếng Việt. Mọi thông báo lỗi người dùng thấy là tiếng Việt.
- **Không bao giờ ghi đè hay sửa file ảnh gốc** (spec 5.3). Chỉnh sửa chỉ là thông số.
- Ảnh xuất: JPEG quality 95, **độ phân giải đầy đủ** (trừ trường hợp vượt giới hạn bộ nhớ ở Task 8), giữ EXIF, Orientation = 1 (spec 5.10, gốc 5.4).
- Cảnh mới khi hai ảnh liền nhau cách nhau **hơn 10 phút** (chỉnh được 1–120 phút trong Cài đặt) (spec 5.2).
- Ảnh **chưa Lưu** tự xóa sau **3 ngày**; ảnh đã Lưu giữ đến khi xóa Buổi; cảnh báo khi bộ nhớ trống **dưới 2 GB** (spec 5.2).
- Bản xem trước: cạnh dài tối đa **2400 px**, ARGB_8888.
- Ghi file JSON và ảnh luôn qua file `.part` → fsync → rename (như `AppImageSink`).
- Máy đích hiệu năng: S24 Ultra; Oppo Reno 5G phải mở được và dùng được (chậm hơn được).
- Người viết code không có thiết bị: kiểm thử thật bằng APK người dùng cài và log.
- Lệnh build/test: `cd /home/user/tetherlut && ./gradlew :edit:test :ptp:test :app:testDebugUnitTest` và `./gradlew :app:assembleDebug`.

## Công thức màu (nguồn sự thật – `ColorMath` và shader phải giống hệt)

Giá trị kênh màu là số thực 0..1 trong không gian sRGB (không đổi sang linear trừ bước 2). `luma(c) = 0.2126 r + 0.7152 g + 0.0722 b`. Thang thanh kéo: `exposure, contrast, highlights, shadows, temperature, tint, saturation, vibrance` ∈ [-100, 100], mặc định 0; `sharpness, noiseReduction` ∈ [0, 100], mặc định 0; `lutStrength` ∈ [0, 100], mặc định 100.

1. **Khối lân cận 3×3** (ảnh nguồn, biên kẹp vào mép): `blur` = trung bình 9 điểm; `d = c − blur`.
   `nr = noiseReduction/100`; nếu `nr > 0`: `d *= smoothstep(0, nr*0.08, |luma(d)|)`.
   `d *= 1 + sharpness/100*1.5`; `c = blur + d`.
2. **Exposure + cân bằng trắng** (linear): `l = srgbToLinear(c)` (công thức sRGB chuẩn, ngưỡng 0.04045); `l *= 2^(exposure/50)`; `t = temperature/100`: `l.r *= 1+0.1t`, `l.b *= 1−0.1t`; `m = tint/100`: `l.g *= 1−0.1m`; `c = linearToSrgb(max(l,0))` (ngưỡng 0.0031308).
3. **Contrast:** `c = (c−0.5)*(1+contrast/100)+0.5`.
4. **Vùng tối/sáng:** `L = luma(c)`; `c += shadows/100*0.25*(1−smoothstep(0,0.5,L)) + highlights/100*0.25*smoothstep(0.5,1,L)`.
5. **Saturation:** `g = luma(c)`; `c = g + (c−g)*(1+saturation/100)`.
6. **Vibrance:** `s = max(c)−min(c)`; `c = g' + (c−g')*(1+vibrance/100*(1−s))` với `g' = luma(c)` tính lại.
7. **Kẹp** `c = clamp(c, 0, 1)`.
8. **LUT** (nếu có): `u = (c − domainMin)/(domainMax − domainMin)` kẹp 0..1; nội suy ba chiều (trilinear) trong lưới N³; `c = mix(c, lut(u), lutStrength/100)`; kẹp 0..1.
9. **Ra 8 bit:** `round(c*255)` (= `(c*255 + 0.5).toInt()`).

Thứ tự dữ liệu `.cube`: R thay đổi nhanh nhất, rồi G, rồi B. Trên GPU: texture 3D `GL_RGB16F`, x = R, y = G, z = B, lọc `GL_LINEAR`, tọa độ lấy mẫu `(u*(N−1)+0.5)/N`.

## Review Focus

1. **Tìm LUT không dấu**: gõ "da sang" phải ra "Da sáng", "do" ra "Đỏ" (đ/Đ). → test ở Task 2.
2. **LUT bị xóa khi ảnh đang dùng**: ảnh vẫn mở và xuất được (coi như không LUT), tab Màu hiện "LUT đã bị xóa", không crash. → test ở Task 4 và Task 9.
3. **Ảnh rất lớn** (điện thoại 50–200 MP, lớn hơn kích thước texture GPU tối đa): xuất theo khối không tràn bộ nhớ; nếu vượt giới hạn bộ nhớ thì thu nhỏ và báo rõ "Ảnh quá lớn, đã xuất ở X MP". → test ở Task 6 và Task 8.
4. **Ảnh không có giờ chụp EXIF** (ảnh chụp màn hình, ảnh tải về từ Zalo/Facebook): dùng giờ sửa file, rồi giờ nhập; chia cảnh vẫn ổn định. → test ở Task 3 và Task 4.
5. **App bị tắt giữa lúc ghi `session.json`**: mở lại không mất Buổi (đọc bản `.bak`), file hỏng không làm sập app. → test ở Task 5.

---

### Task 1: Module `edit`, thông số chỉnh và gộp 3 bậc

**Files:**
- Modify: `settings.gradle.kts` (include `:edit`), `build.gradle.kts` (thêm plugin serialization `apply false`), `app/build.gradle.kts` (`implementation(project(":edit"))`)
- Create: `edit/build.gradle.kts` (giống `ptp/build.gradle.kts` + plugin serialization + `kotlinx-serialization-json:1.7.3`)
- Create: `edit/src/main/kotlin/com/tetherlut/edit/EditParams.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/EditParamsTest.kt`

**Interfaces:**
- Produces:
  - `enum class Adjust(val min: Float, val max: Float, val default: Float, val labelVi: String)` với đúng 11 mục: `LUT_STRENGTH(0,100,100,"Cường độ LUT")`, `EXPOSURE(-100,100,0,"Phơi sáng")`, `CONTRAST(…,"Tương phản")`, `HIGHLIGHTS("Vùng sáng")`, `SHADOWS("Vùng tối")`, `TEMPERATURE("Nhiệt độ màu")`, `TINT("Tông màu")`, `SATURATION("Độ bão hòa")`, `VIBRANCE("Độ rực")`, `SHARPNESS(0,100,0,"Độ nét")`, `NOISE_REDUCTION(0,100,0,"Giảm nhiễu")`.
  - `@Serializable data class EditLayer(val lutId: LutRef? = null, val values: Map<Adjust, Float> = emptyMap())` – null/thiếu = thừa hưởng từ bậc trên. `LutRef` là `@Serializable sealed interface` gồm `data class Use(val id: String)` và `data object None` (chọn rõ "Gốc").
  - `EditLayer.with(adjust: Adjust, value: Float): EditLayer` (kẹp vào min..max), `EditLayer.without(adjust: Adjust): EditLayer`, `EditLayer.withLut(ref: LutRef?): EditLayer`, `val isEmpty: Boolean`.
  - `data class EditParams(val lutId: String?, val values: Map<Adjust, Float>)` với `operator fun get(a: Adjust): Float` (trả default nếu thiếu) và `companion val DEFAULT`.
  - `fun resolve(vararg layers: EditLayer): EditParams` – bậc sau đè bậc trước, theo từng mục.
  - `val EditJson: Json` (`ignoreUnknownKeys = true`, `encodeDefaults = false`) dùng chung cho mọi file JSON của module.

- [ ] **Step 1: Viết test**
  - `resolve()` không layer → `EditParams.DEFAULT`, mọi `get` = default.
  - `resolve(recipe(EXPOSURE=20, LUT=Use("a")), scene(EXPOSURE=-10), photo(CONTRAST=5))` → EXPOSURE −10, CONTRAST 5, lutId "a".
  - `photo.withLut(LutRef.None)` đè `Use("a")` của cảnh → `lutId == null`.
  - `with(EXPOSURE, 250f)` kẹp còn 100; `with(SHARPNESS, -5f)` kẹp còn 0.
  - `without(EXPOSURE)` làm mục đó thừa hưởng lại.
  - JSON khứ hồi: `EditJson.decodeFromString<EditLayer>(EditJson.encodeToString(layer)) == layer`; JSON có khóa lạ `{"values":{},"future":1}` vẫn đọc được.
- [ ] **Step 2:** Chạy `./gradlew :edit:test` → FAIL (chưa có lớp).
- [ ] **Step 3:** Tạo module và cài đặt các kiểu trên.
- [ ] **Step 4:** Chạy `./gradlew :edit:test :ptp:test :app:testDebugUnitTest` → PASS toàn bộ (cả 124 test cũ).
- [ ] **Step 5:** Commit `feat(edit): module edit, thông số chỉnh và gộp 3 bậc`.

### Task 2: Đọc file `.cube`, LUT có sẵn và tìm kiếm không dấu

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/lut/CubeLut.kt`, `edit/src/main/kotlin/com/tetherlut/edit/lut/BuiltInLuts.kt`, `edit/src/main/kotlin/com/tetherlut/edit/TextSearch.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/lut/CubeLutTest.kt`, `edit/src/test/kotlin/com/tetherlut/edit/TextSearchTest.kt`

**Interfaces:**
- Produces:
  - `class CubeLut(val size: Int, val data: FloatArray /* size³×3, thứ tự R nhanh nhất */, val domainMin: FloatArray, val domainMax: FloatArray, val title: String?)` với `fun sample(r: Float, g: Float, b: Float, out: FloatArray)` (trilinear, theo công thức bước 8) và `fun toCubeText(): String`.
  - `object CubeParser { fun parse(text: String): CubeLut }` – ném `LutFormatException(val messageVi: String)`.
  - `object BuiltInLuts { val all: List<Pair<String, CubeLut>> }` – tên tiếng Việt → LUT 33³ sinh bằng code.
  - `object TextSearch { fun normalize(s: String): String; fun matches(query: String, text: String): Boolean }`.

- [ ] **Step 1: Viết test CubeParser**
  - File hợp lệ 2³ có `TITLE "Ấm áp"`, dòng chú thích `#`, dòng trống, xuống dòng CRLF, `DOMAIN_MIN 0 0 0` → `size == 2`, `title == "Ấm áp"`, `data.size == 24`.
  - Thiếu dòng (ít hơn N³) → `LutFormatException`, `messageVi` chứa "thiếu dữ liệu".
  - `LUT_1D_SIZE 1024` → ném, `messageVi` chứa "LUT 1D".
  - `LUT_3D_SIZE 1` hoặc `66` → ném (cho phép 2..65).
  - Số không đọc được (`0.5 abc 0.1`) → ném, `messageVi` nêu số dòng.
  - LUT đồng nhất (identity) N=17: `sample(0.3f,0.6f,0.9f)` ≈ (0.3,0.6,0.9) sai số ≤ 1e-5; điểm giữa hai nút lưới nội suy đúng.
  - `parse(lut.toCubeText())` khứ hồi bằng nhau.
- [ ] **Step 2: Viết test BuiltInLuts:** có đúng 5 LUT tên `"Ấm áp"`, `"Mát lạnh"`, `"Film nhạt"`, `"Tương phản cao"`, `"Đen trắng"`; mỗi LUT `size == 33`; "Đen trắng" cho r == g == b tại mọi điểm thử; mọi giá trị trong 0..1.
- [ ] **Step 3: Viết test TextSearch:** `matches("da sang","Da sáng")`, `matches("do","Đỏ rực")`, `matches("DA","da sáng")`, `matches("","bất kỳ")` đều true; `matches("xanh","Đỏ")` false; `normalize(" Ấm  Áp ") == "am ap"`.
- [ ] **Step 4:** Chạy test → FAIL.
- [ ] **Step 5: Cài đặt.** `normalize`: NFD (`java.text.Normalizer`), bỏ dấu kết hợp (`\p{Mn}`), `đ/Đ → d`, chữ thường, gộp khoảng trắng, trim. `matches`: chuỗi con trên bản đã chuẩn hóa. BuiltInLuts: ấm (r +6%, b −6% kiểu nhân), mát (ngược lại), film nhạt (nâng điểm đen 0.06, giảm bão hòa 15%), tương phản cao (đường cong S), đen trắng (luma) – hình dạng cụ thể do builder chọn.
- [ ] **Step 6:** Chạy test → PASS. Commit `feat(edit): đọc .cube, LUT có sẵn, tìm kiếm không dấu`.

### Task 3: Buổi, Cảnh, gán ảnh vào cảnh và lịch sử hoàn tác

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/session/Model.kt`, `.../session/SceneRules.kt`, `.../session/SessionOps.kt`, `.../session/EditHistory.kt`, `.../session/ExifTime.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/session/SceneRulesTest.kt`, `SessionOpsTest.kt`, `EditHistoryTest.kt`, `ExifTimeTest.kt`

**Interfaces:**
- Consumes: `EditLayer`, `EditParams`, `resolve` (Task 1).
- Produces (mọi lớp `@Serializable`, bất biến):
  - `enum class PhotoSource { CAMERA, LIBRARY }`
  - `data class SavedInfo(val uri: String, val renderKey: String, val savedAtMs: Long)`
  - `data class Photo(val id: String, val file: String /* tương đối so với thư mục Buổi */, val displayName: String, val source: PhotoSource, val captureTimeMs: Long, val addedAtMs: Long, val rawFileName: String? = null, val layer: EditLayer = EditLayer(), val history: EditHistory = EditHistory(), val saved: SavedInfo? = null)`
  - `data class Scene(val id: String, val name: String, val layer: EditLayer = EditLayer(), val photoIds: List<String>)`
  - `data class Session(val id: String, val name: String, val createdAtMs: Long, val recipeName: String? = null, val recipeLayer: EditLayer = EditLayer(), val scenes: List<Scene> = emptyList(), val photos: Map<String, Photo> = emptyMap())`
  - `enum class EditTarget { SESSION, SCENE, PHOTO }`
  - `object SceneRules { fun addPhoto(session: Session, photo: Photo, gapMs: Long, newId: () -> String): Session }`
  - `object SessionOps` với: `resolvedParams(s: Session, photoId: String): EditParams`, `sceneOf(s, photoId): Scene`, `edit(s, target: EditTarget, photoId: String, change: (EditLayer) -> EditLayer): Session`, `applyPhotoToScene(s, photoId): Session`, `applyRecipe(s, name: String?, layer: EditLayer): Session`, `mergeScenes(s, keepId: String, mergeId: String): Session`, `splitScene(s, sceneId: String, atPhotoId: String, newId: () -> String): Session`, `renameScene(s, sceneId, name): Session`, `removePhotos(s, ids: Set<String>): Session`, `clearLutEverywhere(s, lutId: String): Session`, `isEdited(photo): Boolean` (= `!photo.layer.isEmpty`).
  - `data class EditHistory(val states: List<EditLayer> = emptyList(), val index: Int = -1)` với `push(layer)`, `undo(): Pair<EditHistory, EditLayer>?`, `redo(): Pair<EditHistory, EditLayer>?`, `canUndo`, `canRedo`; giữ tối đa **200** trạng thái (bỏ cũ nhất).
  - `object ExifTime { fun parse(dateTimeOriginal: String?, offset: String?, zone: java.time.ZoneId): Long? }` và `fun captureTime(exifMs: Long?, fileModifiedMs: Long?, addedAtMs: Long): Long` (ưu tiên theo thứ tự đó; `fileModifiedMs ≤ 0` coi như không có).

Quy tắc `addPhoto` (quyết định của Claude): ảnh vào cảnh có khoảng thời gian `[đầu − gap, cuối + gap]` chứa giờ chụp của ảnh (nhiều cảnh khớp → cảnh có ảnh gần nhất về thời gian); không cảnh nào khớp → tạo cảnh mới chèn đúng thứ tự thời gian, tên `"Cảnh N"` với N = số cảnh hiện có + 1. Trong cảnh, ảnh xếp theo `captureTimeMs` rồi `id`. Không bao giờ tự gộp/tách cảnh đã có (giữ thao tác tay của thợ). `mergeScenes`: ảnh của cảnh bị gộp sang cảnh giữ lại và ăn theo `layer` của cảnh giữ lại; chỉnh riêng từng ảnh giữ nguyên. `splitScene`: ảnh từ `atPhotoId` trở đi sang cảnh mới ngay sau, sao chép `layer`. `applyPhotoToScene`: `scene.layer` = layer cảnh đè bởi layer ảnh; layer ảnh đó thành rỗng; ảnh khác giữ chỉnh riêng. `applyRecipe`: chỉ thay `recipeName`/`recipeLayer`, không đụng layer cảnh/ảnh. `edit(PHOTO)` đẩy trạng thái mới vào `history` của ảnh; `edit(SCENE|SESSION)` không ghi lịch sử ảnh.

- [ ] **Step 1: Viết test SceneRules**
  - 3 ảnh lúc 10:00, 10:05, 10:30 với gap 10 phút → 2 cảnh `[10:00,10:05]`, `[10:30]`, tên "Cảnh 1", "Cảnh 2".
  - Thêm ảnh 10:12 sau đó → vào cảnh 1 (cách 10:05 bảy phút), không tạo cảnh mới.
  - Ảnh 09:00 thêm sau cùng → cảnh mới đứng **đầu** danh sách.
  - Thợ đã gộp hai cảnh → thêm ảnh mới không tách chúng ra.
  - Thêm ảnh theo thứ tự ngẫu nhiên (xáo 20 ảnh, seed cố định) cho cùng tập cảnh như thêm theo thứ tự thời gian, khi không có ảnh nào nằm giữa hai cụm cách nhau ≤ gap. (Review Focus 4: ảnh có cùng `captureTimeMs` cũng ổn định nhờ xếp theo `id`.)
- [ ] **Step 2: Viết test SessionOps**
  - `resolvedParams` = `resolve(recipeLayer, scene.layer, photo.layer)`.
  - `edit(PHOTO, EXPOSURE=30)` → `isEdited` true, `history.canUndo` true; đổi `recipeLayer` EXPOSURE=50 sau đó → ảnh vẫn 30, ảnh khác 50.
  - `applyPhotoToScene` → mọi ảnh không chỉnh riêng trong cảnh có giá trị của ảnh nguồn; ảnh nguồn `isEdited` false; ảnh có chỉnh riêng khác giữ nguyên.
  - `mergeScenes`, `splitScene`, `renameScene`, `removePhotos` (cảnh rỗng bị bỏ) đúng như quy tắc trên.
  - `clearLutEverywhere(s,"a")` → mọi `LutRef.Use("a")` ở recipe/cảnh/ảnh thành null (thừa hưởng). (Review Focus 2.)
- [ ] **Step 3: Viết test EditHistory:** push 3 → undo 2 lần trả đúng trạng thái → push mới xóa nhánh redo; push 205 lần → `states.size == 200`.
- [ ] **Step 4: Viết test ExifTime:** `"2026:12:10 14:30:05"` + offset `"+07:00"` → đúng epoch ms; không offset → theo `zone`; `"0000:00:00 00:00:00"`, `""`, `null`, `"rác"` → null. `captureTime(null, 0, 99) == 99`; `captureTime(null, 50, 99) == 50`.
- [ ] **Step 5:** Chạy test → FAIL. **Step 6:** Cài đặt. **Step 7:** Chạy test → PASS. Commit `feat(edit): buổi, cảnh, gộp chỉnh 3 bậc, hoàn tác`.

### Task 4: Thư viện LUT (nhóm, nhập, đổi tên, yêu thích, xóa)

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/lut/LutLibrary.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/lut/LutLibraryTest.kt`

**Interfaces:**
- Consumes: `CubeParser`, `CubeLut`, `BuiltInLuts`, `TextSearch`, `EditJson`, `AtomicFiles` (tạo ở task này, dùng lại ở Task 5).
- Produces:
  - `object AtomicFiles { fun write(target: File, bytes: ByteArray); fun writeText(target: File, text: String) }` (`.part` → fsync → rename), file `edit/src/main/kotlin/com/tetherlut/edit/AtomicFiles.kt`.
  - `@Serializable data class LutGroup(val id: String, val name: String)`, `@Serializable data class LutEntry(val id: String, val name: String, val groupId: String, val favorite: Boolean = false, val contentHash: String)`.
  - `class LutLibrary(dir: File)`: `val groups: List<LutGroup>`, `val entries: List<LutEntry>`, `fun load()`, `fun importCube(fileName: String, bytes: ByteArray, groupId: String): LutEntry`, `fun importZip(input: java.io.InputStream, groupId: String): ImportResult` (`data class ImportResult(val added: List<LutEntry>, val errors: List<String>)`), `fun createGroup(name): LutGroup`, `fun renameGroup(id, name)`, `fun deleteGroup(id)` (LUT trong nhóm chuyển sang nhóm "Chưa phân nhóm"), `fun moveGroup(id, toIndex)`, `fun rename(id, name)`, `fun move(id, groupId)`, `fun setFavorite(id, Boolean)`, `fun delete(id)`, `fun get(id): CubeLut?` (có cache), `fun search(query): List<LutEntry>`, `fun ordered(groupId: String?): List<LutEntry>` (yêu thích trước, rồi theo tên).

Lưu trữ: `dir/luts.json` (nhóm + mục), `dir/<id>.cube`. Lần đầu `load()` thư mục trống: tạo nhóm **"Có sẵn"** (5 LUT của `BuiltInLuts`) và nhóm **"Chưa phân nhóm"**. Tên LUT nhập: `TITLE` nếu có, không thì tên file bỏ đuôi. `contentHash`: SHA-256 hex 16 ký tự đầu của nội dung `.cube` đã ghi. `importZip`: chỉ lấy mục đuôi `.cube` (không phân biệt hoa thường), bỏ `__MACOSX/` và file ẩn; **không dùng đường dẫn trong zip để ghi file** (id mới); mỗi file lỗi thêm một dòng vào `errors` dạng `"<tên>: <messageVi>"` và tiếp tục.

- [ ] **Step 1: Viết test** (thư mục tạm của JUnit 5 `@TempDir`):
  - Thư mục trống → `load()` tạo 2 nhóm, 5 LUT nhóm "Có sẵn"; `load()` lần nữa không nhân đôi.
  - `importCube` file lỗi → ném `LutFormatException`, không để lại file nào.
  - Zip gồm `a.cube`, `B.CUBE`, `__MACOSX/._a.cube`, `../../x.cube` (hợp lệ), `hong.cube` (lỗi) → thêm 3 LUT, `errors.size == 1`, không có file nào bị ghi ra ngoài `dir`.
  - `search("am ap")` tìm ra "Ấm áp"; `ordered(group)` đưa LUT yêu thích lên đầu.
  - `deleteGroup` chuyển LUT sang "Chưa phân nhóm"; `delete(id)` xóa file `.cube` và `get(id) == null`.
  - Tạo `LutLibrary` mới trên cùng thư mục → đọc lại đúng mọi thay đổi.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. **Step 4:** PASS. Commit `feat(edit): thư viện LUT có nhóm`.

### Task 5: Lưu Buổi, công thức, cài đặt; dọn ảnh cũ

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/store/SessionStore.kt`, `.../store/RecipeStore.kt`, `.../store/Settings.kt`, `.../store/Cleanup.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/store/SessionStoreTest.kt`, `RecipeStoreTest.kt`, `CleanupTest.kt`

**Interfaces:**
- Consumes: `Session`, `Photo`, `SessionOps.removePhotos` (Task 3), `AtomicFiles`, `EditJson`.
- Produces:
  - `class SessionStore(root: File, log: (String) -> Unit)`: `fun list(): List<Session>` (mới nhất trước, bỏ qua và ghi log Buổi đọc không được), `fun load(id): Session?`, `fun save(s: Session)`, `fun create(name: String, nowMs: Long): Session`, `fun delete(id)` (xóa cả thư mục), `fun sessionDir(id): File`, `fun originalsDir(id): File`.
    Bố cục: `root/<id>/session.json`, `root/<id>/session.json.bak`, `root/<id>/originals/`, `root/<id>/thumbs/`. `save`: chép `session.json` hiện có sang `.bak` rồi ghi mới bằng `AtomicFiles`. `load`: `session.json` hỏng/thiếu → thử `.bak`; cả hai hỏng → null + log.
  - `@Serializable data class Recipe(val name: String, val layer: EditLayer)`; `class RecipeStore(file: File)`: `list()`, `save(recipe)` (trùng tên thì thay), `delete(name)`.
  - `@Serializable data class Settings(val sceneGapMinutes: Int = 10, val activeSessionId: String? = null)`; `class SettingsStore(file: File)`: `get(): Settings`, `update((Settings) -> Settings)`; `sceneGapMinutes` luôn kẹp 1..120.
  - `object Cleanup { fun expiredUnsaved(s: Session, nowMs: Long): Set<String>; const val UNSAVED_TTL_MS = 3*24*3600*1000L; const val LOW_STORAGE_BYTES = 2L*1024*1024*1024; fun isLowStorage(freeBytes: Long): Boolean }` – ảnh hết hạn = `saved == null` và `addedAtMs + UNSAVED_TTL_MS < nowMs`.

- [ ] **Step 1: Viết test**
  - `create` → `save` → `load` khứ hồi bằng nhau; `list()` sắp xếp theo `createdAtMs` giảm dần.
  - Ghi `session.json` thành rác (mô phỏng tắt app giữa chừng) → `load` trả về bản `.bak`; cả hai rác → null, `list()` không ném và log có tên thư mục. (Review Focus 5.)
  - Không còn file `.part` sót lại sau `save` thành công.
  - `RecipeStore`: lưu 2, lưu trùng tên thay thế, xóa, đọc lại từ file.
  - `SettingsStore`: `sceneGapMinutes = 500` → đọc ra 120; file không tồn tại → mặc định.
  - `Cleanup.expiredUnsaved`: ảnh chưa lưu thêm 3 ngày + 1 ms trước → có; ảnh đã lưu cũ → không; ảnh chưa lưu 2 ngày → không. `isLowStorage(2 GB − 1) == true`.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. **Step 4:** PASS. Commit `feat(edit): lưu buổi, công thức, cài đặt, dọn ảnh`.

### Task 6: `ColorMath` (bản tham chiếu CPU), khóa render, chia khối, kích thước xuất

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/render/ColorMath.kt`, `.../render/RenderKey.kt`, `.../render/TilePlanner.kt`, `.../render/ExportSizing.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/render/ColorMathTest.kt`, `RenderKeyTest.kt`, `TilePlannerTest.kt`, `ExportSizingTest.kt`

**Interfaces:**
- Consumes: `EditParams`, `Adjust`, `CubeLut` (Task 1, 2).
- Produces:
  - `object ColorMath { fun render(src: IntArray /* ARGB */, width: Int, height: Int, p: EditParams, lut: CubeLut?): IntArray }` – đúng mục "Công thức màu" ở đầu kế hoạch, alpha giữ 255.
  - `object RenderKey { fun of(p: EditParams, lutHash: String?): String }` – chuỗi ổn định (sắp xếp theo tên `Adjust`, bỏ mục bằng default); dùng để biết ảnh "chưa lưu thay đổi" và làm khóa cache ảnh thu nhỏ.
  - `data class Tile(val x: Int, val y: Int, val w: Int, val h: Int, val srcX: Int, val srcY: Int, val srcW: Int, val srcH: Int)`; `object TilePlanner { fun plan(width: Int, height: Int, maxTile: Int, margin: Int = 1): List<Tile> }` – các ô `(x,y,w,h)` phủ kín ảnh không chồng nhau, mỗi ô ≤ `maxTile − 2*margin`; vùng nguồn = ô nới thêm `margin` mỗi phía, kẹp trong ảnh.
  - `object ExportSizing { fun maxPixels(availBytes: Long): Long; fun sampleSize(width: Int, height: Int, maxPixels: Long): Int }` – `maxPixels = min(availBytes / 4 / 3, 120_000_000)`; `sampleSize` = lũy thừa 2 nhỏ nhất `s` sao cho `(width/s)*(height/s) ≤ maxPixels`.

- [ ] **Step 1: Viết test ColorMath** (ảnh 4×4 đồng màu trừ khi ghi khác; so sánh kênh 8 bit):
  - `EditParams.DEFAULT`, không LUT → ảnh ngẫu nhiên (seed cố định) ra **y hệt** đầu vào.
  - Xám 128 với `EXPOSURE=50` → +1 EV → kênh = 176 ± 1 (sRGB 0.5020 → linear 0.2159, ×2 = 0.4317 → sRGB 0.6884).
  - `CONTRAST=100` trên 200 → 255; trên 50 → 0 (sau kẹp).
  - `SATURATION=-100` trên (200,100,50) → r == g == b == round(luma).
  - `TEMPERATURE=100` trên xám → r > g > b.
  - LUT identity 17³, `LUT_STRENGTH=100` → giống không LUT ±1; LUT "Đen trắng" với `LUT_STRENGTH=0` → giống không LUT.
  - `SHARPNESS=100` trên ảnh đồng màu → không đổi; trên ảnh có cạnh đen/trắng → tương phản tại cạnh tăng.
  - `NOISE_REDUCTION=100` trên xám có nhiễu ±2 → độ lệch chuẩn giảm; cạnh đen/trắng giữ nguyên ±2.
- [ ] **Step 2: Viết test còn lại**
  - `RenderKey`: cùng thông số khác thứ tự map → cùng khóa; đổi một giá trị hoặc `lutHash` → khác khóa; mục bằng default không làm đổi khóa.
  - `TilePlanner.plan(6000, 4000, 2048)`: hợp các ô phủ đúng 24 000 000 điểm, không chồng; mọi `srcW ≤ 2048`; ô ở mép có vùng nguồn kẹp trong ảnh. `plan(16320, 12240, 4096)` (ảnh 200 MP, Review Focus 3) cũng đúng. Ảnh 1×1 → 1 ô.
  - `ExportSizing`: `sampleSize(6000,4000, 120_000_000) == 1`; `sampleSize(16320,12240, 50_000_000) == 2`; `maxPixels(1 GB) == 89_478_485`.
- [ ] **Step 3:** FAIL. **Step 4:** Cài đặt. **Step 5:** PASS. Commit `feat(edit): ColorMath tham chiếu, khóa render, chia khối`.

### Task 7: Bộ dựng ảnh GPU và tự kiểm tra trên máy

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/render/ColorShader.kt` (mã GLSL ES 3.00 + biên dịch program + đặt uniform), `.../render/GlLut.kt` (tải `CubeLut` lên texture 3D), `.../render/PreviewRenderer.kt` (`GLSurfaceView.Renderer`), `.../render/OffscreenRenderer.kt` (EGL14 pbuffer + FBO, chạy trên một luồng riêng), `.../render/GpuSelfCheck.kt`
- Test: `app/src/test/kotlin/com/tetherlut/app/render/ShaderSourceTest.kt`

**Interfaces:**
- Consumes: `EditParams`, `Adjust`, `CubeLut`, `ColorMath`, `TilePlanner`, `Tile` (Task 1, 2, 6).
- Produces:
  - `class PreviewRenderer : GLSurfaceView.Renderer` với `fun setImage(bitmap: Bitmap)`, `fun setParams(p: EditParams, lut: CubeLut?)`, `fun showOriginal(on: Boolean)` – thread-safe, gọi `requestRender()` của view (RENDERMODE_WHEN_DIRTY); vẽ ảnh vừa khung, giữ tỉ lệ.
  - `class OffscreenRenderer(log: (String) -> Unit)` với `suspend fun render(src: Bitmap, p: EditParams, lut: CubeLut?): Bitmap` (cùng kích thước `src`, xử lý theo `TilePlanner.plan(w, h, min(2048, GL_MAX_TEXTURE_SIZE), margin = 1)`), `val maxTextureSize: Int`, `fun close()`. Mọi lệnh GL chạy trên một `HandlerThread`/dispatcher đơn luồng riêng.
  - `object GpuSelfCheck { suspend fun run(r: OffscreenRenderer): Result }` với `data class Result(val ok: Boolean, val maxDiff: Int, val detail: String)`.

Ghi chú cài đặt: một chương trình shader, một lần vẽ quad toàn khung cho mỗi khối; 9 lần lấy mẫu `texelFetch` có kẹp tọa độ cho khối 3×3; texture nguồn `GL_RGBA8` (không dùng sRGB texture, vì công thức tự xử lý gamma); đọc kết quả bằng `glReadPixels(RGBA, UNSIGNED_BYTE)` vào `ByteBuffer` rồi `copyPixelsFromBuffer` (vẽ lật trục Y để ảnh đọc ra đúng chiều). Không có LUT → uniform `uHasLut = 0`. Vùng biên khối lấy từ vùng nguồn có `margin` để khối 3×3 liền mạch giữa các khối.

`GpuSelfCheck`: ảnh thử 32×32 (dải màu + cạnh đen/trắng + nhiễu seed cố định), 4 bộ thông số (mặc định; exposure+contrast+saturation; temperature/tint/shadows/highlights/vibrance; sharpness+noiseReduction + LUT "Ấm áp" strength 70); so sánh `OffscreenRenderer.render` với `ColorMath.render`; `ok = maxDiff ≤ 3`. Đồng thời chạy một lần với `maxTile` nhỏ (16) để kiểm tra ghép khối không lộ đường nối.

- [ ] **Step 1: Viết test `ShaderSourceTest`** (JVM, không cần GPU): mã shader chứa đủ tên uniform cho 11 mục `Adjust` (dạng `u` + tên camelCase, ví dụ `uExposure`, `uLutStrength`), có `uHasLut`, `sampler3D`, hằng `0.04045` và `0.0031308`. Mục đích: không quên mục nào khi thêm thanh chỉnh sau này.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt các lớp trên.
- [ ] **Step 4:** `./gradlew :app:testDebugUnitTest :app:assembleDebug` → PASS. (Phần GPU thật được kiểm bằng `GpuSelfCheck` trên máy người dùng ở Task 10; kết quả ghi log `GPU tự kiểm: OK (sai số tối đa N)` hoặc `GPU tự kiểm: LỆCH …`.)
- [ ] **Step 5:** Commit `feat(app): bộ dựng ảnh GPU và tự kiểm tra`.

### Task 8: Nhập ảnh từ thư viện, đọc ảnh, Lưu/xuất JPEG

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/media/ImageLoader.kt`, `.../media/PhotoImporter.kt`, `.../media/PhotoExporter.kt`, `.../media/RawListExporter.kt`
- Modify: `app/src/main/AndroidManifest.xml` (`WRITE_EXTERNAL_STORAGE` với `android:maxSdkVersion="28"`)
- Test: `app/src/test/kotlin/com/tetherlut/app/media/ExportNamingTest.kt`

**Interfaces:**
- Consumes: `SessionStore`, `Photo`, `PhotoSource`, `ExifTime`, `OffscreenRenderer`, `ExportSizing`, `RenderKey`, `LutLibrary.get`, `SavedInfo`.
- Produces:
  - `object ImageLoader { fun decodeSampled(file: File, maxLongEdge: Int): Bitmap; fun decodeForExport(file: File, maxPixels: Long): Pair<Bitmap, Int /* sampleSize */> }` – ARGB_8888, đã xoay theo EXIF Orientation (dùng lại logic `applyOrientation` của `SpikeViewModel`, chuyển vào đây).
  - `class PhotoImporter(context: Context, store: SessionStore)` với `suspend fun import(sessionId: String, uris: List<Uri>, nowMs: Long): ImportOutcome` (`data class ImportOutcome(val photos: List<Photo>, val failed: List<String>)`): chép từng Uri vào `originals/<uuid>.<đuôi theo MIME: jpg|heic|png|webp>`, tên hiển thị lấy từ `OpenableColumns.DISPLAY_NAME`, giờ chụp = `ExifTime.captureTime(exif DateTimeOriginal+OffsetTimeOriginal, DATE_MODIFIED của Uri nếu có, nowMs)`. Ảnh lỗi không làm hỏng các ảnh khác.
  - `class PhotoExporter(context: Context, renderer: OffscreenRenderer, luts: LutLibrary, log: (String) -> Unit)` với `suspend fun save(session: Session, photo: Photo, params: EditParams): ExportResult` (`data class ExportResult(val saved: SavedInfo, val downscaledToMp: Int?)`).
  - `object ExportNaming { fun fileName(displayName: String): String; fun relativePath(sessionName: String): String }` – `"DSC01234.JPG" → "DSC01234_TL.jpg"`; thư mục `"Pictures/TetherLUT/<tên Buổi đã bỏ ký tự / \\ : * ? \" < > |>"`.
  - `object RawListExporter { fun csv(session: Session): String }` – cột `anh_da_luu,raw,gio_chup,lut,canh`, chỉ ảnh đã Lưu, UTF-8 có BOM để Excel đọc đúng tiếng Việt.

Quy tắc `save` (spec 5.2 mục "Quan hệ với luồng Chụp/Lưu"): `availMem` lấy từ `ActivityManager.MemoryInfo`; `ImageLoader.decodeForExport(file, ExportSizing.maxPixels(availMem))`; render bằng `OffscreenRenderer`; nén JPEG 95 ra file tạm trong `cacheDir`; chép EXIF từ ảnh gốc (DateTimeOriginal, OffsetTime*, Make, Model, LensModel, FNumber, ExposureTime, PhotographicSensitivity, FocalLength, các thẻ GPS), đặt `Orientation = 1`, `Software = "TetherLUT"`; nếu `photo.saved?.uri` còn mở được → ghi đè đúng Uri đó (`"wt"`), không thì `insert` mới vào MediaStore (API ≥ 29: `RELATIVE_PATH` + `IS_PENDING`; API 28: đường dẫn `Pictures/TetherLUT/...` và cần quyền ghi). `renderKey = RenderKey.of(params, lutHash)`. Nếu `sampleSize > 1` → `downscaledToMp` = số MP thực xuất, ghi log, UI báo "Ảnh quá lớn, đã xuất ở X MP" (Review Focus 3).

- [ ] **Step 1: Viết test `ExportNamingTest`** (JUnit 4): `"DSC01234.JPG" → "DSC01234_TL.jpg"`, `"IMG 5.heic" → "IMG 5_TL.jpg"`, `"khong_duoi" → "khong_duoi_TL.jpg"`; `relativePath("Lan/Minh: 10?") == "Pictures/TetherLUT/LanMinh 10"`; `RawListExporter.csv` bắt đầu bằng BOM `﻿`, có dòng tiêu đề và đúng một dòng cho mỗi ảnh đã Lưu.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. **Step 4:** `./gradlew :app:testDebugUnitTest :app:assembleDebug` → PASS.
- [ ] **Step 5:** Commit `feat(app): nhập ảnh từ thư viện, lưu JPEG đầy đủ`.

### Task 9: Khung app, danh sách Buổi, màn Buổi, Cài đặt, nối máy ảnh

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/TetherApp.kt` (`Application`, giữ các đối tượng dùng chung: logger, `SessionStore`, `LutLibrary`, `RecipeStore`, `SettingsStore`, `OffscreenRenderer`, `CameraController`, `UsbCameraConnector`), `.../data/SessionRepository.kt`, `.../camera/CameraHub.kt`, `.../ui/AppNav.kt`, `.../ui/sessions/SessionsScreen.kt`, `.../ui/session/SessionScreen.kt`, `.../ui/session/SessionViewModel.kt`, `.../ui/settings/SettingsScreen.kt`, `.../ui/common/CameraStatusBar.kt`, `.../ui/common/Thumbnails.kt`
- Modify: `MainActivity.kt` (dùng `AppNav`), `AndroidManifest.xml` (`android:name=".app.TetherApp"`; `usb.host` đổi `android:required="false"` để máy tính bảng/giả lập cài được), `strings.xml`
- Delete: `ui/SpikeScreen.kt`, `ui/SpikeViewModel.kt` (chuyển logic camera vào `CameraHub`; giữ `UiLogic.kt` và test của nó)
- Test: `app/src/test/kotlin/com/tetherlut/app/data/SessionRepositoryTest.kt`

**Interfaces:**
- Consumes: mọi thứ của Task 3–8; `CameraController`, `UsbCameraConnector`, `AppImageSink`, `StickyError`, `ReceivedImage` (kế hoạch 1).
- Produces:
  - `class SessionRepository(store: SessionStore, settings: SettingsStore, clock: () -> Long, log: (String) -> Unit)`: `val sessions: StateFlow<List<Session>>`, `fun observe(id): StateFlow<Session?>`, `suspend fun update(id: String, change: (Session) -> Session)` (một `Mutex`, ghi file sau mỗi thay đổi), `suspend fun create(name: String?): Session` (tên mặc định `"Buổi dd/MM HH:mm"`), `suspend fun addPhotos(id: String, photos: List<Photo>)` (qua `SceneRules.addPhoto` với gap từ Settings), `suspend fun activeSessionId(): String` (Buổi đang mở; không còn thì tạo mới), `suspend fun setActive(id)`, `suspend fun delete(id)`, `suspend fun cleanupExpired()` (xóa file gốc + mục ảnh theo `Cleanup.expiredUnsaved`).
  - `class CameraHub` (thay `SpikeViewModel`): giữ `CameraController` + `UsbCameraConnector`; `ImageSink` ghi thẳng vào `originalsDir(activeSessionId)` bằng `AppImageSink`; mỗi `ReceivedImage` → `Photo(source = CAMERA, rawFileName, captureTimeMs = ExifTime từ byte JPEG, dự phòng captureDate PTP rồi giờ hiện tại)` → `addPhotos`. Expose `state: StateFlow<CameraState>`, `lastError`, `problem`, `fun retry()`, `fun onNewUsbIntent(intent)`, `fun rescan()`. Giữ màn hình sáng (`FLAG_KEEP_SCREEN_ON`) khi đang kết nối máy ảnh.

Màn hình (theo phác thảo spec 5.2):
- **Danh sách Buổi**: thẻ gồm tên, ngày, số ảnh, ảnh thu nhỏ đầu tiên; nút "+ Buổi mới"; nhấn giữ → Đổi tên / Xóa (hộp xác nhận: "Xóa buổi này? Ảnh đã Lưu trong thư viện ảnh vẫn còn."). Mở Buổi → `setActive`.
- **Màn Buổi**: thanh trạng thái máy ảnh (`CameraStatusBar`, chỉ hiện khi có cắm hoặc có lỗi, kèm nút "Thử lại"); nút chọn **Công thức** (danh sách từ `RecipeStore`, "Không dùng công thức", "Lưu công thức hiện tại…"); danh sách cảnh: tiêu đề `"<tên> (<số ảnh>)"`, nút "Sửa cảnh", menu Đổi tên / Gộp với cảnh trên / Tách từ ảnh đã chọn; lưới ảnh thu nhỏ **đã chỉnh** (render 320 px bằng `OffscreenRenderer`, cache `thumbs/<photoId>_<hash renderKey>.jpg`), dấu chấm cho ảnh `isEdited`, dấu ✓ cho ảnh đã Lưu, dấu ✓ cam cho "chưa lưu thay đổi" (`saved.renderKey ≠ renderKey hiện tại`); nút "+ Nhập ảnh" mở `ActivityResultContracts.PickMultipleVisualMedia()` (không truyền `maxItems`); menu "Chia sẻ danh sách RAW" (CSV qua FileProvider như chia sẻ log).
- **Cài đặt**: số phút tách cảnh (1–120), dung lượng trống + cảnh báo khi `Cleanup.isLowStorage`, nút "Dọn ảnh chưa lưu quá 3 ngày", kết quả `GpuSelfCheck`, nút "Chia sẻ log", phiên bản + git SHA, hướng dẫn cài đặt máy ảnh (4 mục, chép từ kế hoạch 1).
- Khởi động app: `cleanupExpired()` cho mọi Buổi, chạy `GpuSelfCheck` một lần (nền) và ghi log.

- [ ] **Step 1: Viết test `SessionRepositoryTest`** (JUnit 4, `runBlocking`, thư mục tạm): `create(null)` đặt tên dạng `"Buổi 10/12 14:30"` với clock cố định; `addPhotos` chia cảnh theo gap trong Settings; `activeSessionId()` khi Buổi đang mở đã bị xóa → tạo Buổi mới; 50 `update` song song không mất cập nhật nào (đếm 50 ảnh); `cleanupExpired` xóa file gốc của ảnh chưa lưu quá hạn và giữ ảnh đã lưu.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt repository, `CameraHub`, `TetherApp`, các màn hình.
- [ ] **Step 4:** `./gradlew :edit:test :ptp:test :app:testDebugUnitTest :app:assembleDebug` → PASS.
- [ ] **Step 5:** Commit `feat(app): danh sách buổi, màn buổi, cài đặt, nối máy ảnh`.

### Task 10: Màn sửa ảnh và thư viện LUT; APK thử

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/ui/editor/EditorScreen.kt`, `.../ui/editor/EditorViewModel.kt`, `.../ui/editor/LutStrip.kt`, `.../ui/editor/AdjustSlider.kt`, `.../ui/luts/LutLibraryScreen.kt`
- Modify: `AppNav.kt` (route `editor/{sessionId}/{photoId}?target={SESSION|SCENE|PHOTO}`, `luts`)
- Test: `app/src/test/kotlin/com/tetherlut/app/ui/editor/EditorLogicTest.kt`

**Interfaces:**
- Consumes: `SessionRepository`, `SessionOps`, `EditTarget`, `EditHistory`, `Adjust`, `LutLibrary`, `PreviewRenderer`, `OffscreenRenderer`, `PhotoExporter`, `ImageLoader`, `RecipeStore`.
- Produces: `object EditorLogic` (thuần, để test): `fun sliderValue(s: Session, target: EditTarget, photoId: String, a: Adjust): Float` (giá trị hiệu lực hiển thị), `fun isOverridden(s, target, photoId, a): Boolean` (bậc đang sửa có đặt mục này không), `fun lutStatus(params: EditParams, lib: (String) -> LutEntry?): LutStatus` (`sealed`: `None`, `Ok(entry)`, `Missing` → hiện "LUT đã bị xóa").

Hành vi (spec 5.3, 5.4, 5.5):
- Phác thảo spec 5.4. Tiêu đề: `"Ảnh i/n · <tên cảnh>"`; khi `target = SCENE` tiêu đề `"Sửa cảnh: <tên>"`, `SESSION` → `"Sửa công thức buổi"`.
- Tab: **Màu** (dải LUT theo nhóm: chip nhóm + ô tìm kiếm; mục đầu là "Gốc" = `LutRef.None`; yêu thích trước; mỗi LUT là ảnh thu nhỏ ~160 px của chính ảnh đang sửa qua LUT đó, render nền và cache trong bộ nhớ; thanh "Cường độ LUT"), **Chỉnh** (10 thanh còn lại), **Làm đẹp / Hiệu ứng / AI** (mờ, nhãn "Sắp có").
- Thanh kéo: hiển thị `EditorLogic.sliderValue`; kéo → `SessionOps.edit(target, …with(a, v))`; cập nhật xem trước ngay mỗi lần thay đổi, **ghi file và đẩy lịch sử khi thả tay** (không đẩy 60 trạng thái mỗi giây); chạm 2 lần → `without(a)` (về giá trị của bậc trên). Mục đang đè ở bậc này hiện nhãn đậm.
- Giữ ngón tay trên ảnh → `showOriginal(true)`; thả → `false`.
- ↶ ↷ dùng `EditHistory` của ảnh (chỉ ở `target = PHOTO`).
- Vuốt trái/phải chuyển ảnh trước/sau trong Buổi.
- Nút **"Áp cho cả cảnh"** (`SessionOps.applyPhotoToScene`, chỉ ở `PHOTO`) và **"Lưu"** (`PhotoExporter.save`, chạy nền; hiện "Đang lưu…", xong hiện "Đã lưu" hoặc thông báo thu nhỏ; lỗi hiện tiếng Việt và giữ nguyên chỉnh sửa).
- **Thư viện LUT**: nhóm (tạo, đổi tên, xóa, kéo sắp xếp), LUT (đổi tên, chuyển nhóm, yêu thích, xóa có xác nhận "Ảnh đang dùng LUT này sẽ về Gốc"), nút "Nhập .cube / .zip" (`OpenMultipleDocuments`, MIME `*/*`); xóa LUT gọi `SessionOps.clearLutEverywhere` cho mọi Buổi; kết quả nhập hiện số LUT thêm được và danh sách lỗi.

- [ ] **Step 1: Viết test `EditorLogicTest`:** công thức EXPOSURE=20, cảnh không đặt, ảnh không đặt → `sliderValue(PHOTO) == 20`, `isOverridden(PHOTO) == false`; sau `edit(PHOTO, EXPOSURE=5)` → 5 và true; `lutStatus` với id không còn trong thư viện → `Missing` (Review Focus 2); `LutRef.None` → `None`.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt màn hình và logic.
- [ ] **Step 4:** `./gradlew :edit:test :ptp:test :app:testDebugUnitTest :app:assembleDebug` → PASS; ghi số test.
- [ ] **Step 5:** Commit `feat(app): màn sửa ảnh và thư viện LUT`.
- [ ] **Step 6:** Chép APK ra `/home/user/tetherlut/TetherLUT-ban-thu-2.apk` và gửi người dùng kèm danh sách thử (người dùng thực hiện, gửi log):
  1. Mở app không cắm máy ảnh → vào danh sách Buổi, tạo Buổi.
  2. Nhập 20–30 ảnh chụp ở 2–3 thời điểm khác nhau → cảnh chia đúng.
  3. Chọn LUT "Ấm áp" cho cả buổi bằng "Sửa công thức buổi", đổi LUT cho một cảnh, sửa riêng một ảnh → các bậc đúng như mong đợi, dấu chấm hiện đúng.
  4. Kéo các thanh: xem trước mượt; giữ ngón tay thấy ảnh gốc; hoàn tác/làm lại.
  5. Nhập một file `.cube` của bạn, đặt vào nhóm mới, tìm bằng chữ không dấu.
  6. Lưu một ảnh → mở thư viện ảnh của điện thoại: đúng màu như trên app, đúng độ phân giải gốc, đúng chiều xoay.
  7. Cài đặt → xem dòng "GPU tự kiểm" là OK; chia sẻ log gửi lại.
