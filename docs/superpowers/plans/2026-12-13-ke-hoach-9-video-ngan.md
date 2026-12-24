# Kế hoạch 9: Video ngắn 9:16 – Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** From 3–20 saved photos/collages of a Buổi (pre-selected from the client's picks) the photographer makes a 9:16 1080×1920 MP4 of 15–30 s with gentle Ken Burns motion, one of three preset styles, optional music from a file on the phone (trimmed + faded) and optional logo; it is saved to the gallery (`Movies/TetherLUT/<Buổi>`) and can be shared by QR through the existing Drive flow.

**Architecture:** All timing/geometry/audio math is pure Kotlin in `:edit` (`com.tetherlut.edit.video`) with JUnit 5 tests: timeline (slots, transition overlap, Ken Burns crop windows, per-frame layer list), placement of a photo into a 9:16 "prepared" canvas, music trim/fade/PCM shaping and mux interleaving. `:app` (`com.tetherlut.app.video`) runs a two-stage job in a foreground service: **prepare** (each item rendered once with its current edits via `PhotoRenderer` / `CollageExporter`, composed onto a 1242×2208 canvas, cached as JPEG) then **encode** (items decoded one at a time, uploaded as GL textures, drawn by OpenGL ES 2.0 onto the `MediaCodec` input surface with explicit presentation times; music pre-transcoded to AAC; `MediaMuxer` writes MP4) and finally copies the MP4 into MediaStore and records a `VideoClip` (`v:<id>`) in the Buổi so `DriveSync`/QR treat it like a saved photo.

**Tech Stack:** Kotlin 2.0.21, Compose, platform `MediaCodec` (H.264 `video/avc`, AAC-LC `audio/mp4a-latm`), `MediaExtractor`, `MediaMuxer`, EGL14 + OpenGL ES 2.0, kotlinx.serialization, kotlinx-coroutines 1.9.0, JUnit 5 (`:edit`) / JUnit 4 (`:app`). No new dependencies.

**Spec:** `docs/superpowers/specs/2026-12-10-trinh-chinh-anh-ai-design.md` §5.9 (read with §5.7 "Logo/chữ ký", §5.10, §5.11, §7, §8 "Thư viện dựng video") and `docs/superpowers/specs/2026-12-10-app-tether-lut-qr-design.md` §5.6 (Drive + QR). Reuses plan 5 (logo), plan 7 (`DriveSync`, `ClientPickLogic`, `QrScreen`), plan 8 (client picks made on the tablet also end up as a `DriveShare`).

## Global Constraints

- As plans 7–8: `:edit` pure JVM (JUnit 5), `:app` minSdk 28 / targetSdk 35 (JUnit 4, no Robolectric); Vietnamese UI (Compose labels in `strings.xml`; messages built by pure logic objects are Vietnamese literals, as `ClientPickLogic` does); originals and saved JPEGs are never modified; background errors are logged, never crash the app.
- Commands: `cd /home/user/tetherlut && ./gradlew :edit:test :ptp:test :app:testDebugUnitTest` and `./gradlew :app:assembleDebug`.
- **API floor 28:** `:edit` and `:app` must not call JDK/Android APIs newer than API 28 without an `SDK_INT` check (plan 7 lesson: `URLEncoder.encode(String, Charset)` broke Android 9–12). In `:edit/video` use only arrays (no `java.nio` buffers: JDK 9+ covariant `ByteBuffer.flip()/position()` overloads do not exist on old Android), no `List.of/Map.of`, `readAllBytes`, `transferTo`, `Math.clamp`. Gate: `grep -rnE "\.flip\(\)|List\.of\(|Map\.of\(|readAllBytes|transferTo|Math\.clamp|, Charsets?\." edit/src/main/kotlin/com/tetherlut/edit/video` prints nothing.
- No disk IO, bitmap decode, transcoding or encoding on Main. GL + video codec run on one dedicated thread per job; audio codecs and file copies on `Dispatchers.IO`.
- Output is fixed: MP4, H.264 1080×1920 (fallback 720×1280), 30 fps, 8 Mbps, I-frame every 1 s, AAC-LC 128 kbps; length 15–30 s; 3–20 items.
- Media leaves the phone only through the existing Drive path (`DriveSync` upload rules + explicit "Tạo QR" tap). No other network use.
- Never log tokens/secrets; video logs contain only phase, counts, codec names, sizes and exception class names.
- Memory: at most 2 decoded item bitmaps on the CPU (current upload + prefetch) and at most 3 item textures + 1 logo texture on the GPU during encoding.
- Commits end with exactly:
  ```
  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  Claude-Session: https://claude.ai/code/session_01VtjY2GQ8ntQRnf4CtmKbdw
  ```

## Quyết định

- **Platform `MediaCodec` + `MediaMuxer`, no ffmpeg / Media3 Transformer** (spec §8 only *suggested* Media3). We must write custom GL drawing for Ken Burns + crossfades either way (Transformer has no built-in transition between image items), so Media3 would add a large dependency tree tied to AGP/compileSdk versions for little saved code; ffmpeg adds 20–40 MB of native libs and GPL/LGPL obligations, and ffmpeg-kit is retired. Platform APIs exist since API 18 and need ~4 files.
- **Frame drawing = OpenGL ES 2.0 on an EGL window surface created from `MediaCodec.createInputSurface()`**, timestamps via `EGLExt.eglPresentationTimeANDROID`. Rejected: `Surface.lockCanvas` (the `createInputSurface` docs say software canvas "may fail or produce unexpected results"), `lockHardwareCanvas` (no per-frame presentation time → wrong timing whenever we render faster/slower than real time). The GL part stays tiny: one shader, textured quads from pure-math rectangles.
- **Two stages.** Prepare: each item rendered once (GPU pipeline, `ExportGate` held only per item so photo saving keeps working) and composed into a 1242×2208 canvas (= 1080×1920 × `ZOOM_MARGIN` 1.15, so max zoom is 1:1 pixels, never upscaled) saved as JPEG q92 in `cacheDir/video/jobs/<jobId>/`. Encode: decode one prepared JPEG at a time. Keeps memory bounded on the Oppo and separates the GPU renderer from the encoder thread.
- **Source pixels = current edits without per-photo logo** (same as collages use `PhotoRenderer.render`), and collages re-rendered without logo; one video-level logo overlay drawn by `LogoPainter` onto a transparent full-frame bitmap. Using the saved JPEGs would bake the per-photo logo in, which the 9:16 crop/zoom would cut or move, and a video logo would double it. Photos with unsaved changes therefore show their latest edits.
- **Fit rule:** photos with aspect `w/h` in `[0.45, 0.75]` (9:16, 2:3, 3:4) use `COVER` (fill, centred crop); everything else (4:5, square, landscape, 1:3 strips) and all collages use `FIT_BLUR`: whole image fitted inside the central 1080×1920 area over a blurred, 35 %-darkened cover copy of itself. `FIT_BLUR` items only zoom about the centre (no pan), so they are never cut at any frame.
- **Timeline:** slot `s = totalMs / n`; item `i` starts at `i·s`; transition `X = min(style.transitionMs, 0.4·s)`; item `i` stays visible until `(i+1)·s + X` (last item until `totalMs`). Motion progress is linear over each item's whole visible span (motion never freezes during a transition); transition progress is eased with smoothstep `p²(3−2p)`. Global fade-in 400 ms from black, fade-out 800 ms to black (logo fades with it).
- **Styles (`VideoStyle`):** `NHE_NHANG` "Nhẹ nhàng" – crossfade 800 ms, 3.0 s/item, centred zoom 1.00→1.10 / 1.10→1.00 alternating; `DIEN_ANH` "Điện ảnh" – dip to black 1000 ms, 3.5 s/item, zoom 1.05→1.15 panning left→right, 1.15→1.05 right→left, 1.05→1.12 top→bottom; `SOI_DONG` "Sôi động" – slide up 450 ms, 2.0 s/item, centred zoom 1.00→1.08 / 1.08→1.00.
- **Counts and length:** 3–20 items (fewer → button disabled "Chọn ít nhất 3 ảnh"; more client picks than 20 → first 20 in Buổi order pre-selected with a notice). Default length `clamp(n × perItemMs, 15 000, 30 000)` rounded to whole seconds; slider 15–30 s.
- **Video settings:** 30 fps, 8 Mbps VBR (default mode), I-frame 1 s, no profile/B-frame keys (encoder default; avoids B-frame muxing issues on older devices). 30 s ≈ 30 MB: fine quality for slow motion (TikTok/Reels recompress anyway) and acceptable for Drive over 4G. Size: 1080×1920 if any AVC encoder supports it with surface input, else 720×1280, else error.
- **Audio:** transcoded *before* the video (fails fast on bad files) into in-memory AAC samples (≤ ~0.5 MB): `MediaExtractor` → decoder → pure trim/fade/downmix (≤ 2 channels, sample rate kept, > 48 kHz rejected) → AAC-LC encoder. Fade-out over `min(2 s, length/4)`, 300 ms fade-in when starting mid-song, music shorter than the video ends with silence (notice shown); no music → no audio track. The muxer starts after the video encoder's `INFO_OUTPUT_FORMAT_CHANGED` with both tracks added, and audio samples are written interleaved by pts.
- **Music file is copied** to `cacheDir/video/music/current.<ext>` on pick (≤ 100 MB): a `GetContent` URI grant may not outlive the activity while the service encodes.
- **Foreground service** `VideoService`: type `mediaProcessing` on API 35+, `dataSync` on API 29–34 (manifest declares both, plus both permissions), type ignored on API 28. Partial wake lock while running; progress notification with "Hủy"; `onTimeout` (API 35, 6 h limit) cancels the job. Not `connectedDevice` (not a device link); not WorkManager (needs live progress/cancel and starts only from a tap).
- **Picks:** only saved items are pickable (`ClientPickLogic.pickable`, spec 5.2 "Khách chọn … chỉ hiện ảnh đã Lưu"); pre-selection = keys of the newest `DriveShare` of the Buổi (made from the phone picker or the tablet), else nothing.
- **Sharing:** every made video is a new `VideoClip` (never overwritten), key `v:<id>`, uploaded by `DriveSync` under the same auto-upload/forced-share rules; "Tạo QR" creates a share holding only that video and opens the existing `QrScreen`. Videos are not shown on the tablet page (plan 8 page is images only).
- **One video job at a time** app-wide; a second request is refused with "Đang dựng một video khác".

