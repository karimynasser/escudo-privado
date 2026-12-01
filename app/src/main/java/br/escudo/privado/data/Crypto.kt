package br.escudo.privado.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Criptografia AES-256-GCM do registro local.
 * Uma chave-mestra fica no Android Keystore (hardware do Samsung, não exportável) e protege
 * uma chave de dados usada para cada linha do registro (rápido, sem chamar o Keystore a cada linha).
 */
object Crypto {
    private const val ALIAS = "escudo_master_v1"
    private const val PREF = "escudo_crypto"
    private const val KEY_DK = "dk"

    @Volatile private var dataKey: SecretKey? = null

    private fun master(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    @Synchronized
    private fun key(ctx: Context): SecretKey {
        dataKey?.let { return it }
        val sp = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val m = master()
        val stored = sp.getString(KEY_DK, null)
        val raw: ByteArray = if (stored != null) {
            val b = Base64.decode(stored, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, m, GCMParameterSpec(128, b, 0, 12))
            c.doFinal(b, 12, b.size - 12)
        } else {
            val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, m)
            val enc = c.iv + c.doFinal(k)
            sp.edit().putString(KEY_DK, Base64.encodeToString(enc, Base64.NO_WRAP)).apply()
            k
        }
        return SecretKeySpec(raw, "AES").also { dataKey = it }
    }

    fun encrypt(ctx: Context, plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        c.init(Cipher.ENCRYPT_MODE, key(ctx), GCMParameterSpec(128, iv))
        return Base64.encodeToString(iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    /** HMAC-SHA256 (hex, 32 caracteres) com a chave de dados — usado no encadeamento do registro. */
    fun mac(ctx: Context, data: String): String {
        val m = javax.crypto.Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key(ctx).encoded, "HmacSHA256"))
        return m.doFinal(data.toByteArray(Charsets.UTF_8)).take(16).joinToString("") { "%02x".format(it) }
    }

    fun decrypt(ctx: Context, enc: String): String? = try {
        val b = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(ctx), GCMParameterSpec(128, b, 0, 12))
        String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }
}
