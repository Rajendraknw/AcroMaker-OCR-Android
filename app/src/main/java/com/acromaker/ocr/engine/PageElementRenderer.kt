package com.acromaker.ocr.engine

import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.acromaker.ocr.fonts.FontVaultManager
import com.acromaker.ocr.model.ElementType
import com.acromaker.ocr.model.FitMode
import com.acromaker.ocr.model.PageElement
import com.acromaker.ocr.model.TextAlignMode
import kotlin.math.max
import kotlin.math.min

/**
 * Single source of truth for rendering every PageElement (text, patch, rect, line, highlight, image)
 * identically on the live 120Hz PageMaker Canvas AND during PDF / PNG export.
 *
 * Implements Acrobat DC's layout-locked editing algorithm:
 *  - Original untouched OCR/PDF text stays transparent over the crisp native glyph render
 *  - Modified text automatically paints an exact sampled background patch covering ONLY that box
 *  - Text renders inside the exact anchored frame using AUTO_SCALE_X (Tz horizontal scaling),
 *    AUTO_SHRINK (micro pt scaling), LOCKED_WRAP, or FREE_FLOW — zero neighbor shifting!
 */
object PageElementRenderer {

    fun drawElement(
        canvas: Canvas,
        el: PageElement,
        pageWidthPx: Float,
        pageHeightPx: Float,
        pageWidthPt: Float,
        fontVault: FontVaultManager,
        forceDrawUntouchedText: Boolean = false
    ) {
        val left = el.x * pageWidthPx
        val top = el.y * pageHeightPx
        val width = el.width * pageWidthPx
        val height = el.height * pageHeightPx
        if (width < 1f || height < 1f) return

        val ptToPx = pageWidthPx / max(1f, pageWidthPt)

        canvas.save()
        if (el.rotationDeg != 0f) {
            canvas.rotate(el.rotationDeg, left + width * 0.5f, top + height * 0.5f)
        }

        when (el.type) {
            ElementType.RECT -> {
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = VisualFontDetector.clampColorAlpha(el.fillColor, (el.opacity * 255).toInt())
                }
                val r = el.cornerRadiusPt * ptToPx
                val rect = RectF(left, top, left + width, top + height)
                canvas.drawRoundRect(rect, r, r, fillPaint)
                if (el.strokeWidthPt > 0f && Color.alpha(el.strokeColor) > 0) {
                    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = el.strokeWidthPt * ptToPx
                        color = VisualFontDetector.clampColorAlpha(el.strokeColor, (el.opacity * 255).toInt())
                        if (el.isDashed) {
                            pathEffect = DashPathEffect(floatArrayOf(6f * ptToPx, 4f * ptToPx), 0f)
                        }
                    }
                    canvas.drawRoundRect(rect, r, r, strokePaint)
                }
            }

