# Tiến độ TetherLUT

Cập nhật: 31/12/2026 · Nhánh: `claude/keen-tesla-omdj86` (tách từ `claude/hoan-thien-giao-dien`)

## Đã xong

- **Bản 1–8**: kết nối máy ảnh, LUT, buổi khách, ghép ảnh, logo, làm đẹp AI, Drive + QR, màn khách trên tablet.
- **Bản 9 – video ngắn 9:16**: đủ 6 phần, đã sửa các lỗi review cuối (commit `e9c9df0`).
- **Phần cuối còn dở**: Android 9 (API 28) chưa xin quyền ghi bộ nhớ khi bấm "Tạo video" nên video không lưu được. Đã thêm bước xin quyền (`01ea72d`).
- **Build trên GitHub**: mỗi lần đẩy lên nhánh `feat/**` hoặc `claude/**`, GitHub tự chạy test và tạo APK.
- **Giao diện (mục 1–5)** (`6f78862`):
  1. Nền tối #000–#121212, chữ trắng / xám nhạt.
  2. Nút icon + 1–2 chữ ở màn Buổi, Khách, Cài đặt.
  3. Thanh icon dưới: Chụp, Ảnh, Khách, Gửi, Cài đặt.
  4. Một màu nhấn xanh #2D8CFF cho nút chính, icon đang chọn; góc bo tròn.
  5. Công tắc "Chế độ ngoài nắng" (Cài đặt, hoặc icon mặt trời ở màn Khách): tương phản cao, chữ và icon to hơn ~15%.
  - Thêm màn **Ảnh**: lưới ảnh lớn, lọc Tất cả / Đã Lưu / Chưa Lưu / Cần xem, nhấn giữ để xem to.
- **Mục 6 – thanh trạng thái trên cùng** (luôn hiện ở 5 màn chính):
  - Máy ảnh: tên máy / đang nhận % / chưa cắm / lỗi. Chạm để xem cách cắm OTG.
  - Số ảnh chưa Lưu của buổi đang mở.
  - Mạng: Wi-Fi, 4G, mạng yếu, mất mạng.
  - Drive: chờ tải, đang tải, dừng, lỗi, xong (ẩn khi chưa đăng nhập Drive).
  - Rút cáp giữa buổi: dòng đỏ "Mất kết nối máy ảnh" với nút Cách cắm và Thử lại; bấm "Đã rút có chủ ý" để ẩn.
- **Mục 7 – khu Chụp**: thay bằng màn Chụp mới, xem Đợt 2.
- **Mục 8 – màu cho ảnh tiếp theo**: gộp vào "Ảnh sau", xem Đợt 2.
- **Mục 9 – lọc nhanh Giữ/Bỏ** (tab Ảnh):
  - Mỗi ô ảnh có hai nút tròn: dấu X (Bỏ) và ngón cái (Giữ). Bấm lại nút đang sáng để bỏ đánh dấu.
  - Ảnh đã Bỏ mờ đi, biến khỏi Tất cả / Đã Lưu / Chưa Lưu / Cần xem, nằm riêng ở mục "Đã bỏ".
  - Chạm giữ một ảnh: xem to với ba nút Bỏ / Giữ / Sửa.
  - Khách (màn chọn ảnh, QR, tablet) chỉ thấy ảnh đã Lưu và không bị Bỏ.
- **Mục 10 – Gửi cho khách một chạm** (tab Gửi):
  - Mở ra là đã chọn sẵn mọi ảnh đã Lưu; bỏ chọn ảnh nào thì chạm ảnh đó.
  - Nút to "Tạo QR (n ảnh)": tạo thư mục Drive và hiện QR.
  - Nút Zalo và Gửi gần: gửi thẳng file gốc qua Zalo hoặc bảng chia sẻ của Android (có Quick Share), không cần Drive.
  - Màn QR: thanh tiến độ "Đã có 5/8 ảnh", số ngày còn lại trước khi link tự xóa, nút Zalo (gửi link), Copy link, Khác.
- **Mục 11 – SĐT khách và hàng đợi khi mất mạng**:
  - Tab Gửi có dòng "SĐT/Zalo khách": Thêm / Sửa số, nút "Chat Zalo" mở khung chat với khách để gửi lại sau. Số chỉ lưu trong máy.
  - Màn QR: có số khách thì thêm nút "Nhắn link cho 0912 345 678" (mở tin nhắn SMS có sẵn link).
  - Hàng đợi tải Drive vẫn nằm trong máy khi mất mạng; có mạng lại thì tự tải tiếp, kể cả khi app đã tắt.
- **Mục 12 – Logo và khung cắt ở tab Gửi**:
  - Đã chọn tệp logo thì có nút "Logo: bật/tắt" và 4 góc (trên trái, trên phải, dưới trái, dưới phải). Đủ 9 vị trí vẫn ở Cài đặt → Logo.
  - Khung cắt Gốc / 4:5 / 9:16, cắt giữa ảnh. Ảnh ngang thì cắt 5:4 / 16:9 để không mất quá nửa ảnh. Logo in vào góc của ảnh đã cắt.
  - Đổi lựa chọn thì ảnh đã lưu hiện "Chưa lưu" để lưu lại theo kiểu mới. Ảnh ghép không bị cắt.
- **Mục 13 – Màn khách trên tablet**:
  - Đầu trang ghi "Ảnh của bạn" và cách chọn; chỉ hiện ảnh đã Lưu, không bị Bỏ của buổi đang mở.
  - Nút "Lấy n ảnh" to (cao 88px), nút "Chọn hết / Bỏ hết", dòng "Đã chọn 3/12 ảnh".
  - Không ai chạm 45 giây thì tự chiếu ảnh lớn (5 giây một ảnh, chuyển mờ dần); chạm bất kỳ đâu là về lưới.
  - Điện thoại: thẻ "Bước 4: Ghim màn hình trên tablet" có cách làm cho Android và iPad; trang PIN trên tablet cũng nhắc.
- **Mục 14 – Cài đặt chia nhóm có icon**:
  - Mỗi nhóm là một thẻ có icon, tên và dòng mô tả; chạm để mở hoặc gập: Giao diện, Máy ảnh, Màu (LUT), Gửi ảnh, Logo, AI, Bộ nhớ máy, Nhật ký lỗi.
  - Máy ảnh gồm tách cảnh và cách nối Sony / Canon / Nikon; Gửi ảnh là Drive và số ngày tự xóa; Logo thêm chọn khung cắt.
  - Nhật ký lỗi: nút gửi log đặt đầu, kiểm tra video, số phiên bản ở cuối trang.
- **Icon cho các màn còn lại**:
  - Chỉnh ảnh: màn Sửa mới, xem Đợt 3.
  - Ghép ảnh, Video ngắn, Tablet: các nút chính có icon đứng trước chữ ngắn.
