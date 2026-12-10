# Kế hoạch 1: Nền tảng dự án + kết nối máy ảnh qua cáp (Sony a6400 thử thật; Canon, Nikon theo giao thức)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** App Android tối giản: cắm máy ảnh Sony, Canon hoặc Nikon qua cáp OTG → bấm chụp trên máy ảnh → JPEG gốc hiện trên điện thoại, kèm tên file, tên RAW tương ứng, dung lượng, thời gian nhận, và nút "Xuất log".

**Architecture:** Hai module Gradle. `ptp` là thư viện Kotlin thuần (JVM), chứa toàn bộ giao thức PTP, driver Sony, Canon EOS, Nikon và bộ điều khiển kết nối, kiểm thử bằng `FakeTransport` không cần thiết bị. `app` là app Android, chỉ nối USB thật (`UsbPtpTransport`), lưu file, hiển thị và xuất log. Người dùng chỉ có Sony a6400 để thử thật; driver Canon/Nikon được kiểm chứng bằng máy ảnh giả lập và đánh dấu "chưa thử thực tế".

**Tech Stack:** Kotlin 2.x, Gradle 8.14 (có sẵn tại `/opt/gradle`), Android Gradle Plugin 8.x, compileSdk 35 / minSdk 28, Jetpack Compose, kotlinx-coroutines, JUnit 5 + kotlin.test + kotlinx-coroutines-test.

**Spec:** `/home/user/docs/superpowers/specs/2026-12-10-app-tether-lut-qr-design.md` (mục 3, 5.3, 5.5, 5.9, 6, 8 bước 1)

Đây là kế hoạch 1/4. Các kế hoạch sau (viết khi kế hoạch này chạy được trên máy thật): 2) Màn hình Chụp + LUT + Lưu + phiên khách; 3) Google Drive + QR + tự xóa; 4) Màn hình khách trên máy tính bảng.

## Global Constraints

- Thư mục dự án: `/home/user/tetherlut` (tên tạm "TetherLUT", package `com.tetherlut`; tên app do người dùng đặt sau).
- minSdk 28 (Android 9+), compileSdk/targetSdk 35. Giao diện tiếng Việt.
- Thiết bị thử: Oppo Reno 5G (ColorOS) + Sony a6400 (micro-USB, USB 2.0). Người viết code **không có thiết bị**: mọi kiểm thử thật do người dùng cài APK và gửi log.
- Cài đặt máy ảnh bắt buộc (hiện trong app khi không kết nối được): `USB Connection = PC Remote`, `Still Img. Save Dest. = PC+Camera`, `RAW+J PC Save Img = JPEG Only`, File Format = `RAW & JPEG`.
- Mọi ảnh nhận về phải được ghi xuống bộ nhớ **trước** khi hiển thị (spec 5.9).
- Không giảm chất lượng/độ phân giải file nhận về: lưu nguyên byte JPEG từ máy ảnh.
- Module `ptp` không được phụ thuộc Android SDK.
- **Mạng:** tải Android SDK cần host `dl.google.com`, hiện bị chặn trong môi trường cloud này. Phải được người dùng cho phép trước Task 1 bước 4. `maven.google.com` và `services.gradle.org` đã truy cập được.

## Hằng số giao thức (dùng xuyên suốt)

Nguồn: chuẩn PTP (ISO 15740) và libgphoto2 `camlibs/ptp2/ptp.h`. Nếu truy cập được mã nguồn libgphoto2 thì đối chiếu lại; nếu khác, làm theo libgphoto2 và ghi chú vào commit.

| Tên | Giá trị |
|---|---|
| USB interface PTP | class 6, subclass 1, protocol 1; endpoint bulk IN, bulk OUT, interrupt IN |
| Container type | Command 1, Data 2, Response 3, Event 4 |
| Container header | length u32, type u16, code u16, transactionId u32 (little-endian), sau đó tối đa 5 tham số u32 |
| GetDeviceInfo / OpenSession / CloseSession | 0x1001 / 0x1002 / 0x1003 |
| GetObjectInfo / GetObject | 0x1008 / 0x1009 |
| SetDevicePropValue | 0x1016 (tham số: mã property; giá trị gửi trong data phase) |
| Response OK / SessionAlreadyOpen | 0x2001 / 0x201E |
| Sony SDIO_Connect | 0x9201 (tham số: phase, 0, 0) |
| Sony SDIO_GetExtDeviceInfo | 0x9202 (tham số: 0xC8; nếu lỗi thử lại với 0x12C cho máy Sony đời mới) |
| Sony SDIO_GetAllExtDevicePropInfo | 0x9209 |
| Sony event ObjectAdded | 0xC201 |
| Sony property ObjectInMemory | 0xD215 (giá trị ≥ 0x8000 nghĩa là có ảnh chờ tải) |
| Sony handle ảnh vừa chụp | 0xFFFFC001 |
| Vendor ID USB | Sony 0x054C, Canon 0x04A9, Nikon 0x04B0 |
| Standard event ObjectAdded | 0x4002 (tham số 1 = handle) |
| Object format | JPEG 0x3801; Canon CR2 0xB103, CR3 0xB108; Nikon NEF / Sony ARW thường báo 0x3000 hoặc 0xB101 → nhận diện RAW theo **đuôi tên file** |
| Canon EOS SetRemoteMode / SetEventMode / GetEvent | 0x9114 (tham số 1) / 0x9115 (tham số 1) / 0x9116 |
| Canon EOS SetDevicePropValueEx | 0x9110 |
| Canon property CaptureDestination | 0xD11C (2 = thẻ nhớ) |
| Canon event ObjectAddedEx / ObjectAddedEx64 | 0xC181 / 0xC1A7 |
| Canon bản ghi ObjectAddedEx (offset byte) | size u32 @0, type u32 @4, handle @0x08, storage @0x0C, format u16 @0x10, size @0x1C, parent @0x20, tên ASCII kết thúc 0 @0x28; danh sách kết thúc bằng bản ghi type 0 |
| Canon bản ghi ObjectAddedEx64 | handle @0x08, storage @0x0C, format u16 @0x10, size u64 @0x1C, parent @0x24, tên ASCII @0x2C |
| Nikon CheckEvent | 0x90C7 (data: count u16, rồi count × (code u16, param u32)) |
| Nikon GetEventEx (máy Z đời mới) | 0x941C (cùng định dạng nhưng count u32 và mỗi event: code u16, số tham số u16, tham số u32…) |
| Nikon property RecordingMedia | 0xD10B (0 = thẻ nhớ) |

