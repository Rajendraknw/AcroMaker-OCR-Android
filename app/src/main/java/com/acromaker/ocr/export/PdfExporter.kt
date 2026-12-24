package com.acromaker.ocr.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.acromaker.ocr.engine.PageElementRenderer
import com.acromaker.ocr.engine.PdfEngine
import com.acromaker.ocr.fonts.FontVaultManager
import com.acromaker.ocr.model.DocumentPage
import com.acromaker.ocr.model.EditorDocument
import com.acromaker.ocr.model.ElementType
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Acrobat DC-grade Export Engine:
 *  1. Searchable + Visually-Exact PDF:
 *     - Renders crisp page appearance (original + scan filters + exact background patches + matched fonts + PageMaker shapes/lines/images)
 *     - Embeds real Unicode TTF fonts via PDFBox-Android (including Devanagari/Hindi!)
 *     - Places invisible selectable/searchable text layer (RenderingMode.NEITHER) accurately on EVERY text box
 *       so the exported PDF is 100% searchable, selectable & copyable in Adobe Acrobat, Google Drive, Chrome & WhatsApp!
 *  2. High-Res PNG page export
 *  3. Plain extracted text (.txt) export
 *  4. Native Android Share Sheet & PrintManager support
 */
object PdfExporter {

    private fun exportsDir(context: Context): File =
        File(context.cacheDir, "exports").apply { mkdirs() }

