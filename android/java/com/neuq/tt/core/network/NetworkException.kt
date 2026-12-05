package com.neuq.tt.core.network

/**
 * 网络层统一错误：只暴露稳定类别，不把原始异常、URL 参数、Cookie 或响应正文带到 UI。
 * 文案由上层按类别映射，这一层只负责「失败是哪一类」。
 */
sealed class NetworkException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 连接、读取或整体请求超时。 */
    class Timeout(cause: Throwable? = null) : NetworkException("network.timeout", cause)

    /** DNS、连接被拒、TLS、断网等 I/O 失败。 */
    class Connection(cause: Throwable? = null) : NetworkException("network.connection", cause)

    /** 服务端返回了非 2xx/3xx 的最终状态码。 */
    class HttpStatus(val status: Int) : NetworkException("network.http_$status")

    /** 请求地址本身不合法，或 Location 无法解析成合法 URL。 */
    class InvalidUrl : NetworkException("network.invalid_url")

    /** 重定向目标不在允许的教务域名内；跨域一律拒绝。 */
    class CrossHostRedirect : NetworkException("network.cross_host_redirect")

    /** 3xx 没有 Location，无法继续。 */
    class MissingLocation(val status: Int) : NetworkException("network.missing_location_$status")

    /** 跟随重定向超过上限。 */
    class TooManyRedirects(val limit: Int) : NetworkException("network.too_many_redirects_$limit")

    /** 读取响应体失败（连接中断、字符集异常等）。 */
    class ReadFailed(cause: Throwable? = null) : NetworkException("network.read_failed", cause)
}
