# Kế hoạch 8: Màn hình khách trên máy tính bảng – Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Điện thoại phục vụ một trang web trong mạng nội bộ (điểm phát Wi-Fi của điện thoại hoặc Wi-Fi chung) để máy tính bảng bất kỳ mở bằng trình duyệt, không cài app: khách xem ảnh đã Lưu của Buổi đang mở (ảnh mới hiện tức thì), chọn nhiều ảnh, bấm "Lấy ảnh" → điện thoại tạo thư mục Drive chia sẻ → QR hiện trên máy tính bảng.

**Architecture:** Phần thuần ở `:edit` (`com.tetherlut.edit.tablet`): PIN/token, chọn địa chỉ mạng, QR Wi-Fi, trạng thái màn khách (`TabletHub`: ảnh hiện, ảnh chọn, QR), giao thức JSON, bộ định tuyến, máy chủ HTTP + WebSocket (NanoHTTPD) và trang web tĩnh trong `resources/tablet/` – kiểm thử JUnit 5, có kiểm thử mở cổng thật trên `127.0.0.1`. `:app` dựng bản xem trước từ JPEG đã Lưu, nối Buổi đang mở + cờ ảnh hỏng + Drive vào `TabletHub` (`TabletBridge`), chạy máy chủ trong foreground service và có màn "Màn khách" trên điện thoại (QR Wi-Fi, QR địa chỉ, PIN, số ảnh khách đang chọn). Tạo QR dùng lại `DriveSync.createShare` của kế hoạch 7.

**Tech Stack:** Kotlin 2.0.21, kotlinx.serialization, kotlinx-coroutines 1.9.0, `org.nanohttpd:nanohttpd:2.3.1` + `org.nanohttpd:nanohttpd-websocket:2.3.1`, ZXing (`QrEncoder` có sẵn), Compose, foreground service loại `connectedDevice`, HTML/CSS/JS thuần, JUnit 5 (`:edit`) / JUnit 4 (`:app`).

**Spec:** `docs/superpowers/specs/2026-12-10-app-tether-lut-qr-design.md` (mục 5.8; đọc cùng 5.2, 5.6, 5.7, 5.9, 6) và `docs/superpowers/specs/2026-12-10-trinh-chinh-anh-ai-design.md` (mục 5.2 "Quan hệ với luồng Chụp/Lưu", 5.8 "Màn khách chọn có tùy chọn ẩn ảnh bị đánh dấu", 7).

## Global Constraints

- Như kế hoạch 7: `:edit` thuần JVM (JUnit 5), `:app` minSdk 28 / targetSdk 35 (JUnit 4, không Robolectric); giao diện tiếng Việt; không sửa ảnh gốc lẫn ảnh đã Lưu; ghi nguyên tử (`AtomicFiles`); lỗi nền/mạng không làm sập app.
- Lệnh: `cd /home/user/tetherlut && ./gradlew :edit:test :ptp:test :app:testDebugUnitTest` và `./gradlew :app:assembleDebug`.
- Màn khách chỉ hiện ảnh và ảnh ghép **đã Lưu** (`saved != null`) của **Buổi đang mở** (`Settings.activeSessionId`); đổi Buổi → màn khách trống ngay (spec 5.8: "Chỉ hiện ảnh của khách hiện tại; 'Khách mới' trên điện thoại làm trống màn khách").
- Không bao giờ gửi ảnh gốc hay file đủ phân giải qua máy chủ: chỉ bản xem trước dựng từ JPEG đã Lưu, cạnh dài **2048 px** (xem lớn, ≈2,8 MP – spec "~2–3MP") và **512 px** (lưới), JPEG chất lượng 85, cache ở `cacheDir/tablet/`.
- Chỉ mạng nội bộ: máy chủ bind vào **một** địa chỉ IPv4 riêng (10/8, 172.16/12, 192.168/16) của giao diện điểm phát/Wi-Fi; không bao giờ `0.0.0.0`, IPv6 hay giao diện mạng di động. Yêu cầu có `Host` khác `<địa chỉ>:<cổng>` hoặc IP nguồn ngoài dải riêng/loopback/link-local → 403.
- PIN 6 chữ số; token là cookie `tl_token` (`Path=/; HttpOnly; SameSite=Strict; Max-Age=2592000`). PIN, token và header `Cookie` **không bao giờ** nằm trong URL hay log. Chỉ `/`, `/index.html`, `/app.js`, `/app.css`, `/api/login` không cần token.
- Ảnh và API trả `Cache-Control: no-store` (máy tính bảng dùng chung cho nhiều khách).
- Trang web không tải gì từ Internet (máy tính bảng không có mạng ngoài), không thư viện; JS chỉ cú pháp ES2017, không `?.`, `??`, `import`; chữ cơ bản ≥ 22 px, nút cao ≥ 64 px; thao tác chỉ có xem, chọn, lấy ảnh (spec 5.8).
- Tạo QR chỉ qua `DriveSync.createShare(sessionId, keys)`; nội dung QR là link thư mục (`ClientPickLogic.shareLink`).
- Mất kết nối máy tính bảng không ảnh hưởng chụp/Lưu (spec 5.8): máy chủ chạy ngoài Main; mọi lỗi trong máy chủ (kể cả `Throwable`) chỉ ghi log rồi trả 500 hoặc đóng socket.
- Chỉ `:edit` phụ thuộc NanoHTTPD; kiểu của NanoHTTPD không lộ ra API công khai của `:edit`.

## Quyết định

