package com.purepdf.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.purepdf.app.domain.model.PdfDocumentItem
import com.purepdf.app.domain.model.SavedSignature

class PurePdfDatabase(context: Context) : SQLiteOpenHelper(
    context,
    DB_NAME,
    null,
    DB_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE documents (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                file_path TEXT NOT NULL UNIQUE,
                size_bytes INTEGER NOT NULL,
                page_count INTEGER NOT NULL,
                is_encrypted INTEGER NOT NULL DEFAULT 0,
                is_starred INTEGER NOT NULL DEFAULT 0,
                folder TEXT NOT NULL DEFAULT 'General',
                created_at INTEGER NOT NULL,
                last_opened_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE signatures (
                id TEXT PRIMARY KEY,
                label TEXT NOT NULL,
                is_initials INTEGER NOT NULL DEFAULT 0,
                image_path TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here
    }

    fun upsertDocument(doc: PdfDocumentItem) {
        val values = ContentValues().apply {
            put("id", doc.id)
            put("name", doc.name)
            put("file_path", doc.filePath)
            put("size_bytes", doc.sizeBytes)
            put("page_count", doc.pageCount)
            put("is_encrypted", if (doc.isEncrypted) 1 else 0)
            put("is_starred", if (doc.isStarred) 1 else 0)
            put("folder", doc.folder)
            put("created_at", doc.createdAt)
            put("last_opened_at", doc.lastOpenedAt)
        }
        writableDatabase.insertWithOnConflict("documents", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllDocuments(): List<PdfDocumentItem> {
        val list = mutableListOf<PdfDocumentItem>()
        readableDatabase.query(
            "documents",
            null,
            null,
            null,
            null,
            null,
            "last_opened_at DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list += PdfDocumentItem(
                    id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    filePath = cursor.getString(cursor.getColumnIndexOrThrow("file_path")),
                    sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow("size_bytes")),
                    pageCount = cursor.getInt(cursor.getColumnIndexOrThrow("page_count")),
                    isEncrypted = cursor.getInt(cursor.getColumnIndexOrThrow("is_encrypted")) == 1,
                    isStarred = cursor.getInt(cursor.getColumnIndexOrThrow("is_starred")) == 1,
                    folder = cursor.getString(cursor.getColumnIndexOrThrow("folder")),
                    createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                    lastOpenedAt = cursor.getLong(cursor.getColumnIndexOrThrow("last_opened_at"))
                )
            }
        }
        return list
    }

    fun getDocumentById(id: String): PdfDocumentItem? {
        readableDatabase.query(
            "documents",
            null,
            "id = ?",
            arrayOf(id),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return PdfDocumentItem(
                    id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    filePath = cursor.getString(cursor.getColumnIndexOrThrow("file_path")),
                    sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow("size_bytes")),
                    pageCount = cursor.getInt(cursor.getColumnIndexOrThrow("page_count")),
                    isEncrypted = cursor.getInt(cursor.getColumnIndexOrThrow("is_encrypted")) == 1,
                    isStarred = cursor.getInt(cursor.getColumnIndexOrThrow("is_starred")) == 1,
                    folder = cursor.getString(cursor.getColumnIndexOrThrow("folder")),
                    createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                    lastOpenedAt = cursor.getLong(cursor.getColumnIndexOrThrow("last_opened_at"))
                )
            }
        }
        return null
    }

    fun deleteDocument(id: String) {
        writableDatabase.delete("documents", "id = ?", arrayOf(id))
    }

    fun updateStarred(id: String, starred: Boolean) {
        val values = ContentValues().apply { put("is_starred", if (starred) 1 else 0) }
        writableDatabase.update("documents", values, "id = ?", arrayOf(id))
    }

    fun updateLastOpened(id: String, timestamp: Long) {
        val values = ContentValues().apply { put("last_opened_at", timestamp) }
        writableDatabase.update("documents", values, "id = ?", arrayOf(id))
    }

    fun updateFolder(id: String, folder: String) {
        val values = ContentValues().apply { put("folder", folder) }
        writableDatabase.update("documents", values, "id = ?", arrayOf(id))
    }

    fun upsertSignature(sig: SavedSignature) {
        val values = ContentValues().apply {
            put("id", sig.id)
            put("label", sig.label)
            put("is_initials", if (sig.isInitials) 1 else 0)
            put("image_path", sig.imagePath)
            put("created_at", sig.createdAt)
        }
        writableDatabase.insertWithOnConflict("signatures", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllSignatures(): List<SavedSignature> {
        val list = mutableListOf<SavedSignature>()
        readableDatabase.query(
            "signatures",
            null,
            null,
            null,
            null,
            null,
            "created_at DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list += SavedSignature(
                    id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                    label = cursor.getString(cursor.getColumnIndexOrThrow("label")),
                    isInitials = cursor.getInt(cursor.getColumnIndexOrThrow("is_initials")) == 1,
                    imagePath = cursor.getString(cursor.getColumnIndexOrThrow("image_path")),
                    createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
                )
            }
        }
        return list
    }

    fun deleteSignature(id: String) {
        writableDatabase.delete("signatures", "id = ?", arrayOf(id))
    }

    companion object {
        private const val DB_NAME = "purepdf_vault.db"
        private const val DB_VERSION = 1
    }
}
