# Thiết kế: App Android nhận ảnh từ máy ảnh qua cáp, phủ LUT, trả ảnh cho khách bằng QR

Ngày: 2026-12-10 · Trạng thái: đã duyệt (2026-12-10)

## 1. Mục đích (vì sao làm)

Người dùng là thợ chụp ảnh tự do, chụp theo yêu cầu khách (không cố định studio). Mục tiêu: **khách nhận được ảnh đã chỉnh màu ngay tại chỗ**, không phải chờ hậu kỳ.

Luồng mong muốn (theo lời người dùng):
1. Chụp bằng máy ảnh (hiện tại **Sony a6400**), máy cắm **cáp** vào điện thoại **Android**.
2. Ảnh vừa chụp hiện ngay trên điện thoại, **giữ nguyên chất lượng/độ phân giải gốc**.
3. App **tự phủ một bộ màu (LUT)**. Nếu thấy không ổn, thợ **chạm để đổi sang LUT khác** đã chuẩn bị sẵn.
4. Có **nút "Lưu"**: lưu JPEG (đã phủ màu) trên điện thoại; RAW nằm trên máy ảnh.
5. Khách **chọn nhiều ảnh → app tạo mã QR** → khách quét để tải ảnh về.
6. Phải **dễ chuyển sang máy ảnh khác** (Canon, Nikon, Sony đời khác) nếu sau này đổi máy.

## 2. Mục tiêu / Không làm / Thất bại nếu

**Mục tiêu (bản đầu tiên):**
- Nhận ảnh JPEG từ Sony a6400 qua USB, hiển thị trong vài giây sau khi bấm chụp.
- Áp LUT `.cube` (3D LUT) lên ảnh; dải chọn LUT để đổi bằng 1 chạm; chọn LUT mặc định trước buổi chụp.
- Nút Lưu: lưu JPEG đã phủ màu, độ phân giải gốc, vào thư viện ảnh điện thoại + ghi lại tên file RAW tương ứng trên thẻ.
- Chế độ "Khách chọn": lưới ảnh đã lưu của khách hiện tại, chọn nhiều, bấm "Tạo QR" → tải lên → hiện QR toàn màn hình.
- Kiến trúc kết nối máy ảnh tách riêng theo hãng để thêm Canon/Nikon sau.
- **Màn hình khách** (người dùng đã chọn): máy ảnh cắm vào điện thoại, thợ duyệt/đổi màu trên điện thoại; một máy tính bảng đặt trước khách để khách xem và tự chọn ảnh, QR hiện trên máy tính bảng.

**Không làm (bản đầu):**
- iPhone/iPad (iOS không cho app bên thứ ba điều khiển máy ảnh qua USB).
- Truyền ảnh qua Wi-Fi.
- Chỉnh RAW, chỉnh màu thủ công (độ sáng, tương phản…), thanh trượt cường độ LUT.
- AI tự đoán LUT theo cảnh (có thể làm giai đoạn sau).
- Quay video, in ảnh, nhiều máy ảnh cùng lúc.
- ~~Hỗ trợ đầy đủ Canon/Nikon~~ → **Cập nhật 2026-12-10: người dùng yêu cầu viết luôn driver Canon (EOS) và Nikon ngay từ kế hoạch 1.** Hai driver này viết theo tài liệu giao thức (libgphoto2) và kiểm thử bằng máy ảnh giả lập; **chưa kiểm chứng trên máy thật** cho đến khi người dùng có máy Canon/Nikon để thử.

**Thất bại nếu (dù app "chạy được"):**
- Khách phải đứng chờ lâu (ảnh hiện > ~5 giây, hoặc tải lên/QR quá chậm).
- Ảnh trả khách bị giảm độ phân giải hoặc nén mạnh.
- Mất ảnh khách đã chọn khi app bị tắt/crash giữa buổi.
- Ảnh khách công khai trên mạng lâu hơn cần thiết hoặc khách này xem được ảnh khách khác.

## 3. Ràng buộc

- Máy ảnh: Sony a6400, cổng **micro-USB (USB 2.0)**. Cần cáp OTG micro-USB → cổng của điện thoại.
- a6400 ở chế độ **PC Remote** qua USB. Cài đặt trên máy: `Still Img. Save Dest. = PC+Camera`, `RAW+J PC Save Img = JPEG Only`, chế độ chất lượng ảnh = RAW & JPEG. Khi đó **mỗi lần chụp máy tự ghi RAW + JPEG lên thẻ** và chỉ gửi JPEG sang điện thoại.
  → Hệ quả: RAW được ghi cho **mọi** tấm, không phụ thuộc nút Lưu. Nút Lưu chỉ đánh dấu + ghi tên file RAW để thợ lọc sau. (Đã giải thích và người dùng đồng ý hướng này.)
