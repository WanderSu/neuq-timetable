package com.neuq.tt.core.network

import okhttp3.Call
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/** 一次请求的最终结果（已跟随完重定向）。 */
data class AcademicResponse(
    val status: Int,
    val url: String,
    val body: String,
    val headers: Map<String, List<String>>,
)

/**
 * 教务 HTTP 客户端：只做「发请求、跟跳转、存 Cookie、读 UTF-8 正文」，不含任何登录/业务语义。
 *
 * 与旧版 `Bridge.doRequest` 对齐的部分：固定移动端 UA、`Accept-Encoding: identity`、
 * `zh-CN`、连接 20 s / 读取 45 s、最多 9 跳、301/302/303 降 GET、307/308 保方法。
 * 改进的部分：Location 用 `HttpUrl.resolve` 解析（根相对、路径相对、绝对都能处理），
 * 跨域跳转直接拒绝，错误统一成 [NetworkException]。
 *
 * 日志只允许 method + host + path + 状态码 + 耗时；不得输出 query、Cookie、正文。
 */
class AcademicClient(
    private val cookies: PersistentCookieJar,
    private val policy: RedirectPolicy = RedirectPolicy(),
    private val callFactory: Call.Factory = DefaultClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val logger: (String) -> Unit = {},
) {

    fun get(url: String): AcademicResponse = execute(url, "GET", null)

    fun postForm(url: String, form: Map<String, String>): AcademicResponse {
        val builder = FormBody.Builder()
        form.forEach { (key, value) -> builder.add(key, value) }
        return execute(url, "POST", builder.build())
    }

    private fun execute(startUrl: String, method: String, body: RequestBody?): AcademicResponse {
        var currentUrl = startUrl.toHttpUrlOrNull() ?: throw NetworkException.InvalidUrl()
        policy.requireAllowed(currentUrl)

        var currentMethod = method
        var currentBody = body
        var hops = 0

        while (true) {
            val cookieHeader = cookies.headerFor(currentUrl)
            val request = buildRequest(currentUrl, currentMethod, currentBody, cookieHeader)

            val startedAt = clock()
            val response = try {
                callFactory.newCall(request).execute()
            } catch (timeout: InterruptedIOException) {
                throw NetworkException.Timeout(timeout)
            } catch (io: IOException) {
                throw NetworkException.Connection(io)
            }
            val elapsed = clock() - startedAt

            /* 先落 Cookie，再判断是否跳转：跳转后的请求必须能带上这一跳新发的 Cookie。
             * 落盘失败必须终止本次请求：关闭 Response 后把 CookieStorageException 原样上抛。 */
            try {
                cookies.saveFromResponse(currentUrl, response.headers("Set-Cookie"))
            } catch (failure: Exception) {
                response.close()
                throw failure
            }

            logger("$currentMethod ${currentUrl.host}${currentUrl.encodedPath} -> ${response.code} (${elapsed}ms)")

            if (response.code in 300..399) {
                val location = response.header("Location")
                val status = response.code
                response.close()
                if (location.isNullOrBlank()) throw NetworkException.MissingLocation(status)

                hops++
                if (hops > policy.maxHops) throw NetworkException.TooManyRedirects(policy.maxHops)

                val next = currentUrl.resolve(location) ?: throw NetworkException.InvalidUrl()
                policy.requireAllowed(currentUrl, next)

                if (policy.dropsBody(status)) {
                    currentMethod = "GET"
                    currentBody = null
                }
                currentUrl = next
                continue
            }

            val status = response.code
            val headersMap = response.headers.toMultimap()
            val text = try {
                response.body?.source()?.let { source ->
                    source.readString(Charsets.UTF_8)
                } ?: ""
            } catch (io: IOException) {
                /* 读正文阶段也会超时（readTimeout / callTimeout），同样归为 Timeout。 */
                if (io is InterruptedIOException) throw NetworkException.Timeout(io)
                throw NetworkException.ReadFailed(io)
            } finally {
                response.close()
            }

            return AcademicResponse(
                status = status,
                url = currentUrl.toString(),
                body = text,
                headers = headersMap,
            )
        }
    }

    private fun buildRequest(
        url: HttpUrl,
        method: String,
        body: RequestBody?,
        cookieHeader: String?,
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", ACCEPT)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            /* 旧实现不处理 gzip；服务端一旦压缩就会把二进制当 HTML 解析，这里必须沿用 identity。 */
            .header("Accept-Encoding", "identity")

        if (cookieHeader != null) builder.header("Cookie", cookieHeader)

        if (method == "POST") {
            builder.post(body ?: FormBody.Builder().build())
        } else {
            builder.get()
        }
        return builder.build()
    }

    companion object {
        const val CONNECT_TIMEOUT_SECONDS = 20L
        const val READ_TIMEOUT_SECONDS = 45L
        const val CALL_TIMEOUT_SECONDS = 60L

        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        const val ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"

        /** 进程内共享连接池；测试可注入自己的 [Call.Factory]。 */
        val DefaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                /* 旧实现不自动重试；POST 重复提交比失败更糟 */
                .retryOnConnectionFailure(false)
                .build()
        }
    }
}
