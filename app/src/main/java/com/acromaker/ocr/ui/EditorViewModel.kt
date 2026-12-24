package com.acromaker.ocr.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acromaker.ocr.AcroMakerApp
import com.acromaker.ocr.engine.OcrEngine
import com.acromaker.ocr.engine.PdfEngine
import com.acromaker.ocr.engine.VisualFontDetector
import com.acromaker.ocr.export.PdfExporter
import com.acromaker.ocr.export.ProjectStore
import com.acromaker.ocr.model.DocumentPage
import com.acromaker.ocr.model.EditorDocument
import com.acromaker.ocr.model.EditorTool
import com.acromaker.ocr.model.ElementType
import com.acromaker.ocr.model.FitMode
import com.acromaker.ocr.model.OcrScriptMode
import com.acromaker.ocr.model.OnlineFontSpec
import com.acromaker.ocr.model.PageElement
import com.acromaker.ocr.model.ScanFilter
import com.acromaker.ocr.model.SnapGuide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    val fontVault = (app as AcroMakerApp).fontVault

    private val _savedProjects = MutableStateFlow<List<EditorDocument>>(emptyList())
    val savedProjects: StateFlow<List<EditorDocument>> = _savedProjects.asStateFlow()

    private val _document = MutableStateFlow<EditorDocument?>(null)
    val document: StateFlow<EditorDocument?> = _document.asStateFlow()

    private val _currentPageIndex = MutableStateFlow(0)
    val currentPageIndex: StateFlow<Int> = _currentPageIndex.asStateFlow()

    private val _currentPageBitmap = MutableStateFlow<Bitmap?>(null)
    val currentPageBitmap: StateFlow<Bitmap?> = _currentPageBitmap.asStateFlow()

    private val _selectedElementId = MutableStateFlow<String?>(null)
    val selectedElementId: StateFlow<String?> = _selectedElementId.asStateFlow()

    private val _activeTool = MutableStateFlow(EditorTool.TEXT_EDIT)
    val activeTool: StateFlow<EditorTool> = _activeTool.asStateFlow()

    private val _ocrScriptMode = MutableStateFlow(OcrScriptMode.AUTO_ALL)
    val ocrScriptMode: StateFlow<OcrScriptMode> = _ocrScriptMode.asStateFlow()

    private val _showRulers = MutableStateFlow(true)
    val showRulers: StateFlow<Boolean> = _showRulers.asStateFlow()

    private val _showMargins = MutableStateFlow(true)
    val showMargins: StateFlow<Boolean> = _showMargins.asStateFlow()

    private val _showAllBoxes = MutableStateFlow(true)
    val showAllBoxes: StateFlow<Boolean> = _showAllBoxes.asStateFlow()

    private val _snapEnabled = MutableStateFlow(true)
    val snapEnabled: StateFlow<Boolean> = _snapEnabled.asStateFlow()

    private val _positionLockMode = MutableStateFlow(true) // Zero-shift default ON!
    val positionLockMode: StateFlow<Boolean> = _positionLockMode.asStateFlow()

    private val _activeSnapGuides = MutableStateFlow<List<SnapGuide>>(emptyList())
    val activeSnapGuides: StateFlow<List<SnapGuide>> = _activeSnapGuides.asStateFlow()

    private val _busyMessage = MutableStateFlow<String?>(null)
    val busyMessage: StateFlow<String?> = _busyMessage.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    // Full Undo / Redo stacks storing document snapshots
    private val undoStack = ArrayDeque<EditorDocument>()
    private val redoStack = ArrayDeque<EditorDocument>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    // Track last exported file for Share / Print
    private val _lastExportFile = MutableStateFlow<File?>(null)
    val lastExportFile: StateFlow<File?> = _lastExportFile.asStateFlow()

    init {
        viewModelScope.launch {
            fontVault.initializeAutoSetup()
            refreshSavedProjects()
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun setTool(tool: EditorTool) {
        _activeTool.value = tool
        when (tool) {
            EditorTool.EYEDROPPER_FG -> showToast("Tap anywhere on the page to pick text color")
            EditorTool.EYEDROPPER_BG -> showToast("Tap paper background to pick patch color")
            EditorTool.ADD_TEXT -> showToast("Tap on page to place a new PageMaker text frame")
            EditorTool.ADD_RECT -> showToast("Tap on page to insert whiteout / shape box")
            EditorTool.ADD_LINE -> showToast("Tap on page to insert rule line")
            EditorTool.HIGHLIGHT -> showToast("Tap on page to add highlight bar")
            else -> {}
        }
    }

    fun setOcrScriptMode(mode: OcrScriptMode) {
        _ocrScriptMode.value = mode
    }

    fun toggleRulers() { _showRulers.value = !_showRulers.value }
    fun toggleMargins() { _showMargins.value = !_showMargins.value }
    fun toggleShowAllBoxes() { _showAllBoxes.value = !_showAllBoxes.value }
    fun toggleSnap() { _snapEnabled.value = !_snapEnabled.value }
    fun togglePositionLock() {
        _positionLockMode.value = !_positionLockMode.value
        showToast(if (_positionLockMode.value) "Position Lock ON (Zero-shift editing)" else "Free Move ON (PageMaker drag mode)")
    }

    fun selectElement(id: String?) {
        _selectedElementId.value = id
    }

    fun setSnapGuides(guides: List<SnapGuide>) {
        _activeSnapGuides.value = guides
    }

    fun refreshSavedProjects() {
        viewModelScope.launch {
            _savedProjects.value = ProjectStore.listSavedDocuments(getApplication())
        }
    }

    fun closeDocument() {
        _document.value?.let { doc ->
            viewModelScope.launch {
                ProjectStore.saveDocument(getApplication(), doc)
                refreshSavedProjects()
            }
        }
        _document.value = null
        _currentPageBitmap.value = null
        _selectedElementId.value = null
        undoStack.clear()
        redoStack.clear()
        updateUndoRedoFlags()
    }

    fun openSavedProject(doc: EditorDocument) {
        undoStack.clear()
        redoStack.clear()
        updateUndoRedoFlags()
        _document.value = doc
        _currentPageIndex.value = 0
        _selectedElementId.value = null
        renderCurrentPage(autoRecognizeIfEmpty = false)
    }

    fun deleteSavedProject(docId: String) {
        ProjectStore.deleteDocument(getApplication(), docId)
        refreshSavedProjects()
    }

    fun openPdfUri(uri: Uri) {
        viewModelScope.launch {
            _busyMessage.value = "Opening PDF & auto-extracting fonts..."
            val name = queryFileName(uri) ?: "Document.pdf"
            val result = PdfEngine.openPdfFromUri(getApplication(), uri, name, fontVault)
            _busyMessage.value = null
            result.onSuccess { doc ->
                undoStack.clear()
                redoStack.clear()
                updateUndoRedoFlags()
                _document.value = doc
                _currentPageIndex.value = 0
                _selectedElementId.value = null
                val embMsg = if (doc.embeddedFontFamilies.isNotEmpty()) {
                    " • ${doc.embeddedFontFamilies.size} PDF font(s) auto-installed!"
                } else ""
                showToast("Opened ${doc.title}$embMsg")
                renderCurrentPage(autoRecognizeIfEmpty = true)
                ProjectStore.saveDocument(getApplication(), doc)
            }.onFailure { err ->
                showToast("Error opening PDF: ${err.message}")
            }
        }
    }

    fun openImageUri(uri: Uri, title: String = "Scanned Page") {
        viewModelScope.launch {
            _busyMessage.value = "Importing scan..."
            val result = PdfEngine.createDocumentFromImageUri(getApplication(), uri, title)
            _busyMessage.value = null
            result.onSuccess { doc ->
                undoStack.clear()
                redoStack.clear()
                updateUndoRedoFlags()
                _document.value = doc
                _currentPageIndex.value = 0
                _selectedElementId.value = null
                renderCurrentPage(autoRecognizeIfEmpty = true)
                ProjectStore.saveDocument(getApplication(), doc)
            }.onFailure { err ->
                showToast("Image import failed: ${err.message}")
            }
        }
    }

    fun openBlankDocument() {
        viewModelScope.launch {
            val blank = PdfEngine.createBlankPage(getApplication(), 0)
            val doc = EditorDocument(title = "New PageMaker Doc", pages = listOf(blank))
            undoStack.clear()
            redoStack.clear()
            updateUndoRedoFlags()
            _document.value = doc
            _currentPageIndex.value = 0
            _selectedElementId.value = null
            _activeTool.value = EditorTool.ADD_TEXT
            renderCurrentPage(autoRecognizeIfEmpty = false)
            ProjectStore.saveDocument(getApplication(), doc)
        }
    }

    fun openDemoInvoice() {
        viewModelScope.launch {
            _busyMessage.value = "Creating English + हिन्दी Demo PDF..."
            val doc = PdfEngine.generateSampleDemoDocument(getApplication(), fontVault)
            _busyMessage.value = null
            undoStack.clear()
            redoStack.clear()
            updateUndoRedoFlags()
            _document.value = doc
            _currentPageIndex.value = 0
            _selectedElementId.value = null
            _activeTool.value = EditorTool.TEXT_EDIT
            renderCurrentPage(autoRecognizeIfEmpty = true)
            ProjectStore.saveDocument(getApplication(), doc)
        }
    }

    fun goToPage(index: Int) {
        val doc = _document.value ?: return
        if (index !in doc.pages.indices || index == _currentPageIndex.value) return
        _currentPageIndex.value = index
        _selectedElementId.value = null
        renderCurrentPage(autoRecognizeIfEmpty = true)
    }

    private fun renderCurrentPage(autoRecognizeIfEmpty: Boolean) {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value.coerceIn(0, (doc.pages.size - 1).coerceAtLeast(0))
        val page = doc.pages.getOrNull(idx) ?: return
        viewModelScope.launch {
            _busyMessage.value = "Rendering page ${idx + 1}..."
            val bmp = PdfEngine.renderPageBitmap(page, targetWidthPx = 1440)
            _currentPageBitmap.value = bmp
            _busyMessage.value = null
            if (autoRecognizeIfEmpty && bmp != null && !page.ocrCompleted && page.sourceKind != "BLANK") {
                runSmartRecognize(forceOcrOnly = false)
            }
        }
    }

    /**
     * Acrobat DC Smart Recognition:
     * 1. On born-digital PDFs, extracts REAL text, exact coordinates, exact embedded font names, sizes & colors!
     * 2. If page is scanned / image (or few native text lines found), runs offline dual-script ML Kit OCR
     *    (Latin + Devanagari Hindi) + Visual Font Characteristic Detection + exact patch/ink color sampling!
     */
    fun runSmartRecognize(forceOcrOnly: Boolean = false) {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        val bmp = _currentPageBitmap.value ?: return

        viewModelScope.launch {
            _busyMessage.value = if (forceOcrOnly) {
                "Running Offline OCR (${_ocrScriptMode.value.label})..."
            } else {
                "Detecting text, exact fonts & layout boxes..."
            }

            val detected = mutableListOf<PageElement>()
            var modeLabel = ""

            if (!forceOcrOnly && page.sourceKind == "PDF") {
                val native = PdfEngine.extractNativePdfTextElements(page, bmp, fontVault)
                if (native.size >= 2) {
                    detected.addAll(native)
                    modeLabel = "PDF Exact Fonts (${native.size} boxes)"
                }
            }

            if (detected.isEmpty()) {
                val ocr = OcrEngine.recognizePageToElements(
                    bitmap = bmp,
                    pageWidthPt = page.widthPt,
                    pageHeightPt = page.heightPt,
                    scriptMode = _ocrScriptMode.value,
                    fontVault = fontVault
                )
                detected.addAll(ocr)
                modeLabel = "OCR ${_ocrScriptMode.value.label} (${ocr.size} boxes)"
            }

            // Preserve any non-text PageMaker elements the user already added (rects, lines, images, custom text)
            val keptCustom = page.elements.filter {
                it.type != ElementType.TEXT || it.isModified || it.originalText.isEmpty()
            }
            val merged = if (keptCustom.isNotEmpty() && forceOcrOnly) {
                keptCustom
            } else {
                detected + page.elements.filter { it.type != ElementType.TEXT }
            }

            val updatedPage = page.copy(
                elements = merged,
                ocrCompleted = true,
                ocrLanguageUsed = modeLabel
            )
            val updatedDoc = doc.copy(
                pages = doc.pages.mapIndexed { i, p -> if (i == idx) updatedPage else p },
                updatedAt = System.currentTimeMillis()
            )
            _document.value = updatedDoc
            _busyMessage.value = null
            ProjectStore.saveDocument(getApplication(), updatedDoc)
            showToast(
                if (detected.isEmpty()) "No text found on this page"
                else "Ready! $modeLabel — tap any line to edit"
            )
        }
    }

    fun runOcrAllPages() {
        val doc = _document.value ?: return
        viewModelScope.launch {
            var curDoc = doc
            for (i in curDoc.pages.indices) {
                _busyMessage.value = "OCR Page ${i + 1} of ${curDoc.pages.size}..."
                val page = curDoc.pages[i]
                if (page.sourceKind == "BLANK") continue
                val bmp = PdfEngine.renderPageBitmap(page, 1300) ?: continue
                val native = if (page.sourceKind == "PDF") PdfEngine.extractNativePdfTextElements(page, bmp, fontVault) else emptyList()
                val found = if (native.size >= 2) native else OcrEngine.recognizePageToElements(
                    bmp, page.widthPt, page.heightPt, _ocrScriptMode.value, fontVault
                )
                bmp.recycle()
                val updatedPage = page.copy(
                    elements = found + page.elements.filter { it.type != ElementType.TEXT },
                    ocrCompleted = true,
                    ocrLanguageUsed = if (native.size >= 2) "PDF Native" else "OCR ${_ocrScriptMode.value.label}"
                )
                curDoc = curDoc.copy(
                    pages = curDoc.pages.mapIndexed { idx, p -> if (idx == i) updatedPage else p }
                )
            }
            _document.value = curDoc
            _busyMessage.value = null
            ProjectStore.saveDocument(getApplication(), curDoc)
            showToast("All ${curDoc.pages.size} pages recognized & ready to edit!")
        }
    }

    fun pushUndoSnapshot() {
        val doc = _document.value ?: return
        undoStack.addLast(doc)
        while (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        updateUndoRedoFlags()
    }

    fun undo() {
        val cur = _document.value ?: return
        if (undoStack.isEmpty()) return
        redoStack.addLast(cur)
        val prev = undoStack.removeLast()
        _document.value = prev
        updateUndoRedoFlags()
        saveAsync(prev)
    }

    fun redo() {
        val cur = _document.value ?: return
        if (redoStack.isEmpty()) return
        undoStack.addLast(cur)
        val next = redoStack.removeLast()
        _document.value = next
        updateUndoRedoFlags()
        saveAsync(next)
    }

    private fun updateUndoRedoFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    fun getCurrentPage(): DocumentPage? =
        _document.value?.pages?.getOrNull(_currentPageIndex.value)

    fun getSelectedElement(): PageElement? {
        val id = _selectedElementId.value ?: return null
        return getCurrentPage()?.elements?.firstOrNull { it.id == id }
    }

    fun updateElement(updated: PageElement, recordUndo: Boolean = true) {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        if (recordUndo) pushUndoSnapshot()
        val newElements = page.elements.map { if (it.id == updated.id) updated else it }
        val newDoc = doc.copy(
            pages = doc.pages.mapIndexed { i, p -> if (i == idx) p.copy(elements = newElements) else p },
            updatedAt = System.currentTimeMillis()
        )
        _document.value = newDoc
        saveAsync(newDoc)
    }

    fun updateElementLiveNoUndo(updated: PageElement) {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        val newElements = page.elements.map { if (it.id == updated.id) updated else it }
        _document.value = doc.copy(
            pages = doc.pages.mapIndexed { i, p -> if (i == idx) p.copy(elements = newElements) else p }
        )
    }

    fun commitCurrentStateForSave() {
        _document.value?.let { saveAsync(it) }
    }

    fun addElementAt(normX: Float, normY: Float, tool: EditorTool) {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        val maxZ = (page.elements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val bmp = _currentPageBitmap.value
        val sampledBg = if (bmp != null) {
            val px = (normX * bmp.width).toInt().coerceIn(0, bmp.width - 1)
            val py = (normY * bmp.height).toInt().coerceIn(0, bmp.height - 1)
            bmp.getPixel(px, py)
        } else Color.WHITE

        val newEl = when (tool) {
            EditorTool.ADD_TEXT -> PageElement(
                type = ElementType.TEXT,
                x = normX.coerceIn(0.02f, 0.65f),
                y = normY.coerceIn(0.02f, 0.90f),
                width = 0.34f,
                height = 0.045f,
                zIndex = maxZ,
                text = "New Text Frame",
                originalText = "",
                fontFamily = "Arimo",
                detectedFontLabel = "Manual PageMaker Frame",
                fontSizePt = 13f,
                fitMode = FitMode.FREE_FLOW,
                textColor = if (VisualFontDetector.isDarkColor(sampledBg)) Color.WHITE else Color.rgb(20, 22, 26),
                patchEnabled = false,
                patchColor = sampledBg,
                isModified = true
            )
            EditorTool.ADD_RECT -> PageElement(
                type = ElementType.RECT,
                x = normX.coerceIn(0.02f, 0.72f),
                y = normY.coerceIn(0.02f, 0.88f),
                width = 0.25f,
                height = 0.06f,
                zIndex = maxZ,
                fillColor = sampledBg,
                strokeColor = Color.TRANSPARENT,
                strokeWidthPt = 0f,
                opacity = 1f
            )
            EditorTool.ADD_LINE -> PageElement(
                type = ElementType.LINE,
                x = normX.coerceIn(0.02f, 0.60f),
                y = normY.coerceIn(0.02f, 0.96f),
                width = 0.36f,
                height = 0.014f,
                zIndex = maxZ,
                strokeColor = Color.rgb(217, 38, 46),
                strokeWidthPt = 2f
            )
            EditorTool.HIGHLIGHT -> PageElement(
                type = ElementType.HIGHLIGHT,
                x = normX.coerceIn(0.02f, 0.65f),
                y = normY.coerceIn(0.02f, 0.94f),
                width = 0.30f,
                height = 0.028f,
                zIndex = maxZ,
                fillColor = Color.rgb(255, 232, 68),
                opacity = 0.40f
            )
            else -> return
        }

        pushUndoSnapshot()
        val updatedPage = page.copy(elements = page.elements + newEl)
        val newDoc = doc.copy(
            pages = doc.pages.mapIndexed { i, p -> if (i == idx) updatedPage else p },
            updatedAt = System.currentTimeMillis()
        )
        _document.value = newDoc
        _selectedElementId.value = newEl.id
        _activeTool.value = EditorTool.SELECT
        saveAsync(newDoc)
    }

    fun addImageElementFromUri(uri: Uri) {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val dest = File(PdfEngine.workspaceDir(getApplication()), "stamp_${System.currentTimeMillis()}.png")
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { out -> input.copyTo(out) }
                    }
                    dest.absolutePath
                }.getOrNull()
            } ?: return@launch

            val maxZ = (page.elements.maxOfOrNull { it.zIndex } ?: 0) + 1
            val el = PageElement(
                type = ElementType.IMAGE,
                x = 0.32f,
                y = 0.40f,
                width = 0.28f,
                height = 0.14f,
                zIndex = maxZ,
                imagePath = savedPath,
                opacity = 1f
            )
            pushUndoSnapshot()
            val updated = page.copy(elements = page.elements + el)
            val newDoc = doc.copy(pages = doc.pages.mapIndexed { i, p -> if (i == idx) updated else p })
            _document.value = newDoc
            _selectedElementId.value = el.id
            _activeTool.value = EditorTool.SELECT
            saveAsync(newDoc)
            showToast("Image / signature added — drag & resize like PageMaker!")
        }
    }

    fun sampleColorAt(normX: Float, normY: Float, forBackground: Boolean) {
        val bmp = _currentPageBitmap.value ?: return
        val sel = getSelectedElement() ?: run {
            showToast("Select a text frame first")
            return
        }
        val px = (normX * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val py = (normY * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val picked = bmp.getPixel(px, py)
        if (forBackground) {
            updateElement(sel.copy(patchColor = picked, patchEnabled = true))
            showToast("Patch background color sampled")
        } else {
            updateElement(sel.copy(textColor = picked, isModified = true))
            showToast("Text ink color sampled")
        }
        _activeTool.value = EditorTool.TEXT_EDIT
    }

    fun duplicateSelected() {
        val sel = getSelectedElement() ?: return
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        val copy = sel.copy(
            id = UUID.randomUUID().toString(),
            x = (sel.x + 0.025f).coerceAtMost(0.95f - sel.width.coerceAtMost(0.9f)),
            y = (sel.y + 0.025f).coerceAtMost(0.95f - sel.height.coerceAtMost(0.9f)),
            zIndex = (page.elements.maxOfOrNull { it.zIndex } ?: 0) + 1,
            originalText = "",
            isModified = true
        )
        pushUndoSnapshot()
        val newPage = page.copy(elements = page.elements + copy)
        val newDoc = doc.copy(pages = doc.pages.mapIndexed { i, p -> if (i == idx) newPage else p })
        _document.value = newDoc
        _selectedElementId.value = copy.id
        saveAsync(newDoc)
    }

    fun deleteSelected() {
        val sel = getSelectedElement() ?: return
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        pushUndoSnapshot()
        // If it's an OCR/PDF box from the original scan, offer clean whiteout removal by blanking & patching it!
        val newElements = if (sel.originalText.isNotEmpty() && sel.type == ElementType.TEXT) {
            page.elements.map {
                if (it.id == sel.id) it.copy(text = "", isModified = true, patchEnabled = true) else it
            }
        } else {
            page.elements.filterNot { it.id == sel.id }
        }
        val newDoc = doc.copy(pages = doc.pages.mapIndexed { i, p -> if (i == idx) p.copy(elements = newElements) else p })
        _document.value = newDoc
        _selectedElementId.value = null
        saveAsync(newDoc)
    }

    fun bringSelectedForward() {
        val sel = getSelectedElement() ?: return
        val maxZ = (getCurrentPage()?.elements?.maxOfOrNull { it.zIndex } ?: 0) + 1
        updateElement(sel.copy(zIndex = maxZ))
    }

    fun sendSelectedBackward() {
        val sel = getSelectedElement() ?: return
        val minZ = (getCurrentPage()?.elements?.minOfOrNull { it.zIndex } ?: 0) - 1
        updateElement(sel.copy(zIndex = minZ))
    }

    fun findAndReplace(findText: String, replaceText: String, allPages: Boolean, matchCase: Boolean): Int {
        if (findText.isEmpty()) return 0
        val doc = _document.value ?: return 0
        var count = 0
        val updatedPages = doc.pages.mapIndexed { pIdx, page ->
            if (!allPages && pIdx != _currentPageIndex.value) return@mapIndexed page
            val els = page.elements.map { el ->
                if (el.type == ElementType.TEXT && el.text.contains(findText, ignoreCase = !matchCase)) {
                    val replaced = el.text.replace(findText, replaceText, ignoreCase = !matchCase)
                    if (replaced != el.text) {
                        count++
                        el.copy(text = replaced, isModified = true, patchEnabled = true)
                    } else el
                } else el
            }
            page.copy(elements = els)
        }
        if (count > 0) {
            pushUndoSnapshot()
            val newDoc = doc.copy(pages = updatedPages, updatedAt = System.currentTimeMillis())
            _document.value = newDoc
            saveAsync(newDoc)
            showToast("Replaced in $count block(s) — fonts & layout preserved!")
        } else {
            showToast("No match found for \"$findText\"")
        }
        return count
    }

    fun applyScanFilter(filter: ScanFilter) {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        pushUndoSnapshot()
        val newDoc = doc.copy(pages = doc.pages.mapIndexed { i, p -> if (i == idx) p.copy(scanFilter = filter) else p })
        _document.value = newDoc
        renderCurrentPage(autoRecognizeIfEmpty = false)
        saveAsync(newDoc)
        showToast("Scan filter: ${filter.label}")
    }

    fun rotateCurrentPage() {
        val doc = _document.value ?: return
        val idx = _currentPageIndex.value
        val page = doc.pages.getOrNull(idx) ?: return
        pushUndoSnapshot()
        val rot = (page.rotationDeg + 90) % 360
        val swapped = page.copy(rotationDeg = rot, widthPt = page.heightPt, heightPt = page.widthPt)
        val newDoc = doc.copy(pages = doc.pages.mapIndexed { i, p -> if (i == idx) swapped else p })
        _document.value = newDoc
        renderCurrentPage(autoRecognizeIfEmpty = false)
        saveAsync(newDoc)
    }

    fun addBlankPage() {
        val doc = _document.value ?: return
        pushUndoSnapshot()
        val newPage = PdfEngine.createBlankPage(getApplication(), doc.pages.size)
        val newDoc = doc.copy(pages = doc.pages + newPage)
        _document.value = newDoc
        _currentPageIndex.value = newDoc.pages.lastIndex
        _selectedElementId.value = null
        renderCurrentPage(autoRecognizeIfEmpty = false)
        saveAsync(newDoc)
        showToast("Added blank A4 page")
    }

    fun appendScannedImagePage(uri: Uri) {
        val doc = _document.value ?: return
        viewModelScope.launch {
            _busyMessage.value = "Adding scanned page..."
            val res = PdfEngine.appendImagePage(getApplication(), uri, doc.pages.size)
            _busyMessage.value = null
            res.onSuccess { p ->
                pushUndoSnapshot()
                val newDoc = doc.copy(pages = doc.pages + p)
                _document.value = newDoc
                _currentPageIndex.value = newDoc.pages.lastIndex
                _selectedElementId.value = null
                renderCurrentPage(autoRecognizeIfEmpty = true)
                saveAsync(newDoc)
            }.onFailure { showToast("Failed: ${it.message}") }
        }
    }

    fun deleteCurrentPage() {
        val doc = _document.value ?: return
        if (doc.pages.size <= 1) {
            showToast("Cannot delete the only remaining page")
            return
        }
        pushUndoSnapshot()
        val idx = _currentPageIndex.value
        val remaining = doc.pages.filterIndexed { i, _ -> i != idx }.mapIndexed { i, p -> p.copy(pageIndex = i) }
        val newDoc = doc.copy(pages = remaining)
        _document.value = newDoc
        _currentPageIndex.value = idx.coerceAtMost(remaining.lastIndex)
        _selectedElementId.value = null
        renderCurrentPage(autoRecognizeIfEmpty = false)
        saveAsync(newDoc)
    }

    fun renameDocument(newTitle: String) {
        val doc = _document.value ?: return
        val clean = newTitle.trim().ifBlank { return }
        val updated = doc.copy(title = clean, updatedAt = System.currentTimeMillis())
        _document.value = updated
        saveAsync(updated)
    }

    fun installOnlineFont(spec: OnlineFontSpec, applyToSelected: Boolean = false) {
        viewModelScope.launch {
            _busyMessage.value = "Auto-installing ${spec.displayName}..."
            val res = fontVault.downloadAndInstallOnlineFont(spec)
            _busyMessage.value = null
            res.onSuccess { msg ->
                showToast(msg)
                if (applyToSelected) {
                    getSelectedElement()?.let { sel ->
                        updateElement(sel.copy(fontFamily = spec.familyName, isModified = true))
                    }
                }
            }.onFailure { err ->
                showToast("Install failed: ${err.message}")
            }
        }
    }

    fun importCustomFont(uri: Uri) {
        viewModelScope.launch {
            _busyMessage.value = "Installing custom font..."
            val res = fontVault.importFontFromUri(uri)
            _busyMessage.value = null
            res.onSuccess { desc ->
                showToast("Installed ${desc.familyName} — ready for auto-detect & edit!")
            }.onFailure { err ->
                showToast("Font import error: ${err.message}")
            }
        }
    }

    fun exportPdf(searchable: Boolean, shareAfter: Boolean = true, printAfter: Boolean = false) {
        val doc = _document.value ?: return
        viewModelScope.launch {
            _busyMessage.value = if (searchable) "Building Searchable PDF + Fonts..." else "Exporting Edited PDF..."
            val res = PdfExporter.exportSearchablePdf(
                context = getApplication(),
                document = doc,
                fontVault = fontVault,
                includeSearchableTextLayer = searchable
            )
            _busyMessage.value = null
            res.onSuccess { file ->
                _lastExportFile.value = file
                showToast("Saved ${file.name} (${file.length() / 1024} KB)")
                when {
                    printAfter -> PdfExporter.printPdfFile(getApplication(), file, doc.title)
                    shareAfter -> PdfExporter.shareFile(getApplication(), file, "application/pdf")
                }
            }.onFailure { err ->
                showToast("Export failed: ${err.message}")
            }
        }
    }

    fun exportCurrentPagePng() {
        val doc = _document.value ?: return
        val page = getCurrentPage() ?: return
        viewModelScope.launch {
            _busyMessage.value = "Exporting PNG..."
            val res = PdfExporter.exportPageAsPng(getApplication(), page, doc.title, fontVault)
            _busyMessage.value = null
            res.onSuccess { file ->
                showToast("PNG ready: ${file.name}")
                PdfExporter.shareFile(getApplication(), file, "image/png")
            }.onFailure { showToast("PNG export failed: ${it.message}") }
        }
    }

    fun exportAllText() {
        val doc = _document.value ?: return
        viewModelScope.launch {
            _busyMessage.value = "Extracting OCR text..."
            val res = PdfExporter.exportExtractedText(getApplication(), doc)
            _busyMessage.value = null
            res.onSuccess { file ->
                showToast("Text exported: ${file.name}")
                PdfExporter.shareFile(getApplication(), file, "text/plain")
            }.onFailure { showToast("Text export failed: ${it.message}") }
        }
    }

    private fun saveAsync(doc: EditorDocument) {
        viewModelScope.launch {
            ProjectStore.saveDocument(getApplication(), doc)
        }
    }

    private fun queryFileName(uri: Uri): String? {
        return try {
            getApplication<Application>().contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Throwable) {
            null
        }
    }
}
