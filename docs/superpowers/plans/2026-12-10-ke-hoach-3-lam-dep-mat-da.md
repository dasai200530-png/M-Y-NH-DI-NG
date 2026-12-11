# Kế hoạch 3: Làm đẹp phần A – khuôn mặt và da (chạy trên máy)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tab **Làm đẹp** trong màn sửa ảnh có 6 thanh: Mịn da, Trắng da, Thon mặt, Cằm V, Mắt to, Mũi nhỏ; chỉnh được cho "Tất cả" hoặc **từng khuôn mặt** trong ảnh; áp theo 3 bậc (Công thức → Cảnh → Ảnh) như các thanh màu; xem trước, ảnh thu nhỏ và ảnh Lưu đều có làm đẹp.

**Architecture:** Phân tích ảnh bằng Google MediaPipe chạy trên máy (Face Landmarker 478 điểm + Image Segmenter nhiều lớp), làm **một lần** mỗi ảnh, lưu kết quả cạnh Buổi. Từ kết quả đó, module `:edit` (thuần JVM) tính **kế hoạch làm đẹp**: danh sách phép bóp lưới (warp) theo điểm mặt và mặt nạ da. GPU chạy thêm **một lượt dựng làm đẹp trước lượt màu** (bóp lưới + làm mịn da giữ kết cấu + trắng da), dùng chung cho xem trước, ảnh thu nhỏ và xuất theo khối. `BeautyMath` là bản tham chiếu CPU; app tự so GPU với nó khi khởi động như kế hoạch 2.

**Tech Stack:** Như kế hoạch 2, thêm `com.google.mediapipe:tasks-vision:0.10.26.1`; mô hình `face_landmarker.task` và `selfie_multiclass_256x256.tflite` được Gradle tải lúc build (kiểm SHA-256), không commit vào git.

**Spec:** `docs/superpowers/specs/2026-12-10-trinh-chinh-anh-ai-design.md` mục 5.2 (làm đẹp theo từng người, chỉ trong một ảnh), 5.4, **5.6**, 5.11, 6 bước 2.

**Phạm vi (quyết định của Claude, ghi vào sổ):** spec 5.6 được chia làm hai kế hoạch để mỗi kế hoạch ra một APK thử được. Kế hoạch 3 (này): mịn da, trắng da, thon mặt, cằm V, mắt to, mũi nhỏ, chỉnh theo từng khuôn mặt. Kế hoạch 4: thon người/eo/tay, kéo chân, là phẳng quần áo, xóa vật thể nhỏ, cọ đẩy/khôi phục.

## Global Constraints

- Như kế hoạch 2: thư mục `/home/user/tetherlut`, module `:edit` không phụ thuộc Android SDK, minSdk 28, compileSdk/targetSdk 35, giao diện tiếng Việt, không bao giờ sửa file ảnh gốc, ghi file qua `.part` → fsync → rename.
- Lệnh build/test: `cd /home/user/tetherlut && ./gradlew :edit:test :ptp:test :app:testDebugUnitTest` và `./gradlew :app:assembleDebug`.
- **Tự nhiên là bắt buộc** (spec 5.6): mỗi thanh 0–100, mặc định 0; mức 100 vẫn trong giới hạn trông thật (hằng số trần ghi trong "Công thức làm đẹp"); làm mịn **giữ lại một phần kết cấu da**, không làm mịn mắt, lông mày, môi, tóc.
- Không nhận ra khuôn mặt (nghiêng, che khuất) → bỏ qua người đó, không bóp sai chỗ; báo "Không nhận ra khuôn mặt" (spec 5.6). Mịn da/Trắng da vẫn áp cho vùng da cơ thể nếu bộ tách da thấy da.
- Làm đẹp theo từng người **chỉ trong một ảnh** (spec 5.2); khuôn mặt đánh số theo thứ tự từ trái sang phải trong ảnh.
- Máy đích S24 Ultra; Oppo Reno 5G phải chạy được (chậm hơn được).
- Mô hình (tải lúc build, kiểm SHA-256, không commit):
  - `https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task` — 3 758 596 byte — `64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff`
  - `https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/1/selfie_multiclass_256x256.tflite` — 16 371 837 byte — `c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0`
- Lớp của bộ tách nhiều lớp: 0 nền, 1 tóc, 2 da cơ thể, 3 da mặt, 4 quần áo, 5 khác.

## Chỉ số điểm mặt MediaPipe (478 điểm; đã đối chiếu `face_mesh_connections.py`)

