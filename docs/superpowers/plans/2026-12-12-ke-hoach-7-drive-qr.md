# Kế hoạch 7: Google Drive + QR cho khách – Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ảnh/ảnh ghép đã Lưu tự tải lên thư mục riêng tư của buổi trên Google Drive của thợ; khách chọn nhiều ảnh trên điện thoại → "Tạo QR" → thư mục chia sẻ mới (ai có link đều xem) → QR toàn màn hình; thư mục quá hạn tự xóa.

**Architecture:** Phần thuần (yêu cầu REST Drive, phân tích phản hồi, lỗi, kế hoạch tải lên, hàng đợi, luật dọn, mã QR) ở `:edit` (`com.tetherlut.edit.drive`, `com.tetherlut.edit.qr`) và kiểm thử bằng transport giả. `:app` lo xác thực (Google Identity `AuthorizationClient`, scope `drive.file`), HTTP thật (`HttpURLConnection`, đọc ảnh từ MediaStore theo luồng), động cơ đồng bộ chạy trong tiến trình + WorkManager, giao diện Cài đặt/Khách chọn/QR. Đồng bộ là **đối chiếu**: so `Session` (mục nào `saved != null`) với trạng thái Drive đã lưu → sinh việc; nên mọi đường Lưu (ảnh, ảnh ghép, sau này video) đều tự được tải lên mà không cần móc vào từng chỗ.

**Tech Stack:** Kotlin 2.0.21, kotlinx.serialization, Compose, `com.google.android.gms:play-services-auth` (AuthorizationClient), `androidx.work:work-runtime-ktx`, `com.google.zxing:core` (mã hóa QR, thuần Java), JUnit 5 (`:edit`) / JUnit 4 (`:app`).

**Spec:** `docs/superpowers/specs/2026-12-10-app-tether-lut-qr-design.md` (mục 5.1, 5.6, 5.7) và `docs/superpowers/specs/2026-12-10-trinh-chinh-anh-ai-design.md` (mục 5.2 dòng "Sửa lại rồi bấm Lưu… trên Drive tải bản mới đè bản cũ", 5.10).

## Global Constraints

- Như kế hoạch 6: `:edit` thuần JVM, `:app` minSdk 28; giao diện tiếng Việt; không sửa ảnh gốc; ghi nguyên tử (`AtomicFiles`); lỗi nền/mạng không làm sập app; khóa render của ảnh **không đổi**.
- Lệnh: `cd /home/user/tetherlut && ./gradlew :edit:test :ptp:test :app:testDebugUnitTest` và `./gradlew :app:assembleDebug`.
- Quyền Drive tối thiểu: chỉ scope `https://www.googleapis.com/auth/drive.file`. Không dùng thư viện `google-api-client`/`google-api-services-drive` (nặng); gọi REST v3 trực tiếp.
- **Không bao giờ ghi access token vào log, URL hay thông báo lỗi**; token chỉ ở header `Authorization: Bearer`. Log chỉ ghi tên lớp lỗi và mã HTTP.
- Ảnh tải lên là **đúng file JPEG đã Lưu trong MediaStore** (đủ phân giải, giữ EXIF) – không nén lại, không thu nhỏ.
- Cấu trúc Drive: thư mục gốc `TetherLUT` → thư mục riêng tư mỗi buổi `<yyyy-MM-dd>_<tên buổi đã làm sạch>` → ảnh. Mỗi lần "Tạo QR" là **một thư mục chia sẻ mới** `Khach_<yyyy-MM-dd_HH-mm>` trong `TetherLUT`, quyền `{"role":"reader","type":"anyone"}`; ảnh được **sao chép phía server** (`files/{id}/copy`), không tải lại.
- Lưu lại một ảnh đã tải lên → **thay nội dung** file Drive cũ (cùng id, `PATCH` media), không tạo file mới.
- Hàng đợi bền vững (sống qua tắt app/mất mạng), tự thử lại khi có mạng với lùi thời gian; lỗi vĩnh viễn (ảnh đã bị xóa khỏi thư viện, hết dung lượng Drive) dừng mục đó kèm lý do tiếng Việt, không lặp vô hạn.
- Tự xóa: thư mục chia sẻ và thư mục buổi quá hạn (mặc định 7 ngày, đặt trong Cài đặt: 1–30) bị xóa khi mở app và mỗi ngày (WorkManager). Không bao giờ xóa thư mục gốc `TetherLUT`, không bao giờ xóa ảnh trong thư viện máy.
- Chưa đăng nhập / không có mạng → nút "Tạo QR" mờ kèm lý do; Lưu vẫn chạy bình thường (ảnh xếp hàng chờ).