## Review Focus

1. **Music edge cases** – music shorter than the video, start point near the end, < 1 s file, unreadable/unsupported/> 48 kHz file: short music fades out then silence; bad file → clear Vietnamese error *before* the long encode, offer "Không nhạc". → Task 2 (plan math tests), Task 4 maps codec failures to `VideoError`.
2. **A picked item disappears or fails to render** (photo deleted from Buổi, original file gone, collage template removed) – item skipped, video still made when ≥ 3 remain, otherwise "Chỉ dựng được n ảnh, cần ít nhất 3". → Task 1 (`VideoPicks.resolve`), Task 5 (`VideoJobLogic.afterPrepare`).
3. **Cancel, leaving the screen, screen off, process killed mid-job, second "Tạo video" while running** – no partial gallery entry, job temp files removed (stale ones swept at next start), second request refused. → Task 5 (`VideoControllerTest`, `VideoCacheTest`).
4. **Mixed aspect ratios** (landscape 3:2, square, 4:5, 1:3 strip, tiny 800 px image) – never a black edge or a cut-off collage; crop window inside the prepared canvas at every frame. → Task 1 (sweep test over all styles/items/frames).
5. **Encoder can't do 1080×1920 portrait** (older SoC, codec busy) – falls back to 720×1280 or shows "Máy không hỗ trợ dựng video H.264 dọc", never crashes. → Task 1 (`VideoSize.choose`), used by Task 4.

---

