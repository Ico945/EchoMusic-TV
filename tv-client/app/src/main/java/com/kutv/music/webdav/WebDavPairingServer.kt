package com.kutv.music.webdav

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * Temporary LAN HTTP pairing server used exclusively while the TV displays the
 * WebDAV QR code dialog. Protected by a random one-time token and closed as
 * soon as the dialog exits or a valid WebDAV account is saved.
 */
class WebDavPairingServer(
    private val webDavClient: WebDavClient,
    private val accountStore: WebDavAccountStore,
    private val onSaved: (WebDavAccount) -> Unit,
    private val hostOverride: String? = null,
) : Closeable {
    private val token: String = generateToken()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    private var closed = false

    val pairingUrl: String
        get() {
            val socket = checkNotNull(serverSocket) { "Pairing server is not started" }
            val host = hostOverride ?: detectLanIpv4()
                ?: throw IOException("未检测到局域网 IP，请确认电视已连接 Wi-Fi 或有线网络")
            return "http://$host:${socket.localPort}/pair?token=$token"
        }

    fun start(): Result<String> = runCatching {
        val host = hostOverride ?: detectLanIpv4()
            ?: throw IOException("未检测到局域网 IP，请确认电视已连接 Wi-Fi 或有线网络")
        val socket = ServerSocket(0)
        serverSocket = socket
        acceptJob = scope.launch {
            while (!closed && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                launch { handleClient(client) }
            }
        }
        "http://$host:${socket.localPort}/pair?token=$token"
    }

    override fun close() {
        closed = true
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        scope.cancel()
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = SOCKET_TIMEOUT_MS
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()
            val request = try {
                readHttpRequest(input)
            } catch (_: Exception) {
                writeResponse(output, 400, "Bad Request", "application/json; charset=utf-8", jsonError("请求格式无效"))
                return
            } ?: return

            if (!isTokenValid(request.query["token"])) {
                writeResponse(output, 403, "Forbidden", "application/json; charset=utf-8", jsonError("配对令牌无效或已过期"))
                return
            }

            when {
                request.method == "GET" && request.path == "/pair" -> {
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", renderPairingHtml(token))
                }
                request.method == "POST" && request.path == "/api/save" -> {
                    handleSave(request.body, output)
                }
                else -> {
                    writeResponse(output, 404, "Not Found", "application/json; charset=utf-8", jsonError("接口不存在"))
                }
            }
        }
    }

    private suspend fun handleSave(body: String, output: OutputStream) {
        val json = runCatching { JSONObject(body) }.getOrNull()
        if (json == null) {
            writeResponse(output, 400, "Bad Request", "application/json; charset=utf-8", jsonError("提交数据格式无效"))
            return
        }
        val name = json.optString("name").trim().ifBlank { "我的网盘" }.take(64)
        val protocol = runCatching {
            DriveProtocol.valueOf(json.optString("protocol", DriveProtocol.WEBDAV.name).trim().uppercase())
        }.getOrDefault(DriveProtocol.WEBDAV)
        val rawUrl = json.optString("baseUrl").trim()
        val username = json.optString("username").trim()
        val password = json.optString("password")
        val rootPath = normalizeWebDavPath(json.optString("rootPath", "/"))

        val validatedUrl = WebDavUrlPolicy.validateBaseUrl(rawUrl, protocol).getOrElse { error ->
            writeResponse(
                output,
                400,
                "Bad Request",
                "application/json; charset=utf-8",
                jsonError(error.message ?: "服务器地址无效"),
            )
            return
        }

        val candidate = WebDavAccount(
            id = UUID.randomUUID().toString(),
            name = name,
            baseUrl = validatedUrl,
            username = username,
            password = password,
            rootPath = rootPath,
            protocol = protocol,
        )

        webDavClient.testConnection(candidate).fold(
            onSuccess = {
                accountStore.upsert(candidate)
                writeResponse(
                    output,
                    200,
                    "OK",
                    "application/json; charset=utf-8",
                    JSONObject().put("ok", true).put("name", candidate.name).toString(),
                )
                onSaved(candidate)
            },
            onFailure = { error ->
                writeResponse(
                    output,
                    502,
                    "Bad Gateway",
                    "application/json; charset=utf-8",
                    jsonError(error.message ?: "连接网盘失败，请检查参数后重试"),
                )
            },
        )
    }

    private fun isTokenValid(candidate: String?): Boolean {
        if (candidate.isNullOrEmpty()) return false
        return MessageDigest.isEqual(
            candidate.toByteArray(StandardCharsets.UTF_8),
            token.toByteArray(StandardCharsets.UTF_8),
        )
    }

    private fun readHttpRequest(input: BufferedInputStream): ParsedHttpRequest? {
        val headerBytes = ArrayList<Byte>(512)
        var matched = 0
        while (headerBytes.size < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.add(b.toByte())
            matched = when {
                (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
                (matched == 1 || matched == 3) && b == '\n'.code -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) break
        }
        if (matched != 4) throw IOException("Header too large")
        val headerText = String(headerBytes.toByteArray(), StandardCharsets.ISO_8859_1)
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val requestLine = lines.first().split(' ')
        if (requestLine.size < 2) throw IOException("Malformed request line")
        val method = requestLine[0].uppercase()
        val rawTarget = requestLine[1]
        val path = rawTarget.substringBefore('?')
        val query = parseQuery(rawTarget.substringAfter('?', ""))
        var contentLength = 0
        for (i in 1 until lines.size) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            if (key == "content-length") {
                contentLength = value.toIntOrNull()?.coerceAtLeast(0) ?: 0
            }
        }
        if (contentLength > MAX_BODY_BYTES) throw IOException("Body too large")
        val bodyBytes = ByteArray(contentLength)
        var offset = 0
        while (offset < contentLength) {
            val read = input.read(bodyBytes, offset, contentLength - offset)
            if (read == -1) break
            offset += read
        }
        val body = String(bodyBytes, 0, offset, StandardCharsets.UTF_8)
        return ParsedHttpRequest(method, path, query, body)
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val key = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrNull() ?: return@mapNotNull null
            val value = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrNull() ?: ""
            key to value
        }.toMap()
    }

    private fun writeResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: String,
    ) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
        output.write(bodyBytes)
        output.flush()
    }

    private fun jsonError(message: String): String =
        JSONObject().put("ok", false).put("error", message).toString()

    private data class ParsedHttpRequest(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val body: String,
    )

    companion object {
        private const val SOCKET_TIMEOUT_MS = 10_000
        private const val MAX_HEADER_BYTES = 8 * 1024
        private const val MAX_BODY_BYTES = 16 * 1024

        private fun generateToken(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun detectLanIpv4(): String? = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = interfaces
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { iface ->
                    iface.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
                        .map { addr ->
                            val pref = when {
                                iface.name.startsWith("wlan", true) || iface.name.startsWith("eth", true) -> 0
                                else -> 1
                            }
                            pref to addr.hostAddress.orEmpty()
                        }
                }
                .filter { it.second.isNotBlank() }
                .sortedBy { it.first }
            candidates.firstOrNull()?.second
        }.getOrNull()

        private fun renderPairingHtml(token: String): String = """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>EchoMusic TV · 添加自定义网盘</title>
              <style>
                body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",sans-serif;background:#101418;color:#f2f5f7;margin:0;padding:20px}
                .card{max-width:460px;margin:0 auto;background:#1a2128;border:1px solid #2b3640;border-radius:16px;padding:20px}
                h1{font-size:20px;margin:0 0 6px}
                p.sub{font-size:13px;color:#99a8b5;margin:0 0 16px;line-height:1.5}
                .presets{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:14px}
                .preset{background:#25303a;color:#dce5ec;border:1px solid #384857;border-radius:999px;padding:6px 12px;font-size:12px;cursor:pointer}
                label{display:block;font-size:13px;color:#b8c4ce;margin:12px 0 6px}
                input{width:100%;box-sizing:border-box;background:#0e1318;border:1px solid #32404d;border-radius:10px;color:#fff;padding:11px 12px;font-size:15px}
                button.submit{width:100%;margin-top:18px;background:#3ea6ff;color:#08121a;border:0;border-radius:12px;padding:13px;font-size:15px;font-weight:700;cursor:pointer}
                button.submit:disabled{opacity:.6}
                .msg{margin-top:14px;font-size:13px;line-height:1.5;padding:10px 12px;border-radius:10px;display:none}
                .msg.ok{display:block;background:#123322;color:#7ee2a8;border:1px solid #225c3e}
                .msg.err{display:block;background:#3b1a1c;color:#ff9b9f;border:1px solid #6e2d31}
                .tip{font-size:12px;color:#8294a3;margin-top:12px;line-height:1.5}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>添加自定义网盘 (WebDAV / SMB)</h1>
                <p class="sub">配置将加密保存在电视本地，支持家庭 NAS（SMB 445 端口共享）、AList / OpenList、坚果云及 123 云盘 WebDAV。</p>
                <div class="presets">
                  <button type="button" class="preset" onclick="preset('SMB','家庭 NAS','192.168.1.20:445','/音乐')">家庭 NAS (SMB)</button>
                  <button type="button" class="preset" onclick="preset('WEBDAV','AList / OpenList','http://192.168.1.10:5244/dav','/')">AList / OpenList</button>
                  <button type="button" class="preset" onclick="preset('WEBDAV','坚果云','https://dav.jianguoyun.com/dav','/')">坚果云</button>
                </div>
                <form id="f">
                  <label>协议类型</label>
                  <select id="protocol" style="width:100%;box-sizing:border-box;background:#0e1318;border:1px solid #32404d;border-radius:10px;color:#fff;padding:11px 12px;font-size:15px">
                    <option value="WEBDAV">WebDAV (HTTP / HTTPS)</option>
                    <option value="SMB">SMB (NAS 局域网共享)</option>
                  </select>
                  <label>名称</label>
                  <input id="name" placeholder="例如：家庭 NAS 音乐库" required>
                  <label>服务器地址</label>
                  <input id="baseUrl" placeholder="192.168.x.x:445 或 https://dav.jianguoyun.com/dav" required>
                  <label>用户名（无密码可留空）</label>
                  <input id="username" autocomplete="off">
                  <label>密码 / 应用密码</label>
                  <input id="password" type="password" autocomplete="off">
                  <label>起始音乐目录（可选）</label>
                  <input id="rootPath" value="/" placeholder="/音乐">
                  <button class="submit" id="btn" type="submit">测试连接并保存到电视</button>
                </form>
                <div id="msg" class="msg"></div>
                <div class="tip">公网 WebDAV 请使用 HTTPS；局域网 WebDAV 与 SMB 仅限内网使用。此页面仅在电视弹窗打开期间有效。</div>
              </div>
              <script>
                function preset(proto,name,url,root){document.getElementById('protocol').value=proto;document.getElementById('name').value=name;document.getElementById('baseUrl').value=url;document.getElementById('rootPath').value=root;}
                document.getElementById('f').addEventListener('submit', async function(e){
                  e.preventDefault();
                  const btn=document.getElementById('btn'),msg=document.getElementById('msg');
                  btn.disabled=true;btn.textContent='正在测试连接…';msg.className='msg';
                  try{
                    const res=await fetch('/api/save?token='+encodeURIComponent('$token'),{
                      method:'POST',headers:{'Content-Type':'application/json'},
                      body:JSON.stringify({
                        protocol:document.getElementById('protocol').value,
                        name:document.getElementById('name').value,
                        baseUrl:document.getElementById('baseUrl').value,
                        username:document.getElementById('username').value,
                        password:document.getElementById('password').value,
                        rootPath:document.getElementById('rootPath').value||'/'
                      })
                    });
                    const data=await res.json();
                    if(data.ok){
                      msg.className='msg ok';
                      msg.textContent='连接成功，已保存到电视：'+data.name+'。现在可以返回电视浏览音乐了。';
                      btn.textContent='已保存';
                    }else{
                      msg.className='msg err';msg.textContent=data.error||'保存失败';
                      btn.disabled=false;btn.textContent='测试连接并保存到电视';
                    }
                  }catch(err){
                    msg.className='msg err';msg.textContent='网络异常，请确认手机与电视在同一 Wi-Fi 下。';
                    btn.disabled=false;btn.textContent='测试连接并保存到电视';
                  }
                });
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