- Ruling: Thư viện máy chủ là NanoHTTPD 2.3.1 + nanohttpd-websocket 2.3.1 (hai jar ≈73 KB, không phụ thuộc thêm, chỉ API Java 6, chạy trên Android nhiều năm). Không chọn Ktor server CIO 3.0.3 dù khớp Kotlin 2.0.21/coroutines 1.9.0: kéo theo ≈5,9 MB jar (kotlin-reflect 3 MB, typesafe-config, jansi) và Android không phải nền máy chủ Ktor được kiểm thử chính thức, trong khi ở đây không có máy thật/Robolectric để bắt lỗi chỉ xảy ra trên Android. Điểm yếu "không phát hành từ 2016" được bù bằng: tự đọc thân POST ≤ 4 KB (không dùng `parseBody`/multipart), giới hạn luồng và socket, tắt tra DNS ngược, chỉ phục vụ mạng nội bộ sau PIN.
- Ruling: Máy chủ **không** dừng khi đổi Buổi / "Buổi mới": spec 5.8 nói "Khách mới" làm trống màn khách (kết nối vẫn giữ), trái với chỉ đạo "dừng máy chủ khi phiên khách kết thúc" → theo spec. Màn khách luôn theo Buổi đang mở; đổi Buổi → bỏ ảnh, bỏ lựa chọn, bỏ QR đang hiện.
- Ruling: Máy chủ chạy trong foreground service loại `connectedDevice` (quyền `FOREGROUND_SERVICE_CONNECTED_DEVICE`, điều kiện bắt buộc `CHANGE_WIFI_STATE`) kèm partial wake lock, nên vẫn chạy khi app ở nền hoặc tắt màn hình. Dừng khi: thợ bấm Tắt (trong app hoặc trên thông báo), 30 phút liền không có máy tính bảng nào nối, hoặc tiến trình chết; không tự bật lại khi mở app. Không dùng `dataSync` (Android 15 giới hạn 6 giờ/ngày với targetSdk 35) hay `specialUse`.
- Ruling: Ảnh bị đánh dấu hỏng bị ẩn trên máy tính bảng theo mặc định nhưng qua công tắc "Ẩn ảnh bị đánh dấu hỏng" (mặc định bật), vì spec AI 5.8 ghi "Màn khách chọn có **tùy chọn** ẩn ảnh bị đánh dấu" (chỉ đạo nói ẩn hẳn → theo spec). Màn Khách chọn trên điện thoại (kế hoạch 7) giữ nguyên: vẫn hiện.
- Ruling: Màn khách hiện **bản đã Lưu** (dựng từ JPEG trong MediaStore), không phải bản dựng theo thông số hiện tại; "đổi LUT trên điện thoại → ảnh trên màn khách cập nhật" (spec gốc 5.8) xảy ra khi thợ Lưu lại, theo spec AI 5.2 ("Ảnh đã Lưu giữ nguyên như lúc Lưu… Sửa lại rồi bấm Lưu lần nữa → thay bản đã lưu"). Vì thế không dùng `Thumbnails` (dựng từ ảnh gốc + thông số hiện tại) cho máy tính bảng, chỉ làm theo cách ghi cache của nó (`.part` rồi đổi tên, xóa bản cũ, tối đa 2 lượt dựng).
- Ruling: Bản xem trước có hai cỡ, 2048 px và 512 px, JPEG 85, dựng một lần cho cả hai cỡ; chỉ giữ cache của Buổi đang hiện.
- Ruling: PIN 6 chữ số giữ nguyên tới khi thợ bấm "Đổi PIN" (đổi PIN thu hồi mọi máy tính bảng); máy tính bảng đã nhập PIN giữ cookie 30 ngày nên lần sau tự vào lại. Sai 5 lần liền từ một IP → khóa IP đó 60 giây; từ 30 lần sai trong 60 giây gần nhất trên toàn máy chủ → từ chối mọi lần nhập cho tới khi số đó dưới 30.
- Ruling: Cổng cố định 8765 (bận thì thử 8766–8775) để trang đã mở tự nối lại sau khi máy chủ khởi động lại. Nếu IP điểm phát đổi (Android 11+ có thể đổi dải mỗi lần bật điểm phát) thì máy tính bảng quét lại QR địa chỉ và nhập lại PIN (cookie gắn theo địa chỉ).
- Ruling: QR Wi-Fi cần thợ nhập tên + mật khẩu Wi-Fi một lần (Android không cho app đọc cấu hình điểm phát); mật khẩu lưu mã hóa bằng `KeystoreSecretStore`. Không dùng LocalOnlyHotspot vì tên/mật khẩu đổi mỗi lần bật → máy tính bảng không tự nối lại được.
- Ruling: Mọi thao tác của khách (chọn, Lấy ảnh, Xong) đi qua WebSocket; máy chủ đẩy toàn bộ trạng thái (`TabletSnapshot`) mỗi khi có thay đổi, trang vẽ lại theo khóa → nối lại là đồng bộ ngay (spec 5.8 "nối lại thì màn khách tự đồng bộ"). Lựa chọn của khách giữ ở điện thoại để điện thoại "hiện số ảnh khách chọn".
- Ruling: Lưới máy tính bảng gồm ảnh **và** ảnh ghép đã Lưu, cùng thứ tự với `ClientPickLogic.pickable` của kế hoạch 7.

## Review Focus

1. **Thợ mở Buổi khác / bấm "+ Buổi mới" khi khách đang chọn hoặc đang chờ tạo QR** – màn khách trống ngay; QR của Buổi cũ về muộn không bao giờ hiện cho khách mới. → Task 2, Task 4.
2. **Điểm phát tắt rồi bật lại, IP đổi, Wi-Fi chập chờn** – máy chủ mở lại trên địa chỉ mới cùng cổng, trang tự nối lại và đồng bộ, app không sập. → Task 1, Task 3.
3. **Người lạ cùng mạng đoán PIN hoặc gọi thẳng URL ảnh** – 401/429, không thấy ảnh, không làm khóa máy tính bảng đã vào. → Task 1, Task 3.
4. **Ảnh đã Lưu bị xóa khỏi thư viện / JPEG hỏng** – máy chủ trả 404 (không 500), ô hiện "Ảnh không còn", các ảnh khác vẫn hiện. → Task 3 (kiểm thử); phía Android cài ở Task 4 Step 4 (mọi lỗi → null).
5. **Buổi 300+ ảnh trên máy tính bảng cũ** – lưới dùng ảnh 512 px tải lười; Lưu thêm một ảnh chỉ dựng xem trước ảnh đó, không dựng lại cả buổi. → Task 3, Task 4.

---

