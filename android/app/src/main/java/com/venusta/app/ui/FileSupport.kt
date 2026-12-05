package com.venusta.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.venusta.app.data.EntryAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64
import java.util.UUID

const val MAX_ATTACHMENT_BYTES = 5L * 1024L * 1024L
const val MAX_ATTACHMENTS_PER_ENTRY = 3

suspend fun readAttachment(context: Context, uri: Uri): Result<EntryAttachment> = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val metadata = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) null else {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                (if (nameIndex >= 0) cursor.getString(nameIndex) else null) to
                    (if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null)
            }
        }
        val name = metadata?.first?.take(180)?.ifBlank { null } ?: "attachment-${UUID.randomUUID()}"
        metadata?.second?.let { require(it <= MAX_ATTACHMENT_BYTES) { "$name is larger than 5 MB" } }
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                require(total <= MAX_ATTACHMENT_BYTES) { "$name is larger than 5 MB" }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        } ?: error("Could not read $name")
        EntryAttachment(
            UUID.randomUUID().toString(), name, resolver.getType(uri) ?: "application/octet-stream",
            bytes.size.toLong(), Base64.getEncoder().encodeToString(bytes)
        )
    }
}

fun openAttachment(context: Context, attachment: EntryAttachment): Result<Unit> = runCatching {
    val safeName = attachment.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "attachment" }
    val directory = File(context.cacheDir, "shared_attachments").apply { mkdirs() }
    val file = File(directory, "${attachment.id}-$safeName")
    if (!file.exists() || file.length() != attachment.sizeBytes) {
        file.writeBytes(Base64.getDecoder().decode(attachment.base64Data))
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, attachment.mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Open attachment"))
}

fun shareCsv(context: Context, fileName: String, csv: String): Result<Unit> = runCatching {
    val directory = File(context.cacheDir, "report_exports").apply { mkdirs() }
    val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val file = File(directory, safeName).apply { writeText(csv, Charsets.UTF_8) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Export report CSV"))
}

fun backupFileName(): String = "venusta-backup-${java.time.LocalDate.now()}.venustabackup"

/** Writes an encrypted backup to a file the user picked with the system's save dialog. */
fun saveBackup(context: Context, uri: Uri, backupJson: String): Result<Unit> = runCatching {
    val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("Venusta could not open that file")
    output.use { it.write(backupJson.toByteArray(Charsets.UTF_8)) }
}

fun shareBackup(context: Context, backupJson: String): Result<Unit> = runCatching {
    val directory = File(context.cacheDir, "report_exports").apply { mkdirs() }
    val file = File(directory, backupFileName()).apply { writeText(backupJson, Charsets.UTF_8) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Save encrypted Venusta backup"))
}

fun readBackup(context: Context, uri: Uri): Result<String> = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_BACKUP_BYTES) { "Backup is larger than 64 MB" }
            output.write(buffer, 0, read)
        }
        output.toString(Charsets.UTF_8.name())
    } ?: error("Could not open the backup")
}

private const val MAX_BACKUP_BYTES = 64 * 1024 * 1024

private const val SENSITIVE_CACHE_MAX_AGE_MILLIS = 15 * 60 * 1_000L
private val SENSITIVE_CACHE_DIRECTORIES = listOf(
    "shared_attachments",
    "report_exports",
    "invoice_captures",
    "invoice_ai"
)

/** Deletes only expired decrypted/exported files created by Venusta sharing flows. */
fun cleanupSensitiveCaches(context: Context, nowMillis: Long = System.currentTimeMillis()): Int {
    var deleted = 0
    SENSITIVE_CACHE_DIRECTORIES.forEach { directoryName ->
        val directory = File(context.cacheDir, directoryName)
        directory.listFiles()?.forEach { file ->
            if (file.isFile && nowMillis - file.lastModified() >= SENSITIVE_CACHE_MAX_AGE_MILLIS && file.delete()) deleted++
        }
        if (directory.isDirectory && directory.listFiles().isNullOrEmpty()) directory.delete()
    }
    return deleted
}
