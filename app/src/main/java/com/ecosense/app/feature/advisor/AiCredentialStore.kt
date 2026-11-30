package com.ecosense.app.feature.advisor

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal interface AiCredentialStore {
    suspend fun read(): String?
    suspend fun save(token: String)
    suspend fun clear()
}

internal class KeystoreAiCredentialStore(context: Context) : AiCredentialStore {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, "eco-ai-invite.v1"))

    override suspend fun read(): String? = withContext(Dispatchers.IO) {
        val input = try { file.openRead() } catch (_: FileNotFoundException) { return@withContext null }
        val token = DataInputStream(input).use { data ->
            check(data.readUnsignedByte() == FORMAT)
            val iv = ByteArray(12).also(data::readFully)
            val ciphertext = ByteArray(63).also(data::readFully)
            check(data.read() == -1)
            val key = loadKeystore().getKey(KEY_ALIAS, null) as? SecretKey ?: error("Credential key unavailable")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.US_ASCII)
        }
        check(aiCredentialPattern.matches(token))
        token
    }

    override suspend fun save(token: String) = withContext(Dispatchers.IO) {
        require(aiCredentialPattern.matches(token))
        val key = loadKeystore().getKey(KEY_ALIAS, null) as? SecretKey ?: generateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        val encoded = cipher.doFinal(token.toByteArray(Charsets.US_ASCII))
        check(encoded.size == 63)
        val out = file.startWrite()
        try {
            out.write(FORMAT)
            out.write(cipher.iv)
            out.write(encoded)
            file.finishWrite(out)
        } catch (error: Exception) {
            file.failWrite(out)
            throw error
        }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        file.delete()
    }

    private fun loadKeystore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generateKey(): SecretKey = KeyGenerator
        .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        .apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }
        .generateKey()

    private companion object {
        const val KEY_ALIAS = "ecosense-ai-invite"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT = 1
    }
}
