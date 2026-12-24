package com.acromaker.ocr

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.acromaker.ocr.model.EditorTool
import com.acromaker.ocr.model.ElementType
import com.acromaker.ocr.model.PageElement
import com.acromaker.ocr.model.ScanFilter
import com.acromaker.ocr.ui.AcroMakerTheme
import com.acromaker.ocr.ui.EditorViewModel
import com.acromaker.ocr.ui.ExportAndToolsSheet
import com.acromaker.ocr.ui.FindReplaceDialog
import com.acromaker.ocr.ui.FontVaultSheet
import com.acromaker.ocr.ui.HomeScreen
import com.acromaker.ocr.ui.InlineTextEditDialog
import com.acromaker.ocr.ui.InspectorPropertiesSheet
import com.acromaker.ocr.ui.PageMakerCanvas
import com.acromaker.ocr.ui.PageStripBar
import com.acromaker.ocr.ui.StudioColors
import java.io.File

class MainActivity : ComponentActivity() {

    private val vm: EditorViewModel by viewModels()
    private var pendingCameraUri: Uri? = null
    private var appendImageMode = false

    private val pdfPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            vm.openPdfUri(it)
        }
    }

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            if (appendImageMode) vm.appendScannedImagePage(it) else vm.openImageUri(it)
        }
    }

    private val stampPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { vm.addImageElementFromUri(it) }
    }

    private val fontPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importCustomFont(it) }
    }

    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) {
            pendingCameraUri?.let { uri ->
                if (vm.document.value != null && appendImageMode) {
                    vm.appendScannedImagePage(uri)
                } else {
                    vm.openImageUri(uri, "Camera_Scan_${System.currentTimeMillis() % 10000}")
                }
            }
        }
    }

    private fun launchCamera(appendToDoc: Boolean) {
        appendImageMode = appendToDoc
        runCatching {
            val file = File(cacheDir, "cam_scan_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(this, "Camera unavailable: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            AcroMakerTheme {
                val doc by vm.document.collectAsState()
                val pageIdx by vm.currentPageIndex.collectAsState()
                val pageBitmap by vm.currentPageBitmap.collectAsState()
                val selectedId by vm.selectedElementId.collectAsState()
                val activeTool by vm.activeTool.collectAsState()
                val fontSetup by vm.fontVault.setupState.collectAsState()
                val savedProjects by vm.savedProjects.collectAsState()
                val showRulers by vm.showRulers.collectAsState()
                val showMargins by vm.showMargins.collectAsState()
                val showAllBoxes by vm.showAllBoxes.collectAsState()
                val snapEnabled by vm.snapEnabled.collectAsState()
                val positionLock by vm.positionLockMode.collectAsState()
                val snapGuides by vm.activeSnapGuides.collectAsState()
                val busyMsg by vm.busyMessage.collectAsState()
                val toastMsg by vm.toastMessage.collectAsState()
                val canUndo by vm.canUndo.collectAsState()
                val canRedo by vm.canRedo.collectAsState()
                val ocrScript by vm.ocrScriptMode.collectAsState()

                var showFontSheet by remember { mutableStateOf(false) }
                var showInspectorSheet by remember { mutableStateOf(false) }
                var showExportSheet by remember { mutableStateOf(false) }
                var showFindReplace by remember { mutableStateOf(false) }
                var showRenameDialog by remember { mutableStateOf(false) }
                var editingTextElement by remember { mutableStateOf<PageElement?>(null) }

                LaunchedEffect(toastMsg) {
                    toastMsg?.let {
                        Toast.makeText(this@MainActivity, it, Toast.LENGTH_SHORT).show()
                        vm.clearToast()
                    }
                }

                Surface(modifier = Modifier.fillMaxSize(), color = StudioColors.BgRoot) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val activeDoc = doc
                        if (activeDoc == null) {
                            HomeScreen(
                                fontSetup = fontSetup,
                                savedProjects = savedProjects,
                                onOpenPdf = { pdfPicker.launch(arrayOf("application/pdf")) },
                                onScanCamera = { launchCamera(appendToDoc = false) },
                                onImportImage = {
                                    appendImageMode = false
                                    imagePicker.launch("image/*")
                                },
                                onNewBlank = { vm.openBlankDocument() },
                                onTryDemoInvoice = { vm.openDemoInvoice() },
                                onOpenFontVault = { showFontSheet = true },
                                onOpenSavedProject = { vm.openSavedProject(it) },
                                onDeleteProject = { vm.deleteSavedProject(it) },
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                            )
                        } else {
                            val currentPage = activeDoc.pages.getOrNull(pageIdx)
                            val selectedEl = currentPage?.elements?.firstOrNull { it.id == selectedId }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                            ) {
                                // Acrobat Studio Top Bar
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(StudioColors.BgChrome)
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { vm.closeDocument() }) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Home", tint = StudioColors.TextPrimary)
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { showRenameDialog = true }
                                    ) {
                                        Text(
                                            activeDoc.title,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = StudioColors.TextPrimary
                                        )
                                        Text(
                                            currentPage?.ocrLanguageUsed?.ifBlank { "Tap OCR or any text to edit" } ?: "",
                                            fontSize = 10.5.sp,
                                            color = StudioColors.PageMakerCyan,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { vm.undo() }, enabled = canUndo) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.Undo, "Undo",
                                            tint = if (canUndo) StudioColors.TextPrimary else StudioColors.TextMuted
                                        )
                                    }
                                    IconButton(onClick = { vm.redo() }, enabled = canRedo) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.Redo, "Redo",
                                            tint = if (canRedo) StudioColors.TextPrimary else StudioColors.TextMuted
                                        )
                                    }
                                    IconButton(onClick = { showFindReplace = true }) {
                                        Icon(Icons.Default.FindReplace, "Find & Replace", tint = StudioColors.TextPrimary)
                                    }
                                    Button(
                                        onClick = { showExportSheet = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AcrobatRed),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("OCR/PDF", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                // PageMaker Mini View Bar (Lock, Rulers, Margins, Boxes)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF1A1C21))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ToggleMiniPill(
                                        icon = if (positionLock) Icons.Default.Lock else Icons.Default.LockOpen,
                                        label = if (positionLock) "Locked" else "Free Move",
                                        active = positionLock,
                                        activeColor = StudioColors.GoldAccent
                                    ) { vm.togglePositionLock() }

                                    ToggleMiniPill(
                                        icon = Icons.Default.Straighten,
                                        label = "Rulers",
                                        active = showRulers
                                    ) { vm.toggleRulers() }

                                    ToggleMiniPill(
                                        icon = Icons.Default.GridOn,
                                        label = "Guides",
                                        active = showMargins
                                    ) { vm.toggleMargins() }

                                    ToggleMiniPill(
                                        icon = if (showAllBoxes) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        label = "Boxes",
                                        active = showAllBoxes
                                    ) { vm.toggleShowAllBoxes() }

                                    Spacer(Modifier.weight(1f))

                                    Text(
                                        "P${pageIdx + 1}/${activeDoc.pages.size}",
                                        fontSize = 11.sp,
                                        color = StudioColors.TextSecondary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                // Main 120Hz PageMaker Canvas
                                Box(modifier = Modifier.weight(1f)) {
                                    if (currentPage != null) {
                                        PageMakerCanvas(
                                            page = currentPage,
                                            pageBitmap = pageBitmap,
                                            fontVault = vm.fontVault,
                                            selectedElementId = selectedId,
                                            activeTool = activeTool,
                                            showRulers = showRulers,
                                            showMargins = showMargins,
                                            showAllBoxes = showAllBoxes,
                                            snapEnabled = snapEnabled,
                                            positionLockMode = positionLock,
                                            activeSnapGuides = snapGuides,
                                            onSelectElement = { vm.selectElement(it) },
                                            onEditTextElement = { editingTextElement = it },
                                            onTapAddElement = { nx, ny, t -> vm.addElementAt(nx, ny, t) },
                                            onEyedropperSample = { nx, ny, forBg -> vm.sampleColorAt(nx, ny, forBg) },
                                            onElementDragStart = { vm.pushUndoSnapshot() },
                                            onElementDragUpdate = { vm.updateElementLiveNoUndo(it) },
                                            onElementDragEnd = { vm.commitCurrentStateForSave() },
                                            onSnapGuidesChanged = { vm.setSnapGuides(it) }
                                        )
                                    }
                                }

                                // Contextual Quick Bar when an element is selected
                                if (selectedEl != null) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(StudioColors.BgPanel)
                                            .border(0.6.dp, StudioColors.PageMakerCyan.copy(alpha = 0.4f))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (selectedEl.type == ElementType.TEXT) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(StudioColors.AcrobatRed)
                                                    .clickable { editingTextElement = selectedEl }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.Edit, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Edit Text", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                                }
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(StudioColors.BgElevated)
                                                    .clickable { showFontSheet = true }
                                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    "${selectedEl.fontFamily} • ${selectedEl.fontSizePt}pt",
                                                    fontSize = 11.5.sp,
                                                    color = StudioColors.PageMakerCyan,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        } else {
                                            Text(
                                                "${selectedEl.type.name} selected — drag handles to resize",
                                                fontSize = 11.5.sp,
                                                color = StudioColors.TextSecondary,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(StudioColors.BgElevated)
                                                .clickable { showInspectorSheet = true }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Tune, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Style", fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }

                                // Page Strip if multi-page
                                if (activeDoc.pages.size > 1) {
                                    PageStripBar(
                                        pages = activeDoc.pages,
                                        currentIndex = pageIdx,
                                        onSelectPage = { vm.goToPage(it) },
                                        onAddPage = { vm.addBlankPage() }
                                    )
                                }

                                // Bottom PageMaker + Acrobat Tool Dock
                                LazyRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(StudioColors.BgChrome)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    item {
                                        DockToolItem(Icons.Default.TextFields, "Edit", activeTool == EditorTool.TEXT_EDIT) {
                                            vm.setTool(EditorTool.TEXT_EDIT)
                                        }
                                    }
                                    item {
                                        DockToolItem(Icons.Default.NearMe, "Move", activeTool == EditorTool.SELECT) {
                                            vm.setTool(EditorTool.SELECT)
                                        }
                                    }
                                    item {
                                        DockToolItem(Icons.Default.BorderColor, "+Text", activeTool == EditorTool.ADD_TEXT) {
                                            vm.setTool(EditorTool.ADD_TEXT)
                                        }
                                    }
                                    item {
                                        DockToolItem(Icons.Default.CropSquare, "Patch", activeTool == EditorTool.ADD_RECT) {
                                            vm.setTool(EditorTool.ADD_RECT)
                                        }
                                    }
                                    item {
                                        DockToolItem(Icons.Default.HorizontalRule, "Line", activeTool == EditorTool.ADD_LINE) {
                                            vm.setTool(EditorTool.ADD_LINE)
                                        }
                                    }
                                    item {
                                        DockToolItem(Icons.Default.AddPhotoAlternate, "Stamp", false) {
                                            stampPicker.launch("image/*")
                                        }
                                    }
                                    item {
                                        DockToolItem(Icons.Default.FontDownload, "Fonts", false) {
                                            showFontSheet = true
                                        }
                                    }
                                    item {
                                        DockToolItem(Icons.Default.MoreVert, "More", false) {
                                            showExportSheet = true
                                        }
                                    }
                                }
                            }

                            // Dialogs & Sheets
                            editingTextElement?.let { el ->
                                InlineTextEditDialog(
                                    element = el,
                                    fontVault = vm.fontVault,
                                    onOpenFontPicker = { showFontSheet = true },
                                    onSave = { newText ->
                                        vm.updateElement(el.copy(text = newText, isModified = true, patchEnabled = true))
                                        editingTextElement = null
                                    },
                                    onDismiss = { editingTextElement = null }
                                )
                            }

                            if (showInspectorSheet && selectedEl != null) {
                                InspectorPropertiesSheet(
                                    element = selectedEl,
                                    fontVault = vm.fontVault,
                                    onUpdate = { vm.updateElement(it, recordUndo = false) },
                                    onOpenFontPicker = { showFontSheet = true },
                                    onEyedropperFg = { vm.setTool(EditorTool.EYEDROPPER_FG) },
                                    onEyedropperBg = { vm.setTool(EditorTool.EYEDROPPER_BG) },
                                    onDuplicate = { vm.duplicateSelected() },
                                    onDelete = { vm.deleteSelected() },
                                    onBringFront = { vm.bringSelectedForward() },
                                    onSendBack = { vm.sendSelectedBackward() },
                                    onDismiss = {
                                        vm.commitCurrentStateForSave()
                                        showInspectorSheet = false
                                    }
                                )
                            }

                            if (showExportSheet && currentPage != null) {
                                ExportAndToolsSheet(
                                    currentScript = ocrScript,
                                    currentFilter = currentPage.scanFilter,
                                    onSelectOcrScript = { vm.setOcrScriptMode(it) },
                                    onRunOcrCurrentPage = { vm.runSmartRecognize(forceOcrOnly = true) },
                                    onRunOcrAllPages = { vm.runOcrAllPages() },
                                    onApplyScanFilter = { vm.applyScanFilter(it) },
                                    onExportSearchablePdf = { share, print -> vm.exportPdf(true, share, print) },
                                    onExportFlatPdf = { vm.exportPdf(false, shareAfter = true) },
                                    onExportPng = { vm.exportCurrentPagePng() },
                                    onExportTxt = { vm.exportAllText() },
                                    onOpenFindReplace = { showFindReplace = true },
                                    onAddBlankPage = { vm.addBlankPage() },
                                    onAddImagePage = {
                                        appendImageMode = true
                                        imagePicker.launch("image/*")
                                    },
                                    onRotatePage = { vm.rotateCurrentPage() },
                                    onDeletePage = { vm.deleteCurrentPage() },
                                    onDismiss = { showExportSheet = false }
                                )
                            }

                            if (showFindReplace) {
                                FindReplaceDialog(
                                    onReplace = { f, r, all, mc -> vm.findAndReplace(f, r, all, mc) },
                                    onDismiss = { showFindReplace = false }
                                )
                            }

                            if (showRenameDialog) {
                                var titleDraft by remember(activeDoc.id) { mutableStateOf(activeDoc.title) }
                                AlertDialog(
                                    onDismissRequest = { showRenameDialog = false },
                                    containerColor = StudioColors.BgPanel,
                                    title = { Text("Rename Document", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
                                    text = {
                                        OutlinedTextField(
                                            value = titleDraft,
                                            onValueChange = { titleDraft = it },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    },
                                    confirmButton = {
                                        Button(
                                            onClick = { vm.renameDocument(titleDraft); showRenameDialog = false },
                                            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AcrobatRed)
                                        ) { Text("Save") }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
                                    }
                                )
                            }
                        }

                        // Font Vault Sheet (available from both Home and Studio Editor!)
                        if (showFontSheet) {
                            val activeEl = vm.getSelectedElement()
                            FontVaultSheet(
                                fontVault = vm.fontVault,
                                activeFamily = activeEl?.fontFamily,
                                onSelectFamily = { family ->
                                    if (editingTextElement != null) {
                                        editingTextElement = editingTextElement?.copy(fontFamily = family)
                                    }
                                    activeEl?.let {
                                        vm.updateElement(it.copy(fontFamily = family, isModified = true, detectedFontLabel = "Manual • $family"))
                                    }
                                },
                                onInstallOnlineFont = { spec ->
                                    vm.installOnlineFont(spec, applyToSelected = activeEl != null)
                                },
                                onImportCustomFont = {
                                    fontPicker.launch(arrayOf("*/*"))
                                },
                                onDismiss = { showFontSheet = false }
                            )
                        }

                        // Crisp non-blocking Loading HUD
                        busyMsg?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable(enabled = false) {},
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(StudioColors.BgPanel)
                                        .border(1.dp, StudioColors.Border, RoundedCornerShape(16.dp))
                                        .padding(horizontal = 24.dp, vertical = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(color = StudioColors.AcrobatRed)
                                    Text(msg, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = StudioColors.TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                if (intent.type?.contains("pdf") == true || uri.toString().endsWith(".pdf", true)) {
                    vm.openPdfUri(uri)
                } else if (intent.type?.startsWith("image/") == true) {
                    vm.openImageUri(uri)
                }
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
                if (intent.type?.contains("pdf") == true) {
                    vm.openPdfUri(uri)
                } else if (intent.type?.startsWith("image/") == true) {
                    vm.openImageUri(uri)
                }
            }
        }
    }
}

@Composable
private fun ToggleMiniPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color = StudioColors.PageMakerCyan,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) activeColor.copy(alpha = 0.18f) else Color.Transparent)
            .border(
                0.8.dp,
                if (active) activeColor.copy(alpha = 0.65f) else StudioColors.Border,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (active) activeColor else StudioColors.TextSecondary, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.5.sp, color = if (active) activeColor else StudioColors.TextSecondary, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DockToolItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) StudioColors.AcrobatRed.copy(alpha = 0.24f) else Color.Transparent)
            .border(
                width = if (active) 1.dp else 0.dp,
                color = if (active) StudioColors.AcrobatRed else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (active) StudioColors.AcrobatRed else StudioColors.TextPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 10.sp, color = if (active) Color.White else StudioColors.TextSecondary, maxLines = 1)
    }
}
