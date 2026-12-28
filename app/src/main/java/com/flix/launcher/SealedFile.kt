package com.flix.launcher

import android.content.Context
import android.util.Base64
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted files too big for the Keystore to cipher quickly: a random key, itself sealed by
 * the Keystore, does the work in the app.
 */
object SealedFile {
    private fun key(context: Context): SecretKeySpec {
        val prefs = context.getSharedPreferences("flix", Context.MODE_PRIVATE)
        val saved = prefs.getString("file_key_enc", null)?.let { runCatching { Base64.decode(NuvioAccount.unseal(it), Base64.NO_WRAP) }.getOrNull() }
        val bytes = saved ?: ByteArray(32).also {
            SecureRandom().nextBytes(it)
            prefs.edit().putString("file_key_enc", NuvioAccount.seal(Base64.encodeToString(it, Base64.NO_WRAP))).apply()
        }
        return SecretKeySpec(bytes, "AES")
    }

    fun write(context: Context, file: File, data: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(context)) }
        SafeIo.write(file, cipher.iv + cipher.doFinal(data))
    }

    fun read(context: Context, file: File): ByteArray {
        val all = file.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(context), GCMParameterSpec(128, all, 0, 12))
        return cipher.doFinal(all, 12, all.size - 12)
    }
}