| Vùng | Chỉ số |
|---|---|
| Viền mặt (theo vòng) | 10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109 |
| Mắt phải (bên trái ảnh), theo vòng | 33, 246, 161, 160, 159, 158, 157, 173, 133, 155, 154, 153, 145, 144, 163, 7 |
| Mắt trái, theo vòng | 263, 466, 388, 387, 386, 385, 384, 398, 362, 382, 381, 380, 374, 373, 390, 249 |
| Lông mày phải | 46, 53, 52, 65, 55, 70, 63, 105, 66, 107 (vùng = bao lồi các điểm) |
| Lông mày trái | 276, 283, 282, 295, 285, 300, 293, 334, 296, 336 (bao lồi) |
| Môi ngoài, theo vòng | 61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 375, 321, 405, 314, 17, 84, 181, 91, 146 |
| Tâm mống mắt phải / trái | 468 / 473 |
| Góc mắt phải (ngoài, trong) / trái | 33, 133 / 263, 362 |
| Cánh mũi phải / trái; đầu mũi | 48 / 278; 4 |
| Sống mũi (trục giữa mặt) | 168 → 152 (cằm) |
| Hàm dưới phải / trái | 172, 136, 150 / 397, 365, 379 |
| Gần cằm phải / trái | 149 / 378 |
| Mép mặt phải / trái (đo bề rộng mặt) | 234 / 454 |

## Công thức làm đẹp (nguồn sự thật – `WarpField`, `BeautyMath` và shader phải giống hệt)

Tọa độ điểm ảnh `p` (đơn vị pixel của ảnh đang dựng, gốc góc trên-trái, x sang phải, y xuống). Điểm mặt lưu chuẩn hóa 0..1, đổi sang pixel bằng nhân với rộng/cao ảnh. `Wf` = khoảng cách điểm 234–454 (pixel). `w(r, R) = (1 − (r/R)²)²` nếu `r < R`, ngược lại 0.

**1. Bóp lưới (ánh xạ ngược):** điểm ra `p` lấy màu nguồn tại `q = p + Σ dᵢ(p)`; lấy mẫu nguồn bằng nội suy song tuyến (bilinear), tọa độ kẹp trong ảnh.
- Phép **phóng (SCALE)** tâm `C`, bán kính `R`, độ `a`: `d(p) = −(p − C) · a · w(|p−C|, R)`.
- Phép **dời (MOVE)** tâm `C`, bán kính `R`, véc-tơ `V`: `d(p) = −V · w(|p−C|, R)`.
- Từ điểm mặt (mỗi khuôn mặt; `s = giá trị thanh / 100`):
  - Mắt to: 2 phép SCALE, `C` = tâm mống mắt (468, 473), `R = 1.6 ×` độ dài góc mắt (33–133, 263–362), `a = 0.25·s`.
  - Thon mặt: 6 phép MOVE tại 172, 136, 150, 397, 365, 379; `V` hướng **vuông góc vào trục 168→152**, độ dài `0.06·s·Wf`; `R = 0.35·Wf`.
  - Cằm V: 2 phép MOVE tại 149, 378; `V` vuông góc vào trục, độ dài `0.05·s·Wf`; `R = 0.25·Wf`.
  - Mũi nhỏ: 2 phép MOVE tại 48, 278; `V` hướng ngang (vuông góc trục) về phía trục, độ dài `0.03·s·Wf`; `R = 0.12·Wf`.
  - Phép có `s = 0` bị bỏ. Tối đa **64** phép mỗi ảnh; dư thì bỏ phép của khuôn mặt **nhỏ nhất** trước (ghi log).
- **Biên an toàn** (để chia khối): `bound = Σ (SCALE: a·R; MOVE: |V|)`, khối xuất cần lề `ceil(bound) + 2`.

**2. Mặt nạ da** `M(p) ∈ [0,1]` (dựng trên CPU, cạnh dài 512 px, lấy mẫu song tuyến): 1 ở điểm có lớp 2 hoặc 3; **0 trong** đa giác mắt, lông mày (bao lồi), môi ngoài nới rộng 15% quanh tâm của chúng; làm mềm bằng box blur bán kính 4 px (ở 512 px), hai lượt. Bản đồ **mã khuôn mặt** `F(p)` (cùng kích thước, lấy mẫu gần nhất): `k+1` bên trong viền mặt của khuôn mặt `k`, 0 ở ngoài.

**3. Mịn da** (trên ảnh sau bước 1): `ρ = 0.015 ×` trung vị `Wf` các khuôn mặt (pixel; không có mặt thì `ρ = 0.004 ×` cạnh dài ảnh). 16 điểm lấy mẫu `oⱼ`: 8 điểm bán kính `0.5ρ` góc `j·45°`, 8 điểm bán kính `ρ` góc `j·45° + 22.5°`. `wⱼ = exp(−‖cⱼ − c‖² / (2·0.08²))` (khoảng cách RGB 0..1). `s = (c + Σ wⱼcⱼ) / (1 + Σ wⱼ)`. `k = 0.85 · smooth/100`. `c ← c + (s − c)·k·M(p)`.
**4. Trắng da:** `t = whiten/100 · M(p)`; `c ← c + (1 − c)·0.18·t`; `c.b ← c.b + 0.04·t·(1 − c.b)`; kẹp 0..1.
- `smooth`, `whiten` tại điểm `p`: nếu `F(p) = k+1` dùng giá trị của khuôn mặt `k`, ngược lại dùng giá trị "Tất cả".
- Sau bước 4 ảnh đi vào lượt màu của kế hoạch 2 (không đổi).

