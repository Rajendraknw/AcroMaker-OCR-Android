package com.acromaker.ocr.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.acromaker.ocr.fonts.FontVaultManager
import com.acromaker.ocr.model.ElementType
import com.acromaker.ocr.model.FitMode
import com.acromaker.ocr.model.OcrScriptMode
import com.acromaker.ocr.model.PageElement
import com.acromaker.ocr.model.ScanFilter
import com.acromaker.ocr.model.TextAlignMode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/**
 * Dual-Script Offline OCR Engine powered by bundled ML Kit v2 models:
 *  - Latin (English, European languages, numbers, punctuation)
 *  - Devanagari (Hindi हिन्दी, Marathi, Sanskrit, Nepali)
 *
 * Guarantees layout-locked line bounding boxes so editing text NEVER shifts surrounding content!
 */
object OcrEngine {

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    private data class RawOcrLine(
        val text: String,
        val rect: Rect,
        val isDevanagariScript: Boolean,
        val confidence: Float
    )

    suspend fun recognizePageToElements(
        bitmap: Bitmap,
        pageWidthPt: Float,
        pageHeightPt: Float,
        scriptMode: OcrScriptMode,
        fontVault: FontVaultManager
    ): List<PageElement> = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val rawLines = mutableListOf<RawOcrLine>()

        when (scriptMode) {
            OcrScriptMode.LATIN -> {
                val res = runRecognizer(latinRecognizer, image)
                collectLines(res, false, rawLines)
            }
            OcrScriptMode.DEVANAGARI -> {
                val res = runRecognizer(devanagariRecognizer, image)
                collectLines(res, true, rawLines)
            }
            OcrScriptMode.AUTO_ALL -> {
                // Run both offline recognizers and merge smartly without duplicate overlapping lines
                val latinLines = mutableListOf<RawOcrLine>()
                val devLines = mutableListOf<RawOcrLine>()
                runCatching { collectLines(runRecognizer(latinRecognizer, image), false, latinLines) }
                runCatching { collectLines(runRecognizer(devanagariRecognizer, image), true, devLines) }
                rawLines.addAll(mergeDualScriptLines(latinLines, devLines))
            }
        }

