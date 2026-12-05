package com.neuq.tt.core.network

import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.model.SessionUnavailableReason
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/** CAS 登录页缺少必要字段，或字段值无法使用。消息只描述字段，不带页面内容。 */
class CasLoginProtocolException(message: String) : Exception(message)

/** 从 CAS 登录页提取出的字段；`lt` 允许为空。 */
data class CasLoginPage(
    val salt: String,
    val execution: String,
    val lt: String,
)

/**
 * CAS 纯协议层：页面解析、表单构造、响应分类。
 *
 * 不持有网络客户端、不发请求，便于用合成 HTML 与合成响应独立验证。
 * 不读取或输出密码、Cookie、页面正文。
 */
object CasLogin {

    /**
     * 提取 `pwdDefaultEncryptSalt`、`execution`、`lt`。
     *
     * 兼容属性顺序变化、单双引号、无引号属性与常见 HTML 实体；
     * `lt` 缺失或为空都按空串处理，salt / execution 缺失则抛协议异常。
     */
    fun parseLoginPage(html: String): CasLoginPage {
        val salt = extractSalt(html)
        if (salt.isBlank()) throw CasLoginProtocolException("missing pwdDefaultEncryptSalt")
        val execution = extractNamedValue(html, "execution")
        if (execution.isNullOrBlank()) throw CasLoginProtocolException("missing execution")
        val lt = extractNamedValue(html, "lt").orEmpty()
        return CasLoginPage(salt = salt, execution = execution, lt = lt)
    }

    /** 字段名与旧版协议完全一致；密码必须是 [CasCrypto] 的输出。 */
    fun buildLoginForm(page: CasLoginPage, username: String, encryptedPassword: String): Map<String, String> =
        linkedMapOf(
            "username" to username,
            "password" to encryptedPassword,
            "lt" to page.lt,
            "dllt" to "userNamePasswordLogin",
            "execution" to page.execution,
            "_eventId" to "submit",
            "rmShown" to "1",
            "captchaResponse" to "",
        )

    /**
     * GET 登录入口后是否已经处于有效教务会话。
     *
     * 必须同时满足：2xx、正文非空、不是登录页、最终 URL 在 EAMS 同 scheme/host/port 的根路径范围内。
     * 仅 host 相同、落在其他路径或 EAMS 登录路径都不算。
     */
    fun isExistingSession(response: AcademicResponse, eamsRoot: HttpUrl): Boolean =
        response.status in 200..299 &&
            response.body.isNotBlank() &&
            !isRateLimited(response.body) &&
            !isLoginPage(response.url, response.body) &&
            isEamsLanding(response.url, eamsRoot)

