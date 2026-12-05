package com.neuq.tt.core.network

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Base64

/**
 * 固定向量由旧版 `assets/index.html` 里的 `window.aesEncrypt` 生成：
 * 把 `Math.random` 固定为 0，随机前缀即 64 个 `A`，其余流程原样执行。
 * 这样断言的是「与旧 JS 逐字节一致」，不是「另一份 JCE 实现自证」。
 */
class CasCryptoTest {

    private fun crypto(prefix: String) = CasCrypto(CasCrypto.fixedPrefix(prefix))

    @Test
    fun `与旧版 JS 向量一致 - 普通密码`() {
        val actual = crypto("A".repeat(64)).encrypt("Test1234!", "0123456789abcdef")

        assertThat(actual).isEqualTo(
            "O6qgqLmtVXb42PoPIGULH9go+OffU4a7bJ2H/kYHS86huJr7NFp+dwuCVHQ4YdsnUfodk4I9avTTRsrm0qPg/" +
                "DWOjVZxS6GI4lRh0dk+GNs=",
        )
    }

    @Test
    fun `与旧版 JS 向量一致 - 特殊字符密码`() {
        val actual = crypto("A".repeat(64)).encrypt("NEUQ@2025#test", "abcdefghijklmnop")

        assertThat(actual).isEqualTo(
            "3WttwXO4u5QjehIgVScGdZH5V2s5b62XY9ifUUyryiLoZLFxFKEtg6w3D4sTC3cHd7/5ha8Myx17FEOCMGzlPbLvG2jNGPzN" +
                "KLKxBaPcNjg=",
        )
    }

    @Test
    fun `与旧版 JS 向量一致 - 单字符密码`() {
        val actual = crypto("A".repeat(64)).encrypt("x", "0000000000000000")

        assertThat(actual).isEqualTo(
            "8amvgr5WKKuRTC8bmGUQDtsgafASpvnt62FdtbFKCSIdCUut91jY1zo9E0ZQVoixrxMoN+cjCwlHdeQc2Lrif2tCo39+n" +
                "YRaV9eusFkAZ6s=",
        )
    }

    @Test
    fun `salt 不足 16 字节直接拒绝`() {
        try {
            crypto("A".repeat(64)).encrypt("x", "short")
            throw AssertionError("应当拒绝过短的 salt")
        } catch (expected: CasCryptoException) {
            assertThat(expected.message).doesNotContain("short")
        }
    }

    @Test
    fun `前缀长度不是 64 直接拒绝`() {
        try {
            crypto("A".repeat(10)).encrypt("x", "0123456789abcdef")
            throw AssertionError("应当拒绝错误长度的前缀")
        } catch (expected: CasCryptoException) {
            /* 预期 */
        }
    }

    @Test
    fun `生产前缀是随机且长度固定`() {
        val crypto = CasCrypto()
        val first = crypto.encrypt("Test1234!", "0123456789abcdef")
        val second = crypto.encrypt("Test1234!", "0123456789abcdef")

        assertThat(first).isNotEqualTo(second)
        assertThat(Base64.getDecoder().decode(first).size % 16).isEqualTo(0)
        assertThat(Base64.getDecoder().decode(second).size % 16).isEqualTo(0)
    }

    @Test
    fun `Base64 输出可解且长度是分组整数倍`() {
        val encoded = crypto("A".repeat(64)).encrypt("Test1234!", "0123456789abcdef")
        val bytes = Base64.getDecoder().decode(encoded)

        assertThat(encoded.length % 4).isEqualTo(0)
        assertThat(bytes.size % 16).isEqualTo(0)
        assertThat(bytes.size).isGreaterThan(64)
    }
}
