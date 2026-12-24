package com.acromaker.ocr.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.acromaker.ocr.fonts.FontVaultManager
import com.acromaker.ocr.model.DocumentPage
import com.acromaker.ocr.model.EditorDocument
import com.acromaker.ocr.model.ElementType
import com.acromaker.ocr.model.FitMode
import com.acromaker.ocr.model.PageElement
import com.acromaker.ocr.model.ScanFilter
import com.acromaker.ocr.model.TextAlignMode
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.font.PDTrueTypeFont
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Core PDF & Document Engine:
 *  - High-DPI native PdfRenderer rasterization for razor-sharp rendering on Poco F7
 *  - Born-digital PDF exact text/font/bounding-box extraction via PDFBox-Android
 *  - Automatic embedded TTF/OTF font extraction directly into FontVaultManager!
 *  - Camera/gallery image import & multi-page assembly
 *  - Built-in crisp English + Hindi sample PDF generator for instant first-launch testing
 */
object PdfEngine {

    private val docsDirName = "workspace_docs"

    fun workspaceDir(context: Context): File =
        File(context.filesDir, docsDirName).apply { mkdirs() }

    /**
     * Copies a user-picked PDF Uri into internal storage and parses all pages + extracts embedded fonts!
     */
    suspend fun openPdfFromUri(
        context: Context,
        uri: Uri,
        displayName: String,
        fontVault: FontVaultManager
    ): Result<EditorDocument> = withContext(Dispatchers.IO) {
        try {
            val dest = File(workspaceDir(context), "doc_${System.currentTimeMillis()}.pdf")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(Exception("Cannot read selected PDF"))

            openLocalPdfFile(dest, displayName.ifBlank { "Untitled.pdf" }, fontVault)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun openLocalPdfFile(
        pdfFile: File,
        title: String,
        fontVault: FontVaultManager
    ): Result<EditorDocument> = withContext(Dispatchers.IO) {
        try {
            val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            val pageCount = renderer.pageCount
            val pages = mutableListOf<DocumentPage>()
            for (i in 0 until pageCount) {
                val p = renderer.openPage(i)
                pages.add(
                    DocumentPage(
                        pageIndex = i,
                        widthPt = p.width.toFloat(),
                        heightPt = p.height.toFloat(),
                        sourceKind = "PDF",
                        sourcePath = pdfFile.absolutePath,
                        sourcePageIndex = i
                    )
                )
                p.close()
            }
            renderer.close()
            pfd.close()

            // Auto-extract embedded TTF/OTF fonts from PDF straight into FontVault!
            val extractedFamilies = runCatching { extractEmbeddedFonts(pdfFile, fontVault) }.getOrDefault(emptyList())

            Result.success(
                EditorDocument(
                    title = title,
                    pages = pages,
                    embeddedFontFamilies = extractedFamilies
                )
            )
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Imports a camera scan or gallery image as a clean editable A4-proportioned page!
     */
    suspend fun createDocumentFromImageUri(
        context: Context,
        uri: Uri,
        title: String = "Scanned Document"
    ): Result<EditorDocument> = withContext(Dispatchers.IO) {
        try {
            val dest = File(workspaceDir(context), "scan_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val raw = BitmapFactory.decodeStream(input)
                    ?: return@withContext Result.failure(Exception("Could not decode image"))
                val scaled = limitMaxDimension(raw, 2200)
                FileOutputStream(dest).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                val aspect = scaled.height.toFloat() / max(1f, scaled.width.toFloat())
                val widthPt = 595.28f
                val heightPt = (widthPt * aspect).coerceIn(300f, 1100f)
                val page = DocumentPage(
                    pageIndex = 0,
                    widthPt = widthPt,
                    heightPt = heightPt,
                    sourceKind = "IMAGE",
                    sourcePath = dest.absolutePath,
                    sourcePageIndex = 0
                )
                if (scaled !== raw) raw.recycle()
                Result.success(EditorDocument(title = title, pages = listOf(page)))
            } ?: Result.failure(Exception("Unable to open image stream"))
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun appendImagePage(
        context: Context,
        uri: Uri,
        pageIndex: Int
    ): Result<DocumentPage> = withContext(Dispatchers.IO) {
        try {
            val dest = File(workspaceDir(context), "scan_${System.currentTimeMillis()}_$pageIndex.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                val raw = BitmapFactory.decodeStream(input)
                    ?: return@withContext Result.failure(Exception("Invalid image"))
                val scaled = limitMaxDimension(raw, 2200)
                FileOutputStream(dest).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                val aspect = scaled.height.toFloat() / max(1f, scaled.width.toFloat())
                val widthPt = 595.28f
                val heightPt = (widthPt * aspect).coerceIn(300f, 1100f)
                if (scaled !== raw) raw.recycle()
                Result.success(
                    DocumentPage(
                        pageIndex = pageIndex,
                        widthPt = widthPt,
                        heightPt = heightPt,
                        sourceKind = "IMAGE",
                        sourcePath = dest.absolutePath
                    )
                )
            } ?: Result.failure(Exception("Unable to read image"))
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    fun createBlankPage(context: Context, pageIndex: Int): DocumentPage {
        val file = File(workspaceDir(context), "blank_${System.currentTimeMillis()}_$pageIndex.png")
        val bmp = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
        bmp.recycle()
        return DocumentPage(
            pageIndex = pageIndex,
            widthPt = 595.28f,
            heightPt = 841.89f,
            sourceKind = "BLANK",
            sourcePath = file.absolutePath
        )
    }

    /**
     * Renders any DocumentPage (PDF, IMAGE, or BLANK) at crisp high resolution with optional scan filter and rotation!
     */
    suspend fun renderPageBitmap(
        page: DocumentPage,
        targetWidthPx: Int = 1440
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val base: Bitmap = when (page.sourceKind) {
                "PDF" -> {
                    val file = File(page.sourcePath)
                    if (!file.exists()) return@withContext null
                    val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = PdfRenderer(pfd)
                    val safeIdx = page.sourcePageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                    val pdfPage = renderer.openPage(safeIdx)
                    val scale = targetWidthPx.toFloat() / max(1, pdfPage.width)
                    val outW = (pdfPage.width * scale).roundToInt().coerceIn(320, 2600)
                    val outH = (pdfPage.height * scale).roundToInt().coerceIn(320, 3600)
                    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    pdfPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pdfPage.close()
                    renderer.close()
                    pfd.close()
                    bmp
                }
                else -> {
                    val file = File(page.sourcePath)
                    if (!file.exists()) return@withContext null
                    val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext null
                    if (decoded.width > targetWidthPx) {
                        val h = (decoded.height * (targetWidthPx.toFloat() / decoded.width)).roundToInt()
                        Bitmap.createScaledBitmap(decoded, targetWidthPx, h, true)
                    } else decoded
                }
            }

            val rotated = if (page.rotationDeg % 360 != 0) {
                val m = Matrix().apply { postRotate(page.rotationDeg.toFloat()) }
                Bitmap.createBitmap(base, 0, 0, base.width, base.height, m, true)
            } else base

            if (page.scanFilter != ScanFilter.ORIGINAL) {
                OcrEngine.applyScanFilter(rotated, page.scanFilter)
            } else rotated
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Extracts ALL embedded TTF/OTF font files from a PDF directly into the app's FontVault!
     * This lets the user literally edit born-digital PDFs in their EXACT embedded font!
     */
    private fun extractEmbeddedFonts(pdfFile: File, fontVault: FontVaultManager): List<String> {
        val installed = mutableListOf<String>()
        PDDocument.load(pdfFile).use { doc ->
            for (page in doc.pages) {
                val res = page.resources ?: continue
                for (fontName in res.fontNames) {
                    runCatching {
                        val font = res.getFont(fontName) ?: return@runCatching
                        val desc = font.fontDescriptor ?: return@runCatching
                        val stream = desc.fontFile2 ?: desc.fontFile3 ?: return@runCatching
                        val bytes = stream.createInputStream().use { it.readBytes() }
                        val saved = fontVault.registerEmbeddedPdfFont(font.name ?: fontName.name, bytes)
                        if (saved != null && !installed.contains(saved.familyName)) {
                            installed.add(saved.familyName)
                        }
                    }
                }
            }
        }
        return installed
    }

    /**
     * Extracts REAL born-digital PDF text runs with exact coordinates, real font names,
     * font sizes, bold/italic/serif/mono flags, AND samples exact ink/paper colors from the rendered bitmap!
     */
    suspend fun extractNativePdfTextElements(
        page: DocumentPage,
        renderedBitmap: Bitmap,
        fontVault: FontVaultManager
    ): List<PageElement> = withContext(Dispatchers.IO) {
        if (page.sourceKind != "PDF") return@withContext emptyList()
        val file = File(page.sourcePath)
        if (!file.exists()) return@withContext emptyList()

        try {
            PDDocument.load(file).use { doc ->
                val idx = page.sourcePageIndex.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0))
                val pdPage = doc.getPage(idx)
                val pageW = pdPage.mediaBox.width.coerceAtLeast(1f)
                val pageH = pdPage.mediaBox.height.coerceAtLeast(1f)

                val lines = mutableListOf<ExtractedLine>()
                val stripper = object : PDFTextStripper() {
                    override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                        if (text.isBlank() || textPositions.isEmpty()) return
                        // Split wide horizontal gaps (columns/tables!) into separate independent editable frames
                        // so editing a left table cell NEVER touches the right table cell!
                        val groups = mutableListOf<MutableList<TextPosition>>()
                        var current = mutableListOf<TextPosition>()
                        for (tp in textPositions) {
                            if (current.isEmpty()) {
                                current.add(tp)
                            } else {
                                val prev = current.last()
                                val gap = tp.xDirAdj - (prev.xDirAdj + prev.widthDirAdj)
                                val spaceThresh = max(prev.fontSizeInPt * 1.65f, 14f)
                                if (gap > spaceThresh) {
                                    groups.add(current)
                                    current = mutableListOf(tp)
                                } else {
                                    current.add(tp)
                                }
                            }
                        }
                        if (current.isNotEmpty()) groups.add(current)

                        for (g in groups) {
                            val str = g.joinToString("") { it.unicode }.trim()
                            if (str.isEmpty()) continue
                            val minX = g.minOf { it.xDirAdj }
                            val maxX = g.maxOf { it.xDirAdj + it.widthDirAdj }
                            val avgSizePt = g.map { it.fontSizeInPt }.average().toFloat().coerceIn(5f, 96f)
                            val baselineY = g.map { it.yDirAdj }.average().toFloat()
                            val topY = (baselineY - avgSizePt * 0.90f).coerceAtLeast(0f)
                            val botY = (baselineY + avgSizePt * 0.28f).coerceAtMost(pageH)

                            val dominantFont = g.groupingBy { it.font }.eachCount().maxByOrNull { it.value }?.key
                            val rawFontName = dominantFont?.name ?: "Helvetica"
                            val fDesc = dominantFont?.fontDescriptor
                            val isBoldHint = (fDesc?.isForceBold == true) || ((fDesc?.fontWeight ?: 400f) >= 600f)
                            val isItalicHint = (fDesc?.isItalic == true) || (abs(fDesc?.italicAngle ?: 0f) > 2f)
                            val isSerifHint = (fDesc?.isSerif == true)
                            val isMonoHint = (fDesc?.isFixedPitch == true)

                            lines.add(
                                ExtractedLine(
                                    text = str,
                                    normX = (minX / pageW).coerceIn(0f, 0.99f),
                                    normY = (topY / pageH).coerceIn(0f, 0.99f),
                                    normW = ((maxX - minX) / pageW).coerceIn(0.015f, 1f),
                                    normH = ((botY - topY) / pageH).coerceIn(0.010f, 1f),
                                    sizePt = avgSizePt,
                                    rawFontName = rawFontName,
                                    boldHint = isBoldHint,
                                    italicHint = isItalicHint,
                                    serifHint = isSerifHint,
                                    monoHint = isMonoHint
                                )
                            )
                        }
                    }
                }
                stripper.startPage = idx + 1
                stripper.endPage = idx + 1
                stripper.sortByPosition = true
                stripper.getText(doc)

                val bw = renderedBitmap.width
                val bh = renderedBitmap.height

                lines.mapIndexed { i, line ->
                    val rect = Rect(
                        (line.normX * bw).roundToInt().coerceIn(0, bw - 1),
                        (line.normY * bh).roundToInt().coerceIn(0, bh - 1),
                        ((line.normX + line.normW) * bw).roundToInt().coerceIn(1, bw),
                        ((line.normY + line.normH) * bh).roundToInt().coerceIn(1, bh)
                    )
                    val bgColor = VisualFontDetector.sampleBackgroundColor(renderedBitmap, rect.left, rect.top, rect.right, rect.bottom)
                    val fgColor = VisualFontDetector.sampleForegroundColor(renderedBitmap, rect.left, rect.top, rect.right, rect.bottom, bgColor)

                    val fontMatch = fontVault.matchPdfFontName(
                        rawPdfFontName = line.rawFontName,
                        sampleText = line.text,
                        isBoldHint = line.boldHint,
                        isItalicHint = line.italicHint,
                        isSerifHint = line.serifHint,
                        isMonoHint = line.monoHint
                    )

                    PageElement(
                        type = ElementType.TEXT,
                        x = line.normX,
                        y = line.normY,
                        width = line.normW.coerceAtMost(1f - line.normX),
                        height = line.normH.coerceAtMost(1f - line.normY),
                        zIndex = i + 1,
                        text = line.text,
                        originalText = line.text,
                        fontFamily = fontMatch.fontFamily,
                        detectedFontLabel = "${fontMatch.reason} (${(line.sizePt * 2).roundToInt() / 2f}pt)",
                        fontMatchConfidence = fontMatch.confidence,
                        fontSizePt = (line.sizePt * 2f).roundToInt() / 2f,
                        lineHeightMult = 1.12f,
                        isBold = fontMatch.isBold,
                        isItalic = fontMatch.isItalic,
                        textAlign = TextAlignMode.LEFT,
                        fitMode = FitMode.AUTO_SCALE_X,
                        textColor = fgColor,
                        baselineRatio = 0.80f,
                        patchEnabled = true,
                        patchColor = bgColor,
                        patchPaddingNorm = 0.002f,
                        fromEmbeddedPdf = true,
                        originalPdfFontName = line.rawFontName
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Generates a realistic, sharp English + Hindi sample PDF on first launch so the user can
     * immediately experience Acrobat OCR + exact font detection + PageMaker zero-shift editing!
     */
    suspend fun generateSampleDemoDocument(
        context: Context,
        fontVault: FontVaultManager
    ): EditorDocument = withContext(Dispatchers.IO) {
        val file = File(workspaceDir(context), "AcroMaker_Demo_Invoice.pdf")
        val pdfDoc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = pdfDoc.startPage(pageInfo)
        val c = page.canvas

        // Clean paper background
        c.drawColor(Color.WHITE)

        // Header banner
        val bannerPaint = Paint().apply { color = Color.rgb(22, 34, 56) }
        c.drawRect(0f, 0f, 595f, 118f, bannerPaint)

        // Crimson accent bar
        c.drawRect(0f, 118f, 595f, 124f, Paint().apply { color = Color.rgb(217, 38, 46) })

        val boldSans = fontVault.getTypeface("Arimo", isBold = true)
        val regSans = fontVault.getTypeface("Arimo", isBold = false)
        val boldSerif = fontVault.getTypeface("Tinos", isBold = true)
        val regSerif = fontVault.getTypeface("Tinos", isBold = false)
        val italicSerif = fontVault.getTypeface("Tinos", isItalic = true)
        val mono = fontVault.getTypeface("Cousine", isBold = false)
        val devBold = fontVault.getTypeface("Noto Sans Devanagari", isBold = true)
        val devReg = fontVault.getTypeface("Noto Sans Devanagari", isBold = false)

        c.drawText("BHARAT PRINT & PUBLISHERS", 40f, 58f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldSans; textSize = 23f; color = Color.WHITE
        })
        c.drawText("भारत प्रिंट एवं पब्लिशर्स  •  TAX INVOICE", 40f, 88f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = devBold; textSize = 13.5f; color = Color.rgb(225, 232, 244)
        })
        c.drawText("INVOICE #INV-2026-084", 412f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 11.5f; color = Color.rgb(255, 198, 198)
        })
        c.drawText("Date: 24 Dec 2026", 412f, 82f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regSans; textSize = 11.5f; color = Color.WHITE
        })

        // Client block (Serif font!)
        c.drawText("BILL TO / प्राप्तकर्ता:", 40f, 162f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = devBold; textSize = 11.5f; color = Color.rgb(217, 38, 46)
        })
        c.drawText("Rajesh Sharma & Associates", 40f, 186f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldSerif; textSize = 15.5f; color = Color.rgb(24, 26, 30)
        })
        c.drawText("42 Connaught Place, New Delhi - 110001", 40f, 206f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regSerif; textSize = 12f; color = Color.rgb(55, 60, 68)
        })
        c.drawText("GSTIN: 07ABCDE1234F1Z5  |  Phone: +91 98765 43210", 40f, 224f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 10.5f; color = Color.rgb(70, 75, 84)
        })

        // Notice box (subtle tint to showcase smart background color matching!)
        c.drawRect(360f, 146f, 555f, 232f, Paint().apply { color = Color.rgb(242, 246, 252) })
        c.drawRect(360f, 146f, 364f, 232f, Paint().apply { color = Color.rgb(0, 145, 190) })
        c.drawText("PAYMENT SUMMARY", 374f, 168f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldSans; textSize = 10f; color = Color.rgb(0, 118, 158)
        })
        c.drawText("₹ 28,320.00", 374f, 200f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldSans; textSize = 21f; color = Color.rgb(22, 34, 56)
        })
        c.drawText("Status: Due within 15 Days", 374f, 219f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = italicSerif; textSize = 10.5f; color = Color.rgb(80, 90, 102)
        })

        // Table Header
        c.drawRect(40f, 268f, 555f, 298f, Paint().apply { color = Color.rgb(34, 42, 56) })
        val thPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = boldSans; textSize = 10.5f; color = Color.WHITE }
        c.drawText("DESCRIPTION", 52f, 287f, thPaint)
        c.drawText("QTY", 345f, 287f, thPaint)
        c.drawText("RATE", 408f, 287f, thPaint)
        c.drawText("AMOUNT", 488f, 287f, thPaint)

