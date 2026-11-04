package com.youjia.chakan.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/** 纯 JDK 实现的简单 GET，可在 Android 与 JVM 单元测试中共用。 */
object Http {
    const val UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Mobile Safari/537.36"

    fun get(url: String, referer: String? = null, timeoutMs: Int = 12000): String {
        var current = url
        repeat(5) {
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Accept", "text/html,application/json,application/xhtml+xml,*/*;q=0.8")
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                if (referer != null) conn.setRequestProperty("Referer", referer)
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw IOException("HTTP $code 无跳转地址")
                    current = URL(URL(current), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) throw IOException("HTTP $code: $current")
                val raw = conn.inputStream.use { ins ->
                    val stream = if ("gzip".equals(conn.contentEncoding, true)) GZIPInputStream(ins) else ins
                    val bos = ByteArrayOutputStream()
                    stream.copyTo(bos)
                    bos.toByteArray()
                }
                return decode(raw, conn.contentType)
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("跳转次数过多: $url")
    }

    /** 先 HTTPS，失败后再尝试 HTTP（部分网络环境下 HTTPS 可能被干扰）。 */
    fun getWithFallback(httpsUrl: String, referer: String? = null): String = try {
        get(httpsUrl, referer)
    } catch (e: IOException) {
        if (httpsUrl.startsWith("https://")) get("http://" + httpsUrl.removePrefix("https://"), referer) else throw e
    }

    internal fun decode(bytes: ByteArray, contentType: String?): String {
        val fromHeader = contentType?.let { Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        val fromMeta = Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
        val name = (fromHeader ?: fromMeta ?: "UTF-8").let { if (it.equals("gb2312", true)) "GBK" else it }
        val cs = try { Charset.forName(name) } catch (e: Exception) { Charsets.UTF_8 }
        return String(bytes, cs)
    }
}