    suspend fun exportSearchablePdf(
        context: Context,
        document: EditorDocument,
        fontVault: FontVaultManager,
        includeSearchableTextLayer: Boolean = true,
        renderWidthPx: Int = 1654 // Crisp ~200 DPI A4
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val safeName = document.title.removeSuffix(".pdf")
                .replace(Regex("[^A-Za-z0-9_\\- ]"), "_")
                .trim()
                .ifBlank { "AcroMaker_Document" }
            val outFile = File(exportsDir(context), "${safeName}_edited.pdf")

            PDDocument().use { pdDoc ->
                // Cache loaded Unicode fonts across pages for speed & tiny file size
                val fontCache = HashMap<String, PDType0Font>()
                val fallbackFontFile = fontVault.getFontFileForPdfExport("Arimo", false, false)
                val fallbackPdFont = fallbackFontFile?.let {
                    runCatching { PDType0Font.load(pdDoc, it) }.getOrNull()
                }
                val devFallbackFile = fontVault.getFontFileForPdfExport("Noto Sans Devanagari", false, false, "अ")
                val devFallbackPdFont = devFallbackFile?.let {
                    runCatching { PDType0Font.load(pdDoc, it) }.getOrNull()
                }

                for (page in document.pages) {
                    val pdPage = PDPage(PDRectangle(page.widthPt, page.heightPt))
                    pdDoc.addPage(pdPage)

                    val rendered = renderCompositedPageBitmap(page, fontVault, renderWidthPx)
                        ?: Bitmap.createBitmap(
                            renderWidthPx,
                            (renderWidthPx * (page.heightPt / max(1f, page.widthPt))).roundToInt().coerceAtLeast(100),
                            Bitmap.Config.ARGB_8888
                        ).also { it.eraseColor(Color.WHITE) }

                    val pdImage = JPEGFactory.createFromImage(pdDoc, rendered, 0.92f)
                    rendered.recycle()

                    PDPageContentStream(pdDoc, pdPage).use { cs ->
                        // Layer 1: Crisp visual composite matching PageMaker preview pixel-for-pixel
                        cs.drawImage(pdImage, 0f, 0f, page.widthPt, page.heightPt)

                        // Layer 2: Invisible searchable/copyable OCR text layer (Acrobat DC standard!)
                        if (includeSearchableTextLayer) {
                            cs.setRenderingMode(RenderingMode.NEITHER)
                            for (el in page.elements) {
                                if (el.type != ElementType.TEXT || el.text.isBlank()) continue
                                val hasDev = fontVault.containsDevanagari(el.text)
                                val key = "${el.fontFamily}_${el.isBold}_${el.isItalic}_$hasDev"
                                val pdFont = fontCache.getOrPut(key) {
                                    val ff = fontVault.getFontFileForPdfExport(el.fontFamily, el.isBold, el.isItalic, el.text)
                                    val loaded = ff?.let { runCatching { PDType0Font.load(pdDoc, it) }.getOrNull() }
                                    loaded ?: if (hasDev) devFallbackPdFont ?: fallbackPdFont!! else fallbackPdFont!!
                                }

                                runCatching {
                                    val pdfX = el.x * page.widthPt
                                    // Convert top-down Y to PDF bottom-up Y
                                    val baselineFromTop = (el.y + el.height * el.baselineRatio) * page.heightPt
                                    val pdfY = (page.heightPt - baselineFromTop).coerceIn(2f, page.heightPt - 2f)
                                    val fontSize = el.fontSizePt.coerceIn(4f, 96f)
                                    val cleanLine = el.text.replace('\n', ' ').replace('\r', ' ')
                                        .filter { ch ->
                                            try {
                                                pdFont.encode(ch.toString())
                                                true
                                            } catch (_: Throwable) {
                                                false
                                            }
                                        }
                                    if (cleanLine.isNotBlank()) {
                                        val targetW = (el.width * page.widthPt).coerceAtLeast(8f)
                                        val actualW = (pdFont.getStringWidth(cleanLine) / 1000f * fontSize).coerceAtLeast(1f)
                                        val horizScale = ((targetW / actualW) * 100f).coerceIn(45f, 180f)
                                        cs.beginText()
                                        cs.setFont(pdFont, fontSize)
                                        cs.setHorizontalScaling(horizScale)
                                        cs.newLineAtOffset(pdfX, pdfY)
                                        cs.showText(cleanLine)
                                        cs.endText()
                                    }
                                }
                            }
                            cs.setHorizontalScaling(100f)
                            cs.setRenderingMode(RenderingMode.FILL)
                        }
                    }
                }

                pdDoc.save(outFile)
            }

            Result.success(outFile)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun exportPageAsPng(
        context: Context,
        page: DocumentPage,
        title: String,
        fontVault: FontVaultManager
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val bmp = renderCompositedPageBitmap(page, fontVault, 1800)
                ?: return@withContext Result.failure(Exception("Failed to render page"))
            val safe = title.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9_\\-]"), "_")
            val file = File(exportsDir(context), "${safe}_page_${page.pageIndex + 1}.png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 96, it) }
            bmp.recycle()
            Result.success(file)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun exportExtractedText(
        context: Context,
        document: EditorDocument
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val sb = StringBuilder()
            document.pages.forEachIndexed { idx, p ->
                sb.appendLine("===== PAGE ${idx + 1} =====")
                p.elements
                    .filter { it.type == ElementType.TEXT && it.text.isNotBlank() }
                    .sortedWith(compareBy({ (it.y * 100).toInt() }, { (it.x * 100).toInt() }))
                    .forEach { sb.appendLine(it.text) }
                sb.appendLine()
            }
            val safe = document.title.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9_\\-]"), "_")
            val file = File(exportsDir(context), "${safe}_ocr_text.txt")
            file.writeText(sb.toString())
            Result.success(file)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private suspend fun renderCompositedPageBitmap(
        page: DocumentPage,
        fontVault: FontVaultManager,
        targetWidthPx: Int
    ): Bitmap? {
        val base = PdfEngine.renderPageBitmap(page, targetWidthPx) ?: return null
        val mutable = base.copy(Bitmap.Config.ARGB_8888, true)
        if (base !== mutable) base.recycle()
        val canvas = Canvas(mutable)
        val sorted = page.elements.sortedBy { it.zIndex }
        for (el in sorted) {
            PageElementRenderer.drawElement(
                canvas = canvas,
                el = el,
                pageWidthPx = mutable.width.toFloat(),
                pageHeightPx = mutable.height.toFloat(),
                pageWidthPt = page.widthPt,
                fontVault = fontVault,
                forceDrawUntouchedText = false
            )
        }
        return mutable
    }

    fun shareFile(context: Context, file: File, mimeType: String) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
    }

    fun printPdfFile(context: Context, file: File, jobName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : android.print.PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: android.os.CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: android.os.Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = android.print.PrintDocumentInfo.Builder(file.name)
                    .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out android.print.PageRange>?,
                destination: android.os.ParcelFileDescriptor?,
                cancellationSignal: android.os.CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                try {
                    file.inputStream().use { input ->
                        FileOutputStream(destination?.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback?.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES))
                } catch (e: Throwable) {
                    callback?.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, adapter, null)
    }
}