- **Làm đẹp tự nhiên (sửa theo phản hồi 13/12)**:
  - Da: làm mịn giữ lại vân da và lỗ chân lông (60 % chi tiết nhỏ), chỉ làm đều vết loang lớn; vẫn chỉ trên vùng da.
  - Mặt: lực tối đa nhẹ hơn (mắt 11 % thay 18 %, gọn mặt 4 % thay 6 %, cằm 3,5 %, mũi 2 %); nền cạnh má vẫn thẳng.
  - Dáng: gọn người 3 %, eo 3,5 %, tay 4,5 % (cũ 4/5/6 %); chỉ dời người, nền giữ thẳng.
  - Áo: là áo giữ sợi vải, lực 0,6 thay 0,7.
  - Cọ đẩy: hết lỗi đẩy đầu ra nền thì đầu bị nền đè mất; mỗi nét dời tối đa nửa vòng cọ (cũ 0,8), cọ to nhất 48 dp.
  - Xóa vật thể: vùng vá nở thêm vài điểm ảnh để không sót viền mờ quanh vật; gợi ý dùng AI cho vật lớn.
- **Combo (bộ chỉnh lưu sẵn)**:
  - Màn sửa ảnh có hàng Combo trên các tab: chạm một combo là áp cho ảnh (LUT + mọi thanh chung), vẫn kéo thanh chỉnh tay tiếp được; hoàn tác được.
  - "Lưu combo" lưu đúng chỉnh đang thấy trên ảnh; giữ lâu một combo để chia sẻ hoặc xóa. Phần nào vào combo: xem Đợt 8.
  - Sửa → Combo → "Cho ảnh sau": ảnh mới về tự có chỉnh như ảnh đang sửa, ảnh đã chụp không đổi (xem Đợt 2).
  - "Công thức" cũ đổi tên thành "Combo cả buổi" (áp cho mọi ảnh của buổi), dùng chung kho combo.
- **Chấm mụn**: Làm đẹp → Công cụ → Chấm mụn. Chạm lên nốt mụn hoặc vết thâm, nhấc tay là vá ngay bằng bộ vá của Xóa vật thể (vùng nhỏ nên nhanh và tự nhiên). Vào công cụ là cọ tự nhỏ lại, thoát ra thì trả cỡ cọ cũ.
- **Cắt và xoay thẳng**: tab Cắt ở màn sửa ảnh (chỉ khi sửa một ảnh). Chọn tỉ lệ (Tự do, Gốc, 1:1, 4:5, 3:2, 2:3, 16:9, 9:16), kéo trong khung để dời, kéo góc để đổi cỡ, thanh Xoay thẳng ±15°. Ảnh lưu, ảnh thu nhỏ, ghép, video và gửi khách đều theo khung đã cắt; khung cắt 4:5/9:16 lúc Lưu (Cài đặt logo) cắt tiếp từ ảnh đã cắt. Xem trước ở các tab khác vẫn hiện cả ảnh, có nhãn "Đã cắt".
- **Mẫu video**: 16 mẫu có sẵn và mẫu tự tạo (xem Đợt 4). "Quản lý mẫu" để tạo, sửa, sao chép, xoá, nhập và xuất gói mẫu (.zip). Mỗi ô có thời lượng, chuyển động, chuyển cảnh, chữ và ảnh PNG phủ riêng; cả mẫu có nhạc MP3/M4A, khung PNG, đoạn mở đầu và kết thúc MP4 tối đa 5 giây. Dựng xong có nút "Mở trong CapCut". Mẫu của CapCut không nhập được vào app.
- **HSL chỉnh từng màu**: tab Chỉnh, mục "Từng màu" với 8 chấm màu (Đỏ, Cam, Vàng, Xanh lá, Xanh ngọc, Xanh dương, Tím, Hồng). Mỗi màu có Sắc độ (xoay màu tối đa 30°), Bão hòa và Độ sáng. Các dải màu chuyển mềm sang nhau, màu xám và trắng không bị ảnh hưởng. Chấm có dấu trắng là màu đã chỉnh; "Đặt lại HSL" bỏ hết trong một bước hoàn tác. Lưu vào combo và áp cho cả cảnh như các thanh khác.
- **Trắng răng, sáng mắt**: thẻ Làm đẹp → mục Mặt, chỉnh chung hoặc riêng từng mặt. Trắng răng chỉ tác động trong viền môi trong và chỉ lên điểm sáng không đỏ (răng), nên môi, lợi và khoảng tối trong miệng giữ nguyên: bớt vàng, bớt bão hòa, sáng nhẹ. Sáng mắt: lòng trắng sáng hơn, bớt tia đỏ; mống mắt đậm màu và trong hơn. Mặt nạ vẽ từ điểm mốc khuôn mặt, đi theo các phép bóp mặt.
- **Rõ nét, Khử mờ**: thẻ Thêm → "Chi tiết". Rõ nét (−100..100) tăng hoặc giảm tương phản vùng so với độ sáng trung bình xung quanh, mạnh ở vùng trung tính, nhẹ ở vùng rất sáng và rất tối để không cháy. Khử mờ dương lấy đi lớp sương theo kênh tối (dark channel), nền trắng giữ trắng; âm phủ một lớp sương xám nhẹ. Hai thanh này không bị nhóm hiệu ứng sẵn xóa đi.
- **Chỉnh theo vùng**: tab Chỉnh → "Theo vùng". Thêm tối đa 4 vùng, mỗi vùng là vùng tròn (elip, có viền mềm) hoặc vùng dải (chuyển dần từ chấm A tới chấm B). Mỗi vùng có Phơi sáng, Tương phản, Bão hòa, Nhiệt độ và công tắc "Chỉnh phía ngoài". Kéo chấm giữa để dời, chấm viền hoặc hai chấm đầu dải để đổi cỡ; ảnh xem trước đổi ngay khi kéo, thả tay mới ghi lịch sử (hoàn tác được). Vùng tự đặt là của riêng tấm ảnh, không bị "Áp cho cả cảnh" hay combo xóa; thêm hình và màu ở Đợt 8; khung cắt cũng được giữ khi áp cho cả cảnh.

- **Đợt 1, làm đẹp hết nhòe** (24/12/2026, thiết kế: `docs/superpowers/specs/2026-12-24-lam-dep-het-nhoe-design.md`):
  - Bóp mặt, kéo dáng, cọ đẩy lấy mẫu ảnh bằng Catmull-Rom thay cho bilinear.
  - Kéo gọn người: nền sát người giãn nhẹ trong dải 3 % cạnh ảnh, không còn vệt nhòe ở mép.
  - Viền người bám theo mép thật trong ảnh; lưới mặt nạ 1024 thay cho 512.
  - Mịn da, là áo làm đều vết loang nhưng giữ vân da, sợi vải.
  - Xóa vật: vùng vá lấy lại vân từ nền thật.
  - Ảnh to ở màn Chụp và khung xem to ở màn Ảnh dựng ở 1600 px, thấy trọn ảnh dọc.

