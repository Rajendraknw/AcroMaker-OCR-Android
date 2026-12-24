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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acromaker.ocr.fonts.FontVaultManager
import com.acromaker.ocr.model.FontCategory
import com.acromaker.ocr.model.FontSource
import com.acromaker.ocr.model.OnlineFontSpec

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontVaultSheet(
    fontVault: FontVaultManager,
    activeFamily: String?,
    onSelectFamily: (String) -> Unit,
    onInstallOnlineFont: (OnlineFontSpec) -> Unit,
    onImportCustomFont: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val setupState by fontVault.setupState.collectAsState()
    val allFonts by fontVault.fontsFlow.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String>("ALL") }

    val uniqueFamilies = remember(allFonts) { fontVault.getUniqueFamilies() }
    val filteredInstalled = remember(uniqueFamilies, searchQuery, selectedCategory) {
        uniqueFamilies.filter { f ->
            val matchQuery = searchQuery.isBlank() ||
                f.displayName.contains(searchQuery, true) ||
                f.familyName.contains(searchQuery, true)
            val matchCat = when (selectedCategory) {
                "ALL" -> true
                "HINDI" -> f.supportsDevanagari || f.category == FontCategory.DEVANAGARI
                "SERIF" -> f.category == FontCategory.SERIF || f.category == FontCategory.SLAB
                "SANS" -> f.category == FontCategory.SANS || f.category == FontCategory.CONDENSED
                "MONO" -> f.category == FontCategory.MONO
                "PDF" -> f.source == FontSource.EMBEDDED_PDF
                "SYS" -> f.source == FontSource.SYSTEM
                "STORE" -> false
                else -> true
            }
            matchQuery && matchCat
        }
    }

    val filteredOnline = remember(searchQuery, allFonts) {
        fontVault.onlineCatalog.filter { spec ->
            searchQuery.isBlank() ||
                spec.displayName.contains(searchQuery, true) ||
                spec.description.contains(searchQuery, true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.BgPanel,
        contentColor = StudioColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 420.dp, max = 680.dp)
                .padding(horizontal = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.FontDownload,
                    contentDescription = null,
                    tint = StudioColors.PageMakerCyan,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto Font Vault", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        setupState.statusText,
                        color = StudioColors.SuccessGreen,
                        fontSize = 11.5.sp
                    )
                }
                Button(
                    onClick = onImportCustomFont,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.BgElevated),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp), tint = StudioColors.PageMakerCyan)
                    Spacer(Modifier.width(4.dp))
                    Text("Import TTF", fontSize = 12.sp, color = StudioColors.TextPrimary)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = StudioColors.TextSecondary)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search Arial, Times, Calibri, हिन्दी, Poppins...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = StudioColors.TextSecondary) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = StudioColors.PageMakerCyan,
                    unfocusedBorderColor = StudioColors.Border,
                    focusedTextColor = StudioColors.TextPrimary,
                    unfocusedTextColor = StudioColors.TextPrimary,
                    cursorColor = StudioColors.PageMakerCyan
                )
            )

            Spacer(Modifier.height(8.dp))

            // Category filter pills
            val tabs = listOf(
                "ALL" to "All (${uniqueFamilies.size})",
                "HINDI" to "हिन्दी / EN",
                "SANS" to "Sans",
                "SERIF" to "Serif",
                "MONO" to "Mono",
                "PDF" to "PDF (${setupState.embeddedCount})",
                "SYS" to "System",
                "STORE" to "Get More"
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tabs) { (key, label) ->
                    FilterChip(
                        selected = selectedCategory == key,
                        onClick = { selectedCategory = key },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = StudioColors.PageMakerCyan.copy(alpha = 0.22f),
                            selectedLabelColor = StudioColors.PageMakerCyan
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                if (selectedCategory != "STORE") {
                    items(filteredInstalled, key = { it.id }) { font ->
                        val isActive = activeFamily != null && font.familyName.equals(activeFamily, true)
                        val composeTf = remember(font.id) {
                            FontFamily(fontVault.getTypeface(font.familyName, false, false))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isActive) StudioColors.PageMakerCyan.copy(alpha = 0.14f)
                                    else StudioColors.BgElevated
                                )
                                .border(
                                    width = if (isActive) 1.5.dp else 0.8.dp,
                                    color = if (isActive) StudioColors.PageMakerCyan else StudioColors.Border,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onSelectFamily(font.familyName)
                                    onDismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = font.displayName,
                                    fontFamily = composeTf,
                                    fontSize = 16.sp,
                                    color = StudioColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (font.supportsDevanagari) "Abc 123  •  नमस्ते भारत" else "The quick brown fox 12345",
                                    fontFamily = composeTf,
                                    fontSize = 12.sp,
                                    color = StudioColors.TextSecondary,
                                    maxLines = 1
                                )
                            }
                            val badge = when (font.source) {
                                FontSource.EMBEDDED_PDF -> "PDF"
                                FontSource.DOWNLOADED -> "CLOUD"
                                FontSource.IMPORTED -> "USER"
                                FontSource.BUNDLED -> "CORE"
                                FontSource.SYSTEM -> "SYS"
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        when (font.source) {
                                            FontSource.EMBEDDED_PDF -> StudioColors.GoldAccent.copy(alpha = 0.25f)
                                            FontSource.BUNDLED -> StudioColors.AcrobatRed.copy(alpha = 0.22f)
                                            else -> Color.White.copy(alpha = 0.09f)
                                        }
                                    )
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(badge, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StudioColors.TextPrimary)
                            }
                            if (isActive) {
                                Spacer(Modifier.width(8.dp))
                                Icon(Icons.Default.CheckCircle, null, tint = StudioColors.PageMakerCyan, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                // Online Auto-Installer Catalog
                if (selectedCategory == "STORE" || selectedCategory == "ALL") {
                    item {
                        Text(
                            "One-Tap Google Fonts Auto-Install",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = StudioColors.PageMakerCyan,
                            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                        )
                    }
                    items(filteredOnline, key = { "online_${it.familyName}" }) { spec ->
                        val installed = fontVault.isOnlineFontInstalled(spec.familyName)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(StudioColors.BgElevated)
                                .border(0.8.dp, StudioColors.Border, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(spec.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = StudioColors.TextPrimary)
                                Text(spec.description, fontSize = 11.5.sp, color = StudioColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(8.dp))
                            if (installed) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.CheckCircle, null, tint = StudioColors.SuccessGreen, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ready", color = StudioColors.SuccessGreen, fontSize = 12.sp)
                                }
                            } else {
                                Button(
                                    onClick = { onInstallOnlineFont(spec) },
                                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AcrobatRed),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Download, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Install", fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