- Điện thoại Android; chụp ngoài trời, di chuyển → chỉ một thiết bị, không laptop.
- Thiết bị (người dùng): hiện tại **Oppo Reno 5G** (ColorOS, USB-C); dự định đổi lên **Samsung Galaxy S24 Ultra** và thêm một thiết bị màn hình lớn cỡ máy tính bảng. Spike làm trên Oppo trước.
- ColorOS: phải bật "Kết nối OTG" trong Cài đặt, và ColorOS tự tắt OTG sau ~10 phút không dùng → app phải hướng dẫn bật OTG khi không thấy máy ảnh.
- App **chỉ người dùng tự dùng**, cài bằng APK, không lên Play Store.
- Tạo QR cần Internet (4G) trên điện thoại.
- JPEG gốc a6400 ~24MP (6000×4000), ~8–12MB/tấm.
- Giao diện tiếng Việt.

## 4. Các hướng đã cân nhắc

| Hướng | Mô tả | Được | Mất |
|---|---|---|---|
| **A. App Android cắm thẳng máy ảnh** ✅ đã chọn | Máy ảnh → cáp → điện thoại Android; app làm mọi việc | Gọn, một thiết bị, hợp chụp tự do | Phần kết nối USB/PTP khó nhất; phải thử thực tế với a6400 |
| B. Laptop trung gian (gphoto2) + điện thoại/iPad xem qua trình duyệt | Laptop nhận ảnh, phát web nội bộ | Tương thích nhiều máy nhất, dùng được iPad | Phải mang laptop, bất tiện chụp ngoài trời |
| C. App đa nền tảng (Flutter…) cho cả iOS | — | — | iOS không điều khiển được máy ảnh qua USB → loại |

Người dùng chọn **A** vì dùng Android và muốn gọn.

Về cách cho khách lấy ảnh: chọn **tải lên kho online + QR** (khách iPhone hay Android đều quét được). Loại phương án "khách nối Wi-Fi điểm phát của điện thoại" vì phải quét 2 lần và iPhone hay tự ngắt khi không có Internet.

## 5. Thiết kế

### 5.1 Màn hình

**Màn hình Chụp (chính):**
```
┌──────────────────────────────────┐
│ ● Đã kết nối: Sony a6400   Khách #3│
│                                  │
│        [ ẢNH VỪA CHỤP ]          │
│     (đã áp LUT "Ấm áp")          │
│                                  │
├──────────────────────────────────┤
│ [Gốc] [Ấm áp✓] [Film] [Trong] [BW]│  ← chạm để đổi LUT
├──────────────────────────────────┤
│  ◀      [  💾 LƯU  ]      ▶      │  ← vuốt xem ảnh trước/sau
├──────────────────────────────────┤
│ [Khách chọn ảnh]    [Khách mới]  │
└──────────────────────────────────┘
```
- Ảnh mới chụp tự nhảy lên, áp LUT mặc định.
- Đổi LUT chỉ ảnh hiện tại; LUT vừa chọn trở thành mặc định cho ảnh kế tiếp (đề xuất của Claude — vì cùng bối cảnh chụp thường cần cùng màu).
- Có thể vuốt lại ảnh cũ trong buổi để đổi LUT/Lưu.
- Ảnh đã lưu có dấu ✓.

**Màn hình Khách chọn ảnh:** lưới ảnh đã Lưu của khách hiện tại → chạm chọn nhiều → nút "Tạo QR (n ảnh)".

**Màn hình QR:** QR lớn toàn màn hình + dòng "Ảnh sẽ tự xóa sau 7 ngày" + nút Xong.

**Màn hình Cài đặt:** nhập LUT `.cube` từ file, đặt tên/sắp xếp, chọn LUT mặc định; đăng nhập kho online; thời gian tự xóa; hướng dẫn cài đặt trên máy ảnh.

### 5.2 "Khách" (phiên chụp)
- Nút **Khách mới** mở phiên mới → tách ảnh từng khách, khách chỉ thấy/nhận ảnh của mình.
- Mỗi phiên có thư mục riêng; ảnh lưu trong điện thoại tại `Pictures/<TênApp>/<ngày>_Khach<số>/`.