## Review Focus

1. **Token hết hạn giữa buổi (401)** – lấy token mới một lần (không tương tác) rồi thử lại; vẫn 401 → trạng thái "Cần đăng nhập lại Drive", hàng đợi dừng, không mất việc. → Task 1, Task 4.
2. **Hết dung lượng Drive / bị giới hạn tốc độ (403 `storageQuotaExceeded` / `rateLimitExceeded`, 429)** – hết dung lượng: dừng tải lên, báo rõ; giới hạn tốc độ: lùi rồi thử lại. → Task 1, Task 2.
3. **Lưu lại ảnh khi bản trước đang tải** – bản mới thay thế việc cũ; file Drive cuối cùng là bản mới nhất, không có bản trùng. → Task 2, Task 5.
4. **Tạo QR khi vài ảnh chưa tải xong** – QR hiện ngay; ảnh còn thiếu được sao chép vào thư mục chia sẻ khi tải xong; màn QR hiện "đã có x/n ảnh". → Task 2, Task 6.
5. **App bị tắt giữa lúc tải / ảnh bị xóa khỏi thư viện** – mở lại thì tải tiếp từ đầu file đó; ảnh mất → lỗi vĩnh viễn của riêng mục đó, mục khác vẫn chạy. → Task 2, Task 5.

---

### Task 1: Lõi REST Drive (`:edit`, `com.tetherlut.edit.drive`)

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/drive/DriveTransport.kt`, `DriveApi.kt`, `DriveError.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/drive/DriveApiTest.kt`

**Interfaces:**
- Produces:
  - `class DriveBody(val contentType: String, val length: Long, val open: () -> java.io.InputStream)` và `DriveBody.json(text: String)`.
  - `data class DriveRequest(val method: String, val url: String, val headers: Map<String, String>, val body: DriveBody?)`; `data class DriveResponse(val code: Int, val headers: Map<String, String>, val body: String)` (`toString` không in body).
  - `fun interface DriveTransport { suspend fun execute(req: DriveRequest, timeoutMs: Int): DriveResponse }` – lỗi mạng ném `IOException`.
  - `fun interface TokenSource { suspend fun token(forceRefresh: Boolean): String }` – ném `DriveError.NeedsSignIn` khi cần thao tác người dùng.
  - `sealed class DriveError(val messageVi: String) : Exception(messageVi)`: `NeedsSignIn`, `Network` (thử lại được), `RateLimited` (thử lại được), `QuotaFull`, `NotFound`, `Server` (5xx, thử lại được), `BadResponse`, `Rejected(code)`. `val retryable: Boolean`. Thông báo không chứa token/URL.
  - `class DriveApi(transport: DriveTransport, tokens: TokenSource)` với: `suspend fun createFolder(name: String, parentId: String?): String`; `suspend fun uploadNew(name: String, parentId: String, body: DriveBody): String`; `suspend fun replaceContent(fileId: String, body: DriveBody)`; `suspend fun copyInto(fileId: String, parentId: String, name: String): String`; `suspend fun shareAnyoneReader(fileId: String)`; `suspend fun delete(fileId: String)` (404 coi là thành công); `suspend fun exists(fileId: String): Boolean` (`fields=id,trashed`; trashed → false); `fun folderLink(folderId: String): String` = `https://drive.google.com/drive/folders/<id>`.

