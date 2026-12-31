# Kế hoạch 5: Hiệu ứng, mẫu ghép trend, photobooth, logo

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Hoàn tất spec 5.7: tab **Hiệu ứng** (8 hiệu ứng có thanh kéo, nhóm sẵn), **mẫu ghép** (10 mẫu dựng sẵn + nhập gói `.zip` của thợ, ghép, kéo/phóng ảnh trong ô, sửa chữ, xuất), **photobooth** (là một loại mẫu), **logo/chữ ký** bật/tắt khi xuất.

**Architecture:** Hiệu ứng là **giai đoạn sau màu**: ảnh đã chỉnh (vá → làm đẹp → màu) đi qua một lượt GPU từng điểm ảnh. Các hiệu ứng cần làm mờ diện rộng (xóa phông, phát sáng, viền sáng) đọc **bản nhỏ** (cạnh dài 512) của chính ảnh đã chỉnh, làm mờ trên CPU một lần rồi lấy mẫu song tuyến. `EffectMath` (`:edit`, CPU) là nguồn sự thật, shader khớp nó như `ColorMath`/`BeautyMath`. Mẫu ghép là JSON thuần (`:edit`) + bộ dựng bằng `android.graphics.Canvas` (`:app`); ảnh trong ô là ảnh đã chỉnh dựng qua cùng đường xuất. Logo vẽ lên ảnh xuất cuối cùng, không bao giờ lên ảnh gốc.

**Tech Stack:** Như kế hoạch 4 (Kotlin 2.0.21, Compose, OpenGL ES 3.0, kotlinx.serialization, JUnit 5 ở `:edit`, JUnit 4 ở `:app`). Không thêm thư viện.

**Spec:** `docs/superpowers/specs/2026-12-10-trinh-chinh-anh-ai-design.md` 5.2, 5.3, 5.7, 5.10, 5.11. Kế hoạch trước: `docs/superpowers/plans/2026-12-11-ke-hoach-4-lam-dep-dang-nguoi.md` (đọc cả mục "Cập nhật sau soát cuối").

## Global Constraints

- Như kế hoạch 4: `:edit` thuần JVM (không Android), `:app` Android minSdk 28; giao diện tiếng Việt; không sửa ảnh gốc; ghi nguyên tử (`AtomicFiles`); lỗi nền không làm sập app; CPU/GPU khớp (GpuSelfCheck sai số ≤ 6).
- Lệnh: `cd /home/user/tetherlut && ./gradlew :edit:test :ptp:test :app:testDebugUnitTest` và `./gradlew :app:assembleDebug`.
- Xem trước = ảnh Lưu: hiệu ứng tính theo tọa độ chuẩn hóa của cả ảnh và cạnh dài, nên bản xem trước (~2400 px) và ảnh xuất đầy đủ trông như nhau; mọi hiệu ứng không phụ thuộc cách chia khối.
- Ảnh xuất giữ nguyên độ phân giải (spec 5.10). Giai đoạn hiệu ứng **không cấp thêm một ảnh đầy đủ**: chạy tại chỗ trên ảnh kết quả, bản nhỏ dựng theo từng hàng.
- Khóa render của ảnh chỉ chỉnh màu / làm đẹp của kế hoạch 2–4 **không đổi** (mục mới đều mặc định = không hiệu ứng).
- Không sao chép mẫu của app khác (spec 2): 10 mẫu dựng sẵn chỉ dùng hình khối + chữ, do kế hoạch này định nghĩa.

## Công thức hiệu ứng (nguồn sự thật – `EffectMath` và shader giống hệt)

Đầu vào mỗi điểm: màu `c` (sRGB 0..1, = byte/255 của ảnh đã chỉnh), điểm ảnh `(x, y)` của ảnh đầy đủ `W×H`, `u = (x+0.5)/W`, `v = (y+0.5)/H`. `luma(c) = 0.2126r + 0.7152g + 0.0722b`, `smoothstep` như `ColorMath`. Bản nhỏ lấy mẫu song tuyến tại `(u, v)` theo đúng quy ước `samplePlane` của `BeautyMath` (lưới `gx = u·lw − 0.5`, kẹp mép). Thanh `s` = giá trị/100.

