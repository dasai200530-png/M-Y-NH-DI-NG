# Thiết kế: Trình chỉnh ảnh, làm đẹp, mẫu trend và AI cho TetherLUT

Ngày: 2026-12-10 · Trạng thái: bản nháp, chờ người dùng duyệt

Tài liệu này **mở rộng** thiết kế gốc `2026-12-10-app-tether-lut-qr-design.md` (nhận ảnh từ máy ảnh qua cáp, LUT, Lưu, QR, màn khách trên máy tính bảng). Những gì thiết kế gốc đã chốt vẫn giữ nguyên, trừ chỗ ghi rõ "thay đổi" ở dưới.

## 1. Mục đích (vì sao làm)

Người dùng là thợ chụp ảnh tự do, chụp cho khách và muốn **khách lấy ảnh đẹp ngay tại chỗ**. Họ nêu hai lý do để mở rộng app:

1. **Dùng được khi không cắm máy ảnh.** Hiện tại người dùng chưa có máy ảnh trong tay nên bản thử 1 không dùng được gì. App phải mở ảnh có sẵn trong thư viện điện thoại ra sửa như bình thường.
2. **Khách muốn được làm đẹp.** Khách nữ muốn thon gọn, bóp mặt, kéo chân, mịn da, trắng da, quần áo phẳng, xóa vật thừa. Mọi chỉnh sửa phải **tự nhiên** (không lộ là đã chỉnh) và **tùy chỉnh được mức độ**. AI phải biết **gợi ý** và **đưa ra thành phẩm**.

Người dùng hay **di chuyển nhiều địa điểm** trong một buổi, ánh sáng mỗi chỗ khác nhau, nên áp màu hàng loạt phải theo từng chỗ và vẫn sửa riêng từng ảnh được.

## 2. Mục tiêu / Không làm / Thất bại nếu

**Mục tiêu (người dùng đã chọn tất cả các mục dưới):**
- Mở và sửa ảnh từ thư viện điện thoại, không cần máy ảnh.
- Thư viện LUT có **nhóm**, đặt tên, tìm kiếm.
- Chỉnh màu, ánh sáng cơ bản; **hiệu ứng ảnh** đẹp.
- **Mẫu ghép trend** có sẵn, ghép ngay tại chỗ.
- **Làm đẹp**: thon gọn người, bóp mặt, kéo chân, mịn da, trắng da, là phẳng quần áo, xóa vật thể.
- **AI kết hợp** (người dùng đã chọn): việc thường chạy trên máy (miễn phí, không cần mạng), việc khó gửi lên cloud khi thợ bấm "AI nâng cao".
- **AI gợi ý và đưa ra thành phẩm.**
- Tính năng Claude đề xuất, người dùng đã nhận cả 9:
  1. "Công thức" chỉnh 1 chạm, áp cho nhiều ảnh, **vẫn sửa riêng từng ảnh** được (người dùng nhấn mạnh).
  2. Bắt chước màu từ ảnh mẫu khách đưa → tạo LUT mới.
  3. AI lọc ảnh hỏng: nhắm mắt, rung mờ, trùng.
  4. Giữ ngón tay để xem ảnh gốc.
  5. Không bao giờ phá ảnh gốc, có hoàn tác.
  6. Logo/chữ ký của thợ trên ảnh gửi khách (bật/tắt).
  7. Đổi nền, làm trời xanh, xóa nền.
  8. Video ngắn 9:16 từ ảnh khách chọn, có nhạc, cho TikTok/Reels.
  9. Khung kiểu photobooth (ghép 3–4 ảnh thành dải).

**Không làm:**
- Chỉnh RAW.
- AI tạo ảnh từ chữ (gõ mô tả ra ảnh mới). Claude đề xuất bỏ vì tốn kém mà không phục vụ việc chụp khách; người dùng không phản đối.
- iOS, máy tính.
- Làm đẹp trên hình xem trực tiếp (live view) từ máy ảnh.
- Lấy mẫu trend của app khác (vi phạm bản quyền).