- [ ] **Step 1: Viết kiểm thử hỏng** với transport giả ghi lại yêu cầu:
  - `createFolder("TetherLUT", null)` → `POST https://www.googleapis.com/drive/v3/files?fields=id`, body JSON có `"mimeType":"application/vnd.google-apps.folder"`, không có `parents`; có parent → `"parents":["p1"]`; trả `id`.
  - `uploadNew` → bước 1 `POST https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id` (metadata JSON, header `X-Upload-Content-Type: image/jpeg`, `X-Upload-Content-Length`), lấy header `Location`; bước 2 `PUT <Location>` với body ảnh → `id`. Thiếu `Location` → `BadResponse`.
  - `replaceContent("f1", …)` → `PATCH https://www.googleapis.com/upload/drive/v3/files/f1?uploadType=resumable` rồi `PUT <Location>`.
  - `copyInto` → `POST .../files/f1/copy?fields=id` body `{"name":…,"parents":["s1"]}`; `shareAnyoneReader` → `POST .../files/s1/permissions` body `{"role":"reader","type":"anyone"}`; `delete` 204 và 404 đều thành công.
  - Mọi yêu cầu có `Authorization: Bearer <tok>`; token không xuất hiện trong URL; `DriveError.toString()`/`message` không chứa token.
  - 401 lần đầu → gọi `tokens.token(forceRefresh = true)` đúng một lần rồi thử lại; 401 lần hai → `NeedsSignIn`.
  - 403 body `{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}` → `QuotaFull`; reason `rateLimitExceeded`/`userRateLimitExceeded` hoặc mã 429 → `RateLimited`; 500/503 → `Server`; `IOException` → `Network`; JSON hỏng/không có `id` → `BadResponse`; 400 khác → `Rejected(400)`.
- [ ] **Step 2: Chạy `./gradlew :edit:test --tests '*drive*'` → FAIL.**
- [ ] **Step 3: Cài đặt** theo các interface trên (kotlinx.serialization `JsonObject` với ép kiểu an toàn – sai hình dạng → `BadResponse`). Tên file trong JSON được escape đúng (dùng `JsonPrimitive`). Thời gian chờ: 30 s cho metadata, 120 s cho `PUT` ảnh.
- [ ] **Step 4: PASS; chạy `./gradlew :edit:test`.**
- [ ] **Step 5: Commit** `feat(edit): lõi REST Google Drive`.

