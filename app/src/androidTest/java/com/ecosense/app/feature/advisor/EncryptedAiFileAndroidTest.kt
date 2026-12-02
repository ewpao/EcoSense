package com.ecosense.app.feature.advisor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EncryptedAiFileAndroidTest {
    @Test
    fun testPayloadIsEncryptedInNoBackupStorageAndCanBeCleared(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alias = "ecosense-byok-test-${UUID.randomUUID()}"
        val name = "$alias.v1"
        val vault = EncryptedAiFile(context, name, alias, maxPlainBytes = 4_096)
        val testKey = "example-secret-for-device-verification"
        try {
            assertNull(vault.read())
            vault.save(testKey.toByteArray())
            assertArrayEquals(testKey.toByteArray(), vault.read())
            assertFalse(File(context.noBackupFilesDir, name).readBytes().toString(Charsets.ISO_8859_1).contains(testKey))
            vault.clear()
            assertNull(vault.read())
        } finally {
            vault.clear()
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
    }
}
