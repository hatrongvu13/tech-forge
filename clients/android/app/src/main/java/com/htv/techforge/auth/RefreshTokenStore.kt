package com.htv.techforge.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Nơi cất refresh token. Giá trị rỗng (null) nghĩa là chưa đăng nhập. */
interface RefreshTokenStore {
    fun get(): String?

    fun set(token: String?)
}

/**
 * Cất refresh token đã mã hóa AES-256-GCM. Khóa nằm trong Android Keystore (không xuất ra được), chỉ bản mã
 * nằm trong SharedPreferences. Gỡ app hoặc đổi khóa thì bản mã vô dụng: [get] trả null và người dùng đăng nhập lại.
 *
 * Chỉ kiểm được trên máy hoặc máy ảo thật (Keystore không có trong bài kiểm JVM).
 */
class KeystoreRefreshTokenStore(context: Context) : RefreshTokenStore {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun get(): String? {
        val stored = prefs.getString(KEY_VALUE, null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(KEY_VALUE).apply() // khóa mất hoặc dữ liệu hỏng: coi như chưa đăng nhập
            null
        }
    }

    override fun set(token: String?) {
        if (token == null) {
            prefs.edit().remove(KEY_VALUE).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey()) // IV do Keystore tự sinh, không dùng lại
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(KEY_VALUE, Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)).commit()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "tech-forge-refresh-token"
        const val PREFS = "tech_forge_session"
        const val KEY_VALUE = "refresh"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
