# Kế hoạch 4: Làm đẹp phần B – dáng người, kéo chân, là áo, xóa vật thể, cọ chỉnh tay

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Hoàn tất spec 5.6: Thon người, Thon eo, Thon tay (theo từng người), Kéo chân (có điểm bắt đầu kéo được), Là phẳng áo (mức nhẹ), Xóa vật thể nhỏ–vừa trên máy, Cọ đẩy và Cọ khôi phục — tự nhiên, chỉnh được, không phá ảnh gốc, xem trước = ảnh Lưu.

**Architecture:** Mở rộng đúng đường đã có ở kế hoạch 3: MediaPipe thêm **Pose Landmarker** (33 điểm/người) vào lượt phân tích một lần; `:edit` tính phép bóp thân/tay từ **dáng người + đường viền người** (quét mặt nạ người), thêm phép **kéo dọc** cho chân, **làm mịn quần áo**, **nét cọ đẩy / chấm khôi phục** của thợ vào cùng `BeautyPlan`; `BeautyMath` (CPU) vẫn là nguồn sự thật, shader GPU khớp nó. Danh sách phép bóp chuyển từ mảng uniform sang **texture số thực** để vượt giới hạn 64. **Xóa vật thể** dùng thuật toán PatchMatch nhiều tầng viết bằng Kotlin thuần (không cần mô hình, chạy nền), kết quả lưu thành **mảnh vá** (PNG + mặt nạ) gắn với ảnh, được dán lên ảnh nguồn trước mọi lượt dựng.

**Tech Stack:** Như kế hoạch 3. Thêm mô hình `pose_landmarker_full.task`.

**Spec:** `docs/superpowers/specs/2026-12-10-trinh-chinh-anh-ai-design.md` 5.2, 5.3, 5.6, 5.11. Kế hoạch trước: `docs/superpowers/plans/2026-12-10-ke-hoach-3-lam-dep-mat-da.md` (đọc cả mục "Cập nhật sau soát cuối").

## Global Constraints

- Như kế hoạch 3 (module, minSdk 28, tiếng Việt, không sửa ảnh gốc, ghi nguyên tử, lỗi nền không làm sập app, CPU/GPU khớp — GpuSelfCheck sai số ≤ 6).
- Lệnh build/test: `cd /home/user/tetherlut && ./gradlew :edit:test :ptp:test :app:testDebugUnitTest` và `./gradlew :app:assembleDebug`.
- Mô hình mới (Gradle tải, kiểm SHA-256, cùng cơ chế `fetchModels`): `https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task` — 9 398 198 byte — `5134a3aad27a58b93da0088d431f366da362b44e3ccfbe3462b3827a839011b1`.
- **Tự nhiên (spec 5.6):** thanh 0–100, mặc định 0; mức 100 vẫn trông thật; chỉ bóp lớp người (nhân hệ số mặt nạ người như kế hoạch 3); người nghiêng/khuất → bỏ qua phần không chắc chắn, không bóp sai chỗ.
- Thon người/eo/tay theo **từng người** trong ảnh (spec 5.2), người đánh số trái→phải; Kéo chân và Là phẳng áo áp cho cả ảnh.
- Cọ đẩy, cọ khôi phục, xóa vật thể chỉ ở bậc **Ảnh** (spec 5.3: lớp riêng, bật/tắt và hoàn tác được).

## Chỉ số điểm dáng MediaPipe Pose (33 điểm)

11 vai trái, 12 vai phải, 13/14 khuỷu trái/phải, 15/16 cổ tay trái/phải, 23/24 hông trái/phải, 25/26 gối trái/phải, 27/28 cổ chân trái/phải. Mỗi điểm có `visibility`; **thấy được** khi `visibility ≥ 0.5`.

## Công thức (nguồn sự thật – `:edit` và shader phải giống hệt)

Đơn vị như kế hoạch 3 (pixel của ảnh đang dựng, quy ước tâm điểm ảnh, `w(r,R) = (1−(r/R)²)²`, chuẩn hóa theo R1 của kế hoạch 3).