0. **Bản nhỏ** `L` = trung bình vùng của ảnh đã chỉnh về cạnh dài `min(512, max(W,H))`, `lw = round(W·k)`, `lh = round(H·k)`, `k = cạnh dài nhỏ / max(W,H)`; mỗi ô lấy trung bình các điểm có tâm nằm trong ô. `blur(p, r)` = box bán kính `r` (ô lưới nhỏ) 3 lượt, tách ngang/dọc, kẹp mép.
1. **Xóa phông** `BG_BLUR` (chỉ khi có mặt nạ người): `b = 1 − person` (mặt nạ người ở lưới nhỏ, đã bóp theo kế hoạch làm đẹp nếu có). Hai mức `Bᵢ = blur(L·b, rᵢ) / max(blur(b, rᵢ), 1e-4)`, `r₁ = 4`, `r₂ = 12`; ô có `blur(b) < 1e-3` lấy `L`. `B = s ≤ 0.5 ? B₁ : mix(B₁, B₂, 2s − 1)`; `c = mix(c, B, b·min(1, 2s))`.
2. **Phát sáng** `BLOOM`: `G = blur(L·smoothstep(0.65, 1, luma(L)), 10)`; `c = 1 − (1−c)(1 − 0.9·s·G)`.
3. **Viền sáng** `HALATION`: `h = blur(smoothstep(0.75, 1, luma(L)), 3)` (một kênh); `c = 1 − (1−c)(1 − 0.7·s·h·(1, 0.32, 0.12)·(1 − smoothstep(0.75, 1, luma(c))))`.
4. **Đen trắng** `BW`, tông `t = BW_TONE/100`: `g = luma(c)`; `m = g + t·0.06·(1 − |2g−1|)·(1, 0, −1)`; `c = mix(c, m, s)`.
5. **Tách tông** `a = SPLIT_AMOUNT/100`: `L = luma(c)`, `wS = 1 − smoothstep(0, 0.55, L)`, `wH = smoothstep(0.45, 1, L)`; `hue(h) = clamp(|mod(h/60 + (0,4,2), 6) − 3| − 1, 0, 1)`; `tS = hue(SPLIT_SHADOW_HUE) − luma(·)`, `tH = hue(SPLIT_HIGHLIGHT_HUE) − luma(·)`; `c += 0.12·a·(wS·tS + wH·tH)`.
6. **Lóa sáng** `LIGHT_LEAK`: `w = exp(−((u/0.35)² + ((v − 0.25)/0.6)²))`; `c = 1 − (1−c)(1 − 0.85·s·w·(1, 0.5, 0.18))`.
7. **Tối góc** `s = VIGNETTE/100` (−1..1): `r = sqrt(((2u−1)² + (2v−1)²)/2)`, `f = smoothstep(0.4, 1, r)`; `s > 0`: `c *= 1 − 0.65·s·f`; `s < 0`: `c += (1−c)·(−s)·0.5·f`.
8. **Hạt film** `GRAIN`: ô `cs = max(1, max(W,H)/1600)`; `gx = (x+0.5)/cs`, `gy = (y+0.5)/cs`; nhiễu giá trị song tuyến (nội suy `f·f·(3−2f)`) giữa 4 góc nguyên của `hash`; `n = (hash and 0xFFFF)/65535 − 0.5`; `amp = 0.12·s·(0.35 + 0.65·(1 − (2·luma(c) − 1)²))`; `c += n·amp` (cả 3 kênh).
   `hash(ix, iy)`: `h = ix·0x8da6b343 xor iy·0xd8163841` (số học 32 bit tràn vòng); `h ^= h ushr 13`; `h *= 0x5bd1e995`; `h ^= h ushr 15` (GLSL dùng `uint`).
9. Kẹp 0..1, đóng gói `(c·255 + 0.5)` như `ColorMath` bước 9.

## Review Focus

1. **Ảnh rất lớn (50–200 MP) có hiệu ứng** — không tràn bộ nhớ: bản nhỏ dựng theo hàng, lượt hiệu ứng tại chỗ theo khối. → Task 1 (downscale theo hàng), Task 2.
2. **Xóa phông khi ảnh không có người / phân tích lỗi / không có quyền phân tích** — bỏ qua xóa phông và hiện gợi ý, không crash, các hiệu ứng khác vẫn chạy. → Task 1, Task 3.
3. **Gói mẫu `.zip` hỏng hoặc độc** (zip bomb, tên tệp `../`, thiếu `template.json`, JSON sai, ảnh thiếu) — báo lỗi tiếng Việt, không ghi gì ra đĩa. → Task 5, Task 6.
4. **Ảnh bị xóa khỏi buổi nhưng đang nằm trong ảnh ghép** — ô đó trống lại; Lưu ảnh ghép còn ô trống bị từ chối kèm lý do. → Task 5, Task 7.
5. **Logo rất cao hoặc rất rộng, ảnh dọc/ngang/nhỏ** — logo luôn nằm trong ảnh, cao không quá 50% cạnh ngắn. → Task 4.

---

### Task 1: Hiệu ứng – mô hình dữ liệu và `EffectMath` (CPU)

**Files:** Modify `edit/.../EditParams.kt`, `edit/.../render/RenderKey.kt`, `edit/.../beauty/BeautyMath.kt` (tách hàm ánh xạ ngược dùng chung), `edit/.../beauty/SkinMask.kt` (tách hàm mặt nạ người dùng chung). Create `edit/.../effects/EffectMath.kt`, `EffectPresets.kt`, `PersonMask.kt`. Test: `EditParamsTest`, `RenderKeyTest`, `edit/.../effects/EffectMathTest.kt`, `EffectPresetsTest.kt`, `BeautyMathTest` (không đổi kết quả).