### 5.3 Kết nối máy ảnh (phần khó nhất)
- Dùng Android **USB Host API**, giao thức **PTP** (chuẩn chung) + phần mở rộng riêng từng hãng.
- Kiến trúc: một lớp giao tiếp chung `Camera` (kết nối, nhận sự kiện "có ảnh mới", tải ảnh, lấy tên file) và **driver riêng từng hãng** (Sony trước; Canon, Nikon sau).
- Cách hiện thực driver để builder quyết định. Hai lựa chọn hợp lý:
  1. Port **libgphoto2** sang Android (NDK + libusb dùng file descriptor từ UsbManager) → có sẵn hỗ trợ rất nhiều đời máy. Giấy phép LGPL, cần liên kết động.
  2. Tự viết PTP bằng Kotlin cho từng hãng (Sony PC Remote, Canon EOS, Nikon) → nhẹ, kiểm soát tốt, nhưng mỗi hãng phải tự làm.
  Gợi ý ban đầu của Claude: ưu tiên (1).
  **Cập nhật khi lập kế hoạch (2026-12-10): chọn (2) – tự viết PTP bằng Kotlin.** Lý do: phần giao thức chạy được và kiểm thử được trên máy tính không cần thiết bị thật (người viết code không có máy ảnh), không phải biên dịch chéo NDK; mã nguồn libgphoto2 vẫn dùng làm tài liệu tham khảo mã lệnh khi thêm Canon/Nikon. Nếu spike cho thấy tự viết không ổn thì quay lại (1).
- **Bước đầu tiên bắt buộc (spike):** chứng minh trên a6400 thật: cắm cáp → bấm chụp trên máy → JPEG gốc về điện thoại, đo thời gian; kiểm tra tên file nhận được có trùng tên trên thẻ (DSC0xxxx) không.
- Mất kết nối/cáp lỏng: báo rõ trên thanh trạng thái, tự kết nối lại khi cắm lại, không mất ảnh đã nhận.

### 5.4 Phủ LUT
- Định dạng `.cube` 3D LUT (thường 33³ hoặc 65³). Thợ tự chuẩn bị/mua LUT và nhập vào app.
- Xem trước: áp LUT trên GPU (OpenGL ES) lên bản thu nhỏ → đổi LUT tức thì.
- Khi Lưu: áp LUT lên **ảnh gốc độ phân giải đầy đủ**, xuất JPEG chất lượng cao (quality ~95), **giữ EXIF** (thời gian chụp, thông số máy).
- Giữ JPEG gốc (chưa phủ màu) trong bộ nhớ riêng của app suốt phiên để đổi LUT lại được sau khi đã Lưu.
- LUT "Gốc" = không phủ màu.

### 5.5 Nút Lưu và đối chiếu RAW
- Lưu JPEG đã phủ màu vào thư viện ảnh (MediaStore).
- Ghi vào danh sách của phiên: tên file JPEG, **tên file RAW tương ứng** (cùng số, đuôi `.ARW` với Sony), thời gian chụp, LUT đã dùng.
- Nếu tên file PTP không khớp tên trên thẻ: đối chiếu theo thời gian chụp EXIF.
- Xuất danh sách ra file `.txt`/`.csv` trong thư mục phiên để khi về nhà lọc RAW.
- Ảnh không Lưu: giữ trong app đến khi đóng phiên rồi xóa (thẻ máy ảnh vẫn còn bản gốc).

### 5.6 Tạo QR cho khách
- **Google Drive** của chính người dùng (người dùng đã chọn; miễn phí 15GB, chấp nhận trên iPhone khách phải lưu từng ảnh).
- **Tải lên ngay khi bấm Lưu** (người dùng đã chọn): ảnh đã Lưu được đẩy nền vào thư mục **riêng tư** của phiên khách trên Drive trong lúc thợ tiếp tục chụp. Chấp nhận tốn 4G cho cả ảnh đã Lưu mà khách không chọn.
  - Mỗi lần "Tạo QR": tạo thư mục chia sẻ mới, đưa các ảnh đã chọn vào (sao chép/di chuyển phía server Drive, không tải lại), đặt quyền "ai có link đều xem", QR chứa link thư mục → QR hiện gần như ngay.
  - Ảnh nào chưa tải xong thì tải tiếp và hiện dần trong thư mục; app hiện tiến độ.
  - Dùng riêng nên Google Cloud project của người dùng là đủ; phải chuyển OAuth consent sang **"In production"** (ở chế độ "Testing" token hết hạn sau 7 ngày → tạo QR lỗi giữa buổi chụp). Scope `drive.file` không cần Google xét duyệt.
  - Quyền Drive tối thiểu (`drive.file` – app chỉ thấy file nó tạo).
  - Tự xóa: chạy nền mỗi ngày (WorkManager) và mỗi lần mở app, xóa các thư mục quá hạn (mặc định 7 ngày).
- Hàng đợi tải lên bền vững (sống qua khi tắt app/mất mạng), tự thử lại khi có mạng; ảnh không mất.
- Link thư mục phải khó đoán (Drive mặc định đã vậy); mỗi lần tạo QR là một thư mục riêng.