**Thất bại nếu (dù app "chạy được"):**
- Ảnh làm đẹp **lộ là đã chỉnh**: nền phía sau bị cong (cửa, cột, gạch, đường chân trời), da bệt như nhựa, mặt không còn giống người thật.
- Mất hoặc ghi đè ảnh gốc.
- Kéo thanh chỉnh mà phải chờ lâu mới thấy kết quả; xuất ảnh chậm làm khách đứng chờ.
- Ảnh xuất bị giảm độ phân giải so với ảnh gốc.
- Ảnh khách bị gửi lên cloud mà thợ không biết, hoặc hóa đơn cloud bất ngờ.
- App không mở được hoặc khó dùng khi không cắm máy ảnh.

## 3. Ràng buộc

- Giữ nguyên ràng buộc của thiết kế gốc: Android, minSdk 28, Kotlin + Jetpack Compose, cài bằng APK, chỉ người dùng tự dùng, giao diện tiếng Việt.
- Thiết bị: **S24 Ultra** (người dùng sắp mua) là **máy đích** để chọn mô hình AI và đặt mục tiêu hiệu năng. **Oppo Reno 5G** (hiện tại) chỉ cần mở được app và dùng các tính năng cơ bản để thử; tính năng nặng trên máy được phép chậm, hoặc tắt kèm thông báo nếu máy không đủ sức (người dùng: "không cần lo").
- Ảnh gốc a6400 ~24MP (6000×4000). Ảnh thư viện có thể lớn hơn (điện thoại 50–200MP) → phải xử lý theo khối (tile) để không tràn bộ nhớ.
- Cloud dùng **Google Gemini API**; người dùng tự tạo khóa API trong Google AI Studio bằng tài khoản Google của mình. Người dùng có gói Gemini cho sinh viên (gói dùng trong app Gemini); gói này **không phải** quyền gọi API từ app khác — API tính riêng. Vì chưa chắc người dùng sẽ bật thanh toán API, app phải **dùng tốt khi không có cloud**:
  - Phần gợi ý (gửi ảnh nhỏ, nhận thông số) dùng model rẻ, có thể chạy trong hạn mức miễn phí nếu Google còn cấp.
  - Phần sửa nặng tạo sinh chỉ bật khi khóa API gọi được model đó; gọi lỗi vì hết hạn mức/chưa bật thanh toán → báo rõ bằng tiếng Việt và gợi ý dùng bản trên máy.
  - Xóa vật trên máy phải xử lý được cả vùng cỡ vừa trên S24 Ultra, để không phụ thuộc cloud.
- Ảnh do AI tạo sinh trên cloud trả về **độ phân giải thấp hơn ảnh gốc** → không được thay cả ảnh bằng kết quả cloud (xem 5.8).
- Không có máy ảnh để thử bây giờ → phần chỉnh ảnh phải dùng và kiểm thử được hoàn toàn bằng ảnh thư viện.

## 4. Các hướng đã cân nhắc

| Hướng | Mô tả | Được | Mất |
|---|---|---|---|
| **A. Tự làm trên nền app hiện có** ✅ người dùng chọn | GPU (OpenGL ES) cho màu/LUT/hiệu ứng; Google MediaPipe chạy trên máy cho mặt, dáng người, tách người/da/quần áo; Gemini trên cloud cho việc khó | Không phí bản quyền; viết tiếp trên code Kotlin đã có; chỉnh sâu theo ý | Làm đẹp phải tinh chỉnh nhiều mới tự nhiên — tốn công nhất |
| B. Mua SDK làm đẹp thương mại (Banuba, BytePlus Effects…) | Dùng bộ làm đẹp có sẵn | Tự nhiên ngay từ đầu | Phí bản quyền cao so với app dùng riêng; phải xin giấy phép; bị giới hạn |
| C. Viết lại bằng Flutter | — | — | Bỏ phí code Kotlin đã viết → loại |
| D. Mọi thứ gửi lên cloud | — | — | Người dùng đã chọn kết hợp; tốn tiền mỗi ảnh, cần mạng → loại |

Về AI, người dùng chọn **kết hợp** (giữa "chỉ trên máy" và "chỉ cloud").

## 5. Thiết kế

### 5.1 Chế độ không máy ảnh (thay đổi so với thiết kế gốc)