**1. Quét viền người.** Trên mặt nạ người (lớp ≠ 0) ở độ phân giải mặt nạ lớp: từ điểm `P` theo hướng đơn vị `n`, bước 1 ô, tối đa `maxDist`, dừng ở ô đầu tiên **không phải người** → điểm viền `E` (tâm ô cuối cùng còn là người). Không gặp viền trong `maxDist` → không có viền phía đó. `wLoc` = khoảng cách hai viền hai phía (chỉ khi có đủ hai phía).

**2. Thân (mỗi người).** `S` = trung điểm vai (11,12), `H` = trung điểm hông (23,24), cần cả 4 điểm thấy được; `T = |H − S|`; trục `a = (H−S)/T`, pháp tuyến `n ⟂ a`. **Nghiêng:** `|11−12| < 0.25·T` → bỏ thân/eo người đó. Điểm quét ở `S + t·(H−S)`, `maxDist = 0.8·T`.
- Thon người: `t ∈ {0.35, 0.62, 0.9}`, mỗi bên một phép MOVE tại điểm viền, `V` hướng vào trục, `|V| = 0.04·s·wLoc`, `R = 0.5·wLoc`.
- Thon eo: `t = 0.62`, `|V| = 0.05·s·wLoc`, `R = 0.35·wLoc`.
- Mỗi bên (trái/phải) của mỗi người là một **nhóm**, chuẩn hóa + giới hạn đỉnh như nhóm hàm ở kế hoạch 3 (dùng lại đúng hàm đó).

**3. Tay (mỗi tay).** Cần vai, khuỷu, cổ tay thấy được. Điểm quét: 0.3 và 0.6 dọc vai→khuỷu, 0.4 dọc khuỷu→cổ tay; `n` vuông góc đoạn đó; `maxDist = 0.6·|đoạn|`. Ở mỗi điểm, mỗi phía có viền → MOVE tại viền hướng về đường tay, `|V| = 0.06·s·wLoc`, `R = 0.6·wLoc` (một phía không có viền, ví dụ tay áp thân → bỏ phía đó). Mỗi tay là một nhóm (chuẩn hóa + giới hạn).

**4. Kéo chân** (cả ảnh; `s = LEG_LENGTHEN/100`). `y0` = `legStart` của thợ nếu có, ngược lại = **y hông thấp nhất** của mọi người (trung điểm 23/24), không có người → 0.55·H. `ya` = y cổ chân thấp nhất (27/28 thấy được), không có → 0.95·H. Nếu `ya ≤ y0 + 0.05·H` → không kéo. `f = min(1 + 0.10·s, 1 + 0.5·(H − ya)/(ya − y0))`; `f < 1.005` → không kéo và UI báo "Không đủ khoảng trống dưới chân để kéo". Ánh xạ ngược theo trục y (điểm ra → điểm giữa): `y < y0` giữ nguyên; `y0 ≤ y < y1 = y0 + (ya−y0)·f`: `y0 + (y − y0)/f`; `y ≥ y1`: `ya + (y − y1)·(H − ya)/(H − y1)`. x giữ nguyên.

**5. Thứ tự ánh xạ ngược đầy đủ:** điểm ra `p` → `p₁ = legInverse(p)` → `d = Σ dᵢ(p₁)` (phép tự động + nét cọ đẩy) `· person(p₁) · (1 − restore(p₁))` → nguồn `q = p₁ + d`. Mặt nạ da/mặt/quần áo đọc tại `q`. `restore(p) = min(1, Σⱼ w(|p − cⱼ|, rⱼ))` trên các chấm khôi phục.

**6. Cọ đẩy:** mỗi nét = MOVE `(c = điểm bắt đầu, R = bán kính cọ, V = điểm cuối − điểm bắt đầu, kẹp |V| ≤ 0.8·R)`; không chuẩn hóa. Tối đa 64 nét/ảnh. **Cọ khôi phục:** chấm `(c, r)` lấy dọc nét kéo mỗi `r/2`; tối đa 256 chấm/ảnh.

