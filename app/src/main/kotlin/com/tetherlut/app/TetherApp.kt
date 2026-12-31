package com.tetherlut.app

import android.app.Application
import android.os.Build
import com.tetherlut.BuildConfig
import com.tetherlut.app.ai.AiStore
import com.tetherlut.app.ai.BackgroundFailure
import com.tetherlut.app.ai.BackgroundRunner
import com.tetherlut.app.ai.PersonSource
import com.tetherlut.app.beauty.BackgroundSources
import com.tetherlut.app.beauty.BeautyNeeds
import com.tetherlut.app.media.ImageLoader
import com.tetherlut.app.ai.CloudGate
import com.tetherlut.app.ai.KeystoreSecretStore
import com.tetherlut.app.ai.NetworkMonitor
import com.tetherlut.app.ai.SecretStore
import com.tetherlut.app.ai.UrlConnectionTransport
import com.tetherlut.app.tablet.TabletBridge
import com.tetherlut.app.tablet.TabletController
import com.tetherlut.app.tablet.TabletPreviews
import com.tetherlut.app.tablet.TabletSettingsStore
import com.tetherlut.app.tablet.systemNetIfs
import com.tetherlut.edit.tablet.PinGuard
import com.tetherlut.edit.tablet.PreviewSource
import com.tetherlut.edit.tablet.TabletAuthStore
import com.tetherlut.edit.tablet.TabletHub
import com.tetherlut.edit.tablet.TabletRouter
import com.tetherlut.edit.tablet.TabletServer
import com.tetherlut.app.drive.DriveAuth
import com.tetherlut.app.drive.DriveSettingsStore
import com.tetherlut.app.drive.DriveSync
import com.tetherlut.app.drive.DriveSyncWorker
import com.tetherlut.app.drive.MediaStoreBody
import com.tetherlut.edit.drive.DriveStateStore
import com.tetherlut.app.drive.UrlConnectionDriveTransport
import com.tetherlut.edit.drive.DriveApi
import com.tetherlut.edit.ai.GeminiClient
import com.tetherlut.edit.ai.GenerativeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.tetherlut.app.beauty.AndroidImageCodecs
import com.tetherlut.app.beauty.AnalysisRepository
import com.tetherlut.app.beauty.BitmapInpaintOpener
import com.tetherlut.app.beauty.LamaEngine
import com.tetherlut.app.beauty.ObjectFiller
import com.tetherlut.app.beauty.OnnxLama
import com.tetherlut.app.beauty.RegionFiller
import com.tetherlut.app.beauty.FaceAnalyzer
import com.tetherlut.app.beauty.GeminiFiller
import com.tetherlut.app.beauty.InpaintRunner
import com.tetherlut.app.camera.CameraHub
import com.tetherlut.app.data.SessionRepository
import com.tetherlut.app.log.FileLogger
import com.tetherlut.app.media.LumaDecoder
import com.tetherlut.app.media.PhotoExporter
import com.tetherlut.app.quality.QualityRunner
import com.tetherlut.edit.quality.QualityStore
import kotlinx.coroutines.flow.map
import com.tetherlut.app.media.PhotoRenderer
import com.tetherlut.app.template.CollageExporter
import com.tetherlut.app.template.TemplateStore
import com.tetherlut.app.render.GpuSelfCheck
import com.tetherlut.app.render.OffscreenRenderer
import com.tetherlut.app.ui.collage.CollageThumbnails
import com.tetherlut.app.ui.common.Thumbnails
import com.tetherlut.edit.beauty.AnalysisStore
import com.tetherlut.edit.inpaint.PatchStore
import com.tetherlut.edit.lut.LutLibrary
import com.tetherlut.edit.store.RecipeStore
import com.tetherlut.edit.store.SharedFileException
import com.tetherlut.app.share.IncomingFile
import com.tetherlut.app.share.SharedFiles
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.edit.store.SettingsStore
import com.tetherlut.app.logo.LogoStore
import com.tetherlut.app.video.VideoCache
import com.tetherlut.app.video.VideoController
import com.tetherlut.app.video.VideoJob
import com.tetherlut.app.video.VideoService
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Giữ các đối tượng dùng chung của app (một bản cho cả tiến trình). */
class TetherApp : Application() {
    lateinit var logFile: File
        private set
    lateinit var logger: FileLogger
        private set
    lateinit var store: SessionStore
        private set
    lateinit var luts: LutLibrary
        private set
    lateinit var recipes: RecipeStore
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var logos: LogoStore
        private set
    lateinit var repository: SessionRepository
        private set
    lateinit var camera: CameraHub
        private set
    lateinit var thumbnails: Thumbnails
        private set

