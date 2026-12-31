# Hướng dẫn tự làm mẫu ghép cho TetherLUT

Mẫu ghép là một **gói `.zip`**. Nhập vào app ở **Cài đặt → Mẫu ghép → Nhập mẫu (.zip)**. App kiểm tra toàn bộ gói trước
khi ghi bất cứ thứ gì; gói lỗi bị từ chối kèm một câu giải thích tiếng Việt và không để lại gì trên máy.

## 1. Cấu trúc gói

Gói **phẳng**: mọi tệp nằm ngay trong gốc của `.zip`, không có thư mục con.

```
mau-cua-toi.zip
├── template.json     (bắt buộc)
├── khung.png         (ảnh khung phủ lên ảnh, tùy chọn)
└── nen.jpg           (ảnh nền, tùy chọn)
```

- Chỉ nhận `template.json` và ảnh `.png`, `.jpg`, `.jpeg`, `.webp`. Tệp khác bị từ chối.
- Tên tệp không được chứa `/`, `\` hoặc `..`; không được trùng tên.

## 2. Giới hạn của gói

| Giới hạn | Giá trị |
|---|---|
| Dung lượng gói `.zip` | tối đa 20 MB |
| Số mục trong gói | tối đa 40 |
| Mỗi tệp sau khi giải nén | tối đa 8 MB |
| Tổng sau khi giải nén | tối đa 40 MB |
| Khổ mẫu (`width`, `height`) | 200–6000 điểm ảnh, và `width × height` tối đa 24 triệu (ví dụ 4000 × 6000) |
| Số ô ảnh | 1–9 |

Ảnh rất lớn trong gói được thu nhỏ về cạnh dài khoảng 4096 điểm ảnh khi dùng.

## 3. Quy ước tọa độ

Mọi `x, y, w, h` của ô, lớp phủ, hình và chữ là **phần của khổ mẫu, từ 0 đến 1**: `x` và `w` theo `width`, `y` và
`h` theo `height`. Gốc `(0, 0)` ở góc trên trái. Ví dụ ô `x=0.1, y=0.2, w=0.8, h=0.5` trên mẫu 1080×1350 là hình chữ nhật
rộng 864 px, cao 675 px, cách mép trái 108 px, mép trên 270 px. Cho phép lấn ra ngoài mép một chút (từ −0,5 đến 1,5).

## 4. Các trường của `template.json`

### Mẫu (gốc)

| Trường | Kiểu | Mặc định | Ý nghĩa |
|---|---|---|---|
| `format` | số | `1` | Phiên bản định dạng, hiện chỉ có `1` |
| `id` | chuỗi | bắt buộc | Mã mẫu: chữ, số, `-`, `_`, 1–64 ký tự. Không trùng mẫu dựng sẵn. Nhập lại cùng mã sẽ thay mẫu cũ |
| `name` | chuỗi | bắt buộc | Tên hiện trong app, tối đa 60 ký tự |
| `category` | chuỗi | `"Khác"` | Nhóm (mẫu nhập luôn nằm ở mục "Mẫu nhập") |
| `width`, `height` | số | bắt buộc | Khổ ảnh ghép khi lưu, điểm ảnh |
| `background` | chuỗi màu | `"#FFFFFF"` | Màu nền: `#RRGGBB` hoặc `#AARRGGBB` |
| `backgroundImage` | chuỗi | không có | Tên ảnh nền trong gói, phủ kín khổ mẫu |
| `cells` | danh sách | bắt buộc | Các ô ảnh |
| `overlays` | danh sách | `[]` | Ảnh PNG phủ lên ảnh trong ô (khung) |
| `shapes` | danh sách | `[]` | Hình khối |
| `texts` | danh sách | `[]` | Chữ sửa được |

Thứ tự vẽ: nền màu, ảnh nền, hình `above=false`, ảnh trong ô, `overlays`, hình `above=true`, chữ.

### `cells` (ô ảnh)

| Trường | Kiểu | Mặc định | Ý nghĩa |
|---|---|---|---|
| `x`, `y`, `w`, `h` | số | bắt buộc | Khung ô (phần 0..1) |
| `slot` | số nguyên | bắt buộc | Số ô, đánh số liên tục từ 0. Nhiều ô cùng `slot` hiện cùng một ảnh |
| `radius` | số | `0` | Bo góc, phần của cạnh ngắn của ô |
| `rotation` | số | `0` | Xoay quanh tâm ô, đơn vị độ |

### `overlays` (ảnh phủ)

`image` (tên ảnh trong gói), `x`, `y`, `w`, `h`. Dùng cho khung PNG trong suốt.

### `shapes` (hình khối)

| Trường | Kiểu | Mặc định | Ý nghĩa |
|---|---|---|---|
| `type` | chuỗi | bắt buộc | `rect`, `oval` hoặc `line` (đường thẳng chạy giữa khung, ngang nếu khung rộng hơn cao, ngược lại dọc; `w` và `h` vẫn phải lớn hơn 0) |
| `x`, `y`, `w`, `h` | số | bắt buộc | Khung hình |
| `color` | chuỗi màu | bắt buộc | `#RRGGBB` hoặc `#AARRGGBB` |
| `stroke` | số | `0` | `0` = tô đặc; lớn hơn 0 = nét viền, độ dày là phần của `height` |
| `radius` | số | `0` | Bo góc (cho `rect`) |
| `above` | đúng/sai | `true` | `false` = vẽ dưới ảnh trong ô, `true` = vẽ trên ảnh |

### `texts` (chữ)