**7. Là phẳng áo** (cả ảnh; `s = CLOTHES_SMOOTH/100`): mặt nạ quần áo `Cm` = lớp 4, box r2 một lượt (lưới 512); làm mịn song phương như mục 3 kế hoạch 3 nhưng `ρc = 0.012·L`, `σ = 0.05`, `k = 0.7·s·Cm(q)`; chạy **sau** mịn/trắng da, đọc ảnh đã bóp.

**8. Xóa vật thể (PatchMatch).** Vùng làm việc = khung bao mặt nạ nới thêm `max(32 px, 0.5 × cạnh lớn khung)`, kẹp trong ảnh; nếu cạnh dài vùng > 2048 thì thu về 2048 để vá rồi phóng lại. Kim tự tháp đến khi cạnh ngắn ≤ 32; mảnh 7×7; mỗi tầng 5 vòng (lan truyền + tìm ngẫu nhiên, hạt giống cố định); khởi tạo tầng thô bằng ngẫu nhiên trong vùng không bị che; tầng sau nâng trường láng giềng lên; màu điểm che = trung bình có trọng số của các mảnh phủ nó (bỏ phiếu). Nguồn mảnh chỉ lấy từ điểm **không** bị che. Kết quả ghép vào ảnh bằng mặt nạ làm mềm 3 px.

## Review Focus

1. **Người nghiêng/quay lưng/tay khuất** — không bóp chỗ không chắc; không crash. → Task 3.
2. **Nhiều người, người chạm mép ảnh, tay áp sát thân** — viền quét không "lọt" sang người khác hay sang thân. → Task 3.
3. **Kéo chân khi chân chạm mép dưới** — không cắt mất chân, báo rõ. → Task 4.
4. **Xóa vật thể ở mép ảnh / vùng rất lớn / hủy giữa chừng** — không treo, không crash, có thể hủy. → Task 5, Task 7.
5. **Ảnh và phân tích của kế hoạch 3** (phân tích v1 chưa có dáng) — mở, Lưu như cũ; chỉ phân tích lại khi cần dáng. → Task 2.

---

### Task 1: Mô hình dữ liệu – thanh mới, theo từng người, nét cọ, mảnh vá

**Files:** Modify `edit/.../EditParams.kt`, `edit/.../render/RenderKey.kt`, `edit/.../session/SessionOps.kt`. Test: `EditParamsTest`, `RenderKeyTest`, `SessionOpsTest`.

