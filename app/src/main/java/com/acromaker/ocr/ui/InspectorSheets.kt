package com.acromaker.ocr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.FormatAlignRight
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acromaker.ocr.fonts.FontVaultManager
import com.acromaker.ocr.model.DocumentPage
import com.acromaker.ocr.model.ElementType
import com.acromaker.ocr.model.FitMode
import com.acromaker.ocr.model.OcrScriptMode
import com.acromaker.ocr.model.PageElement
import com.acromaker.ocr.model.ScanFilter
import com.acromaker.ocr.model.TextAlignMode
import kotlin.math.roundToInt

private val SwatchColors = listOf(
    0xFF141414.toInt(),
    0xFF333A47.toInt(),
    0xFFD9262E.toInt(),
    0xFF15437A.toInt(),
    0xFF007B8A.toInt(),
    0xFF1D7A3C.toInt(),
    0xFF7B3F00.toInt(),
    0xFF6B2FA0.toInt(),
    0xFFFFFFFF.toInt(),
    0xFFF4F6FA.toInt(),
    0xFFFFF8DC.toInt(),
    0xFFFFE566.toInt()
)

@Composable
fun InlineTextEditDialog(
    element: PageElement,
    fontVault: FontVaultManager,
    onOpenFontPicker: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(element.id) { mutableStateOf(element.text) }
    val previewFamily = remember(element.fontFamily, element.isBold, element.isItalic, draft) {
        FontFamily(fontVault.getTypeface(element.fontFamily, element.isBold, element.isItalic, draft))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.BgPanel,
        titleContentColor = StudioColors.TextPrimary,
        title = {
            Column {
                Text("Edit Text (Zero-Shift Locked)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioColors.BgElevated)
                        .clickable { onOpenFontPicker() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.FontDownload, null, tint = StudioColors.PageMakerCyan, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "${element.fontFamily}${if (element.isBold) " Bold" else ""}${if (element.isItalic) " Italic" else ""} • ${element.fontSizePt}pt • ${element.fitMode.shortLabel}",
                        fontSize = 11.5.sp,
                        color = StudioColors.PageMakerCyan
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Detected: ${element.detectedFontLabel}",
                    fontSize = 11.sp,
                    color = StudioColors.GoldAccent
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(
                        fontFamily = previewFamily,
                        fontSize = 17.sp,
                        fontWeight = if (element.isBold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (element.isItalic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (element.isUnderline) TextDecoration.Underline else TextDecoration.None,
                        color = StudioColors.TextPrimary
                    ),
                    maxLines = 6,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StudioColors.PageMakerCyan,
                        unfocusedBorderColor = StudioColors.Border,
                        cursorColor = StudioColors.PageMakerCyan
                    )
                )
                Text(
                    "Surrounding content stays locked in exact position. Original background is patched automatically.",
                    fontSize = 11.sp,
                    color = StudioColors.TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(draft) },
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AcrobatRed)
            ) {
                Text("Apply Edit")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = StudioColors.TextSecondary)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InspectorPropertiesSheet(
    element: PageElement,
    fontVault: FontVaultManager,
    onUpdate: (PageElement) -> Unit,
    onOpenFontPicker: () -> Unit,
    onEyedropperFg: () -> Unit,
    onEyedropperBg: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onBringFront: () -> Unit,
    onSendBack: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.BgPanel,
        contentColor = StudioColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Actions
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (element.type == ElementType.TEXT) "PageMaker Text Inspector" else "${element.type.name} Properties",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { onUpdate(element.copy(locked = !element.locked)) }) {
                    Icon(
                        if (element.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                        "Lock frame",
                        tint = if (element.locked) StudioColors.GoldAccent else StudioColors.TextSecondary
                    )
                }
                IconButton(onClick = onSendBack) {
                    Icon(Icons.Default.ArrowDownward, "Send backward", tint = StudioColors.TextSecondary)
                }
                IconButton(onClick = onBringFront) {
                    Icon(Icons.Default.ArrowUpward, "Bring forward", tint = StudioColors.TextSecondary)
                }
                IconButton(onClick = onDuplicate) {
                    Icon(Icons.Default.ContentCopy, "Duplicate", tint = StudioColors.TextSecondary)
                }
                IconButton(onClick = { onDelete(); onDismiss() }) {
                    Icon(Icons.Default.Delete, "Delete", tint = StudioColors.AcrobatRed)
                }
            }

            if (element.type == ElementType.TEXT) {
                // Font family picker card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioColors.BgElevated)
                        .border(1.dp, StudioColors.PageMakerCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .clickable { onOpenFontPicker() }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.FontDownload, null, tint = StudioColors.PageMakerCyan)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(element.fontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(element.detectedFontLabel, fontSize = 11.sp, color = StudioColors.GoldAccent)
                    }
                    Text("Change", color = StudioColors.PageMakerCyan, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }

                // Style toggles: B / I / U / Alignment
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StyleToggleChip(element.isBold, Icons.Default.FormatBold) {
                            onUpdate(element.copy(isBold = !element.isBold, isModified = true))
                        }
                        StyleToggleChip(element.isItalic, Icons.Default.FormatItalic) {
                            onUpdate(element.copy(isItalic = !element.isItalic, isModified = true))
                        }
                        StyleToggleChip(element.isUnderline, Icons.Default.FormatUnderlined) {
                            onUpdate(element.copy(isUnderline = !element.isUnderline, isModified = true))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StyleToggleChip(element.textAlign == TextAlignMode.LEFT, Icons.Default.FormatAlignLeft) {
                            onUpdate(element.copy(textAlign = TextAlignMode.LEFT, isModified = true))
                        }
                        StyleToggleChip(element.textAlign == TextAlignMode.CENTER, Icons.Default.FormatAlignCenter) {
                            onUpdate(element.copy(textAlign = TextAlignMode.CENTER, isModified = true))
                        }
                        StyleToggleChip(element.textAlign == TextAlignMode.RIGHT, Icons.Default.FormatAlignRight) {
                            onUpdate(element.copy(textAlign = TextAlignMode.RIGHT, isModified = true))
                        }
                    }
                }

                // Font Size Slider & +/-
                LabeledSliderRow(
                    label = "Font Size",
                    valueText = "${(element.fontSizePt * 2).roundToInt() / 2f} pt",
                    value = element.fontSizePt,
                    range = 5f..64f,
                    onValueChange = { onUpdate(element.copy(fontSizePt = (it * 2).roundToInt() / 2f, isModified = true)) }
                )

                // Letter Spacing & Scale X (Acrobat Tz operator!)
                LabeledSliderRow(
                    label = "Horiz. Width Scale (Tz)",
                    valueText = "${(element.scaleXOverride * 100).roundToInt()}%",
                    value = element.scaleXOverride,
                    range = 0.55f..1.45f,
                    onValueChange = { onUpdate(element.copy(scaleXOverride = it, isModified = true)) }
                )

                LabeledSliderRow(
                    label = "Tracking (Spacing)",
                    valueText = "${(element.letterSpacingEm * 100).roundToInt()}",
                    value = element.letterSpacingEm,
                    range = -0.08f..0.25f,
                    onValueChange = { onUpdate(element.copy(letterSpacingEm = it, isModified = true)) }
                )

                // Zero-Shift Fit Mode Selector
                Text("Layout Lock Mode", fontSize = 12.sp, color = StudioColors.TextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FitMode.entries) { fm ->
                        FilterChip(
                            selected = element.fitMode == fm,
                            onClick = { onUpdate(element.copy(fitMode = fm, isModified = true)) },
                            label = { Text(fm.shortLabel, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioColors.AcrobatRed.copy(alpha = 0.25f),
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                HorizontalDivider(color = StudioColors.Border)

                // Ink Color + Eyedropper
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Ink Color", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onEyedropperFg(); onDismiss() }) {
                        Icon(Icons.Default.Colorize, null, modifier = Modifier.size(16.dp), tint = StudioColors.PageMakerCyan)
                        Spacer(Modifier.width(4.dp))
                        Text("Pick from Page", fontSize = 12.sp, color = StudioColors.PageMakerCyan)
                    }
                }
                ColorSwatchStrip(element.textColor) { c ->
                    onUpdate(element.copy(textColor = c, isModified = true))
                }

                // Background Inpaint Patch toggle + Eyedropper
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Smart Background Patch", fontSize = 12.5.sp)
                        Text("Hides original scanned text cleanly", fontSize = 10.5.sp, color = StudioColors.TextSecondary)
                    }
                    Switch(
                        checked = element.patchEnabled,
                        onCheckedChange = { onUpdate(element.copy(patchEnabled = it, isModified = true)) }
                    )
                }
                if (element.patchEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(element.patchColor))
                                .border(1.5.dp, StudioColors.Border, CircleShape)
                        )
                        Spacer(Modifier.width(10.dp))
                        OutlinedButton(onClick = { onEyedropperBg(); onDismiss() }) {
                            Icon(Icons.Default.Colorize, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sample Paper Color", fontSize = 12.sp)
                        }
                    }
                }
            } else {
                // Non-text Shape / Line / Highlight / Image Properties
                LabeledSliderRow(
                    label = "Opacity",
                    valueText = "${(element.opacity * 100).roundToInt()}%",
                    value = element.opacity,
                    range = 0.1f..1f,
                    onValueChange = { onUpdate(element.copy(opacity = it)) }
                )
                if (element.type == ElementType.LINE || element.type == ElementType.RECT) {
                    LabeledSliderRow(
                        label = "Stroke Width",
                        valueText = "${(element.strokeWidthPt * 10).roundToInt() / 10f} pt",
                        value = element.strokeWidthPt,
                        range = 0f..10f,
                        onValueChange = { onUpdate(element.copy(strokeWidthPt = it)) }
                    )
                }
                if (element.type != ElementType.IMAGE) {
                    Text(
                        if (element.type == ElementType.LINE) "Line Color" else "Fill Color",
                        fontSize = 12.5.sp
                    )
                    ColorSwatchStrip(if (element.type == ElementType.LINE) element.strokeColor else element.fillColor) { c ->
                        onUpdate(if (element.type == ElementType.LINE) element.copy(strokeColor = c) else element.copy(fillColor = c))
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun StyleToggleChip(active: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) StudioColors.PageMakerCyan.copy(alpha = 0.25f) else StudioColors.BgElevated)
            .border(1.dp, if (active) StudioColors.PageMakerCyan else StudioColors.Border, RoundedCornerShape(8.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = if (active) StudioColors.PageMakerCyan else StudioColors.TextPrimary, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun LabeledSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 12.sp, color = StudioColors.TextSecondary)
            Text(valueText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextPrimary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.PageMakerCyan,
                activeTrackColor = StudioColors.PageMakerCyan
            )
        )
    }
}

@Composable
private fun ColorSwatchStrip(selected: Int, onPick: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(SwatchColors) { argb ->
            val isSel = argb == selected
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (isSel) 3.dp else 1.2.dp,
                        color = if (isSel) StudioColors.PageMakerCyan else StudioColors.Border,
                        shape = CircleShape
                    )
                    .clickable { onPick(argb) }
            )
        }
    }
}

