package com.acromaker.ocr.export

import android.content.Context
import com.acromaker.ocr.model.DocumentPage
import com.acromaker.ocr.model.EditorDocument
import com.acromaker.ocr.model.ElementType
import com.acromaker.ocr.model.FitMode
import com.acromaker.ocr.model.PageElement
import com.acromaker.ocr.model.ScanFilter
import com.acromaker.ocr.model.TextAlignMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Saves & reloads editable PageMaker+OCR projects in JSON so the user never loses work!
 */
object ProjectStore {

    private fun projectsDir(context: Context): File =
        File(context.filesDir, "saved_projects").apply { mkdirs() }

    suspend fun saveDocument(context: Context, doc: EditorDocument) = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject().apply {
                put("id", doc.id)
                put("title", doc.title)
                put("createdAt", doc.createdAt)
                put("updatedAt", System.currentTimeMillis())
                put("embeddedFonts", JSONArray(doc.embeddedFontFamilies))
                val pagesArr = JSONArray()
                for (p in doc.pages) {
                    pagesArr.put(pageToJson(p))
                }
                put("pages", pagesArr)
            }
            File(projectsDir(context), "${doc.id}.json").writeText(root.toString())
        }
    }

    suspend fun listSavedDocuments(context: Context): List<EditorDocument> = withContext(Dispatchers.IO) {
        val list = mutableListOf<EditorDocument>()
        projectsDir(context).listFiles()?.sortedByDescending { it.lastModified() }?.forEach { file ->
            if (!file.name.endsWith(".json")) return@forEach
            runCatching {
                val obj = JSONObject(file.readText())
                val pagesArr = obj.optJSONArray("pages") ?: JSONArray()
                val pages = (0 until pagesArr.length()).map { jsonToPage(pagesArr.getJSONObject(it)) }
                val embArr = obj.optJSONArray("embeddedFonts") ?: JSONArray()
                val emb = (0 until embArr.length()).map { embArr.getString(it) }
                list.add(
                    EditorDocument(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        createdAt = obj.optLong("createdAt"),
                        updatedAt = obj.optLong("updatedAt"),
                        pages = pages,
                        embeddedFontFamilies = emb
                    )
                )
            }
        }
        list
    }

    fun deleteDocument(context: Context, docId: String) {
        runCatching { File(projectsDir(context), "$docId.json").delete() }
    }

    private fun pageToJson(p: DocumentPage): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("pageIndex", p.pageIndex)
        put("widthPt", p.widthPt.toDouble())
        put("heightPt", p.heightPt.toDouble())
        put("sourceKind", p.sourceKind)
        put("sourcePath", p.sourcePath)
        put("sourcePageIndex", p.sourcePageIndex)
        put("rotationDeg", p.rotationDeg)
        put("scanFilter", p.scanFilter.name)
        put("ocrCompleted", p.ocrCompleted)
        put("ocrLanguageUsed", p.ocrLanguageUsed)
        val elArr = JSONArray()
        p.elements.forEach { elArr.put(elementToJson(it)) }
        put("elements", elArr)
    }

    private fun jsonToPage(o: JSONObject): DocumentPage {
        val elArr = o.optJSONArray("elements") ?: JSONArray()
        val els = (0 until elArr.length()).map { jsonToElement(elArr.getJSONObject(it)) }
        return DocumentPage(
            id = o.getString("id"),
            pageIndex = o.optInt("pageIndex"),
            widthPt = o.optDouble("widthPt", 595.28).toFloat(),
            heightPt = o.optDouble("heightPt", 841.89).toFloat(),
            sourceKind = o.optString("sourceKind", "PDF"),
            sourcePath = o.optString("sourcePath", ""),
            sourcePageIndex = o.optInt("sourcePageIndex", 0),
            rotationDeg = o.optInt("rotationDeg", 0),
            scanFilter = runCatching { ScanFilter.valueOf(o.optString("scanFilter")) }.getOrDefault(ScanFilter.ORIGINAL),
            ocrCompleted = o.optBoolean("ocrCompleted", false),
            ocrLanguageUsed = o.optString("ocrLanguageUsed", ""),
            elements = els
        )
    }

    private fun elementToJson(e: PageElement): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("type", e.type.name)
        put("x", e.x.toDouble())
        put("y", e.y.toDouble())
        put("width", e.width.toDouble())
        put("height", e.height.toDouble())
        put("rotationDeg", e.rotationDeg.toDouble())
        put("zIndex", e.zIndex)
        put("locked", e.locked)
        put("text", e.text)
        put("originalText", e.originalText)
        put("fontFamily", e.fontFamily)
        put("detectedFontLabel", e.detectedFontLabel)
        put("fontMatchConfidence", e.fontMatchConfidence.toDouble())
        put("fontSizePt", e.fontSizePt.toDouble())
        put("lineHeightMult", e.lineHeightMult.toDouble())
        put("letterSpacingEm", e.letterSpacingEm.toDouble())
        put("scaleXOverride", e.scaleXOverride.toDouble())
        put("isBold", e.isBold)
        put("isItalic", e.isItalic)
        put("isUnderline", e.isUnderline)
        put("textAlign", e.textAlign.name)
        put("fitMode", e.fitMode.name)
        put("textColor", e.textColor)
        put("baselineRatio", e.baselineRatio.toDouble())
        put("patchEnabled", e.patchEnabled)
        put("patchColor", e.patchColor)
        put("patchPaddingNorm", e.patchPaddingNorm.toDouble())
        put("strokeColor", e.strokeColor)
        put("strokeWidthPt", e.strokeWidthPt.toDouble())
        put("fillColor", e.fillColor)
        put("opacity", e.opacity.toDouble())
        put("cornerRadiusPt", e.cornerRadiusPt.toDouble())
        put("isDashed", e.isDashed)
        put("imagePath", e.imagePath ?: "")
        put("fromEmbeddedPdf", e.fromEmbeddedPdf)
        put("isModified", e.isModified)
        put("originalPdfFontName", e.originalPdfFontName ?: "")
    }

    private fun jsonToElement(o: JSONObject): PageElement = PageElement(
        id = o.getString("id"),
        type = runCatching { ElementType.valueOf(o.optString("type")) }.getOrDefault(ElementType.TEXT),
        x = o.optDouble("x").toFloat(),
        y = o.optDouble("y").toFloat(),
        width = o.optDouble("width", 0.2).toFloat(),
        height = o.optDouble("height", 0.04).toFloat(),
        rotationDeg = o.optDouble("rotationDeg", 0.0).toFloat(),
        zIndex = o.optInt("zIndex", 0),
        locked = o.optBoolean("locked", false),
        text = o.optString("text", ""),
        originalText = o.optString("originalText", ""),
        fontFamily = o.optString("fontFamily", "Arimo"),
        detectedFontLabel = o.optString("detectedFontLabel", "Auto"),
        fontMatchConfidence = o.optDouble("fontMatchConfidence", 0.9).toFloat(),
        fontSizePt = o.optDouble("fontSizePt", 12.0).toFloat(),
        lineHeightMult = o.optDouble("lineHeightMult", 1.12).toFloat(),
        letterSpacingEm = o.optDouble("letterSpacingEm", 0.0).toFloat(),
        scaleXOverride = o.optDouble("scaleXOverride", 1.0).toFloat(),
        isBold = o.optBoolean("isBold", false),
        isItalic = o.optBoolean("isItalic", false),
        isUnderline = o.optBoolean("isUnderline", false),
        textAlign = runCatching { TextAlignMode.valueOf(o.optString("textAlign")) }.getOrDefault(TextAlignMode.LEFT),
        fitMode = runCatching { FitMode.valueOf(o.optString("fitMode")) }.getOrDefault(FitMode.AUTO_SCALE_X),
        textColor = o.optInt("textColor", 0xFF141414.toInt()),
        baselineRatio = o.optDouble("baselineRatio", 0.80).toFloat(),
        patchEnabled = o.optBoolean("patchEnabled", true),
        patchColor = o.optInt("patchColor", 0xFFFFFFFF.toInt()),
        patchPaddingNorm = o.optDouble("patchPaddingNorm", 0.002).toFloat(),
        strokeColor = o.optInt("strokeColor", 0xFF141414.toInt()),
        strokeWidthPt = o.optDouble("strokeWidthPt", 1.2).toFloat(),
        fillColor = o.optInt("fillColor", 0xFFFFFFFF.toInt()),
        opacity = o.optDouble("opacity", 1.0).toFloat(),
        cornerRadiusPt = o.optDouble("cornerRadiusPt", 0.0).toFloat(),
        isDashed = o.optBoolean("isDashed", false),
        imagePath = o.optString("imagePath", "").ifBlank { null },
        fromEmbeddedPdf = o.optBoolean("fromEmbeddedPdf", false),
        isModified = o.optBoolean("isModified", false),
        originalPdfFontName = o.optString("originalPdfFontName", "").ifBlank { null }
    )
}
