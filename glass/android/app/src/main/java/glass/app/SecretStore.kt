package glass.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import glass.core.ApiKey
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API anahtarlarını Android Keystore'daki AES-256-GCM anahtarıyla şifreler (SPEC 6.8, 6.11-4).
 * Şifreli metin SharedPreferences'ta durur; Keystore anahtarı cihazdan çıkarılamaz.
 * Değerler hiçbir zaman günlüğe yazılmaz; okuma `ApiKey` döner (toString maskeli).
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("glass_secrets", Context.MODE_PRIVATE)
    private val alias = "argus_glass_keys"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun put(name: String, value: String) {
        if (value.isBlank()) { remove(name); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val enc = c.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(enc, Base64.NO_WRAP)
        prefs.edit().putString(name, packed).apply()
    }

    fun get(name: String): ApiKey? {
        val packed = prefs.getString(name, null) ?: return null
        return try {
            val (iv, enc) = packed.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv)) }
            ApiKey(String(c.doFinal(enc), Charsets.UTF_8))
        } catch (e: Exception) {
            null // bozulmuş/yenilenmiş Keystore: anahtar yeniden girilmeli
        }
    }

    fun has(name: String): Boolean = prefs.contains(name)
    fun remove(name: String) = prefs.edit().remove(name).apply()
}