### Task 2: Trạng thái Drive, kế hoạch tải lên, hàng đợi, luật dọn (`:edit`)

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/drive/DriveState.kt`, `UploadPlanner.kt`, `RetryPolicy.kt`, `CleanupRules.kt`, `DriveStateStore.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/drive/UploadPlannerTest.kt`, `CleanupRulesTest.kt`, `RetryPolicyTest.kt`, `DriveStateStoreTest.kt`

**Interfaces:**
- Consumes: `Session`, `Photo.saved`, `Collage.saved`, `SavedInfo(uri, renderKey, savedAtMs)` (`com.tetherlut.edit.session`), `AtomicFiles`.
- Produces:
  - `@Serializable data class DriveItem(val key: String, val driveId: String? = null, val uploadedSavedAtMs: Long = 0, val failure: String? = null, val attempts: Int = 0, val nextAttemptAtMs: Long = 0)` – `key` = `"p:<photoId>"` hoặc `"c:<collageId>"`.
  - `@Serializable data class DriveShare(val id: String, val folderId: String, val link: String, val createdAtMs: Long, val itemKeys: List<String>, val copied: Set<String> = emptySet())`.
  - `@Serializable data class DriveSessionState(val sessionId: String, val folderId: String? = null, val createdAtMs: Long, val items: Map<String, DriveItem> = emptyMap(), val shares: List<DriveShare> = emptyList(), val deleted: Boolean = false)`.
  - `@Serializable data class DriveRoot(val rootFolderId: String? = null)`.
  - `sealed interface DriveJob { val sessionId: String }`: `EnsureFolder(sessionId)`, `Upload(sessionId, key, uri, fileName, savedAtMs, replaceId: String?)`, `CopyToShare(sessionId, shareId, key, driveId)`.
  - `object UploadPlanner { fun plan(session: Session, state: DriveSessionState?, nowMs: Long): List<DriveJob> }` – thứ tự: `EnsureFolder` (nếu chưa có `folderId`) → `Upload` cho mục có `saved != null` mà `saved.savedAtMs > item.uploadedSavedAtMs`, chưa `failure`, và `nextAttemptAtMs <= nowMs` (theo thứ tự `savedAtMs` tăng dần) → `CopyToShare` cho mỗi share × key chưa có trong `copied` mà mục đã có `driveId` và đã tải bản hiện tại. Mục đã tải lần nào (`driveId != null`) → `replaceId = driveId`. Buổi `deleted` → rỗng. `fileName` = tên hiển thị (ảnh) hoặc `TetherLUT_<collageId>.jpg`.
  - `object RetryPolicy { fun nextDelayMs(attempts: Int): Long }` = 30 s × 2^(attempts−1), trần 30 phút.
  - `object CleanupRules { fun expiredShares(state: DriveSessionState, nowMs: Long, days: Int): List<DriveShare>; fun sessionFolderExpired(state: DriveSessionState, nowMs: Long, days: Int): Boolean }` – hết hạn khi `nowMs - createdAtMs >= days × 86_400_000`.
  - `class DriveStateStore(dir: File)`: `fun load(sessionId): DriveSessionState?`, `fun save(state)` (nguyên tử, một file JSON mỗi buổi `<sessionId>.json`), `fun all(): List<DriveSessionState>`, `fun loadRoot()/saveRoot(DriveRoot)`; file hỏng → bỏ qua file đó (trả null), không ném.

- [ ] **Step 1: Viết kiểm thử hỏng:**
  - Buổi 3 ảnh (2 đã Lưu), trạng thái null → `[EnsureFolder, Upload(a), Upload(b)]`; đã có `folderId` → không có `EnsureFolder`.
  - Ảnh đã tải (`uploadedSavedAtMs = 100`, `driveId = "d1"`) được Lưu lại (`savedAtMs = 200`) → `Upload(replaceId = "d1", savedAtMs = 200)`; `savedAtMs = 100` → không có việc.
  - Mục có `failure` → không sinh việc; `nextAttemptAtMs > now` → chưa sinh.
  - Ảnh ghép đã Lưu → key `c:<id>`, tên `TetherLUT_<id>.jpg`.
  - Share có 2 key, một đã tải bản hiện tại, một chưa → chỉ `CopyToShare` cho key đã tải; key đã trong `copied` → không lặp. Ảnh đang chờ tải lại bản mới (`savedAtMs > uploadedSavedAtMs`) → chưa sao chép cho tới khi tải xong.
  - `RetryPolicy`: 1 → 30 000; 2 → 60 000; 20 → 1 800 000.
  - `CleanupRules` biên đúng 7 ngày; 6 ngày 23 giờ → chưa.
  - `DriveStateStore` khứ hồi; file JSON hỏng → `load` trả null, `all()` bỏ qua.
- [ ] **Step 2: `./gradlew :edit:test --tests '*drive*'` → FAIL.**
- [ ] **Step 3: Cài đặt.**
- [ ] **Step 4: PASS; `./gradlew :edit:test`.**
- [ ] **Step 5: Commit** `feat(edit): kế hoạch tải lên Drive, hàng đợi thử lại và luật tự xóa`.

### Task 3: Mã QR (`:edit`, `com.tetherlut.edit.qr`)

**Files:**
- Modify: `edit/build.gradle.kts` (thêm `implementation("com.google.zxing:core:3.5.3")`)
- Create: `edit/src/main/kotlin/com/tetherlut/edit/qr/QrMatrix.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/qr/QrMatrixTest.kt`

**Interfaces:**
- Produces: `class QrMatrix(val size: Int, private val bits: BooleanArray) { operator fun get(x: Int, y: Int): Boolean }` và `object QrEncoder { fun encode(text: String, quietZone: Int = 4): QrMatrix }` (mức sửa lỗi M, UTF-8). Text rỗng → `IllegalArgumentException`.

- [ ] **Step 1: Viết kiểm thử hỏng:** mã hóa `https://drive.google.com/drive/folders/1AbC-xyz_09` rồi vẽ ra `IntArray` đen/trắng (mỗi ô 4 px) và giải lại bằng `com.google.zxing.qrcode.QRCodeReader` + `RGBLuminanceSource` → đúng chuỗi; viền trắng rộng `quietZone` ô ở cả 4 cạnh; `encode("")` ném lỗi.
- [ ] **Step 2: FAIL. Step 3: Cài đặt bằng `QRCodeWriter` của ZXing (hint `ERROR_CORRECTION=M`, `CHARACTER_SET=UTF-8`, `MARGIN=quietZone`). Step 4: PASS; `./gradlew :edit:test`.**
- [ ] **Step 5: Commit** `feat(edit): mã hóa QR`.