**Interfaces – Produces:**
- `AdjustGroup.EFFECT`; 11 mục mới (`group = EFFECT`, `scope = null`), theo thứ tự: `GRAIN(0,100,0,"Hạt film")`, `VIGNETTE(−100,100,0,"Tối góc")`, `LIGHT_LEAK(0,100,0,"Lóa sáng")`, `BG_BLUR(0,100,0,"Xóa phông")`, `BLOOM(0,100,0,"Phát sáng")`, `HALATION(0,100,0,"Viền sáng")`, `BW(0,100,0,"Đen trắng")`, `BW_TONE(−100,100,0,"Tông đen trắng")`, `SPLIT_AMOUNT(0,100,0,"Tách tông")`, `SPLIT_SHADOW_HUE(0,360,210,"Màu vùng tối")`, `SPLIT_HIGHLIGHT_HUE(0,360,40,"Màu vùng sáng")`. `Adjust.effects` = danh sách nhóm EFFECT. `Adjust.color`/`beauty` không đổi.
- `class PersonMask(val w: Int, val h: Int, val values: ByteArray)` (0..255, lưới cạnh dài 512); `PersonMask.from(cat: CategoryMask, imageW: Int, imageH: Int): PersonMask` – **cùng một hàm** mà `SkinMask.build` dùng cho `SkinMasks.person` (tách ra, kết quả `person` không đổi); `PersonMask.of(m: SkinMasks)`.
- `data class EffectSettings(...)` một trường Float cho mỗi mục; `EffectSettings.from(p: EditParams)`; `isIdentity` (mọi thanh cường độ = 0; hai màu tách tông không tính); `needsLow` (BG_BLUR, BLOOM hoặc HALATION > 0).
- `class LowImage(val w: Int, val h: Int, val rgb: FloatArray)`; `EffectMath.downscale(w: Int, h: Int, maxEdge: Int = 512, row: (y: Int, out: IntArray) -> Unit): LowImage` – đọc từng hàng ARGB, không giữ cả ảnh.
- `class EffectLow(val w: Int, val h: Int, val bg1: FloatArray?, val bg2: FloatArray?, val bgWeight: FloatArray?, val bloom: FloatArray?, val halo: FloatArray?)` (rgb xen kẽ; `bgWeight`, `halo` một kênh); `EffectMath.buildLow(img: LowImage, s: EffectSettings, person: FloatArray?): EffectLow` – chỉ dựng mặt phẳng cần; `person == null` → không có `bg*` (xóa phông bị bỏ qua).
- `EffectMath.personLow(mask: PersonMask, lw: Int, lh: Int, plan: BeautyPlan?): FloatArray` – giá trị người tại điểm nguồn `q` của mỗi ô (ánh xạ ngược công thức 5 kế hoạch 4, ở điểm ảnh của lưới `lw×lh`); kế hoạch null/identity → lấy mẫu thẳng. Ánh xạ ngược lấy từ **một hàm chung** tách từ `BeautyMath.render` (`BeautyMath.sourcePoint(...)`), không chép lại.
- `EffectMath.apply(px: IntArray, w: Int, h: Int, originX: Int, originY: Int, fullW: Int, fullH: Int, s: EffectSettings, low: EffectLow?): IntArray` – các bước 1–9 trên một khối có gốc `(originX, originY)` trong ảnh đầy đủ; `low == null` bỏ bước 1–3.
- `EffectPresets.all: List<EffectPreset>`, `data class EffectPreset(val nameVi: String, val values: Map<Adjust, Float>)` – đúng 5 mục: "Không" (rỗng), "Film" {GRAIN 35, VIGNETTE 20, HALATION 25, SPLIT_AMOUNT 25}, "Mơ màng" {BLOOM 45, LIGHT_LEAK 30, VIGNETTE −15, GRAIN 10}, "Điện ảnh" {SPLIT_AMOUNT 45, SPLIT_SHADOW_HUE 190, SPLIT_HIGHLIGHT_HUE 35, VIGNETTE 35, GRAIN 15}, "Đen trắng cổ điển" {BW 100, BW_TONE 30, GRAIN 30, VIGNETTE 25}. `EffectPresets.apply(layer: EditLayer, preset): EditLayer` – bỏ mọi mục EFFECT trừ `BG_BLUR`, rồi đặt giá trị của nhóm.
- `RenderKey.of`: thêm khóa phân tích khi `BG_BLUR ≠ 0` (như khi có làm đẹp).

- [ ] **Test (RED):** số mục `Adjust` = 33, `effects` = 11, `color` = 11, `beauty` = 11; JSON kế hoạch 4 đọc được; khóa màu-only và khóa làm đẹp của kế hoạch 4 không đổi (chuỗi chụp trước khi sửa); khóa có `BG_BLUR=30` có `;analysis=`; `isIdentity` với mặc định; `apply` với mặc định trả lại đúng ảnh; ảnh xám 0.5 với `VIGNETTE=100`: điểm giữa giữ nguyên, góc ≈ `0.5·(1−0.65)` (±1/255); `GRAIN` trên ảnh xám đều có trung bình ≈ 0.5 (±2/255) và độ lệch > 0; `apply` trên hai nửa ảnh (gốc khác nhau) ghép lại = `apply` cả ảnh (đúng từng byte); `GRAIN`: cùng ảnh ở cạnh dài 1600 và 3200 có độ lệch chuẩn gần nhau (±25%); `downscale` ảnh 1000×500 → 512×256, ô trung bình đúng; `buildLow` không có `person` → `bg1 == null`; xóa phông: điểm người (person=1) giữ nguyên; `personLow` với kế hoạch có phép MOVE dịch mặt nạ theo hướng phép bóp; `BW=100` cho r=g=b khi `BW_TONE=0`; `EffectPresets.apply("Film")` giữ `BG_BLUR` đã đặt và xóa `BLOOM` cũ; `BeautyMathTest` hiện có vẫn qua (tách hàm không đổi kết quả).
- [ ] RED → cài đặt → GREEN → commit `feat(edit): hiệu ứng ảnh – mô hình, EffectMath, nhóm sẵn`.

### Task 2: Hiệu ứng trên GPU – shader, lượt xuất tại chỗ, tự kiểm

**Files:** Create `app/.../render/EffectShader.kt` (nguồn GLSL trong `object EffectShaderSource`, chuỗi thuần như `ShaderSource`; lớp `EffectShader` biên dịch/vẽ; `GlEffectLow` tải bản nhỏ). Modify `RenderInput.kt` (thêm `person: PersonMask? = null`), `OffscreenRenderer.kt`, `GpuSelfCheck.kt`. Test: `app/.../render/EffectShaderSourceTest.kt`, `GpuSelfCheckTest` (nếu có ca dựng sẵn).