- **Đợt 2, màn Chụp mới** (24/12/2026, thiết kế: `docs/superpowers/specs/2026-12-24-man-chup-moi-design.md`):
  - Mở buổi là vào màn Chụp, vừa một màn hình, không phải cuộn: ảnh to, dải ảnh, dải màu, "Ảnh sau", Sửa / LƯU / Gửi.
  - Dải màu xem thử ngay trên ảnh đang xem. Giữ nút so sánh để xem ảnh gốc. Bỏ / Giữ ngay trên ảnh.
  - "Ảnh sau": Như ảnh này (mặc định), Combo, Gốc, và ổ khóa. Không mang theo cắt, đẩy, xóa vật, vùng cục bộ, chỉnh riêng từng mặt.
  - Nút ⋮: Cả buổi (cảnh, ảnh ghép, video, link đã gửi), Nhập ảnh, Màu này cho cả buổi, Ghép ảnh, Video, Màn khách.
  - Xoay ngang (tablet hoặc điện thoại): dải ảnh bên trái, ảnh ở giữa, bảng màu và nút bên phải.
  - Thanh trạng thái gọn lại: mạng và Drive chỉ hiện icon khi đang ổn, có vấn đề mới hiện chữ.
  - Test dựng giao diện trên 8 cỡ màn hình (`ShootLayoutTest`), chạy cùng các test khác.

- **Đợt 3, màn Sửa mới và AI xóa vật to** (24/12/2026, thiết kế: `docs/superpowers/specs/2026-12-24-man-sua-moi-va-lama-design.md`):
  - Màn Sửa: ảnh to, mỗi lúc một thanh kéo, đổi mục bằng icon. Sáu thẻ dưới: Combo, Màu, Chỉnh, Làm đẹp, Cắt, Thêm.
  - Nút "Trước / Sau" trên ảnh: giữ để xem ảnh gốc, chạm nhanh thì giữ ảnh gốc tới lần chạm sau. Ẩn cả chấm mụn và vật đã xóa.
  - Chọn từng mặt hoặc từng người bằng viên ở góc trên trái ảnh. Chấm mụn nằm ngay trong mục Mặt.
  - Hiệu ứng và AI (Gemini) gộp vào thẻ Thêm. Áp cho cả cảnh nằm trong thẻ Combo.
  - Xoay ngang: ảnh bên trái, bảng chỉnh bên phải.
  - Xóa vật to dùng AI (LaMa) chạy trên máy, không cần mạng, không gửi ảnh đi. Máy thiếu RAM thì tự dùng cách cũ và báo.
  - APK nặng thêm khoảng 100 MB vì kèm mô hình.

- **Đợt 4, mẫu video có khung và nhạc, hướng dẫn Drive và Gemini** (24/12/2026, thiết kế: `docs/superpowers/specs/2026-12-24-video-drive-gemini-design.md`):
  - 16 mẫu, ba nhóm: Nhẹ nhàng, Sôi động, Dịp đặc biệt. Thẻ mẫu có hình vẽ bằng chính ảnh đang chọn.
  - Khung vẽ sẵn: viền trắng, Polaroid, cuộn phim, điện ảnh, viền vàng, VHS, Tết, Giáng sinh, tiệc. Chữ có chuyển động, sửa được ngay ở màn Video.
  - Tám bài nhạc do app tự tạo, không vướng bản quyền, ảnh đổi đúng phách. Nhạc của bạn: app dò nhịp rồi khớp ảnh theo.
  - Xem trước có nhạc. Nút Xem trước và Tạo video luôn nằm ở đáy màn hình.
  - Drive: sáu bước, mỗi bước có nút mở đúng trang; bấm Publish app thay cho Test users.
  - Gemini: tách nút Thử gợi ý màu (miễn phí) và Thử sửa ảnh (phải bật thanh toán).

- **Sau Đợt 4** (31/12/2026):
  - Làm đẹp → Mặt và Da & áo có thêm "Đều màu": má ửng đỏ, vết thâm đỏ, chỗ vàng được đưa về màu da xung quanh; vân da giữ nguyên, môi, mắt và nền không đổi. Chỉnh chung hoặc riêng từng mặt.
  - Thông báo "xong" của video thứ nhất luôn hiện, kể cả khi video thứ hai bắt đầu ngay sau đó.
  - Nhận được mặt khách đứng xa: mặt cao từ khoảng 2% cạnh ngắn của ảnh (72 px trên ảnh 4000 px). Người đó cũng có mặt nạ da và dáng riêng, đo trên ảnh phóng to. Người qua đường phía sau (mặt dưới 1/4 mặt lớn nhất) thì bỏ qua. Ảnh cũ từng báo không thấy mặt sẽ tự phân tích lại khi mở.
  - Thư viện LUT có thêm nhóm "Thiên nhiên" 10 kiểu: Rừng xanh, Biển trong, Trời xanh, Hoàng hôn, Bình minh, Sương núi, Mùa thu, Đồng lúa, Đồng hoa, Trời sao. Màu da giữ tông.

- **Đợt 5, hai điện thoại** (31/12/2026):
  - Chụp → ⋮ → Hai điện thoại. Máy đặt trên tripod chọn "Máy quay", máy cầm tay chọn "Máy điều khiển" rồi quét QR (hoặc gõ địa chỉ và mã).
  - Máy cầm tay: xem khung hình trực tiếp, chạm để lấy nét, zoom, đổi camera trước/sau, đèn, lưới 1/3, hẹn giờ 3 hoặc 10 giây, chụp, quay, dừng. Máy quay kêu bíp khi đếm.
  - Ảnh vừa chụp hiện ngay ở máy cầm tay, chụm hai ngón để soi nét, "Lưu về máy này" để lấy bản gốc. Clip cũng vậy.
  - Ảnh vào buổi đang mở của máy quay (tự gắn combo như ảnh từ máy ảnh), bản gốc có thêm ở Thư viện `Pictures/TetherLUT/Ảnh gốc`. Clip ở `Movies/TetherLUT`.
  - Mất mạng thì tự nối lại, đang quay vẫn quay tiếp, ảnh chụp lúc mất mạng được báo lại.
  - Hai máy nói chuyện thẳng qua Wi-Fi hoặc điểm phát sóng, dữ liệu mã hóa bằng mã ghép. Không cần Internet.
  - App xin thêm quyền Camera và Micro (chỉ hỏi khi vào màn này). Máy quay phải mở app và sáng màn hình; có nút làm tối để đỡ pin.