## Review Focus

1. **Ảnh không có khuôn mặt / mặt nghiêng / mặt bị che**: không bóp, không crash, thanh mặt bị khóa kèm "Không nhận ra khuôn mặt"; Mịn/Trắng da vẫn chạy nếu có da. → test Task 2, Task 3, Task 7.
2. **Ảnh nhóm nhiều người** (6+ mặt, mặt nhỏ ở xa): đánh số trái→phải ổn định; giới hạn 64 phép bỏ đúng mặt nhỏ nhất. → test Task 2.
3. **Xem trước và ảnh Lưu phải giống nhau** về làm đẹp (bán kính tính theo bề rộng mặt, không theo kích thước ảnh dựng). → test Task 4 (cùng kết quả ở hai độ phân giải, sai số nhỏ) và Task 6.
4. **Xuất theo khối không lộ đường nối** khi bóp lưới kéo điểm ảnh qua biên khối. → test Task 6 (GpuSelfCheck `maxTile` nhỏ).
5. **Ảnh đã chỉnh màu ở kế hoạch 2, mở bằng bản mới**: JSON cũ (không có trường mặt) đọc được, không thay đổi kết quả; ảnh chưa phân tích không bị chặn mở hay chặn Lưu. → test Task 1 và Task 7.

---

### Task 1: Thanh làm đẹp và chỉnh theo từng khuôn mặt trong mô hình dữ liệu

**Files:**
- Modify: `edit/src/main/kotlin/com/tetherlut/edit/EditParams.kt`, `edit/src/main/kotlin/com/tetherlut/edit/render/RenderKey.kt`, `app/src/main/kotlin/com/tetherlut/app/render/ColorShader.kt` (chỉ khai báo uniform cho nhóm COLOR), `app/src/main/kotlin/com/tetherlut/app/ui/editor/EditorScreen.kt` (tab Chỉnh chỉ liệt kê nhóm COLOR trừ `LUT_STRENGTH`)
- Test: `edit/src/test/kotlin/com/tetherlut/edit/EditParamsTest.kt`, `.../render/RenderKeyTest.kt`, `app/src/test/kotlin/com/tetherlut/app/render/ShaderSourceTest.kt`

**Interfaces:**
- Produces:
  - `enum class AdjustGroup { COLOR, BEAUTY }`; `Adjust` thêm tham số `group: AdjustGroup` (11 mục cũ = COLOR) và 6 mục BEAUTY (0..100, mặc định 0): `SKIN_SMOOTH("Mịn da")`, `SKIN_WHITEN("Trắng da")`, `FACE_SLIM("Thon mặt")`, `CHIN_V("Cằm V")`, `EYE_ENLARGE("Mắt to")`, `NOSE_SLIM("Mũi nhỏ")`. `Adjust.color: List<Adjust>`, `Adjust.beauty: List<Adjust>` (companion).
  - `EditLayer` thêm `val faces: Map<Int, Map<Adjust, Float>> = emptyMap()` (chỉ mục BEAUTY; khóa = số thứ tự khuôn mặt 0..), `fun withFace(face: Int, a: Adjust, v: Float): EditLayer` (bỏ qua nếu `a.group != BEAUTY` hoặc NaN; kẹp), `fun withoutFace(face: Int, a: Adjust): EditLayer` (map mặt rỗng thì bỏ khóa), `isEmpty` tính cả `faces`.
  - `EditParams` thêm `val faces: Map<Int, Map<Adjust, Float>> = emptyMap()` và `fun forFace(face: Int, a: Adjust): Float` (= `faces[face]?.get(a) ?: get(a)`). `resolve` gộp `faces` theo từng mặt, từng mục, bậc sau đè bậc trước.
  - `RenderKey.of(p: EditParams, lutHash: String?, analysisKey: String? = null): String` — thêm `faces` (sắp xếp ổn định) và `analysisKey`; `analysisKey` chỉ góp vào khóa khi có ít nhất một giá trị BEAUTY khác 0 (ở `values` hoặc `faces`). Khóa của thông số chỉ có màu **không đổi** so với kế hoạch 2.
- [ ] **Step 1: Viết test:** `Adjust.entries.size == 17`, `Adjust.color.size == 11`, `Adjust.beauty.size == 6`; `withFace(0, EXPOSURE, 10f)` không đổi layer; `resolve(scene(SKIN_SMOOTH=40), photo(faces={1:{SKIN_SMOOTH=70}}))` → `forFace(0, SKIN_SMOOTH)=40`, `forFace(1, …)=70`; `withoutFace` về thừa hưởng; JSON của kế hoạch 2 (không có `faces`) đọc ra `faces` rỗng; JSON khứ hồi có `faces`. RenderKey: thông số chỉ màu cho khóa giống `RenderKey.of(p, h)` của kế hoạch 2 (so với chuỗi chụp từ code hiện tại trước khi sửa); thêm `analysisKey` khi không có giá trị làm đẹp → khóa không đổi; có làm đẹp → đổi `analysisKey` làm đổi khóa; đổi `faces` làm đổi khóa. ShaderSourceTest: đổi khẳng định `11` thành `Adjust.color.size == 11` và chỉ xét nhóm COLOR.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. **Step 4:** Chạy lệnh test đầy đủ → PASS. **Step 5:** Commit `feat(edit): thanh làm đẹp và chỉnh theo từng khuôn mặt`.

