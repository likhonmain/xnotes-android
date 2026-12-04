package com.xnotes.custom.pdfinsert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.xnotes.platform.ImageDecoder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Converts one or more picked images (PNG, JPEG, WebP, HEIC, SVG) into a crisp PDF where each
 * image fills its own whole page edge-to-edge at its natural EXIF-oriented aspect ratio, ready to
 * be joined directly onto any `.pdf` or `.xnote` via `PdfJoin.append`.
 */
object ImagePagePdfBuilder {

    /** Cap decoded raster dimensions so 50MP photos stay crisp (~300 DPI on A4) without OOM. */
    private const val MAX_RASTER_DIM = 3200
    private const val JPEG_EMBED_QUALITY = 0.92f
    private const val SCRATCH_MEM_BYTES = 24L * 1024L * 1024L
    private const val WRITE_BUFFER = 1 shl 16

    /**
     * Builds a temporary PDF in [workDir] containing one full-bleed page per readable image in
     * [imageUris], matching [refWidthPts] in width. Returns the written PDF file, or `null` if
     * cancelled or if no image could be decoded. Call on `Dispatchers.IO`.
     */
    fun buildPdfFromImages(
        context: Context,
        imageUris: List<Uri>,
        refWidthPts: Float,
        workDir: File,
        isCancelled: () -> Boolean = { false },
    ): File? {
        if (imageUris.isEmpty()) return null
        val appContext = context.applicationContext
        PDFBoxResourceLoader.init(appContext)
        val outFile = runCatching { File.createTempFile("imgpages", ".pdf", workDir) }.getOrNull() ?: return null
        val stagedFiles = ArrayList<File>(imageUris.size)
        var addedPages = 0
        val mem = MemoryUsageSetting.setupMixed(SCRATCH_MEM_BYTES).setTempDir(appContext.cacheDir)
        val ok = runCatching {
            PDDocument(mem).use { pdDoc ->
                for (uri in imageUris) {
                    if (isCancelled()) return@use
                    val staged = File.createTempFile("imgsrc", ".tmp", workDir)
                    stagedFiles += staged
                    val copied = appContext.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(staged).use { output -> input.copyTo(output, 64 * 1024) }
                        true
                    } ?: false
                    if (!copied || staged.length() <= 0L) continue

                    val size = ImageDecoder.probeFile(staged.path) ?: continue
                    if (size.width <= 0 || size.height <= 0) continue
                    val turn = ImageDecoder.exifTurn(staged.path)
                    val (orientedW, orientedH) = if (turn % 180 != 0) {
                        size.height to size.width
                    } else {
                        size.width to size.height
                    }
                    val (pageW, pageH) = PageInsertMath.computeImagePagePoints(orientedW, orientedH, refWidthPts)
                    val pdImage = createPdImage(pdDoc, staged, size.width, size.height, turn) ?: continue

                    val page = PDPage(PDRectangle(pageW, pageH))
                    pdDoc.addPage(page)
                    PDPageContentStream(pdDoc, page).use { cs ->
                        cs.drawImage(pdImage, 0f, 0f, pageW, pageH)
                    }
                    addedPages++
                }
                if (addedPages > 0 && !isCancelled()) {
                    FileOutputStream(outFile).use { fos ->
                        pdDoc.save(BufferedOutputStream(fos, WRITE_BUFFER))
                    }
                }
            }
        }.isSuccess

        for (tmp in stagedFiles) runCatching { tmp.delete() }
        if (!ok || addedPages == 0 || isCancelled() || !outFile.exists() || outFile.length() <= 0L) {
            runCatching { outFile.delete() }
            return null
        }
        return outFile
    }

    private fun createPdImage(
        pdDoc: PDDocument,
        file: File,
        rawW: Int,
        rawH: Int,
        exifTurn: Int,
    ): PDImageXObject? {
        // Lossless pass-through for upright JPEGs within size cap (fast, zero re-compression).
        if (exifTurn == 0 && rawW <= MAX_RASTER_DIM && rawH <= MAX_RASTER_DIM && isJpegFile(file)) {
            val direct = runCatching { JPEGFactory.createFromByteArray(pdDoc, file.readBytes()) }.getOrNull()
            if (direct != null) return direct
        }
        val decoded = ImageDecoder.decodeSampledFile(file.path, MAX_RASTER_DIM, MAX_RASTER_DIM) ?: return null
        val upright = if (exifTurn != 0) {
            val m = Matrix().apply { postRotate(exifTurn.toFloat()) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }
        return try {
            if (upright.hasAlpha()) {
                LosslessFactory.createFromImage(pdDoc, upright)
            } else {
                JPEGFactory.createFromImage(pdDoc, upright, JPEG_EMBED_QUALITY)
            }
        } finally {
            if (!upright.isRecycled) upright.recycle()
        }
    }

    private fun isJpegFile(file: File): Boolean = runCatching {
        file.inputStream().use { s ->
            val b0 = s.read()
            val b1 = s.read()
            b0 == 0xFF && b1 == 0xD8
        }
    }.getOrDefault(false)
}
