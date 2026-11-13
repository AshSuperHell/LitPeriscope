package com.luolit.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * WebDAV 应用密码的落盘加密。
 *
 * 网盘密码不能像 cookie 那样明文躺在 SharedPreferences 里：cookie 只在教务站内有用，
 * 应用密码却能直接登进用户的坚果云。所以这里用 Android Keystore 里一把**不可导出**的
 * AES-256 密钥做 AES/GCM 加密，密文（IV 拼接）再交给 [Store] 存偏好文件。
 *
 * 三条约束：
 *  - 密钥在 [ALIAS] 下，`setUserAuthenticationRequired(false)`：同步是后台动作，
 *    不能每次都要指纹；
 *  - 每次加密都生成新 IV（GCM 复用 IV 会直接毁掉保密性），IV 长度固定 [IV_BYTES]；
 *  - **解密失败一律当「没有密码」**。换机恢复、卸载重装、Keystore 被系统重置都会让
 *    老密文永远解不开；这时候抛异常会把设置页也打崩，正确做法是让用户重填一次。
 */
internal object SyncSecret {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "luolit.webdav"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val IV_BYTES = 12

    /** 加密成 Base64(IV + 密文)；失败返回空串（等同于「没存密码」）。 */
    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(cipher.iv + body, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    /** 解密；密文损坏、密钥丢失、Base64 不是本工具产出的，都返回空串。 */
    fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        return runCatching {
            val packed = Base64.decode(stored, Base64.NO_WRAP)
            if (packed.size <= IV_BYTES) return ""
            val iv = packed.copyOfRange(0, IV_BYTES)
            val body = packed.copyOfRange(IV_BYTES, packed.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrDefault("")
    }

    /**
     * 这台设备上能不能真的加密。
     *
     * 个别机型 / 定制 ROM 的 Keystore 会抛 `KeyStoreException`（比如系统被 root 后
     * 密钥库状态不一致）。测试里不单独探一次：加密失败时 [encrypt] 返回空串，
     * 界面会显示「未配置」，用户重填一次就知道失败——比启动时崩掉好。
     */
    internal fun available(): Boolean = runCatching { secretKey() }.isSuccess

    /** 已有的密钥就复用：每次重新生成都会让上一份密文作废。 */
    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
