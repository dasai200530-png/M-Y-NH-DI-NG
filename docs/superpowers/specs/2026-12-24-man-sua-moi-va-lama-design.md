# Đợt 3: màn Sửa mới, xóa vật to bằng AI chạy trên máy

Người dùng đã duyệt bản vẽ ngày 24/12/2026 và yêu cầu "Làm luôn Đợt 3". Đây là bản ghi lại để làm và để tra về sau.

## Mục đích

Màn sửa cũ nhiều chữ, nhiều thanh kéo xếp dọc, bảng chỉnh che mất ảnh. Màn mới để ảnh to, mỗi lúc một thanh kéo, đổi mục bằng
icon. Xóa một vật to trên nền rối (người đi đường, xe) bằng cách vá cũ để lại hình bóng của vật; cần cách khác.

## Màn Sửa (`EditorLayout`)

- **Dọc**: thanh trên (quay lại, tên ảnh, hoàn tác, làm lại, LƯU), ảnh, bảng của thẻ đang mở (cao tối đa 40 %), sáu thẻ.
- **Ngang từ 600 dp**: ảnh bên trái, bảng và thẻ bên phải (34 % bề ngang, 300 đến 420 dp); icon xếp nhiều hàng.
- **Sáu thẻ**: Combo, Màu, Chỉnh, Làm đẹp, Cắt, Thêm. Sửa cảnh hoặc cả buổi thì không có Combo, Cắt, hoàn tác, LƯU.
- **Trong mỗi thẻ**: tối đa một thanh kéo cho mục đang chọn, hàng icon, hàng mục con ở dưới cùng. Icon có chấm xanh là mục đó
  đang được chỉnh. Mục đang chọn được nhớ khi đổi thẻ hoặc xoay máy (`PanelPicks`).
- **Trước / Sau**: giữ để xem ảnh gốc; chạm nhanh thì giữ ảnh gốc tới lần chạm sau. Ảnh gốc là gốc thật: ẩn cả chấm mụn, vật đã
  xóa và nền đã đổi. Chỉnh tiếp thì tự về ảnh đang sửa. Giữ tay trên ảnh vẫn dùng được như cũ.
- **Mặt / người**: chọn bằng viên ở góc trên trái ảnh.
- Thẻ **Mặt** có thêm Chấm mụn, Mịn da, Trắng da để không phải đổi mục con. "Đều màu" trong bản vẽ chưa có ở Đợt 3
  (chỗ đó là Trắng da); đã thêm ngày 31/12/2026.
- Giữ nguyên: chạm hai lần để về mặc định, thứ tự ghi lịch sử của thanh kéo (`SliderEdits`), khóa thanh khi không có mặt hoặc người.

## Xóa vật to bằng LaMa

- Mô hình: LaMa của OpenCV Zoo (trọng số INT8, 93 MB, Apache-2.0), chạy bằng ONNX Runtime 1.22. Ảnh không rời khỏi máy.
- `ObjectFiller` chọn cách vá theo vùng:
  - Vật nhỏ (vùng cắt dưới 256 px) hoặc lỗ quá 33 % vùng cắt: cách cũ (PatchMatch). Lỗ quá to thì LaMa ra mảng xám.
  - Còn lại: LaMa. Thiếu RAM hoặc lỗi thì tự về cách cũ và báo cho người dùng.
- LaMa chỉ xử lý 512 px. `LamaFill` phóng kết quả lên cỡ thật rồi thêm vân lấy từ đúng loại nền ở quanh đó, nên không bị nhòe.
- Vùng vá xử lý ở tối đa 2560 px (trước là 2048).
- Mô hình được nạp khi xóa và nhả ngay sau đó; cần khoảng 900 MB RAM trống.

### Các lựa chọn đã cân nhắc

- LaMa bản float (~200 MB): to gấp đôi, không đáng.
- ONNX Runtime mới hơn: kèm bộ gửi thống kê và quyền INTERNET, to gấp đôi. Không dùng.
- **LaMa INT8 với ONNX Runtime 1.22** (đã chọn). APK nặng thêm khoảng 100 MB.

## Kiểm thử

- `LamaFillTest`, `ObjectFillerTest`: chọn cách vá, vùng ngoài mặt nạ không đổi, hủy, thiếu RAM, lỗi mô hình (mạng giả).
- Mô hình thật chạy ngoài Gradle bằng ONNX Runtime 1.22.0 (Python) và so bằng mắt trên cảnh dựng. Chưa đo trên điện thoại thật.
- `EditorLayoutTest`: sáu thẻ trên năm cỡ màn hình, mỗi thẻ tối đa một thanh kéo. `EditorScreenTest`: màn thật với ViewModel và buổi
  thật, chạm và kéo phải ghi đúng vào buổi. Không có GPU nên phần vẽ ảnh vẫn phải thử trên máy.
