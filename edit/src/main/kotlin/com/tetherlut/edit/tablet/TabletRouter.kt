package com.tetherlut.edit.tablet

import com.tetherlut.edit.qr.QrEncoder
import com.tetherlut.edit.qr.QrSvg
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

data class TabletRequest(
    val method: String,
    val path: String,
    /** Khóa header chữ thường. */
    val headers: Map<String, String>,
    val remoteIp: String,
    val body: String? = null,
)

class TabletResponse(
    val status: Int,
    val contentType: String,
    val bytes: ByteArray = ByteArray(0),
    val file: File? = null,
    val headers: Map<String, String> = emptyMap(),
)

fun interface PreviewSource {
    /** Gọi trên luồng máy chủ, được phép chặn. Null = ảnh không còn. */
    fun file(sessionId: String, key: String, version: Long, size: PreviewSize): File?
}

/** Định tuyến, xác thực và kiểm tra bảo mật; không phụ thuộc NanoHTTPD. [handle] không bao giờ ném. */
class TabletRouter(
    private val auth: TabletAuthStore,
    private val guard: PinGuard,
    private val hub: TabletHub,
    private val previews: PreviewSource,
    private val shareLink: (shareId: String) -> String?,
    private val log: (String) -> Unit,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun handle(req: TabletRequest, expectedHost: String): TabletResponse = try {
        route(req, expectedHost)
    } catch (t: Throwable) {
        log("Lỗi xử lý yêu cầu máy tính bảng: ${t.javaClass.simpleName}")
        error(500, "Lỗi máy chủ")
    }

    /** Null = cho nâng cấp WebSocket. */
    fun webSocketRejection(req: TabletRequest, expectedHost: String): TabletResponse? = try {
        when {
            !originAllowed(req, expectedHost) -> forbidden()
            req.method != "GET" -> methodNotAllowed()
            req.path != "/ws" -> error(404, "Không tìm thấy")
            !authorized(req) -> unauthorized()
            else -> null
        }
    } catch (t: Throwable) {
        log("Lỗi kiểm tra WebSocket: ${t.javaClass.simpleName}")
        error(500, "Lỗi máy chủ")
    }

    private fun originAllowed(req: TabletRequest, expectedHost: String): Boolean {
        if (!hostAllowed(req, expectedHost)) return false
        val origin = req.headers["origin"] ?: return true
        return origin.equals("http://$expectedHost", ignoreCase = true)
    }

    private fun hostAllowed(req: TabletRequest, expectedHost: String): Boolean {
        val host = req.headers["host"] ?: return false
        return host.equals(expectedHost, ignoreCase = true) && LanAddress.isPrivate(req.remoteIp)
    }

    private fun route(req: TabletRequest, expectedHost: String): TabletResponse {
        if (!hostAllowed(req, expectedHost)) return forbidden()
        val get = req.method == "GET"
        val post = req.method == "POST"
        if (!get && !post) return methodNotAllowed()
        val path = req.path
        val staticType = when (path) {
            "/", "/index.html" -> "index.html" to "text/html; charset=utf-8"
            "/app.js" -> "app.js" to "application/javascript; charset=utf-8"
            "/app.css" -> "app.css" to "text/css; charset=utf-8"
            else -> null
        }
        return when {
            staticType != null -> if (get) asset(staticType.first, staticType.second) else methodNotAllowed()
            path == "/api/login" -> if (post) login(req) else methodNotAllowed()
            path == "/api/me" -> when {
                !get -> methodNotAllowed()
                authorized(req) -> jsonOk("{}")
                else -> unauthorized()
            }
            path == "/ws" -> when {
                !get -> methodNotAllowed()
                !authorized(req) -> unauthorized()
                else -> error(400, "Cần nâng cấp WebSocket")
            }
            path.startsWith("/img/") -> when {
                !get -> methodNotAllowed()
                !authorized(req) -> unauthorized()
                else -> image(path)
            }
            path.startsWith("/qr/") -> when {
                !get -> methodNotAllowed()
                !authorized(req) -> unauthorized()
                else -> qr(path)
            }
            else -> error(404, "Không tìm thấy")
        }
    }

    private fun asset(name: String, type: String): TabletResponse {
        val bytes = TabletAssets.read(name) ?: return error(404, "Không tìm thấy")
        return TabletResponse(
            200, type, bytes,
            headers = mapOf(
                "Cache-Control" to "no-cache",
                "X-Content-Type-Options" to "nosniff",
                "Referrer-Policy" to "no-referrer",
            ),
        )
    }

    private fun tokenOf(req: TabletRequest): String? {
        val cookie = req.headers["cookie"] ?: return null
        for (part in cookie.split(';')) {
            val p = part.trim()
            if (p.startsWith(COOKIE_PREFIX)) return p.substring(COOKIE_PREFIX.length)
        }
        return null
    }

    private fun authorized(req: TabletRequest): Boolean = auth.isValid(tokenOf(req))

    private fun login(req: TabletRequest): TabletResponse {
        val locked = guard.lockedForMs(req.remoteIp)
        if (locked > 0L) {
            val secs = (locked + 999) / 1000
            return error(429, "Nhập sai nhiều lần, thử lại sau $secs giây", "Retry-After" to secs.toString())
        }
        val body = req.body
        if (body == null || body.toByteArray(Charsets.UTF_8).size > MAX_LOGIN_BODY) {
            return error(400, "Yêu cầu không hợp lệ")
        }
        val pin = try {
            val obj = json.parseToJsonElement(body) as? JsonObject
            val p = obj?.get("pin") as? JsonPrimitive
            if (p != null && p.isString) p.content else null
        } catch (e: Exception) {
            null
        } ?: return error(400, "Yêu cầu không hợp lệ")
        if (!TabletPin.matches(auth.state().pin, pin)) {
            guard.failed(req.remoteIp)
            return error(401, "Sai mã PIN")
        }
        guard.succeeded(req.remoteIp)
        val token = auth.issueToken()
        val cookie = "$COOKIE_PREFIX$token; Path=/; HttpOnly; SameSite=Strict; Max-Age=$COOKIE_MAX_AGE"
        return TabletResponse(
            200, JSON_TYPE, "{}".toByteArray(Charsets.UTF_8),
            headers = noStore() + ("Set-Cookie" to cookie),
        )
    }

    private fun image(path: String): TabletResponse {
        val notFound = error(404, "Không tìm thấy")
        val rest = path.removePrefix("/img/")
        val first = rest.indexOf('/')
        val last = rest.lastIndexOf('/')
        if (first <= 0 || last <= first) return notFound
        val sessionId = rest.substring(0, first)
        val size = when (rest.substring(last + 1)) {
            "s.jpg" -> PreviewSize.SMALL
            "l.jpg" -> PreviewSize.LARGE
            else -> return notFound
        }
        val middle = rest.substring(first + 1, last)
        val vSlash = middle.lastIndexOf('/')
        if (vSlash <= 0) return notFound
        val key = middle.substring(0, vSlash)
        val version = middle.substring(vSlash + 1).toLongOrNull() ?: return notFound
        val snap = hub.snapshot.value
        if (snap.sessionId != sessionId || snap.items.none { it.key == key && it.v == version }) return notFound
        val file = previews.file(sessionId, key, version, size)
        if (file == null || !file.isFile) return error(404, "Ảnh không còn")
        return TabletResponse(200, "image/jpeg", file = file, headers = noStore())
    }

    private fun qr(path: String): TabletResponse {
        val notFound = error(404, "Không tìm thấy")
        val name = path.removePrefix("/qr/")
        if (!name.endsWith(".svg")) return notFound
        val shareId = name.removeSuffix(".svg")
        val share = hub.snapshot.value.share
        if (shareId.isEmpty() || share == null || share.state != ShareState.READY || share.shareId != shareId) {
            return notFound
        }
        val link = shareLink(shareId) ?: return notFound
        val svg = QrSvg.render(QrEncoder.encode(link))
        return TabletResponse(200, "image/svg+xml; charset=utf-8", svg.toByteArray(Charsets.UTF_8), headers = noStore())
    }

    private fun noStore(): Map<String, String> =
        mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff")

    private fun jsonOk(body: String) =
        TabletResponse(200, JSON_TYPE, body.toByteArray(Charsets.UTF_8), headers = noStore())

    private fun methodNotAllowed() = error(405, "Phương thức không được hỗ trợ", "Allow" to "GET, POST")

    private fun forbidden() = error(403, "Truy cập bị từ chối")

    private fun unauthorized() = error(401, "Cần nhập mã PIN")

    private fun error(status: Int, message: String, vararg extra: Pair<String, String>): TabletResponse {
        val body = buildJsonObject { put("error", message) }.toString()
        return TabletResponse(status, JSON_TYPE, body.toByteArray(Charsets.UTF_8), headers = noStore() + extra)
    }

    private companion object {
        const val JSON_TYPE = "application/json; charset=utf-8"
        const val COOKIE_PREFIX = "tl_token="
        const val COOKIE_MAX_AGE = 2_592_000
        const val MAX_LOGIN_BODY = 1_024
    }
}