**Interfaces – Produces:**
- `enum class BeautyScope { FACE, PERSON, GLOBAL }`; `Adjust` thêm `scope: BeautyScope?` (null cho nhóm COLOR). 6 mục cũ: SKIN_SMOOTH, SKIN_WHITEN, FACE_SLIM, CHIN_V, EYE_ENLARGE, NOSE_SLIM = FACE. Mục mới (BEAUTY, 0..100, mặc định 0): `BODY_SLIM("Thon người")`, `WAIST_SLIM("Thon eo")`, `ARM_SLIM("Thon tay")` = PERSON; `LEG_LENGTHEN("Kéo chân")`, `CLOTHES_SMOOTH("Là phẳng áo")` = GLOBAL. `withFace` chỉ nhận FACE.
- `EditLayer` thêm (mặc định rỗng/null): `people: Map<Int, Map<Adjust, Float>>` (chỉ PERSON) với `withPerson/withoutPerson`; `legStart: Float?` (y chuẩn hóa 0..1); `pushes: List<PushStroke>`; `restores: List<RestoreDot>`; `patches: List<PatchRef>`; `isEmpty` tính đủ.
- `@Serializable data class PushStroke(val cx: Float, val cy: Float, val r: Float, val vx: Float, val vy: Float)` (c theo (W,H), r và v theo cạnh dài — như R1); `RestoreDot(cx, cy, r)`; `PatchRef(val id: String, val x: Float, val y: Float, val w: Float, val h: Float)` (khung trong ảnh nguồn đã xoay, chuẩn hóa 0..1).
- `EditParams` thêm `people`, `legStart`, `pushes`, `restores`, `patches`, `forPerson(k, a)`. `resolve`: `people` gộp như `faces`; `legStart` bậc sau đè; `pushes/restores/patches` **chỉ lấy từ bậc ảnh** (bậc cảnh/công thức không có ý nghĩa).
- `RenderKey.of` bao gồm mọi trường mới (chuỗi ổn định); khóa của thông số kế hoạch 2/3 **không đổi**.
- `SessionOps`: `addPush(s, photoId, PushStroke)` (từ chối khi đã 64), `addRestores(s, photoId, List<RestoreDot>)` (cắt ở 256), `addPatch(s, photoId, PatchRef)`, `removePatch(s, photoId, id)` — mỗi lệnh một mục lịch sử. `applyPhotoToScene` giữ `faces`, `people`, `pushes`, `restores`, `patches` ở ảnh (như R8 kế hoạch 3).
- [ ] Test: số mục `Adjust` = 22, nhóm COLOR 11, BEAUTY 11; `withFace(BODY_SLIM)` bị bỏ qua; `withPerson(1, BODY_SLIM, 60)` → `forPerson(1, BODY_SLIM)=60`, `forPerson(0, …)` = giá trị chung; `pushes` ở bậc cảnh bị bỏ qua khi resolve; JSON kế hoạch 3 đọc được; khóa màu-only và khóa làm-đẹp-mặt của kế hoạch 3 không đổi (chuỗi chụp trước khi sửa); `addPush` lần 65 trả về phiên không đổi; hoàn tác một nét đẩy.
- [ ] RED → cài đặt → GREEN → commit `feat(edit): thanh dáng người, theo từng người, nét cọ, mảnh vá`.

### Task 2: Phân tích dáng người (MediaPipe Pose)

**Files:** Create `edit/.../beauty/PoseMesh.kt`. Modify `edit/.../beauty/PhotoAnalysis.kt`, `AnalysisStore` (nếu cần), `app/build.gradle.kts` (`fetchModels` thêm mô hình), `app/.../beauty/FaceAnalyzer.kt`, `AnalysisRepository.kt`. Test: `edit/.../beauty/PoseMeshTest.kt`, `AnalysisStoreTest`, `app/.../AnalysisRepositoryTest`.

**Interfaces – Produces:**
- `@Serializable class BodyData(val landmarks: FloatArray /* 33×3: x, y chuẩn hóa, visibility */)` với `point(i, w, h)`, `visible(i)`, `centerX` (trung điểm hông, không thấy thì vai); `fun List<BodyData>.sortedLeftToRight()`; `object PoseMesh` hằng chỉ số.
- `PhotoAnalysis` thêm `bodies: List<BodyData> = emptyList()`; `CURRENT_VERSION = 2`. Phân tích v1 đọc được (bodies rỗng).
- `FaceAnalyzer` thêm `PoseLandmarker` (IMAGE, `numPoses = 4`, `minPoseDetectionConfidence = 0.5`), cùng luồng, cùng ảnh 1280; đóng tài nguyên.
- `AnalysisRepository.get(sessionId, photoId, original, needBodies: Boolean = false)`: phân tích trên đĩa có `version < 2` **và** `needBodies` → phân tích lại; không cần dáng → dùng v1 như cũ (Review Focus 5).
- [ ] Test: khứ hồi JSON có `bodies`; JSON v1 → `bodies` rỗng, `version = 1`; `sortedLeftToRight`; repository: v1 + `needBodies=false` không gọi analyzer, v1 + `needBodies=true` gọi lại và lưu v2.
- [ ] RED → cài đặt (chạy `assembleDebug`, `unzip -l` thấy `pose_landmarker_full.task`) → GREEN → commit `feat: phân tích dáng người bằng MediaPipe Pose`.

### Task 3: Kế hoạch bóp thân và tay