Trình tự kết nối:
- **Sony:** OpenSession(1) → SDIO_Connect(1,0,0) → SDIO_Connect(2,0,0) → SDIO_GetExtDeviceInfo(0xC8, lỗi thì 0x12C) → SDIO_Connect(3,0,0). Ảnh tới qua handle 0xFFFFC001 khi 0xD215 ≥ 0x8000. RAW không được gửi sang (cài đặt "JPEG Only"); tên RAW đoán từ tên JPEG.
- **Canon EOS:** OpenSession(1) → SetRemoteMode(1) → SetEventMode(1) → đặt CaptureDestination = 2 (thẻ) bằng 0x9110 (data: size u32 = 12, prop u32, value u32) → lặp GetEvent. Khi có ObjectAddedEx(64): JPEG thì đưa vào hàng đợi tải bằng GetObject chuẩn (0x1009); RAW thì chỉ ghi tên để ghép cặp.
- **Nikon:** OpenSession(1) → đặt RecordingMedia = 0 nếu máy hỗ trợ (lỗi thì bỏ qua) → lặp CheckEvent 0x90C7 (nếu trả OperationNotSupported 0x2005 thì dùng 0x941C; nếu cả hai không có thì đọc event chuẩn từ interrupt endpoint). Khi có ObjectAdded 0x4002: GetObjectInfo → JPEG thì đưa vào hàng đợi, RAW thì ghi tên để ghép cặp.

Ghép tên RAW cho Canon/Nikon: hai ảnh cùng phần tên trước dấu chấm (ví dụ `IMG_1234.JPG` và `IMG_1234.CR3`) là một cặp. Nếu RAW tới sau JPEG thì tối đa 2 giây; quá 2 giây thì phát ảnh với `rawFileName = null`.

## Review Focus

1. **Rút cáp hoặc ColorOS tắt OTG giữa lúc đang tải ảnh:** app không crash, báo "Mất kết nối máy ảnh", không giữ file dở dang, tự kết nối lại khi cắm lại. → test ở Task 7 (`transport lỗi giữa GetObject`).
2. **Chụp liên tiếp (burst) nhiều tấm:** ObjectInMemory báo nhiều ảnh chờ. Phải tải đủ từng tấm, không mất tấm nào. → test ở Task 4 (`ba ảnh chờ thì tải đủ ba`).
3. **Máy ảnh chưa ở chế độ PC Remote** (SDIO_Connect trả lỗi, hoặc máy ở chế độ MTP/Mass Storage): báo rõ cần chỉnh cài đặt gì, không lặp vô hạn. → test ở Task 4–6 (từng driver) và Task 7 (bộ điều khiển).
4. **File lớn (~12MB) đến qua nhiều lần đọc bulk:** ghép đúng đủ số byte theo trường length, không cắt cụt. → test ở Task 3 (`data phase nhiều mảnh`).
5. **Cắm thiết bị không phải máy ảnh** (USB khác, hoặc hãng khác Sony/Canon/Nikon): báo "Thiết bị này không phải máy ảnh được hỗ trợ", không cố kết nối. → test ở Task 7.

---

### Task 1: Khung dự án, git, build chạy được

**Files:**
- Create: `/home/user/tetherlut/settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `.gitignore`, Gradle wrapper
- Create: `ptp/build.gradle.kts`, `ptp/src/main/kotlin/com/tetherlut/ptp/Version.kt`, `ptp/src/test/kotlin/com/tetherlut/ptp/SmokeTest.kt`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/kotlin/com/tetherlut/app/MainActivity.kt`

**Interfaces:**
- Produces: hai module `:ptp` (Kotlin JVM, JUnit 5) và `:app` (Android, phụ thuộc `:ptp`); lệnh `./gradlew :ptp:test` và `./gradlew :app:assembleDebug`.