### Task 1: PIN, token, địa chỉ mạng, QR Wi-Fi (`:edit`, `com.tetherlut.edit.tablet`)

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/tablet/TabletPin.kt` (`TabletPin`, `PinGuard`), `TabletAuthStore.kt`, `LanAddress.kt`, `WifiQr.kt`, `TabletIdle.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/tablet/TabletPinTest.kt`, `PinGuardTest.kt`, `TabletAuthStoreTest.kt`, `LanAddressTest.kt`, `WifiQrTest.kt`, `TabletIdleTest.kt`

**Interfaces:**
- Consumes: `AtomicFiles`, `EditJson` (`com.tetherlut.edit`); `QrEncoder` (chỉ trong kiểm thử).
- Produces:
  - `object TabletPin { const val LENGTH = 6; fun generate(random: java.security.SecureRandom): String; fun matches(expected: String, given: String): Boolean }` – `matches` bỏ khoảng trắng hai đầu của `given`, đòi đúng 6 chữ số ASCII, so bằng `MessageDigest.isEqual`.
  - `class PinGuard(now: () -> Long, perRemoteMax: Int = 5, lockMs: Long = 60_000, globalMax: Int = 30, globalWindowMs: Long = 60_000) { fun lockedForMs(remote: String): Long; fun failed(remote: String); fun succeeded(remote: String) }` – 0 = được thử; các hàm `@Synchronized`.
  - `@Serializable data class TabletAuthState(val pin: String, val tokens: List<String> = emptyList())`; `class TabletAuthStore(file: File, random: SecureRandom = SecureRandom(), log: (String) -> Unit = {}) { fun state(): TabletAuthState; fun issueToken(): String; fun isValid(token: String?): Boolean; fun resetPin(): TabletAuthState }` – tệp thiếu/hỏng/PIN sai dạng → PIN mới, không token, ghi lại; token = 32 ký tự hex thường (16 byte); giữ 8 token mới nhất; ghi nguyên tử; thread-safe.
  - `data class NetIf(val name: String, val ipv4: String, val up: Boolean, val loopback: Boolean)`; `object LanAddress { fun isPrivate(ip: String): Boolean; fun pick(ifs: List<NetIf>): NetIf?; fun url(ip: String, port: Int): String }`.
  - `object WifiQr { fun payload(ssid: String, password: String?): String }`.
  - `object TabletIdle { const val IDLE_STOP_MS = 1_800_000L; fun shouldStop(clients: Int, lastActiveAtMs: Long, nowMs: Long, idleMs: Long = IDLE_STOP_MS): Boolean }` – true ⇔ `clients == 0 && nowMs - lastActiveAtMs >= idleMs`.

- [ ] **Step 1: Viết kiểm thử hỏng:**
  - `TabletPinTest`: `generate` 1 000 lần (`SecureRandom.getInstance("SHA1PRNG")` đặt seed 1) → mọi mã khớp `^[0-9]{6}$` và có ít nhất một mã bắt đầu bằng `0`; `matches("012345", " 012345 ")` true; `matches("012345", "12345")`, `matches("012345", "01234５")` (chữ số toàn chiều rộng), `matches("012345", "abcdef")`, `matches("012345", "")` false.
  - **(Review Focus 3)** `PinGuardTest` (đồng hồ giả): 4 lần `failed("a")` → `lockedForMs("a") == 0`; lần 5 → `60_000`; sau 59 999 ms → `1`; sau 60 000 ms → `0` và phải sai thêm 5 lần mới khóa lại; `succeeded("a")` xóa đếm; khóa của `"a"` không ảnh hưởng `"b"`. Toàn máy chủ: sai lúc t = 0, 1 000, …, 29 000 từ 30 IP khác nhau → tại t = 30 000 `lockedForMs("moi") == 30_000`; tại t = 60 000 → `0`.
  - `TabletAuthStoreTest` (thư mục tạm, random seed cố định): chưa có tệp → `state().pin` 6 chữ số và tệp được tạo; store mới cùng tệp → cùng PIN; `issueToken()` khớp `^[0-9a-f]{32}$`, `isValid(token)` true, `isValid(null)`, `isValid("")`, `isValid("x")` false; phát 9 token → token đầu false, 8 token sau true; `resetPin()` → PIN khác PIN cũ, mọi token cũ false; tệp `"{"` → PIN mới, không ném; tệp `{"pin":"12ab"}` → PIN mới.
  - **(Review Focus 2)** `LanAddressTest`: `isPrivate` true cho `10.1.2.3`, `172.16.0.1`, `172.31.255.255`, `192.168.43.1`, `127.0.0.1`, `169.254.1.1`; false cho `172.32.0.1`, `100.64.0.1`, `8.8.8.8`, `192.0.0.4`, `::1`, `abc`. `pick([rmnet_data0 100.70.1.2, wlan0 192.168.1.20, ap0 192.168.43.1])` → `ap0`; `pick([wlan0 192.168.1.20, swlan0 10.0.0.1])` → `swlan0`; chỉ `wlan0` → `wlan0`; chỉ `lo`, giao diện `up = false`, `rmnet0`, `ccmni0`, `tun0`, `v4-rmnet0` → null; `wlan0 100.64.0.5` → null. `url("192.168.43.1", 8765) == "http://192.168.43.1:8765/"`.
  - `WifiQrTest`: `payload("TetherLUT", "matkhau123") == "WIFI:T:WPA;S:TetherLUT;P:matkhau123;;"`; `payload("Quán;Cà:phê", "a\\b,\"c") == "WIFI:T:WPA;S:Quán\\;Cà\\:phê;P:a\\\\b\\,\\\"c;;"` (thoát `\ ; , : "` bằng `\`); `payload("Open", null)` và `payload("Open", "")` == `"WIFI:T:nopass;S:Open;;"`; `payload("  ", "x")` ném `IllegalArgumentException`; mã hóa payload bằng `QrEncoder` rồi giải lại bằng ZXing (như `QrMatrixTest`) ra đúng chuỗi.
  - `TabletIdleTest`: `shouldStop(0, 0, 1_800_000)` true; `shouldStop(0, 0, 1_799_999)` false; `shouldStop(1, 0, 36_000_000)` false.
- [ ] **Step 2: `./gradlew :edit:test --tests 'com.tetherlut.edit.tablet.*'` → FAIL (lớp chưa có).**
- [ ] **Step 3: Cài đặt.** `pick`: chỉ giao diện `up`, không loopback, IPv4 `isPrivate` nhưng không phải 127/8 hay 169.254/16, tên không bắt đầu bằng `rmnet`, `ccmni`, `pdp`, `tun`, `ppp`, `v4-`, `clat`, `dummy`, `lo`; ưu tiên 0 = tên bắt đầu `ap`, `swlan`, `softap` hoặc đúng `wlan1` (điểm phát), 1 = `wlan*`/`eth*`, 2 = còn lại; hòa thì theo tên.
- [ ] **Step 4: PASS; `./gradlew :edit:test`.**
- [ ] **Step 5: Commit** `feat(edit): PIN, token, địa chỉ mạng nội bộ và QR Wi-Fi cho màn khách`.