- App mở thẳng vào **danh sách Buổi** (không còn mở vào màn hình Chụp). Không cắm máy ảnh vẫn dùng đầy đủ mọi tính năng chỉnh sửa.
- Một **Buổi** (thiết kế gốc gọi là "phiên khách") nhận ảnh từ hai nguồn, xử lý như nhau:
  - Ảnh từ máy ảnh qua cáp (khi có cắm).
  - Ảnh **nhập từ thư viện** điện thoại (chọn nhiều ảnh bằng trình chọn ảnh của Android).
- Ảnh nhập được **sao chép** vào bộ nhớ riêng của app làm ảnh gốc; ảnh trong thư viện không bị đụng tới.
- Khi cắm máy ảnh, thanh trên cùng hiện trạng thái kết nối và màn Chụp như thiết kế gốc; rút máy ảnh thì app vẫn chạy bình thường.

### 5.2 Buổi → Cảnh → Ảnh, và Công thức

Ba bậc chỉnh; bậc dưới đè lên bậc trên:

1. **Công thức của buổi**: một bộ chỉnh đã lưu tên (ví dụ "Cưới – da sáng") gồm LUT, chỉnh màu, mức làm đẹp, hiệu ứng. Chọn công thức → áp cho mọi ảnh trong buổi.
2. **Cảnh**: app tự gom các ảnh chụp liền nhau thành một cảnh; **cách nhau hơn 10 phút** (theo giờ chụp trong EXIF; chỉnh được trong Cài đặt) thì tách cảnh mới. Thợ gộp, tách, đặt tên cảnh bằng tay được. Mỗi cảnh sửa được riêng ("Sửa cảnh"), ví dụ đổi LUT cho cả cảnh trong quán cà phê.
3. **Từng ảnh**: sửa riêng ảnh đó. Ảnh có sửa riêng hiện **dấu chấm**. Đổi công thức hoặc cảnh sau đó **không xóa** phần đã sửa riêng; chỉ những thông số ảnh chưa sửa riêng mới ăn theo.

- Nút **"Áp cho cả cảnh"** trong màn sửa ảnh: lấy chỉnh của ảnh này làm chỉnh của cảnh.
- **Làm đẹp tính theo từng người**: mức chỉnh mặt/da gắn với từng khuôn mặt nhận ra trong ảnh; ảnh nhóm chỉnh riêng từng người. Ở bậc công thức/cảnh, mức làm đẹp là mức mặc định cho mọi khuôn mặt.

```
┌───────────────────────────────┐
│ Buổi: Lan & Minh   [Công thức▾]│
│ Cảnh 1 · Hồ Tây (12)  [Sửa cảnh]│
│ [ảnh][ảnh][ảnh•][ảnh][ảnh]     │
│ Cảnh 2 · Cà phê (8)   [Sửa cảnh]│
│ [ảnh][ảnh][ảnh][ảnh]           │
│ [+ Nhập ảnh]   [Khách chọn]    │
└───────────────────────────────┘
• = ảnh đã sửa riêng
```

**Quan hệ với luồng Chụp/Lưu của thiết kế gốc (quyết định của Claude):**
- Quy tắc cũ "LUT vừa chọn thành mặc định cho ảnh kế tiếp" được thay bằng Cảnh: ảnh mới từ máy ảnh **vào cảnh hiện tại và ăn theo chỉnh của cảnh đó**; đổi LUT cho cả cảnh thì các ảnh tiếp theo cũng ăn theo.
- Ảnh đã Lưu (trong thư viện ảnh / Drive) **giữ nguyên như lúc Lưu** khi công thức hay cảnh đổi sau đó. Sửa lại rồi bấm Lưu lần nữa → **thay bản đã lưu của chính ảnh đó** (cùng một mục trong thư viện ảnh; trên Drive tải bản mới đè bản cũ). Ảnh đã Lưu mà có chỉnh mới chưa Lưu thì hiện dấu "chưa lưu thay đổi".
- "Khách chọn" và màn khách vẫn **chỉ hiện ảnh đã Lưu**.
- Ảnh gốc trong bộ nhớ riêng của app: ảnh **đã Lưu** giữ đến khi thợ xóa Buổi; ảnh **chưa Lưu** tự xóa sau 3 ngày như thiết kế gốc (ảnh nhập từ thư viện vẫn còn bản trong thư viện). App cảnh báo khi bộ nhớ trống dưới 2GB và có nút "Dọn".
- Làm đẹp theo từng người chỉ **trong một ảnh**; không nhận diện cùng một người qua nhiều ảnh (sẽ cần thêm mô hình nhận diện khuôn mặt, không đáng công).

