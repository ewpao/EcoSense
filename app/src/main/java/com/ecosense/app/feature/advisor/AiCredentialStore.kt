package com.ecosense.app.feature.advisor

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.ByteArrayOutputStream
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
    private val vault = EncryptedAiFile(context, "eco-ai-invite.v1", "ecosense-ai-invite", maxPlainBytes = 47)

    override suspend fun read(): String? = vault.read()?.toString(Charsets.US_ASCII)?.also {
        check(aiCredentialPattern.matches(it))
    }

    override suspend fun save(token: String) {
        require(aiCredentialPattern.matches(token))
        vault.save(token.toByteArray(Charsets.US_ASCII))
    }

    override suspend fun clear() = vault.clear()
}

internal class EncryptedAiFile(context: Context, name: String, private val keyAlias: String, private val maxPlainBytes: Int) {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, name))

    suspend fun read(): ByteArray? = withContext(Dispatchers.IO) {
        val input = try { file.openRead() } catch (_: FileNotFoundException) { return@withContext null }
        DataInputStream(input).use { data ->
            check(data.readUnsignedByte() == FORMAT)
            val iv = ByteArray(12).also(data::readFully)
            val encrypted = ByteArrayOutputStream()
            val buffer = ByteArray(1_024)
            while (true) {
                val count = data.read(buffer)
                if (count == -1) break
                check(encrypted.size() + count <= maxPlainBytes + 16)
                encrypted.write(buffer, 0, count)
            }
            val key = loadKeystore().getKey(keyAlias, null) as? SecretKey ?: error("Credential key unavailable")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.doFinal(encrypted.toByteArray())
        }
    }

    suspend fun save(payload: ByteArray) = withContext(Dispatchers.IO) {
        require(payload.size <= maxPlainBytes)
        val key = loadKeystore().getKey(keyAlias, null) as? SecretKey ?: generateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        val encoded = cipher.doFinal(payload)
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

    suspend fun clear() = withContext(Dispatchers.IO) {
        file.delete()
    }

    private fun loadKeystore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generateKey(): SecretKey = KeyGenerator
        .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        .apply {
            init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }
        .generateKey()

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT = 1
    }
}