### Task 2: Trạng thái màn khách, giao thức, QR SVG, kích thước xem trước (`:edit`)

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/tablet/TabletProtocol.kt`, `TabletVisibility.kt`, `TabletHub.kt`, `PreviewSizing.kt`, `edit/src/main/kotlin/com/tetherlut/edit/qr/QrSvg.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/tablet/TabletProtocolTest.kt`, `TabletVisibilityTest.kt`, `TabletHubTest.kt`, `PreviewSizingTest.kt`, `edit/src/test/kotlin/com/tetherlut/edit/qr/QrSvgTest.kt`

**Interfaces:**
- Consumes: `Session`, `Photo.saved`, `Collage.saved`, `SavedInfo` (`com.tetherlut.edit.session`); `QualityFlag` (`com.tetherlut.edit.quality`); `QrMatrix`, `QrEncoder`.
- Produces:
  - `@Serializable data class TabletItem(val key: String, val v: Long)` – `key` như Drive (`p:<photoId>`/`c:<collageId>`), `v` = `saved.savedAtMs`.
  - `@Serializable enum class ShareState { @SerialName("creating") CREATING, @SerialName("ready") READY, @SerialName("failed") FAILED }`; `@Serializable data class TabletShareView(val state: ShareState, val shareId: String? = null, val copied: Int = 0, val total: Int = 0, val retentionDays: Int = 0, val message: String? = null)`.
  - `@Serializable data class TabletSnapshot(val sessionId: String? = null, val items: List<TabletItem> = emptyList(), val selected: List<String> = emptyList(), val share: TabletShareView? = null)`.
  - `sealed interface ClientMessage { data class Select(val sessionId: String, val keys: List<String>); data class Take(val sessionId: String); data object Done; data object Dismiss }`.
  - `object TabletProtocol { fun encode(s: TabletSnapshot): String; fun decode(text: String): ClientMessage? }` – `encode` = JSON của snapshot cộng `"type":"state"`, ghi cả giá trị mặc định và `null`. `decode` nhận `{"type":"select","sessionId":…,"keys":[…]}`, `{"type":"take","sessionId":…}`, `{"type":"done"}`, `{"type":"dismiss"}`; JSON hỏng, thiếu/sai kiểu trường, `type` lạ, chuỗi > 65 536 ký tự hoặc > 2 000 khóa → null, không ném.
  - `object TabletVisibility { fun items(session: Session, pickable: List<String>, flags: Map<String, Set<QualityFlag>>, hideFlagged: Boolean): List<TabletItem> }` – giữ thứ tự `pickable`; bỏ khóa không có trong buổi hoặc không còn `saved`; `hideFlagged` → bỏ `p:<id>` có `flags[id]` khác rỗng; `c:` không bao giờ bị ẩn.
  - `sealed interface TabletShareResult { data class Ready(val shareId: String, val total: Int, val retentionDays: Int); data class Failed(val messageVi: String) }`.
  - `class TabletHub(scope: CoroutineScope, createShare: suspend (sessionId: String, keys: List<String>) -> TabletShareResult, log: (String) -> Unit) { val snapshot: StateFlow<TabletSnapshot>; fun setGallery(sessionId: String?, items: List<TabletItem>); fun onClientMessage(text: String); fun updateShareProgress(shareId: String, copied: Int, total: Int) }` – gọi được từ nhiều luồng.
  - `object QrSvg { fun render(m: QrMatrix): String }`.
  - `enum class PreviewSize(val longEdge: Int, val suffix: String) { SMALL(512, "s"), LARGE(2048, "l") }`; `object PreviewSizing { fun sampleSize(w: Int, h: Int, longEdge: Int): Int; fun fit(w: Int, h: Int, longEdge: Int): Pair<Int, Int>; fun fileName(key: String, savedAtMs: Long, size: PreviewSize): String; fun isStale(name: String, key: String, savedAtMs: Long): Boolean }`.

- [ ] **Step 1: Viết kiểm thử hỏng:**
  - `TabletProtocolTest`: `encode(TabletSnapshot("s1", listOf(TabletItem("p:a", 5)), listOf("p:a"), null))` parse bằng `Json.parseToJsonElement` → `type == "state"`, `sessionId == "s1"`, `items[0].key == "p:a"`, `items[0].v == 5`, `share` là `JsonNull`; share `READY` → `"state":"ready"`. `decode` ra đúng 4 loại; `{"type":"select","sessionId":"s","keys":"p:a"}`, `"{"`, `{"type":"hack"}`, chuỗi 70 000 ký tự, `select` có 2 001 khóa → null.
  - `TabletVisibilityTest`: buổi có `p:a` (Lưu, `savedAtMs` 5), `p:b` (Lưu, cờ `EYES_CLOSED`), `p:c` (chưa Lưu), `c:x` (Lưu, 9); `pickable = [p:a, p:b, c:x, p:zz]` → `hideFlagged = true`: `[TabletItem(p:a, 5), TabletItem(c:x, 9)]`; `false`: `[p:a, p:b, c:x]`; `flags[b]` rỗng (đã bỏ đánh dấu) → `p:b` hiện; `p:zz` không có trong buổi → bỏ.
  - `TabletHubTest` (`runTest`, `createShare` giả đếm số lần gọi, chờ một `CompletableDeferred`):
    - `setGallery("s1", [a, b])` → `sessionId == "s1"`, 2 items, `selected` rỗng, `share` null.
    - `select` `[b, a, a, z]` → `selected == [a, b]`; `setGallery("s1", [a])` → `[a]`; `select` với sessionId `"s0"` → bỏ qua.
    - `take` khi chưa chọn → `createShare` không được gọi.
    - `take` → `CREATING`; `take` lần hai → vẫn 1 lần gọi; `select` khi `CREATING` → bỏ qua; xong `Ready("f1", 2, 7)` → `READY`, `shareId == "f1"`, `total == 2`, `retentionDays == 7`.
    - **(Review Focus 1)** `take` ở `s1`, rồi `setGallery("s2", [c])` trước khi `createShare` xong → `sessionId == "s2"`, `selected` rỗng, `share` null; `Ready` về sau → `share` vẫn null.
    - `createShare` ném `IllegalStateException` → `FAILED`, `message == "Không tạo được mã QR, thử lại"`; `take` sau đó vẫn gọi được (scope không bị hủy).
    - `Failed("Không có mạng")` → `FAILED` cùng `message`; `dismiss` → `share` null, `selected` giữ nguyên; ở `READY`, `done` → `share` null, `selected` rỗng.
    - `updateShareProgress("f1", 1, 2)` → `copied == 1`; `"f9"` → không đổi.
    - `onClientMessage("rác")` → snapshot không đổi, không ném; `setGallery` với dữ liệu như cũ → không phát giá trị mới (đếm lần phát).
  - `QrSvgTest`: `m = QrEncoder.encode("https://drive.google.com/drive/folders/1AbC")`, `N = m.size` → SVG bắt đầu `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 N N"`, có `shape-rendering="crispEdges"` và `<rect width="N" height="N" fill="#fff"/>`; mỗi ô đen `(x, y)` xuất hiện đúng một lần dạng `M{x} {y}h1v1h-1z`; số đoạn `M` bằng số ô đen.
  - `PreviewSizingTest`: `sampleSize(6000, 4000, 2048) == 2`, `(6000, 4000, 512) == 8`, `(1000, 800, 2048) == 1`, `(4096, 10, 2048) == 2`; `fit(6000, 4000, 2048) == 2048 to 1365`, `fit(4000, 6000, 2048) == 1365 to 2048`, `fit(1000, 800, 2048) == 1000 to 800` (không phóng to), `fit(5000, 1, 512) == 512 to 1`; `fileName("p:ab", 123, LARGE) == "p_ab_123_l.jpg"`; `isStale("p_ab_100_s.jpg", "p:ab", 123)` true, `isStale("p_ab_123_l.jpg", "p:ab", 123)` false, `isStale("p_abc_100_s.jpg", "p:ab", 123)` false.
- [ ] **Step 2: `./gradlew :edit:test --tests 'com.tetherlut.edit.tablet.*' --tests 'com.tetherlut.edit.qr.*'` → FAIL.**
- [ ] **Step 3: Cài đặt.** Luật `TabletHub` (cập nhật bằng `MutableStateFlow.update`, chỉ phát khi giá trị đổi):
  - `setGallery`: sessionId khác hiện tại → `selected` rỗng, `share` null (kết quả `createShare` đang chờ bị bỏ, ghi log); cùng sessionId → `selected` chỉ giữ khóa còn trong items, theo thứ tự items.
  - `Select(sid, keys)`: bỏ qua nếu `sid` ≠ hiện tại hoặc share đang `CREATING`/`READY`; giữ khóa có trong items, bỏ trùng, theo thứ tự items.
  - `Take(sid)`: bỏ qua nếu `sid` ≠ hiện tại, `selected` rỗng hoặc share `CREATING`/`READY`; đặt `CREATING`, gọi `createShare(sid, selected)` trong `scope`; chỉ áp kết quả nếu sessionId vẫn là `sid` và share vẫn `CREATING`. Ném (trừ `CancellationException`) → `FAILED("Không tạo được mã QR, thử lại")`, log tên lớp lỗi.
  - `Done` → `share` null, `selected` rỗng. `Dismiss` → chỉ khi `FAILED`: `share` null, giữ `selected`. `updateShareProgress` → chỉ khi `READY` cùng `shareId`.
  - `PreviewSizing.sampleSize`: lũy thừa 2 lớn nhất sao cho `max(w, h) / sample >= longEdge` (như `ImageLoader.decodeSampled`); `fit` làm tròn xuống, mỗi cạnh ≥ 1; `fileName` thay `:` bằng `_`; `isStale` = cùng tiền tố `<khóa>_` và đúng mẫu `<khóa>_<số>_<s|l>.jpg` nhưng số khác `savedAtMs`.
- [ ] **Step 4: PASS; `./gradlew :edit:test`.**
- [ ] **Step 5: Commit** `feat(edit): trạng thái màn khách, giao thức WebSocket và QR SVG`.

### Task 3: Máy chủ HTTP + WebSocket và trang web cho khách (`:edit`)