- [ ] **Step 1:** `git init` trong `/home/user/tetherlut`. Tạo `.gitignore` chuẩn Android (build/, .gradle/, local.properties, *.apk ngoài thư mục release).
- [ ] **Step 2:** Tạo module `ptp` (plugin `org.jetbrains.kotlin.jvm`, JVM toolchain 17, JUnit 5) với `SmokeTest`: `assertEquals("0.1.0", PTP_LIB_VERSION)`.
- [ ] **Step 3:** Chạy `gradle wrapper` (dùng `/opt/gradle/bin/gradle`), rồi `./gradlew :ptp:test`. Kỳ vọng: BUILD SUCCESSFUL, 1 test pass.
- [ ] **Step 4:** Cài Android SDK vào `/home/user/android-sdk` (cmdline-tools, `platforms;android-35`, `build-tools;35.0.0`, `platform-tools`). Ghi `sdk.dir` vào `local.properties`. Nếu `dl.google.com` còn bị chặn: dừng lại và báo người dùng (xem Global Constraints), không tìm nguồn khác.
- [ ] **Step 5:** Tạo module `app` (Compose, minSdk 28, compileSdk 35, applicationId `com.tetherlut`), `MainActivity` hiển thị chữ "TetherLUT". Chạy `./gradlew :app:assembleDebug`. Kỳ vọng: có `app/build/outputs/apk/debug/app-debug.apk`.
- [ ] **Step 6:** Commit `chore: khung dự án ptp + app`.

### Task 2: Mã hóa/giải mã container PTP và dữ liệu ObjectInfo

**Files:**
- Create: `ptp/src/main/kotlin/com/tetherlut/ptp/PtpContainer.kt`, `PtpCodes.kt`, `ObjectInfo.kt`
- Test: `ptp/src/test/kotlin/com/tetherlut/ptp/PtpContainerTest.kt`, `ObjectInfoTest.kt`

**Interfaces:**
- Produces:
  - `object PtpCodes` chứa mọi hằng số trong bảng trên (ví dụ `PtpCodes.GET_OBJECT = 0x1009`, `PtpCodes.SONY_OBJECT_IN_MEMORY = 0xD215`).
  - `enum class ContainerType(val code: Int) { COMMAND(1), DATA(2), RESPONSE(3), EVENT(4) }`
  - `data class PtpContainer(val type: ContainerType, val code: Int, val transactionId: Int, val params: List<Int> = emptyList(), val payload: ByteArray = ByteArray(0))`
  - `fun PtpContainer.encode(): ByteArray`
  - `fun decodeHeader(bytes: ByteArray): PtpHeader` với `data class PtpHeader(val length: Int, val type: ContainerType, val code: Int, val transactionId: Int)`
  - `fun decodeContainer(bytes: ByteArray): PtpContainer` (giải mã cả tham số u32 sau header đối với Response/Event)
  - `data class ObjectInfo(val storageId: Int, val format: Int, val compressedSize: Long, val imageWidth: Int, val imageHeight: Int, val fileName: String, val captureDate: String)`
  - `fun parseObjectInfo(data: ByteArray): ObjectInfo`

- [ ] **Step 1: Viết test thất bại**
  - `encode command OpenSession`: `PtpContainer(COMMAND, 0x1002, 0, listOf(1)).encode()` bằng đúng byte `10 00 00 00 01 00 02 10 00 00 00 00 01 00 00 00`.
  - `decode response OK có 1 tham số`: giải mã 16 byte `10 00 00 00 03 00 01 20 05 00 00 00 2A 00 00 00` → `type=RESPONSE, code=0x2001, transactionId=5, params=[42]`.
  - `compressedSize đọc là số không dấu`: giá trị `0xF0000000` → `4026531840L`.
  - `parseObjectInfo đọc tên file`: dựng dataset theo thứ tự trường của PTP (StorageID u32, ObjectFormat u16, ProtectionStatus u16, ObjectCompressedSize u32, ThumbFormat u16, ThumbCompressedSize u32, ThumbPixWidth u32, ThumbPixHeight u32, ImagePixWidth u32, ImagePixHeight u32, ImageBitDepth u32, ParentObject u32, AssociationType u16, AssociationDesc u32, SequenceNumber u32, Filename, CaptureDate, ModificationDate, Keywords). Chuỗi PTP = 1 byte số ký tự (tính cả ký tự null) + UTF-16LE. Với Filename `"DSC01234.JPG"`, ImagePixWidth 6000, ImagePixHeight 4000, size 11534336 → `fileName=="DSC01234.JPG"`, `imageWidth==6000`, `compressedSize==11534336L`.
  - `chuỗi PTP rỗng`: byte độ dài 0 → `""`.
- [ ] **Step 2:** `./gradlew :ptp:test`. Kỳ vọng: FAIL (chưa có lớp).
- [ ] **Step 3:** Hiện thực bằng `ByteBuffer.order(LITTLE_ENDIAN)`.
- [ ] **Step 4:** `./gradlew :ptp:test`. Kỳ vọng: PASS.
- [ ] **Step 5:** Commit `feat(ptp): container và ObjectInfo`.

### Task 3: Phiên PTP trên một transport bất kỳ

**Files:**
- Create: `ptp/src/main/kotlin/com/tetherlut/ptp/PtpTransport.kt`, `PtpSession.kt`, `PtpLogger.kt`
- Create (test helper): `ptp/src/test/kotlin/com/tetherlut/ptp/FakeTransport.kt`
- Test: `ptp/src/test/kotlin/com/tetherlut/ptp/PtpSessionTest.kt`

