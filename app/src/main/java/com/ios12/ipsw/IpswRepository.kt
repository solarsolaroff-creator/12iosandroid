package com.ios12.ipsw

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class IpswInfo(
    val device: String = "iPhone 6 Plus",
    val identifier: String = "iPhone7,1",
    val version: String = "12.5.8",
    val build: String = "16H88",
    val url: String,
    val sha1: String,
    val sha256: String,
    val md5: String = "",
    val size: Long,
    val signed: Boolean = true,
    val releaseDate: String = "",
    val resolvedFromPage: Boolean = false
)

data class VerifyResult(val sha1: String, val sha256: String, val size: Long)

object IpswRepository {
    const val SOURCE_PAGE = "https://ipsw.me/install/iPhone7,1/16H88/"
    const val API_DEVICE = "https://api.ipsw.me/v4/device/iPhone7,1?type=ipsw"
    const val FILE_NAME = "iPhone_5.5_12.5.8_16H88_Restore.ipsw"
    const val DISPLAY_LOCATION = "Загрузки/$FILE_NAME"

    const val FALLBACK_URL =
        "https://updates.cdn-apple.com/2026WinterFCS/fullrestores/047-28560/F34191C2-8CF5-4B8F-BCFB-2BDEEC68D668/iPhone_5.5_12.5.8_16H88_Restore.ipsw"
    const val FALLBACK_SHA1 = "2e1341e2ced0205fa73dc13e676ec3a680e946e9"
    const val FALLBACK_SHA256 = "2fffa7ea14ff3ebbac6db8e3589a31f387a45b9ef2f2387767a529f62c122b74"
    const val FALLBACK_MD5 = "7121e33fd451b68fddd45cce4e86f64a"
    const val FALLBACK_SIZE = 3185161646L

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

    private val ipswLinkRegex = Regex("""https://updates\.cdn-apple\.com/[^"'\s<>]+\.ipsw""")

    val fallbackInfo: IpswInfo
        get() = IpswInfo(
            url = FALLBACK_URL,
            sha1 = FALLBACK_SHA1,
            sha256 = FALLBACK_SHA256,
            md5 = FALLBACK_MD5,
            size = FALLBACK_SIZE,
            signed = true,
            releaseDate = "2026-01-26T18:21:52Z"
        )

    /**
     * Берёт прямую ссылку на IPSW со страницы https://ipsw.me/install/iPhone7,1/16H88/,
     * уточняет контрольные суммы через API ipsw.me и при недоступности сети возвращает
     * сохранённые значения. Бросает исключение только если не удалось получить ничего.
     */
    fun resolve(): IpswInfo {
        val base = fallbackInfo
        var pageLink: String? = null
        var apiLink: String? = null
        var sha1 = base.sha1
        var sha256 = base.sha256
        var md5 = base.md5
        var size = base.size
        var signed = base.signed
        var releaseDate = base.releaseDate
        var pageError: Throwable? = null

        try {
            val html = httpGetText(SOURCE_PAGE)
            pageLink = ipswLinkRegex.find(html)?.value
        } catch (t: Throwable) {
            pageError = t
        }

        try {
            val body = httpGetText(API_DEVICE, limit = 4 * 1024 * 1024)
            val root = JSONObject(body)
            val firmwares = root.optJSONArray("firmwares")
            if (firmwares != null) {
                for (i in 0 until firmwares.length()) {
                    val f = firmwares.optJSONObject(i) ?: continue
                    if (f.optString("buildid") == "16H88") {
                        apiLink = f.optString("url").takeIf { it.isNotBlank() }
                        sha1 = f.optString("sha1sum").takeIf { it.isNotBlank() } ?: sha1
                        sha256 = f.optString("sha256sum").takeIf { it.isNotBlank() } ?: sha256
                        md5 = f.optString("md5sum").takeIf { it.isNotBlank() } ?: md5
                        val apiSize = f.optLong("filesize", 0L)
                        if (apiSize > 0) size = apiSize
                        signed = f.optBoolean("signed", signed)
                        releaseDate = f.optString("releasedate").takeIf { it.isNotBlank() } ?: releaseDate
                        break
                    }
                }
            }
        } catch (_: Throwable) {
            // API необязателен: ссылка со страницы и встроенные значения уже есть.
        }

        val link = pageLink ?: apiLink ?: base.url
        return base.copy(
            url = link,
            sha1 = sha1,
            sha256 = sha256,
            md5 = md5,
            size = size,
            signed = signed,
            releaseDate = releaseDate,
            resolvedFromPage = pageLink != null
        )
    }

    fun openFollowing(urlString: String, rangeFrom: Long = 0L, accept: String = "*/*"): HttpURLConnection {
        var current = URL(urlString)
        repeat(8) {
            val conn = current.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("Accept-Encoding", "identity")
            conn.setRequestProperty("Cache-Control", "no-cache")
            if (rangeFrom > 0) conn.setRequestProperty("Range", "bytes=$rangeFrom-")
            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IOException("Сервер вернул редирект без адреса")
                current = URL(current, location)
            } else {
                return conn
            }
        }
        throw IOException("Слишком много перенаправлений")
    }

    private fun httpGetText(url: String, limit: Int = 2 * 1024 * 1024): String {
        val conn = openFollowing(url, accept = "text/html,application/json;q=0.9,*/*;q=0.8")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code для $url")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(16 * 1024)
                while (sb.length < limit) {
                    val n = reader.read(buf, 0, minOf(buf.size, limit - sb.length))
                    if (n < 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Считает SHA-1 и SHA-256 одним проходом по потоку. */
    fun verify(input: InputStream, expectedSize: Long, onProgress: (Float) -> Unit): VerifyResult {
        val sha1 = MessageDigest.getInstance("SHA-1")
        val sha256 = MessageDigest.getInstance("SHA-256")
        val length = expectedSize.coerceAtLeast(1L)
        var total = 0L
        var lastReported = 0L
        val buffer = ByteArray(1 shl 20)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            sha1.update(buffer, 0, n)
            sha256.update(buffer, 0, n)
            total += n
            if (total - lastReported >= 24L * 1024 * 1024) {
                lastReported = total
                onProgress((total.toFloat() / length.toFloat()).coerceIn(0f, 1f))
            }
        }
        onProgress(1f)
        return VerifyResult(hex(sha1.digest()), hex(sha256.digest()), total)
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format(Locale.US, "%02x", b))
        return sb.toString()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        val kb = 1024.0
        val mb = kb * 1024
        val gb = mb * 1024
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f ГБ", bytes / gb).replace('.', ',')
            bytes >= mb -> String.format(Locale.US, "%.1f МБ", bytes / mb).replace('.', ',')
            bytes >= kb -> String.format(Locale.US, "%.0f КБ", bytes / kb).replace('.', ',')
            else -> "$bytes Б"
        }
    }

    fun formatSpeed(bps: Long): String {
        if (bps <= 0) return "—"
        val mb = bps / (1024.0 * 1024.0)
        return if (mb >= 1) {
            String.format(Locale.US, "%.1f МБ/с", mb).replace('.', ',')
        } else {
            String.format(Locale.US, "%.0f КБ/с", bps / 1024.0).replace('.', ',')
        }
    }
}
