package app.covelit

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM with a key kept in the Android Keystore, so a copied prefs file is useless on another phone. */
object Crypto {
    private const val ALIAS = "covelit-session"
    /** A second key for the per-person sync settings, which stay after a normal sign-out. */
    const val VAULT = "covelit-vault"
    private const val STORE = "AndroidKeyStore"

    private fun key(alias: String = ALIAS): SecretKey {
        val ks = KeyStore.getInstance(STORE).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String, alias: String = ALIAS): String = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(alias))
        "g1:" + Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    } catch (e: Exception) {
        "" // no keystore: don't keep the token at all (you sign in again)
    }

    fun decrypt(stored: String, alias: String = ALIAS): String {
        if (!stored.startsWith("g1:")) return ""
        return try {
            val parts = stored.split(':')
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(alias), GCMParameterSpec(128, Base64.decode(parts[1], Base64.NO_WRAP)))
            String(c.doFinal(Base64.decode(parts[2], Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
    }

    /** Deletes the key, so anything encrypted with it can never be read again. */
    fun forget() {
        try { KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(ALIAS) } catch (_: Exception) { }
    }
}