**Interfaces:**
- Consumes: `PtpContainer`, `encode`, `decodeHeader`, `decodeContainer` (Task 2).
- Produces:
  - `interface PtpTransport : Closeable { fun write(bytes: ByteArray); fun read(maxBytes: Int, timeoutMs: Int): ByteArray; fun readEvent(timeoutMs: Int): ByteArray? }`. `read` trả về một mảnh (≤ maxBytes). `readEvent` trả `null` khi hết thời gian chờ. Lỗi kết nối ném `TransportException`.
  - `class TransportException(message: String) : IOException(message)`
  - `class PtpException(val responseCode: Int, val operation: Int) : Exception(...)`
  - `fun interface PtpLogger { fun log(line: String) }`
  - `class PtpSession(transport: PtpTransport, logger: PtpLogger)` với:
    - `fun open(sessionId: Int = 1)` (chấp nhận 0x201E SessionAlreadyOpen như thành công)
    - `fun command(code: Int, params: List<Int> = emptyList()): PtpContainer` (không có data phase)
    - `fun commandReadData(code: Int, params: List<Int> = emptyList(), onProgress: (Long, Long) -> Unit = { _, _ -> }): ByteArray`
    - `fun commandWriteData(code: Int, params: List<Int> = emptyList(), data: ByteArray): PtpContainer` (gửi command, rồi data container cùng transactionId, rồi đọc response; dùng cho Canon 0x9110 và Nikon 0x1016)
    - `fun pollEvent(timeoutMs: Int): PtpContainer?`
    - `fun close()`
  - `FakeTransport`: kịch bản dạng hàng đợi các mảnh byte trả về cho `read`, hàng đợi event, ghi lại mọi `write`; có thể cài để ném `TransportException` ở lần đọc thứ N.

- [ ] **Step 1: Viết test thất bại**
  - `transactionId tăng dần`: hai lần `command` liên tiếp ghi ra container có transactionId 1 rồi 2 (sau `open` dùng id 0 theo chuẩn).
  - `response khác OK ném PtpException`: response code 0x2002 → `PtpException(responseCode=0x2002, operation=...)`.
  - `data phase nhiều mảnh` (Review Focus 4): data container khai báo length = 12 + 12_000_000, FakeTransport trả về thành nhiều mảnh 16384 byte, mảnh đầu chứa header → kết quả dài đúng 12_000_000 byte, byte cuối khớp, `onProgress` được gọi với tổng 12_000_000.
  - `commandWriteData`: ghi ra đúng 2 container (COMMAND rồi DATA), cùng transactionId, DATA có length = 12 + kích thước data.
  - `mỗi lệnh được ghi log`: logger nhận dòng chứa mã lệnh dạng hex (ví dụ `0x1009`).
  - `TransportException được ném lên nguyên vẹn` khi đọc lỗi giữa data phase.
- [ ] **Step 2:** `./gradlew :ptp:test`. Kỳ vọng: FAIL.
- [ ] **Step 3:** Hiện thực. Kích thước đọc mỗi lần: 512 KiB, timeout 5000 ms. Đọc đến khi đủ `length` của header rồi mới đọc response.
- [ ] **Step 4:** `./gradlew :ptp:test`. Kỳ vọng: PASS.
- [ ] **Step 5:** Commit `feat(ptp): PtpSession`.

### Task 4: Driver Sony (PC Remote)

**Files:**
- Create: `ptp/src/main/kotlin/com/tetherlut/ptp/CameraDriver.kt`, `ptp/src/main/kotlin/com/tetherlut/ptp/RawNames.kt`, `ptp/src/main/kotlin/com/tetherlut/ptp/sony/SonyDriver.kt`, `ptp/src/main/kotlin/com/tetherlut/ptp/sony/SonyProps.kt`
- Test: `ptp/src/test/kotlin/com/tetherlut/ptp/sony/SonyDriverTest.kt`, `ptp/src/test/kotlin/com/tetherlut/ptp/RawNamesTest.kt`

**Interfaces:**
- Consumes: `PtpSession`, `ObjectInfo`, `parseObjectInfo`, `PtpCodes`.
- Produces:
  - `data class CapturedImage(val fileName: String, val rawFileName: String?, val bytes: ByteArray, val width: Int, val height: Int, val captureDate: String)`
  - `class CameraSetupException(val hintVi: String) : Exception(hintVi)`: lỗi do cài đặt máy ảnh, `hintVi` là câu hướng dẫn tiếng Việt.
  - `interface CameraDriver { val brand: String; fun connect(); fun pendingImages(): Int; fun downloadNext(onProgress: (Long, Long) -> Unit): CapturedImage; fun waitForActivity(timeoutMs: Int); fun disconnect() }`
  - `class SonyDriver(session: PtpSession) : CameraDriver` với `brand = "Sony"`
  - `fun rawNameForSony(jpegName: String): String?` (`"DSC01234.JPG"` → `"DSC01234.ARW"`; tên không có đuôi .JPG → `null`)
  - `object RawNames { val RAW_EXTENSIONS: Set<String> /* ARW, CR2, CR3, NEF, NRW */; fun isRaw(name: String): Boolean; fun isJpeg(name: String): Boolean /* JPG, JPEG */; fun baseName(name: String): String }` (không phân biệt hoa/thường)
  - `class RawPairer(private val clock: () -> Long, private val waitMs: Long = 2000)` với `fun onJpeg(key: Any, name: String)`, `fun onRaw(name: String)`, `fun ready(): List<Pair<Any, String?>>`: trả về (và gỡ khỏi hàng đợi) các JPEG đã có RAW cùng baseName, hoặc đã chờ quá `waitMs` (khi đó RAW = null), theo đúng thứ tự JPEG tới. RAW tới trước JPEG cũng ghép được. Dùng chung cho Canon/Nikon.
  - `fun parseSonyAllProps(data: ByteArray): Map<Int, Long>`: giải mã kết quả 0x9209. Lấy định dạng từ libgphoto2 `ptp_sony_getalldevicepropdesc`: u64 số lượng, rồi lặp các DevicePropDesc. Mỗi DevicePropDesc gồm code u16, datatype u16, getset u8, isenabled u8, giá trị mặc định, giá trị hiện tại, form.