**Files:**
- Modify: `edit/build.gradle.kts` (thêm `implementation("org.nanohttpd:nanohttpd:2.3.1")`, `implementation("org.nanohttpd:nanohttpd-websocket:2.3.1")`)
- Create: `edit/src/main/kotlin/com/tetherlut/edit/tablet/TabletRouter.kt`, `TabletServer.kt`, `TabletAssets.kt`; `edit/src/main/resources/tablet/index.html`, `app.js`, `app.css`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/tablet/TabletRouterTest.kt`, `TabletServerTest.kt`, `TabletAssetsTest.kt`

**Interfaces:**
- Consumes: Task 1 (`TabletAuthStore`, `PinGuard`, `LanAddress.isPrivate`); Task 2 (`TabletHub`, `TabletProtocol`, `TabletSnapshot`, `ShareState`, `PreviewSize`, `QrSvg`); `QrEncoder`.
- Produces:
  - `data class TabletRequest(val method: String, val path: String, val headers: Map<String, String>, val remoteIp: String, val body: String? = null)` – khóa header chữ thường, `path` đã giải mã `%`.
  - `class TabletResponse(val status: Int, val contentType: String, val bytes: ByteArray = ByteArray(0), val file: java.io.File? = null, val headers: Map<String, String> = emptyMap())`.
  - `fun interface PreviewSource { fun file(sessionId: String, key: String, version: Long, size: PreviewSize): java.io.File? }` – gọi trên luồng máy chủ, được phép chặn.
  - `object TabletAssets { fun read(name: String): ByteArray? }` – chỉ `index.html`, `app.js`, `app.css` từ classpath `/tablet/`.
  - `class TabletRouter(auth: TabletAuthStore, guard: PinGuard, hub: TabletHub, previews: PreviewSource, shareLink: (shareId: String) -> String?, log: (String) -> Unit) { fun handle(req: TabletRequest, expectedHost: String): TabletResponse; fun webSocketRejection(req: TabletRequest, expectedHost: String): TabletResponse? }` – `null` = cho nâng cấp WebSocket.
  - `class TabletServer(router: TabletRouter, hub: TabletHub, log: (String) -> Unit, pingMs: Long = 15_000, maxSockets: Int = 8, maxThreads: Int = 16) { fun start(host: String, ports: IntRange): Int; fun stop(); fun disconnectAll(); val clients: StateFlow<Int> }` – `start` thử lần lượt các cổng, trả cổng thực (cổng 0 → cổng tạm), hết cổng → `IOException`, đang chạy → `stop()` trước; `stop` gọi nhiều lần không lỗi.

- [ ] **Step 1: Viết kiểm thử hỏng:**
  - `TabletRouterTest` (auth store thư mục tạm, `PinGuard` đồng hồ giả, `TabletHub` với `createShare` giả và gallery `s1 = [p:a v5]`, `PreviewSource` giả trả tệp tạm; `expectedHost = "192.168.43.1:8765"`, `remoteIp = "192.168.43.20"`):
    - `Host: evil.example` → 403; `remoteIp = "8.8.8.8"` → 403; `GET /` → 200 `text/html; charset=utf-8`, thân chứa `/app.js`.
    - `GET /api/me` không cookie → 401; `POST /api/login {"pin":"000000"}` (sai) → 401 `{"error":"Sai mã PIN"}`; sai 5 lần → lần 6 dù PIN đúng → 429, thân chứa `thử lại sau 60 giây`, header `Retry-After: 60`; IP khác đăng nhập đúng → 200, `Set-Cookie` chứa `tl_token=`, `HttpOnly`, `SameSite=Strict`, `Max-Age=2592000`; cookie đó → `/api/me` 200. Thân login 2 000 byte hoặc JSON hỏng → 400.
    - **(Review Focus 3)** `GET /img/s1/p:a/5/s.jpg` không cookie → 401 và `PreviewSource` không được gọi; có cookie → 200 `image/jpeg`, `Cache-Control: no-store`, `file` đúng tệp giả; `/img/s0/p:a/5/s.jpg` → 404; `/img/s1/p:a/6/s.jpg` → 404; `/img/s1/p:b/5/s.jpg` (không trong items, ví dụ bị ẩn) → 404; cỡ `x.jpg` → 404.
    - **(Review Focus 4)** `PreviewSource` trả null → 404; ném `OutOfMemoryError` → 500 `{"error":"Lỗi máy chủ"}`, lần gọi kế tiếp vẫn 200.
    - `GET /qr/f1.svg` khi share `READY` `f1` và `shareLink("f1")` có link → 200 `image/svg+xml`, thân bắt đầu `<svg`; share null hoặc `f2` → 404.
    - `DELETE /` → 405; `GET /khong-co` → 404; `GET /ws` không phải nâng cấp → 400.
    - `webSocketRejection`: đúng cookie → null; không cookie → 401; `Host` sai → 403; đường dẫn `/khac` → 404.
    - Không dòng log nào chứa PIN hiện tại hay token đã phát.
  - `TabletServerTest` (`start("127.0.0.1", 0..0)`, `java.net.http.HttpClient` và `WebSocket` của JDK):
    - `GET /` → 200; đăng nhập lấy cookie; mở WebSocket `/ws` không cookie → bắt tay thất bại; có cookie (`header("Cookie", …)`) → tin đầu tiên có `"type":"state"` và `"sessionId":"s1"`; `hub.setGallery("s1", …)` thêm ảnh → nhận tin `state` mới trong 2 s; gửi `{"type":"select","sessionId":"s1","keys":["p:a"]}` → `hub.snapshot.value.selected == ["p:a"]` trong 2 s; `clients.value` = 1, sau khi đóng → 0.
    - `GET /img/s1/p:a/5/l.jpg` → đúng từng byte của tệp giả.
    - **(Review Focus 2)** `stop()` rồi `start("127.0.0.1", p..p)` với đúng cổng `p` vừa dùng → thành công; cookie cũ vẫn cho `/api/me` 200; `disconnectAll()` → `clients.value == 0`.
    - Cổng đầu của dải đang bị một `ServerSocket` khác giữ → `start` trả cổng kế tiếp.
    - `maxSockets = 8`, mở 9 WebSocket → `clients.value <= 8` và socket thứ 9 bị đóng.
  - `TabletAssetsTest`: đọc được 3 tệp, tổng < 64 KB; không tệp nào chứa `http://` hay `https://`; `index.html` có `lang="vi"`, chỉ tải `/app.css` và `/app.js`; `app.js` không chứa `?.`, `??`, `import `; **(Review Focus 5)** `app.js` có `loading` `lazy` và đường ảnh lưới kết thúc `/s.jpg`.
- [ ] **Step 2: `./gradlew :edit:test --tests 'com.tetherlut.edit.tablet.*'` → FAIL.**
- [ ] **Step 3: Cài đặt `TabletRouter`** theo bảng (kiểm `Host` và IP nguồn trước mọi thứ; đường cần token mà thiếu/sai → 401 `{"error":"Cần nhập mã PIN"}`; phương thức khác GET/POST → 405; JSON là `application/json; charset=utf-8`; mọi phản hồi trừ tài nguyên tĩnh có `Cache-Control: no-store`; `handle` không bao giờ ném – `Throwable` → 500 và log tên lớp lỗi):

  | Yêu cầu | Token | Kết quả |
  |---|---|---|
  | `GET /`, `/index.html`, `/app.js`, `/app.css` | không | 200, `text/html` / `application/javascript` / `text/css` + `; charset=utf-8`, `Cache-Control: no-cache` |
  | `POST /api/login` thân `{"pin":"…"}` ≤ 1 024 byte | không | khóa → 429 `{"error":"Nhập sai nhiều lần, thử lại sau N giây"}` + `Retry-After: N` (N làm tròn lên); sai → 401 + `guard.failed`; đúng → 200 `{}` + `Set-Cookie` + `guard.succeeded` |
  | `GET /api/me` | có | 200 `{}` |
  | `GET /img/<sessionId>/<key>/<v>/<s\|l>.jpg` | có | 200 `image/jpeg` từ `previews.file` khi `sessionId` = snapshot, `key` có trong items với đúng `v`; còn lại 404 |
  | `GET /qr/<shareId>.svg` | có | 200 `image/svg+xml` = `QrSvg.render(QrEncoder.encode(link))` khi share `READY` cùng `shareId` và `shareLink` ≠ null; còn lại 404 |

