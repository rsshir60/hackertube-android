package org.hackertube.extractor

import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared cookie store bridging OkHttp extraction, Media3 playback, and optional
 * in-app WebView verification (for YouTube bot-check / ReCaptcha recovery).
 */
class YouTubeCookieJar {
    private val cookies = ConcurrentHashMap<String, String>()

    init {
        // Pre-seed EU consent bypass cookie so extraction never stalls on consent walls.
        cookies["SOCS"] = DEFAULT_SOCS
    }

    @Volatile
    var customCookieHeader: String = ""

    fun mergeFromHeader(cookieHeader: String) {
        cookieHeader.split(';')
            .forEach { rawPair ->
                val pair = sanitizeCookieToken(rawPair)
                val idx = pair.indexOf('=')
                if (idx <= 0) return@forEach
                val k = pair.substring(0, idx).trim()
                val v = pair.substring(idx + 1).trim()
                if (k.isEmpty()) return@forEach
                if (v.isEmpty()) {
                    cookies.remove(k)
                } else {
                    cookies[k] = v
                }
            }
    }

    fun applySetCookie(setCookie: String) {
        val parts = setCookie.split(';')
        val kv = sanitizeCookieToken(parts.firstOrNull().orEmpty())
        val idx = kv.indexOf('=')
        if (idx <= 0) return
        val k = kv.substring(0, idx).trim()
        val v = kv.substring(idx + 1).trim()
        if (k.isEmpty()) return
        val expired = parts.drop(1).any { attr ->
            val a = attr.trim().lowercase(Locale.ROOT)
            a == "max-age=0" || a.startsWith("max-age=-")
        }
        if (expired || v.isEmpty()) {
            cookies.remove(k)
        } else {
            cookies[k] = v
        }
    }

    fun buildHeader(existing: String? = null): String {
        val merged = LinkedHashMap<String, String>()
        merged.putAll(cookies)
        mergeInto(merged, customCookieHeader)
        if (!existing.isNullOrBlank()) {
            mergeInto(merged, existing)
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun clearUserCookies() {
        cookies.clear()
        cookies["SOCS"] = DEFAULT_SOCS
        customCookieHeader = ""
    }

    private fun mergeInto(target: MutableMap<String, String>, header: String) {
        if (header.isBlank()) return
        header.split(';').forEach { rawPair ->
            val pair = sanitizeCookieToken(rawPair)
            val idx = pair.indexOf('=')
            if (idx <= 0) return@forEach
            val k = pair.substring(0, idx).trim()
            val v = pair.substring(idx + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) {
                target[k] = v
            }
        }
    }

    private fun sanitizeCookieToken(raw: String): String =
        raw.filter { it.code in 0x20..0x7E }.trim()

    companion object {
        private const val DEFAULT_SOCS = "CAESEwgDEgk0ODE3Nzk3MjQaAmVuIAEaBgiA_LyaBg"
    }
}

class OkHttpDownloader(
    private val client: OkHttpClient,
    private val cookieJar: YouTubeCookieJar
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val dataToSend = request.dataToSend()
        val headersBuilder = LinkedHashMap<String, String>()

        request.headers().forEach { (key, values) ->
            if (values.isNotEmpty()) {
                headersBuilder[key] = values.joinToString(", ")
            }
        }

        if (headersBuilder.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            headersBuilder["User-Agent"] = DEFAULT_USER_AGENT
        }
        if (headersBuilder.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            headersBuilder["Accept-Language"] = "en-US,en;q=0.9"
        }

        val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("").lowercase(Locale.ROOT)
        if (isYouTubeMediaHost(host)) {
            val existingCookie = headersBuilder.entries.firstOrNull { it.key.equals("Cookie", ignoreCase = true) }?.value
            headersBuilder.keys.removeAll { it.equals("Cookie", ignoreCase = true) }
            val mergedCookie = cookieJar.buildHeader(existingCookie)
            if (mergedCookie.isNotEmpty()) {
                headersBuilder["Cookie"] = mergedCookie
            }
        }

        val body = when {
            dataToSend != null -> dataToSend.toRequestBody(
                headersBuilder.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
                    ?.toMediaTypeOrNull()
            )
            httpMethod.equals("POST", ignoreCase = true) || httpMethod.equals("PUT", ignoreCase = true) ->
                ByteArray(0).toRequestBody(null)
            else -> null
        }

        val okReq = okhttp3.Request.Builder()
            .url(url)
            .method(httpMethod, body)
            .headers(headersBuilder.toHeaders())
            .build()

        client.newCall(okReq).execute().use { resp ->
            val code = resp.code
            val latestUrl = resp.request.url.toString()
            if (code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested (HTTP 429)", latestUrl)
            }
            val respBody = resp.body.string()
            // Capture YouTube consent/session cookies silently (including after redirects).
            val latestHost = resp.request.url.host.lowercase(Locale.ROOT)
            if (isDomainOrSubdomain(latestHost, "youtube.com")) {
                resp.headers("Set-Cookie").forEach { setCookie ->
                    cookieJar.applySetCookie(setCookie)
                }
            }
            val respHeaders = mutableMapOf<String, List<String>>()
            resp.headers.names().forEach { name ->
                respHeaders[name] = resp.headers.values(name)
            }
            return Response(code, resp.message, respHeaders, respBody, latestUrl)
        }
    }

    private fun isDomainOrSubdomain(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")

    private fun isYouTubeMediaHost(host: String): Boolean =
        isDomainOrSubdomain(host, "youtube.com") ||
            isDomainOrSubdomain(host, "youtu.be") ||
            isDomainOrSubdomain(host, "googlevideo.com")

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    }
}