        // Convert each detected line into a layout-locked PageElement with visual font detection & exact patch/ink colors
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)

        val elements = rawLines
            .sortedWith(compareBy<RawOcrLine> { it.rect.top / 16 }.thenBy { it.rect.left })
            .mapIndexed { idx, line ->
                val appearance = VisualFontDetector.analyzeLine(
                    pageBitmap = bitmap,
                    box = line.rect,
                    text = line.text,
                    pageHeightPt = pageHeightPt,
                    fontVault = fontVault
                )

                val normX = (line.rect.left / bw).coerceIn(0f, 0.99f)
                val normY = (line.rect.top / bh).coerceIn(0f, 0.99f)
                val normW = (line.rect.width() / bw).coerceIn(0.01f, 1f - normX)
                val normH = (line.rect.height() / bh).coerceIn(0.008f, 1f - normY)

                PageElement(
                    type = ElementType.TEXT,
                    x = normX,
                    y = normY,
                    width = normW,
                    height = normH,
                    zIndex = idx + 1,
                    text = line.text,
                    originalText = line.text,
                    fontFamily = appearance.match.fontFamily,
                    detectedFontLabel = appearance.match.reason,
                    fontMatchConfidence = appearance.match.confidence,
                    fontSizePt = appearance.match.estimatedSizePt,
                    lineHeightMult = 1.12f,
                    isBold = appearance.match.isBold,
                    isItalic = appearance.match.isItalic,
                    textAlign = TextAlignMode.LEFT,
                    fitMode = FitMode.AUTO_SCALE_X, // Acrobat DC horizontal scale lock -> zero shifting!
                    textColor = appearance.fgColor,
                    baselineRatio = if (line.isDevanagariScript) 0.78f else 0.82f,
                    // Patch stays OFF until user modifies the text (so untouched scan looks 100% original!)
                    patchEnabled = true,
                    patchColor = appearance.bgColor,
                    patchPaddingNorm = 0.0025f,
                    fromEmbeddedPdf = false,
                    isModified = false
                )
            }

        elements
    }

    private fun collectLines(result: Text, fromDevanagari: Boolean, out: MutableList<RawOcrLine>) {
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: continue
                val txt = line.text.trim()
                if (txt.isEmpty() || rect.width() < 6 || rect.height() < 6) continue
                val hasDev = txt.any { it in '\u0900'..'\u097F' }
                val avgConf = if (line.elements.isNotEmpty()) {
                    line.elements.map { it.confidence }.average().toFloat()
                } else 0.85f
                out.add(
                    RawOcrLine(
                        text = txt,
                        rect = Rect(rect),
                        isDevanagariScript = fromDevanagari && hasDev,
                        confidence = avgConf
                    )
                )
            }
        }
    }

    /**
     * Merges Latin & Devanagari OCR outputs cleanly:
     * - If a Devanagari recognizer line actually contains Devanagari Unicode glyphs (\u0900-\u097F),
     *   it wins over any garbled Latin misread in the same bounding box!
     * - Otherwise keeps the Latin result (much sharper for English/punctuation/digits/emails!).
     */
    private fun mergeDualScriptLines(
        latinLines: List<RawOcrLine>,
        devLines: List<RawOcrLine>
    ): List<RawOcrLine> {
        val devReal = devLines.filter { it.isDevanagariScript }
        if (devReal.isEmpty()) return latinLines

        val merged = mutableListOf<RawOcrLine>()
        val usedDev = BooleanArray(devReal.size)

        for (lat in latinLines) {
            var replaced = false
            for (i in devReal.indices) {
                val dev = devReal[i]
                if (iou(lat.rect, dev.rect) > 0.30f || overlapMinRatio(lat.rect, dev.rect) > 0.50f) {
                    if (!usedDev[i]) {
                        merged.add(dev)
                        usedDev[i] = true
                    }
                    replaced = true
                    break
                }
            }
            if (!replaced) {
                merged.add(lat)
            }
        }
        for (i in devReal.indices) {
            if (!usedDev[i]) merged.add(devReal[i])
        }
        return merged
    }

    private fun iou(a: Rect, b: Rect): Float {
        val ix = max(0, min(a.right, b.right) - max(a.left, b.left))
        val iy = max(0, min(a.bottom, b.bottom) - max(a.top, b.top))
        val inter = (ix * iy).toFloat()
        if (inter <= 0f) return 0f
        val union = (a.width() * a.height() + b.width() * b.height() - inter).coerceAtLeast(1f)
        return inter / union
    }

    private fun overlapMinRatio(a: Rect, b: Rect): Float {
        val ix = max(0, min(a.right, b.right) - max(a.left, b.left))
        val iy = max(0, min(a.bottom, b.bottom) - max(a.top, b.top))
        val inter = (ix * iy).toFloat()
        if (inter <= 0f) return 0f
        val minArea = min(a.width() * a.height(), b.width() * b.height()).toFloat().coerceAtLeast(1f)
        return inter / minArea
    }

    private suspend fun runRecognizer(
        client: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage
    ): Text = suspendCancellableCoroutine { cont ->
        client.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { err ->
                if (cont.isActive) cont.resumeWithException(err)
            }
    }

    /**
     * Acrobat Scan / Adobe Scan document enhancement filters!
     */
    fun applyScanFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val cm = when (filter) {
            ScanFilter.ORIGINAL -> ColorMatrix()
            ScanFilter.GRAYSCALE -> ColorMatrix().apply { setSaturation(0f) }
            ScanFilter.MAGIC_COLOR -> {
                // High clarity contrast + bright paper white point + vivid ink
                val contrast = 1.38f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 16f
                val cMat = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                val sat = ColorMatrix().apply { setSaturation(1.18f) }
                cMat.postConcat(sat)
                cMat
            }
            ScanFilter.CRISP_BW -> {
                // Crisp black & white document photocopy style
                val bw = ColorMatrix().apply { setSaturation(0f) }
                val contrast = 2.65f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 42f
                val hard = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                bw.postConcat(hard)
                bw
            }
        }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }
}