**Files:** Create `edit/.../beauty/BodyWarp.kt`, `edit/.../beauty/Silhouette.kt`. Test: `BodyWarpTest.kt` (+ helper mặt nạ người tổng hợp).

**Interfaces – Produces:** `object Silhouette { fun edge(mask: CategoryMask, from: Vec2 /* px của mặt nạ */, dir: Vec2, maxDist: Float): Vec2? }`; `object BodyWarpPlanner { fun plan(bodies: List<BodyData>, cat: CategoryMask, p: EditParams, w: Int, h: Int, log: (String) -> Unit = {}): List<WarpOp> }` — đúng mục 1–3 "Công thức"; người thứ `k` dùng `p.forPerson(k, …)`; tọa độ trả về theo pixel ảnh `w×h` như `WarpPlanner`.
- [ ] Test (mặt nạ tổng hợp: thân chữ nhật bo, hai tay): Thon người 100 → 6 phép, hướng vào trục, đỉnh dời mỗi bên ≤ `0.04·wLoc·1.05`; Thon eo chỉ ở `t = 0.62`; tay áp thân (mặt nạ liền) → không có phép phía trong; người nghiêng (vai hẹp) → không có phép thân; điểm khuất (`visibility < 0.5`) → không phép tay đó; hai người đứng sát: viền quét của người 1 không vượt qua người 2 (Review Focus 2) — `maxDist` giới hạn; mọi giá trị 0 → rỗng.
- [ ] RED → cài đặt → GREEN → commit `feat(edit): bóp thân và tay theo dáng người`.

### Task 4: Kéo chân, là áo, cọ đẩy/khôi phục trong BeautyPlan và BeautyMath

**Files:** Modify `edit/.../beauty/BeautyPlan.kt`, `BeautyMath.kt`, `Warp.kt` (nếu cần), `SkinMask.kt` (thêm mặt nạ quần áo). Test: `BeautyMathTest`, `SkinMaskTest`.

**Interfaces – Produces:** `BeautyPlan` thêm `legs: LegRemap?` (`y0`, `ya`, `f` chuẩn hóa theo H), `restores: List<RestoreDot>`, `clothes: Float` (s), `clothesRadiusNorm`; `SkinMasks` thêm `clothes: ByteArray`; ops gồm phép mặt + thân/tay (Task 3) + nét đẩy (đổi sang pixel như R1). `BeautyPlanner.plan/planWithMasks` nhận thêm `cat` khi cần quét viền. `fun legHint(plan): String?` trả "Không đủ khoảng trống dưới chân để kéo" khi bị chặn. `marginPx` cộng thêm độ dời dọc lớn nhất của kéo chân. `BeautyMath` theo mục 4–7.
- [ ] Test: kéo chân `s=1` với `y0=0.5H, ya=0.8H` → `f = 1.10`, điểm ra ở `y0 + 0.2H·1.1` lấy từ `ya`, phần trên `y0` không đổi, chiều cao ảnh không đổi; chân chạm đáy (`ya = 0.99H`) → không kéo + gợi ý (Review Focus 3); chấm khôi phục phủ kín → không còn dời dù có phép; nét đẩy dời đúng hướng và kẹp `0.8R`; là áo giảm nhiễu trong vùng quần áo, ngoài vùng không đổi; mặt nạ quần áo lớp 4; xem trước/xuất hai độ phân giải sai khác trung bình ≤ 3/255 (như kế hoạch 3).
- [ ] RED → cài đặt → GREEN → commit `feat(edit): kéo chân, là áo, cọ đẩy và khôi phục`.

### Task 5: Xóa vật thể bằng PatchMatch và mảnh vá

**Files:** Create `edit/.../inpaint/PatchMatch.kt`, `edit/.../inpaint/PatchStore.kt`, `edit/.../inpaint/PatchComposite.kt`. Test: `PatchMatchTest`, `PatchStoreTest`, `PatchCompositeTest`.