### Task 4: Xác thực Drive, HTTP thật và mục Cài đặt Drive (`:app`)

**Files:**
- Modify: `app/build.gradle.kts` (thêm `com.google.android.gms:play-services-auth:21.3.0`, `androidx.work:work-runtime-ktx:2.10.0`)
- Create: `app/src/main/kotlin/com/tetherlut/app/drive/DriveAuth.kt`, `UrlConnectionDriveTransport.kt`, `DriveSettings.kt`, `SigningInfo.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/TetherApp.kt`, `app/src/main/kotlin/com/tetherlut/app/ui/settings/SettingsScreen.kt`, `MainActivity.kt` (nhận kết quả đăng nhập)
- Test: `app/src/test/kotlin/com/tetherlut/app/drive/DriveSettingsTest.kt`, `SigningInfoTest.kt`

**Interfaces:**
- Consumes: `TokenSource`, `DriveTransport`, `DriveBody`, `DriveError` (Task 1); `cancellableBlocking` (`app/ai/Cancellable.kt`); `NetworkMonitor`.
- Produces:
  - `class DriveAuth(context, log) : TokenSource` dùng `Identity.getAuthorizationClient(context).authorize(AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE))).build())`. `token(forceRefresh)`: nếu `forceRefresh` thì `clearToken` token cũ trước; kết quả cần giải quyết (`hasResolution()`) → ném `DriveError.NeedsSignIn`. `suspend fun beginSignIn(): android.app.PendingIntent?` (null = đã có quyền). `suspend fun signOut()` (thu hồi bằng `revokeAccess` nếu có, xóa trạng thái). `val signedIn: StateFlow<Boolean>`.
  - `class UrlConnectionDriveTransport : DriveTransport` – `setFixedLengthStreamingMode(length)`, chép luồng theo khối 64 KB, kiểm tra hủy giữa các khối, đọc header `Location`; yêu cầu `method = "PATCH"` được gửi bằng `POST` + header `X-HTTP-Method-Override: PATCH` (HttpURLConnection không hỗ trợ PATCH; API Google chấp nhận header này); lỗi ném `IOException`.
  - `data class DriveSettings(val uploadOnSave: Boolean = true, val retentionDays: Int = 7)` lưu JSON nguyên tử ở `filesDir/drive/settings.json`; `retentionDays` kẹp 1..30.
  - `object SigningInfo { fun sha1Hex(certBytes: ByteArray): String }` → dạng `AA:BB:…` (in hoa); `fun currentSha1(context): String?` đọc chữ ký app (`GET_SIGNING_CERTIFICATES`).