@Composable
fun FindReplaceDialog(
    onReplace: (String, String, Boolean, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var find by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var allPages by remember { mutableStateOf(true) }
    var matchCase by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.BgPanel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FindReplace, null, tint = StudioColors.PageMakerCyan)
                Spacer(Modifier.width(8.dp))
                Text("Find & Replace (Same Font)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = find,
                    onValueChange = { find = it },
                    label = { Text("Find text") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = replace,
                    onValueChange = { replace = it },
                    label = { Text("Replace with") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allPages, onCheckedChange = { allPages = it })
                    Text("All pages", fontSize = 13.sp)
                    Spacer(Modifier.width(12.dp))
                    Checkbox(checked = matchCase, onCheckedChange = { matchCase = it })
                    Text("Match case", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onReplace(find, replace, allPages, matchCase); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AcrobatRed)
            ) {
                Text("Replace All")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = StudioColors.TextSecondary) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportAndToolsSheet(
    currentScript: OcrScriptMode,
    currentFilter: ScanFilter,
    onSelectOcrScript: (OcrScriptMode) -> Unit,
    onRunOcrCurrentPage: () -> Unit,
    onRunOcrAllPages: () -> Unit,
    onApplyScanFilter: (ScanFilter) -> Unit,
    onExportSearchablePdf: (share: Boolean, print: Boolean) -> Unit,
    onExportFlatPdf: () -> Unit,
    onExportPng: () -> Unit,
    onExportTxt: () -> Unit,
    onOpenFindReplace: () -> Unit,
    onAddBlankPage: () -> Unit,
    onAddImagePage: () -> Unit,
    onRotatePage: () -> Unit,
    onDeletePage: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StudioColors.BgPanel,
        contentColor = StudioColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Acrobat OCR & Export Studio", fontWeight = FontWeight.Bold, fontSize = 18.sp)

            // OCR Language selector
            Text("OCR Script Mode (100% Offline)", fontSize = 12.sp, color = StudioColors.TextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OcrScriptMode.entries) { mode ->
                    FilterChip(
                        selected = mode == currentScript,
                        onClick = { onSelectOcrScript(mode) },
                        label = { Text(mode.label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = StudioColors.PageMakerCyan.copy(alpha = 0.22f),
                            selectedLabelColor = StudioColors.PageMakerCyan
                        )
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onRunOcrCurrentPage(); onDismiss() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AcrobatRed)
                ) { Text("Re-OCR Page", fontSize = 12.5.sp) }
                OutlinedButton(
                    onClick = { onRunOcrAllPages(); onDismiss() },
                    modifier = Modifier.weight(1f)
                ) { Text("OCR All Pages", fontSize = 12.5.sp) }
            }

            // Scan Enhancement Filters
            Text("Adobe Scan Filter", fontSize = 12.sp, color = StudioColors.TextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ScanFilter.entries) { f ->
                    FilterChip(
                        selected = f == currentFilter,
                        onClick = { onApplyScanFilter(f) },
                        label = { Text(f.label, fontSize = 12.sp) }
                    )
                }
            }

            HorizontalDivider(color = StudioColors.Border)

            // Export Actions
            Text("Export & Share", fontSize = 12.sp, color = StudioColors.TextSecondary)
            ActionRowItem(Icons.Default.PictureAsPdf, "Searchable OCR PDF (Recommended)", "Same look + selectable Hindi/English text") {
                onExportSearchablePdf(true, false); onDismiss()
            }
            ActionRowItem(Icons.Default.Share, "Visual Edited PDF", "Compact flattened layout-locked PDF") {
                onExportFlatPdf(); onDismiss()
            }
            ActionRowItem(Icons.Default.Print, "Print Directly", "Send to Poco F7 / Wi-Fi / PDF printer") {
                onExportSearchablePdf(false, true); onDismiss()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onExportPng(); onDismiss() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Image, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Page PNG", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { onExportTxt(); onDismiss() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Description, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("OCR Text", fontSize = 12.sp)
                }
            }

            HorizontalDivider(color = StudioColors.Border)

            // Page Tools
            Text("Page & Edit Tools", fontSize = 12.sp, color = StudioColors.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MiniActionBtn(Icons.Default.FindReplace, "Find/Repl", Modifier.weight(1f)) { onDismiss(); onOpenFindReplace() }
                MiniActionBtn(Icons.Default.RotateRight, "Rotate", Modifier.weight(1f)) { onRotatePage() }
                MiniActionBtn(Icons.Default.Add, "Blank Pg", Modifier.weight(1f)) { onAddBlankPage(); onDismiss() }
                MiniActionBtn(Icons.Default.Image, "Add Scan", Modifier.weight(1f)) { onDismiss(); onAddImagePage() }
                MiniActionBtn(Icons.Default.Delete, "Del Pg", Modifier.weight(1f), StudioColors.AcrobatRed) { onDeletePage(); onDismiss() }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ActionRowItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioColors.BgElevated)
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = StudioColors.AcrobatRed, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(subtitle, fontSize = 11.5.sp, color = StudioColors.TextSecondary)
        }
    }
}

@Composable
private fun MiniActionBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = StudioColors.TextPrimary,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.BgElevated)
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 10.sp, color = tint, maxLines = 1)
    }
}

@Composable
fun PageStripBar(
    pages: List<DocumentPage>,
    currentIndex: Int,
    onSelectPage: (Int) -> Unit,
    onAddPage: () -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.BgChrome)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(pages.size) { idx ->
            val sel = idx == currentIndex
            val p = pages[idx]
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (sel) StudioColors.AcrobatRed else StudioColors.BgElevated)
                    .border(
                        1.dp,
                        if (sel) Color.White.copy(alpha = 0.7f) else StudioColors.Border,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { onSelectPage(idx) }
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    "P${idx + 1}${if (p.ocrCompleted) " ✓" else ""}",
                    fontSize = 11.5.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    color = Color.White
                )
            }
        }
        item {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.BgElevated)
                    .border(1.dp, StudioColors.PageMakerCyan.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .clickable { onAddPage() }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text("+ Page", fontSize = 11.5.sp, color = StudioColors.PageMakerCyan, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