### Task 1: Video timeline math (`:edit`, `com.tetherlut.edit.video`)

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/video/VideoSpec.kt` (`VideoSpec`, `VideoSize`), `VideoStyle.kt` (`Transition`, `Motion`, `VideoStyle`), `KenBurns.kt` (`NormRect`, `FitMode`, `KenBurns`), `FramePlacement.kt` (`PxRect`, `Placement`, `FramePlacement`), `VideoTimeline.kt` (`TimelineItem`, `Layer`, `FrameDraw`, `VideoTimeline`, `ItemResidency`), `VideoDuration.kt`, `VideoPicks.kt` (`VideoSource`, `VideoPicks`)
- Test: `edit/src/test/kotlin/com/tetherlut/edit/video/KenBurnsTest.kt`, `FramePlacementTest.kt`, `VideoTimelineTest.kt`, `VideoDurationTest.kt`, `VideoPicksTest.kt`

**Interfaces:**
- Consumes: `Session`, `Photo.saved`, `Collage.saved` (`com.tetherlut.edit.session`); `DriveShare` (`com.tetherlut.edit.drive`).
- Produces:
  - `object VideoSpec { const val WIDTH = 1080; const val HEIGHT = 1920; const val FPS = 30; const val VIDEO_BITRATE = 8_000_000; const val I_FRAME_INTERVAL_S = 1; const val MIN_MS = 15_000; const val MAX_MS = 30_000; const val MIN_ITEMS = 3; const val MAX_ITEMS = 20; const val ZOOM_MARGIN = 1.15f; const val PREP_W = 1242; const val PREP_H = 2208; const val FADE_IN_MS = 400; const val FADE_OUT_MS = 800; const val AUDIO_BITRATE = 128_000; const val MAX_MUSIC_BYTES = 104_857_600L; fun estimatedBytes(totalMs: Int): Long }` – `estimatedBytes` = `totalMs × (VIDEO_BITRATE + AUDIO_BITRATE) / 8 / 1000`.
  - `data class VideoSize(val width: Int, val height: Int) { companion object { fun choose(isSupported: (width: Int, height: Int) -> Boolean): VideoSize? } }` – tries 1080×1920 then 720×1280.
  - `enum class Transition { CROSSFADE, DIP_BLACK, SLIDE_UP }`; `data class Motion(val zoomFrom: Float, val zoomTo: Float, val fromX: Float, val fromY: Float, val toX: Float, val toY: Float)` (desired window centre, normalized); `@Serializable enum class VideoStyle(val labelVi: String, val transition: Transition, val transitionMs: Int, val perItemMs: Int, val motions: List<Motion>)` with `NHE_NHANG`, `DIEN_ANH`, `SOI_DONG` exactly as in Quyết định (pan "left→right" = x 0.35→0.65, "top→bottom" = y 0.40→0.60, otherwise centre 0.5).
  - `data class NormRect(val left: Float, val top: Float, val right: Float, val bottom: Float)` (0..1, origin top-left); `enum class FitMode { COVER, FIT_BLUR; companion object { fun of(width: Int, height: Int, isCollage: Boolean): FitMode } }`; `object KenBurns { fun crop(motion: Motion, progress: Float, mode: FitMode): NormRect }` – zoom `z` linear from `zoomFrom` to `zoomTo`; window side `1/z`; centre linear from (fromX,fromY) to (toX,toY), forced to (0.5,0.5) for `FIT_BLUR`, then clamped so the window stays in [0,1].
  - `data class PxRect(val x: Int, val y: Int, val w: Int, val h: Int)`; `data class Placement(val foreground: PxRect, val backdrop: PxRect?)`; `object FramePlacement { fun place(imgW: Int, imgH: Int, mode: FitMode, prepW: Int = VideoSpec.PREP_W, prepH: Int = VideoSpec.PREP_H): Placement; fun renderLongEdge(imgW: Int, imgH: Int, mode: FitMode): Int }` – `COVER`: cover-scale into prep canvas, centred, no backdrop. `FIT_BLUR`: fit into the centred inner box `round(prepW/1.15) × round(prepH/1.15)`, backdrop = cover rect of the prep canvas. `renderLongEdge` = long edge of `foreground`, capped at `max(imgW, imgH)`.
  - `data class TimelineItem(val index: Int, val startMs: Double, val endMs: Double, val motion: Motion, val mode: FitMode)`; `data class Layer(val item: Int, val crop: NormRect, val dest: NormRect, val alpha: Float)`; `data class FrameDraw(val layers: List<Layer>, val logoAlpha: Float)`.
  - `class VideoTimeline(val totalMs: Int, val style: VideoStyle, modes: List<FitMode>) { val items: List<TimelineItem>; val frameCount: Int; fun timeMsOf(frame: Int): Double; fun ptsUs(frame: Int): Long; fun liveItems(tMs: Double): IntRange; fun frameAt(tMs: Double): FrameDraw }` – `require(totalMs > 0 && modes.isNotEmpty())`; motion of item `i` = `style.motions[i % size]`; `frameCount = totalMs * FPS / 1000`; `timeMsOf(k) = k * 1000.0 / FPS`; `ptsUs(k) = k * 1_000_000L / FPS`. Layers are listed bottom-first (outgoing item before incoming). CROSSFADE: outgoing α 1, incoming α e. DIP_BLACK: e < 0.5 → only outgoing α `1−2e`, else only incoming α `2e−1`. SLIDE_UP: outgoing dest top `−e`, incoming dest top `1−e`, both α 1. Every α and `logoAlpha` × `min(1, t/400, (totalMs−t)/800)` (≥ 0).
  - `data class Residency(val upload: List<Int>, val drop: List<Int>, val prefetch: Int?)`; `object ItemResidency { fun plan(live: IntRange, resident: Set<Int>, itemCount: Int): Residency }` – upload live items not resident; drop resident items below `live.first`; prefetch `live.last + 1` if `< itemCount` and not resident.
  - `object VideoDuration { fun defaultMs(count: Int, style: VideoStyle): Int; fun clampMs(ms: Int): Int; fun countProblem(count: Int): String? }`.
  - `sealed interface VideoSource { val key: String; data class PhotoSrc(val photoId: String) : VideoSource; data class CollageSrc(val collageId: String) : VideoSource }` (`key` = `p:<id>` / `c:<id>`); `object VideoPicks { fun initial(pickable: List<String>, shares: List<DriveShare>): List<String>; fun resolve(session: Session, keys: List<String>): List<VideoSource> }`.

- [ ] **Step 1: Write the failing tests**
  - `KenBurnsTest`: `crop(Motion(1f,1f,.5f,.5f,.5f,.5f), 0.3f, COVER) == NormRect(0f,0f,1f,1f)`; centred zoom 1.10 → width `1/1.1` (±1e-5), left `0.0454545`; `Motion(1.15f,1.15f,0f,.5f,0f,.5f)` at COVER → left `0f` (clamped); same motion at `FIT_BLUR` → centre `(0.5,0.5)`; zoom 1.0→1.1 at progress 0.5 → width `1/1.05`; every motion of every `VideoStyle` has `1f <= zoom <= ZOOM_MARGIN`. `FitMode.of`: 4000×6000 → COVER, 1080×1920 → COVER, 3000×4000 → COVER, 4000×5000 → FIT_BLUR, 1000×1000 → FIT_BLUR, 6000×4000 → FIT_BLUR, 600×1800 → FIT_BLUR, 1080×1920 with `isCollage = true` → FIT_BLUR.
  - `FramePlacementTest`: COVER 4000×6000 → `foreground == PxRect(-115, 0, 1472, 2208)`, `backdrop == null`, `renderLongEdge == 2208`; FIT_BLUR 6000×4000 → `foreground == PxRect(81, 744, 1080, 720)`, `backdrop == PxRect(-1035, 0, 3312, 2208)`, `renderLongEdge == 1080`; COVER 800×1200 → `renderLongEdge == 1200` (capped at original).
  - `VideoTimelineTest`:
    - n = 3, 15 000 ms, `NHE_NHANG` (all COVER) → items `[0,5800]`, `[5000,10800]`, `[10000,15000]`; n = 20, 30 000 ms → item 5 is `[7500, 9600]` (transition shrunk to 600).
    - `frameCount == 450` for 15 000 ms; `ptsUs(1) == 33_333`, `ptsUs(30) == 1_000_000`, `ptsUs(449) == 14_966_666`; `ptsUs` strictly increasing over all frames.
    - `frameAt(2500.0)` → one layer, item 0, α 1, dest `NormRect(0,0,1,1)`, `logoAlpha == 1f`; `frameAt(5400.0)` → layers `[item 0 α 1, item 1 α 0.5]`; `frameAt(0.0)` → `logoAlpha == 0f`; `frameAt(200.0)` → `logoAlpha == 0.5f`; `frameAt(14600.0)` → `logoAlpha == 0.5f`.
    - `DIP_BLACK` mid-transition → total α of layers == 0; `SLIDE_UP` mid-transition → outgoing dest `(0,-0.5,1,0.5)`, incoming dest `(0,0.5,1,1.5)`, both α 1.
    - `liveItems(5400.0) == 0..1`, `liveItems(2500.0) == 0..0`.
    - **(Review Focus 4)** for each style × n ∈ {3, 10, 20} × total ∈ {15 000, 30 000} × modes alternating COVER/FIT_BLUR, at every frame: ≤ 2 layers; every crop inside [0,1] (±1e-5) with `right−left == bottom−top` (±1e-5); every `FIT_BLUR` crop centred at 0.5; the crop of item `i` at `items[i].startMs` equals `KenBurns.crop(motion, 0f, mode)`.
    - `ItemResidency`: `plan(0..0, {}, 5) == Residency([0], [], 1)`; `plan(1..1, {0,1}, 5) == Residency([], [0], 2)`; `plan(4..4, {3,4}, 5) == Residency([], [3], null)`; walking every frame of a 20-item timeline and applying the plan keeps `resident.size <= 3`.
    - **(Review Focus 5)** `VideoSize.choose { _, _ -> true } == VideoSize(1080, 1920)`; `choose { w, h -> w == 720 && h == 1280 } == VideoSize(720, 1280)`; `choose { _, _ -> false } == null`.
  - `VideoDurationTest`: `defaultMs(3, NHE_NHANG) == 15000`, `defaultMs(8, NHE_NHANG) == 24000`, `defaultMs(12, SOI_DONG) == 24000`, `defaultMs(20, DIEN_ANH) == 30000`; `clampMs(14000) == 15000`, `clampMs(31000) == 30000`, `clampMs(17400) == 17000`, `clampMs(17600) == 18000`; `countProblem(2) == "Chọn ít nhất 3 ảnh"`, `countProblem(21) == "Chọn tối đa 20 ảnh"`, `countProblem(3) == null`; `VideoSpec.estimatedBytes(30_000) == 30_480_000L`.
  - `VideoPicksTest`: `initial(["p:a","p:b","p:c","c:x"], [share(t=1, ["p:a"]), share(t=2, ["c:x","p:c","p:zzz"])]) == ["p:c","c:x"]`; no shares → `[]`; newest share with 25 pickable keys → first 20 in pickable order. **(Review Focus 2)** `resolve` keeps order and maps saved photo → `PhotoSrc`, saved collage → `CollageSrc`; drops unsaved photo, unknown photo id, unknown collage, `v:` keys, duplicates; caps at 20.
- [ ] **Step 2: Run `./gradlew -q :edit:test --tests 'com.tetherlut.edit.video.*'`** → FAIL (classes missing).
- [ ] **Step 3: Implement** the interfaces above in the listed files.
- [ ] **Step 4: Run `./gradlew -q :edit:test`** → PASS; run the API-floor `grep` from Global Constraints → no output.
- [ ] **Step 5: Commit** `feat(edit): dòng thời gian video ngắn – Ken Burns, chuyển cảnh, chọn ảnh` (message file, `git commit -F`, trailers).

### Task 2: Music trim, fades, PCM shaping, mux interleave (`:edit`, `com.tetherlut.edit.video`)

**Files:**
- Create: `edit/src/main/kotlin/com/tetherlut/edit/video/MusicPlan.kt` (`MusicPlan`, `MusicTrim`), `PcmShaper.kt`, `MuxInterleave.kt`, `WavWriter.kt`
- Test: `edit/src/test/kotlin/com/tetherlut/edit/video/MusicPlanTest.kt`, `PcmShaperTest.kt`, `MuxInterleaveTest.kt`, `WavWriterTest.kt`

**Interfaces:**
- Produces:
  - `data class MusicPlan(val startUs: Long, val lengthUs: Long, val fadeInUs: Long, val fadeOutUs: Long, val shorterThanVideo: Boolean) { fun totalFrames(sampleRate: Int): Long; fun gain(outFrame: Long, sampleRate: Int): Float; companion object { fun of(musicDurationUs: Long, requestedStartUs: Long, videoDurationUs: Long): MusicPlan; fun problem(musicDurationUs: Long): String? } }` – start clamped to `[0, duration − 1 s]`; `lengthUs = min(video, duration − start)`; `fadeInUs = if (start > 0) 300 ms else 0`; `fadeOutUs = min(2 s, lengthUs / 4)`; `shorterThanVideo = lengthUs < videoDurationUs`; `totalFrames = lengthUs × sampleRate / 1e6`; `gain` linear ramps, 0 at/after `totalFrames`. `problem(< 1 s) == "File nhạc quá ngắn (dưới 1 giây)"`.
  - `object MusicTrim { fun keep(chunkPtsUs: Long, chunkFrames: Int, sampleRate: Int, plan: MusicPlan, framesOut: Long): IntRange }` – frames of a decoded chunk to keep: skip `ceil((startUs − chunkPtsUs) × sr / 1e6)` frames before the start, stop at `totalFrames − framesOut`; empty range when nothing is kept.
  - `object PcmShaper { fun outChannels(channelsIn: Int): Int; fun shape(input: ShortArray, keep: IntRange, channelsIn: Int, firstOutFrame: Long, sampleRate: Int, plan: MusicPlan): ShortArray }` – interleaved 16-bit in/out; > 2 channels → channels 0 and 1; gain per frame, rounded, clamped to `Short` range.
  - `object MuxInterleave { fun nextBatchEnd(audioPtsUs: LongArray, from: Int, videoPtsUs: Long): Int }` – first index ≥ `from` whose pts > `videoPtsUs`.
  - `object WavWriter { fun sine(sampleRate: Int, channels: Int, seconds: Int, freqHz: Int): ByteArray }` – 16-bit PCM WAV (44-byte header) used by the on-device self-check.

- [ ] **Step 1: Write the failing tests**
  - **(Review Focus 1)** `MusicPlanTest`: `of(180 s, 0, 20 s) == MusicPlan(0, 20 s, 0, 2 s, false)`; `of(10 s, 0, 20 s)` → `lengthUs == 10 s`, `fadeOutUs == 2 s`, `shorterThanVideo == true`; `of(6 s, 0, 20 s).fadeOutUs == 1_500_000`; `of(180 s, 30 s, 20 s).fadeInUs == 300_000`; `of(180 s, 179.5 s, 20 s)` → `startUs == 179 s`, `lengthUs == 1 s`; `problem(800_000) == "File nhạc quá ngắn (dưới 1 giây)"`, `problem(1_000_000) == null`. Gain at 48 kHz with fade-in 300 ms: frame 0 → 0, frame 7200 → 0.5 (±1e-3), middle → 1; `of(180 s,0,20 s).gain(totalFrames − 1, 48000) < 0.001`; `gain(totalFrames, 48000) == 0f`; `totalFrames(44100) == 882_000` for 20 s.
  - `MusicTrim`: chunk pts 29 990 000, 1024 frames, 48 kHz, start 30 s → `480 until 1024`; chunk ending before start → empty; `framesOut = 959_500` of 960 000 total → `0 until 500`.
  - `PcmShaperTest`: `outChannels(1) == 1`, `(2) == 2`, `(6) == 2`; 6-channel frame `[1,2,3,4,5,6]` at gain 1 → `[1,2]`; mono `[1000]` at a frame with gain 0.5 → `[500]`; `Short.MAX_VALUE` at gain 1 stays `Short.MAX_VALUE`; `keep = 1 until 3` of a 4-frame stereo chunk returns 4 samples.
  - `MuxInterleaveTest`: pts `[0, 21333, 42666, 64000]`: `nextBatchEnd(pts, 0, 42666) == 3`; `nextBatchEnd(pts, 3, 50000) == 3`; `nextBatchEnd(pts, 0, Long.MAX_VALUE) == 4`.
  - `WavWriterTest`: `sine(44100, 2, 1, 440)` has size `44 + 176_400`; bytes 0–3 `RIFF`, 8–11 `WAVE`, little-endian channels at 22 = 2, sample rate at 24 = 44100, data size at 40 = 176 400.
- [ ] **Step 2: Run `./gradlew -q :edit:test --tests 'com.tetherlut.edit.video.*'`** → FAIL.
- [ ] **Step 3: Implement** (arrays only, no `java.nio`).
- [ ] **Step 4: Run `./gradlew -q :edit:test`** → PASS; API-floor `grep` → no output.
- [ ] **Step 5: Commit** `feat(edit): cắt nhạc, làm mờ dần và xen kẽ âm thanh cho video`.

### Task 3: `VideoClip` in the Buổi, MediaStore video, Drive upload of `v:` items (`:edit` + `:app`)

**Files:**
- Modify: `edit/src/main/kotlin/com/tetherlut/edit/session/Model.kt` (add `VideoClip`, `Session.videos`), `SessionOps.kt` (`addVideo`, `removeVideo`), `edit/src/main/kotlin/com/tetherlut/edit/drive/UploadPlanner.kt` (use `SavedItems`), `DriveState.kt` (doc: key may be `v:<id>`)
- Create: `edit/src/main/kotlin/com/tetherlut/edit/session/SavedItems.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/drive/DriveSync.kt` (sessions-flow key set, `savedAtOf`, `fileNameFor` → `SavedItems`), `MediaStoreBody.kt` (content type from resolver), `app/src/main/kotlin/com/tetherlut/app/media/MediaStoreWriter.kt` (video collection), `PhotoExporter.kt` (`ExportNaming` video names)
- Test: `edit/src/test/kotlin/com/tetherlut/edit/session/SessionOpsTest.kt`, `SavedItemsTest.kt` (new), `edit/src/test/kotlin/com/tetherlut/edit/drive/UploadPlannerTest.kt`, `app/src/test/kotlin/com/tetherlut/app/drive/DriveSyncTest.kt`, `MediaStoreBodyTest.kt` (new), `app/src/test/kotlin/com/tetherlut/app/media/ExportNamingTest.kt`

**Interfaces:**
- Consumes: `VideoStyle` (Task 1).
- Produces:
  - `@Serializable data class VideoClip(val id: String, val createdAtMs: Long, val fileName: String, val durationMs: Int, val style: VideoStyle, val itemKeys: List<String>, val withMusic: Boolean, val withLogo: Boolean, val saved: SavedInfo)`; `Session.videos: List<VideoClip> = emptyList()` (old JSON without `videos` still loads).
  - `SessionOps.addVideo(s: Session, v: VideoClip): Session`, `SessionOps.removeVideo(s: Session, id: String): Session` (removes the entry only; the gallery file stays).
  - `data class SavedItem(val key: String, val saved: SavedInfo, val driveFileName: String)`; `object SavedItems { fun all(s: Session): List<SavedItem>; fun find(s: Session, key: String): SavedItem? }` – `p:` (name `<base>_TL.jpg`), `c:` (`TetherLUT_<id>.jpg`), `v:` (`VideoClip.fileName`). `UploadPlanner.plan` and `DriveSync` use only this for keys/names/`savedAtMs`.
  - `MediaStoreBody.contentType(resolverType: String?): String` – `image/*` or `video/*` kept, anything else → `image/jpeg`; `of(...)` uses `resolver.getType(uri)`.
  - `MediaStoreWriter.write(resolver, file, displayName, relativePath, dateTakenMs, replaceUri, log, mime: String = "image/jpeg", durationMs: Long? = null): Uri` – `mime` starting `video/` → `MediaStore.Video.Media.EXTERNAL_CONTENT_URI` with `MediaStore.Video.Media.*` columns (+ `DURATION` when given); API 28 path unchanged (DATA under external storage + `uniqueName`). `MediaStoreWriter.isVideo(mime: String): Boolean`.
  - `ExportNaming.videoFileName(sessionName: String, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String` = `"<cleanName or TetherLUT>_video_<yyyyMMdd_HHmmss>.mp4"`; `ExportNaming.videoRelativePath(sessionName: String): String` = `"Movies/TetherLUT/<cleanName>"` or `"Movies/TetherLUT"`.

- [ ] **Step 1: Write the failing tests**
  - `SessionOpsTest`: `addVideo` appends; `removeVideo` removes only that id; `EditJson.decodeFromString(Session.serializer(), """{"id":"s","name":"n","createdAtMs":1}""").videos.isEmpty()`; a session with one `VideoClip` round-trips through `EditJson`.
  - `SavedItemsTest`: Buổi with saved photo `DSC1.JPG`, saved collage `k`, video `v1` (`fileName = "Lan_video_20261213_101500.mp4"`) and one unsaved photo → keys `p:…`, `c:k`, `v:v1` with names `DSC1_TL.jpg`, `TetherLUT_k.jpg`, `Lan_video_20261213_101500.mp4`; `find(s, "v:v1")` non-null; `find(s, "v:nope") == null`.
  - `UploadPlannerTest`: saved video → `Upload(key = "v:v1", fileName = "Lan_video_20261213_101500.mp4", replaceId = null)`; with `autoUpload = false` the video is uploaded only while it is in an unfinished share; existing photo/collage cases still pass.
  - `DriveSyncTest`: adding a `VideoClip` to the fake sessions triggers one resumable upload whose metadata name ends `.mp4`, and a share created with `["v:v1"]` gets the video copied after upload.
  - `MediaStoreBodyTest`: `contentType("video/mp4") == "video/mp4"`, `contentType("image/png") == "image/png"`, `contentType(null) == "image/jpeg"`, `contentType("application/octet-stream") == "image/jpeg"`.
  - `ExportNamingTest`: `videoFileName("Lan & Minh", <2026-12-13T10:15:00Z ms>, ZoneOffset.UTC) == "Lan & Minh_video_20261213_101500.mp4"`; `videoFileName("", …)` starts `TetherLUT_video_`; `videoRelativePath("Lan/Minh") == "Movies/TetherLUT/LanMinh"`; `videoRelativePath("") == "Movies/TetherLUT"`; `MediaStoreWriter.isVideo("video/mp4")` true, `isVideo("image/jpeg")` false.
- [ ] **Step 2: Run `./gradlew -q :edit:test :app:testDebugUnitTest`** → FAIL.
- [ ] **Step 3: Implement.** Keep `TabletVisibility`/`TabletBridge` and `ClientPickLogic.pickable` unchanged (no videos on the tablet or in the photo picker).
- [ ] **Step 4: Run `./gradlew :edit:test :app:testDebugUnitTest :app:assembleDebug`** → PASS.
- [ ] **Step 5: Commit** `feat: mục video trong Buổi, lưu vào Movies và tải lên Drive`.

### Task 4: Encoder core – GL frames, AAC transcoding, muxing, self-check (`:app`, `com.tetherlut.app.video`)

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/video/VideoError.kt`, `EglEncoderSurface.kt`, `GlFrameRenderer.kt` (+ `GlQuad`, `VideoShaders`), `AudioTranscoder.kt` (`EncodedAudio`, `AudioSample`, `AudioTranscoder`, `MusicProbe`), `VideoEncoder.kt` (`ItemLoader`, `VideoEncoder`), `VideoCodecSupport.kt`, `VideoSelfCheck.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/ui/settings/SettingsScreen.kt` (button "Kiểm tra dựng video" under the GPU status line, result text below), `app/src/main/res/values/strings.xml`
- Test: `app/src/test/kotlin/com/tetherlut/app/video/GlQuadTest.kt`, `VideoShadersTest.kt`

**Interfaces:**
- Consumes: `VideoTimeline`, `FrameDraw`, `Layer`, `NormRect`, `ItemResidency`, `VideoSize`, `VideoSpec` (Task 1); `MusicPlan`, `MusicTrim`, `PcmShaper`, `MuxInterleave`, `WavWriter` (Task 2).
- Produces:
  - `class VideoError(val messageVi: String) : Exception(messageVi)`.
  - `object GlQuad { fun vertices(dest: NormRect, crop: NormRect): FloatArray }` – triangle strip, 4 × (x, y, u, v): x = `2·left−1`, y = `1−2·top`; u/v = crop left/top… right/bottom with **no vertical flip** (`GLUtils.texImage2D` puts bitmap row 0 at v = 0).
  - `object VideoShaders { const val VERTEX: String; const val FRAGMENT: String }` – GLSL ES 1.00; fragment `gl_FragColor = texture2D(uTex, vUv) * uAlpha;`.
  - `class EglEncoderSurface(surface: android.view.Surface) { fun makeCurrent(); fun setPresentationTimeNs(ns: Long); fun swapBuffers(): Boolean; fun release() }` – config RGBA8888, `EGL_RENDERABLE_TYPE = EGL_OPENGL_ES2_BIT`, `EGLExt.EGL_RECORDABLE_ANDROID = 1`; ES 2 context; `eglCreateWindowSurface(…, surface, [EGL_NONE])`.
  - `class GlFrameRenderer(width: Int, height: Int) { fun upload(item: Int, bitmap: Bitmap); fun drop(item: Int); fun setLogo(overlay: Bitmap?); fun draw(frame: FrameDraw); fun release() }` – textures `GL_LINEAR`, `GL_CLAMP_TO_EDGE`, no mipmaps (NPOT on ES 2); blending `glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)` (Android bitmaps upload premultiplied); per frame: viewport, clear opaque black, layers in order, logo overlay full-frame with `logoAlpha`.
  - `class AudioSample(val data: ByteArray, val ptsUs: Long, val flags: Int)`; `class EncodedAudio(val format: android.media.MediaFormat, val samples: List<AudioSample>)`; `object AudioTranscoder { suspend fun transcode(file: File, plan: MusicPlan, log: (String) -> Unit): EncodedAudio }` (runs on `Dispatchers.IO`, checks cancellation per buffer, any codec/extractor failure → `VideoError("Không đọc được file nhạc này – chọn file khác hoặc tạo không nhạc")`, rate > 48 000 → `VideoError("File nhạc có tần số lấy mẫu trên 48 kHz – chọn file khác")`); `object MusicProbe { suspend fun durationUs(file: File): Long? }` (track `KEY_DURATION`, else `MediaMetadataRetriever`).
  - `fun interface ItemLoader { suspend fun load(index: Int): Bitmap }` (prepared `PREP_W×PREP_H` ARGB_8888; the encoder recycles it after upload).
  - `class VideoEncoder(log: (String) -> Unit) { suspend fun encode(timeline: VideoTimeline, size: VideoSize, loader: ItemLoader, logoOverlay: Bitmap?, audio: EncodedAudio?, out: File, onProgress: (framesDone: Int, frameCount: Int) -> Unit) }` – runs on its own `Executors.newSingleThreadExecutor().asCoroutineDispatcher()` closed in `finally`; prefetch via `async(Dispatchers.IO) { loader.load(i) }` per `ItemResidency.plan`.
  - `object VideoCodecSupport { fun chooseSize(): VideoSize? }` – `MediaCodecList(REGULAR_CODECS)` encoders of `video/avc` with `COLOR_FormatSurface` in `colorFormats`, size via `videoCapabilities.isSizeSupported`, fed to `VideoSize.choose`.
  - `object VideoSelfCheck { suspend fun run(cacheDir: File, log: (String) -> Unit): String }` – 2-item, 2000 ms `NHE_NHANG` timeline of solid red/blue bitmaps + `WavWriter.sine(44100, 2, 2, 440)` music; reads the MP4 back with `MediaExtractor`: returns `"Dựng video: OK (<w>×<h>)"` when it has a `video/avc` track of the chosen size and an `audio/mp4a-latm` track and duration 1.9–2.1 s, else `"Dựng video lỗi: <lý do>"`.

Encoder sequence (the parts that are easy to get wrong):

```kotlin
val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
    setInteger(MediaFormat.KEY_BIT_RATE, VideoSpec.VIDEO_BITRATE)
    setInteger(MediaFormat.KEY_FRAME_RATE, VideoSpec.FPS)
    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VideoSpec.I_FRAME_INTERVAL_S)
}
codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
input = codec.createInputSurface()          // after configure(), before start()
codec.start()
egl = EglEncoderSurface(input); egl.makeCurrent(); renderer = GlFrameRenderer(size.width, size.height)
muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)   // path ctor: API 18
for (k in 0 until timeline.frameCount) {
    coroutineContext.ensureActive()
    drain(eos = false)                        // keep output flowing so eglSwapBuffers never blocks
    /* residency: upload/drop textures for timeline.liveItems(t) */
    renderer.draw(timeline.frameAt(timeline.timeMsOf(k)))
    egl.setPresentationTimeNs(timeline.ptsUs(k) * 1000)
    egl.swapBuffers()
    onProgress(k + 1, timeline.frameCount)
}
codec.signalEndOfInputStream()                // Surface input: never queueInputBuffer(EOS)
drain(eos = true)                             // until BUFFER_FLAG_END_OF_STREAM, or 5 s without output
writeAudioUpTo(Long.MAX_VALUE)
if (muxerStarted) muxer.stop()
```

`drain`: `dequeueOutputBuffer(info, 10_000)`; `INFO_TRY_AGAIN_LATER` → return unless `eos`; `INFO_OUTPUT_FORMAT_CHANGED` → `check(!muxerStarted)`, `videoTrack = muxer.addTrack(codec.outputFormat)`, `audioTrack = audio?.let { muxer.addTrack(it.format) }`, `muxer.start()`; index ≥ 0 → ignore `BUFFER_FLAG_CODEC_CONFIG` buffers (csd is in the format), else `check(muxerStarted)`, `buf.position(info.offset)`, `buf.limit(info.offset + info.size)`, `writeAudioUpTo(info.presentationTimeUs)` (via `MuxInterleave.nextBatchEnd`, `ByteBuffer.wrap(sample.data)`), `muxer.writeSampleData(videoTrack, buf, info)`; always `releaseOutputBuffer(index, false)`. `finally` (each step in its own try, errors only logged): `codec.stop()/release()`, `renderer.release()`, `egl.release()`, `input.release()`, `muxer.release()`; on any failure/cancel delete `out`.

Audio sequence: `MediaExtractor.setDataSource(file.path)`, select the first `audio/` track, `seekTo(plan.startUs, SEEK_TO_PREVIOUS_SYNC)`; decoder `createDecoderByType(mime)` + `configure(trackFormat, null, null, 0)`; read sample rate and channel count from the **decoder's** `INFO_OUTPUT_FORMAT_CHANGED` format (HE-AAC tracks report half the real rate), reject `KEY_PCM_ENCODING` other than `AudioFormat.ENCODING_PCM_16BIT`; then create the AAC encoder (`createAudioFormat(MIMETYPE_AUDIO_AAC, rate, PcmShaper.outChannels(ch))`, `KEY_AAC_PROFILE = AACObjectLC`, `KEY_BIT_RATE = AUDIO_BITRATE`, `KEY_MAX_INPUT_SIZE = 65_536`). Decoder output: honour `info.offset/size`, read with `order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()`, `MusicTrim.keep` → `PcmShaper.shape` → queue into encoder input buffers in pieces ≤ capacity with `pts = framesOut × 1_000_000 / rate`; when `framesOut == plan.totalFrames(rate)` or the decoder hits EOS, queue an empty buffer with `BUFFER_FLAG_END_OF_STREAM`. Keep the encoder's output format (has `csd-0`), skip `CODEC_CONFIG` buffers, copy the rest into `AudioSample`s.

- [ ] **Step 1: Write the failing tests**
  - `GlQuadTest`: `vertices(NormRect(0f,0f,1f,1f), NormRect(.1f,.2f,.9f,.8f))` equals `[-1,1,.1,.2, -1,-1,.1,.8, 1,1,.9,.2, 1,-1,.9,.8]` (±1e-6); dest `(0,-0.5,1,0.5)` gives top y `2.0` and bottom y `0.0`.
  - `VideoShadersTest`: `FRAGMENT` contains `texture2D(uTex, vUv) * uAlpha` and `precision mediump float`; neither shader contains `#version 300`; `VERTEX` declares `aPos` and `aUv`.