- Cài đặt → mục **"Google Drive"**: trạng thái (Chưa đăng nhập / Đã đăng nhập / Cần đăng nhập lại), nút "Đăng nhập Google Drive" (mở PendingIntent bằng `ActivityResultContracts.StartIntentSenderForResult`) / "Đăng xuất", công tắc "Tự tải lên khi Lưu", ô số ngày tự xóa (1–30), và khối **"Cách cài đặt lần đầu"** hiện: tên gói `com.tetherlut`, SHA-1 của app (nút Sao chép), các bước: tạo project Google Cloud → bật Google Drive API → màn hình đồng ý OAuth loại External, chuyển **In production** → tạo OAuth client ID loại **Android** với tên gói + SHA-1 trên.
- Lỗi cấu hình (Google trả `DEVELOPER_ERROR`/`ApiException` mã 10) → thông báo "Chưa đăng ký app trong Google Cloud (tên gói + SHA-1) – xem Cách cài đặt lần đầu".

- [ ] **Step 1: Viết kiểm thử hỏng:** `SigningInfo.sha1Hex` của mảng byte cố định khớp SHA-1 tính sẵn; `DriveSettings` khứ hồi, `retentionDays` 0 → 1, 99 → 30, file hỏng → mặc định.
- [ ] **Step 2: FAIL. Step 3: Cài đặt** các lớp trên và mục Cài đặt; `TetherApp` thêm `driveAuth`, `driveSettings`, `driveApi` (lazy). Token không bao giờ được log.
- [ ] **Step 4: PASS; `./gradlew :app:testDebugUnitTest :app:assembleDebug`.**
- [ ] **Step 5: Commit** `feat(app): đăng nhập Google Drive và mục Cài đặt Drive`.

