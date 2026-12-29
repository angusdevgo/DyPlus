package com.angus.dylite.ui.login

import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

class LanCookieServer(
    private val port: Int = 9978,
    private val onCookieReceived: (cookie: String, ticketGuardJson: String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    val isRunning: Boolean
        get() = running.get()

    fun start(): Boolean {
        if (running.getAndSet(true)) return true
        return try {
            val socket = ServerSocket(port)
            serverSocket = socket
            acceptThread = Thread({
                Log.i(TAG, "LAN cookie receiver listening on :$port")
                while (running.get()) {
                    try {
                        val client = socket.accept()
                        Thread { handleClient(client) }.start()
                    } catch (e: Exception) {
                        if (running.get()) Log.w(TAG, "Accept error: ${e.message}")
                    }
                }
            }, "DyLite-LanCookieServer").apply {
                isDaemon = true
                start()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start LAN server on :$port", e)
            running.set(false)
            false
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase().orEmpty()
            val path = parts.getOrNull(1).orEmpty()

            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            }

            if (method == "OPTIONS") {
                writeResponse(sock, 204, "text/plain", "")
                return
            }

            // myDV cookie-pusher extension discovery endpoint
            if (method == "GET" && path.startsWith("/api/info")) {
                val payload = JSONObject()
                    .put("success", true)
                    .put("app_name", "myDV")
                    .put("device_name", "DyLite (${Build.MODEL ?: "Android"})")
                    .put("port", port)
                    .toString()
                writeResponse(sock, 200, "application/json", payload)
                return
            }

            if (method == "POST" && (path.startsWith("/api/submit") || path.startsWith("/submit") || path == "/")) {
                val buf = CharArray(contentLength.coerceIn(0, 256 * 1024))
                var readTotal = 0
                while (readTotal < buf.size) {
                    val n = reader.read(buf, readTotal, buf.size - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                val body = String(buf, 0, readTotal).trim()
                val parsed = parsePushPayload(body)
                if (parsed != null && parsed.cookie.isNotBlank()) {
                    onCookieReceived(parsed.cookie, parsed.ticketGuardJson)
                    val hasTickets = parsed.ticketGuardJson.isNotBlank()
                    Log.i(TAG, "lan cookie received len=${parsed.cookie.length} withTickets=$hasTickets")
                    writeResponse(
                        sock,
                        200,
                        "application/json",
                        """{"success":true,"ok":true,"message":"Cookie 已接收并保存"}""",
                    )
                } else {
                    writeResponse(
                        sock,
                        400,
                        "application/json",
                        """{"success":false,"ok":false,"message":"未检测到有效 Cookie"}""",
                    )
                }
            } else {
                val html = """
                    <!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                    <title>DyLite Cookie 推送</title>
                    <body style="font-family:sans-serif;max-width:520px;margin:32px auto;padding:0 16px;">
                    <h2>DyLite 局域网 Cookie 推送</h2>
                    <form method="POST" action="/submit">
                      <textarea name="cookie" rows="6" style="width:100%;" placeholder="粘贴 douyin.com Cookie"></textarea><br><br>
                      <button type="submit" style="padding:10px 20px;">提交到手机</button>
                    </form></body>
                """.trimIndent()
                writeResponse(sock, 200, "text/html; charset=utf-8", html)
            }
        }
    }

    private fun writeResponse(sock: Socket, code: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = when (code) {
            200 -> "200 OK"
            204 -> "204 No Content"
            else -> "400 Bad Request"
        }
        val headers = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Connection: close\r\n\r\n")
        }
        sock.getOutputStream().apply {
            write(headers.toByteArray(Charsets.UTF_8))
            write(bytes)
            flush()
        }
    }

    data class PushPayload(
        val cookie: String,
        val ticketGuardJson: String = "",
    )

    companion object {
        private const val TAG = "LanCookieServer"

        fun parsePushPayload(body: String): PushPayload? {
            if (body.isBlank()) return null
            if (body.startsWith("{")) {
                return runCatching {
                    val obj = JSONObject(body)
                    val cookie = obj.optString("cookie").ifBlank { obj.optString("Cookie") }.trim()
                    if (cookie.isBlank()) return@runCatching null
                    val ticketGuardJson = buildTicketGuardJson(obj)
                    PushPayload(cookie = cookie, ticketGuardJson = ticketGuardJson)
                }.getOrNull()
            }
            if (body.contains("cookie=")) {
                val raw = body.split("&")
                    .firstOrNull { it.startsWith("cookie=") }
                    ?.substringAfter("cookie=")
                if (raw != null) {
                    val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).trim()
                    if (decoded.isNotBlank()) return PushPayload(cookie = decoded)
                }
            }
            return if (body.contains("=")) PushPayload(cookie = body.trim()) else null
        }

        private fun buildTicketGuardJson(obj: JSONObject): String {
            val direct = obj.optString("ticket_guard_json").trim()
            if (direct.startsWith("{")) return direct

            val secPayload = obj.optString("security_payload").trim()
            val privKey = obj.optString("private_key").trim()
            if (secPayload.isBlank() && privKey.isBlank()) return ""

            val lsMap = JSONObject()
            if (secPayload.isNotBlank()) {
                val wrapped = if (secPayload.startsWith("{")) {
                    JSONObject().put("data", secPayload).toString()
                } else {
                    secPayload
                }
                lsMap.put("security-sdk/s_sdk_sign_data_key/web_protect", wrapped)
            }
            if (privKey.isNotBlank()) {
                val wrapped = if (privKey.startsWith("{")) {
                    privKey
                } else {
                    val inner = JSONObject().put("ec_privateKey", privKey).toString()
                    JSONObject().put("data", inner).toString()
                }
                lsMap.put("security-sdk/s_sdk_crypt_sdk", wrapped)
            }
            return lsMap.toString()
        }

        fun getLocalIpAddress(): String {
            return runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress ?: "127.0.0.1"
            }.getOrDefault("127.0.0.1")
        }
    }
}
