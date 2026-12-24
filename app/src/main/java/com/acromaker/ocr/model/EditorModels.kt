package com.acromaker.ocr.model

import java.util.UUID

enum class EditorTool {
    SELECT,       // PageMaker pointer tool: select, move, resize, rotate frames
    TEXT_EDIT,    // Acrobat Edit PDF text tool: tap any block to edit inline in same font
    ADD_TEXT,     // Draw/place a new PageMaker text frame
    ADD_RECT,     // Whiteout / cover patch / shaded rectangle
    ADD_LINE,     // PageMaker rule / horizontal or vertical divider line
    HIGHLIGHT,    // Acrobat translucent highlighter bar
    EYEDROPPER_FG,// Sample ink/text color from page
    EYEDROPPER_BG // Sample paper background color for invisible patch
}

enum class FitMode(val label: String, val shortLabel: String) {
    AUTO_SCALE_X("Auto-Scale Width (Acrobat)", "Fit W"),
    AUTO_SHRINK("Auto-Shrink Size", "Shrink"),
    LOCKED_WRAP("Wrap Inside Box", "Wrap"),
    FREE_FLOW("Free Box", "Free")
}

enum class TextAlignMode(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right"),
    JUSTIFY("Justify")
}

enum class OcrScriptMode(val label: String) {
    AUTO_ALL("Auto (EN + हिन्दी)"),
    LATIN("English / Latin"),
    DEVANAGARI("हिन्दी / Devanagari")
}

enum class ScanFilter(val label: String) {
    ORIGINAL("Original"),
    MAGIC_COLOR("Magic Clean"),
    CRISP_BW("Crisp B&W"),
    GRAYSCALE("Grayscale")
}

enum class FontCategory(val label: String) {
    SANS("Sans-Serif"),
    SERIF("Serif"),
    SLAB("Slab Serif"),
    MONO("Monospace"),
    CONDENSED("Condensed"),
    SCRIPT("Script / Hand"),
    DEVANAGARI("हिन्दी / Devanagari"),
    SYSTEM("Device System"),
    EMBEDDED("PDF Embedded"),
    CUSTOM("User / Installed")
}

enum class FontSource {
    BUNDLED,
    EMBEDDED_PDF,
    SYSTEM,
    DOWNLOADED,
    IMPORTED
}

enum class ElementType {
    TEXT,
    RECT,
    LINE,
    HIGHLIGHT,
    IMAGE
}

data class FontDescriptor(
    val id: String,
    val familyName: String,
    val displayName: String,
    val category: FontCategory,
    val source: FontSource,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val supportsDevanagari: Boolean = false,
    val assetPath: String? = null,
    val filePath: String? = null,
    val metricAliases: List<String> = emptyList()
)

data class OnlineFontSpec(
    val familyName: String,
    val displayName: String,
    val category: FontCategory,
    val supportsDevanagari: Boolean,
    val regularUrl: String,
    val boldUrl: String? = null,
    val italicUrl: String? = null,
    val description: String
)

/**
 * Every editable element uses normalized page coordinates [0f..1f] relative to the PDF page dimensions.
 * This guarantees 100% layout lock across zoom levels, screen DPIs, and exported PDF resolutions.
 */
data class PageElement(
    val id: String = UUID.randomUUID().toString(),
    val type: ElementType = ElementType.TEXT,
    val x: Float,              // left in [0..1]
    val y: Float,              // top in [0..1]
    val width: Float,          // width in [0..1]
    val height: Float,         // height in [0..1]
    val rotationDeg: Float = 0f,
    val zIndex: Int = 0,
    val locked: Boolean = false,

    // Text properties
    val text: String = "",
    val originalText: String = "",
    val fontFamily: String = "Arimo",
    val detectedFontLabel: String = "Auto",
    val fontMatchConfidence: Float = 0.9f,
    val fontSizePt: Float = 12f,
    val lineHeightMult: Float = 1.15f,
    val letterSpacingEm: Float = 0f,
    val scaleXOverride: Float = 1f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val textAlign: TextAlignMode = TextAlignMode.LEFT,
    val fitMode: FitMode = FitMode.AUTO_SCALE_X,
    val textColor: Int = 0xFF141414.toInt(),
    val baselineRatio: Float = 0.80f, // baseline Y inside box height

    // Patch / Background Inpainting (hides original scanned glyphs seamlessly!)
    val patchEnabled: Boolean = true,
    val patchColor: Int = 0xFFFFFFFF.toInt(),
    val patchPaddingNorm: Float = 0.002f,

    // Shape / Line / Highlight properties
    val strokeColor: Int = 0xFF141414.toInt(),
    val strokeWidthPt: Float = 1.2f,
    val fillColor: Int = 0xFFFFFFFF.toInt(),
    val opacity: Float = 1f,
    val cornerRadiusPt: Float = 0f,
    val isDashed: Boolean = false,

    // Image / Stamp / Signature
    val imagePath: String? = null,

    // Metadata
    val fromEmbeddedPdf: Boolean = false,
    val isModified: Boolean = false,
    val originalPdfFontName: String? = null,
    val isOcrSearchOnly: Boolean = false // Hidden OCR layer for searchable export without altering visual
)

data class DocumentPage(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int,
    val widthPt: Float = 595.28f,   // Standard A4 width in pt
    val heightPt: Float = 841.89f,  // Standard A4 height in pt
    val sourceKind: String = "PDF", // PDF, IMAGE, BLANK
    val sourcePath: String,         // Local PDF or image file path
    val sourcePageIndex: Int = 0,   // Page index inside sourcePath PDF
    val rotationDeg: Int = 0,
    val scanFilter: ScanFilter = ScanFilter.ORIGINAL,
    val ocrCompleted: Boolean = false,
    val ocrLanguageUsed: String = "",
    val elements: List<PageElement> = emptyList()
)

data class SnapGuide(
    val isVertical: Boolean,
    val position: Float, // normalized [0..1]
    val colorArgb: Int = 0xFF00C2E0.toInt()
)

data class EditorDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val pages: List<DocumentPage> = emptyList(),
    val embeddedFontFamilies: List<String> = emptyList()
)

data class FontSetupState(
    val isReady: Boolean = false,
    val statusText: String = "Preparing fonts...",
    val bundledCount: Int = 0,
    val systemCount: Int = 0,
    val embeddedCount: Int = 0,
    val customCount: Int = 0,
    val totalCount: Int = 0
)

data class DetectedFontMatch(
    val fontFamily: String,
    val isBold: Boolean,
    val isItalic: Boolean,
    val estimatedSizePt: Float,
    val confidence: Float,
    val reason: String,
    val suggestedOnlineFont: OnlineFontSpec? = null
)
