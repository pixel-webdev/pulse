package com.pixelwebdev.pulse.data.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.pixelwebdev.pulse.domain.LogDestination
import java.io.File

data class LogWriteResult(
    val shareFile: File,
    val permissionLost: Boolean,
)

/**
 * Copies a CSV into app storage or a folder the user picked.
 * Does not take a wake lock. The database is left unchanged.
 */
class LogFileWriter(context: Context) {
    private val appContext = context.applicationContext

    fun hasWritePermission(uri: Uri): Boolean =
        appContext.contentResolver.persistedUriPermissions.any { permission ->
            permission.uri == uri && permission.isWritePermission
        }

    fun write(fileName: String, csv: String, destination: LogDestination, treeUri: String?): LogWriteResult {
        if (destination == LogDestination.FOLDER && !treeUri.isNullOrBlank()) {
            val uri = Uri.parse(treeUri)
            if (!hasWritePermission(uri)) {
                return LogWriteResult(writeApp(fileName, csv), permissionLost = true)
            }
            try {
                writeTree(uri, fileName, csv)
                return LogWriteResult(writeCache(fileName, csv), permissionLost = false)
            } catch (_: SecurityException) {
                return LogWriteResult(writeApp(fileName, csv), permissionLost = true)
            }
        }
        return LogWriteResult(writeApp(fileName, csv), permissionLost = false)
    }

    private fun writeApp(fileName: String, csv: String): File {
        val dir = File(appContext.filesDir, "logs").apply { mkdirs() }
        return File(dir, fileName).apply { writeText(csv) }
    }

    private fun writeCache(fileName: String, csv: String): File {
        val dir = File(appContext.cacheDir, "exports").apply { mkdirs() }
        return File(dir, fileName).apply { writeText(csv) }
    }

    private fun writeTree(treeUri: Uri, fileName: String, csv: String) {
        val resolver = appContext.contentResolver
        val existing = findChild(treeUri, fileName)
        val target = existing ?: DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            ),
            "text/csv",
            fileName,
        ) ?: error("Could not create $fileName")
        resolver.openOutputStream(target, "wt")?.use { stream ->
            stream.write(csv.toByteArray(Charsets.UTF_8))
        } ?: error("Could not open $fileName")
    }

    private fun findChild(treeUri: Uri, fileName: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        appContext.contentResolver.query(children, projection, null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (idColumn < 0 || nameColumn < 0) return null
            while (cursor.moveToNext()) {
                if (cursor.getString(nameColumn) == fileName) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idColumn))
                }
            }
        }
        return null
    }
}
