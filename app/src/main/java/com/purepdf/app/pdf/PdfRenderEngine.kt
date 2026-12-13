package com.purepdf.app.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.util.LruCache
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * High-performance on-device PDF page renderer backed by Android's native PdfRenderer
 * with an LRU Bitmap cache and automatic PDFBox decryption fallback for password-protected files.
 */
class PdfRenderEngine(private val context: Context) {

    private val renderMutex = Mutex()
    private val decryptedCacheDir = File(context.cacheDir, "decrypted_render").apply { mkdirs() }

    private val maxCacheKb = (Runtime.getRuntime().maxMemory() / 1024L / 6L).toInt().coerceAtLeast(16 * 1024)
    private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun invalidateFile(filePath: String) {
        val snapshot = bitmapCache.snapshot()
        snapshot.keys.filter { it.startsWith(filePath) }.forEach { bitmapCache.remove(it) }
    }

    fun clearAll() {
        bitmapCache.evictAll()
        decryptedCacheDir.listFiles()?.forEach { it.delete() }
    }

    suspend fun getPageCount(file: File, password: String = ""): Int = withContext(Dispatchers.IO) {
        val renderFile = resolveRenderableFile(file, password)
        renderMutex.withLock {
            ParcelFileDescriptor.open(renderFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        }
    }

    suspend fun renderPage(
        file: File,
        pageIndex: Int,
        targetWidthPx: Int = 1080,
        password: String = ""
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        val cacheKey = "${file.absolutePath}|${file.lastModified()}|$pageIndex|$targetWidthPx"
        bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }

        val renderFile = try {
            resolveRenderableFile(file, password)
        } catch (_: Exception) {
            return@withContext null
        }

        renderMutex.withLock {
            bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return@withLock it }
            try {
                ParcelFileDescriptor.open(renderFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withLock null
                        renderer.openPage(pageIndex).use { page ->
                            val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
                            val width = targetWidthPx.coerceIn(120, 2400)
                            val height = (page.height * scale).toInt().coerceIn(120, 3600)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmapCache.put(cacheKey, bitmap)
                            bitmap
                        }
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun renderThumbnail(
        file: File,
        pageIndex: Int = 0,
        widthPx: Int = 280,
        password: String = ""
    ): Bitmap? = renderPage(file, pageIndex, targetWidthPx = widthPx, password = password)

    private fun resolveRenderableFile(file: File, password: String): File {
        if (password.isEmpty()) return file
        val outFile = File(decryptedCacheDir, "${file.name.hashCode()}_${file.lastModified()}.pdf")
        if (outFile.exists() && outFile.length() > 0) return outFile
        PDDocument.load(file, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(outFile)
        }
        return outFile
    }

    fun printPdf(activityContext: Context, file: File, jobName: String) {
        val printManager = activityContext.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                try {
                    if (destination == null) {
                        callback?.onWriteFailed("No print destination")
                        return
                    }
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }
}