- **Đợt 6, máy ảnh Sony từ xa** (31/12/2026):
  - Chụp → ⋮ → Hai điện thoại → "Máy ảnh Sony": điện thoại này cắm cáp OTG vào máy ảnh, máy cầm tay chọn "Máy điều khiển" và quét QR như Đợt 5. Chỉ có một điện thoại thì xem khung hình và bấm ngay trên máy cắm cáp.
  - Máy cầm tay: xem khung hình của máy ảnh, hẹn giờ, chụp, quay, dừng; nút xoay khung hình khi máy ảnh dựng dọc; hiện pin máy ảnh.
  - Ảnh vào buổi đang mở như khi chụp cắm cáp (tự gắn combo), hiện ngay ở máy cầm tay, kể cả khi bấm nút trên thân máy ảnh.
  - Clip nằm trong thẻ máy ảnh, không chép qua cáp được. Máy cầm tay chỉ hiện ảnh đại diện và độ dài.
  - Chạm khung hình là bảo máy ảnh lấy nét ở vùng nét đang đặt trên máy, không phải đúng chỗ chạm.
  - Menu máy ảnh: USB Connection = PC Remote; Still Img. Save Dest. = PC+Camera; RAW+J PC Save Img = JPEG Only; USB Power Supply = Off (đỡ hao pin điện thoại).
  - Sửa lỗi của Đợt 5: khoảng 0,6% mã QR ghép không quét được; rớt mạng xong máy quay có thể mở cổng khác nên máy cầm tay không nối lại được.
  - Lệnh làm theo mã nguồn libgphoto2 và mới thử với máy ảnh giả. Riêng lệnh quay phim trên a6400 chưa có nguồn nào xác nhận.

- **Thêm a6600, Canon EOS và Nikon** (31/12/2026):
  - Màn "Máy ảnh Sony" đổi tên thành "Máy ảnh rời". a6600 dùng cùng menu và cùng lệnh với a6400.
  - Canon EOS và Nikon: xem khung hình, lấy nét, chụp, quay, dừng như Sony. Bị từ chối thì app hiện lý do (bánh xe chưa ở chế độ quay, thiếu thẻ).
  - Cả ba mới thử với máy ảnh giả viết theo libgphoto2, chưa chạy trên thân máy thật.

- **Đợt 7, phim từ clip** (31/12/2026):
  - Mở bằng Chụp → ⋮ → "Phim từ clip", hoặc nút "Phim" ở màn Ảnh. Nhập clip từ Thư viện hoặc Thẻ nhớ (đầu đọc thẻ cắm vào điện thoại).
  - Cắt ghép: kéo hai đầu, tách đôi, bỏ trước, bỏ sau, đổi thứ tự, tắt tiếng, xóa, hoàn tác. Tốc độ 0,25x đến 2x.
  - Màu, Chỉnh, Combo: dùng chung LUT và combo với ảnh, áp cho cả phim. Có Trước / Sau và phát thử.
  - Nhạc: bài có sẵn hoặc tệp của bạn, chỉnh độ to nhạc và tiếng clip; nhạc ngắn thì tự phát lại, cuối phim nhỏ dần.
  - Khung 9:16, 4:5, 1:1, 16:9; "Đầy khung" (kéo để giữ người trong hình) hoặc "Nền mờ"; in logo.
  - Xuất MP4 H.264, cạnh ngắn 1080, 30 hình/giây, 12 Mbps. Xong thì gửi khách bằng QR như video từ ảnh.
  - Giới hạn: tối đa 60 đoạn và 5 phút; thon mặt, thon dáng, xóa phông, bloom, rõ nét không áp cho video; clip HDR không phát thử được; app chỉ nhớ đường dẫn clip, xóa clip gốc hoặc rút thẻ thì không tạo được nữa.
  - Đã chạy thử phần tiếng bằng Media3 thật và phần hình (shader) bằng WebGL. Giải mã, mã hóa video trên điện thoại thật thì chưa.

- **Làm đẹp cho video** (31/12/2026):
  - Phim từ clip → Chỉnh → Làm đẹp: Mịn da, Đều màu, Trắng da, Trắng răng, Sáng mắt. Cùng thang số và cùng shader với ảnh, combo của ảnh dùng được luôn (thon mặt, thon dáng trong combo thì bỏ qua và có ghi rõ).
  - Mặt được đo ở từng khung hình; vùng da tách vài khung một lần, viền lấy theo màu của từng khung nên bám người đang chuyển động. Mắt, mày, môi, tóc, nền không bị làm mịn. Đổi cảnh thì đo lại từ đầu.
  - Hình đứng: dừng tay khoảng nửa giây thì hiện bản đã làm đẹp. Phát thử: mặt nạ đo trên luồng riêng nên có thể trễ hơn hình một chút. Video tạo ra thì khung nào cũng đo xong mới vẽ.
  - Giới hạn: áp cho mọi người trong khung; tạo video lâu hơn hẳn (chưa đo trên điện thoại); mặt rất nhỏ hoặc nghiêng hẳn thì chỉ mịn theo vùng da, không có trắng răng, sáng mắt; vật màu giống da nằm sát người có thể bị dính.
  - Đã kiểm: mặt nạ trên chuỗi khung giả lập, shader bằng WebGL với hình vẽ. Chưa chạy trên điện thoại thật.