### Task 5: Động cơ đồng bộ Drive (`:app`)

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/drive/DriveSync.kt`, `DriveSyncWorker.kt`, `MediaStoreBody.kt`
- Modify: `TetherApp.kt` (khởi động đồng bộ, lập lịch worker), `app/src/main/kotlin/com/tetherlut/app/ui/session/SessionScreen.kt` (+ `SessionViewModel.kt`) để hiện trạng thái tải lên
- Test: `app/src/test/kotlin/com/tetherlut/app/drive/DriveSyncTest.kt`

**Interfaces:**
- Consumes: `UploadPlanner`, `DriveJob`, `DriveStateStore`, `RetryPolicy`, `DriveApi`, `DriveError` (Task 1–2); `SessionRepository.sessions`/`observe`; `NetworkMonitor.online`; `DriveSettings`.
- Produces:
  - `class DriveSync(scope, api: DriveApi, store: DriveStateStore, sessions: () -> List<Session>, bodyFor: (uri: String) -> DriveBody?, online: StateFlow<Boolean>, signedIn: StateFlow<Boolean>, settings: () -> DriveSettings, now: () -> Long, log)`.
    - `fun kick()` – chạy một vòng (gộp các lần gọi trùng; chỉ một vòng chạy cùng lúc, dùng `Mutex`).
    - `suspend fun runOnce(): SyncOutcome` (`Idle`, `Done(n)`, `Paused(reasonVi)`) – cho từng buổi: `plan` → thực hiện tuần tự; sau **mỗi** việc lưu trạng thái ngay (nguyên tử).
    - `val status: StateFlow<DriveStatus>` với `data class DriveStatus(val pending: Int, val uploading: String?, val pausedReason: String?, val failedKeys: Map<String, String>)`; `fun itemStatus(sessionId, key): ItemUpload` (`NotQueued`, `Pending`, `Done`, `Failed(reasonVi)`).
    - `suspend fun createShare(sessionId: String, keys: List<String>): DriveShare` – tạo thư mục `Khach_<yyyy-MM-dd_HH-mm>` trong thư mục gốc, `shareAnyoneReader`, lưu `DriveShare` vào trạng thái, rồi `kick()` để sao chép các mục đã tải. (Kế hoạch 8 – màn khách trên máy tính bảng – cũng gọi hàm này.)
    - `suspend fun cleanup(): Int` – xóa share và thư mục buổi hết hạn theo `CleanupRules` + `settings().retentionDays`; thư mục buổi bị xóa → `deleted = true` (không tải lại buổi đó nữa).
  - Xử lý lỗi trong vòng: `retryable` → `attempts+1`, `nextAttemptAtMs = now + RetryPolicy.nextDelayMs(attempts)`; `QuotaFull` → dừng cả vòng, `pausedReason` "Drive đã đầy – giải phóng dung lượng rồi thử lại"; `NeedsSignIn` → dừng, "Cần đăng nhập lại Google Drive"; `NotFound` khi thay nội dung → tải mới (bỏ `driveId`); thư mục buổi `NotFound` → tạo lại; `bodyFor` trả null → `failure = "Ảnh đã bị xóa khỏi thư viện"`; lỗi khác không thử lại được → `failure` = `messageVi`.
  - Chỉ chạy khi `online && signedIn && settings().uploadOnSave`; `online` chuyển true hoặc buổi đổi (`saved` mới) → `kick()`.
  - `MediaStoreBody.of(resolver, uri): DriveBody?` – độ dài từ `OpenableColumns.SIZE` (thiếu → đọc `AssetFileDescriptor.length`); không mở được → null. `image/jpeg`.
  - `DriveSyncWorker : CoroutineWorker` – ràng buộc `NetworkType.CONNECTED`; việc một lần `enqueueUniqueWork("drive-sync", KEEP)` khi còn việc mà app vào nền, và việc định kỳ 24 h `"drive-cleanup"` gọi `cleanup()` rồi `runOnce()`. `TetherApp.onCreate` gọi `cleanup()` một lần khi mở app (nền, lỗi chỉ log).
- Giao diện Buổi: mỗi ô ảnh/ảnh ghép đã Lưu có chấm nhỏ: ☁ xám (chờ tải), ☁ xanh (đã lên Drive), ⚠ đỏ (lỗi – chạm xem lý do + "Thử lại" xóa `failure`, `attempts`); thanh trên hiện "Đang tải lên Drive: n ảnh" hoặc lý do tạm dừng.

- [ ] **Step 1: Viết kiểm thử hỏng** với `DriveApi` trên transport giả + `DriveStateStore` thư mục tạm:
  - Buổi 2 ảnh đã Lưu, trạng thái rỗng → tạo thư mục gốc (một lần cho mọi buổi), thư mục buổi, 2 lần tải; trạng thái lưu `driveId` + `uploadedSavedAtMs`; vòng thứ hai không gọi mạng.
  - Lưu lại ảnh (savedAtMs mới) → một `PATCH` thay nội dung, không `POST` tải mới.
  - Ảnh thứ hai ném `IOException` → ảnh một vẫn xong; ảnh hai `attempts = 1`, `nextAttemptAtMs = now + 30 000`.
  - 403 `storageQuotaExceeded` → `Paused("Drive đã đầy…")`, không thử ảnh kế tiếp.
  - `bodyFor` null → `Failed("Ảnh đã bị xóa khỏi thư viện")`, ảnh khác vẫn tải.
  - `createShare` với 2 key (một đã tải, một chưa) → tạo thư mục + quyền; vòng sau sao chép key đã tải; sau khi key kia tải xong, vòng sau sao chép nốt; `copied` đủ 2.
  - `cleanup`: share 8 ngày tuổi bị `DELETE` và bỏ khỏi trạng thái; share 1 ngày giữ nguyên.
  - Ngoại tuyến hoặc chưa đăng nhập → `runOnce` không gọi mạng.
  - Không chuỗi log nào chứa token giả `"tok-SECRET"`.
- [ ] **Step 2: FAIL. Step 3: Cài đặt. Step 4: PASS; `./gradlew :app:testDebugUnitTest :app:assembleDebug`.**
- [ ] **Step 5: Commit** `feat(app): tự tải ảnh đã Lưu lên Google Drive`.

### Task 6: Khách chọn ảnh → Tạo QR → màn QR (`:app`)

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/ui/share/ClientPickScreen.kt`, `ClientPickViewModel.kt`, `QrScreen.kt`, `QrBitmap.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/ui/AppNav.kt` (route `pick/{sessionId}`, `qr/{sessionId}/{shareId}`), `SessionScreen.kt` (nút "Khách chọn ảnh"; danh sách "QR đã tạo")
- Test: `app/src/test/kotlin/com/tetherlut/app/ui/share/ClientPickLogicTest.kt`

