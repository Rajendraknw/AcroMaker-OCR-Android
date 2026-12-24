package com.acromaker.ocr.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.acromaker.ocr.fonts.FontVaultManager
import com.acromaker.ocr.model.DetectedFontMatch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure on-device computer-vision analyzer that inspects each OCR text line's actual glyph pixels
 * to detect:
 *  - Exact paper background color (for seamless Acrobat-style patch/inpaint erasing)
 *  - Exact text foreground ink color
 *  - Weight (Regular vs Bold) from horizontal stroke-width ratio
 *  - Slant (Regular vs Italic) from projection shear variance
 *  - Font class (Serif vs Sans vs Slab vs Mono vs Condensed vs Devanagari)
 *  - Accurate font size in PDF points calibrated to cap/x-height
 */
object VisualFontDetector {

    data class LineAppearance(
        val bgColor: Int,
        val fgColor: Int,
        val match: DetectedFontMatch
    )

    fun analyzeLine(
        pageBitmap: Bitmap,
        box: Rect,
        text: String,
        pageHeightPt: Float,
        fontVault: FontVaultManager
    ): LineAppearance {
        val safeLeft = box.left.coerceIn(0, pageBitmap.width - 1)
        val safeTop = box.top.coerceIn(0, pageBitmap.height - 1)
        val safeRight = box.right.coerceIn(safeLeft + 1, pageBitmap.width)
        val safeBottom = box.bottom.coerceIn(safeTop + 1, pageBitmap.height)

        val bgColor = sampleBackgroundColor(pageBitmap, safeLeft, safeTop, safeRight, safeBottom)
        val fgColor = sampleForegroundColor(pageBitmap, safeLeft, safeTop, safeRight, safeBottom, bgColor)

        val cropW = (safeRight - safeLeft).coerceAtLeast(4)
        val cropH = (safeBottom - safeTop).coerceAtLeast(4)
        val hasDevanagari = fontVault.containsDevanagari(text)

        // Compute luminance threshold separating ink from background
        val bgLum = luminance(bgColor)
        val fgLum = luminance(fgColor)
        val darkOnLight = bgLum >= fgLum
        val midLum = bgLum * 0.62f + fgLum * 0.38f

        // Downscale wide crops horizontally for blazing-fast analysis on Poco F7
        val sampleStepX = max(1, cropW / 220)
        val sampleStepY = max(1, cropH / 48)
        val sw = (cropW + sampleStepX - 1) / sampleStepX
        val sh = (cropH + sampleStepY - 1) / sampleStepY
        val ink = BooleanArray(sw * sh)

        var inkCount = 0
        var topBandInk = 0
        var midBandInk = 0
        var botBandInk = 0
        var topTransitions = 0
        var midTransitions = 0
        var botTransitions = 0
        var runSum = 0
        var runCount = 0
        var firstInkY = sh
        var lastInkY = 0

        for (y in 0 until sh) {
            val py = (safeTop + y * sampleStepY).coerceAtMost(pageBitmap.height - 1)
            var inRun = false
            var curRun = 0
            var prevInk = false
            for (x in 0 until sw) {
                val px = (safeLeft + x * sampleStepX).coerceAtMost(pageBitmap.width - 1)
                val lum = luminance(pageBitmap.getPixel(px, py))
                val isInk = if (darkOnLight) lum < midLum else lum > midLum
                ink[y * sw + x] = isInk
                if (isInk) {
                    inkCount++
                    if (y < firstInkY) firstInkY = y
                    if (y > lastInkY) lastInkY = y
                    val relY = y.toFloat() / max(1, sh - 1)
                    when {
                        relY < 0.25f -> topBandInk++
                        relY > 0.72f -> botBandInk++
                        else -> midBandInk++
                    }
                    if (!inRun) {
                        inRun = true
                        curRun = 1
                    } else {
                        curRun++
                    }
                } else if (inRun) {
                    // Record vertical-ish stroke width runs (ignore super-wide solid bars)
                    if (curRun <= max(3, sh / 2)) {
                        runSum += curRun
                        runCount++
                    }
                    inRun = false
                }
                if (x > 0 && isInk != prevInk) {
                    val relY = y.toFloat() / max(1, sh - 1)
                    when {
                        relY < 0.25f -> topTransitions++
                        relY > 0.72f -> botTransitions++
                        else -> midTransitions++
                    }
                }
                prevInk = isInk
            }
            if (inRun && curRun <= max(3, sh / 2)) {
                runSum += curRun
                runCount++
            }
        }

        val inkDensity = inkCount.toFloat() / max(1, sw * sh)
        val avgStrokePx = if (runCount > 0) runSum.toFloat() / runCount else 1.5f
        val strokeHeightRatio = (avgStrokePx * sampleStepX) / max(1f, cropH.toFloat())

        // Detect Bold: heavy stroke width ratio or high ink coverage
        val isBold = if (hasDevanagari) {
            strokeHeightRatio > 0.145f || inkDensity > 0.36f
        } else {
            strokeHeightRatio > 0.135f || inkDensity > 0.31f
        }

        // Detect Italic via shear projection variance (slant angle around 9-16 deg)
        val isItalic = if (!hasDevanagari && text.length >= 3 && sh >= 8) {
            detectItalicSlant(ink, sw, sh)
        } else {
            false
        }

        // Detect Serifness: horizontal cap/baseline strokes produce higher top/bottom ink density relative to mid
        val bandRowsTop = max(1f, sh * 0.25f)
        val bandRowsMid = max(1f, sh * 0.47f)
        val bandRowsBot = max(1f, sh * 0.28f)
        val topRate = topBandInk / bandRowsTop
        val midRate = midBandInk / bandRowsMid
        val botRate = botBandInk / bandRowsBot
        val edgeSerifs = (topRate + botRate) * 0.5f / max(1f, midRate)
        val transRatio = ((topTransitions + botTransitions) * 0.5f) / max(1f, midTransitions.toFloat())
        val isSerif = edgeSerifs > 1.08f && transRatio > 0.88f

        // Detect Monospace vs Condensed via average character advance ratio
        val charCount = max(1, text.replace(" ", "").length)
        val visibleHeightPx = max(4f, (lastInkY - firstInkY + 1) * sampleStepY.toFloat())
        val avgCharAspect = (cropW.toFloat() / max(1, text.length)) / max(1f, visibleHeightPx)
        val isCondensed = !hasDevanagari && avgCharAspect < 0.43f && charCount >= 5
        val isMonospace = !hasDevanagari && avgCharAspect in 0.58f..0.76f &&
            (text.contains("  ") || text.count { it == '.' || it == '-' || it == '/' || it.isDigit() } >= text.length * 0.45f)

        // Choose exact closest font family from bundled/installed vault
        val family: String
        val reason: String
        val confidence: Float

        when {
            hasDevanagari -> {
                if (isSerif) {
                    family = "Noto Serif Devanagari"
                    reason = "Visual Auto-Detect: Devanagari Serif"
                    confidence = 0.89f
                } else if (visibleHeightPx / pageBitmap.height > 0.032f && isBold) {
                    family = "Poppins"
                    reason = "Visual Auto-Detect: Hindi Headline Sans"
                    confidence = 0.86f
                } else {
                    family = "Noto Sans Devanagari"
                    reason = "Visual Auto-Detect: Devanagari Sans"
                    confidence = 0.91f
                }
            }
            isMonospace -> {
                family = "Cousine"
                reason = "Visual Auto-Detect: Monospace (Courier)"
                confidence = 0.85f
            }
            isCondensed && isBold -> {
                family = "Oswald"
                reason = "Visual Auto-Detect: Condensed Headline"
                confidence = 0.84f
            }
            isSerif -> {
                // Distinguish Times-like vs Slab/Editorial
                family = if (strokeHeightRatio > 0.16f && !isItalic) {
                    "Arvo"
                } else if (avgCharAspect > 0.55f) {
                    "Caladea"
                } else {
                    "Tinos"
                }
                reason = when (family) {
                    "Arvo" -> "Visual Auto-Detect: Slab Serif"
                    "Caladea" -> "Visual Auto-Detect: Cambria-style Serif"
                    else -> "Visual Auto-Detect: Times-style Serif"
                }
                confidence = 0.87f
            }
            else -> {
                // Sans-Serif: Arial/Helvetica (Arimo) vs Calibri (Carlito) vs Modern (Poppins)
                family = when {
                    avgCharAspect < 0.50f -> "Carlito"
                    visibleHeightPx / pageBitmap.height > 0.035f && isBold -> "Poppins"
                    else -> "Arimo"
                }
                reason = when (family) {
                    "Carlito" -> "Visual Auto-Detect: Calibri-style Sans"
                    "Poppins" -> "Visual Auto-Detect: Geometric Display Sans"
                    else -> "Visual Auto-Detect: Arial/Helvetica Sans"
                }
                confidence = 0.88f
            }
        }

        // Convert ink height to accurate PDF point font size
        val normBoxH = cropH.toFloat() / max(1, pageBitmap.height)
        val hasDescender = text.any { it in "gjpqy" }
        val divisor = when {
            hasDevanagari -> 1.05f
            hasDescender -> 1.02f
            else -> 0.82f
        }
        val estimatedPt = ((normBoxH * pageHeightPt) / divisor).coerceIn(5.5f, 96f)
        val roundedPt = (estimatedPt * 2f).roundToInt() / 2f

        val labelWeight = buildString {
            append(family)
            if (isBold) append(" Bold")
            if (isItalic) append(" Italic")
        }

        return LineAppearance(
            bgColor = bgColor,
            fgColor = fgColor,
            match = DetectedFontMatch(
                fontFamily = family,
                isBold = isBold,
                isItalic = isItalic,
                estimatedSizePt = roundedPt,
                confidence = confidence,
                reason = "$reason • $labelWeight ${roundedPt}pt"
            )
        )
    }

