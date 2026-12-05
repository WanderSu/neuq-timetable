package com.neuq.tt.core.network

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 加密参数不满足旧版协议要求（salt 太短、前缀长度不对）。 */
class CasCryptoException(message: String) : Exception(message)

/**
 * CAS 登录密码加密，逐字节复刻 `assets/index.html` 的 `window.aesEncrypt`：
 *
 * - AES-128-CBC，key 与 iv 都取 salt 的 UTF-8 **前 16 字节**；
 * - 明文 = 64 位随机前缀 + 密码，整体做 UTF-8 编码；
 * - PKCS#7 填充（Java 的 `PKCS5Padding` 在 16 字节分组上等价）；
 * - 标准 Base64（带 `=`）。
 *
 * 随机前缀生成器可注入，测试用固定前缀与旧版 JS 逐字节对拍；生产用 [SecureRandom]。
 */
class CasCrypto(
    private val prefixGenerator: () -> String = { DefaultPrefix.next() },
) {

    fun encrypt(password: String, salt: String): String {
        val saltBytes = salt.toByteArray(Charsets.UTF_8)
        if (saltBytes.size < KEY_LENGTH) throw CasCryptoException("salt must be at least $KEY_LENGTH bytes")

        val key = saltBytes.copyOfRange(0, KEY_LENGTH)
        val prefix = prefixGenerator()
        if (prefix.length != PREFIX_LENGTH) {
            throw CasCryptoException("prefix must be exactly $PREFIX_LENGTH characters")
        }

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(key),
        )
        val plain = (prefix + password).toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(cipher.doFinal(plain))
    }

    companion object {
        const val KEY_LENGTH = 16
        const val PREFIX_LENGTH = 64

        /** 与旧版一致：去掉容易混淆的 I/L/O/U/0/1。 */
        const val ALPHABET = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"

        fun fixedPrefix(value: String): () -> String = { value }
    }
}

private object DefaultPrefix {
    private val random = SecureRandom()

    fun next(): String {
        val chars = CasCrypto.ALPHABET
        val builder = StringBuilder(CasCrypto.PREFIX_LENGTH)
        repeat(CasCrypto.PREFIX_LENGTH) {
            builder.append(chars[random.nextInt(chars.length)])
        }
        return builder.toString()
    }
}
