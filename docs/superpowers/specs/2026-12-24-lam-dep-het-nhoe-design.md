# Đợt 1: Làm đẹp hết nhòe, ảnh nét ở màn Chụp

Ngày 24/12/2026. Đã được chủ app duyệt trong hội thoại ("Duyệt, làm Đợt 1").

## Vì sao

Chủ app chưa hài lòng với Làm đẹp: ảnh nhòe, không tự nhiên như ảnh chính, nặng nhất ở Mặt và Công cụ. Đọc code và đo cho
thấy nét mất ở bốn chỗ: nội suy bilinear khi bóp, mặt nạ người thô, làm mịn da bỏ bớt vân, và xóa vật lấy trung bình
nhiều mảnh. Riêng màn Chụp phóng to ảnh thu nhỏ 320 px nên luôn mờ, ảnh dọc bị cắt.

## Mục tiêu

- Vùng bóp mặt, kéo dáng, cọ đẩy giữ được nét gần như ảnh gốc.
- Kéo gọn người không để lại dải nhòe sát mép.
- Mịn da, là áo làm đều vết loang nhưng giữ vân da, sợi vải.
- Vùng vừa xóa vật có vân như nền xung quanh.
- Ảnh to ở màn Chụp và khung xem to ở màn Ảnh nét, thấy trọn ảnh.

## Không làm trong đợt này

Bố cục mới của màn Chụp và màn Sửa ảnh (Đợt 2, 3), AI xóa vật to (Đợt 3), video, Drive, Gemini (Đợt 4).
Vùng xóa có cạnh trên 2048 px vẫn vá ở 2048 rồi phóng lại: để cho Đợt 3.

## Các cách đã cân nhắc

- **A. Sửa bộ xử lý hiện có**: nhẹ, không cần mạng.
- **B. Chuyển hết sang Gemini**: ảnh ra chỉ khoảng 1024 px, tốn tiền, cần mạng.
- **C. A trước, thêm LaMa chạy trên máy để xóa vật to ở Đợt 3**: đã chọn. Đợt 1 là phần A.

## Thiết kế

1. **Nội suy Catmull-Rom** thay bilinear khi lấy mẫu ảnh nguồn ở lượt bóp; chỗ không dời thì điểm ảnh giữ nguyên từng bit.
   CPU (`BeautyMath`) và shader dùng cùng công thức; kết quả kẹp 0..1.
2. **Mặt nạ kéo riêng** (`SkinMasks.warp`): bằng 1 trên người, giảm đều về 0 trong dải 3 % cạnh dài bên ngoài người. Nền ngay
   sát người giãn nhẹ thay vì bị ép vào vài điểm ảnh. Xa hơn dải đó nền vẫn đứng yên.
3. **Mặt nạ theo mép ảnh** (`MaskRefine`): lọc có dẫn hướng màu (guided filter) trên ảnh ≤ 1024 px, chỉ sửa gần đường viền
   người. Lưới mặt nạ tăng từ 512 lên 1024. Phân tích ghi phiên bản 3.
4. **Mịn da, là áo**: vân da sau khi mịn ở mức 100 còn ít nhất 93 % (đo bằng bộ lọc Laplace; bản cũ 65 % trên mặt nhỏ).
5. **Xóa vật**: ở tầng mịn nhất, lấy nền mềm từ trung bình như cũ, cộng lại chi tiết chép từ mảnh nguồn khớp nhất.
6. **Ảnh to**: dựng ở cạnh dài 1600 px, hiện ảnh nhỏ trước rồi thay, không cắt.
7. Khóa render của ảnh có làm đẹp có thêm số phiên bản thuật toán, nên ảnh cũ có làm đẹp hiện "Lưu lại".

## Ràng buộc

minSdk 28, không gọi API trên 28 mà không kiểm `Build.VERSION`. Không ghi khóa hay token vào log. Không đăng APK lên Releases.

## Kiểm tra

Test đơn vị cho từng mục, chạy shader thật bằng WebGL2 (cùng GLSL ES 3.00) so với bản CPU, build APK. Máy thật do chủ app thử.