- [ ] **Step 1: Viết test thất bại**
  - `connect gửi đúng trình tự`: FakeTransport ghi nhận các lệnh OpenSession → 0x9201(1,0,0) → 0x9201(2,0,0) → 0x9202(0xC8) → 0x9201(3,0,0).
  - `SDIO_Connect bị từ chối thì ném CameraSetupException` (Review Focus 3): response 0x2005 ở 0x9201 → `hintVi` chứa "PC Remote".
  - `pendingImages đọc từ 0xD215`: giá trị 0x8001 → 1; 0x8003 → 3; 0x0000 → 0.
  - `downloadNext`: gọi 0x1008 rồi 0x1009 với handle 0xFFFFC001; trả `CapturedImage(fileName="DSC01234.JPG", rawFileName="DSC01234.ARW", bytes đúng nguyên vẹn)`.
  - `ba ảnh chờ thì tải đủ ba` (Review Focus 2): kịch bản 0xD215 lần lượt 0x8003, 0x8002, 0x8001, 0x0000 → gọi `downloadNext` đủ 3 lần, 3 tên file khác nhau.
  - `rawNameForSony`: hai trường hợp ở trên.
  - `Sony đời mới`: 0x9202(0xC8) trả 0x2002 → driver thử lại 0x9202(0x12C) rồi tiếp tục 0x9201(3,0,0), kết nối thành công.
  - `RawNames`: `isRaw("img_0001.cr3") == true`, `isJpeg("DSC_0001.JPEG") == true`, `baseName("IMG_1234.CR3") == "IMG_1234"`.
  - `RawPairer`: (a) JPEG rồi RAW cùng tên → `ready()` trả `(key, "IMG_1234.CR3")`; (b) RAW tới trước JPEG → vẫn ghép được; (c) JPEG không có RAW, đồng hồ giả tiến 2001 ms → trả `(key, null)`; trước mốc đó `ready()` rỗng; (d) hai JPEG giữ đúng thứ tự tới.
- [ ] **Step 2:** `./gradlew :ptp:test`. Kỳ vọng: FAIL.
- [ ] **Step 3:** Hiện thực. `waitForActivity` = `pollEvent(timeoutMs)`: nhận event 0xC201 thì trả về ngay, hết giờ cũng trả về. Bộ điều khiển (Task 7) luôn kiểm tra `pendingImages()` sau mỗi lần gọi, nên vẫn chạy đúng nếu máy không gửi event.
- [ ] **Step 4:** `./gradlew :ptp:test`. Kỳ vọng: PASS.
- [ ] **Step 5:** Commit `feat(ptp): driver Sony PC Remote`.

### Task 5: Driver Canon EOS

**Files:**
- Create: `ptp/src/main/kotlin/com/tetherlut/ptp/canon/CanonEosDriver.kt`, `ptp/src/main/kotlin/com/tetherlut/ptp/canon/CanonEvents.kt`
- Test: `ptp/src/test/kotlin/com/tetherlut/ptp/canon/CanonEosDriverTest.kt`, `CanonEventsTest.kt`

**Interfaces:**
- Consumes: `PtpSession`, `CameraDriver`, `CapturedImage`, `CameraSetupException`, `RawNames`, `RawPairer`, `parseObjectInfo`, `PtpCodes` (thêm hằng Canon vào `PtpCodes`).
- Produces:
  - `data class CanonObjectAdded(val handle: Int, val storageId: Int, val format: Int, val size: Long, val fileName: String)`
  - `fun parseCanonEvents(data: ByteArray): List<CanonObjectAdded>`: đọc các bản ghi theo bảng hằng số (0xC181 và 0xC1A7), bỏ qua các loại bản ghi khác theo trường size, dừng ở bản ghi type 0 hoặc hết dữ liệu. Bản ghi có size < 8 hoặc vượt quá dữ liệu thì dừng (không ném lỗi).
  - `class CanonEosDriver(session: PtpSession, clock: () -> Long = System::currentTimeMillis) : CameraDriver` với `brand = "Canon"`.