### 5.7 Vòng đời phiên khách (quyết định của Claude)
- "Khách mới" **không xóa** phiên cũ: phiên cũ vào danh sách "Khách hôm nay", mở lại được để khách chọn thêm ảnh hoặc đổi LUT.
- Ảnh gốc chưa phủ màu và ảnh không Lưu được giữ đến khi thợ bấm "Dọn" hoặc tự xóa sau 3 ngày. Ảnh đã Lưu trong thư viện ảnh không bị xóa.
- Ước tính dung lượng: ~10MB/tấm × 300 tấm/ngày ≈ 3GB, chấp nhận được. App cảnh báo khi bộ nhớ trống dưới 2GB.

### 5.8 Màn hình khách trên máy tính bảng
Cách nối (quyết định của Claude): **điện thoại phát Wi-Fi (hotspot), máy tính bảng kết nối vào và mở trang web do app trên điện thoại phục vụ** (web server nội bộ + WebSocket để cập nhật tức thì).
- Lý do: không cần router hay Internet giữa hai máy; điện thoại vẫn dùng 4G để tải lên Drive trong khi phát hotspot; **máy tính bảng nào cũng dùng được** (Android, iPad, cả máy tính bảng cũ) vì chỉ cần trình duyệt → không bắt buộc mua máy mới.
- Cách khác đã loại: Google Nearby Connections (chỉ Android, phải cài app trên máy tính bảng); dùng chung Wi-Fi quán/nhà khách (không phải nơi nào cũng có).
- Kết nối lần đầu: điện thoại hiện QR Wi-Fi và QR địa chỉ trang → máy tính bảng quét. Lần sau tự nối lại. Có mã PIN ngắn để người lạ cùng mạng không xem được.
- Máy tính bảng chạy toàn màn hình (Android: ghim màn hình; iPad: Guided Access) để khách không thoát ra.

Hành vi:
- **Chỉ ảnh thợ đã bấm Lưu mới hiện trên màn khách** (quyết định của Claude: tránh khách thấy tấm hỏng/nhắm mắt). Đổi LUT trên điện thoại → ảnh trên màn khách cập nhật theo.
- Màn khách nhận **bản xem trước đã phủ màu** (~2–3MP) để hiện nhanh; ảnh gốc vẫn tải lên Drive từ điện thoại.
- Khách chạm chọn nhiều ảnh trên máy tính bảng → bấm "Lấy ảnh" → điện thoại tạo thư mục chia sẻ → **QR hiện trên máy tính bảng**. Điện thoại cũng hiện số ảnh khách chọn để thợ biết.
- Chỉ hiện ảnh của khách hiện tại; "Khách mới" trên điện thoại làm trống màn khách.
- Màn khách giao diện lớn, chữ to, thao tác chỉ: xem, chọn, lấy ảnh.
- Mất kết nối máy tính bảng **không ảnh hưởng** việc chụp/lưu trên điện thoại; nối lại thì màn khách tự đồng bộ.
- Vẫn dùng được khi không có máy tính bảng: chế độ "Khách chọn" trên điện thoại giữ nguyên (5.1).

### 5.9 Ổn định
- Mọi ảnh nhận về được ghi ngay xuống bộ nhớ trước khi hiển thị → app crash không mất ảnh.
- Giữ màn hình sáng khi đang kết nối máy ảnh.

## 6. Kiểm thử trên máy thật (quyết định của Claude)
- Người dùng giữ máy ảnh và điện thoại; người viết code không có thiết bị → mọi bản thử là file APK cài trực tiếp, có log chi tiết và nút "Xuất log" để gửi lại.
- Spike kết nối là một app tối giản riêng để vòng thử nhanh.

## 7. Để builder tự quyết
- Phiên bản Android tối thiểu (đề xuất Android 9+), kiến trúc code, thư viện UI (đề xuất Kotlin + Jetpack Compose).
- Cách port libgphoto2 hay tự viết PTP (xem 5.3), sau khi spike.
- Chi tiết shader LUT, cách xử lý ảnh 24MP không tràn bộ nhớ (xử lý theo khối/tile).
- Kích thước bản xem trước, thứ tự tải lên, định dạng file danh sách RAW.
- Tên app.

## 8. Thứ tự làm đề xuất
1. Spike kết nối a6400 (5.3) — nếu thất bại thì quay lại bàn hướng khác trước khi làm tiếp.
2. Màn hình Chụp + LUT + Lưu (chạy offline hoàn toàn).
3. Phiên khách + chế độ Khách chọn.
4. Google Drive + QR + tự xóa.
5. Màn hình khách trên máy tính bảng (5.8).
6. Driver Canon/Nikon khi có máy thử.