### 5.3 Không phá ảnh gốc

- Ảnh gốc **không bao giờ bị ghi đè**. Mọi chỉnh sửa lưu dưới dạng **danh sách thông số** (công thức + cảnh + chỉnh riêng + các vùng vẽ tay/mặt nạ). Ảnh hiển thị và ảnh xuất được tính lại từ ảnh gốc + thông số.
- **Hoàn tác / làm lại** không giới hạn trong lúc sửa một ảnh; lịch sử lưu cùng ảnh để mở lại sửa tiếp được bất cứ lúc nào.
- **Giữ ngón tay** trên ảnh → hiện ảnh gốc; buông ra → về ảnh đã chỉnh.
- Kết quả từ cloud (5.8) lưu thành một **lớp riêng** kèm mặt nạ, bật/tắt và xóa được.

### 5.4 Màn sửa một ảnh

```
┌──────────────────────────────────┐
│ ←  Ảnh 5/12 · Cảnh Hồ Tây   ↶ ↷ ✓│
│                                  │
│          [ ẢNH ĐANG SỬA ]        │
│      (giữ ngón tay = ảnh gốc)    │
│                                  │
├──────────────────────────────────┤
│ Mịn da    ────────●──────  45    │  ← thanh của mục đang chọn
├──────────────────────────────────┤
│ Màu · Chỉnh · Làm đẹp · Hiệu ứng · AI│
├──────────────────────────────────┤
│ [Áp cho cả cảnh]   [Lưu]         │
└──────────────────────────────────┘
```

- **Màu**: dải LUT theo nhóm (5.5), cường độ LUT 0–100%. (Thay đổi: thiết kế gốc không có thanh cường độ LUT; nay có.)
- **Chỉnh**: phơi sáng, tương phản, vùng sáng, vùng tối, nhiệt độ màu, tông (tint), độ bão hòa, độ rực (vibrance), độ nét, giảm nhiễu. Builder có thể thêm đường cong / HSL nếu kịp.
- **Làm đẹp** (5.6), **Hiệu ứng** (5.7), **AI** (5.8).
- Mọi mục là thanh kéo, có mức mặc định; chạm 2 lần vào thanh để về mặc định.

### 5.5 Thư viện LUT có nhóm

- LUT `.cube` 3D (17³/33³/65³). Nhập từng file hoặc cả file `.zip`.
- **Nhóm** (ví dụ "Cưới", "Ngoài trời", "Film", "Đen trắng", "Từ ảnh mẫu"): tạo, đổi tên, kéo thả sắp xếp; một LUT thuộc một nhóm.
- Đổi tên LUT, đánh dấu **yêu thích** (hiện đầu dải), **tìm kiếm** theo tên.
- Dải LUT hiển thị **ảnh thu nhỏ của chính ảnh đang sửa** đã phủ từng LUT.
- LUT tạo từ "Bắt chước màu" (5.8) tự vào nhóm "Từ ảnh mẫu".

### 5.6 Làm đẹp (chạy trên máy)

Dùng Google **MediaPipe** chạy trên máy:
- Face Landmarker (478 điểm mặt + chỉ số chớp mắt) → tìm mặt, mắt, mũi, môi, đường viền hàm.
- Pose Landmarker (33 điểm cơ thể) → vai, eo, hông, gối, cổ chân.
- Image Segmenter loại nhiều lớp (nền / tóc / da người / da mặt / quần áo / khác) → mặt nạ da và quần áo, tách người khỏi nền.