- [ ] **Step 2: Run `./gradlew -q :app:testDebugUnitTest --tests 'com.tetherlut.app.video.*'`** → FAIL.
- [ ] **Step 3: Implement** the classes per the interfaces and the two sequences above; add the Settings button (runs `VideoSelfCheck.run` on `Dispatchers.IO`, shows "Đang kiểm tra…" then the result line; logs the result).
- [ ] **Step 4: Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`** → PASS.
- [ ] **Step 5: Commit** `feat(app): bộ mã hóa video H.264/AAC bằng MediaCodec + OpenGL`.

### Task 5: Video job, controller and foreground service (`:app`)

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/video/VideoRequest.kt` (`MusicChoice`, `VideoRequest`, `VideoProgress`, `VideoState`), `VideoJobLogic.kt`, `VideoCache.kt`, `ItemComposer.kt`, `VideoJob.kt`, `VideoController.kt`, `VideoService.kt`, `VideoNotifLogic.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/template/CollageExporter.kt` (add `renderForVideo`), `app/src/main/kotlin/com/tetherlut/app/TetherApp.kt` (`val video: VideoController by lazy`, `VideoCache.sweep()` in `onCreate` on IO), `app/src/main/AndroidManifest.xml`, `strings.xml`
- Test: `app/src/test/kotlin/com/tetherlut/app/video/VideoControllerTest.kt`, `VideoCacheTest.kt`, `VideoJobLogicTest.kt`, `VideoNotifLogicTest.kt`

