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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acromaker.ocr.model.EditorDocument
import com.acromaker.ocr.model.FontSetupState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    fontSetup: FontSetupState,
    savedProjects: List<EditorDocument>,
    onOpenPdf: () -> Unit,
    onScanCamera: () -> Unit,
    onImportImage: () -> Unit,
    onNewBlank: () -> Unit,
    onTryDemoInvoice: () -> Unit,
    onOpenFontVault: () -> Unit,
    onOpenSavedProject: (EditorDocument) -> Unit,
    onDeleteProject: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(StudioColors.BgRoot)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Acrobat DC + PageMaker Header Brand
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(StudioColors.AcrobatRed, StudioColors.AcrobatRedDark)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PictureAsPdf, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "AcroMaker OCR",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = StudioColors.TextPrimary
                    )
                    Text(
                        "Adobe Acrobat DC OCR • PageMaker Editor",
                        fontSize = 12.sp,
                        color = StudioColors.TextSecondary
                    )
                }
                IconButton(
                    onClick = onOpenFontVault,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(StudioColors.BgPanel)
                ) {
                    Icon(Icons.Default.FontDownload, "Font Vault", tint = StudioColors.PageMakerCyan)
                }
            }
        }

        // Auto Font Setup Status Banner
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(StudioColors.BgPanel)
                    .border(1.dp, StudioColors.PageMakerCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .clickable { onOpenFontVault() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (fontSetup.isReady) StudioColors.SuccessGreen else StudioColors.GoldAccent)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Auto Font Engine • Zero-Shift Ready",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StudioColors.TextPrimary
                    )
                    Text(
                        fontSetup.statusText + "  •  EN + हिन्दी Offline OCR",
                        fontSize = 11.sp,
                        color = StudioColors.TextSecondary
                    )
                }
                Text("Fonts", color = StudioColors.PageMakerCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Primary Hero Action Card: Open PDF / Demo
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF2C191C), Color(0xFF1D222B))
                        )
                    )
                    .border(1.dp, StudioColors.AcrobatRed.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Edit Any PDF Like PageMaker",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    "Content idhar-udhar nahi hoga — auto-detects exact font, weight, size, color & patches scanned background seamlessly.",
                    fontSize = 12.5.sp,
                    color = StudioColors.TextSecondary,
                    lineHeight = 18.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenPdf,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AcrobatRed),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open PDF", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onTryDemoInvoice,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.BgElevated),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, tint = StudioColors.GoldAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Try Demo", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Quick Action Grid
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                QuickTile(Icons.Default.CameraAlt, "Scan Cam", StudioColors.PageMakerCyan, Modifier.weight(1f), onScanCamera)
                QuickTile(Icons.Default.Image, "Import Img", StudioColors.SuccessGreen, Modifier.weight(1f), onImportImage)
                QuickTile(Icons.Default.NoteAdd, "Blank Page", StudioColors.PageMakerMagenta, Modifier.weight(1f), onNewBlank)
            }
        }

        // Recent Projects
        item {
            Text(
                "Recent Projects",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.TextPrimary,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (savedProjects.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(StudioColors.BgPanel)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No saved edits yet. Tap 'Open PDF' or 'Try Demo' to start!",
                        fontSize = 12.5.sp,
                        color = StudioColors.TextSecondary
                    )
                }
            }
        } else {
            items(savedProjects, key = { it.id }) { doc ->
                val dateStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(doc.updatedAt))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(StudioColors.BgPanel)
                        .border(0.8.dp, StudioColors.Border, RoundedCornerShape(14.dp))
                        .clickable { onOpenSavedProject(doc) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(StudioColors.AcrobatRed.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Description, null, tint = StudioColors.AcrobatRed)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(doc.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${doc.pages.size} page(s) • $dateStr",
                            fontSize = 11.5.sp,
                            color = StudioColors.TextSecondary
                        )
                    }
                    IconButton(onClick = { onDeleteProject(doc.id) }) {
                        Icon(Icons.Default.Delete, "Delete project", tint = StudioColors.TextMuted, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(StudioColors.BgPanel)
            .border(0.8.dp, StudioColors.Border, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextPrimary)
    }
}