| Tính năng | Cách làm (định hướng; chi tiết để builder) |
|---|---|
| Mịn da | Làm mịn chỉ trong mặt nạ da, **giữ lại kết cấu lỗ chân lông** (tách tần số: làm mịn tần số thấp–trung, giữ tần số cao một phần). Không làm mịn mắt, lông mày, môi, tóc. |
| Trắng da / sáng da | Tăng sáng và giảm ngả vàng/đỏ trong mặt nạ da, chuyển tiếp mềm ở rìa mặt nạ để không lộ viền. |
| Thon mặt, cằm V, mắt to, mũi nhỏ | Bóp lưới (mesh warp) quanh các điểm mặt, từng thanh riêng. |
| Thon người, thon eo, thon tay | Bóp lưới theo khung xương (Pose) giới hạn trong vùng người. |
| Kéo chân | Kéo giãn theo chiều dọc dải ảnh từ dưới hông xuống, có điểm bắt đầu kéo được. |
| Là phẳng quần áo (mức nhẹ) | Làm giảm nếp nhăn trong mặt nạ quần áo (làm mịn tần số trung, giữ hoa văn vải). Mức mạnh → cloud. |
| Xóa vật thể nhỏ | Thợ tô vùng → mô hình vá ảnh nhỏ chạy trên máy (builder chọn, ví dụ MI-GAN hoặc LaMa đã nén). Vùng lớn → cloud. |
| Cọ chỉnh tay | Cọ "đẩy" (liquify) và cọ "khôi phục" để thợ sửa chỗ AI làm chưa đúng. |

**Yêu cầu "tự nhiên" (bắt buộc):**
- Thon người/mặt **không được làm cong đường thẳng ở nền**. Hướng xử lý: tách người khỏi nền, chỉ bóp lớp người; phần nền lộ ra khi người thon lại được lấp bằng nền xung quanh (vá ảnh). Builder chọn kỹ thuật cụ thể, nhưng phải kiểm thử bằng ảnh có cửa, cột, gạch lát sát người.
- Mỗi thanh có **giới hạn tối đa** ở mức còn trông thật; mặc định ở mức nhẹ.
- Ảnh nhóm: mỗi người một bộ thông số mặt; thon người áp theo từng người.
- Mất mặt/người (nhìn nghiêng, che khuất) → bỏ qua người đó, không bóp sai chỗ; báo nhẹ "không nhận ra khuôn mặt".

### 5.7 Hiệu ứng, mẫu trend, photobooth, logo

**Hiệu ứng** (thanh kéo cho từng cái): hạt film, tối góc (vignette), lóa sáng (light leak), làm mờ nền giả xóa phông (dùng mặt nạ tách người), viền sáng, bloom/glow, tách tông (split toning), đen trắng có tông. Nhóm sẵn "Film", "Mơ màng", "Điện ảnh"…

**Mẫu trend**:
- Một mẫu = bố cục khung chứa 1..n ảnh + lớp trang trí (PNG) + chữ (sửa được) + kích thước xuất (9:16, 4:5, 1:1, dải photobooth 2×6 inch…).
- App có sẵn khoảng 10 mẫu do người làm app tự thiết kế (không sao chép của app khác).
- Thợ **nhập mẫu của mình** (gói `.zip` gồm file mô tả + ảnh PNG). Builder định nghĩa định dạng gói và viết hướng dẫn ngắn để thợ tự làm mẫu bằng Canva/Photoshop.
- Ghép: chọn mẫu → chọn ảnh vào từng ô → kéo/phóng ảnh trong ô → sửa chữ → xuất. Ảnh trong ô dùng bản đã chỉnh.

**Photobooth**: là một loại mẫu (dải 3–4 ảnh dọc, chữ ngày/tên ở dưới).

**Logo/chữ ký**: nhập PNG nền trong suốt; chọn vị trí (9 góc/giữa), kích thước, độ mờ. Công tắc **bật/tắt khi xuất** và khi gửi khách. Không bao giờ in lên ảnh gốc.

### 5.8 AI