- [ ] **Step 1: Viết test thất bại** (dựng byte sự kiện bằng hàm trợ giúp trong test)
  - `parseCanonEvents 0xC181`: một bản ghi handle 0x90000001, format 0x3801, size 9_000_000, tên `"IMG_1234.JPG"`, kết thúc bằng bản ghi type 0 → một `CanonObjectAdded` đúng các trường.
  - `parseCanonEvents 0xC1A7`: cùng dữ liệu theo bố cục 64-bit → kết quả giống hệt.
  - `parseCanonEvents bỏ qua bản ghi lạ`: một bản ghi type 0xC189 (PropValueChanged) dài 20 byte đứng trước → vẫn đọc được ObjectAdded phía sau.
  - `parseCanonEvents dữ liệu cụt`: size khai báo vượt độ dài → trả danh sách các bản ghi đọc được trước đó, không ném lỗi.
  - `connect gửi đúng trình tự`: OpenSession → 0x9114(1) → 0x9115(1) → 0x9110 với data `0C 00 00 00 1C D1 00 00 02 00 00 00`.
  - `connect bị từ chối`: 0x9114 trả 0x2019 (DeviceBusy) → `CameraSetupException` có `hintVi` chứa "Wi-Fi".
  - `0x9110 lỗi không chặn kết nối`: 0x9110 trả 0x2005 → connect vẫn thành công (chỉ ghi log).
  - `nhận JPEG + RAW`: GetEvent trả ObjectAdded JPEG `IMG_1234.JPG` và CR3 `IMG_1234.CR3` → `pendingImages() == 1`, `downloadNext` gọi 0x1009 với handle của JPEG (không tải CR3), kết quả `rawFileName == "IMG_1234.CR3"`.
  - `chỉ chụp JPEG`: chỉ có JPEG, đồng hồ giả tiến 2001 ms → `pendingImages() == 1`, `rawFileName == null`.
- [ ] **Step 2:** `./gradlew :ptp:test`. Kỳ vọng: FAIL.
- [ ] **Step 3:** Hiện thực. `waitForActivity(timeoutMs)`: gọi GetEvent 0x9116, đưa kết quả vào `RawPairer`. Không có sự kiện thì nghỉ tối đa `timeoutMs` (bước 100 ms) rồi trả về. `pendingImages()` = số mục `RawPairer.ready()` đã lấy ra cộng hàng đợi nội bộ.
- [ ] **Step 4:** `./gradlew :ptp:test`. Kỳ vọng: PASS.
- [ ] **Step 5:** Commit `feat(ptp): driver Canon EOS`.

### Task 6: Driver Nikon

**Files:**
- Create: `ptp/src/main/kotlin/com/tetherlut/ptp/nikon/NikonDriver.kt`, `ptp/src/main/kotlin/com/tetherlut/ptp/nikon/NikonEvents.kt`
- Test: `ptp/src/test/kotlin/com/tetherlut/ptp/nikon/NikonDriverTest.kt`, `NikonEventsTest.kt`

**Interfaces:**
- Consumes: `PtpSession` (gồm `pollEvent` cho interrupt endpoint), `CameraDriver`, `CapturedImage`, `CameraSetupException`, `RawNames`, `RawPairer`, `parseObjectInfo`, `PtpCodes` (thêm hằng Nikon).
- Produces:
  - `data class PtpEvent(val code: Int, val params: List<Int>)`
  - `fun parseNikonCheckEvent(data: ByteArray): List<PtpEvent>` (0x90C7) và `fun parseNikonEventEx(data: ByteArray): List<PtpEvent>` (0x941C)
  - `class NikonDriver(session: PtpSession, clock: () -> Long = System::currentTimeMillis) : CameraDriver` với `brand = "Nikon"`.

- [ ] **Step 1: Viết test thất bại**
  - `parseNikonCheckEvent`: data `02 00 | 02 40 01 00 00 00 | 02 40 02 00 00 00` → hai `PtpEvent(0x4002, [1])`, `PtpEvent(0x4002, [2])`.
  - `parseNikonEventEx`: count u32 = 1, event code 0x4002, số tham số 1, tham số 7 → `PtpEvent(0x4002, [7])`.
  - `connect`: OpenSession → SetDevicePropValue 0x1016 với prop 0xD10B giá trị 0. Nếu lệnh này trả lỗi thì vẫn kết nối thành công.
  - `connect bị từ chối`: OpenSession trả 0x2019 → `CameraSetupException` có `hintVi` chứa "MTP/PTP".
  - `nhận JPEG + NEF`: CheckEvent trả ObjectAdded cho handle 1 và 2; GetObjectInfo(1) = `DSC_0001.JPG`, GetObjectInfo(2) = `DSC_0001.NEF` → `pendingImages() == 1`, `downloadNext` chỉ tải handle 1, `rawFileName == "DSC_0001.NEF"`.
  - `máy không có 0x90C7`: 0x90C7 trả 0x2005 → driver chuyển sang 0x941C và không gọi lại 0x90C7 lần nào nữa.
  - `máy không có cả hai`: cả hai trả 0x2005 → driver đọc event chuẩn bằng `session.pollEvent` (ObjectAdded 0x4002 qua interrupt endpoint) và vẫn nhận được ảnh.
- [ ] **Step 2:** `./gradlew :ptp:test`. Kỳ vọng: FAIL.
- [ ] **Step 3:** Hiện thực. Phần chờ ảnh và ghép RAW giống Task 5, dùng `RawPairer`. Giải mã dữ liệu SetDevicePropValue theo kiểu u8 cho 0xD10B.
- [ ] **Step 4:** `./gradlew :ptp:test`. Kỳ vọng: PASS.
- [ ] **Step 5:** Commit `feat(ptp): driver Nikon`.

### Task 7: Chọn driver theo hãng và bộ điều khiển kết nối

**Files:**
- Create: `ptp/src/main/kotlin/com/tetherlut/ptp/DriverRegistry.kt`, `ptp/src/main/kotlin/com/tetherlut/ptp/CameraController.kt`, `ptp/src/main/kotlin/com/tetherlut/ptp/ImageSink.kt`
- Test: `ptp/src/test/kotlin/com/tetherlut/ptp/DriverRegistryTest.kt`, `CameraControllerTest.kt`
- Modify: `ptp/build.gradle.kts` (thêm kotlinx-coroutines-core, kotlinx-coroutines-test)