        val rows = listOf(
            Triple("Brochure Offset Printing (A4 Glossy)", "500", "₹ 14,000.00"),
            Triple("PageMaker Book Typesetting & Layout", "1", "₹ 6,500.00"),
            Triple("हार्डकवर बाइंडिंग और लैमिनेशन कार्य", "50", "₹ 3,500.00")
        )
        var ry = 328f
        rows.forEachIndexed { idx, (desc, qty, amt) ->
            if (idx % 2 == 1) {
                c.drawRect(40f, ry - 20f, 555f, ry + 14f, Paint().apply { color = Color.rgb(248, 249, 252) })
            }
            val descTf = if (desc.any { it in '\u0900'..'\u097F' }) devReg else regSans
            c.drawText(desc, 52f, ry, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = descTf; textSize = 11.5f; color = Color.rgb(30, 32, 38)
            })
            c.drawText(qty, 350f, ry, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = mono; textSize = 11f; color = Color.rgb(40, 44, 52)
            })
            c.drawText(amt, 482f, ry, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = boldSans; textSize = 11.5f; color = Color.rgb(22, 34, 56)
            })
            c.drawLine(40f, ry + 14f, 555f, ry + 14f, Paint().apply {
                color = Color.rgb(220, 224, 232); strokeWidth = 0.8f
            })
            ry += 38f
        }

        // Totals
        c.drawText("Subtotal:", 385f, 470f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regSans; textSize = 11.5f; color = Color.rgb(70, 75, 84)
        })
        c.drawText("₹ 24,000.00", 482f, 470f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 11.5f; color = Color.rgb(30, 32, 38)
        })
        c.drawText("GST (18%):", 385f, 492f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regSans; textSize = 11.5f; color = Color.rgb(70, 75, 84)
        })
        c.drawText("₹ 4,320.00", 482f, 492f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono; textSize = 11.5f; color = Color.rgb(30, 32, 38)
        })
        c.drawLine(375f, 506f, 555f, 506f, Paint().apply {
            color = Color.rgb(217, 38, 46); strokeWidth = 1.6f
        })
        c.drawText("TOTAL:", 385f, 528f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldSans; textSize = 13f; color = Color.rgb(217, 38, 46)
        })
        c.drawText("₹ 28,320.00", 476f, 528f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldSans; textSize = 13f; color = Color.rgb(22, 34, 56)
        })

        // Hindi & English Paragraph block
        c.drawText("Terms & Declaration (नियम एवं शर्तें):", 40f, 600f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = devBold; textSize = 12f; color = Color.rgb(22, 34, 56)
        })
        c.drawText(
            "Double-tap any line on this page to edit text in the exact same font,",
            40f, 624f, Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = regSerif; textSize = 11.5f; color = Color.rgb(48, 52, 60) }
        )
        c.drawText(
            "size, and color without shifting any neighboring content!",
            40f, 642f, Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = regSerif; textSize = 11.5f; color = Color.rgb(48, 52, 60) }
        )
        c.drawText(
            "किसी भी लाइन को एडिट करें — फ़ॉन्ट, रंग और लेआउट बिल्कुल स्थिर रहेगा।",
            40f, 672f, Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = devReg; textSize = 12f; color = Color.rgb(48, 52, 60) }
        )

        // Footer rule
        c.drawLine(40f, 775f, 555f, 775f, Paint().apply { color = Color.rgb(200, 206, 216); strokeWidth = 1f })
        c.drawText("Generated locally with AcroMaker OCR  •  Zero-Shift PageMaker Editor", 40f, 796f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = italicSerif; textSize = 10f; color = Color.rgb(110, 118, 130)
        })
        c.drawText("Page 1 of 1", 500f, 796f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = regSans; textSize = 10f; color = Color.rgb(110, 118, 130)
        })

        pdfDoc.finishPage(page)
        FileOutputStream(file).use { pdfDoc.writeTo(it) }
        pdfDoc.close()

        openLocalPdfFile(file, "Demo_Invoice_EN_HI.pdf", fontVault).getOrThrow()
    }

    private fun limitMaxDimension(src: Bitmap, maxDim: Int): Bitmap {
        val m = max(src.width, src.height)
        if (m <= maxDim) return src
        val ratio = maxDim.toFloat() / m
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).roundToInt(),
            (src.height * ratio).roundToInt(),
            true
        )
    }

    private data class ExtractedLine(
        val text: String,
        val normX: Float,
        val normY: Float,
        val normW: Float,
        val normH: Float,
        val sizePt: Float,
        val rawFontName: String,
        val boldHint: Boolean,
        val italicHint: Boolean,
        val serifHint: Boolean,
        val monoHint: Boolean
    )
}