**Interfaces:**
- Consumes: `VideoPicks.resolve`, `VideoSource`, `FitMode`, `FramePlacement`, `VideoTimeline`, `VideoDuration`, `VideoSpec` (Task 1); `MusicPlan` (Task 2); `VideoClip`, `SessionOps.addVideo`, `MediaStoreWriter.write(…, mime = "video/mp4", durationMs)`, `ExportNaming.videoFileName/videoRelativePath` (Task 3); `VideoEncoder`, `AudioTranscoder`, `VideoCodecSupport`, `VideoError` (Task 4); existing `PhotoRenderer.render(session, photoId, maxLongEdge)`, `ImageLoader.orientedSize(file)`, `ExportGate.mutex`, `LogoStore.load()`, `LogoPainter.draw`, `SettingsStore.get().logo`, `SessionRepository.update`.
- Produces:
  - `data class MusicChoice(val file: File, val displayName: String, val durationUs: Long, val startUs: Long)`; `data class VideoRequest(val sessionId: String, val keys: List<String>, val style: VideoStyle, val totalMs: Int, val music: MusicChoice?, val withLogo: Boolean)`.
  - `sealed interface VideoProgress { data class Preparing(val done: Int, val total: Int); data class Encoding(val fraction: Float); data object Saving }`; `sealed interface VideoState { data object Idle; data class Running(val progress: VideoProgress); data class Done(val sessionId: String, val clip: VideoClip, val skipped: Int); data class Failed(val messageVi: String); data object Cancelled }`.
  - `object VideoJobLogic { fun spaceProblem(usableBytes: Long, totalMs: Int): String?; fun afterPrepare(total: Int, failed: Int): String? }` – needs `2 × estimatedBytes + 50 MB` → else `"Bộ nhớ trống không đủ để dựng video"`; `total − failed < 3` → `"Chỉ dựng được ${total − failed} ảnh, cần ít nhất 3"`.
  - `class VideoCache(root: File) { fun newJobDir(): File; fun sweep(keep: File? = null); val musicDir: File; suspend fun importMusic(resolver: ContentResolver, uri: Uri): File }` – jobs under `root/jobs/<uuid>`; `sweep` deletes every job dir except `keep`; `importMusic` copies to `musicDir/current.<ext from display name or "audio">` replacing the previous file, aborts past `VideoSpec.MAX_MUSIC_BYTES` with `VideoError("File nhạc quá lớn (tối đa 100 MB)")`.
  - `object ItemComposer { fun compose(src: Bitmap, placement: Placement): Bitmap }` – `PREP_W×PREP_H` ARGB_8888; `FIT_BLUR`: backdrop = `src` scaled to 1/32 of the backdrop rect with filtering then drawn into the backdrop rect with `FILTER_BITMAP_FLAG` (cheap blur, no RenderScript), then `0x59000000` scrim; foreground drawn into its rect.
  - `CollageExporter.renderForVideo(session: Session, collage: Collage, outW: Int): Bitmap` – same as save rendering with `logo = null`, `placeholders = false`, no MediaStore write, no `ExportGate` (caller holds it).
  - `class VideoJob(app: TetherApp) { suspend fun run(req: VideoRequest, jobDir: File, progress: (VideoProgress) -> Unit): VideoState.Done }` – order: `resolve` + `countProblem`; `spaceProblem(cacheDir.usableSpace)`; `VideoCodecSupport.chooseSize() ?: throw VideoError("Máy không hỗ trợ dựng video H.264 dọc")`; music → `AudioTranscoder.transcode(MusicPlan.of(…))` (before prepare: fail fast); prepare each source under `ExportGate.mutex.withLock` (photo: `PhotoRenderer.render(session, id, FramePlacement.renderLongEdge(...))`; collage: `renderForVideo(..., VideoSpec.WIDTH)`), compose, JPEG q92 to `jobDir/item_<i>.jpg`, recycle; per-item failure (not cancellation) → log + skip, then `afterPrepare`; logo overlay when `withLogo` and `LogoStore.load() != null`; `VideoEncoder.encode` to `jobDir/out.mp4`; then under `withContext(NonCancellable)`: `MediaStoreWriter.write` + `repository.update { SessionOps.addVideo(it, clip) }`.
  - `class VideoController(scope: CoroutineScope, runner: suspend (VideoRequest, File, (VideoProgress) -> Unit) -> VideoState.Done, cache: VideoCache, onRunning: (Boolean) -> Unit, log: (String) -> Unit) { val state: StateFlow<VideoState>; fun start(req: VideoRequest): Boolean; fun cancel(); fun acknowledge() }` – `start` returns false while `Running`; `VideoError` → `Failed(messageVi)`; other exceptions → `Failed("Không dựng được video, xem log")`; cancel → `Cancelled`; job dir always deleted in `finally`; `onRunning(true/false)` around the run; `acknowledge()` turns `Done/Failed/Cancelled` into `Idle`.
  - `object VideoNotifLogic { fun percent(p: VideoProgress): Int; fun text(p: VideoProgress): String; fun shouldPost(lastAtMs: Long, nowMs: Long, lastPct: Int, pct: Int): Boolean }` – prepare `30·done/total`, encode `30 + 65·fraction`, saving 95 (all floored to Int); texts `"Đang chuẩn bị ảnh 3/12"`, `"Đang dựng video 62%"`, `"Đang lưu vào thư viện…"`; post when pct changed and ≥ 500 ms passed.
  - `VideoService` – `onStartCommand`: `ServiceCompat.startForeground(this, 9, notification, if (SDK_INT >= 35) FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else FOREGROUND_SERVICE_TYPE_DATA_SYNC)` (failure → log, job keeps running while the app is visible); partial wake lock `"tetherlut:video"` with 30-min timeout; collects `app.video.state` to update the progress notification (action "Hủy" → `app.video.cancel()`); when the state leaves `Running` → posts a final non-ongoing notification with id 10 (tablet uses 8, progress 9; "Đã lưu video vào thư viện" / "Dựng video thất bại" / none on cancel), `stopForeground(STOP_FOREGROUND_REMOVE)`, `stopSelf()`; `onTimeout(startId, fgsType)` → `app.video.cancel()` + `stopSelf()`. `TetherApp` wires `onRunning(true)` → `VideoService.start(context)` (try/catch, never throws).
  - Manifest: `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_MEDIA_PROCESSING`; `<service android:name="com.tetherlut.app.video.VideoService" android:exported="false" android:foregroundServiceType="dataSync|mediaProcessing" />`.