    /** Scope sống cùng tiến trình; lỗi không bắt được chỉ ghi log, không làm sập app. */
    val scope: CoroutineScope by lazy {
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> log("Lỗi nền: $e") },
        )
    }

    // Constructor của OffscreenRenderer chờ EGL khởi tạo: luôn tạo ngoài main thread.
    private val rendererJob by lazy { scope.async(Dispatchers.Default, CoroutineStart.LAZY) { OffscreenRenderer(::log) } }
    private val exporterJob by lazy {
        scope.async(Dispatchers.Default, CoroutineStart.LAZY) {
            // Xuất trước khi thư viện LUT nạp xong sẽ thấy `entries` rỗng và bỏ mất LUT.
            lutsJob.await()
            PhotoExporter(this@TetherApp, renderer(), luts, store, settings, logos, ::log)
        }
    }
    private val lutsJob by lazy {
        scope.async(Dispatchers.IO, CoroutineStart.LAZY) {
            try {
                luts.load()
            } catch (e: Exception) {
                log("Không đọc được thư viện LUT: $e")
            }
        }
    }

    /**
     * Thông báo cấp app (ví dụ kết quả Lưu chạy tiếp sau khi rời màn hình), MainActivity hiện bằng Toast.
     * Kênh có đệm: thông báo phát lúc app ở nền được giữ lại tới khi Activity hiện lại.
     */
    private val _messages = Channel<String>(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** Tệp combo hay LUT mở từ app khác (Zalo, trình duyệt, Tệp), chờ người dùng đồng ý. */
    val incoming = MutableStateFlow<IncomingFile?>(null)

    fun openFile(uri: android.net.Uri) {
        scope.launch {
            try {
                incoming.value = SharedFiles.open(this@TetherApp, uri)
            } catch (e: SharedFileException) {
                showMessage(e.messageVi)
            }
        }
    }

    fun showMessage(text: String) {
        _messages.trySend(text)
    }

    // Nạp mô hình MediaPipe tốn thời gian: FaceAnalyzer chỉ được tạo khi có ảnh cần phân tích, trên luồng IO
    // của AnalysisRepository; mô hình nạp trên luồng MediaPipe riêng ở lần phân tích đầu.
    private val faceAnalyzer by lazy { FaceAnalyzer(this, ::log) }

    /** Kết quả phân tích khuôn mặt/da theo ảnh (cache trong `<buổi>/analysis/`). */
    val analysis: AnalysisRepository by lazy {
        AnalysisRepository({ faceAnalyzer }, { id -> AnalysisStore(store.sessionDir(id), ::log) }, ::log)
    }

    /** Lọc ảnh hỏng (nhắm mắt/mờ/trùng) chạy nền; chỉ đánh dấu, không xóa ảnh. */
    val quality: QualityRunner by lazy {
        QualityRunner(
            scope = scope,
            storeFor = { id -> QualityStore(store.sessionDir(id)) },
            analysis = { s, p -> analysis.get(s.id, p.id, File(store.sessionDir(s.id), p.file))?.first },
            luma = LumaDecoder::decode,
            fileOf = { s, p -> File(store.sessionDir(s.id), p.file) },
            photosOf = { id -> repository.observe(id).map { it?.photos?.values?.toList().orEmpty() } },
            log = ::log,
        )
    }

    /** Khóa API Gemini mã hóa bằng Keystore (`files/ai/key.bin`). */
    val secretStore: SecretStore by lazy { KeystoreSecretStore(File(filesDir, "ai/key.bin"), ::log) }

    /** Cấu hình model + số lượt gọi (`files/ai/`). */
    val aiStore: AiStore by lazy { AiStore(File(filesDir, "ai"), ::log) }

    val network: NetworkMonitor by lazy { NetworkMonitor(this) }

    /** Cổng kiểm tra trước mỗi nút cloud (khóa, mạng, giới hạn tháng). */
    val cloudGate: CloudGate by lazy { CloudGate(secretStore, aiStore, network.online, ::today) }

    /** Gemini REST; mỗi yêu cầu gửi đi được đếm một lượt, kể cả khi lỗi. */
    val gemini: GeminiClient by lazy {
        GeminiClient(UrlConnectionTransport(), { secretStore.read() }, { aiStore.recordCall(today()) })
    }

    /** Bộ điền vùng mặt nạ bằng Gemini cho [mode] (model lấy từ cấu hình lúc gọi). */
    fun geminiFiller(mode: GenerativeMode): GeminiFiller = GeminiFiller(
        gemini, aiStore.config(), mode,
        AndroidImageCodecs::encodePng, AndroidImageCodecs::encodeMaskPng, AndroidImageCodecs::decode,
    )

    /** Đăng nhập Google Drive (scope drive.file); trạng thái bền ở `files/drive/auth.json`. */
    val driveAuth: DriveAuth by lazy { DriveAuth(this, File(filesDir, "drive/auth.json"), ::log) }

    /** Cài đặt Drive (`files/drive/settings.json`). */
    val driveSettings: DriveSettingsStore by lazy { DriveSettingsStore(File(filesDir, "drive/settings.json"), ::log) }

    /** Drive REST v3 qua HttpURLConnection; token lấy từ [driveAuth]. */
    val driveApi: DriveApi by lazy { DriveApi(UrlConnectionDriveTransport(), driveAuth) }

    /** Đồng bộ ảnh đã Lưu lên Drive (trạng thái bền ở `files/drive/state/`). */
    val driveSync: DriveSync by lazy {
        DriveSync(
            scope = scope,
            api = driveApi,
            store = DriveStateStore(File(filesDir, "drive/state")),
            sessions = { repository.sessions.value },
            bodyFor = { uri -> MediaStoreBody.of(contentResolver, uri) },
            online = network.online,
            signedIn = driveAuth.signedIn,
            settings = { driveSettings.flow.value },
            now = System::currentTimeMillis,
            log = ::log,
            sessionsFlow = repository.sessions,
            scheduleBackground = { DriveSyncWorker.enqueueSync(this) },
            needsReauth = driveAuth.needsReauth,
            markNeedsReauth = { driveAuth.markNeedsReauth() },
            awaitReady = {
                // Khởi động nguội: auth.json và settings.json nạp trên IO; quyết định đăng nhập phải chờ chúng.
                driveAuth.awaitLoaded()
                withContext(Dispatchers.IO) { driveSettings.ensureLoaded() }
            },
            settingsFlow = driveSettings.flow,
        )
    }

    /** Cài đặt màn khách (`files/tablet/settings.json`). */
    val tabletSettings: TabletSettingsStore by lazy { TabletSettingsStore(File(filesDir, "tablet/settings.json"), ::log) }

    /** Mật khẩu Wi-Fi của điểm phát (cho QR Wi-Fi), mã hóa bằng Keystore. Không bao giờ ghi log. */
    val wifiSecret: SecretStore by lazy { KeystoreSecretStore(File(filesDir, "tablet/wifi.bin"), ::log) }

    private val tabletPreviews: TabletPreviews by lazy { TabletPreviews(contentResolver, File(cacheDir, "tablet"), ::log) }

    /** Máy chủ màn khách trên máy tính bảng; chỉ chạy khi [TabletService] gọi `run`. */
    val tablet: TabletController by lazy {
        val previews = tabletPreviews
        val bridge = TabletBridge(
            scope = scope,
            activeId = repository.activeId,
            sessionOf = repository::observe,
            flagsOf = { id -> quality.flags(id) },
            settings = tabletSettings.flow,
            driveStatus = driveSync.status,
            shares = { id -> driveSync.shares(id) },
            online = network.online,
            signedIn = driveAuth.signedIn,
            createDriveShare = { id, keys -> driveSync.createShare(id, keys) },
            retentionDays = { driveSettings.flow.value.retentionDays },
            warm = previews::warm,
            retainOnly = previews::retainOnly,
            notify = ::showMessage,
            log = ::log,
        )
        val hub = TabletHub(scope, bridge::createShare, ::log)
        val auth = TabletAuthStore(File(filesDir, "tablet/auth.json"), log = ::log)
        val router = TabletRouter(
            auth = auth,
            guard = PinGuard(System::currentTimeMillis),
            hub = hub,
            previews = PreviewSource { sid, key, v, size ->
                bridge.saved(sid, key)?.takeIf { it.savedAtMs == v }?.let { previews.file(sid, key, it, size) }
            },
            shareLink = bridge::shareLink,
            log = ::log,
        )
        TabletController(scope, auth, hub, bridge, TabletServer(router, hub, ::log), ::systemNetIfs, System::currentTimeMillis, ::log)
    }

    /** Ngày địa phương "yyyy-MM-dd". */
    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** Kho mảnh vá của một Buổi (`<buổi>/patches/<photoId>/<patchId>.tlp`). */
    fun patchStore(sessionId: String): PatchStore = PatchStore(store.sessionDir(sessionId), ::log)

    private val lama: LamaEngine by lazy { OnnxLama(this) }

    /** Bộ vá của Xóa vật thể / Chấm mụn: LaMa cho vật to, PatchMatch cho vùng nhỏ. [notice] nhận câu báo khi phải đổi cách. */
    fun objectFiller(notice: (String) -> Unit, progress: (Float) -> Unit): RegionFiller = ObjectFiller(lama, ::log, notice, progress)

    /** Xóa vật thể; chạy ở `Dispatchers.Default`, hủy được. */
    val inpaint: InpaintRunner by lazy { InpaintRunner(::patchStore, BitmapInpaintOpener, ::log) }

    /** Đổi nền / xóa nền trên máy, tùy chọn hòa ánh sáng nền bằng Gemini; mặt nạ người cùng nguồn với Xóa phông. */
    val background: BackgroundRunner by lazy {
        BackgroundRunner(
            storeFor = ::patchStore,
            person = { req ->
                val (analysis, category) = analysis.get(req.sessionId, req.photoId, req.original)
                    ?: throw BackgroundFailure("Không phân tích được ảnh này")
                BeautyNeeds.personMask(null, analysis, category)?.let {
                    val (w, h) = ImageLoader.orientedSize(req.original) ?: (analysis.imageW to analysis.imageH)
                    PersonSource(w, h, it)
                }
            },
            gallery = { uri, pw, ph -> BackgroundSources.galleryImage(contentResolver, uri, pw, ph) },
            photo = { req, w, h -> BackgroundSources.photoPixels(req, w, h, patchStore(req.sessionId), ::log) },
            fillerFor = ::geminiFiller,
            gate = { withContext(Dispatchers.IO) { cloudGate.check() } },
            log = ::log,
        )
    }

    /** Dựng ảnh đã chỉnh từ ảnh gốc (ô của ảnh ghép; phân tích làm đẹp khi Lưu). */
    val photoRenderer: PhotoRenderer by lazy { PhotoRenderer(this) }

    /** Kho mẫu ghép (dựng sẵn + nhập từ gói .zip). */
    val templates: TemplateStore by lazy {
        TemplateStore(filesDir, ::log) { uri -> contentResolver.openInputStream(uri) }
    }

    /** Lưu ảnh ghép vào thư viện ảnh. */
    val collageExporter: CollageExporter by lazy {
        CollageExporter(this, templates, photoRenderer, logos, settings, store, { luts.entries }, { sid, pid -> analysis.cachedKey(sid, pid) }, ::log)
    }

    /** Kho mẫu video (dựng sẵn + mẫu người dùng tự tạo/nhập). */
    val videoTemplates: com.tetherlut.app.video.VideoTemplateStore by lazy {
        com.tetherlut.app.video.VideoTemplateStore(filesDir, ::log)
    }

    /** Thư mục tạm của video (`cache/video/`): job đang dựng và nhạc đã chọn. */
    val videoCache: VideoCache by lazy { VideoCache(File(cacheDir, "video")) }

    /** Nhạc nghe thử và nhạc đang nạp của phim; tách khỏi [videoCache] để hai màn không ghi đè nhạc của nhau. */
    val filmMusicCache: VideoCache by lazy { VideoCache(File(cacheDir, "film")) }

    /** Dựng phim từ clip; chạy chung [video] nên mỗi lúc chỉ có một việc mã hóa. */
    val film: com.tetherlut.app.film.FilmJob by lazy { com.tetherlut.app.film.FilmJob(this) }

    /** Dựng video ngắn 9:16 nền; một việc tại một thời điểm. */
    val video: VideoController by lazy {
        val job = VideoJob(this)
        VideoController(
            scope = scope,
            runner = { req, dir, progress -> job.run(req, dir, progress) },
            cache = videoCache,
            onRunning = { running -> if (running) VideoService.start(this) },
            log = ::log,
            onResult = { VideoService.notifyResult(this, it) },
        )
    }

    /** Ảnh nhỏ của mẫu và của ảnh ghép (rộng 240), giữ trong bộ nhớ. */
    val collageThumbnails: CollageThumbnails by lazy { CollageThumbnails(this) }

    /** Cất ảnh, clip chụp bằng điện thoại (điều khiển từ xa). */
    val shotKeeper: com.tetherlut.app.remote.ShotKeeper by lazy {
        com.tetherlut.app.remote.ShotKeeper(repository, store, contentResolver, ::log)
    }

    /** Tăng mỗi khi cài đặt logo đổi, để màn buổi tính lại "chưa lưu thay đổi". */
    val logoRevision = MutableStateFlow(0)

    private val _gpuStatus = MutableStateFlow<String?>(null)

    /** Dòng "GPU tự kiểm" (null khi đang chạy). */
    val gpuStatus: StateFlow<String?> = _gpuStatus.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        logFile = File(filesDir, "logs/log.txt")
        logger = FileLogger(logFile)
        store = SessionStore(File(filesDir, "sessions"), ::log)
        luts = LutLibrary(File(filesDir, "luts"))
        recipes = RecipeStore(File(filesDir, "recipes.json"))
        settings = SettingsStore(File(filesDir, "settings.json"))
        logos = LogoStore(filesDir, settings, ::log, contentResolver)
        repository = SessionRepository(store, settings, System::currentTimeMillis, ::log)
        thumbnails = Thumbnails(this)
        log(
            "App: khởi động v${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA}), " +
                "thiết bị=${Build.MANUFACTURER} ${Build.MODEL}, Android SDK ${Build.VERSION.SDK_INT}",
        )
        camera = CameraHub(this, store, repository, logger)

        scope.launch(Dispatchers.IO) {
            repository.load()
            val removed = repository.cleanupExpired()
            log("Khởi động: dọn $removed ảnh chưa lưu quá hạn")
        }
        scope.launch { lutsJob.await() }
        scope.launch(Dispatchers.IO) {
            try {
                videoCache.sweep()
            } catch (e: Exception) {
                log("Dựng video: dọn thư mục tạm lỗi: ${e.javaClass.simpleName}")
            }
        }
        scope.launch(Dispatchers.IO) {
            try {
                tabletSettings.ensureLoaded()
            } catch (e: Exception) {
                log("Màn khách: nạp cài đặt lỗi: ${e.javaClass.simpleName}")
            }
        }
        scope.launch { runGpuSelfCheck() }
        scope.launch(Dispatchers.IO) {
            try {
                repository.load()
                driveSettings.ensureLoaded()
                driveSync.start()
                DriveSyncWorker.schedulePeriodicCleanup(this@TetherApp)
                val n = driveSync.cleanup()
                if (n > 0) log("Drive: dọn $n thư mục quá hạn")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Drive: khởi động đồng bộ lỗi: ${e.javaClass.simpleName}")
            }
        }
    }

    fun log(line: String) = logger.log(line)

    suspend fun renderer(): OffscreenRenderer = rendererJob.await()

    suspend fun exporter(): PhotoExporter = exporterJob.await()

    /** Truy cập [LutLibrary] (tự đồng bộ bên trong) sau khi đã nạp xong. */
    suspend fun <T> withLuts(block: (LutLibrary) -> T): T {
        lutsJob.await()
        return block(luts)
    }

    private suspend fun runGpuSelfCheck() {
        val line = try {
            "GPU tự kiểm: " + GpuSelfCheck.run(renderer()).detail
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            "GPU tự kiểm: lỗi $e"
        }
        log(line)
        _gpuStatus.value = line
    }
}