- [ ] **Step 4: Cài đặt `TabletServer`** bằng một lớp con riêng của `NanoWSD(host, port)`, `start(45_000, true)`:
  - `serve`: dựng `TabletRequest` (thân POST đọc từ `session.inputStream` theo `content-length`; > 4 096 → 413, không đọc); yêu cầu WebSocket → `webSocketRejection` trước `super.serve`; phản hồi qua `newFixedLengthResponse` với một `Response.IStatus` tự dựng từ mã số (không phụ thuộc enum của NanoHTTPD), `file` → `FileInputStream` + độ dài; toàn bộ trong `try/catch (Throwable)` → 500.
  - `createClientHandler`: `ClientHandler` riêng dựng `HTTPSession` với `InetAddress.getByAddress(ip.hostAddress, ip.address)` để NanoHTTPD **không tra DNS ngược** mỗi kết nối (4G chập chờn làm tra DNS treo nhiều giây); giữ nguyên vòng `execute()`, đóng socket và `asyncRunner.closed` như bản gốc.
  - `setAsyncRunner`: tối đa `maxThreads` luồng daemon, quá thì đóng socket ngay.
  - WebSocket: quá `maxSockets` → đóng với mã 1013; `onOpen` gửi `TabletProtocol.encode(hub.snapshot.value)`; tin text → `hub.onClientMessage`; ping mỗi `pingMs`; một coroutine `Dispatchers.IO` của máy chủ thu `hub.snapshot` và gửi cho mọi socket mở; gửi lỗi → đóng và bỏ socket; `clients` = số socket mở; `stop` hủy coroutine, đóng socket, dừng NanoHTTPD.
- [ ] **Step 5: Viết trang web** (`index.html`, `app.js`, `app.css`):
  - Mở trang: `GET /api/me` → 401 → màn PIN (ô số `inputmode="numeric"` `maxlength="6"` cỡ chữ lớn, nút "Vào"); `POST /api/login` → 200 thì kết nối; 401 → "Sai mã PIN"; 429 → hiện `error`.
  - Kết nối `ws://` + `location.host` + `/ws`; mất kết nối → dải "Đang kết nối lại…", thử lại sau 1, 2, 4, 8, 10, 10… giây; trước mỗi lần thử gọi `/api/me` (401 → về màn PIN).
  - Tin `state` → vẽ lại theo khóa: giữ nguyên `<img>` khi `key` + `v` không đổi; lưới dùng `/img/<sessionId>/<encodeURIComponent(key)>/<v>/s.jpg`, `loading = 'lazy'`; ảnh lỗi → ô xám "Ảnh không còn".
  - Chạm ảnh → xem lớn (`l.jpg`), vuốt hoặc nút ◀ ▶, nút lớn "Chọn ảnh này"/"Bỏ chọn"; vòng tròn ✓ ở góc ô để chọn nhanh; mỗi lần đổi gửi `select` kèm cả danh sách.
  - Thanh dưới cố định: "Đã chọn n ảnh" + nút "Lấy ảnh (n)" (mờ khi n = 0) → `take`.
  - `share`: `creating` → lớp phủ "Đang tạo mã QR…"; `ready` → QR `/qr/<shareId>.svg` ≈ 70% cạnh ngắn, "Quét bằng camera điện thoại để tải ảnh", "Đã có x/n ảnh", "Ảnh sẽ tự xóa sau N ngày", nút "Xong" → `done`; `failed` → `message` + "Thử lại" (`take`) + "Quay lại" (`dismiss`).
  - `sessionId` null → "Chưa mở buổi chụp nào"; `items` rỗng → "Chưa có ảnh. Ảnh thợ lưu sẽ hiện ở đây."
  - Chạm đầu tiên gọi `requestFullscreen`/`webkitRequestFullscreen` nếu có; `<meta name="viewport" content="width=device-width, initial-scale=1, user-scalable=no">` và `<meta name="apple-mobile-web-app-capable" content="yes">`.
- [ ] **Step 6: PASS; `./gradlew :edit:test`.**
- [ ] **Step 7: Commit** `feat(edit): máy chủ HTTP/WebSocket nội bộ và trang web cho máy tính bảng`.

### Task 4: Phía điện thoại – xem trước, nối dữ liệu, chạy nền (`:app`)