**Interfaces – Produces:**
- `object PatchMatch { fun inpaint(src: IntArray, w: Int, h: Int, mask: ByteArray /* 255 = xóa */, seed: Long = 1, isCancelled: () -> Boolean = { false }, progress: (Float) -> Unit = {}): IntArray }` — mục 8; ném `CancellationException` khi `isCancelled()`; vùng che chạm mép xử lý đúng.
- `object InpaintRegion { fun workRect(maskBounds: IntRect, w: Int, h: Int): IntRect }` (nới + kẹp theo mục 8) và `IntRect`.
- `class PatchStore(sessionDir: File, log)`: `save(photoId, patchId, argb: IntArray, w, h)` (PNG không cần Android: định dạng riêng `.tlp` = "TLPT" + w,h LE u32 + ARGB byte, ghi nguyên tử), `load(...)`, `deleteUnreferenced(photoId, keep: Set<String>)`.
- `object PatchComposite { fun apply(dst: IntArray, w: Int, h: Int, patch: IntArray, pw: Int, ph: Int, rect: PatchRef) }` — co giãn song tuyến mảnh vào khung (theo kích thước `dst`), trộn theo alpha của mảnh.
- [ ] Test: ảnh sọc dọc tổng hợp có lỗ vuông → màu trung bình vùng vá lệch ≤ 5% so với xung quanh, tương quan theo cột với cột bên cạnh lỗ ≥ 0.8; nền phẳng → vá phẳng (lệch ≤ 2); lỗ chạm mép → không lỗi; cùng hạt giống → cùng kết quả; hủy giữa chừng → ném CancellationException; `workRect` kẹp đúng; `PatchStore` khứ hồi + tệp hỏng → null; `PatchComposite` ở hai độ phân giải nhất quán.
- [ ] RED → cài đặt → GREEN → commit `feat(edit): xóa vật thể bằng PatchMatch và mảnh vá`.

### Task 6: GPU – danh sách phép trong texture, kéo chân, khôi phục, là áo

**Files:** Modify `app/.../render/BeautyShader.kt`, `OffscreenRenderer.kt`, `PreviewRenderer.kt`, `GpuSelfCheck.kt`. Test: `BeautyShaderSourceTest`.

**Interfaces – Produces:** Phép bóp lưu trong texture `RGBA32F` (2 texel/phép, đọc `texelFetch`), tối đa **256** phép; chấm khôi phục trong texture thứ hai (tối đa 256); uniform cho kéo chân (`y0, ya, f, H` theo pixel ảnh đang dựng), mặt nạ quần áo (R8 linear), `uClothes`, `uClothesRadius`. Thứ tự ánh xạ đúng mục 5; là áo sau mịn/trắng da. Đường đi khi kế hoạch rỗng giữ nguyên như kế hoạch 3/2. GpuSelfCheck thêm một kế hoạch có thân + kéo chân + khôi phục + là áo (toàn ảnh và khối 24 px), sai số ≤ 6.
- [ ] Test nguồn shader: uniform/texture mới được dùng trong `main` (hoặc hàm `main` gọi); không còn `uOps[128]`; hằng `0.05`, `0.012` (hoặc bán kính truyền vào), `0.7`.
- [ ] Biên dịch glslangValidator; nếu có llvmpipe, so với BeautyMath (báo sai số).
- [ ] Commit `feat(app): GPU dáng người, kéo chân, khôi phục, là áo`.

### Task 7: Nối mảnh vá và dáng vào app (xem trước, ảnh thu nhỏ, Lưu)

**Files:** Modify `app/.../media/PhotoExporter.kt`, `ui/common/Thumbnails.kt`, `ui/editor/EditorViewModel.kt`, `render/RenderKeys.kt`, `data/SessionRepository.kt`, `TetherApp.kt`; Create `app/.../beauty/InpaintRunner.kt`. Test: `app/.../beauty/InpaintRunnerTest.kt`.

