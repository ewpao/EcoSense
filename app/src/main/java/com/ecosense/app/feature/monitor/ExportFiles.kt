package com.ecosense.app.feature.monitor

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.ecosense.app.core.data.exchange.ExportFormat
import java.io.File
import java.io.OutputStream

internal enum class ExportSubject { MONITORING, RECORD_REPORT, EXPERIMENT }

internal sealed interface ExportDestination {
    data class Save(val open: () -> OutputStream) : ExportDestination
    data class Share(val deliver: (File) -> Unit) : ExportDestination
}

internal fun exportDocumentIntent(format: ExportFormat, fileName: String) = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
    addCategory(Intent.CATEGORY_OPENABLE)
    type = format.mime
    putExtra(Intent.EXTRA_TITLE, fileName)
}

internal fun fileShareIntent(context: Context, format: ExportFormat, file: File, fileName: String): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file, fileName)
    return Intent.createChooser(exportSendIntent(format, uri), "分享 $fileName")
}

internal fun exportSendIntent(format: ExportFormat, uri: Uri) = Intent(Intent.ACTION_SEND).apply {
    type = format.mime
    putExtra(Intent.EXTRA_STREAM, uri)
    clipData = ClipData.newRawUri(null, uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