| Trường | Kiểu | Mặc định | Ý nghĩa |
|---|---|---|---|
| `id` | chuỗi | bắt buộc | Mã chữ, không trống, không trùng. Người dùng sửa chữ theo mã này |
| `text` | chuỗi | bắt buộc | Chữ mặc định. `{ngay}` = ngày xuất `dd/MM/yyyy`; `{buoi}` = tên Buổi |
| `x`, `y`, `w`, `h` | số | bắt buộc | Khung chữ |
| `size` | số | bắt buộc | Cỡ chữ, phần của `height`, từ 0,005 đến 0,3 |
| `color` | chuỗi màu | `"#000000"` | Màu chữ |
| `align` | chuỗi | `"center"` | `left`, `center` hoặc `right` |
| `font` | chuỗi | `"sans"` | `sans`, `serif`, `script` hoặc `mono` |
| `bold`, `italic` | đúng/sai | `false` | In đậm, in nghiêng |

## 5. Ví dụ đầy đủ

Mẫu 1080×1350 có một khung Polaroid, hai ô ảnh, một khung PNG và hai dòng chữ. Gói gồm `template.json` và `khung.png`.

```json
{
  "format": 1,
  "id": "hai-anh-khung",
  "name": "Hai ảnh có khung",
  "category": "Khung",
  "width": 1080,
  "height": 1350,
  "background": "#F4EFE6",
  "cells": [
    { "x": 0.08, "y": 0.06, "w": 0.84, "h": 0.40, "slot": 0, "radius": 0.02 },
    { "x": 0.08, "y": 0.50, "w": 0.84, "h": 0.30, "slot": 1, "rotation": -2 }
  ],
  "overlays": [
    { "image": "khung.png", "x": 0, "y": 0, "w": 1, "h": 1 }
  ],
  "shapes": [
    { "type": "rect", "x": 0.05, "y": 0.04, "w": 0.90, "h": 0.92, "color": "#FFFFFF", "radius": 0.01, "above": false },
    { "type": "line", "x": 0.08, "y": 0.84, "w": 0.84, "h": 0.004, "color": "#BBBBBB", "stroke": 0.002 }
  ],
  "texts": [
    {
      "id": "tieu-de", "text": "Kỷ niệm {ngay}",
      "x": 0.08, "y": 0.86, "w": 0.84, "h": 0.06,
      "size": 0.04, "color": "#33302C", "align": "center", "font": "script"
    },
    {
      "id": "ten-buoi", "text": "{buoi}",
      "x": 0.08, "y": 0.93, "w": 0.84, "h": 0.03,
      "size": 0.018, "color": "#8A857D", "font": "sans", "italic": true
    }
  ]
}
```

## 6. Làm khung PNG trong suốt bằng Canva

1. Tạo thiết kế **kích thước tùy chỉnh** đúng `width × height` của mẫu (ví dụ 1080 × 1350 px).
2. Vẽ khung, họa tiết, chữ cố định ở ngoài chỗ đặt ảnh. **Chừa trống hoàn toàn** vùng của mỗi ô ảnh (đừng đặt gì lên
   đó, kể cả nền); đúng bằng khung `x, y, w, h` của ô trong `template.json`.
3. Đừng đặt màu nền cho trang (để nền trắng của Canva sẽ che mất ảnh). Xóa màu nền của trang.
4. **Chia sẻ → Tải xuống**, chọn định dạng **PNG** và bật **Nền trong suốt** (cần Canva Pro).
5. Đổi tên tệp (ví dụ `khung.png`), đặt vào cùng thư mục với `template.json`, khai báo trong `overlays`.

## 7. Làm khung PNG trong suốt bằng Photoshop

1. **File → New**, nhập đúng `width × height` (điểm ảnh), nền **Transparent**.
2. Vẽ khung trên các lớp riêng; ở chỗ đặt ảnh, dùng chọn vùng chữ nhật đúng tọa độ rồi **Delete** (hoặc dùng lớp mặt nạ)
   để vùng đó trong suốt hoàn toàn.
3. Tắt lớp nền (nếu có). **File → Export → Export As…**, định dạng **PNG**, bật **Transparency**.

Mẹo: đổi phần trăm sang điểm ảnh để canh lỗ. Ô `x=0.08, w=0.84` trên mẫu rộng 1080 px là từ 86,4 px đến 993,6 px.

## 8. Nén thành `.zip`

Chọn **trực tiếp các tệp** (`template.json`, `khung.png`, …), không chọn thư mục chứa chúng, rồi nén thành `.zip`
(Windows: chuột phải → Gửi tới → Thư mục nén; macOS: chuột phải → Nén). Mở lại tệp `.zip` kiểm tra: phải thấy
`template.json` ngay ở ngoài cùng.

## 9. Lỗi thường gặp

| Thông báo | Cách sửa |
|---|---|
| Gói thiếu tệp template.json | Nén nhầm cả thư mục; nén lại trực tiếp các tệp |
| template.json sai định dạng | JSON thiếu dấu phẩy/ngoặc, hoặc thiếu trường bắt buộc (kiểm bằng một trình soát JSON) |
| thiếu ảnh '...' trong gói | `image`/`backgroundImage` ghi tên không khớp với tệp trong gói (phân biệt hoa thường) |
| Các ô ảnh phải đánh số liên tục từ 0 | `slot` phải là 0, 1, 2, … không bỏ số |
| Trùng mã với mẫu có sẵn | Đổi `id` |
| Gói mẫu lớn quá 20 MB / giải nén lớn quá 8 MB | Giảm dung lượng ảnh (khung PNG không cần lớn hơn `width × height`) |