### Task 2: Hình học khuôn mặt và kế hoạch bóp lưới

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/beauty/FaceMesh.kt` (bảng chỉ số điểm ở đầu kế hoạch), `.../beauty/Warp.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/beauty/WarpTest.kt`

**Interfaces:**
- Consumes: `EditParams.forFace`, `Adjust` (Task 1).
- Produces:
  - `@Serializable data class FaceData(val landmarks: FloatArray /* 478×2, x,y chuẩn hóa 0..1 */)` với `fun point(i: Int, w: Int, h: Int): Vec2`, `fun widthPx(w, h): Float` (234–454), `val centerX: Float` (trung bình x viền mặt); equals/hashCode theo nội dung mảng.
  - `data class Vec2(val x: Float, val y: Float)` (toán tử cơ bản).
  - `object FaceMesh` — các mảng chỉ số trong bảng (`OVAL`, `RIGHT_EYE`, `LEFT_EYE`, `RIGHT_BROW`, `LEFT_BROW`, `LIPS_OUTER`, hằng `IRIS_R=468`, `IRIS_L=473`, …).
  - `sealed interface WarpOp { val c: Vec2; val r: Float }` với `data class Scale(c, r, val a: Float)` và `data class Move(c, r, val v: Vec2)`.
  - `object WarpPlanner { const val MAX_OPS = 64; fun plan(faces: List<FaceData>, p: EditParams, w: Int, h: Int, log: (String) -> Unit = {}): List<WarpOp> }` — đúng mục 1 "Công thức làm đẹp"; mặt thứ `k` trong danh sách dùng `p.forFace(k, …)`.
  - `object WarpField { fun displacement(x: Float, y: Float, ops: List<WarpOp>, out: FloatArray); fun bound(ops: List<WarpOp>): Float }`.
  - `fun List<FaceData>.sortedLeftToRight(): List<FaceData>` (theo `centerX`).
- [ ] **Step 1: Viết test** (mặt tổng hợp: dựng `FaceData` từ một khuôn mặt chuẩn đặt trong test – các điểm của bảng ở vị trí hợp lý, các điểm khác ở tâm mặt):
  - Mọi thanh = 0 → `plan` rỗng; `displacement` = 0 mọi nơi.
  - `EYE_ENLARGE=100`: 2 phép Scale, `a = 0.25`, `R = 1.6 ×` độ dài góc mắt; điểm cách tâm mống mắt 0.5R bị lấy mẫu **gần tâm hơn** (phóng to); điểm ngoài R không dời.
  - `FACE_SLIM=100`: 6 phép Move, `|V| = 0.06·Wf`, `V` vuông góc trục 168→152 và hướng vào trong (dấu tích vô hướng với véc-tơ từ điểm tới trục > 0); mặt nghiêng (trục không thẳng đứng) vẫn đúng hướng.
  - `CHIN_V`, `NOSE_SLIM` đúng số phép, độ dài, bán kính.
  - 7 khuôn mặt mỗi mặt đủ 12 phép → còn 64 phép, các phép bị bỏ là của mặt có `Wf` nhỏ nhất (Review Focus 2), log có ghi.
  - `sortedLeftToRight` ổn định với 3 mặt.
  - `bound` = tổng đúng công thức; mọi `|displacement|` thử trên lưới điểm ≤ `bound`.
  - Giá trị theo mặt: mặt 1 `FACE_SLIM=100`, "Tất cả" = 0 → chỉ mặt 1 có phép.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. **Step 4:** PASS. Commit `feat(edit): hình học khuôn mặt và kế hoạch bóp lưới`.

### Task 3: Kết quả phân tích ảnh, mặt nạ da và lưu trữ

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/beauty/PhotoAnalysis.kt`, `.../beauty/SkinMask.kt`, `.../beauty/AnalysisStore.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/beauty/SkinMaskTest.kt`, `AnalysisStoreTest.kt`