- [ ] **Step 1: Write the failing tests**
  - **(Review Focus 3)** `VideoControllerTest` (fake runner suspending on a `CompletableDeferred`, `runBlocking`): `start` → state `Running`, `onRunning(true)`; second `start` → `false`; `cancel()` → state `Cancelled`, the job dir passed to the runner no longer exists, `onRunning(false)`; runner throws `VideoError("X")` → `Failed("X")`; runner throws `IllegalStateException` → `Failed("Không dựng được video, xem log")`; runner returns → `Done`; `acknowledge()` → `Idle` and `start` works again.
  - **(Review Focus 3)** `VideoCacheTest` (temp dir): two `newJobDir()` dirs with files → `sweep(keep = second)` deletes only the first; `sweep()` deletes both; `musicDir` untouched by `sweep`.
  - **(Review Focus 2)** `VideoJobLogicTest`: `afterPrepare(5, 2) == null`; `afterPrepare(4, 2) == "Chỉ dựng được 2 ảnh, cần ít nhất 3"`; `spaceProblem(200_000_000, 30_000) == null`; `spaceProblem(100_000_000, 30_000) == "Bộ nhớ trống không đủ để dựng video"`.
  - `VideoNotifLogicTest`: `percent(Preparing(3, 12)) == 7`, `percent(Encoding(0.5f)) == 62`, `percent(Saving) == 95`; texts as above; `shouldPost(0, 400, 10, 11) == false`, `shouldPost(0, 600, 10, 11) == true`, `shouldPost(0, 600, 11, 11) == false`.