**Trên máy (miễn phí, không cần mạng):**
- **Lọc ảnh hỏng**: đánh dấu ảnh **nhắm mắt** (chỉ số chớp mắt của Face Landmarker), **rung/mờ** (độ nét vùng mặt hoặc vùng chính), **trùng** (gần giống nhau, chụp liên tiếp — giữ tấm nét nhất). Chỉ đánh dấu và gom lại cho thợ xem; **không tự xóa**. Màn khách chọn có tùy chọn ẩn ảnh bị đánh dấu.
- **Bắt chước màu**: thợ chọn một ảnh mẫu (từ thư viện, ví dụ ảnh lưu từ Pinterest/TikTok) → app chuyển màu ảnh mẫu sang ảnh đang sửa và **sinh một LUT `.cube`** có tên do thợ đặt, vào nhóm "Từ ảnh mẫu". Dùng lại như mọi LUT khác.
- Mịn da, thon mặt, là quần áo nhẹ, xóa vật nhỏ: ở 5.6.

**Cloud (Gemini, chỉ khi thợ bấm):**
- **AI gợi ý**: gửi **bản thu nhỏ** của ảnh → AI trả về **bộ thông số** (chọn LUT có sẵn trong thư viện của thợ theo tên/nhóm, mức chỉnh màu, mức làm đẹp, hiệu ứng, kèm lời giải thích ngắn bằng tiếng Việt). App áp các thông số đó **trên máy**, ở độ phân giải đầy đủ; thợ thấy ngay, chỉnh tiếp bằng thanh kéo như bình thường. Có thể chọn 2–3 phương án để so sánh.
- **AI thành phẩm** (sửa nặng, tạo sinh): xóa vật lớn, là phẳng quần áo mạnh, đổi nền, làm trời xanh, xóa nền.
  - Chỉ gửi **vùng cần sửa** (cắt quanh mặt nạ, có lề), không gửi cả ảnh nếu không cần.
  - Kết quả được **ghép lại vào ảnh gốc chỉ trong vùng mặt nạ**, chuyển tiếp mềm ở rìa → ảnh xuất **giữ nguyên độ phân giải**, và **khuôn mặt ngoài vùng sửa không bị AI thay đổi**.
  - Kết quả là một lớp riêng (5.3), xem trước/sau, chấp nhận hoặc bỏ.
  - **Đổi nền** (quyết định của Claude): nền mới lấy từ **ảnh thợ chọn trong thư viện** hoặc **bộ nền dựng sẵn** trong app (vài nền trơn/studio/thiên nhiên). Không có ô gõ mô tả để AI tự vẽ nền (giữ đúng mục "Không làm: AI tạo ảnh từ chữ"). Nền trơn và xóa nền làm được trên máy bằng mặt nạ tách người; ghép nền ảnh cho khớp ánh sáng thì dùng cloud.
- **"AI làm hết"**: chạy gợi ý + làm đẹp trên máy + (nếu thợ đồng ý) sửa nặng trên cloud → ra một thành phẩm, rồi thợ tinh chỉnh.

**Quy tắc cloud (bắt buộc):**
- Không bao giờ gửi ảnh lên cloud mà thợ không bấm. Nút cloud có biểu tượng đám mây rõ ràng.
- Nhập khóa API một lần trong Cài đặt; lưu mã hóa trên máy.
- **Đếm số lần gọi** trong ngày/tháng, hiện trong Cài đặt; thợ đặt **giới hạn tháng**, chạm giới hạn thì hỏi trước khi gọi tiếp.
- Không có mạng → nút cloud mờ đi kèm lý do; mọi tính năng trên máy vẫn chạy.
- Tên model Gemini để trong cấu hình (đổi được khi Google ra model mới), không viết cứng.
- Cài đặt có dòng nhắc thợ kiểm tra điều khoản dữ liệu của gói Gemini đang dùng (gói miễn phí và trả phí có thể khác nhau về việc dùng dữ liệu).

### 5.9 Video ngắn

- Chọn ảnh (thường là ảnh khách chọn) → video **9:16, 1080×1920**, 15–30 giây.
- Chuyển cảnh và chuyển động nhẹ (phóng/trượt chậm), vài kiểu dựng sẵn.
- Nhạc: thợ **chọn file nhạc trong máy**; cắt theo độ dài video. Nhắc nhẹ rằng nhạc có bản quyền có thể bị TikTok/Reels tắt tiếng.
- Logo bật/tắt như ảnh. Lưu vào thư viện; chia sẻ được qua QR như ảnh (khi phần QR xong).

### 5.10 Lưu và xuất