**Interfaces:**
- Consumes: `FaceData`, `FaceMesh` (Task 2), `AtomicFiles`, `EditJson`.
- Produces:
  - `@Serializable data class PhotoAnalysis(val version: Int = 1, val imageW: Int, val imageH: Int, val faces: List<FaceData>, val maskW: Int, val maskH: Int)` (mặt đã sắp trái→phải) với `val key: String` (= `"v$version-" +` 16 ký tự hex đầu SHA-256 của JSON) — dùng làm `analysisKey`.
  - `class CategoryMask(val w: Int, val h: Int, val data: ByteArray)` (mỗi byte = lớp 0..5).
  - `class SkinMasks(val w: Int, val h: Int, val skin: ByteArray /* 0..255 */, val faceId: ByteArray /* 0 hoặc k+1 */)`; `object SkinMask { const val LONG_EDGE = 512; fun build(cat: CategoryMask, faces: List<FaceData>, imageW: Int, imageH: Int): SkinMasks }` — đúng mục 2 "Công thức làm đẹp" (đổi tỉ lệ mặt nạ lớp sang 512 bằng lấy mẫu gần nhất; tô đa giác bằng quét dòng; nới 15% quanh trọng tâm).
  - `class AnalysisStore(sessionDir: File, log: (String) -> Unit)`: `fun save(photoId: String, a: PhotoAnalysis, mask: CategoryMask)`, `fun load(photoId: String): Pair<PhotoAnalysis, CategoryMask>?` (thiếu/hỏng → null + log, không ném), `fun delete(photoId: String)`. Tệp: `analysis/<photoId>.json` và `analysis/<photoId>.mask` (đầu tệp: `"TLMK"`, w u32, h u32 little-endian, rồi `w*h` byte).
- [ ] **Step 1: Viết test**
  - Mặt nạ lớp toàn "da mặt" + một mặt tổng hợp → `skin` = 255 ở má, **= 0 tại tâm mắt, tâm môi, giữa lông mày**; `faceId` = 1 trong viền mặt, 0 ngoài.
  - Lớp "tóc"/"quần áo"/"nền" → `skin` = 0; lớp "da cơ thể" → 255 (sau làm mềm, đo ở xa biên).
  - Không có mặt → `faceId` toàn 0, `skin` theo lớp (Review Focus 1).
  - Ảnh dọc và ngang: `w, h` có cạnh dài 512 và đúng tỉ lệ.
  - Hai mặt → mã 1 và 2 đúng thứ tự trái→phải.
  - `AnalysisStore` khứ hồi bằng nhau; `.mask` sai đầu tệp hoặc thiếu byte → `load` trả null và log; `delete` xóa cả hai tệp; không còn tệp `.part`.
  - `PhotoAnalysis.key` đổi khi đổi một điểm mặt.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. **Step 4:** PASS. Commit `feat(edit): kết quả phân tích, mặt nạ da, lưu trữ`.

