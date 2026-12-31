# Đợt 2: màn Chụp mới, tự mang chỉnh sang ảnh sau, tablet nằm ngang

Người dùng đã duyệt bản vẽ ngày 24/12/2026. Đây là bản ghi lại để làm và để tra về sau.

## Mục đích

Người chụp thuê đường phố làm bằng một tay, ngoài nắng, khách đứng chờ. Chụp xong phải thấy ngay ảnh **đã chỉnh giống ảnh
trước**, đổi màu, lưu và gửi mà không phải cuộn hay mở màn khác.

## Thiết kế

1. **Vừa một màn hình, không cuộn dọc** (`ShootLayout`).
   - Dọc: ảnh to, dải ảnh, dải màu, "Ảnh sau", hàng Sửa / LƯU / Gửi. Cao dưới 480 dp thì ẩn dải ảnh.
   - Ngang từ 600 dp: dải ảnh trái, ảnh to giữa, bảng màu và nút bên phải (30 % bề ngang, 280 đến 380 dp).
2. **Trên ảnh to**: số thứ tự (ảnh đầu tiên là 1), tên buổi, giữ nút so sánh để xem ảnh gốc, Bỏ / Giữ, nút Thêm.
3. **Nút Thêm**: Cả buổi (cảnh, ảnh ghép, video, link đã gửi, combo cả buổi: màn cũ), Nhập ảnh, Màu này cho cả buổi, Ghép,
   Video, Màn khách.
4. **Dải màu** xem thử ngay trên ảnh đang xem. Chạm là đổi màu riêng ảnh đó, hoàn tác được.
5. **Ảnh sau** (`NextPhoto`), ảnh đã chụp không bao giờ đổi theo:
   - *Như ảnh này* (mặc định): theo ảnh được chỉnh màu, làm đẹp hoặc hiệu ứng gần nhất; chưa chỉnh ảnh nào thì theo ảnh mới nhất.
     Không mang: cắt, đẩy, xóa vật, vùng cục bộ, chỉnh riêng từng mặt hay từng người. Các thứ đó gắn với một tấm ảnh.
   - *Combo*: cố định theo combo, chỉnh tay từng ảnh không làm đổi.
   - *Gốc*: không chỉnh gì.
   - Ổ khóa: chép chỉnh hiện tại thành bản cố định và không cho đổi chế độ. Dải màu vẫn đổi được ảnh đang xem.
6. Ảnh mới mang sẵn làm đẹp thì ảnh đang xem tự được phân tích; mỗi lúc một ảnh, ảnh đã lướt qua thì bỏ.
7. **Thanh trạng thái**: máy ảnh và số ảnh chưa lưu bên trái; mạng và Drive bên phải, đang ổn thì chỉ hiện icon.

## Các cách đã cân nhắc cho "Như ảnh này"

- Theo ảnh ngay trước: đơn giản, nhưng chụp 5 tấm rồi quay lại sửa tấm đầu thì ảnh sau không theo.
- **Theo ảnh vừa chỉnh gần nhất** (đã chọn): đúng cả khi chụp liên tiếp. Đổi lại, sửa một ảnh cũ cho khách cũng làm ảnh sau đổi
  theo; vì vậy nút ghi rõ "Như ảnh 12", chạm để đổi, và có ổ khóa.

## Kiểm thử

`NextPhotoTest`, `ShootLogicTest`, `SessionRepositoryTest`, và `ShootLayoutTest`: dựng bố cục thật bằng Robolectric trên 8 cỡ màn hình,
kiểm nút nằm trong màn hình và bấm đúng việc. Xem ảnh chụp giao diện: thêm `-PshotDir=<thư mục>`.
