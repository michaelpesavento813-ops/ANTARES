package com.antares.prototype

import android.app.Activity
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/** Test-only root. Android Files grants access to this synthetic document. */
class AcceptanceDocuments : DocumentsProvider() {
    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor =
        cursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES), mapOf(
            Root.COLUMN_ROOT_ID to DIRECTORY,
            Root.COLUMN_DOCUMENT_ID to DIRECTORY,
            Root.COLUMN_TITLE to ROOT_TITLE,
            Root.COLUMN_FLAGS to Root.FLAG_LOCAL_ONLY,
            Root.COLUMN_MIME_TYPES to PNG_MIME
        ))

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val properties = when (documentId) {
            DIRECTORY -> mapOf(Document.COLUMN_DOCUMENT_ID to DIRECTORY, Document.COLUMN_DISPLAY_NAME to ROOT_TITLE,
                Document.COLUMN_MIME_TYPE to Document.MIME_TYPE_DIR, Document.COLUMN_FLAGS to 0)
            FILENAME -> mapOf(Document.COLUMN_DOCUMENT_ID to FILENAME, Document.COLUMN_DISPLAY_NAME to FILENAME,
                Document.COLUMN_MIME_TYPE to PNG_MIME, Document.COLUMN_FLAGS to 0)
            else -> throw FileNotFoundException(documentId)
        }
        return cursor(projection ?: arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS), properties)
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        if (parentDocumentId != DIRECTORY) throw FileNotFoundException(parentDocumentId)
        return queryDocument(FILENAME, projection)
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (documentId != FILENAME || mode != "r") throw FileNotFoundException(documentId)
        val file = File(requireNotNull(context).cacheDir, FILENAME)
        val image = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(Color.rgb(30, 75, 105))
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { image.recycle() }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun cursor(columns: Array<out String>, values: Map<String, Any>): Cursor =
        MatrixCursor(columns).apply { addRow(columns.map { values[it] }) }

    companion object {
        const val ROOT_TITLE = "ANTARES test images"
        const val FILENAME = "antares-first.png"
        fun photoUri() = DocumentsContract.buildDocumentUri("com.antares.prototype.test.acceptance.documents", FILENAME)
        private const val DIRECTORY = "synthetic"
        private const val PNG_MIME = "image/png"
    }
}


/** Exercises the platform activity-result and persistable-grant contract with a known document. */
class AcceptancePhotoPicker : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        check(intent.action == Intent.ACTION_OPEN_DOCUMENT && intent.type == "image/*")
        setResult(RESULT_OK, Intent().setData(AcceptanceDocuments.photoUri())
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        finish()
    }
}