**Interfaces:**
- Consumes: Task 1 (`EffectSettings`, `EffectMath.downscale/buildLow/personLow/apply`, `PersonMask`).
- Produces: `RenderInput(params, lut, beauty, person = null)`; `OffscreenRenderer.render(src, input)` trả ảnh **đã có hiệu ứng** khi `EffectSettings.from(input.params)` không identity (mọi nơi gọi – Lưu, ảnh thu nhỏ – tự có hiệu ứng). `EffectShader.draw(srcTexture: Int, low: GlEffectLow?, s: EffectSettings, originX: Int, originY: Int, fullW: Int, fullH: Int, posRect: FloatArray, texRect: FloatArray)` (dùng chung với Task 3).

- [ ] **Test (RED):** `EffectShaderSourceTest`: nguồn có `#version 300 es`, khai báo uniform cho mọi trường của `EffectSettings`, có `uOrigin`, `uFull`, hàm hash dùng `uint` với đúng 3 hằng số; mỗi bước 1–9 có chú thích số bước (giữ thứ tự như `ColorShader`).
- [ ] **Cài đặt:** shader đọc `texelFetch(uSrc, floor(vTex))`, vị trí ảnh đầy đủ = `uOrigin + floor(vTex) − texRect gốc`; bản nhỏ tải thành `RGBA32F` `NEAREST`, lấy mẫu song tuyến **tự tính bằng `texelFetch` + `mix`** để khớp CPU. `OffscreenRenderer`: sau các khối màu, nếu có hiệu ứng: (a) nếu `needsLow`: `downscale` đọc từng hàng của ảnh kết quả, `personLow` (từ `input.person`, bóp theo `input.activeBeauty`), `buildLow` – chạy ngoài luồng GL; (b) chạy lượt hiệu ứng từng khối (lề 0) đọc khối của ảnh kết quả và ghi đè **tại chỗ**; hủy (coroutine) được giữa các khối. Lỗi lượt hiệu ứng → ném lỗi (Lưu báo lỗi), không âm thầm bỏ.
- [ ] **GpuSelfCheck:** thêm ca "hiệu ứng" (mọi thanh ≠ 0, có `person` tổng hợp, ảnh thử 96×64) và ca "hiệu ứng nhiều khối" (khối 40 px); kỳ vọng CPU = `ColorMath.render` → `downscale` → `buildLow` → `apply`; sai số ≤ 6.
- [ ] **Kiểm bằng llvmpipe** (không có máy thật): dựng harness như `/tmp/claude-0/s/896134907022/scratchpad/harness4/` (C + EGL llvmpipe chạy GLSL từ dump của test JVM, so với `EffectMath`), sai lệch lớn nhất ≤ 3, và một bản shader cố ý sai (đổi một hằng số) phải bị bắt. `glslangValidator` (ở `/usr/bin`) báo OK. Ghi kết quả vào báo cáo.
- [ ] Commit `feat(app): lượt hiệu ứng GPU tại chỗ khi xuất, tự kiểm GPU`.

### Task 3: Hiệu ứng trong màn sửa – xem trước, tab Hiệu ứng, mặt nạ người

**Files:** Modify `PreviewRenderer.kt`, `EditorViewModel.kt`, `EditorScreen.kt`, `ui/common/Thumbnails.kt`, `media/PhotoExporter.kt` (truyền `person`), `beauty/BeautyNeeds.kt`, `render/RenderKeys.kt`, `res/values/strings.xml`. Create `ui/editor/EffectsPanel.kt`, `ui/editor/EffectsLogic.kt`. Test: `app/.../ui/editor/EffectsLogicTest.kt`, `BeautyNeedsTest`, `RenderKeysTest`.

**Interfaces:**
- Consumes: Task 1, Task 2 (`EffectShader.draw`, `GlEffectLow`, `RenderInput.person`).
- Produces: `BeautyNeeds.needAnalysis(p: EditParams): Boolean` = có làm đẹp (`RenderKeys.hasBeauty`) **hoặc** `BG_BLUR ≠ 0` – mọi nơi quyết định tải/chạy phân tích (màn sửa, ảnh thu nhỏ, Lưu) dùng hàm này; `RenderKeys.of` thêm khóa phân tích theo cùng điều kiện. `EffectsLogic.bgBlurHint(p, hasPerson: Boolean?): String?` = "Không nhận ra người trong ảnh – không xóa phông được" khi `BG_BLUR ≠ 0` và phân tích xong mà không có người; `EffectsLogic.sections`: 4 nhóm thanh – "Màu phim" (BW, BW_TONE, SPLIT_AMOUNT, SPLIT_SHADOW_HUE, SPLIT_HIGHLIGHT_HUE), "Ánh sáng" (BLOOM, HALATION, LIGHT_LEAK, VIGNETTE), "Kết cấu" (GRAIN), "Xóa phông" (BG_BLUR).