**Interfaces:**
- Consumes: `DriveSync.createShare`, `DriveSync.status`/`itemStatus`, `DriveStateStore` (Task 5); `QrEncoder` (Task 3); thumbnail có sẵn (`ui/common/Thumbnails.kt`, `CollageThumbnails`).
- Produces:
  - `object ClientPickLogic { fun pickable(session: Session): List<String>` (key các ảnh + ảnh ghép đã Lưu, theo thứ tự cảnh rồi thời gian; ảnh bị bộ lọc ảnh hỏng đánh dấu **vẫn hiện** vì thợ đã chủ động Lưu); `fun createDisabledReason(online: Boolean, signedIn: Boolean, selected: Int): String?` → "Chưa đăng nhập Google Drive" / "Không có mạng" / "Chưa chọn ảnh" / null; `fun progress(share: DriveShare): Pair<Int, Int>` (đã sao chép, tổng) }`.
  - `QrBitmap.render(m: QrMatrix, sizePx: Int): Bitmap` (đen trên trắng, mỗi ô nguyên số px).
- Màn **Khách chọn ảnh**: lưới ảnh đã Lưu của buổi, chạm để chọn nhiều (dấu ✓ lớn), "Chọn hết"/"Bỏ chọn", nút dưới "Tạo QR (n ảnh)" (mờ + lý do theo `createDisabledReason`). Bấm → vòng quay "Đang tạo thư mục…" → mở màn QR. Lỗi → thông báo tiếng Việt, ở lại màn chọn.
- Màn **QR**: QR lớn giữa màn hình (cạnh ≈ 80% cạnh ngắn), giữ màn hình sáng, chữ "Quét để tải ảnh", "Đã có x/n ảnh" (cập nhật theo `status`), "Ảnh sẽ tự xóa sau N ngày" (N = `retentionDays`), nút "Sao chép link", "Xong".
- Màn Buổi: nút "Khách chọn ảnh" và mục "QR đã tạo" (mỗi dòng: giờ tạo, số ảnh, chạm → mở lại màn QR; share đã hết hạn không hiện).

- [ ] **Step 1: Viết kiểm thử hỏng** cho `ClientPickLogic`: chỉ mục đã Lưu được chọn; ảnh ghép đã Lưu có trong danh sách với key `c:`; thứ tự theo cảnh; lý do mờ theo đúng thứ tự ưu tiên (chưa đăng nhập trước không có mạng); `progress` đếm `copied ∩ itemKeys`.
- [ ] **Step 2: FAIL. Step 3: Cài đặt. Step 4: PASS; `./gradlew :app:testDebugUnitTest :app:assembleDebug`.**
- [ ] **Step 5: Commit** `feat(app): khách chọn ảnh, tạo QR thư mục Drive chia sẻ`.