### Task 4: `BeautyMath` (bản tham chiếu CPU) và kế hoạch dựng

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/beauty/BeautyPlan.kt`, `.../beauty/BeautyMath.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/beauty/BeautyMathTest.kt`

**Interfaces:**
- Consumes: Task 1–3.
- Produces:
  - `class BeautyPlan(val ops: List<WarpOp> /* tọa độ chuẩn hóa: c chia (w,h), r và v chia cạnh dài */, val masks: SkinMasks?, val smoothAll: Float, val whitenAll: Float, val smoothFace: FloatArray /* chỉ số = mặt */, val whitenFace: FloatArray, val radiusNorm: Float /* ρ chia cạnh dài */)` với `val isIdentity: Boolean` và `fun marginPx(w: Int, h: Int): Int` (= `ceil(bound·cạnh dài) + 2 + ceil(ρ px) + 1`).
  - `object BeautyPlanner { fun plan(analysis: PhotoAnalysis?, cat: CategoryMask?, p: EditParams): BeautyPlan }` — `analysis == null` hoặc mọi thanh BEAUTY = 0 → `isIdentity`. Tọa độ **chuẩn hóa** để cùng một kế hoạch dùng cho mọi độ phân giải (Review Focus 3).
  - `object BeautyMath { fun render(src: IntArray, w: Int, h: Int, plan: BeautyPlan): IntArray }` — đúng mục 1, 3, 4 (bilinear có kẹp; `M`, `F` lấy mẫu từ `SkinMasks` theo tọa độ chuẩn hóa: `M` song tuyến, `F` gần nhất); ra 8 bit `round`.
- [ ] **Step 1: Viết test**
  - Kế hoạch `isIdentity` → ảnh ra y hệt ảnh vào.
  - Một phép Scale ở giữa ảnh 64×64 có vòng tròn đen → vòng tròn ra **to hơn** (đếm điểm đen tăng), ngoài `R` không đổi.
  - `smooth=100`, mặt nạ toàn 1, ảnh xám nhiễu ±6 → độ lệch chuẩn giảm ≥ 50%; cạnh đen/trắng giữ ±8 (bộ lọc song phương). Mặt nạ = 0 → không đổi.
  - `whiten=100` mặt nạ 1 → luma tăng, kênh b tăng hơn r; mặt nạ 0 → không đổi.
  - `faceId`: vùng mặt 1 dùng `smoothFace[0]`, ngoài mặt dùng `smoothAll`.
  - **Hai độ phân giải** (Review Focus 3): cùng kế hoạch dựng ảnh 128×128 và 256×256 (ảnh nguồn 256 thu nhỏ đúng 2 lần), thu nhỏ kết quả 256 về 128 → sai khác trung bình ≤ 3/255.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. **Step 4:** PASS. Commit `feat(edit): BeautyMath tham chiếu và kế hoạch dựng`.

### Task 5: Phân tích ảnh bằng MediaPipe trên máy

**Files:**
- Modify: `app/build.gradle.kts` (dependency `com.google.mediapipe:tasks-vision:0.10.26.1`; task `fetchModels` tải 2 mô hình vào `build/generated/mediapipe/assets/models/`, kiểm SHA-256 ở Global Constraints, bỏ qua nếu đã có và đúng, xóa và báo lỗi rõ nếu sai; `preBuild` phụ thuộc nó; thêm thư mục vào `sourceSets["main"].assets`; `androidResources { noCompress += listOf("task", "tflite") }`)
- Create: `app/src/main/kotlin/com/tetherlut/app/beauty/FaceAnalyzer.kt`, `.../beauty/AnalysisRepository.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/data/SessionRepository.kt` (xóa phân tích khi ảnh bị xóa/dọn), `TetherApp.kt` (khởi tạo lười, ngoài luồng chính)
- Test: `app/src/test/kotlin/com/tetherlut/app/beauty/AnalysisRepositoryTest.kt`

**Interfaces:**
- Consumes: `PhotoAnalysis`, `CategoryMask`, `AnalysisStore`, `FaceData.sortedLeftToRight` (Task 2–3); `ImageLoader.decodeSampled`.
- Produces:
  - `interface Analyzer { suspend fun analyze(original: File): Pair<PhotoAnalysis, CategoryMask> }` (không có kiểu Android trong chữ ký, để test JVM dùng bản giả); `class FaceAnalyzer(context: Context, log: (String) -> Unit) : Analyzer, Closeable` — tự đọc ảnh bằng `ImageLoader.decodeSampled(file, 1280)` (đã xoay theo EXIF), `FaceLandmarker` (IMAGE mode, `numFaces = 6`, `minFaceDetectionConfidence = 0.5`) và `ImageSegmenter` (`outputCategoryMask = true`, `outputConfidenceMasks = false`); mô hình từ `assets/models/`; chạy trên một luồng riêng; mặt sắp trái→phải.
  - `class AnalysisRepository(analyzer: () -> Analyzer, storeFor: (sessionId: String) -> AnalysisStore, log: (String) -> Unit)`: `suspend fun get(sessionId: String, photoId: String, original: File): Pair<PhotoAnalysis, CategoryMask>?` (đọc cache trên đĩa; không có thì phân tích, lưu, trả; lỗi → null + log, **không ném**, kể cả OutOfMemoryError); `fun cached(sessionId, photoId): Pair<…>?` (chỉ đọc đĩa, không phân tích); `val status: StateFlow<Map<String, AnalysisStatus>>` (`RUNNING`, `DONE`, `FAILED`) theo `photoId`; một ảnh chỉ phân tích một lần dù nhiều nơi gọi cùng lúc.
- [ ] **Step 1: Viết test `AnalysisRepositoryTest`** (JUnit 4, `Analyzer` giả, thư mục tạm): lần đầu gọi analyzer và lưu; lần sau đọc từ đĩa (analyzer không bị gọi lại); 5 lời gọi `get` song song → analyzer gọi 1 lần; analyzer ném `RuntimeException` hoặc `OutOfMemoryError` → `get` trả null, status `FAILED`, log có tên ảnh.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt (gồm `fetchModels`; chạy `./gradlew :app:assembleDebug` một lần để chứng minh tải và kiểm SHA-256 chạy; APK chứa `assets/models/*.task|*.tflite`, kiểm bằng `unzip -l`).
- [ ] **Step 4:** Lệnh test đầy đủ + `assembleDebug` → PASS. **Step 5:** Commit `feat(app): phân tích khuôn mặt và da bằng MediaPipe`.

### Task 6: Lượt dựng làm đẹp trên GPU

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/render/BeautyShader.kt` (mã GLSL + chương trình + uniform; mã nguồn đọc được từ JVM như `ShaderSource`), `.../render/RenderInput.kt`
- Modify: `OffscreenRenderer.kt`, `PreviewRenderer.kt`, `GpuSelfCheck.kt`
- Test: `app/src/test/kotlin/com/tetherlut/app/render/BeautyShaderSourceTest.kt`

**Interfaces:**
- Consumes: `BeautyPlan`, `BeautyMath`, `WarpOp` (Task 2, 4), `TilePlanner`, `ColorShader` (kế hoạch 2).
- Produces:
  - `data class RenderInput(val params: EditParams, val lut: CubeLut?, val beauty: BeautyPlan?)`.
  - `OffscreenRenderer.render(src: Bitmap, input: RenderInput): Bitmap` (giữ hàm cũ `render(src, p, lut)` gọi sang với `beauty = null`); khi `beauty` không phải identity: mỗi khối tải vùng nguồn với lề `beauty.marginPx(w,h)`, lượt 1 = BeautyShader vào FBO trung gian (vùng khối + 1 px), lượt 2 = ColorShader đọc FBO đó; `TilePlanner.plan(w, h, maxTile, margin)` với `margin` đó.
  - `PreviewRenderer.setInput(input: RenderInput)` (giữ `setParams` gọi sang); hai lượt khi có làm đẹp: BeautyShader vào texture cỡ ảnh xem trước, ColorShader vẽ ra màn hình.
  - BeautyShader: uniform `uOps[128]` (`vec4`, mỗi phép 2 phần tử: `(c.x, c.y, r, kind)` và `(a hoặc v.x, v.y, 0, 0)`, `kind` 0 = Scale, 1 = Move), `uOpCount`, `uSkin` (sampler2D R8, `GL_LINEAR`), `uFaceId` (sampler2D R8, đọc bằng `texelFetch` gần nhất), `uSmoothAll`, `uWhitenAll`, `uSmoothFace[6]`, `uWhitenFace[6]`, `uRadius`, kích thước ảnh đầy đủ và gốc khối (để đổi tọa độ khối ↔ chuẩn hóa). Lấy mẫu nguồn song tuyến **thủ công** bằng `texelFetch` 4 điểm (giống `BeautyMath`, không phụ thuộc độ chính xác lọc của GPU).
  - `GpuSelfCheck` thêm 2 trường hợp: (a) ảnh 64×64, kế hoạch tự dựng có 1 Scale + 1 Move + mặt nạ da nửa ảnh + `faceId` một ô, smooth 80, whiten 60 — so `OffscreenRenderer.render` với `BeautyMath.render` rồi `ColorMath.render`, `ok` khi sai số tối đa ≤ **6**; (b) như (a) với `maxTile = 24` (Review Focus 4). Kết quả ghi chung dòng "GPU tự kiểm".
- [ ] **Step 1: Viết test `BeautyShaderSourceTest`:** mã có `uOps`, `uOpCount`, `uSkin`, `uFaceId`, `uSmoothAll`, `uWhitenAll`, `uSmoothFace`, `uWhitenFace`, `uRadius`, hằng `0.85`, `0.18`, `0.04`, `0.08`, `22.5` hoặc tương đương radian, và mỗi uniform được dùng sau `void main()` hoặc trong hàm được `main` gọi.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt. (Nếu có `glslangValidator`, biên dịch thử shader như kế hoạch 2.)
- [ ] **Step 4:** Lệnh test đầy đủ + `assembleDebug` → PASS. **Step 5:** Commit `feat(app): lượt dựng làm đẹp trên GPU`.

### Task 7: Nối vào app – tab Làm đẹp, ảnh thu nhỏ, Lưu; APK thử

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/ui/editor/BeautyPanel.kt`, `.../ui/editor/FaceMarkers.kt`
- Modify: `EditorViewModel.kt`, `EditorScreen.kt`, `EditorLogic` (trong file hiện có), `SliderEdits.kt` (nếu cần cho mục theo mặt), `ui/common/Thumbnails.kt`, `media/PhotoExporter.kt`, `TetherApp.kt`, `strings.xml`
- Test: `app/src/test/kotlin/com/tetherlut/app/ui/editor/BeautyLogicTest.kt`

**Interfaces:**
- Consumes: mọi thứ của Task 1–6; `SessionOps.edit` với `EditLayer.withFace/withoutFace`.
- Produces: `object BeautyLogic` (thuần): `fun sliderValue(s: Session, target: EditTarget, photoId: String, face: Int?, a: Adjust): Float`, `fun isOverridden(…, face: Int?, a): Boolean`, `fun faceEnabled(a: Adjust, faceCount: Int): Boolean` (thanh mặt khóa khi `faceCount == 0`; Mịn/Trắng da luôn mở), `fun change(layer: EditLayer, face: Int?, a: Adjust, v: Float?): EditLayer` (`face == null` → `with/without`; có mặt → `withFace/withoutFace`).

Hành vi:
- Tab **Làm đẹp** (bỏ nhãn "Sắp có"): hàng chọn **"Tất cả" · "Mặt 1" · "Mặt 2" …** (chọn mặt chỉ ở `target = PHOTO`); 6 thanh, kéo/thả/chạm 2 lần giống tab Chỉnh (một mục lịch sử mỗi cử chỉ). Khi đang chọn một mặt, thanh hiển thị `forFace` và nhãn đậm nếu mặt đó đè.
- Mở ảnh → gọi `AnalysisRepository.get` nền; trong lúc chạy hiện "Đang nhận diện khuôn mặt…"; xong: vẽ **số thứ tự mặt** lên ảnh xem trước (huy hiệu nhỏ ở góc trên viền mặt, theo tọa độ chuẩn hóa đổi sang khung xem); không có mặt → "Không nhận ra khuôn mặt" và khóa 4 thanh mặt; lỗi phân tích → "Không phân tích được ảnh – xem log", làm đẹp tắt, các tab khác vẫn chạy.
- Xem trước dùng `RenderInput(params, lut, BeautyPlanner.plan(analysis, mask, params))`; trong lúc kéo vẫn tính lại kế hoạch (rẻ) mỗi lần đổi.
- **Ảnh thu nhỏ** và **khóa "chưa lưu thay đổi"**: dùng `AnalysisRepository.cached` (không tự phân tích hàng loạt) và `RenderKey.of(params, lutHash, analysis?.key)`; một chỗ tính khóa dùng chung cho Thumbnails, Editor và PhotoExporter (gộp phần trùng lặp đã ghi ở kế hoạch 2).
- **Lưu**: nếu thông số có làm đẹp mà chưa có phân tích → phân tích trước (hiện "Đang nhận diện khuôn mặt…"), rồi xuất với `BeautyPlan`; phân tích lỗi → vẫn Lưu **không làm đẹp** và báo "Không phân tích được ảnh – đã lưu không làm đẹp".
- Ảnh chỉ chỉnh màu (kế hoạch 2) mở và Lưu y như cũ (Review Focus 5).

- [ ] **Step 1: Viết test `BeautyLogicTest`:** cảnh `SKIN_SMOOTH=40`, ảnh mặt 1 `=70` → `sliderValue(face=null)=40`, `sliderValue(face=1)=70`, `isOverridden(face=1)=true`, `isOverridden(face=0)=false`; `change(layer, 1, FACE_SLIM, null)` bỏ đè; `faceEnabled(FACE_SLIM, 0) == false`, `faceEnabled(SKIN_SMOOTH, 0) == true`; JSON Buổi của kế hoạch 2 mở ra mọi giá trị làm đẹp = 0.
- [ ] **Step 2:** FAIL. **Step 3:** Cài đặt.
- [ ] **Step 4:** Lệnh test đầy đủ + `assembleDebug` → PASS; ghi tổng số test.
- [ ] **Step 5:** Commit `feat(app): tab làm đẹp, nối phân tích vào xem trước, ảnh thu nhỏ và lưu`.
- [ ] **Step 6:** Chép APK ra `/home/user/tetherlut/TetherLUT-ban-thu-3.apk` (không commit). Danh sách thử cho người dùng:
  1. Mở một ảnh chân dung → thấy "Đang nhận diện khuôn mặt…" rồi số "1" trên mặt.
  2. Tab Làm đẹp: kéo từng thanh lên 100 → vẫn trông thật (da còn kết cấu, mắt/môi/tóc không bị mịn, nền sau mặt không cong rõ).
  3. Ảnh nhóm: chọn "Mặt 2" chỉnh riêng → chỉ người đó đổi.
  4. Ảnh không có người / người quay lưng → báo "Không nhận ra khuôn mặt", không lỗi.
  5. "Sửa cảnh": Mịn da 40 cho cả cảnh → mọi ảnh trong cảnh mịn theo.
  6. Lưu → ảnh trong thư viện giống trên app (cả làm đẹp), đúng độ phân giải.
  7. Cài đặt → dòng "GPU tự kiểm" OK; chia sẻ log.

## Cập nhật sau soát cuối (2026-12-11) – code là nguồn sự thật cho các điểm này

Soát toàn nhánh tìm ra các lỗi "lộ chỉnh" khi làm đúng công thức ban đầu; đã sửa trong commit dd2e76a (CPU `BeautyMath` và shader thay đổi cùng nhau, GpuSelfCheck đã cập nhật):
- **Mặt nạ đọc ở vị trí nguồn:** `M`, `F` và trọng số mặt đọc tại `q = p + d(p)` (không phải tại `p`), để nền trượt vào chỗ hàm cũ không bị làm trắng/mịn và mi mắt không lọt vào mặt nạ da.
- **Giới hạn bóp:** các phép Move trong cùng nhóm (hàm phải, hàm trái, cằm) được chuẩn hóa theo tổng trọng số tại tâm, rồi giới hạn đỉnh dời của cả nhóm về đúng độ dài một phép (tính một lần trong `WarpPlanner`). Bán kính hàm `R = 0.22·Wf`. Mắt to `a = 0.18·s` (≈ 1.22× ở tâm mống mắt).
- **Chỉ bóp người:** thêm mặt nạ người (lớp ≠ 0, box r2) nhân vào trọng số mỗi phép bóp tại điểm ra `p` → cửa, cột sát mặt không cong.
- **Mặt nghiêng:** `yawRatio = min(d(4,234), d(4,454)) / max(...)`; dưới 0.4 thì không bóp mặt đó (vẫn mịn/trắng da), UI báo "Mặt nghiêng – không bóp mặt".
- **Chỉnh theo từng người mượt:** `F` thành cặp (mã mặt có trọng số lớn nhất, trọng số 0..1) từ viền mặt nới xuống cổ (0.6·|152−168|) làm mềm box r4×2; giá trị = `all + (face − all)·weight`.
- **Lề khối xuất:** lấy max trên mỗi phép của tổng biên các phép có đĩa giao nhau (thay vì tổng mọi phép).
- APK chỉ đóng gói thư viện arm64-v8a.
- Còn để thử trên máy: bật cùng lúc Thon mặt 100 và Cằm V 100 (hai nhóm chồng nhau có thể vượt trần một chút); ảnh hai người sát nhau với giá trị khác nhau (mã mặt ở biên).