- **Đợt 8, combo đủ, vùng, LUT, đăng mạng xã hội** (31/12/2026):
  - **Combo**: lưu thêm vùng chỉnh, chỉnh riêng từng mặt từng người và khung cắt. Hộp Lưu combo có ô chọn từng phần; khung cắt để tắt sẵn. Chưa vào combo được: cọ đẩy, cọ phục hồi, chấm mụn, xóa vật, vì chúng nằm đúng vào điểm ảnh của một tấm.
  - **Chia sẻ combo**: xuất một tệp gồm thông số và LUT đi kèm, người nhận mở bằng TetherLUT hoặc bấm Nhập combo. LUT trùng nội dung thì không nhập hai lần.
  - **Sửa lỗi**: sửa vùng trên ảnh đã lưu mà không báo cần lưu lại.
  - **Chỉnh theo vùng**: sáu loại (tròn, dải, chữ nhật, thoi, dải giữa, tự vẽ); xoay được; thêm Lục/Hồng, Sắc độ, Phủ màu. Tự vẽ có tô, khoanh vùng, tẩy. Tối đa 4 vùng mỗi ảnh, 80 nét mỗi vùng. Không áp cho video.
  - **28 LUT kiểu Fuji, Leica, Canon** chia nhóm Thiên nhiên, Chân dung nữ, Chân dung nam, Phố, Đêm trong nhà, Đồ ăn tiệc cưới, Đen trắng. Tự làm theo mô tả công khai của hãng, không phải LUT chính hãng.
  - **Thêm LUT**: hướng dẫn trong app (thẻ Màu → Thêm LUT → Lấy LUT ở đâu?); mở thẳng tệp .cube, .zip từ trình duyệt, Zalo, app Tệp.
  - **Bắt chước màu từ ảnh mẫu** làm lại: khớp độ sáng, ám màu theo vùng tối giữa sáng và từng dải màu, giữ màu da. Sai số trung bình với cặp ảnh khác cảnh 6,5 thay vì 17,2 của cách cũ.
  - **Đăng**: nút Đăng ở màn Sửa, màn Gửi, màn Video và Phim; mở Facebook, Instagram, TikTok, Zalo, Threads, Messenger, YouTube với tệp có sẵn, chú thích chép sẵn để dán. App không đăng thay, không giữ tài khoản.
  - **Tiếng của clip tua nhanh, quay chậm** được giữ và giữ đúng cao độ.
  - Đã kiểm: shader vùng bằng WebGL2, lệch tối đa 1/255 so với CPU; tiếng chạy qua Transformer thật trong test. Chưa chạy trên điện thoại thật.

## Thanh dưới mở đâu

| Nút | Mở |
|---|---|
| Chụp | Màn Chụp của buổi đang mở |
| Ảnh | Lưới ảnh của buổi đang mở |
| Khách | Danh sách buổi (mỗi buổi là một khách) |
| Gửi | Chọn ảnh gửi khách → QR |
| Cài đặt | Cài đặt |

Thanh ẩn ở màn con (chỉnh ảnh, ghép, video, tablet, thư viện LUT, mẫu ghép).

## Còn lại (theo thứ tự)

Đã xong Đợt 1 đến 8. Còn chờ thử trên điện thoại và máy ảnh thật (mục Cách thử bên dưới). Chưa có việc nào khác để dành.

## Lấy APK

1. Mở repo trên GitHub → tab **Actions** → workflow **Build APK**.
2. Chọn lần chạy mới nhất của nhánh `claude/keen-tesla-omdj86` (dấu tích xanh).
3. Kéo xuống **Artifacts** → tải `TetherLUT-apk` (file zip, trong có `TetherLUT-<mã>.apk`). Giữ 14 ngày.
4. Cài lên điện thoại (cho phép cài từ nguồn ngoài). Bản này ký bằng cùng khóa debug nên cài đè bản cũ được.

## Cách thử

### Đợt 8
- [ ] Vẽ một vùng, chỉnh màu, Lưu combo, áp cho ảnh khác: vùng có sang không, nằm đúng chỗ không.
- [ ] Chia sẻ combo qua Zalo sang máy thứ hai có TetherLUT, mở tệp: combo và LUT đi kèm có đủ không.
- [ ] Màn Sửa → nút Đăng → lần lượt Facebook, Instagram, TikTok: app nào mở ra có sẵn ảnh, app nào không. Dán chú thích.
- [ ] Đăng một video từ Phim từ clip lên TikTok và YouTube.
- [ ] Tải một tệp .cube bằng Chrome, bấm mở: có TetherLUT trong danh sách không.
- [ ] Clip 2x và 0,5x: nghe có tiếng, giọng không bị méo cao thấp.
- [ ] LUT Chân dung nữ, Chân dung nam trên ảnh người thật: ghi lại LUT nào da bị vàng hay hồng quá.
- [ ] Cài đặt → tự kiểm GPU: hai dòng "chỉnh theo vùng" đều đạt.

### Làm đẹp cho video
- [ ] Clip có người nói, quay đầu, đưa tay lên mặt. Chỉnh → Làm đẹp → Mịn da 40, tạo video: da có nhấp nháy không, viền tóc và tay có quầng không, vân da còn không.
- [ ] Cùng clip, tạo một lần tắt và một lần bật làm đẹp: ghi lại độ dài clip và thời gian tạo của từng lần.
- [ ] Phát thử lúc bật làm đẹp: hình có khựng không, máy có nóng không.
- [ ] Clip cảnh không có người: ghi "Khung này không thấy da hay mặt người", hình không đổi.
- [ ] Kéo Mịn da lên 100: ghi lại mức nào bắt đầu thấy giả.

### Phim từ clip (Đợt 7)
- [ ] Thêm 3 clip từ Thư viện, trong đó có một clip của máy ảnh (XAVC S) chép qua đầu đọc thẻ: hiện đủ hình nhỏ và độ dài.
- [ ] Bấm phát thử: hình mượt không, tiếng có khớp không, màu lúc phát có giống lúc dừng không.
- [ ] Kéo hai đầu, tách đôi, đổi thứ tự, hoàn tác.
- [ ] Chọn một LUT, giữ Trước / Sau để so.
- [ ] Thêm nhạc có sẵn, để tiếng clip 50%, bật logo, bấm TẠO: ghi lại mất bao lâu, xem lại trong Thư viện `Movies/TetherLUT`.
- [ ] Đang tạo thì tắt màn hình: vẫn chạy tiếp, xong có thông báo.
- [ ] Thử một clip 4K và một clip 100 hình/giây để 0,25x. Lỗi thì gửi log (Cài đặt).
- [ ] Gửi khách bằng QR, khách mở được trên iPhone.

### Canon, Nikon, a6600
- [ ] Tắt Wi-Fi và Bluetooth trên máy ảnh, cắm cáp OTG, vào "Máy ảnh rời": khung hình hiện, chụp được, ảnh vào buổi.
- [ ] Gạt máy sang chế độ quay rồi bấm quay, dừng. Báo lỗi gì thì chụp màn hình lại.

### Máy ảnh Sony từ xa (Đợt 6)
- [ ] Đặt menu máy ảnh như trên, cắm cáp OTG, vào "Máy ảnh Sony": khung hình hiện trong vài giây. Ghi lại hình có mượt không.
- [ ] Máy cầm tay quét QR: thấy cùng khung hình. Máy ảnh dựng dọc thì bấm nút xoay.
- [ ] Hẹn giờ 3 giây rồi chụp: máy ảnh chụp đúng một tấm, ảnh hiện ở máy cầm tay và trong buổi (có combo).
- [ ] Che ống kính hoặc để vật quá gần cho máy không lấy được nét rồi chụp: app báo, bấm lại được, máy ảnh không chụp liên tục.
- [ ] Đổi sang Video, bấm quay, chờ 10 giây, dừng: máy ảnh quay và dừng theo, clip có trong thẻ. Không quay được thì gửi log (Cài đặt).
- [ ] Bấm nút chụp trên thân máy ảnh khi đang mở màn này: ảnh cũng hiện ở máy cầm tay.
- [ ] Đang quay thì rút cáp, cắm lại: app báo rồi nối lại được.
- [ ] Rời màn này: máy ảnh dùng tay bình thường (vặn bánh xe, đổi khẩu, tốc), màn Chụp vẫn nhận ảnh.