- [ ] **Step 2: Run `./gradlew -q :app:testDebugUnitTest --tests 'com.tetherlut.app.video.*'`** → FAIL.
- [ ] **Step 3: Implement.** `VideoJob` never touches Main; all `Bitmap`s recycled in `finally`.
- [ ] **Step 4: Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`** → PASS.
- [ ] **Step 5: Commit** `feat(app): dựng video chạy nền có tiến độ và nút Hủy`.

### Task 6: "Video ngắn" screen, Buổi entry, music, logo, QR (`:app`)

**Files:**
- Create: `app/src/main/kotlin/com/tetherlut/app/ui/video/VideoScreen.kt`, `VideoViewModel.kt`, `VideoUiLogic.kt`
- Modify: `app/src/main/kotlin/com/tetherlut/app/ui/AppNav.kt` (route `video/{sessionId}`), `ui/session/SessionScreen.kt` (button "Video ngắn" next to "Khách chọn ảnh"; section "Video" listing `session.videos` newest first: name, length, Drive badge via `itemStatus(s.id, "v:<id>")`, "Xem" (`ACTION_VIEW`, `video/mp4`, `FLAG_GRANT_READ_URI_PERMISSION`), "QR", "Xóa khỏi buổi" with confirm "Xóa video khỏi buổi? File trong thư viện vẫn còn."), `ui/share/ClientPickLogic.kt` + `QrScreen.kt` (noun), `strings.xml`
- Test: `app/src/test/kotlin/com/tetherlut/app/ui/video/VideoUiLogicTest.kt`, `app/src/test/kotlin/com/tetherlut/app/ui/share/ClientPickLogicTest.kt`

**Interfaces:**
- Consumes: `VideoPicks.initial`, `VideoDuration`, `VideoStyle`, `VideoSpec` (Task 1); `MusicPlan` (Task 2); `VideoClip` (Task 3); `MusicProbe` (Task 4); `VideoController`, `VideoRequest`, `MusicChoice`, `VideoState`, `VideoCache.importMusic` (Task 5); `ClientPickLogic.pickable`, `DriveSync.shares/createShare/itemStatus`, `Routes.qr`, thumbnails used by `ClientPickScreen`.
- Produces:
  - `object VideoUiLogic { fun createDisabledReason(selected: Int, running: Boolean, musicLoading: Boolean): String?; fun toggle(selection: List<String>, key: String): Pair<List<String>, String?>; fun timeLabel(ms: Long): String; fun maxMusicStartMs(durationMs: Long): Long; fun logoSwitch(hasLogoFile: Boolean, onSave: Boolean): Pair<Boolean, Boolean> }` – reason priority: running `"Đang dựng một video khác"`, music loading `"Đang đọc file nhạc…"`, then `VideoDuration.countProblem`; `toggle` keeps selection order, adding a 21st returns the same list + `"Chọn tối đa 20 ảnh"`; `timeLabel(65_000) == "1:05"`; `maxMusicStartMs = max(0, duration − 5000)`; `logoSwitch` = (enabled = hasLogoFile, checked = hasLogoFile && onSave).
  - `ClientPickLogic.itemNoun(keys: List<String>): String` – `"video"` when all keys start with `v:`, else `"ảnh"`; `QrScreen` uses it in "Đã có x/n …".
- Screen (top to bottom): title "Video ngắn"; grid of pickable items (pre-selected from `VideoPicks.initial`, notice "Đã chọn sẵn n ảnh khách chọn" when non-empty, order badge 1..n); chips "Kiểu dựng": Nhẹ nhàng / Điện ảnh / Sôi động; slider "Độ dài: n giây" 15–30 (default `VideoDuration.defaultMs`, re-defaulted when count/style change until the user moves the slider); "Nhạc": "Chọn nhạc" (`GetContent("audio/*")` → `importMusic` + `MusicProbe` on IO; `MusicPlan.problem` or `VideoError` shown inline) / "Không nhạc", file name + length, slider "Bắt đầu nhạc từ m:ss", note when `shorterThanVideo` "Nhạc ngắn hơn video – phần cuối sẽ im lặng.", always-visible note "Nhạc có bản quyền có thể bị TikTok/Reels tắt tiếng. Nên dùng nhạc miễn phí bản quyền hoặc thêm nhạc ngay trong TikTok/Reels."; switch "In logo" (disabled with "Chưa có logo – thêm trong Cài đặt"); button "Tạo video (n ảnh)" disabled with reason (Android 13+: request `POST_NOTIFICATIONS` first, denial still starts). While `Running`: progress bar + `VideoNotifLogic.text` + "Hủy" (screen may be left; returning shows live state). `Done`: "Đã lưu video vào thư viện (Movies/TetherLUT)" (+ "Bỏ qua n ảnh không dựng được" when `skipped > 0`), buttons "Xem video", "Tạo QR" (`createShare(sessionId, listOf("v:<id>"))` → `Routes.qr`, disabled with `ClientPickLogic.createDisabledReason` text), "Xong" (`acknowledge`). `Failed`: message + "Đóng".

- [ ] **Step 1: Write the failing tests**
  - `VideoUiLogicTest`: `createDisabledReason(2, false, false) == "Chọn ít nhất 3 ảnh"`; `(5, true, true) == "Đang dựng một video khác"`; `(5, false, true) == "Đang đọc file nhạc…"`; `(5, false, false) == null`; `toggle(["a","b"], "a") == (["b"], null)`; `toggle(20 keys, "x")` returns the same 20 and `"Chọn tối đa 20 ảnh"`; `timeLabel(65_000) == "1:05"`, `timeLabel(0) == "0:00"`; `maxMusicStartMs(3_000) == 0`, `maxMusicStartMs(180_000) == 175_000`; `logoSwitch(false, true) == (false to false)`, `logoSwitch(true, false) == (true to false)`, `logoSwitch(true, true) == (true to true)`.
  - `ClientPickLogicTest`: `itemNoun(["v:1"]) == "video"`, `itemNoun(["v:1","p:a"]) == "ảnh"`, `itemNoun([]) == "ảnh"`.
- [ ] **Step 2: Run `./gradlew -q :app:testDebugUnitTest --tests 'com.tetherlut.app.ui.*'`** → FAIL.
- [ ] **Step 3: Implement** screen, view model (music import/probe on `Dispatchers.IO`), session entry, route, strings.
- [ ] **Step 4: Run `./gradlew :edit:test :ptp:test :app:testDebugUnitTest :app:assembleDebug`** → PASS; API-floor `grep` → no output.
- [ ] **Step 5: Commit** `feat(app): màn Video ngắn – chọn ảnh, kiểu dựng, nhạc, logo và QR`.
- [ ] **Step 6: APK test list for the user** (spec §7), written into the final hand-off message: Cài đặt → "Kiểm tra dựng video" shows OK on the Oppo; 3 portrait photos, no music, 15 s → plays in the gallery under `Movies/TetherLUT/<Buổi>`, 1080×1920; 20 mixed photos (landscape + square + collage) with an MP3 started at 0:30, 30 s → blurred backdrop on landscape, nothing cut, music fades out; music shorter than video → silence at the end; turn the screen off mid-encode → finishes; "Hủy" mid-encode → nothing new in the gallery; logo on/off; "Tạo QR" → another phone downloads the MP4 from Drive; upload one video to TikTok/Reels → upright, audio present.