    /** 登录提交后的分类；只有落在 EAMS 根路径且不是登录页时才判定成功。 */
    fun classifyLogin(response: AcademicResponse, eamsRoot: HttpUrl): LoginOutcome {
        if (response.status == 429 || isRateLimited(response.body)) {
            return LoginOutcome.Failure(LoginFailureKind.RATE_LIMITED)
        }
        if (needsCaptcha(response.body)) {
            return LoginOutcome.Failure(LoginFailureKind.CAPTCHA_REQUIRED)
        }
        if (isLoginPage(response.url, response.body)) {
            return if (response.status in 200..299 || response.status == 401) {
                LoginOutcome.Failure(LoginFailureKind.BAD_CREDENTIALS)
            } else {
                LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED)
            }
        }
        if (response.status !in 200..299) {
            return LoginOutcome.Failure(
                if (response.status in 500..599) LoginFailureKind.NETWORK
                else LoginFailureKind.PROTOCOL_CHANGED,
            )
        }
        if (response.body.isBlank()) {
            return LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED)
        }
        if (!isEamsLanding(response.url, eamsRoot)) {
            return LoginOutcome.Failure(LoginFailureKind.PROTOCOL_CHANGED)
        }
        return LoginOutcome.Success
    }

    /** `homeExt.action` 会话探测；网络错误由调用方在此之前分类。 */
    fun classifyProbe(response: AcademicResponse): SessionState {
        if (response.status == 429 || isRateLimited(response.body)) {
            return SessionState.Unavailable(SessionUnavailableReason.RATE_LIMITED)
        }
        if (response.status == 401) {
            return SessionState.Expired
        }
        if (response.status == 403) {
            return if (isLoginPage(response.url, response.body)) {
                SessionState.Expired
            } else {
                SessionState.Unavailable(SessionUnavailableReason.UNEXPECTED_RESPONSE)
            }
        }
        if (response.status !in 200..299) {
            return SessionState.Unavailable(
                if (response.status in 500..599) SessionUnavailableReason.NETWORK
                else SessionUnavailableReason.UNEXPECTED_RESPONSE,
            )
        }
        if (isLoginPage(response.url, response.body)) {
            return SessionState.Expired
        }
        /* 旧版只把「非登录页 + 正文超过 200」视为有效；短正文更可能是协议变化，不猜成过期。 */
        if (response.body.length <= MIN_HOME_LENGTH) {
            return SessionState.Unavailable(SessionUnavailableReason.UNEXPECTED_RESPONSE)
        }
        return SessionState.Valid
    }

    fun isLoginPage(url: String, body: String): Boolean =
        url.contains(AUTHSERVER, ignoreCase = true) || body.contains(SALT_FIELD_NAME)

    fun isRateLimited(body: String): Boolean = RATE_MARKERS.any { body.contains(it) }

    private fun needsCaptcha(body: String): Boolean {
        if (CAPTCHA_MARKERS.any { body.contains(it) }) return true
        return CAPTCHA_INPUT_PATTERN.containsMatchIn(body)
    }

    private fun isEamsLanding(url: String, eamsRoot: HttpUrl): Boolean {
        val actual = url.toHttpUrlOrNull() ?: return false
        if (!actual.host.equals(eamsRoot.host, ignoreCase = true)) return false
        if (actual.scheme != eamsRoot.scheme || actual.port != eamsRoot.port) return false
        val rootPath = eamsRoot.encodedPath.trimEnd('/')
        val actualPath = actual.encodedPath
        if (actualPath.contains("login", ignoreCase = true)) return false
        return actualPath == rootPath || actualPath.startsWith("$rootPath/")
    }

    private fun extractSalt(html: String): String {
        SALT_ASSIGNMENT_PATTERN.find(html)?.let { match ->
            val value = match.groupValues[1].ifEmpty { match.groupValues[2] }
            return decodeEntities(value)
        }
        val fromElement = elementAttributes(html).firstOrNull { attributes ->
            val id = attributes["id"].orEmpty()
            val name = attributes["name"].orEmpty()
            id.equals(SALT_FIELD_NAME, ignoreCase = true) ||
                name.equals(SALT_FIELD_NAME, ignoreCase = true)
        }?.get("value")
        return decodeEntities(fromElement.orEmpty())
    }

    private fun extractNamedValue(html: String, name: String): String? =
        elementAttributes(html)
            .firstOrNull { it["name"].equals(name, ignoreCase = true) }
            ?.get("value")
            ?.let(::decodeEntities)

    private fun elementAttributes(html: String): List<Map<String, String>> =
        TAG_PATTERN.findAll(html).map { match ->
            val raw = match.groupValues[2]
            ATTRIBUTE_PATTERN.findAll(raw).associate { attribute ->
                val key = attribute.groupValues[1].lowercase(Locale.US)
                val value = attribute.groupValues[2].ifEmpty {
                    attribute.groupValues[3].ifEmpty { attribute.groupValues[4] }
                }
                key to value
            }
        }.toList()

    private fun decodeEntities(value: String): String {
        if (!value.contains('&')) return value
        return ENTITY_PATTERN.replace(value) { match ->
            when (val entity = match.groupValues[1]) {
                "quot" -> "\""
                "apos" -> "'"
                "lt" -> "<"
                "gt" -> ">"
                "amp" -> "&"
                else -> {
                    val hex = entity.startsWith("#x", ignoreCase = true)
                    val digits = when {
                        hex -> entity.substring(2)
                        entity.startsWith("#") -> entity.substring(1)
                        else -> return@replace match.value
                    }
                    digits.toIntOrNull(if (hex) 16 else 10)
                        ?.let { code -> code.toChar().toString() }
                        ?: match.value
                }
            }
        }
    }

    private const val AUTHSERVER = "authserver"
    private const val SALT_FIELD_NAME = "pwdDefaultEncryptSalt"
    private const val MIN_HOME_LENGTH = 200

    private val RATE_MARKERS = listOf("请不要过快点击", "操作过于频繁")

    private val CAPTCHA_MARKERS = listOf(
        "验证码不正确",
        "验证码错误",
        "验证码不能为空",
        "请输入验证码",
        "需要输入验证码",
    )

    private val CAPTCHA_INPUT_PATTERN = Regex(
        """<\s*input\b[^>]*\b(?:id|name)\s*=\s*(?:"captcha"|'captcha'|captcha)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val SALT_ASSIGNMENT_PATTERN = Regex(
        """$SALT_FIELD_NAME\s*=\s*(?:"([^"]*)"|'([^']*)')""",
    )

    private val TAG_PATTERN = Regex("<\\s*([A-Za-z][A-Za-z0-9:-]*)\\b([^>]*)>", RegexOption.IGNORE_CASE)

    private val ATTRIBUTE_PATTERN = Regex(
        """([A-Za-z_:][-A-Za-z0-9_:.]*)\s*(?:=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+)))?""",
    )

    private val ENTITY_PATTERN = Regex("""&(#x[0-9A-Fa-f]+|#[0-9]+|quot|apos|lt|gt|amp);""")
}