### Hai điện thoại (Đợt 5)
- [ ] Bật Điểm phát sóng trên một máy, máy kia nối vào. Máy quay hiện QR, máy điều khiển quét là vào. Thử đổi: máy kia phát sóng.
- [ ] Khung hình ở máy cầm tay: ghi lại trễ khoảng bao nhiêu giây, đi xa bao nhiêu mét thì giật.
- [ ] Hẹn giờ 3 giây rồi chụp: máy quay kêu bíp, ảnh hiện ở góc trái máy cầm tay. Ảnh lưu ra đúng khung đã thấy, không bị xoay ngang.
- [ ] Chạm vào mặt mình trên khung hình: máy quay lấy nét đúng chỗ đó. Thử cả camera trước, cả khi máy nằm ngang.
- [ ] Đổi sang Video, quay 30 giây, dừng: clip có hình, có tiếng, nằm trong Thư viện máy quay. Bấm Lưu về máy này: xem được ở máy cầm tay.
- [ ] Đang quay thì tắt Wi-Fi máy cầm tay rồi bật lại: tự nối lại, đồng hồ quay vẫn chạy, dừng được.
- [ ] Máy quay bấm nút mặt trăng: màn hình đen, vẫn chụp quay được. Quay 10 phút: ghi lại máy có nóng không, hao bao nhiêu pin.

### Khách đứng xa, LUT thiên nhiên
- [ ] Mở ảnh khách đứng xa mà trước đây báo không thấy mặt: chờ 1-3 giây, mục Mặt hiện khuôn mặt để chỉnh.
- [ ] Kéo Mịn da, Đều màu trên ảnh đó: chỉ da khách đổi, nền và áo giữ nguyên.
- [ ] Ảnh có khách đứng gần và người qua đường phía sau: chỉ khách được làm đẹp.
- [ ] Sửa ảnh → Màu → LUT → nhóm Thiên nhiên có 10 kiểu; LUT riêng đã nhập trước đây vẫn còn.

### Giao diện
- [ ] Mở app: nền đen, nút chính màu xanh, không còn màn trắng.
- [ ] Thanh dưới có 5 icon; bấm từng cái, icon đang chọn sáng xanh.
- [ ] Chưa mở buổi nào: bấm Chụp/Ảnh/Gửi → về màn Khách (không lỗi).
- [ ] Màn Ảnh: đổi bộ lọc, số trên chip đúng; nhấn giữ ảnh → xem to; chạm → chỉnh ảnh.
- [ ] Bật "Chế độ ngoài nắng": chữ, icon to hơn, tương phản rõ; tắt app mở lại vẫn giữ.
- [ ] Android 15 (S24): thanh dưới không bị thanh điều hướng hệ thống che.

### Thanh trạng thái (mục 6)
- [ ] Chưa cắm máy: ô máy ảnh ghi "Chưa cắm", không có dòng đỏ.
- [ ] Cắm máy qua OTG: ô đổi thành tên máy, màu xanh lá; chụp thì hiện "Đang nhận %".
- [ ] Rút cáp: hiện dòng đỏ "Mất kết nối máy ảnh"; Cách cắm mở hướng dẫn; cắm lại thì dòng đỏ tự mất.
- [ ] Số "chưa lưu" giảm khi bấm Lưu ảnh.
- [ ] Tắt Wi-Fi để dùng 4G: ô mạng ghi "4G". Bật chế độ máy bay: "Mất mạng", ô Drive chuyển "Drive dừng".

### Đều màu da và thông báo video (sau Đợt 4)
- [ ] Ảnh có má ửng đỏ hoặc vết thâm: Làm đẹp → Mặt → Đều màu, kéo 50 rồi 100. Vết đỏ nhạt đi, lỗ chân lông còn, môi không nhạt theo.
- [ ] Người trang điểm má hồng: ghi lại kéo tới mức nào thì mất má hồng.
- [ ] Dựng một video, xong thì dựng ngay video thứ hai: thông báo "xong" của video đầu vẫn hiện.

### Mẫu video, Drive và Gemini (Đợt 4)
- [ ] Video → chọn 8 ảnh → mẫu Tết sum vầy: thẻ mẫu hiện ảnh của khách. Sửa chữ, bấm Xem trước: có nhạc, ảnh đổi đúng nhịp.
- [ ] Bấm Tạo video: khung, chữ, nhạc giống bản xem trước. Ghi lại mất bao lâu.
- [ ] Dựng thử một mẫu có chớp sáng (Chớp nhịp) và một mẫu VHS: không có vệt lạ, không sai màu.
- [ ] Nghe thử cả tám bài. Ghi lại bài nào nghe chán để thay.
- [ ] Nạp một bài MP3 có trống rõ: app báo số nhịp, ảnh đổi theo trống. Bài không có trống: app báo không thấy nhịp, video vẫn dựng được.
- [ ] Đang nghe thử thì có cuộc gọi hoặc rời màn hình: nhạc dừng.
- [ ] Gói mẫu .zip xuất từ bản cũ: nhập vào vẫn dùng được.
- [ ] Cài đặt → Gửi ảnh: làm sáu bước, nút nào cũng mở đúng trang. Ghi lại nút Publish app bấm được hay bị xám.
- [ ] Cài đặt → AI: Thử gợi ý màu báo được; Thử sửa ảnh báo rõ khi chưa bật thanh toán.

### Màn Sửa mới và AI xóa vật to (Đợt 3)
- [ ] Sửa một ảnh: đổi đủ sáu thẻ, thẻ nào cũng thấy ảnh to và chỉ một thanh kéo.
- [ ] Làm đẹp → Mặt: chạm Thon mặt, kéo; chạm Mịn da: thanh đổi đúng mục, giá trị cũ còn nguyên. Chạm hai lần vào thanh: về mặc định.
- [ ] Ảnh có hai người: chọn "Mặt 2" ở góc ảnh, kéo Mịn da: chỉ mặt đó đổi.
- [ ] Giữ "Trước / Sau": hiện ảnh gốc; thả ra: về ảnh đang sửa. Chạm nhanh: giữ ảnh gốc, chạm lần nữa thì về.
- [ ] Chấm một nốt mụn rồi bấm "Trước / Sau": nốt mụn hiện lại ở ảnh gốc.
- [ ] Làm đẹp → Công cụ → Xóa vật: tô kín một người đi đường, bấm Xóa. Ghi lại: mất bao nhiêu giây, máy có báo thiếu RAM không, chỗ xóa có sót bóng người không.
- [ ] Đang xóa thì bấm Hủy: dừng trong vài giây, ảnh không đổi.
- [ ] Xoay ngang (tablet): ảnh bên trái, bảng bên phải, không nút nào bị che.

