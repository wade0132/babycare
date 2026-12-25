package com.babycare.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 使用 Android Keystore 中的 AES/GCM 密钥加密保存坚果云应用密码。
 *
 * - 密文与 IV 存在独立的 SharedPreferences（`babycare_secrets`），明文不落盘。
 * - 密钥只存在于系统 Keystore 中，应用卸载后随之清除；因此系统备份恢复到新手机后
 *   密文无法解密，[loadPassword] 会返回 null，需要用户重新输入应用密码（不会崩溃）。
 */
class SecretStore(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(SECRETS_PREFS, Context.MODE_PRIVATE)

    /** 加密并保存应用密码；系统 Keystore 不可用时返回 false，不会退化为明文存储。 */
    fun savePassword(password: String): Boolean = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        val blob = byteArrayOf(iv.size.toByte()) + iv + cipherText
        sp.edit().putString(KEY_SYNC_PASSWORD, Base64.getEncoder().encodeToString(blob)).apply()
        true
    } catch (_: Exception) {
        false
    }

    /** 解密应用密码；未保存、密钥丢失或数据损坏时返回 null。 */
    fun loadPassword(): String? {
        val encoded = sp.getString(KEY_SYNC_PASSWORD, null) ?: return null
        return try {
            val blob = Base64.getDecoder().decode(encoded)
            if (blob.isEmpty()) return null
            val ivLen = blob[0].toInt() and 0xFF
            if (ivLen <= 0 || 1 + ivLen >= blob.size) return null
            val iv = blob.copyOfRange(1, 1 + ivLen)
            val cipherText = blob.copyOfRange(1 + ivLen, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    /** 是否存在可用的已保存密码（会实际尝试解密一次，损坏/不可迁移的密文视为不存在）。 */
    fun hasUsablePassword(): Boolean = loadPassword() != null

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val SECRETS_PREFS = "babycare_secrets"
        private const val KEY_SYNC_PASSWORD = "sync_password_enc"
        private const val KEY_ALIAS = "babycare_sync_password_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
