package com.babycare.app.sync

import com.babycare.app.data.RemoteFile
import com.babycare.app.data.RemoteStore
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Base64
import javax.net.ssl.SSLException

/**
 * 坚果云 WebDAV 客户端（仅使用标准 HttpURLConnection，无第三方依赖）。
 *
 * 同步文件固定为 `{baseUrl}/babycare-sync.json`，例如：
 * `https://dav.jianguoyun.com/dav/babycare-sync.json`。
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

    val fileUrl: String = baseUrl.trimEnd('/') + "/" + REMOTE_FILE_NAME

    override fun fetch(): RemoteFile? {
        val conn = open("GET")
        try {
            val code = conn.responseCode
            if (code == HTTP_NOT_FOUND) {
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
            putOnce(content, strongEtag, conditional)
        } catch (e: ConditionalNotSupported) {
            // 个别 WebDAV 实现不支持 If-Match / If-None-Match，退回无条件的 PUT。
            try {
                putOnce(content, null, conditional = false)
            } catch (e2: ConditionalNotSupported) {
                throw SyncException(SyncErrorKind.SERVER, "坚果云拒绝了上传请求（HTTP ${e2.code}）", false, e2)
            }
        }
    }

    private fun putOnce(content: ByteArray, etag: String?, conditional: Boolean): String? {
        val conn = open("PUT")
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
            throw mapHttpError(code, detail)
        } catch (e: ConditionalNotSupported) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: IOException) {
            throw networkError(e)
        } finally {
            conn.disconnect()
        }
    }

    private fun open(method: String): HttpURLConnection =
        (URL(fileUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            useCaches = false
            setRequestProperty("Authorization", authHeader)
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Cache-Control", "no-cache")
        }

    private fun readErrorDetail(conn: HttpURLConnection): String {
        return try {
            val stream = conn.errorStream ?: return ""
            val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
            text.replace(Regex("\\s+"), " ").trim().take(120)
        } catch (_: Exception) {
            ""
        }
    }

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

            408 -> SyncException(SyncErrorKind.NETWORK, "请求坚果云超时（HTTP 408），稍后会自动重试", true)

            409, 423 -> SyncException(
                SyncErrorKind.CONFLICT,
                "云端同步文件正在被其他设备修改（HTTP $code），稍后会自动重新合并",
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

    companion object {
        const val DEFAULT_BASE_URL = "https://dav.jianguoyun.com/dav/"
        const val REMOTE_FILE_NAME = "babycare-sync.json"
        private const val USER_AGENT = "BabyCare-Android-WebDAV/1.0"
        private const val HTTP_NOT_FOUND = 404
    }
}
