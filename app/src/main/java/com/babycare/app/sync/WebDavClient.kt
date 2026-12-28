package com.babycare.app.sync

import com.babycare.app.data.RemoteFile
import com.babycare.app.data.RemoteStore
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import java.io.BufferedInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.util.Base64
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 坚果云 WebDAV 客户端（仅使用标准 HttpURLConnection，无第三方依赖）。
 *
 * 同步文件固定为 `{baseUrl}/babycare/babycare-sync.json`，例如：
 * `https://dav.jianguoyun.com/dav/babycare/babycare-sync.json`。
 *
 * 坚果云不允许在 WebDAV 根目录直接新建文件（PUT 到根目录会返回 404），所以同步文件放在
 * `babycare` 子目录里；首次上传前用 `MKCOL` 自动创建该目录（已存在时服务器返回 405，视为成功）。
 *
 * - 认证：HTTP Basic，用户名为坚果云账号，密码为坚果云「应用密码」。
 * - 读取：GET；404 视为「云端还没有同步文件」。
 * - 写入：PUT，带 `If-Match: <etag>`（更新）或 `If-None-Match: *`（首次创建）做乐观并发控制；
 *   若服务器不支持条件请求（400/501）则退回普通 PUT，并在应用层用「先拉取合并再上传」兜底。
 */
class WebDavClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    username: String,
    password: String,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000
) : RemoteStore {

    private val authHeader: String = "Basic " + Base64.getEncoder()
        .encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

    val folderUrl: String = baseUrl.trimEnd('/') + "/" + REMOTE_FOLDER + "/"
    val fileUrl: String = folderUrl + REMOTE_FILE_NAME

    @Volatile
    private var folderEnsured: Boolean = false

    override fun fetch(): RemoteFile? {
        val conn = open("GET")
        try {
            val code = conn.responseCode
            if (code == HTTP_NOT_FOUND || code == HTTP_CONFLICT) {
                // 坚果云在同步目录 babycare 还不存在时，GET 文件会返回 409（AncestorsNotFound）而非 404；
                // 两种都表示「云端还没有同步文件」，后续上传会先 MKCOL 建目录。
                drainError(conn)
                return null
            }
            if (code in 200..299) {
                val bytes = conn.inputStream.use { it.readBytes() }
                return RemoteFile(bytes, conn.getHeaderField("ETag"))
            }
            val detail = readErrorDetail(conn)
            throw mapHttpError(code, detail)
        } catch (e: SyncException) {
            throw e
        } catch (e: IOException) {
            throw networkError(e)
        } finally {
            conn.disconnect()
        }
    }

    override fun upload(content: ByteArray, etag: String?, ifMissing: Boolean): String? {
        // 弱 ETag（W/"..."）不能用于 If-Match（RFC 9110）；遇到时退回无条件 PUT，仍由应用层先合并再上传。
        val strongEtag = etag?.takeUnless { it.trim().startsWith("W/", ignoreCase = true) }
        val conditional = strongEtag != null || (ifMissing && etag == null)
        return try {
            uploadWithFolderRetry(content, strongEtag, conditional)
        } catch (e: ConditionalNotSupported) {
            // 个别 WebDAV 实现不支持 If-Match / If-None-Match，退回无条件的 PUT。
            try {
                uploadWithFolderRetry(content, null, conditional = false)
            } catch (e2: ConditionalNotSupported) {
                throw SyncException(SyncErrorKind.SERVER, "坚果云拒绝了上传请求（HTTP ${e2.code}）", false, e2)
            }
        }
    }

    /**
     * 删除云端同步文件（用户手动「清除云端记录」）。不触碰本机数据，也不要求在本地目录上做 MKCOL。
     * 返回 true 表示云端确有文件并被删除；false 表示云端本来就没有同步文件（404，或父目录不存在时的 409）。
     */
    fun deleteFile(): Boolean {
        val conn = openUrl(fileUrl, "DELETE")
        try {
            val code = conn.responseCode
            if (code in 200..299) {
                drainError(conn)
                return true
            }
            if (code == HTTP_NOT_FOUND || code == HTTP_CONFLICT) {
                // 与 fetch 相同：坚果云在 babycare 目录不存在时对文件请求返回 409（AncestorsNotFound），
                // 此时云端本来就没有可清除的同步文件。
                drainError(conn)
                return false
            }
            val detail = readErrorDetail(conn)
            throw mapHttpError(code, detail)
        } catch (e: SyncException) {
            throw e
        } catch (e: IOException) {
            throw networkError(e)
        } finally {
            conn.disconnect()
        }
    }

    private fun uploadWithFolderRetry(content: ByteArray, etag: String?, conditional: Boolean): String? {
        ensureFolder()
        return try {
            putOnce(content, etag, conditional)
        } catch (e: FolderMissing) {
            // 目录可能在本次会话期间被删除；坚果云在父目录不存在时 PUT 返回 409（标准 WebDAV 语义），
            // 重新 MKCOL 建目录后再试一次。
            folderEnsured = false
            ensureFolder()
            try {
                putOnce(content, etag, conditional)
            } catch (e2: FolderMissing) {
                throw mapHttpError(e2.code, e2.detail)
            }
        }
    }

    /**
     * 确保同步目录存在。坚果云在根目录直接 PUT 会返回 404，在子目录不存在时 PUT 返回 409，
     * 需要先 MKCOL 子目录；已存在时 MKCOL 返回 405（Method Not Allowed），同样视为目录已就绪。
     * 个别实现（含坚果云部分版本）对已存在目录重复 MKCOL 可能返回 409 或 3xx，此时用
     * PROPFIND Depth:0 确认目录是否真的存在。其他非认证错误不直接失败，继续尝试 PUT 以暴露真实错误。
     */
    private fun ensureFolder() {
        if (folderEnsured) return
        val code = rawRequest("MKCOL", folderUrl)
        when {
            code in 200..299 || code == 405 -> folderEnsured = true
            code == 401 || code == 403 -> throw mapHttpError(code, "")
            code == 409 || code == 301 || code == 302 || code == 307 || code == 308 -> {
                if (propfindFolderExists()) folderEnsured = true
            }
            else -> folderEnsured = false
        }
    }

    /** 用 PROPFIND（Depth: 0）确认同步目录是否已存在（207 Multi-Status / 2xx 视为存在）。 */
    private fun propfindFolderExists(): Boolean = try {
        val code = rawRequest("PROPFIND", folderUrl, listOf("Depth" to "0"))
        code == 207 || code in 200..299
    } catch (_: SyncException) {
        false
    }

    /**
     * 用原生 Socket / SSLSocket 发送一个最简单的 HTTP/1.1 请求并返回状态码。
     *
     * 用于 HttpURLConnection 不方便支持的方法（MKCOL / PROPFIND）：桌面 JDK 的 setRequestMethod
     * 只允许标准方法，会对 MKCOL 抛 ProtocolException（Android 真机虽然支持，但单元测试无法运行）。
     * 直接用 Socket 既能在 Android 上工作，也能在 JVM 单元测试中覆盖。
     */
    private fun rawRequest(
        method: String,
        url: String,
        extraHeaders: List<Pair<String, String>> = emptyList()
    ): Int {
        val uri = URI(url)
        val https = uri.scheme.equals("https", ignoreCase = true)
        val host = uri.host ?: throw SyncException(SyncErrorKind.CONFIG, "同步地址格式不正确：$url", false)
        val port = if (uri.port != -1) uri.port else if (https) 443 else 80
        val path = uri.rawPath.takeUnless { it.isNullOrEmpty() } ?: "/"
        val socket: Socket = try {
            val plain = Socket()
            plain.connect(InetSocketAddress(host, port), connectTimeoutMs)
            plain.soTimeout = readTimeoutMs
            if (https) {
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val ssl = factory.createSocket(plain, host, port, true) as SSLSocket
                val params = ssl.sslParameters
                params.endpointIdentificationAlgorithm = "HTTPS"
                try {
                    params.serverNames = listOf(SNIHostName(host))
                } catch (_: IllegalArgumentException) {
                    // IP 地址或其他不能作为 SNI 的主机名：跳过 SNI。
                }
                ssl.sslParameters = params
                ssl.startHandshake()
                ssl
            } else {
                plain
            }
        } catch (e: IOException) {
            throw networkError(e)
        }
        return socket.use { s ->
            try {
                val hostHeader = if ((https && port == 443) || (!https && port == 80)) host else "$host:$port"
                val request = buildString {
                    append(method).append(" ").append(path).append(" HTTP/1.1\r\n")
                    append("Host: ").append(hostHeader).append("\r\n")
                    append("Authorization: ").append(authHeader).append("\r\n")
                    append("User-Agent: ").append(USER_AGENT).append("\r\n")
                    append("Accept: */*\r\n")
                    for ((name, value) in extraHeaders) {
                        append(name).append(": ").append(value).append("\r\n")
                    }
                    append("Content-Length: 0\r\n")
                    append("Connection: close\r\n\r\n")
                }
                s.getOutputStream().apply {
                    write(request.toByteArray(Charsets.ISO_8859_1))
                    flush()
                }
                val input = BufferedInputStream(s.getInputStream())
                val statusLine = readAsciiLine(input)
                    ?: throw IOException("服务器没有返回 $method 状态行")
                val code = statusLine.trim().split(Regex("\\s+")).getOrNull(1)?.toIntOrNull()
                    ?: throw IOException("无法解析 $method 响应：$statusLine")
                code
            } catch (e: IOException) {
                throw networkError(e)
            }
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val buf = java.io.ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
            if (c == '\n'.code) {
                val line = buf.toString("ISO-8859-1")
                return if (line.endsWith("\r")) line.dropLast(1) else line
            }
            buf.write(c)
        }
    }

    private fun putOnce(content: ByteArray, etag: String?, conditional: Boolean): String? {
        val conn = openUrl(fileUrl, "PUT")
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (conditional) {
                if (etag != null) {
                    conn.setRequestProperty("If-Match", etag)
                } else {
                    conn.setRequestProperty("If-None-Match", "*")
                }
            }
            conn.setFixedLengthStreamingMode(content.size)
            conn.outputStream.use { it.write(content) }
            val code = conn.responseCode
            if (code in 200..299) {
                drainError(conn)
                return conn.getHeaderField("ETag")
            }
            val detail = readErrorDetail(conn)
            if (conditional && (code == 400 || code == 501)) {
                throw ConditionalNotSupported(code)
            }
            if (code == HTTP_NOT_FOUND || code == HTTP_CONFLICT) {
                throw FolderMissing(code, detail)
            }
            throw mapHttpError(code, detail)
        } catch (e: ConditionalNotSupported) {
            throw e
        } catch (e: FolderMissing) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: IOException) {
            throw networkError(e)
        } finally {
            conn.disconnect()
        }
    }

    private fun openUrl(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            useCaches = false
            setRequestProperty("Authorization", authHeader)
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Cache-Control", "no-cache")
        }

    private fun open(method: String): HttpURLConnection = openUrl(fileUrl, method)

    private fun readErrorDetail(conn: HttpURLConnection): String {
        return try {
            val stream = conn.errorStream ?: return ""
            val raw = stream.use { it.readBytes().toString(Charsets.UTF_8) }
            val text = raw.replace(Regex("\\s+"), " ").trim()
            if (text.startsWith("<")) {
                // 坚果云错误页是 XML（<d:error><s:exception>…</s:exception><s:message>…</s:message>），
                // 提取可读字段，避免把整段 XML 直接显示给用户。
                val message = Regex("<(?:[a-zA-Z0-9]+:)?message[^>]*>(.*?)</", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)
                    ?: Regex("<(?:[a-zA-Z0-9]+:)?exception[^>]*>(.*?)</", RegexOption.IGNORE_CASE)
                        .find(text)?.groupValues?.getOrNull(1)
                    ?: ""
                unescapeXml(message).trim().take(80)
            } else {
                text.take(120)
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun unescapeXml(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    private fun drainError(conn: HttpURLConnection) {
        try {
            conn.errorStream?.use { it.readBytes() }
        } catch (_: Exception) {
            // 忽略：仅用于释放连接。
        }
    }

    private fun mapHttpError(code: Int, detail: String): SyncException {
        val suffix = if (detail.isNotBlank()) "（$detail）" else ""
        return when (code) {
            401 -> SyncException(
                SyncErrorKind.AUTH,
                "坚果云账号或应用密码不正确（HTTP 401），请填写坚果云「安全选项」中生成的应用密码",
                false
            )

            403 -> SyncException(
                SyncErrorKind.AUTH,
                "坚果云拒绝访问（HTTP 403），请检查账号、应用密码以及 WebDAV 权限",
                false
            )

            404 -> SyncException(
                SyncErrorKind.SERVER,
                "坚果云上找不到同步目录（HTTP 404），自动创建目录未成功；请确认坚果云 WebDAV 可用后重试，本机记录不会丢失",
                true
            )

            408 -> SyncException(SyncErrorKind.NETWORK, "请求坚果云超时（HTTP 408），稍后会自动重试", true)

            409 -> SyncException(
                SyncErrorKind.SERVER,
                "云端同步目录不存在或无法创建（HTTP 409），自动创建目录后仍失败；请确认坚果云 WebDAV 可用后稍后重试，本机记录不会丢失",
                true
            )

            423 -> SyncException(
                SyncErrorKind.CONFLICT,
                "云端同步文件暂时被其他程序锁定（HTTP 423），稍后会自动重试",
                true
            )

            412 -> SyncException(
                SyncErrorKind.CONFLICT,
                "云端同步文件已在其他设备上更新（HTTP 412），正在重新合并",
                true
            )

            413 -> SyncException(SyncErrorKind.STORAGE, "同步文件过大被坚果云拒绝（HTTP 413）", false)
            429 -> SyncException(SyncErrorKind.RATE_LIMIT, "坚果云请求过于频繁（HTTP 429），稍后会自动重试", true)
            507 -> SyncException(SyncErrorKind.STORAGE, "坚果云空间不足（HTTP 507），无法上传同步文件", false)
            in 500..599 -> SyncException(
                SyncErrorKind.SERVER,
                "坚果云服务暂时不可用（HTTP $code），稍后会自动重试",
                true
            )

            else -> SyncException(SyncErrorKind.SERVER, "同步失败（HTTP $code）$suffix", false)
        }
    }

    private fun networkError(e: IOException): SyncException = when (e) {
        is UnknownHostException -> SyncException(
            SyncErrorKind.NETWORK,
            "网络不可用，无法连接坚果云；记录已保存在本机，恢复网络后会自动重试",
            true,
            e
        )

        is SocketTimeoutException -> SyncException(
            SyncErrorKind.NETWORK,
            "连接坚果云超时；记录已保存在本机，恢复网络后会自动重试",
            true,
            e
        )

        is ConnectException -> SyncException(
            SyncErrorKind.NETWORK,
            "无法连接坚果云；记录已保存在本机，恢复网络后会自动重试",
            true,
            e
        )

        is SSLException -> SyncException(
            SyncErrorKind.NETWORK,
            "与坚果云建立安全连接失败（请检查系统时间与网络）；恢复后会自动重试",
            true,
            e
        )

        else -> SyncException(
            SyncErrorKind.NETWORK,
            "网络异常，暂时无法连接坚果云（${e.message ?: e.javaClass.simpleName}）；记录已保存在本机",
            true,
            e
        )
    }

    /** 服务器不支持条件请求时使用的内部控制信号。 */
    private class ConditionalNotSupported(val code: Int) : Exception()

    /** PUT 返回 404/409（目标目录不存在）时使用的内部控制信号。 */
    private class FolderMissing(val code: Int, val detail: String) : Exception()

    companion object {
        const val DEFAULT_BASE_URL = "https://dav.jianguoyun.com/dav/"
        const val REMOTE_FOLDER = "babycare"
        const val REMOTE_FILE_NAME = "babycare-sync.json"
        private const val USER_AGENT = "BabyCare-Android-WebDAV/1.0"
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_CONFLICT = 409
    }
}
