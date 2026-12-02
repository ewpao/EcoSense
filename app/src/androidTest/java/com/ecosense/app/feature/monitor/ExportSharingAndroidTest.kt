package com.ecosense.app.feature.monitor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ecosense.app.core.data.exchange.ExportFormat
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExportSharingAndroidTest {
    @Suppress("DEPRECATION")
    @Test
    fun sharesReadableContentWithOnlyAReadGrant() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val authority = "${context.packageName}.fileprovider"
        val places = listOf(
            File(context.cacheDir, "exports") to ExportFormat.CSV,
            File(context.filesDir, "reports") to ExportFormat.PDF
        )
        for ((folder, format) in places) {
            folder.mkdirs()
            val file = File.createTempFile("instrumented-", ".${format.extension}", folder)
            try {
                file.writeText("样例 · ${format.label}")
                val name = format.fileName("教室实测")
                val chooser = fileShareIntent(context, format, file, name)
                assertEquals(Intent.ACTION_CHOOSER, chooser.action)
                val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
                val uri = requireNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                assertEquals(authority, uri.authority)
                assertEquals("content", uri.scheme)
                assertEquals(uri, send.clipData!!.getItemAt(0).uri)
                assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                assertEquals(format.mime, send.type)
                assertEquals(file.readText(), context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() })
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
                    assertTrue(it.moveToFirst())
                    assertEquals(name, it.getString(0))
                }
            } finally {
                file.delete()
            }
        }
        val privateFile = File.createTempFile("private-", ".txt", context.cacheDir)
        try {
            assertThrows(IllegalArgumentException::class.java) { FileProvider.getUriForFile(context, authority, privateFile) }
        } finally {
            privateFile.delete()
        }
    }
}