**Interfaces – Produces:** `PatchComposite` được áp lên bitmap nguồn (đã xoay) **trước** mọi lượt dựng ở xem trước, ảnh thu nhỏ, xuất (ở mọi độ phân giải). `InpaintRunner(store: PatchStore, …)`: `suspend fun run(sessionId, photoId, original: File, existing: List<PatchRef>, maskNorm: mask ở lưới xem trước): PatchRef?` — đọc ảnh đủ phân giải (đã dán các mảnh trước), cắt `workRect`, `PatchMatch.inpaint` trên `Dispatchers.Default`, lưu mảnh, trả `PatchRef`; hủy được; lỗi → null + log. Cần dáng (`PERSON` hoặc `LEG_LENGTHEN` > 0 với `legStart` null) → `AnalysisRepository.get(..., needBodies = true)`. Dọn ảnh/Buổi xóa cả mảnh vá; `deleteUnreferenced` sau hoàn tác khi đóng màn sửa.
- [ ] Test `InpaintRunnerTest` (JUnit 4, decode/encode giả qua giao diện): trả `PatchRef` đúng khung; hủy → null và không để lại tệp; lỗi → null + log.
- [ ] Commit `feat(app): mảnh vá và dáng người trong xem trước, ảnh thu nhỏ, lưu`.

### Task 8: Giao diện – Dáng, Da & áo, Công cụ cọ, Xóa vật thể; APK thử

**Files:** Modify `ui/editor/BeautyPanel.kt`, `EditorScreen.kt`, `EditorViewModel.kt`, `FaceMarkers.kt`, `PreviewRenderer.kt` (phóng/dời khung nhìn), `strings.xml`; Create `ui/editor/BrushOverlay.kt`, `ui/editor/LegStartHandle.kt`. Test: `app/.../ui/editor/BrushLogicTest.kt`.

Hành vi:
- Tab Làm đẹp có 4 mục con: **Mặt** (Thon mặt, Cằm V, Mắt to, Mũi nhỏ; chọn mặt), **Dáng** (Thon người, Thon eo, Thon tay với chọn "Tất cả · Người 1 · Người 2…"; Kéo chân + nút "Chỉnh điểm bắt đầu" hiện vạch ngang kéo được trên ảnh, lưu `legStart`), **Da & áo** (Mịn da, Trắng da theo mặt; Là phẳng áo), **Công cụ** (chỉ ở bậc Ảnh): "Cọ đẩy", "Cọ khôi phục", "Xóa vật thể", thanh **Cỡ cọ**.
- Ở chế độ công cụ: một ngón = dùng công cụ (tắt vuốt chuyển ảnh và giữ-xem-gốc); **hai ngón = phóng to/dời** ảnh xem trước (để tô chính xác); nút "Xong" thoát công cụ. Cọ đẩy: mỗi lần nhấc tay = một `PushStroke` (một mục lịch sử). Cọ khôi phục: chấm theo nét, nhấc tay = một mục. Xóa vật thể: tô vùng đỏ (nhiều nét), nút **"Xóa"** chạy `InpaintRunner` (hiện "Đang xóa… n%", nút "Hủy"), xong thêm `PatchRef`; "Bỏ vùng tô" xóa vùng đỏ.
- Không có người → mục Dáng hiện "Không nhận ra dáng người"; người nghiêng → "Người nghiêng – không bóp thân"; gợi ý kéo chân từ `legHint`.
- [ ] Test `BrushLogicTest` (thuần): một nét kéo → `PushStroke` đúng chuẩn hóa và kẹp; nét khôi phục dài → chấm cách nhau `r/2`, cắt ở 256; đổi tọa độ màn hình ↔ ảnh khi đang phóng/dời đúng; mặt nạ tô → khung bao đúng.
- [ ] Lệnh test đầy đủ + `assembleDebug` → PASS; commit `feat(app): giao diện dáng người, công cụ cọ, xóa vật thể`.
- [ ] Chép APK ra `/home/user/tetherlut/TetherLUT-ban-thu-4.apk` (không commit). Danh sách thử: thon người/eo/tay 100 vẫn tự nhiên, nền (cửa, cột) không cong; ảnh hai người chỉnh riêng "Người 2"; kéo chân 100 và dời điểm bắt đầu; chân chạm mép dưới → có gợi ý; là phẳng áo trên áo nhăn; cọ đẩy chỉnh một chỗ rồi cọ khôi phục trả lại; xóa một vật nhỏ trên nền cỏ/tường, thử hủy giữa chừng; Lưu → giống trên app; GPU tự kiểm OK; gửi log.

