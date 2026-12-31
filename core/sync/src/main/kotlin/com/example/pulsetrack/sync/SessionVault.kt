package com.example.pulsetrack.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface Sessions {
    fun read(): Session?

    fun save(session: Session)

    fun clear()
}

internal class SessionVault(
    context: Context,
    private val alias: String,
) : Sessions {
    private val file = AtomicFile(File(context.noBackupFilesDir, alias))

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun keyForWrite(): SecretKey {
        (keyStore().getKey(alias, null) as? SecretKey)?.let { return it }
        val spec =
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        return KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    override fun read(): Session? {
        if (!file.baseFile.exists()) return null
        val bytes = file.readFully()
        val key = keyStore().getKey(alias, null) as? SecretKey
        if (key == null || bytes.size <= IV_BYTES + TAG_BITS / Byte.SIZE_BITS) invalidSession()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        val plain =
            try {
                cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
            } catch (_: AEADBadTagException) {
                invalidSession()
            }
        return try {
            wire.decodeFromString<Session>(plain.decodeToString())
        } catch (_: IllegalArgumentException) {
            invalidSession()
        } finally {
            plain.fill(0)
        }
    }

    override fun save(session: Session) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyForWrite())
        val plain = wire.encodeToString(session).encodeToByteArray()
        val bytes =
            try {
                cipher.iv + cipher.doFinal(plain)
            } finally {
                plain.fill(0)
            }
        val stream = file.startWrite()
        var committed = false
        try {
            stream.write(bytes)
            file.finishWrite(stream)
            committed = true
        } finally {
            if (!committed) file.failWrite(stream)
        }
    }

    private fun invalidSession(): Nothing {
        clear()
        throw GeneralSecurityException()
    }

    override fun clear() {
        file.delete()
        val store = keyStore()
        if (store.containsAlias(alias)) store.deleteEntry(alias)
    }

    private companion object {
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
