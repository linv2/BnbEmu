package bnbemu.gm

import bnbemu.utils.GmConfig
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.tinylog.kotlin.Logger
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * GM 控制台 HTTP 服务（JDK 内置 jdk.httpserver，无新依赖）。
 * API 形态借鉴 wxmxdh/PopTag 的 GmHttpServer，本项目自写并加 token 鉴权：
 * - 配置 gm.enabled=false（默认）不启动；
 * - 默认绑 127.0.0.1，公网访问走 SSH 隧道；
 * - 绑非本机地址且未设 gm.token 时拒绝启动（不裸奔）；
 * - 设了 token 后所有 /api/ 请求须带 X-GM-Token 头（或 ?token=）。
 */
object GmHttpServer {
    private var server: HttpServer? = null

    val actualPort: Int get() = server?.address?.port ?: -1
    val running: Boolean get() = server != null

    @Synchronized
    fun start(cfg: GmConfig): Boolean {
        if (server != null) return true
        if (!cfg.enabled) {
            Logger.info("[GM] 控制台未启用（Config.yaml gm.enabled=false）")
            return false
        }
        val loopback = cfg.host in setOf("127.0.0.1", "localhost", "::1")
        if (!loopback && cfg.token.isBlank()) {
            Logger.error("[GM] 拒绝启动：绑定非本机地址 ${cfg.host} 必须先在 Config.yaml 设置 gm.token")
            return false
        }
        return try {
            val s = HttpServer.create(InetSocketAddress(cfg.host, cfg.port), 0)
            s.executor = Executors.newFixedThreadPool(4) { r ->
                Thread(r, "bnbemu-gm-http").apply { isDaemon = true }
            }
            s.createContext("/") { ex -> handleRoot(ex) }
            s.createContext("/api/") { ex -> handleApi(ex, cfg.token) }
            s.start()
            server = s
            Logger.info(
                "[GM] 控制台已启动: http://${cfg.host}:${s.address.port}" +
                    if (cfg.token.isBlank()) "（无 token，仅本机）" else "（token 鉴权）"
            )
            true
        } catch (e: Exception) {
            Logger.error("[GM] 无法绑定 ${cfg.host}:${cfg.port}: ${e.message}")
            false
        }
    }

    @Synchronized
    fun stop() {
        server?.stop(0)
        server = null
    }

    private fun authorized(ex: HttpExchange, token: String): Boolean {
        if (token.isBlank()) return true
        val provided = ex.requestHeaders.getFirst("X-GM-Token")
            ?: parseQuery(ex.requestURI.rawQuery)["token"]
            ?: return false
        return MessageDigest.isEqual(
            provided.toByteArray(StandardCharsets.UTF_8),
            token.toByteArray(StandardCharsets.UTF_8),
        )
    }

    private fun handleRoot(ex: HttpExchange) {
        try {
            if (ex.requestURI.path != "/") {
                sendText(ex, 404, "text/plain; charset=utf-8", "Not Found")
                return
            }
            if (!ex.requestMethod.equals("GET", ignoreCase = true)) {
                sendText(ex, 405, "text/plain; charset=utf-8", "Method Not Allowed")
                return
            }
            val html = GmHttpServer::class.java.getResourceAsStream("/gm/index.html")?.readAllBytes()
            if (html == null) {
                sendText(ex, 500, "text/plain; charset=utf-8", "Missing /gm/index.html resource")
                return
            }
            ex.responseHeaders.set("Content-Type", "text/html; charset=utf-8")
            ex.responseHeaders.set("Cache-Control", "no-store")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        } catch (t: Throwable) {
            sendJson(ex, 500, mapOf("ok" to false, "error" to (t.message ?: t.javaClass.simpleName)))
        }
    }

    private fun handleApi(ex: HttpExchange, token: String) {
        try {
            if (!authorized(ex, token)) {
                sendJson(ex, 401, mapOf("ok" to false, "error" to "未授权：缺少或错误的 X-GM-Token"))
                return
            }
            val method = ex.requestMethod.uppercase()
            val path = ex.requestURI.path
            val query = parseQuery(ex.requestURI.rawQuery)
            val body = if (method == "POST") {
                GmJson.parseObject(String(ex.requestBody.readAllBytes(), StandardCharsets.UTF_8))
            } else emptyMap()

            val result: Any? = when ("$method $path") {
                "GET /api/status" -> GmService.getStatus()
                "GET /api/accounts" -> mapOf("ok" to true, "accounts" to GmService.listAccounts())
                "GET /api/account" -> GmService.getAccountDetail(query["key"] ?: "")
                "POST /api/account/gold" -> GmService.setGold(
                    GmJson.str(body, "accountKey"), GmJson.intVal(body, "gold", 3_000_000),
                )
                "POST /api/account/level" -> GmService.setLevel(
                    GmJson.str(body, "accountKey"),
                    GmJson.intVal(body, "level", 1),
                    GmJson.intVal(body, "expRemainder", 0),
                )
                "POST /api/account/item/give" -> GmService.giveItem(
                    GmJson.str(body, "accountKey"),
                    GmJson.intVal(body, "itemId", 0),
                    GmJson.intVal(body, "count", 1),
                    GmJson.str(body, "mode", "add"),
                )
                "POST /api/account/item/delete" -> GmService.deleteItem(
                    GmJson.str(body, "accountKey"), GmJson.intVal(body, "itemId", 0),
                )
                "POST /api/account/bag/clear" -> GmService.clearBag(
                    GmJson.str(body, "accountKey"), GmJson.boolVal(body, "keepExpansion", true),
                )
                "GET /api/items" -> GmService.searchItems(
                    query["q"] ?: "",
                    query["cat"]?.toIntOrNull() ?: -1,
                    query["shopOnly"].equals("true", ignoreCase = true),
                    query["page"]?.toIntOrNull() ?: 1,
                    query["size"]?.toIntOrNull() ?: 50,
                )
                "GET /api/room" -> GmService.getRoomState()
                "POST /api/room/notice" -> GmService.broadcastNotice(GmJson.str(body, "message"))
                else -> null
            }
            if (result == null) {
                sendJson(ex, 404, mapOf("ok" to false, "error" to "Not Found: $method $path"))
            } else {
                sendJson(ex, 200, result)
            }
        } catch (e: IllegalArgumentException) {
            sendJson(ex, 400, mapOf("ok" to false, "error" to (e.message ?: "参数错误")))
        } catch (t: Throwable) {
            Logger.error(t) { "[GM] API 异常: ${t.message}" }
            sendJson(ex, 500, mapOf("ok" to false, "error" to (t.message ?: t.javaClass.simpleName)))
        }
    }

    private fun parseQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return raw.split("&").mapNotNull { pair ->
            if (pair.isEmpty()) null else {
                val eq = pair.indexOf('=')
                if (eq >= 0) {
                    URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8) to
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)
                } else {
                    URLDecoder.decode(pair, StandardCharsets.UTF_8) to ""
                }
            }
        }.toMap()
    }

    private fun sendJson(ex: HttpExchange, status: Int, obj: Any?) =
        sendText(ex, status, "application/json; charset=utf-8", GmJson.stringify(obj))

    private fun sendText(ex: HttpExchange, status: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        ex.responseHeaders.set("Content-Type", contentType)
        ex.responseHeaders.set("Cache-Control", "no-store")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