- [ ] **Test (RED):** `needAnalysis` đúng khi chỉ `BG_BLUR=20`, sai khi chỉ `GRAIN=50`; khóa của ảnh chỉ có `GRAIN` không đọc phân tích (lambda không được gọi); `bgBlurHint` ba trường hợp (null khi `hasPerson == null` = chưa phân tích xong); `sections` phủ đúng 11 mục, mỗi mục một lần.
- [ ] **Xem trước:** khi có hiệu ứng, lượt màu vẽ vào texture cỡ ảnh xem trước rồi lượt hiệu ứng vẽ ra màn hình (cùng phép phóng/kéo); texture màu và bản nhỏ được giữ lại khi chỉ thanh hiệu ứng đổi (bản nhỏ dựng lại khi màu/làm đẹp/ảnh đổi: đọc ngược texture màu, `downscale`, `buildLow`); giữ ngón tay = ảnh gốc không hiệu ứng. Lượt hiệu ứng lỗi → ghi log một lần, hiện ảnh không hiệu ứng (như `beautyFailed`).
- [ ] **Mặt nạ người:** `RenderInput.person` lấy từ phân tích có sẵn (`PersonMask.of(plan.masks)` khi kế hoạch có mặt nạ, ngược lại `PersonMask.from(cat, …)`), cho xem trước, ảnh thu nhỏ và Lưu; chỉ khi `BG_BLUR ≠ 0`.
- [ ] **Tab Hiệu ứng** (thay tab "sắp có" thứ 4; tab AI vẫn "sắp có"): hàng chip nhóm sẵn (`EffectPresets.all`, chạm = một mục lịch sử ở bậc đang sửa), rồi 4 nhóm thanh (`SliderFor` hiện có); thanh màu tách tông hiện ô màu `hue(h)` cạnh nhãn; gợi ý `bgBlurHint` dưới thanh Xóa phông; Xóa phông kích hoạt phân tích như thanh làm đẹp.
- [ ] Chạy cả bộ test, `assembleDebug`; commit `feat(app): tab Hiệu ứng, xem trước hiệu ứng, xóa phông theo mặt nạ người`.

### Task 4: Logo / chữ ký

**Files:** Modify `edit/.../store/Settings.kt`, `app/.../media/PhotoExporter.kt`, `app/.../render/RenderKeys.kt` (+ nơi so "chưa lưu thay đổi" trong `SessionViewModel`), `app/.../ui/settings/SettingsScreen.kt`, `TetherApp.kt`, `strings.xml`. Create `edit/.../logo/LogoLayout.kt`, `app/.../logo/LogoStore.kt`, `app/.../logo/LogoPainter.kt`. Test: `edit/.../logo/LogoLayoutTest.kt`, `SettingsStoreTest`, `app/.../RenderKeysTest`.

**Interfaces – Produces:**
- `enum class LogoPosition { TOP_LEFT, TOP_CENTER, TOP_RIGHT, MIDDLE_LEFT, CENTER, MIDDLE_RIGHT, BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT }`; `@Serializable data class LogoSettings(val onSave: Boolean = false, val onClient: Boolean = true, val position: LogoPosition = BOTTOM_RIGHT, val sizePct: Int = 18, val opacityPct: Int = 85, val marginPct: Int = 3, val fileHash: String? = null)`; `Settings.logo: LogoSettings = LogoSettings()`; `SettingsStore` kẹp `sizePct` 5..50, `opacityPct` 10..100, `marginPct` 0..15.
- `data class IntRect(val x: Int, val y: Int, val w: Int, val h: Int)`; `LogoLayout.rect(imageW, imageH, logoW, logoH, s: LogoSettings): IntRect`: `base = min(W,H)`; `lw = round(base·size/100)`, `lh = round(lw·logoH/logoW)`; nếu `lh > 0.5·base` thì thu cả hai để `lh = round(0.5·base)`; `m = round(base·margin/100)`; cột TRÁI `x = m`, GIỮA `(W−lw)/2`, PHẢI `W−m−lw`; hàng tương tự; cuối cùng kẹp để khung nằm trong ảnh. `LogoLayout.key(s): String?` = null khi `!onSave` hoặc `fileHash == null`, ngược lại `"logo=$fileHash,$position,$sizePct,$opacityPct,$marginPct"`.
- `LogoStore(filesDir: File, settings: SettingsStore, log)`: `suspend fun import(uri: Uri)` (giải mã, thu về cạnh dài ≤ 2048, ghi PNG nguyên tử vào `logo/logo.png`, `fileHash` = 16 ký tự đầu SHA-256 của tệp PNG); `fun load(): Bitmap?` (giữ trong bộ nhớ theo `fileHash`); `fun remove()`.
- `LogoPainter.draw(target: Bitmap /* mutable */, logo: Bitmap, s: LogoSettings)` – `Canvas.drawBitmap` vào `LogoLayout.rect`, `Paint(FILTER_BITMAP)`, alpha = `opacityPct·255/100`.
- `RenderKeys.of(p, luts, analysisKey, logoKey: String? = null)` – nối `;$logoKey` cuối chuỗi khi khác null. `PhotoExporter` vẽ logo sau khi dựng (khi `onSave` và có logo) và ghi khóa có logo; so "chưa lưu thay đổi" truyền `LogoLayout.key(settings.logo)`; ảnh thu nhỏ **không** có logo và không truyền khóa logo.
- Cài đặt: mục "Logo / chữ ký": nút Chọn ảnh PNG, ảnh xem thử (logo vẽ lên một ảnh mẫu xám 3:2 bằng `LogoPainter`), lưới 3×3 chọn vị trí, thanh Kích thước 5–50, Độ đậm 10–100, Lề 0–15, công tắc "In logo khi Lưu ảnh" (`onSave`) và "In logo trên ảnh gửi khách" (`onClient`, dùng ở kế hoạch Drive/QR), nút Xóa logo.