### Màn Chụp mới (Đợt 2)
- [ ] Cắm máy, chụp 3 tấm: ảnh to tự đổi sang tấm mới nhất, dải ảnh đủ 3 tấm, tấm đầu tiên là "Ảnh 1".
- [ ] Chạm một màu: chỉ ảnh đang xem đổi màu. Chụp tấm mới: tấm mới tự có màu đó, tấm cũ không đổi.
- [ ] Sửa → mịn da và sáng lên, quay lại, chụp tấm mới: tấm mới hiện "Đang làm đẹp…" rồi có đúng chỉnh đó.
- [ ] Sửa một ảnh có cắt khung, chụp tấm mới: tấm mới không bị cắt theo.
- [ ] "Ảnh sau" → Combo → chọn combo → chụp: đúng combo. Chọn Gốc → chụp: ảnh không chỉnh gì.
- [ ] Bấm ổ khóa, đổi màu ảnh đang xem, chụp tiếp: tấm mới vẫn theo chỉnh lúc khóa.
- [ ] Giữ nút so sánh: hiện ảnh gốc; thả ra: về ảnh đã chỉnh.
- [ ] Bấm LƯU: "Đang lưu…" rồi "Đã Lưu", ảnh có trong thư viện điện thoại. Sửa thêm: nút ghi "Lưu lại".
- [ ] ⋮ → Cả buổi: thấy cảnh, ảnh ghép, video, link đã gửi; bấm quay lại thì về màn Chụp.
- [ ] Tablet xoay ngang: dải ảnh trái, bảng màu phải, không nút nào bị che.

### Lọc nhanh Giữ/Bỏ (mục 9)
- [ ] Tab Ảnh: bấm X ở một ảnh, ảnh mờ đi và chuyển sang mục "Đã bỏ"; bấm X lần nữa ảnh quay lại.
- [ ] Bấm ngón cái: nút sáng xanh lá.
- [ ] Chạm giữ một ảnh: hiện ảnh to và ba nút Bỏ / Giữ / Sửa; Sửa mở màn chỉnh ảnh.
- [ ] Lưu một ảnh rồi Bỏ nó: màn chọn ảnh của khách và tablet không còn ảnh đó.

### Gửi cho khách (mục 10)
- [ ] Tab Gửi: mọi ảnh đã Lưu được chọn sẵn, nút ghi "Tạo QR (n ảnh)".
- [ ] Bấm Zalo: Zalo mở với các ảnh đã chọn; máy chưa cài Zalo thì hiện bảng chia sẻ.
- [ ] Bấm Gửi gần: bảng chia sẻ của Android hiện, có Quick Share.
- [ ] Tạo QR: thanh tiến độ chạy đến đủ ảnh, dòng "Ảnh sẽ tự xóa sau n ngày" đúng số ngày còn lại.
- [ ] Ở màn QR bấm Zalo / Copy link / Khác: link thư mục được gửi hoặc sao chép.

### SĐT khách và mất mạng (mục 11)
- [ ] Tab Gửi: bấm Thêm, nhập số, Lưu: số hiện dạng 0912 345 678; thoát app vào lại vẫn còn.
- [ ] Bấm Chat Zalo: Zalo mở khung chat với số đó.
- [ ] Tạo QR khi đã có số: có nút "Nhắn link cho …", bấm mở tin nhắn có sẵn link.
- [ ] Tắt mạng, Lưu vài ảnh, đóng app, bật mạng lại: thanh trạng thái báo "Chờ tải" rồi tải hết mà không cần mở app.

### Logo và khung cắt (mục 12)
- [ ] Cài đặt → Logo chọn tệp logo, rồi vào tab Gửi: thấy nút Logo và 4 góc.
- [ ] Chọn góc Trên trái, Lưu lại một ảnh: logo nằm góc trên trái.
- [ ] Chọn 4:5, Lưu một ảnh dọc: ảnh ra tỉ lệ 4:5 (ví dụ 4000×5000). Chọn 9:16 với ảnh ngang: ra 16:9.
- [ ] Đổi khung xong, ảnh đã lưu trước đó hiện trong lọc "Chưa lưu".

### Màn khách trên tablet (mục 13)
- [ ] Bật Tablet, vào bằng PIN: đầu trang ghi "Ảnh của bạn", nút "Chọn ảnh để lấy" mờ khi chưa chọn.
- [ ] Bấm "Chọn hết": mọi ảnh có dấu ✓, nút thành "Lấy 12 ảnh"; bấm "Bỏ hết" thì bỏ.
- [ ] Để yên 45 giây: tablet chiếu ảnh lớn lần lượt; chạm một cái về lưới, không chọn nhầm ảnh.
- [ ] Trên điện thoại, màn Tablet có thẻ Bước 4 ghim màn hình.

### Cài đặt chia nhóm (mục 14)
- [ ] Mở Cài đặt: thấy các thẻ có icon, chỉ Giao diện mở sẵn.
- [ ] Chạm từng thẻ: mở ra đúng phần (Drive ở Gửi ảnh, khóa Gemini ở AI, gửi log ở Nhật ký lỗi); chạm lại thì gập.
- [ ] Xoay màn hình: thẻ đang mở vẫn mở.

### Làm đẹp tự nhiên
- [ ] Ảnh chân dung, Da & áo → Mịn da 60: da đều màu nhưng còn thấy lỗ chân lông, không bết như sáp.
- [ ] Mặt → Mắt to / Gọn mặt kéo hết 100: vẫn ra mặt người thật, khung cửa cạnh má không cong.
- [ ] Công cụ → Cọ đẩy: kéo mép tóc ra ngoài vài nét ngắn: tóc đi theo ngón tay, không bị mất.
- [ ] Công cụ → Xóa vật thể: tô một vật nhỏ trên tường: không còn quầng viền quanh chỗ xóa.

### Combo
- [ ] Chỉnh một ảnh (LUT + sáng + tương phản) → Lưu combo "Phố cổ" → mở ảnh khác, chạm "Phố cổ": ảnh giống hệt, kéo thanh tiếp vẫn được.
- [ ] Sửa → Combo → "Cho ảnh sau" → chụp thêm: ảnh mới hiện ở màn Chụp với đúng chỉnh đó; ảnh cũ không đổi.