**Files:**
- Modify: `app/src/main/kotlin/com/tetherlut/app/data/SessionRepository.kt` (`activeId`), `app/src/main/kotlin/com/tetherlut/app/TetherApp.kt`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`
- Create: `app/src/main/kotlin/com/tetherlut/app/tablet/TabletSettings.kt`, `TabletPreviews.kt`, `TabletBridge.kt`, `TabletController.kt`, `TabletService.kt`
- Test: `app/src/test/kotlin/com/tetherlut/app/data/SessionRepositoryTest.kt` (thêm), `app/src/test/kotlin/com/tetherlut/app/tablet/TabletBridgeTest.kt`, `TabletSettingsTest.kt`

**Interfaces:**
- Consumes: Task 1–3; `DriveSync.createShare/status/shares`, `DriveStatus`, `DriveShare`, `DriveError.NeedsSignIn`; `ClientPickLogic.pickable/createDisabledReason/progress/shareLink`; `QualityRunner.flags`; `DriveSettingsStore.flow`; `NetworkMonitor.online`; `DriveAuth.signedIn`; `ImageLoader.applyOrientation`; `KeystoreSecretStore`.
- Produces:
  - `SessionRepository.activeId: StateFlow<String?>` – cập nhật khi nạp, trong `setActive`, `activeSessionId()` và `delete`.
  - `data class TabletSettings(val hideFlagged: Boolean = true, val wifiSsid: String = "")`; `class TabletSettingsStore(file: File, log: (String) -> Unit) { val flow: StateFlow<TabletSettings>; fun ensureLoaded(); fun update(change: (TabletSettings) -> TabletSettings): TabletSettings }` (như `DriveSettingsStore`; `wifiSsid` bỏ khoảng trắng hai đầu; tệp hỏng → mặc định).
  - `class TabletPreviews(resolver: ContentResolver, dir: File, log: (String) -> Unit) { fun file(sessionId: String, key: String, saved: SavedInfo, size: PreviewSize): File?; fun warm(sessionId: String, items: List<Pair<String, SavedInfo>>); fun retainOnly(sessionId: String?) }`.
  - `class TabletBridge(scope: CoroutineScope, activeId: StateFlow<String?>, sessionOf: (String) -> StateFlow<Session?>, flagsOf: (String) -> StateFlow<Map<String, Set<QualityFlag>>>, settings: StateFlow<TabletSettings>, driveStatus: StateFlow<DriveStatus>, shares: (String) -> List<DriveShare>, online: StateFlow<Boolean>, signedIn: StateFlow<Boolean>, createDriveShare: suspend (String, List<String>) -> DriveShare, retentionDays: () -> Int, warm: (String, List<Pair<String, SavedInfo>>) -> Unit, retainOnly: (String?) -> Unit, notify: (String) -> Unit, log: (String) -> Unit) { fun start(hub: TabletHub): Job; suspend fun createShare(sessionId: String, keys: List<String>): TabletShareResult; fun shareLink(shareId: String): String?; fun saved(sessionId: String, key: String): SavedInfo? }`.
  - `sealed interface TabletServerState { data object Off; data object NoNetwork; data class Running(val url: String, val ip: String, val port: Int); data class Failed(val reasonVi: String) }`.
  - `class TabletController(scope: CoroutineScope, auth: TabletAuthStore, hub: TabletHub, bridge: TabletBridge, server: TabletServer, interfaces: () -> List<NetIf>, now: () -> Long, log: (String) -> Unit) { val state: StateFlow<TabletServerState>; val clients: StateFlow<Int>; val selectedCount: StateFlow<Int>; val pin: StateFlow<String>; fun resetPin(); suspend fun run(onIdle: () -> Unit) }`.
  - `class TabletService : Service` với `companion object { fun start(context: Context); fun stop(context: Context) }`.
  - `TetherApp`: `tabletSettings: TabletSettingsStore` (`files/tablet/settings.json`), `wifiSecret: SecretStore` (`KeystoreSecretStore(File(filesDir, "tablet/wifi.bin"))`), `tablet: TabletController` (lazy; `TabletHub(scope, bridge::createShare, ::log)`, `TabletAuthStore(File(filesDir, "tablet/auth.json"))`, `PinGuard(System::currentTimeMillis)`, `PreviewSource { sid, key, v, size -> bridge.saved(sid, key)?.takeIf { it.savedAtMs == v }?.let { previews.file(sid, key, it, size) } }`, `TabletPreviews(contentResolver, File(cacheDir, "tablet"), ::log)`).

- [ ] **Step 1: Viết kiểm thử hỏng:**
  - `SessionRepositoryTest`: `setActive("b")` → `activeId.value == "b"`; `delete` buổi đang mở → `null`; repository mới đọc `Settings.activeSessionId = "a"` → sau `load()` `activeId.value == "a"`; `activeSessionId()` phải tạo buổi mới → `activeId.value` = id mới.
  - `TabletSettingsTest`: khứ hồi; `wifiSsid = "  Quán  "` → `"Quán"`; tệp hỏng → `TabletSettings()` (`hideFlagged == true`).
  - `TabletBridgeTest` (`MutableStateFlow` giả, `retentionDays = { 7 }`, `TabletHub` thật trên scope kiểm thử, `runBlocking` + chờ có hạn):
    - Buổi `s1`: `p:a` (Lưu, 5), `p:b` (Lưu, cờ `BLURRY`), `c:x` (Lưu) → `hub.snapshot.value.items` khóa `[p:a, c:x]`; `hideFlagged = false` → `[p:a, p:b, c:x]`.
    - **(Review Focus 1)** đang chọn `[p:a]`, `activeId` `s1` → `s2` → `sessionId == "s2"`, `selected` rỗng; `retainOnly` được gọi với `"s2"`; `activeId` null → `sessionId == null`, items rỗng.
    - **(Review Focus 5)** lần đầu `warm` nhận cả 2 mục; Lưu lại `p:a` (`savedAtMs` 5 → 9) → item `v == 9` và lần `warm` kế nhận đúng `[p:a]`.
    - `createShare("s1", [p:a, c:x])`: `signedIn = false` → `Failed("Chưa đăng nhập Google Drive")` và `createDriveShare` không được gọi; `online = false` → `Failed("Không có mạng")`; thành công → `Ready(share.id, 2, 7)` và `notify` đúng 1 lần với `"Khách lấy 2 ảnh – QR đang hiện trên máy tính bảng"`; ném `DriveError.NeedsSignIn()` → `Failed("Cần đăng nhập lại Google Drive trên điện thoại")`; ném `IOException` → `Failed("Không tạo được mã QR, thử lại")`.
    - Share `READY` `f1`; `shares("s1")` trả `DriveShare` có `copied` 1/2 và `driveStatus.revision` tăng → `share.copied == 1`, `share.total == 2`.
    - `shareLink("f1")` = link của share; `shareLink("f9") == null`; `saved("s1", "c:x")` = `SavedInfo` của ảnh ghép.
- [ ] **Step 2: `./gradlew :app:testDebugUnitTest --tests '*Tablet*' --tests '*SessionRepository*'` → FAIL.**
- [ ] **Step 3: Cài đặt `TabletBridge`.** `start(hub)`: kết hợp `activeId`, buổi đó, cờ của buổi đó và `settings` → `hub.setGallery(id, TabletVisibility.items(session, ClientPickLogic.pickable(session), flags, settings.hideFlagged))` trên `Dispatchers.Default` (id hoặc buổi null → `setGallery(null, emptyList())`); `activeId` đổi → `retainOnly(id)`; mỗi lần items đổi → `warm` chỉ các mục mới hoặc đổi `v`. `driveStatus` đổi và hub có share `READY` → `ClientPickLogic.progress` → `hub.updateShareProgress`. `createShare`: `createDisabledReason(online, signedIn, keys.size)` ≠ null → `Failed(lý do)`; rồi `createDriveShare` như kiểm thử; lỗi chỉ log tên lớp.
- [ ] **Step 4: Cài đặt `TabletPreviews`.** Tệp `dir/<sessionId>/<PreviewSizing.fileName(key, savedAtMs, size)>`; có sẵn → trả ngay. Chưa có → khóa theo `sessionId/key`, tối đa 2 lượt dựng cùng lúc (`java.util.concurrent.Semaphore(2)`): đọc kích thước từ `Uri.parse(saved.uri)` qua `resolver`, giải mã ARGB_8888 với `PreviewSizing.sampleSize(w, h, 2048)`, xoay theo EXIF (`ExifInterface` trên luồng mở lại, `ImageLoader.applyOrientation`), thu về `fit(…, 2048)`, JPEG 85 → `.part` → đổi tên; từ bản đó thu về 512 và ghi như vậy; xóa tệp `isStale` của khóa; recycle mọi bitmap. Mọi lỗi (`SecurityException`, `FileNotFoundException`, giải mã null, `OutOfMemoryError`) → log một lần mỗi khóa, trả null. Chỉ mở `saved.uri` để đọc. `warm` chạy tuần tự trên một luồng nền, bỏ việc của buổi cũ khi buổi đổi; `retainOnly(id)` xóa thư mục các buổi khác trong `dir`.
- [ ] **Step 5: Cài đặt `TabletController` và `TabletService`.**
  - `run(onIdle)`: chạy `bridge.start(hub)`; mỗi 10 s: `LanAddress.pick(interfaces())` (từ `NetworkInterface.getNetworkInterfaces()`, chỉ địa chỉ IPv4) → null: dừng máy chủ, `NoNetwork`; IP khác IP đang chạy → `server.start(ip, 8765..8775)` → `Running(LanAddress.url(ip, port), ip, port)`, `IOException` → `Failed("Không mở được cổng 8765–8775")`; `clients > 0` → cập nhật mốc hoạt động; `TabletIdle.shouldStop(…)` → `onIdle()`. Lỗi trong một vòng → log, chạy tiếp vòng sau. `finally` → hủy bridge, `server.stop()`, `Off`. `resetPin()` → `auth.resetPin()`, cập nhật `pin`, `server.disconnectAll()`.
  - `TabletService.onStartCommand`: action `STOP` → `stopSelf()`; còn lại → `ServiceCompat.startForeground(this, 8, thôngBáo, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)` (kênh `tablet`, `IMPORTANCE_LOW`, chữ "Màn khách đang bật", nút "Tắt" gửi `STOP`), partial wake lock tag `tetherlut:tablet`, `job = app.scope.launch { app.tablet.run { stopSelf() } }` (đã có job → không mở job thứ hai), trả `START_NOT_STICKY`. `startForeground` ném (`ForegroundServiceStartNotAllowedException`, `SecurityException`) → log, `stopSelf()`, trạng thái `Failed("Không bật được màn khách")`. `onDestroy` hủy job, nhả wake lock.
  - Manifest: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `CHANGE_WIFI_STATE` (điều kiện bắt buộc của loại `connectedDevice` từ Android 14), `WAKE_LOCK`, `POST_NOTIFICATIONS`; `<service android:name="com.tetherlut.app.tablet.TabletService" android:exported="false" android:foregroundServiceType="connectedDevice" />`.
- [ ] **Step 6: PASS; `./gradlew :app:testDebugUnitTest :app:assembleDebug`; `unzip -l app/build/outputs/apk/debug/app-debug.apk | grep tablet/` → có đủ `tablet/index.html`, `tablet/app.js`, `tablet/app.css`; `grep -rl connectedDevice app/build/intermediates/merged_manifests` → có kết quả.**
- [ ] **Step 7: Commit** `feat(app): máy chủ màn khách chạy nền, xem trước ảnh đã Lưu, tạo QR từ máy tính bảng`.

### Task 5: Màn "Màn khách" trên điện thoại (`:app`)

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/ui/tablet/TabletScreen.kt`, `TabletViewModel.kt`, `TabletUiLogic.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/ui/AppNav.kt` (route `tablet`), `ui/sessions/SessionsScreen.kt` (nút "Màn khách" trên thanh trên), `ui/session/SessionScreen.kt` (mục menu ⋮ + dòng trạng thái), `res/values/strings.xml`
- Test: `app/src/test/kotlin/com/tetherlut/app/ui/tablet/TabletUiLogicTest.kt`