- [ ] **Test (RED):** `LogoLayout`: ảnh 6000×4000, logo 1000×500, size 18 → `lw = 720`, `lh = 360`, BOTTOM_RIGHT với margin 3 → `x = 6000−120−720`, `y = 4000−120−360`; logo 100×1000 (rất cao) → `lh = 2000`; CENTER trên ảnh dọc; ảnh 50×50 → khung nằm trong ảnh; `key` null khi tắt. `SettingsStore` kẹp; JSON cài đặt cũ đọc được. `RenderKeys.of(..., logoKey = "logo=x")` kết thúc bằng `;logo=x`, không có logoKey thì giữ nguyên chuỗi cũ.
- [ ] RED → cài đặt → GREEN; `assembleDebug`; commit `feat: logo/chữ ký khi Lưu ảnh`.

### Task 5: Mẫu ghép – định dạng, kiểm tra, gói `.zip`, 10 mẫu dựng sẵn, ảnh ghép trong Buổi

**Files:** Create `edit/.../template/Template.kt` (mô hình), `TemplateValidator.kt`, `TemplateZip.kt`, `BuiltInTemplates.kt`, `CollageLayout.kt`, `edit/src/main/resources/templates/*.json` (10 tệp). Modify `edit/.../session/Model.kt`, `SessionOps.kt`. Test: `edit/.../template/TemplateValidatorTest.kt`, `TemplateZipTest.kt`, `BuiltInTemplatesTest.kt`, `CollageLayoutTest.kt`, `SessionOpsTest`.