    /**
     * Samples the border ring just outside the text box to find the true paper/background color.
     * Uses histogram bucketing (mode) so stray lines or nearby text pixels cannot corrupt the patch color!
     */
    fun sampleBackgroundColor(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Int {
        val pad = max(2, ((bottom - top) * 0.14f).roundToInt())
        val x0 = (left - pad).coerceIn(0, bmp.width - 1)
        val x1 = (right + pad).coerceIn(0, bmp.width - 1)
        val y0 = (top - pad).coerceIn(0, bmp.height - 1)
        val y1 = (bottom + pad).coerceIn(0, bmp.height - 1)

        val buckets = HashMap<Int, MutableList<Int>>()
        fun addSample(x: Int, y: Int) {
            val c = bmp.getPixel(x, y)
            // Quantize to 16-level buckets to find dominant paper tone
            val key = ((Color.red(c) shr 4) shl 8) or ((Color.green(c) shr 4) shl 4) or (Color.blue(c) shr 4)
            buckets.getOrPut(key) { mutableListOf() }.add(c)
        }

        val stepX = max(1, (x1 - x0) / 28)
        val stepY = max(1, (y1 - y0) / 10)
        var x = x0
        while (x <= x1) {
            addSample(x, y0)
            addSample(x, y1)
            x += stepX
        }
        var y = y0
        while (y <= y1) {
            addSample(x0, y)
            addSample(x1, y)
            y += stepY
        }

        val dominant = buckets.values.maxByOrNull { it.size } ?: return Color.WHITE
        val rs = dominant.map { Color.red(it) }.sorted()
        val gs = dominant.map { Color.green(it) }.sorted()
        val bs = dominant.map { Color.blue(it) }.sorted()
        val mid = dominant.size / 2
        return Color.rgb(rs[mid], gs[mid], bs[mid])
    }

    /**
     * Finds the true ink/foreground color by picking the strongest contrast pixel cluster inside the text box.
     */
    fun sampleForegroundColor(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int, bgColor: Int): Int {
        val stepX = max(1, (right - left) / 60)
        val stepY = max(1, (bottom - top) / 20)
        val candidates = mutableListOf<Pair<Float, Int>>()
        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val c = bmp.getPixel(x, y)
                val dist = colorDistance(c, bgColor)
                if (dist > 42f) {
                    candidates.add(dist to c)
                }
                x += stepX
            }
            y += stepY
        }
        if (candidates.isEmpty()) {
            return if (luminance(bgColor) > 128f) Color.rgb(22, 22, 24) else Color.WHITE
        }
        // Take the top 30% highest-contrast core glyph pixels (ignores anti-aliased gray edges!)
        candidates.sortByDescending { it.first }
        val takeN = max(1, (candidates.size * 0.30f).roundToInt())
        val core = candidates.take(takeN).map { it.second }
        val rs = core.map { Color.red(it) }.sorted()
        val gs = core.map { Color.green(it) }.sorted()
        val bs = core.map { Color.blue(it) }.sorted()
        val mid = core.size / 2
        return Color.rgb(rs[mid], gs[mid], bs[mid])
    }

    /**
     * Detects italic slant by comparing column-projection variance at upright (0 deg) vs sheared (+11..+16 deg).
     * Italic glyphs collapse into sharper vertical spikes when deskewed backward!
     */
    private fun detectItalicSlant(ink: BooleanArray, w: Int, h: Int): Boolean {
        fun projectionScore(shearTan: Float): Float {
            val extra = abs((h * shearTan).roundToInt()) + 2
            val bins = FloatArray(w + extra * 2)
            for (y in 0 until h) {
                val shift = (y * shearTan).roundToInt() + extra
                for (x in 0 until w) {
                    if (ink[y * w + x]) {
                        val bi = (x + shift).coerceIn(0, bins.size - 1)
                        bins[bi] += 1f
                    }
                }
            }
            var sumSq = 0f
            for (v in bins) sumSq += v * v
            return sumSq
        }

        val upright = projectionScore(0f)
        val italicRight = max(
            projectionScore(tan(Math.toRadians(11.0)).toFloat()),
            projectionScore(tan(Math.toRadians(15.0)).toFloat())
        )
        return upright > 0f && italicRight > upright * 1.13f
    }

    fun luminance(color: Int): Float {
        return 0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)
    }

    fun colorDistance(c1: Int, c2: Int): Float {
        val dr = (Color.red(c1) - Color.red(c2)).toFloat()
        val dg = (Color.green(c1) - Color.green(c2)).toFloat()
        val db = (Color.blue(c1) - Color.blue(c2)).toFloat()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    fun isPixelCloseTo(c1: Int, c2: Int, threshold: Float = 26f): Boolean = colorDistance(c1, c2) < threshold

    /**
     * Quick check if a hex or ARGB color is bright enough to warrant dark handles/border contrast.
     */
    fun isDarkColor(color: Int): Boolean = luminance(color) < 125f

    fun clampColorAlpha(color: Int, alpha: Int = 255): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    fun blendColors(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) * (1 - f) + Color.red(b) * f).roundToInt(),
            (Color.green(a) * (1 - f) + Color.green(b) * f).roundToInt(),
            (Color.blue(a) * (1 - f) + Color.blue(b) * f).roundToInt()
        )
    }
}
