# Đợt 4: mẫu video có khung, nhạc, chữ động; hướng dẫn Drive và Gemini

Người dùng đã duyệt bản đề xuất ngày 24/12/2026 và yêu cầu "Làm luôn Đợt 4". Đây là bản ghi lại để làm và để tra về sau.

## Mục đích

Năm mẫu cũ không có nhạc và chỉ khác nhau ở nhịp, chuyển cảnh, chữ. Người chụp cần chọn một mẫu, bấm Tạo, là có video đăng được.
Phần Drive và Gemini: người dùng làm theo hướng dẫn mà không dùng được, nên hướng dẫn phải mở đúng trang và nói rõ chỗ hay vướng.

## Nhạc (`edit/music`)

- Tám bài do app tự tạo bằng code (`Songs`), không dùng bản thu hay giai điệu của ai: không vướng bản quyền, APK không nặng thêm,
  biết chính xác từng phách. Dựng một bài 30 giây mất dưới nửa giây trên máy build.
- Đã cân nhắc thư viện nhạc miễn phí tải sẵn, nhưng không lấy được nguồn nào kiểm chứng được giấy phép từ môi trường này.
- `BeatFinder` dò phách của bài người dùng nạp (`BeatProbe` giải mã 40 giây kể từ chỗ bắt đầu). Nhạc không có phách đều trả null và mẫu
  giữ độ dài cũ. Bài chậm có thể bị nhận gấp đôi tempo; ảnh vẫn đổi đúng phách.

## Mẫu

- 16 mẫu, ba nhóm: Nhẹ nhàng, Sôi động, Dịp đặc biệt. Độ dài ô tính bằng số phách của bài đi kèm.
- Khung vẽ bằng code (`FramePainter`): viền trắng, Polaroid, cuộn phim, điện ảnh, viền vàng, VHS, Tết, Giáng sinh, tiệc. Test bảo đảm khung
  không che vùng giữa, nơi mặt người thường đứng.
- Chữ là một lớp riêng trên khung (hiện dần, trượt, nảy, chạy ngang), có quầng tối để đọc được trên áo trắng. Mẫu có sẵn không đặt chữ giữa
  khung hình vì sẽ đè lên mặt.
- Chuyển cảnh mới "Chớp sáng": tăng sáng trong shader, giới hạn theo alpha.
- Trường mới trong `template.json` đều có giá trị mặc định; file `.zip` cũ vẫn mở được.
- Xem trước và ảnh bìa dùng chung `PreviewPainter` với cùng `VideoTimeline` như video thật.

## Màn Video

- Thẻ mẫu có hình, vẽ bằng ảnh khách đầu tiên đang chọn. Chữ của mẫu sửa được ngay, chỉ áp cho video đang làm.
- Nhạc: tám bài có sẵn (nghe thử), nhạc của bạn, hoặc không nhạc. Đổi mẫu thì nhạc đổi theo nếu chưa tự chọn bài khác.
- Công tắc "Đổi ảnh đúng nhịp". Đang dò nhịp thì nút Tạo chờ.
- Nút Xem trước và Tạo luôn nằm ở đáy màn hình. Xem trước có nhạc.

## Drive và Gemini (`SetupSteps`)

- Sáu bước Drive, mỗi bước một thẻ có nút mở đúng trang Google Cloud, nút chép Tên gói và SHA-1, chạm vào số để đánh dấu đã làm.
- Bước 4 là **Publish app**, không phải Test users: quyền `drive.file` thuộc loại không nhạy cảm nên không cần xác minh, và bản Testing bắt
  đăng nhập lại sau 7 ngày. Nút Publish có lúc bị xám (nhiều người báo trên diễn đàn Google, Google không ghi điều kiện), nên giữ Test users
  làm đường dự phòng.
- Gemini: tách "Thử gợi ý màu" (có gói miễn phí) và "Thử sửa ảnh" (cần bật thanh toán). Thử sửa ảnh gửi một hình vẽ sẵn, không gửi ảnh khách.

## Không làm

- Nối kho mẫu CapCut: CapCut không cho app khác đọc.
- Kèm nhạc đang hot: có bản quyền. Người dùng tự nạp, hoặc thêm trong TikTok.

## Chưa kiểm được

GPU và bộ mã hóa video thật, phát nhạc, giải mã nhạc của người dùng, đăng nhập Google và khóa Gemini chỉ thử được trên điện thoại.