**Interfaces – Produces:**
- `@Serializable data class Template(val format: Int = 1, val id: String, val name: String, val category: String = "Khác", val width: Int, val height: Int, val background: String = "#FFFFFF", val backgroundImage: String? = null, val cells: List<TemplateCell>, val overlays: List<TemplateImage> = emptyList(), val shapes: List<TemplateShape> = emptyList(), val texts: List<TemplateText> = emptyList())`. Tọa độ `x, y, w, h` chuẩn hóa 0..1 theo `width/height`.
- `TemplateCell(x, y, w, h, slot: Int, radius: Float = 0f /* phần của cạnh ngắn ô */, rotation: Float = 0f /* độ */)`; nhiều ô cùng `slot` hiện cùng một ảnh (dải photobooth đôi). `TemplateImage(image: String, x, y, w, h)`. `TemplateShape(type: String /* rect | oval | line */, x, y, w, h, color: String, stroke: Float = 0f /* 0 = tô; >0 = nét, phần của height */, radius: Float = 0f, above: Boolean = true)`. `TemplateText(id, text, x, y, w, h, size: Float /* phần của height */, color = "#000000", align = "center" /* left|center|right */, font = "sans" /* sans|serif|script|mono */, bold = false, italic = false)`; trong `text`, `{ngay}` → ngày xuất `dd/MM/yyyy`, `{buoi}` → tên Buổi (`TemplateText.resolve(text, sessionName, dateMs)`).
- Thứ tự vẽ: nền màu → `backgroundImage` (phủ kín) → hình `above=false` → ảnh trong ô → `overlays` → hình `above=true` → chữ.
- `TemplateValidator.validate(t: Template, images: Set<String>): List<String>` (lỗi tiếng Việt, rỗng = hợp lệ): `format == 1`; `id` khớp `[A-Za-z0-9_-]{1,64}`; tên không trống, ≤ 60 ký tự; `width`, `height` trong 200..6000; 1..9 ô; các `slot` đúng là 0..n−1 liên tục; mọi khung có `w, h > 0` và nằm trong −0.5..1.5; màu `#RRGGBB` hoặc `#AARRGGBB`; ảnh được nhắc đến phải có trong `images`; `id` chữ không trùng; `size` 0.005..0.3; `type`, `align`, `font` thuộc tập cho phép.
- `class TemplateError(message: String) : Exception(message)`; `TemplateZip.read(input: InputStream): TemplatePackage(template, images: Map<String, ByteArray>)`: tệp nén ≤ 20 MB (đếm byte khi đọc), ≤ 40 mục, tên mục phẳng (không `/`, `\`, `..`, không rỗng), bắt buộc `template.json`, ảnh chỉ `.png/.jpg/.jpeg/.webp`, mỗi mục giải nén ≤ 8 MB và tổng ≤ 40 MB (đếm khi giải nén, chống zip bomb), rồi `validate`; mọi lỗi → `TemplateError` tiếng Việt.
- `BuiltInTemplates.all(): List<Template>` đọc 10 tệp tài nguyên theo danh sách cố định `ids`. Mười mẫu (chỉ hình khối + chữ, không ảnh):
  1. `story-1` "Story viền trắng" 1080×1920, 1 ô, chữ `{ngay}`.
  2. `story-2` "Story 2 ảnh" 1080×1920, 2 ô dọc chồng nhau.
  3. `story-3` "Story 3 ảnh so le" 1080×1920, 3 ô lệch trái/phải.
  4. `polaroid` "Polaroid" 1080×1350, 1 ô, lề dưới dày + chữ viết tay (`script`).
  5. `grid-4` "Lưới 4 ảnh" 1080×1080, 2×2.
  6. `magazine` "Tạp chí" 1080×1350, 1 ô lớn + tiêu đề `serif` + dòng phụ `{buoi}`.
  7. `filmstrip` "Cuộn phim" 1080×1920, nền đen, 3 ô, lỗ phim là hình `rect` trắng bo góc hai bên.
  8. `booth-3` "Photobooth 3 ảnh" 600×1800 (2×6 inch @300 dpi), 3 ô, chữ `{ngay}` dưới.
  9. `booth-4` "Photobooth 4 ảnh" 600×1800, 4 ô, chữ tên dưới.
  10. `booth-double` "Photobooth đôi 4×6" 1200×1800, 2 dải × 3 ô, ô bên phải cùng `slot` với ô bên trái.
  Ngoài ra `category` của 8–10 là "Photobooth", của 1–3 là "Story", còn lại "Khung".
- `CollageLayout.cellRect(cell, W, H): FloatRect(x, y, w, h)` (pixel); `CollageLayout.placement(cellW, cellH, imgW, imgH, zoom, panX, panY): Placement(scale, dx, dy)`: phủ kín ô, `scale = max(cellW/imgW, cellH/imgH)·zoom` (`zoom` kẹp 1..5), `free = imgW·scale − cellW`, `dx = −free/2·(1 + panX)` (`panX` kẹp −1..1; tương tự `dy`) – ảnh luôn phủ kín ô.
- Mô hình Buổi: `@Serializable data class CollageSlot(val photoId: String, val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)`; `@Serializable data class Collage(val id: String, val templateId: String, val slots: Map<Int, CollageSlot> = emptyMap(), val texts: Map<String, String> = emptyMap(), val createdAtMs: Long, val saved: SavedInfo? = null)`; `Session.collages: List<Collage> = emptyList()`. `SessionOps.addCollage(s, c)`, `updateCollage(s, id, change: (Collage) -> Collage)`, `removeCollage(s, id)`; `removePhotos` xóa các `slot` trỏ tới ảnh bị xóa.

- [ ] **Test (RED):** mỗi mẫu dựng sẵn hợp lệ (`validate` rỗng, ảnh = ∅), đúng 10 mẫu, `id` không trùng, `booth-double` có 6 ô 3 slot; validator bắt từng luật (một ca mỗi luật); zip hợp lệ đọc được; zip có `../a.png`, thiếu `template.json`, JSON sai, ảnh nhắc đến mà thiếu, một mục giải nén 9 MB → `TemplateError` (tạo zip trong test bằng `ZipOutputStream`); `placement` ảnh ngang trong ô vuông, `panX = −1/0/1` cho `dx = 0 / −free/2 / −free`, `zoom = 0.5` kẹp về 1; `resolve` thay `{ngay}`, `{buoi}`; `removePhotos` làm trống slot; JSON Buổi kế hoạch 4 đọc được (`collages` rỗng).
- [ ] RED → cài đặt → GREEN → commit `feat(edit): mẫu ghép – định dạng, gói zip, 10 mẫu dựng sẵn, ảnh ghép trong Buổi`.

### Task 6: Dựng và lưu ảnh ghép

**Files:** Create `app/.../template/TemplateStore.kt`, `app/.../template/CollageRenderer.kt`, `app/.../media/PhotoRenderer.kt`, `app/.../media/MediaStoreWriter.kt`, `app/.../template/CollageExporter.kt`. Modify `PhotoExporter.kt` (dùng `MediaStoreWriter`, không đổi hành vi), `EditorViewModel.kt` (dùng `PhotoRenderer` cho kế hoạch làm đẹp khi Lưu), `TetherApp.kt`. Test: `app/.../template/CollageRendererLogicTest.kt` (phần tính toán thuần), `MediaStoreWriterTest` cho phần đặt tên.

**Interfaces:**
- Consumes: Task 4 (`LogoStore`, `LogoPainter`, `LogoLayout`), Task 5 (mọi kiểu mẫu, `CollageLayout`, `Collage`).
- Produces:
  - `TemplateStore(filesDir, log)`: `fun all(): List<TemplateEntry>` (`TemplateEntry(template, builtIn: Boolean)`, dựng sẵn trước, rồi mẫu nhập theo tên); `suspend fun import(uri: Uri): Template` – chép luồng qua `TemplateZip.read`, ghi vào thư mục tạm rồi đổi tên thành `templates/<id>/` (nguyên tử), trùng `id` mẫu dựng sẵn → `TemplateError("Trùng mã với mẫu có sẵn: <id>")`, trùng mẫu nhập → thay; `fun delete(id)` (chỉ mẫu nhập); `fun image(templateId, name): Bitmap?` (bộ nhớ đệm LRU).
  - `PhotoRenderer(app)`: `suspend fun render(session: Session, photoId: String, maxLongEdge: Int): Bitmap` – giải mã thu nhỏ vừa `maxLongEdge`, dán mảnh vá, kế hoạch làm đẹp + `PersonMask` từ phân tích (chạy phân tích nếu cần, như Lưu), `OffscreenRenderer.render` (có hiệu ứng). Phần "kế hoạch làm đẹp khi Lưu" của `EditorViewModel` chuyển vào đây (`suspend fun renderInputFor(session, photo, params): RenderInput`), Lưu ảnh dùng lại.
  - `CollageRenderer.render(t: Template, c: Collage, outW: Int, sessionName: String, dateMs: Long, photo: suspend (photoId: String, longEdge: Int) -> Bitmap?, image: (String) -> Bitmap?, logo: Pair<Bitmap, LogoSettings>?, placeholders: Boolean): Bitmap` – cỡ `outW × round(outW·height/width)`; ô: `clipPath` bo góc + xoay quanh tâm ô, ảnh đặt theo `CollageLayout.placement`; ô trống: `placeholders` → nền xám `#DDDDDD` + dấu "+", ngược lại ném `IllegalStateException("Còn ô chưa có ảnh")`; chữ: `StaticLayout` trong khung, tự thu cỡ chữ đến khi vừa chiều cao; phông `sans`/`serif`/`mono` = `Typeface.SANS_SERIF/SERIF/MONOSPACE`, `script` = `Typeface.create("cursive", …)` (không có thì `SERIF` nghiêng); logo vẽ cuối khi có.
  - `MediaStoreWriter.write(resolver, file: File, displayName: String, relativePath: String, dateTakenMs: Long, replaceUri: String?): Uri` – logic ghi đè / tạo mục / API 28 tách từ `PhotoExporter`.
  - `CollageExporter.save(session, collage): SavedInfo` – dựng ở `outW = template.width`, JPEG 95, tên `"<tên Buổi>_ghep_<yyyyMMdd_HHmmss>.jpg"`, thư mục `ExportNaming.relativePath(tên Buổi)`, ghi đè bản đã lưu của chính ảnh ghép đó; logo khi `onSave`; ảnh trong ô dựng ở cạnh dài = `ceil(max(cellW, cellH)·zoom)` px (không vượt cỡ gốc).
- [ ] **Test (RED):** phần thuần của bộ dựng (tách vào `CollageRendererLogic`): cỡ ra theo tỉ lệ mẫu; cạnh dài cần cho mỗi ô; thiếu ô khi `placeholders = false` → lỗi đúng câu; tên tệp ảnh ghép; các test `PhotoExporter` hiện có vẫn qua.
- [ ] RED → cài đặt → GREEN; `assembleDebug`; commit `feat(app): dựng và lưu ảnh ghép, kho mẫu`.

### Task 7: Giao diện mẫu ghép và hướng dẫn tự làm mẫu

**Files:** Create `app/.../ui/collage/TemplatePickerScreen.kt`, `CollageEditorScreen.kt`, `CollageViewModel.kt`, `CollageGestures.kt` (toán chạm thuần), `app/.../ui/templates/TemplateLibraryScreen.kt`, `docs/huong-dan-tao-mau.md`. Modify `AppNav.kt`, `ui/session/SessionScreen.kt`, `SessionViewModel.kt`, `ui/settings/SettingsScreen.kt`, `strings.xml`. Test: `app/.../ui/collage/CollageGesturesTest.kt`, `CollageViewModelLogicTest.kt`.

**Interfaces:**
- Consumes: Task 5, Task 6.
- Produces: routes `templates/{sessionId}`, `collage/{sessionId}/{collageId}`, `template-library`. `CollageGestures.hitCell(t: Template, viewW: Float, viewH: Float, x: Float, y: Float): Int?` (ô trên cùng chứa điểm chạm, tính cả xoay); `CollageGestures.applyDrag(slot, dxPx, dyPx, cellW, cellH, imgW, imgH): CollageSlot` và `applyZoom(slot, factor): CollageSlot` (giữ bất biến của `CollageLayout.placement`).
- [ ] **Test (RED):** `hitCell` ô xoay 10°, điểm ngoài mọi ô → null, ô chồng nhau → ô vẽ sau; kéo sang phải 50 px làm `panX` giảm đúng `2·50/free`; zoom kẹp 1..5; tạo ảnh ghép mới từ mẫu → `Collage` có `id` mới, `slots` rỗng, `texts` = chữ mặc định của mẫu.
- [ ] **Màn Buổi:** nút "Ghép mẫu" → màn chọn mẫu; mục "Ảnh ghép" liệt kê ảnh ghép (ảnh nhỏ dựng `placeholders = true`, rộng 240), chạm để mở, giữ để xóa (hỏi lại).
- [ ] **Màn chọn mẫu:** lưới theo nhóm (Story / Khung / Photobooth / mẫu nhập), ảnh xem trước dựng với ô trống; chạm → tạo ảnh ghép mới, mở màn ghép.
- [ ] **Màn ghép:** ảnh xem trước cỡ màn hình (dựng lại sau 150 ms ngừng thao tác, ảnh trong ô dựng bằng `PhotoRenderer` ở cạnh dài ≤ 1600 và giữ đệm); chạm ô → chọn (viền nổi bật); nút "Chọn ảnh" mở bảng ảnh của Buổi (ảnh đã Lưu xếp trước); kéo/chụm trên ô đang chọn để dịch/phóng; danh sách ô nhập cho từng chữ của mẫu; nút "Lưu" → `CollageExporter.save`, thông báo kết quả hoặc lỗi; mọi thay đổi ghi vào Buổi.
- [ ] **Thư viện mẫu** (từ Cài đặt, mục "Mẫu ghép"): danh sách mẫu, nút "Nhập mẫu (.zip)" (`OpenDocument`, `application/zip`), xóa mẫu nhập (hỏi lại), lỗi nhập hiện nguyên câu của `TemplateError`; dòng "Hướng dẫn tự làm mẫu" mở văn bản hướng dẫn rút gọn (chuỗi tài nguyên).
- [ ] **`docs/huong-dan-tao-mau.md`** (tiếng Việt): cấu trúc gói, mọi trường của `template.json` kèm ví dụ đầy đủ, quy ước tọa độ 0..1, làm khung PNG trong suốt bằng Canva (khổ đúng `width×height`, chừa lỗ trong suốt ở ô ảnh, Tải xuống PNG nền trong suốt) và Photoshop, nén zip phẳng, các giới hạn của `TemplateZip`.
- [ ] Chạy cả bộ test, `assembleDebug`; commit `feat(app): giao diện ghép mẫu, thư viện mẫu, hướng dẫn tự làm mẫu`.