### Chấm mụn
- [ ] Ảnh chân dung có mụn → Làm đẹp → Mặt → Chấm mụn → phóng to, chạm từng nốt: nốt biến mất, da quanh đó vẫn có vân, không thành mảng phẳng.
- [ ] Chạm liên tục nhiều nốt: nốt sau chỉ nhận chạm khi nốt trước vá xong (thanh tiến độ biến mất).

### Cắt và xoay thẳng
- [ ] Sửa ảnh → tab Cắt → chọn 4:5, kéo khung sang trái, kéo góc nhỏ lại: khung giữ đúng 4:5, không ra ngoài ảnh.
- [ ] Kéo Xoay thẳng tới 3°: ảnh xoay, không lộ góc đen. Lưu ảnh: ảnh trong thư viện đúng khung và góc đó.
- [ ] Hoàn tác: khung về lần trước. Đặt lại: về cả ảnh. Ảnh thu nhỏ ở màn Chụp theo khung đã cắt.

### Mẫu video
- [ ] Video → chọn mẫu Cưới nhẹ nhàng, chọn 10 ảnh: báo chỉ dùng 8 ảnh đầu. Xem trước chạy đủ 8 ô, có nhạc và chữ "Our Wedding Day".
- [ ] Tạo video theo mẫu: video dài đúng như ước tính, chuyển cảnh mờ chồng, chữ ở đáy.
- [ ] Quản lý mẫu → Tạo mẫu mới → gắn nhạc MP3, khung PNG 1080×1920, mở đầu MP4 ngắn, chữ ô 1 → Lưu → dựng video: có nhạc, khung, đoạn mở đầu.
- [ ] Xuất gói mẫu ra .zip, xoá mẫu, nhập lại .zip: mẫu về đủ nhạc và ảnh phủ.
- [ ] Sau khi dựng xong, bấm "Mở trong CapCut": máy có CapCut thì mở CapCut, không có thì hiện danh sách app để chia sẻ.

### Làm đẹp hết nhòe (Đợt 1)
- [ ] Cài đặt → kiểm tra GPU báo OK.
- [ ] Ảnh chân dung mới: Gọn mặt 50, Mắt to 50: phóng to 100 %, vùng má và mắt nét như phần không chỉnh.
- [ ] Ảnh toàn thân đứng cạnh cột hoặc cửa: Eo thon 100: mép người không có dải nhòe, cột không cong thấy rõ.
- [ ] Mịn da 100: da đều màu, vẫn thấy lỗ chân lông.
- [ ] Xóa một vật nhỏ trên nền cỏ hoặc gạch: chỗ vá có vân như xung quanh.
- [ ] Màn Chụp: ảnh dọc hiện trọn, sau khoảng một giây thì nét; chạm LUT ảnh đổi màu mà không chớp mờ.
- [ ] Ảnh cũ đã có làm đẹp hiện "Lưu lại": đúng, vì cách tính đã đổi.

### HSL
- [ ] Ảnh có trời xanh: chọn chấm Xanh dương, kéo Độ sáng về -60: trời tối và đậm hơn, da người không đổi.
- [ ] Chấm Cam, kéo Sắc độ +40 và Bão hòa -20: da ngả vàng nhẹ, bớt đỏ. Chấm Cam có dấu trắng.
- [ ] Ảnh thử màu xám/trắng (giấy, tường trắng): kéo mọi thanh HSL, vùng trắng xám không đổi màu.
- [ ] Đặt lại HSL: ảnh về như trước, bấm Hoàn tác một lần thì HSL quay lại.

### Chỉnh theo vùng
- [ ] Tab Chỉnh → Theo vùng → Vùng tròn: hiện elip giữa ảnh; kéo Phơi sáng 50: chỉ trong elip sáng lên, viền chuyển mềm.
- [ ] Kéo chấm giữa sang chỗ mặt người, kéo chấm viền cho vừa mặt: ảnh đổi ngay khi kéo.
- [ ] Bật "Chỉnh phía ngoài", Phơi sáng −40: nền tối đi, mặt giữ nguyên.
- [ ] Vùng dải: trời phía trên, Nhiệt độ −40, Bão hòa 30: trời xanh hơn, phía dưới không đổi.
- [ ] Hoàn tác: vùng về như trước lần kéo.
- [ ] Lưu ảnh: ảnh lưu ra giống ảnh xem trước. Cắt ảnh rồi Combo → "Cả cảnh": khung cắt và vùng vẫn còn trên ảnh đó.

### Rõ nét, Khử mờ
- [ ] Ảnh phong cảnh có mây: Rõ nét 60: chi tiết mây và đá nổi hơn, không có viền sáng dày quanh mép trời.
- [ ] Rõ nét −60: da mịn hơn, ảnh mềm hơn, không bị nhòe hẳn.
- [ ] Ảnh trời mù hoặc qua kính: Khử mờ 50: trời xanh đậm hơn, xa rõ hơn; vùng trắng vẫn trắng.
- [ ] Khử mờ −50: ảnh có lớp sương nhẹ, mềm.
- [ ] Đặt Rõ nét 40 rồi bấm nhóm sẵn "Film": Rõ nét vẫn là 40.
- [ ] Xuất ảnh: kết quả giống ảnh xem trước.

### Trắng răng, sáng mắt
- [ ] Ảnh cười thấy răng: kéo Trắng răng 60: răng trắng hơn, môi và lợi không đổi màu, không có viền trắng quanh miệng.
- [ ] Ảnh miệng ngậm: kéo Trắng răng 100: ảnh không đổi.
- [ ] Kéo Sáng mắt 50: lòng trắng sáng, mống mắt rõ hơn, mí và lông mi không bị sáng lên.
- [ ] Ảnh 2 người: chọn Mặt 2, Trắng răng 80: chỉ mặt 2 đổi.

### Video ngắn (bản 9)
- [ ] Cài đặt → "Kiểm tra dựng video" báo OK.
- [ ] 3 ảnh dọc, không nhạc, 15 s → có video 1080×1920 trong Movies/TetherLUT/<Buổi>.
- [ ] 20 ảnh lẫn ngang/dọc + MP3 từ 0:30, 30 s → ảnh ngang có nền mờ, nhạc nhỏ dần cuối.
- [ ] Oppo Android 9: lần đầu bấm Tạo video hiện hỏi quyền lưu; từ chối → báo lỗi, đồng ý → video lưu được.
- [ ] Tắt màn hình giữa chừng → vẫn dựng xong. Bấm Hủy → không có file trong thư viện.
- [ ] Tạo QR → máy khác tải được MP4; đăng TikTok/Reels đúng chiều, có tiếng.

An toàn: khi sạc máy trong lúc dựng video lâu, dùng sạc zin, cắm ổ 220V chắc chắn, không để máy trên chăn đệm.