            ElementType.HIGHLIGHT -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = VisualFontDetector.clampColorAlpha(el.fillColor, (el.opacity.coerceIn(0.08f, 0.75f) * 255).toInt())
                }
                canvas.drawRect(left, top, left + width, top + height, p)
            }

            ElementType.LINE -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1f, el.strokeWidthPt * ptToPx)
                    color = VisualFontDetector.clampColorAlpha(el.strokeColor, (el.opacity * 255).toInt())
                    strokeCap = Paint.Cap.ROUND
                    if (el.isDashed) {
                        pathEffect = DashPathEffect(floatArrayOf(7f * ptToPx, 4f * ptToPx), 0f)
                    }
                }
                // Horizontal if wider than tall, vertical otherwise
                if (width >= height) {
                    val cy = top + height * 0.5f
                    canvas.drawLine(left, cy, left + width, cy, p)
                } else {
                    val cx = left + width * 0.5f
                    canvas.drawLine(cx, top, cx, top + height, p)
                }
            }

            ElementType.IMAGE -> {
                val path = el.imagePath
                if (path != null) {
                    runCatching {
                        val bmp = BitmapFactory.decodeFile(path)
                        if (bmp != null) {
                            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                alpha = (el.opacity.coerceIn(0f, 1f) * 255).toInt()
                            }
                            canvas.drawBitmap(bmp, null, RectF(left, top, left + width, top + height), p)
                            bmp.recycle()
                        }
                    }
                }
            }

            ElementType.TEXT -> {
                val shouldDraw = forceDrawUntouchedText || el.isModified || el.originalText.isEmpty()
                if (shouldDraw) {
                    // 1. Paint exact background inpainting patch to erase original scanned glyphs cleanly
                    if (el.patchEnabled) {
                        val padX = el.patchPaddingNorm * pageWidthPx
                        val padY = el.patchPaddingNorm * pageHeightPx
                        val patchPaint = Paint().apply {
                            style = Paint.Style.FILL
                            color = el.patchColor
                        }
                        canvas.drawRect(
                            left - padX,
                            top - padY,
                            left + width + padX,
                            top + height + padY,
                            patchPaint
                        )
                    }
                    drawLockedText(canvas, el, left, top, width, height, ptToPx, fontVault)
                }
            }
        }

        canvas.restore()
    }

    private fun drawLockedText(
        canvas: Canvas,
        el: PageElement,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        ptToPx: Float,
        fontVault: FontVaultManager
    ) {
        if (el.text.isEmpty()) return

        val tf = fontVault.getTypeface(el.fontFamily, el.isBold, el.isItalic, el.text)
        var textSizePx = max(4f, el.fontSizePt * ptToPx)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = tf
            color = VisualFontDetector.clampColorAlpha(el.textColor, (el.opacity * 255).toInt())
            textSize = textSizePx
            letterSpacing = el.letterSpacingEm
            isUnderlineText = el.isUnderline
            textScaleX = el.scaleXOverride.coerceIn(0.45f, 1.8f)
        }

        val isMultiLine = el.text.contains('\n') || el.fitMode == FitMode.LOCKED_WRAP

        if (!isMultiLine && el.fitMode != FitMode.FREE_FLOW) {
            // Single-line precision baseline + zero-shift fit modes (Acrobat DC standard!)
            val measuredW = paint.measureText(el.text)
            if (measuredW > width && width > 4f) {
                when (el.fitMode) {
                    FitMode.AUTO_SCALE_X -> {
                        // Compress horizontal scale (PDF Tz operator style) to preserve EXACT baseline & cap-height!
                        val ratio = (width / measuredW).coerceIn(0.50f, 1f)
                        paint.textScaleX = (el.scaleXOverride * ratio).coerceIn(0.45f, 1.8f)
                        // If still wider than 0.50 compression, gently shrink font size too
                        val afterW = paint.measureText(el.text)
                        if (afterW > width) {
                            textSizePx *= (width / afterW)
                            paint.textSize = textSizePx
                        }
                    }
                    FitMode.AUTO_SHRINK -> {
                        val ratio = (width / measuredW).coerceIn(0.40f, 1f)
                        textSizePx *= ratio
                        paint.textSize = textSizePx
                    }
                    else -> {}
                }
            }

            val finalW = paint.measureText(el.text)
            val drawX = when (el.textAlign) {
                TextAlignMode.LEFT, TextAlignMode.JUSTIFY -> left
                TextAlignMode.CENTER -> left + (width - finalW) * 0.5f
                TextAlignMode.RIGHT -> left + width - finalW
            }

            val fm = paint.fontMetrics
            val baselineY = if (height > textSizePx * 0.6f) {
                // Anchor to original line's baseline inside bounding box so content NEVER shifts vertically!
                val targetBase = top + height * el.baselineRatio
                targetBase.coerceIn(top - fm.ascent * 0.65f, top + height)
            } else {
                top - fm.ascent
            }

            canvas.drawText(el.text, drawX, baselineY, paint)
        } else {
            // Multi-line or wrapped text frame inside PageMaker box
            val align = when (el.textAlign) {
                TextAlignMode.LEFT -> Layout.Alignment.ALIGN_NORMAL
                TextAlignMode.CENTER -> Layout.Alignment.ALIGN_CENTER
                TextAlignMode.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                TextAlignMode.JUSTIFY -> Layout.Alignment.ALIGN_NORMAL
            }
            val layoutW = max(16, width.toInt())
            val layout = StaticLayout.Builder
                .obtain(el.text, 0, el.text.length, paint, layoutW)
                .setAlignment(align)
                .setLineSpacing(0f, el.lineHeightMult.coerceIn(0.8f, 2.5f))
                .setIncludePad(false)
                .build()

            canvas.save()
            if (el.fitMode == FitMode.LOCKED_WRAP) {
                canvas.clipRect(left, top, left + width, top + height + textSizePx * 0.2f)
            }
            canvas.translate(left, top)
            layout.draw(canvas)
            canvas.restore()
        }
    }
}