**Interfaces:**
- Consumes: `TetherApp.tablet` (`state`, `clients`, `selectedCount`, `pin`, `resetPin`), `TabletService.start/stop`, `TetherApp.tabletSettings`, `TetherApp.wifiSecret`, `TabletServerState` (Task 4); `WifiQr.payload` (Task 1); `QrEncoder`, `QrBitmap.render`; `SessionRepository.activeId`/`observe`.
- Produces: `object TabletUiLogic { fun ssidError(ssid: String): String?; fun passwordError(pw: String): String?; fun wifiQrText(ssid: String, password: String?): String?; fun statusLine(state: TabletServerState, clients: Int): String; fun selectionLine(count: Int): String? }`; `Routes.TABLET = "tablet"`.

- [ ] **Step 1: Viết kiểm thử hỏng** `TabletUiLogicTest`:
  - `ssidError("")` null; 32 byte UTF-8 → null; 33 byte (ví dụ 11 lần `"ấ"`) → `"Tên Wi-Fi tối đa 32 byte"`.
  - `passwordError("")` null (mạng mở); 8 và 63 ký tự → null; 7 hoặc 64 ký tự → `"Mật khẩu Wi-Fi phải 8–63 ký tự"`.
  - `wifiQrText("  ", "x")` null; `wifiQrText("Quán", "matkhau123") == WifiQr.payload("Quán", "matkhau123")`; SSID 33 byte → null.
  - `statusLine(Off, 0) == "Màn khách đang tắt"`; `NoNetwork` → `"Chưa có mạng nội bộ – bật Điểm phát Wi-Fi hoặc nối Wi-Fi"`; `Running(…), 0` → `"Đang chờ máy tính bảng nối vào"`; `Running(…), 2` → `"2 máy tính bảng đang nối"`; `Failed("X")` → `"X"`.
  - `selectionLine(0) == null`; `selectionLine(3) == "Khách đang chọn 3 ảnh"`.
- [ ] **Step 2: `./gradlew :app:testDebugUnitTest --tests '*TabletUiLogic*'` → FAIL.**
- [ ] **Step 3: Cài đặt** `TabletUiLogic`, `TabletViewModel` (thu các `StateFlow` trên; tên và số ảnh Buổi đang hiện lấy từ `activeId` + `hub.snapshot.items.size`; lưu Wi-Fi trên `Dispatchers.IO`) và `TabletScreen`:
  - Đang tắt: giải thích một dòng + nút lớn "Bật màn khách" (Android 13+: xin `POST_NOTIFICATIONS` trước, bị từ chối vẫn bật) → `TabletService.start`.
  - Đang bật: `statusLine`; "Đang hiện: <tên Buổi> · k ảnh"; `selectionLine`; **Bước 1** "Nối máy tính bảng vào Wi-Fi" + QR Wi-Fi (`QrBitmap.render`, cạnh ≈ 60% cạnh ngắn) + tên Wi-Fi, hoặc "Nhập tên Wi-Fi bên dưới để hiện mã QR Wi-Fi"; **Bước 2** "Quét để mở trang" + QR địa chỉ + địa chỉ dạng chữ; **Bước 3** "Nhập mã PIN" + PIN cỡ ≥ 40 sp + nút "Đổi PIN" (hộp xác nhận "Các máy tính bảng đã nối phải nhập PIN mới"); nút "Tắt màn khách" → `TabletService.stop`. QR chỉ vẽ lại khi nội dung đổi (`remember(text)`).
  - Luôn có: công tắc "Ẩn ảnh bị đánh dấu hỏng" (`hideFlagged`); ô "Tên Wi-Fi", ô "Mật khẩu Wi-Fi" (ẩn ký tự) + nút "Lưu Wi-Fi" (mờ khi `ssidError`/`passwordError` ≠ null, hiện lỗi dưới ô); hướng dẫn "Giữ khách trong trang: Android – Cài đặt › Bảo mật › Ghim ứng dụng; iPad – Cài đặt › Trợ năng › Truy cập được hướng dẫn".
  - `SessionsScreen`: nút "Màn khách" trên thanh trên → `Routes.TABLET`. `SessionScreen`: mục menu ⋮ "Màn khách (máy tính bảng)"; khi `state` là `Running` và buổi này là Buổi đang mở → dòng nhỏ dưới thanh: `statusLine` · `selectionLine`.
- [ ] **Step 4: PASS; `./gradlew :edit:test :ptp:test :app:testDebugUnitTest` và `./gradlew :app:assembleDebug`.**
- [ ] **Step 5: Commit** `feat(app): màn khách trên máy tính bảng – QR Wi-Fi, QR địa chỉ, PIN`, thân commit ghi danh sách thử trên máy thật (spec 6, spec AI 7): bật điểm phát + "Bật màn khách" → máy tính bảng quét QR Wi-Fi rồi QR địa chỉ, nhập PIN; Lưu một ảnh trên điện thoại → hiện trên máy tính bảng trong vài giây; Lưu lại sau khi đổi LUT → ảnh trên máy tính bảng đổi; chạy "Lọc ảnh hỏng" → ảnh bị đánh dấu biến mất (tắt công tắc → hiện lại); khách chọn 3 ảnh → điện thoại hiện "Khách đang chọn 3 ảnh" → "Lấy ảnh" → QR trên máy tính bảng, quét bằng điện thoại khác mở được thư mục; "+ Buổi mới" → máy tính bảng trống; tắt màn hình điện thoại 5 phút → máy tính bảng vẫn dùng được; tắt rồi bật điểm phát → trang tự nối lại; "Xuất log" nếu có lỗi.