- Giữ nguyên thiết kế gốc: JPEG chất lượng ~95, **độ phân giải đầy đủ**, giữ EXIF, vào thư viện ảnh (MediaStore), tải lên Drive khi bấm Lưu (khi phần Drive xong).
- Ảnh xuất = ảnh gốc + mọi chỉnh sửa (màu, làm đẹp, hiệu ứng, lớp cloud, logo nếu bật).
- Mẫu ghép và video xuất theo kích thước của chúng.

### 5.11 Hiệu năng (mục tiêu)

- Kéo thanh màu/LUT/hiệu ứng: thấy kết quả gần như tức thì trên bản xem trước (~2400px).
- Làm đẹp: phân tích mặt/người chạy **một lần** khi mở ảnh (hoặc chạy nền khi nhập), kết quả lưu lại; sau đó kéo thanh làm đẹp vẫn mượt.
- Xuất 24MP trên S24 Ultra: vài giây; trên Oppo chậm hơn chấp nhận được. Xuất chạy nền, thợ chụp/sửa tiếp được.
- Ảnh rất lớn: xử lý theo khối, không tràn bộ nhớ.

## 6. Thứ tự làm (đề xuất của Claude; mỗi phần là một kế hoạch riêng)

Kế hoạch 1 (kết nối máy ảnh) đã xong, đang chờ thử trên máy thật.

1. **Lõi chỉnh ảnh** — dùng được ngay không cần máy ảnh: danh sách Buổi, nhập từ thư viện, Cảnh, Công thức 3 bậc, thư viện LUT có nhóm, tab Màu + Chỉnh, giữ xem gốc, hoàn tác, Lưu/xuất full độ phân giải. Ảnh từ máy ảnh (kế hoạch 1) đi vào cùng đường xử lý. *(Thay cho kế hoạch 2 cũ "Capture + LUT + Lưu + phiên".)*
2. **Làm đẹp trên máy** (5.6).
3. **Hiệu ứng + mẫu trend + photobooth + logo** (5.7).
4. **AI**: lọc ảnh hỏng, bắt chước màu, AI gợi ý, AI thành phẩm (cloud) (5.8).
5. **Google Drive + QR** (thiết kế gốc 5.6).
6. **Màn khách trên máy tính bảng** (thiết kế gốc 5.8).
7. **Video ngắn** (5.9).

Lý do: (1) cho người dùng một app dùng được ngay; làm đẹp là thứ khách đòi nhiều nhất nên đứng thứ hai; AI cloud cần lõi + làm đẹp có sẵn để áp thông số; QR/tablet cần máy ảnh thật mới có ý nghĩa đầy đủ; video là phần thêm.

## 7. Kiểm thử

- Mỗi kế hoạch kết thúc bằng một **APK** người dùng cài thử, kèm danh sách việc cần thử, và nút xuất log như kế hoạch 1.
- Bộ ảnh mẫu (quyết định của Claude): kiểm thử tự động dùng ảnh có giấy phép tự do (Unsplash/Pexels); người dùng thử thêm bằng ảnh của mình khi cài APK.
- Làm đẹp phải có **bộ ảnh mẫu kiểm thử** (người đứng sát cửa/cột/gạch, ảnh nhóm, ảnh nghiêng mặt, da tối/sáng) và so sánh trước/sau để soát lỗi "lộ chỉnh".
- Phần cloud kiểm thử bằng khóa API thật của người dùng ở bước thử APK; mã kiểm thử tự động giả lập phản hồi cloud.

## 8. Để builder tự quyết

- Kiến trúc đường xử lý ảnh trên GPU, định dạng lưu thông số chỉnh, cách lưu dữ liệu (ví dụ Room).
- Kỹ thuật cụ thể cho bóp lưới, tách tần số, vá ảnh nền, chuyển màu từ ảnh mẫu.
- Mô hình vá ảnh trên máy, kích thước bản xem trước, cách đếm chi phí cloud.
- Định dạng gói mẫu trend, bộ 10 mẫu dựng sẵn, các kiểu dựng video.
- Thư viện dựng video (đề xuất Media3 Transformer).
- Chi tiết giao diện ngoài các phác thảo ở trên.