**Interfaces:**
- Consumes: `CameraDriver`, `SonyDriver`, `CanonEosDriver`, `NikonDriver`, `PtpSession`, `PtpTransport`, `CapturedImage`, `CameraSetupException`, `TransportException`.
- Produces:
  - `sealed interface DriverLookup { data class Supported(val create: (PtpSession) -> CameraDriver) : DriverLookup; data class Unsupported(val messageVi: String) : DriverLookup }`
  - `object DriverRegistry { fun lookup(vendorId: Int): DriverLookup }`. Sony 0x054C, Canon 0x04A9, Nikon 0x04B0 → Supported (tạo driver tương ứng). Hãng khác → `Unsupported("Thiết bị này không phải máy ảnh được hỗ trợ")`.
  - `fun interface ImageSink { fun save(image: CapturedImage): java.io.File }`: ghi file xong mới trả về.
  - `sealed interface CameraState { object Disconnected; data class Connecting(val brand: String); data class Connected(val brand: String); data class Receiving(val fileName: String?, val done: Long, val total: Long); data class Error(val messageVi: String) }`
  - `data class ReceivedImage(val file: java.io.File, val image: CapturedImage, val elapsedMs: Long)`. `elapsedMs` tính từ lúc phát hiện ảnh chờ đến khi ghi file xong.
  - `class CameraController(scope: CoroutineScope, sink: ImageSink, logger: PtpLogger, clock: () -> Long = System::currentTimeMillis)` với `val state: StateFlow<CameraState>`, `val received: SharedFlow<ReceivedImage>`, `fun start(transport: PtpTransport, vendorId: Int)`, `fun stop()`.

- [ ] **Step 1: Viết test thất bại**
  - `DriverRegistry`: 0x054C, 0x04A9, 0x04B0 → Supported, driver tạo ra có `brand` lần lượt "Sony", "Canon", "Nikon"; 0x1234 → Unsupported (Review Focus 5).
  - `vòng nhận ảnh`: FakeTransport mô phỏng Sony có 1 ảnh chờ → `received` phát 1 `ReceivedImage`. Sink được gọi **trước** khi phát (kiểm bằng thứ tự ghi nhận trong sink giả). State đi qua Connecting → Connected → Receiving → Connected.
  - `transport lỗi giữa GetObject` (Review Focus 1): ném `TransportException` ở lần đọc thứ 3 của data phase → state = `Error("Mất kết nối máy ảnh – kiểm tra cáp và OTG")`, sink **không** được gọi, không ném exception ra ngoài scope.
  - `lỗi cài đặt máy ảnh`: `CameraSetupException` → state `Error(hintVi)`, không thử lại liên tục (connect chỉ được gọi 1 lần).
  - `stop()` đóng transport.
- [ ] **Step 2:** `./gradlew :ptp:test`. Kỳ vọng: FAIL.
- [ ] **Step 3:** Hiện thực vòng lặp trên `Dispatchers.IO` (tiêm dispatcher qua scope để test được): `connect` → lặp `{ while (pendingImages() > 0) downloadNext → sink.save → emit; waitForActivity(500) }`.
- [ ] **Step 4:** `./gradlew :ptp:test`. Kỳ vọng: PASS, toàn bộ test các task trước vẫn pass.
- [ ] **Step 5:** Commit `feat(ptp): DriverRegistry và CameraController`.