## Cập nhật sau soát cuối (2026-12-11)

Các quy định dưới đây thay thế công thức/ghi chú cũ ở trên khi mâu thuẫn.

- **R6 – kéo chân (công thức 4):** `ya` = điểm thấp nhất (y lớn nhất) trong các điểm THẤY ĐƯỢC của 27–32 (cổ chân, gót, mũi bàn chân); không có thì 0.95 H. `f = min(1 + 0.10·s, 1 + 0.13·(H − ya)/(ya − y0))` (hệ số 0.13 thay 0.5: bàn chân bị nén tối đa ≈ 1.15). Quy tắc chặn giữ nguyên (f < 1.005 hoặc ya ≤ y0 + 0.05 H → không kéo + gợi ý). Chỉ đổi ở planner, GPU không đổi.
- **R7 – bảo vệ người bên cạnh:** sau khi tìm viền E của một phép (thân hoặc tay) bán kính R, quét tiếp từ E ra ngoài qua nền tới khoảng R (đổi px mặt nạ ↔ px ảnh); gặp ô người ở khoảng g < R thì R' = g và V nhân g/R (giữ hướng). Ô thuộc chi của chính người đó (cách các đoạn xương tay, chân và các cạnh thân 11-12, 23-24, 11-23, 12-24 của người đó không quá 0.15·T) không tính là người khác. Áp dụng trước khi chuẩn hóa nhóm.
- **I1 – rìa ảnh không phải viền người:** `Silhouette.edge` ra khỏi mặt nạ khi còn là người → null (không có viền phía đó). Thân bị cắt bởi khung thì bỏ qua tại mức t đó (cần cả hai bên); tay vẫn theo quy tắc một viền.
- **I2 – toạ độ cọ:** chế độ Xóa vật thể xem trước KHÔNG kèm làm đẹp (nét đỏ nằm trên toạ độ gốc mà `InpaintRunner` dùng), thoát chế độ thì khôi phục. Cọ đẩy/khôi phục đổi điểm màn hình về không gian p1 bằng `BeautyMath.legInverse` của kế hoạch hiện tại: tâm y → `legInverse(y)`; nét đẩy đổi riêng điểm đầu và điểm cuối (V = cuối' − đầu'); chấm khôi phục đổi từng chấm.
- **I3 – mảnh vá:** `InpaintRunner` lưu mảnh ở độ phân giải PatchMatch (sw×sh ≤ 2048², `toPatch` trên mặt nạ làm việc), không phóng lại về cỡ khung; `PatchComposite` co giãn khi dán. `PatchStore.save` kiểm MAX_PIXELS và kích thước dương như `load`.
- **I4 – lỗi pose:** pose ném lỗi (khác "tìm thấy 0 người") thì lưu phân tích `version = 1` (bodies rỗng) để lần cần dáng sau thử lại; mỗi ảnh chỉ thử lại tối đa một lần mỗi tiến trình (`AnalysisRepository`). "0 người" vẫn là v2.
- **R8 – `legStart`:** `applyPhotoToScene` giữ `legStart` ở ảnh (hình học của ảnh như khuôn mặt); giá trị LEG_LENGTHEN vẫn đi lên cảnh theo các giá trị.
- **m1:** khóa render: có nét đẩy hoặc chấm khôi phục thì tính là làm đẹp (thêm `analysisKey`); khóa cũ không đổi. **MAX_POSES = 6** (trần thân 128 phép vẫn đúng: ≤ 20 phép/người). Gợi ý cọ đẩy nói rõ chỉ dời phần người; gợi ý khôi phục: "trả lại hình dáng gốc".
