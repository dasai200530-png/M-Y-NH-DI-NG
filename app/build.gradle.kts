import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Git short SHA lúc build (để log biết đúng bản APK); không có git thì "unknown".
val gitSha: String = try {
    providers.exec {
        commandLine("git", "rev-parse", "--short", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().ifEmpty { "unknown" }
} catch (e: Exception) {
    "unknown"
}

// Mô hình MediaPipe và LaMa: tải lúc build (không commit), kiểm SHA-256, đóng gói vào assets/models/.
val mediapipeAssetsDir: Provider<Directory> = layout.buildDirectory.dir("generated/mediapipe/assets")
val mediapipeModels: List<Triple<String, String, String>> = listOf(
    // (tên file, URL, SHA-256)
    Triple(
        "face_landmarker.task",
        "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task",
        "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff",
    ),
    Triple(
        "selfie_multiclass_256x256.tflite",
        "https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/1/selfie_multiclass_256x256.tflite",
        "c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0",
    ),
    Triple(
        "pose_landmarker_full.task",
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task",
        "5134a3aad27a58b93da0088d431f366da362b44e3ccfbe3462b3827a839011b1",
    ),
    // YuNet (tìm mặt nhỏ, người đứng xa), của OpenCV Zoo, giấy phép MIT. Ghim theo commit.
    Triple(
        "yunet.onnx",
        "https://media.githubusercontent.com/media/opencv/opencv_zoo/48b10fa505aeb51fbd127fc60a5c660040e823b7/models/face_detection_yunet/face_detection_yunet_2023mar.onnx",
        "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4",
    ),
    // LaMa (xóa vật to), bản trọng số INT8 của OpenCV Zoo, giấy phép Apache-2.0. Ghim theo commit.
    Triple(
        "lama.onnx",
        "https://media.githubusercontent.com/media/opencv/opencv_zoo/48b10fa505aeb51fbd127fc60a5c660040e823b7/models/inpainting_lama/inpainting_lama_2025jan.onnx",
        "7df918ac3921d3daf0aae1d219776cf0dc4e4935f035af81841b40adcf74fdf2",
    ),
)

val fetchModels by tasks.registering {
    group = "build setup"
    description = "Tải mô hình MediaPipe, YuNet và LaMa vào build/generated/mediapipe/assets/models/ và kiểm SHA-256."
    val modelsDir = mediapipeAssetsDir.get().dir("models").asFile
    val models = mediapipeModels
    inputs.property("models", models.map { "${it.first} ${it.second} ${it.third}" })
    outputs.dir(modelsDir)
    // Luôn chạy: kiểm lại hash của file đã có (rẻ), chỉ tải khi thiếu hoặc sai.
    outputs.upToDateWhen { false }
    doLast {
        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        modelsDir.mkdirs()
        // File tải dở từ lần build bị ngắt: thư mục này được đóng gói vào APK nên phải dọn.
        modelsDir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
        for ((name, url, expected) in models) {
            val target = File(modelsDir, name)
            if (target.isFile) {
                if (sha256(target) == expected) {
                    logger.lifecycle("fetchModels: $name đã có, SHA-256 đúng, bỏ qua tải")
                    continue
                }
                logger.warn("fetchModels: $name có sẵn nhưng SHA-256 sai, tải lại")
                target.delete()
            }
            val tmp = File(modelsDir, "$name.part")
            logger.lifecycle("fetchModels: tải $url")
            try {
                val conn = URI(url).toURL().openConnection()
                conn.connectTimeout = 30_000
                conn.readTimeout = 60_000
                conn.getInputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            } catch (e: Exception) {
                tmp.delete()
                throw GradleException("Không tải được mô hình từ $url (SHA-256 mong đợi $expected): $e", e)
            }
            val actual = sha256(tmp)
            if (actual != expected) {
                tmp.delete()
                throw GradleException(
                    "SHA-256 sai cho mô hình tải từ $url: mong đợi $expected, nhận $actual (đã xóa file)",
                )
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw GradleException("Không đổi tên ${tmp.name} thành $name (tải từ $url, SHA-256 $expected)")
            }
            logger.lifecycle("fetchModels: $name ${target.length()} byte, SHA-256 đúng")
        }
    }
}

tasks.named("preBuild") { dependsOn(fetchModels) }

// Android cho Robolectric: để Gradle tải (có cache, đi đúng kho đã cấu hình) thay vì Robolectric tự tải lúc chạy test.
// 14 để chạy test (15 đòi Java 21), 15 để đọc tài nguyên theo compileSdk. Mỗi bản một cấu hình riêng, không thì Gradle chỉ giữ bản cao.
val robolectricSdks: List<Configuration> = listOf("14-robolectric-10818077-i7", "15-robolectric-12650502-i7").map {
    configurations.detachedConfiguration(dependencies.create("org.robolectric:android-all-instrumented:$it"))
        .apply { isTransitive = false }
}
val robolectricDir: Provider<Directory> = layout.buildDirectory.dir("robolectric")
val robolectricAndroid by tasks.registering(Copy::class) {
    from(robolectricSdks)
    into(robolectricDir)
}

android {
    namespace = "com.tetherlut"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tetherlut"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        // Cả hai máy đích (S24 Ultra, Oppo Reno 5G) là arm64: bỏ thư viện native của các ABI khác (MediaPipe).
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        // Keystore debug cố định (không phải bí mật) để APK build ở container khác vẫn cài đè được.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    sourceSets["main"].assets.srcDir(mediapipeAssetsDir)
    sourceSets["test"].kotlin.srcDir("../ptp/src/testShared/kotlin")

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // Thư mục ghi ảnh chụp giao diện khi chạy với -PshotDir=... (mặc định không ghi).
            all {
                it.dependsOn(robolectricAndroid)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", robolectricDir.get().asFile.path)
                it.systemProperty("tetherlut.shotDir", providers.gradleProperty("shotDir").getOrElse(""))
            }
        }
    }

    // Mô hình được đọc trực tiếp từ APK (memory-map): không được nén.
    androidResources {
        noCompress += listOf("task", "tflite", "onnx")
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":ptp"))
    implementation(project(":edit"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.26.1")
    // Camera của điện thoại đặt trên tripod (điều khiển từ xa) và quét QR ghép máy.
    val camerax = "1.4.2"
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    // Dựng phim từ clip: cắt nối, màu, nhạc và xem thử (kéo theo exoplayer, effect, muxer).
    implementation("androidx.media3:media3-transformer:1.6.1")
    // Chạy LaMa trên máy. Giữ 1.22: các bản mới hơn kèm bộ gửi thống kê (provider + quyền INTERNET) và to gấp đôi.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    testImplementation("junit:junit:4.13.2")
    // Dựng thử giao diện Compose trên JVM (không có máy ảo cho APK arm64).
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