### Task 8: App Android: USB thật, lưu file, màn hình spike, xuất log

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/usb/UsbPtpTransport.kt`, `app/src/main/kotlin/com/tetherlut/app/usb/UsbCameraConnector.kt`
- Create: `app/src/main/kotlin/com/tetherlut/app/storage/AppImageSink.kt`, `app/src/main/kotlin/com/tetherlut/app/log/FileLogger.kt`
- Create: `app/src/main/kotlin/com/tetherlut/app/ui/SpikeScreen.kt`, `app/src/main/kotlin/com/tetherlut/app/ui/SpikeViewModel.kt`
- Create: `app/src/main/res/xml/device_filter.xml`, `app/src/main/res/xml/file_paths.xml`
- Modify: `app/src/main/AndroidManifest.xml`, `MainActivity.kt`
- Test: `app/src/test/kotlin/com/tetherlut/app/storage/AppImageSinkTest.kt`, `app/src/test/kotlin/com/tetherlut/app/log/FileLoggerTest.kt`

**Interfaces:**
- Consumes: `PtpTransport`, `TransportException`, `CameraController`, `CameraState`, `ReceivedImage`, `ImageSink`, `PtpLogger`, `DriverRegistry` (Task 3–7).
- Produces:
  - `class UsbPtpTransport(connection: UsbDeviceConnection, iface: UsbInterface) : PtpTransport`. Tìm endpoint bulk IN/OUT và interrupt IN của interface class 6. `bulkTransfer` trả số âm thì ném `TransportException`.
  - `class UsbCameraConnector(context: Context, onReady: (PtpTransport, vendorId: Int) -> Unit, onProblem: (String) -> Unit)`: nghe `USB_DEVICE_ATTACHED`/`DETACHED`, xin quyền USB, tìm interface PTP.
  - `class AppImageSink(dir: File) : ImageSink`: ghi vào `dir/<yyyyMMdd>/<fileName>`. Ghi qua file tạm `.part` rồi đổi tên, để crash giữa chừng không để lại file hỏng. Trùng tên thì thêm hậu tố `_1`, `_2`.
  - `class FileLogger(file: File) : PtpLogger`: mỗi dòng có thời gian `HH:mm:ss.SSS`, giới hạn 5 MB (vượt thì xoay vòng sang `log.1`).

- [ ] **Step 1: Viết test thất bại (JVM, không cần thiết bị)**
  - `AppImageSink ghi nguyên byte`: lưu `CapturedImage` 1 MB ngẫu nhiên → file có nội dung giống hệt, không còn file `.part`.
  - `AppImageSink trùng tên`: lưu 2 lần `DSC01234.JPG` → `DSC01234.JPG` và `DSC01234_1.JPG`.
  - `FileLogger xoay vòng`: ghi quá 5 MB → tồn tại `log.1`, file hiện tại < 5 MB.
- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest`. Kỳ vọng: FAIL.
- [ ] **Step 3:** Hiện thực `AppImageSink`, `FileLogger`. Chạy lại. Kỳ vọng: PASS.
- [ ] **Step 4:** Hiện thực `UsbPtpTransport`, `UsbCameraConnector`. Manifest: `uses-feature android.hardware.usb.host`; intent-filter `USB_DEVICE_ATTACHED` + `device_filter.xml` (vendor-id 1356 = Sony 0x054C, 1193 = Canon 0x04A9, 1200 = Nikon 0x04B0); `FileProvider` cho file log.
- [ ] **Step 5:** Hiện thực màn hình spike (Compose, tiếng Việt):
  ```
  Trạng thái: Đã kết nối Sony / Đang nhận DSC01234.JPG 45% / Lỗi: ...
  [ảnh vừa nhận, thu nhỏ bằng inSampleSize để hiển thị]
  Tên: DSC01234.JPG  ·  RAW: DSC01234.ARW
  Kích thước: 6000×4000 · 11,2 MB · nhận trong 1,8 s
  Số ảnh đã nhận: 12
  [Xuất log]   [Hướng dẫn cài đặt máy ảnh]
  ```
  - Khi không thấy máy ảnh: hiện "Không thấy máy ảnh. Kiểm tra: cáp OTG, bật *Kết nối OTG* trong Cài đặt (ColorOS tự tắt sau 10 phút), máy ảnh đặt USB Connection = PC Remote".
  - "Hướng dẫn cài đặt máy ảnh" chia 3 mục theo hãng. **Sony:** 4 cài đặt trong Global Constraints. **Canon:** tắt Wi-Fi/Bluetooth (khi bật, cổng USB bị khóa), tắt Auto power off, chất lượng RAW+JPEG. **Nikon:** USB = MTP/PTP, tắt kết nối Wi-Fi/SnapBridge, chất lượng RAW+JPEG. Ghi rõ: "Canon và Nikon chưa được thử trên máy thật".
  - "Xuất log" chia sẻ file log qua `Intent.ACTION_SEND` (Zalo, Gmail…).
  - Giữ màn hình sáng khi đã kết nối (`FLAG_KEEP_SCREEN_ON`).
- [ ] **Step 6:** `./gradlew :ptp:test :app:testDebugUnitTest :app:assembleDebug`. Kỳ vọng: tất cả PASS, có APK.
- [ ] **Step 7:** Commit `feat(app): màn hình spike kết nối Sony qua USB`.

### Task 9: Thử trên máy thật và ghi kết quả

**Files:**
- Create: `/home/user/tetherlut/docs/spike-a6400-ket-qua.md`
- Modify (nếu cần sửa lỗi): các file của Task 4–8

- [ ] **Step 1:** Gửi `app-debug.apk` cho người dùng (SendUserFile) kèm hướng dẫn: cài APK (cho phép "cài từ nguồn không xác định"), đặt 4 cài đặt máy ảnh, cắm cáp OTG, bật OTG trên ColorOS, mở app, chụp 1 tấm, chụp liên tiếp 5 tấm, rút cáp giữa lúc đang nhận, cắm lại, rồi bấm "Xuất log" và gửi file log.
- [ ] **Step 2:** Đọc log, điền vào `spike-a6400-ket-qua.md`:
  - Kết nối thành công hay không?
  - Thời gian nhận mỗi tấm (mục tiêu < 5 s theo spec)
  - Tên file nhận được có khớp tên trên thẻ không (spec 5.5)
  - Chụp liên tiếp có mất tấm nào không
  - Rút cáp có tự hồi phục không
- [ ] **Step 3:** Có lỗi thì quay lại task tương ứng: viết test tái hiện từ log, sửa, build APK mới, lặp lại Step 1. Không sửa mà thiếu test.
- [ ] **Step 4:** Ghi trong `spike-a6400-ket-qua.md` mục "Canon/Nikon: chưa thử thực tế; khi có máy, thử theo đúng các bước ở Step 1 và gửi log".
- [ ] **Step 5: Cổng quyết định.**
  - Đạt (nhận được ảnh gốc, < 5 s, không mất tấm): commit `docs: kết quả spike a6400`, rồi viết Kế hoạch 2.
  - Không đạt sau 3 vòng sửa: dừng lại, báo người dùng, bàn phương án khác (port libgphoto2, spec 5.3 phương án 1).
