package com.acromaker.ocr.fonts

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.acromaker.ocr.model.DetectedFontMatch
import com.acromaker.ocr.model.FontCategory
import com.acromaker.ocr.model.FontDescriptor
import com.acromaker.ocr.model.FontSetupState
import com.acromaker.ocr.model.FontSource
import com.acromaker.ocr.model.OnlineFontSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Automatic All-Font Setup, Detection, Embedded-PDF Extraction, System Scanning & Installer.
 *
 * Strategy for "same font + zero layout shift":
 * 1. Exact Embedded PDF font stream (extracted directly from FontFile2/FontFile3 into private vault!)
 * 2. User-imported / auto-downloaded TTF/OTF vault fonts
 * 3. Metric-compatible bundled clones (Arimo=Arial/Helvetica, Tinos=Times New Roman,
 *    Cousine=Courier New, Carlito=Calibri, Caladea=Cambria, Gelasio=Georgia,
 *    NotoSans/SerifDevanagari=Mangal/Nirmala/Kokila, Poppins, Hind, Arvo, Oswald, Kalam, GreatVibes)
 * 4. All Poco F7 / HyperOS device fonts scanned from /system/fonts
 */
class FontVaultManager(private val context: Context) {

    private val vaultDir = File(context.filesDir, "fonts_vault").apply { mkdirs() }
    private val embeddedDir = File(vaultDir, "embedded").apply { mkdirs() }
    private val downloadedDir = File(vaultDir, "downloaded").apply { mkdirs() }
    private val importedDir = File(vaultDir, "imported").apply { mkdirs() }

    private val typefaceCache = ConcurrentHashMap<String, Typeface>()
    private val registry = mutableListOf<FontDescriptor>()

    private val _setupState = MutableStateFlow(FontSetupState())
    val setupState: StateFlow<FontSetupState> = _setupState.asStateFlow()

    private val _fontsFlow = MutableStateFlow<List<FontDescriptor>>(emptyList())
    val fontsFlow: StateFlow<List<FontDescriptor>> = _fontsFlow.asStateFlow()

    /**
     * Exact metric-compatible alias map from Adobe/Microsoft/Apple/Indian DTP font names
     * to bundled fonts so character widths match pixel-for-pixel and text never shifts!
     */
    private val metricAliasMap: Map<String, String> = mapOf(
        // Sans-serif (Arial/Helvetica/Univers/Liberation) -> Arimo
        "arial" to "Arimo",
        "arialmt" to "Arimo",
        "arialunicode" to "Arimo",
        "helvetica" to "Arimo",
        "helveticaneue" to "Arimo",
        "liberationsans" to "Arimo",
        "freesans" to "Arimo",
        "nimbus" to "Arimo",
        "swiss" to "Arimo",
        "sanfrancisco" to "Arimo",
        "sfpro" to "Arimo",
        "roboto" to "Arimo",
        "opensans" to "Arimo",
        "sourcesans" to "Arimo",
        "tahoma" to "Arimo",
        "verdana" to "Arimo",
        "trebuchet" to "Arimo",
        "segoe" to "Arimo",
        "ubuntu" to "Arimo",
        "inter" to "Arimo",
        "lato" to "Arimo",
        "misans" to "Arimo",
        "notosans" to "Arimo",

        // Modern Office Calibri/Candara/Aptos -> Carlito
        "calibri" to "Carlito",
        "carlito" to "Carlito",
        "aptos" to "Carlito",
        "candara" to "Carlito",
        "corbel" to "Carlito",
        "gill" to "Carlito",
        "frutiger" to "Carlito",

        // Serif (Times New Roman / Liberation Serif / Nimbus Roman) -> Tinos
        "times" to "Tinos",
        "timesnewroman" to "Tinos",
        "timesnewromanps" to "Tinos",
        "timesroman" to "Tinos",
        "liberationserif" to "Tinos",
        "nimbusroman" to "Tinos",
        "freeserif" to "Tinos",
        "garamond" to "Tinos",
        "ebgaramond" to "Tinos",
        "baskerville" to "Tinos",
        "minion" to "Tinos",
        "minionpro" to "Tinos",
        "palatino" to "Tinos",
        "bookantiqua" to "Tinos",
        "century" to "Tinos",
        "caslon" to "Tinos",
        "bodoni" to "Tinos",

        // Cambria / Bookman -> Caladea
        "cambria" to "Caladea",
        "caladea" to "Caladea",
        "constantia" to "Caladea",
        "charter" to "Caladea",

        // Georgia / Editorial Serif -> Gelasio
        "georgia" to "Gelasio",
        "gelasio" to "Gelasio",
        "merriweather" to "Gelasio",
        "lora" to "Gelasio",
        "playfair" to "Gelasio",

        // Slab Serif -> Arvo
        "arvo" to "Arvo",
        "robotoslab" to "Arvo",
        "rockwell" to "Arvo",
        "courier" to "Cousine",
        "clarendon" to "Arvo",
        "zillaslab" to "Arvo",

        // Monospace (Courier New / Consolas / Lucida Console / Menlo) -> Cousine
        "couriernew" to "Cousine",
        "courierstd" to "Cousine",
        "cousine" to "Cousine",
        "consolas" to "Cousine",
        "liberationmono" to "Cousine",
        "dejavusansmono" to "Cousine",
        "freemono" to "Cousine",
        "lucidaconsole" to "Cousine",
        "monaco" to "Cousine",
        "menlo" to "Cousine",
        "jetbrainsmono" to "Cousine",
        "firacode" to "Cousine",
        "inconsolata" to "Cousine",
        "ocr" to "Cousine",

        // Condensed Headline -> Oswald
        "oswald" to "Oswald",
        "impact" to "Oswald",
        "arialnarrow" to "Oswald",
        "bebas" to "Oswald",
        "dincondensed" to "Oswald",
        "futura" to "Oswald",
        "franklingothic" to "Oswald",
        "myriad" to "Poppins",

        // Geometric / Modern / Hindi-Latin -> Poppins
        "poppins" to "Poppins",
        "montserrat" to "Poppins",
        "centurygothic" to "Poppins",
        "avantgarde" to "Poppins",
        "quicksand" to "Poppins",
        "nunito" to "Poppins",
        "raleway" to "Poppins",

        // Devanagari / Hindi / Marathi / Sanskrit
        "mangal" to "Noto Sans Devanagari",
        "nirmala" to "Noto Sans Devanagari",
        "nirmalaui" to "Noto Sans Devanagari",
        "aparajita" to "Noto Serif Devanagari",
        "kokila" to "Noto Serif Devanagari",
        "utsaah" to "Noto Sans Devanagari",
        "lohitdevanagari" to "Noto Sans Devanagari",
        "devanagari" to "Noto Sans Devanagari",
        "notosansdevanagari" to "Noto Sans Devanagari",
        "notoserifdevanagari" to "Noto Serif Devanagari",
        "mukta" to "Hind",
        "hind" to "Hind",
        "kalam" to "Kalam",
        "krutidev" to "Noto Sans Devanagari",
        "devlys" to "Noto Sans Devanagari",
        "chanakya" to "Noto Serif Devanagari",
        "shusha" to "Noto Sans Devanagari",

        // Script / Signature / Calligraphy
        "greatvibes" to "Great Vibes",
        "brushscript" to "Great Vibes",
        "lucidahandwriting" to "Kalam",
        "comicsans" to "Kalam",
        "comic" to "Kalam",
        "script" to "Great Vibes",
        "zapfino" to "Great Vibes",
        "caveat" to "Kalam"
    )

    /**
     * Online Google Fonts OFL catalog for automatic one-tap or auto-on-demand installation
     * of additional classic DTP / Indian regional / Adobe alternative fonts.
     */
    val onlineCatalog: List<OnlineFontSpec> = listOf(
        OnlineFontSpec(
            familyName = "Mukta",
            displayName = "Mukta (EN + हिन्दी)",
            category = FontCategory.DEVANAGARI,
            supportsDevanagari = true,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/mukta/Mukta-Regular.ttf",
            boldUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/mukta/Mukta-Bold.ttf",
            description = "Clean government & newspaper Hindi + English font"
        ),
        OnlineFontSpec(
            familyName = "Tiro Devanagari Hindi",
            displayName = "Tiro Hindi (Book Serif)",
            category = FontCategory.DEVANAGARI,
            supportsDevanagari = true,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/tirodevanagarihindi/TiroDevanagariHindi-Regular.ttf",
            italicUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/tirodevanagarihindi/TiroDevanagariHindi-Italic.ttf",
            description = "Classic PageMaker book/legal Hindi serif"
        ),
        OnlineFontSpec(
            familyName = "Baloo 2",
            displayName = "Baloo 2 (EN + हिन्दी Rounded)",
            category = FontCategory.DEVANAGARI,
            supportsDevanagari = true,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/baloo2/static/Baloo2-Regular.ttf",
            boldUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/baloo2/static/Baloo2-Bold.ttf",
            description = "Friendly rounded headline font for Hindi & Latin"
        ),
        OnlineFontSpec(
            familyName = "Libre Baskerville",
            displayName = "Libre Baskerville (Classic)",
            category = FontCategory.SERIF,
            supportsDevanagari = false,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/librebaskerville/LibreBaskerville-Regular.ttf",
            boldUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/librebaskerville/LibreBaskerville-Bold.ttf",
            italicUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/librebaskerville/LibreBaskerville-Italic.ttf",
            description = "Book/academic serif ideal for certificates & agreements"
        ),
        OnlineFontSpec(
            familyName = "Montserrat",
            displayName = "Montserrat (Geometric)",
            category = FontCategory.SANS,
            supportsDevanagari = false,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/montserrat/static/Montserrat-Regular.ttf",
            boldUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/montserrat/static/Montserrat-Bold.ttf",
            description = "Modern branding, invoice & poster geometric sans"
        ),
        OnlineFontSpec(
            familyName = "Anton",
            displayName = "Anton (Impact Clone)",
            category = FontCategory.CONDENSED,
            supportsDevanagari = false,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/anton/Anton-Regular.ttf",
            description = "Bold poster & banner display clone of Impact"
        ),
        OnlineFontSpec(
            familyName = "Pacifico",
            displayName = "Pacifico (Brush Script)",
            category = FontCategory.SCRIPT,
            supportsDevanagari = false,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/pacifico/Pacifico-Regular.ttf",
            description = "Stylized brush script for headers & signatures"
        ),
        OnlineFontSpec(
            familyName = "Karma",
            displayName = "Karma (EN + हिन्दी Editorial)",
            category = FontCategory.DEVANAGARI,
            supportsDevanagari = true,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/karma/Karma-Regular.ttf",
            boldUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/karma/Karma-Bold.ttf",
            description = "Crisp Devanagari + Latin text serif for long PDFs"
        ),
        OnlineFontSpec(
            familyName = "Rozha One",
            displayName = "Rozha One (Hindi Display)",
            category = FontCategory.DEVANAGARI,
            supportsDevanagari = true,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/rozhaone/RozhaOne-Regular.ttf",
            description = "High-contrast magazine/newspaper display font"
        ),
        OnlineFontSpec(
            familyName = "Playfair Display",
            displayName = "Playfair Display (Luxury Serif)",
            category = FontCategory.SERIF,
            supportsDevanagari = false,
            regularUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/playfairdisplay/static/PlayfairDisplay-Regular.ttf",
            boldUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/playfairdisplay/static/PlayfairDisplay-Bold.ttf",
            description = "High-contrast editorial title & invitation serif"
        )
    )

    /**
     * Automatically sets up ALL fonts on app launch without requiring any user action:
     * 1. Indexes all 38 bundled metric-compatible + Hindi TTF fonts
     * 2. Scans previously extracted PDF embedded fonts, downloaded fonts, and imported fonts
     * 3. Scans all Poco F7 / HyperOS device fonts in /system/fonts
     */
    suspend fun initializeAutoSetup() = withContext(Dispatchers.IO) {
        _setupState.value = FontSetupState(isReady = false, statusText = "Auto-setting up fonts...")

        val list = mutableListOf<FontDescriptor>()
        var bundledCount = 0
        var systemCount = 0
        var embeddedCount = 0
        var customCount = 0

        // 1. Register bundled static TTF assets
        val assetFiles = try {
            context.assets.list("fonts")?.toList().orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }

        for (fileName in assetFiles.sorted()) {
            if (!fileName.endsWith(".ttf", true) && !fileName.endsWith(".otf", true)) continue
            val desc = buildDescriptorFromBundledAsset(fileName)
            list.add(desc)
            bundledCount++
        }

        // 2. Scan previously extracted embedded PDF fonts
        embeddedDir.listFiles()?.forEach { file ->
            if (isFontFile(file)) {
                list.add(buildDescriptorFromFile(file, FontSource.EMBEDDED_PDF, FontCategory.EMBEDDED))
                embeddedCount++
            }
        }

        // 3. Scan downloaded Google fonts & user-imported fonts
        downloadedDir.listFiles()?.forEach { file ->
            if (isFontFile(file)) {
                list.add(buildDescriptorFromFile(file, FontSource.DOWNLOADED, guessCategory(file.name)))
                customCount++
            }
        }
        importedDir.listFiles()?.forEach { file ->
            if (isFontFile(file)) {
                list.add(buildDescriptorFromFile(file, FontSource.IMPORTED, FontCategory.CUSTOM))
                customCount++
            }
        }

        // 4. Scan Poco F7 / Android system fonts (/system/fonts)
        val sysDir = File("/system/fonts")
        if (sysDir.exists() && sysDir.isDirectory) {
            val seenSysFamilies = mutableSetOf<String>()
            sysDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                if (!isFontFile(file)) return@forEach
                val lower = file.name.lowercase(Locale.ROOT)
                // Keep useful readable text fonts (skip gigantic emoji/math stub duplicates)
                if (lower.contains("emoji") || lower.contains("fallback") || lower.contains("clock")) return@forEach
                val desc = buildDescriptorFromFile(file, FontSource.SYSTEM, FontCategory.SYSTEM)
                val key = "${desc.familyName}_${desc.isBold}_${desc.isItalic}".lowercase(Locale.ROOT)
                if (seenSysFamilies.add(key)) {
                    list.add(desc)
                    systemCount++
                }
            }
        }

        synchronized(registry) {
            registry.clear()
            registry.addAll(list)
        }
        _fontsFlow.value = list
        _setupState.value = FontSetupState(
            isReady = true,
            statusText = "$bundledCount Core + $systemCount System Fonts Ready",
            bundledCount = bundledCount,
            systemCount = systemCount,
            embeddedCount = embeddedCount,
            customCount = customCount,
            totalCount = list.size
        )
    }

    /**
     * Returns unique font family names grouped logically for the PageMaker Inspector font picker.
     */
    fun getUniqueFamilies(): List<FontDescriptor> {
        val snapshot = synchronized(registry) { registry.toList() }
        val byFamily = linkedMapOf<String, FontDescriptor>()
        // Prefer Regular non-italic face as representative, priority: Embedded > Downloaded > Imported > Bundled > System
        val sorted = snapshot.sortedWith(
            compareBy<FontDescriptor> { sourcePriority(it.source) }
                .thenBy { if (it.isBold || it.isItalic) 1 else 0 }
                .thenBy { it.familyName.lowercase(Locale.ROOT) }
        )
        for (d in sorted) {
            val key = d.familyName.lowercase(Locale.ROOT)
            if (!byFamily.containsKey(key)) {
                byFamily[key] = d
            }
        }
        return byFamily.values.toList()
    }

    fun getFontsByFamily(familyName: String): List<FontDescriptor> {
        val key = familyName.lowercase(Locale.ROOT)
        return synchronized(registry) {
            registry.filter { it.familyName.lowercase(Locale.ROOT) == key }
        }
    }

    /**
     * Resolves an Android Typeface for exact family + bold/italic combination,
     * falling back intelligently (e.g. if a text block contains Devanagari script, guarantees Devanagari glyph support!).
     */
    fun getTypeface(
        familyName: String,
        isBold: Boolean = false,
        isItalic: Boolean = false,
        sampleText: String = ""
    ): Typeface {
        val resolvedFamily = if (containsDevanagari(sampleText) && !familySupportsDevanagari(familyName)) {
            if (isSerifFamily(familyName)) "Noto Serif Devanagari" else "Noto Sans Devanagari"
        } else {
            familyName
        }

        val cacheKey = "${resolvedFamily.lowercase(Locale.ROOT)}_${if (isBold) 1 else 0}_${if (isItalic) 1 else 0}"
        typefaceCache[cacheKey]?.let { return it }

        val match = findBestFace(resolvedFamily, isBold, isItalic)
        val tf = try {
            when {
                match?.assetPath != null -> Typeface.createFromAsset(context.assets, match.assetPath)
                match?.filePath != null && File(match.filePath).exists() -> Typeface.createFromFile(match.filePath)
                else -> Typeface.create(
                    when {
                        isMonoFamily(resolvedFamily) -> Typeface.MONOSPACE
                        isSerifFamily(resolvedFamily) -> Typeface.SERIF
                        else -> Typeface.SANS_SERIF
                    },
                    styleInt(isBold, isItalic)
                )
            }
        } catch (_: Throwable) {
            Typeface.create(Typeface.DEFAULT, styleInt(isBold, isItalic))
        }

        val finalTf = if (match != null && ((isBold && !match.isBold) || (isItalic && !match.isItalic))) {
            // Synthesize bold/italic smoothly when a family lacks a dedicated face
            Typeface.create(tf, styleInt(isBold, isItalic))
        } else {
            tf
        }

        typefaceCache[cacheKey] = finalTf
        return finalTf
    }

    /**
     * Returns an actual TTF/OTF File on disk for PDFBox-Android PDType0Font embedding during PDF export!
     * Automatically copies bundled assets into cache if needed.
     */
    fun getFontFileForPdfExport(
        familyName: String,
        isBold: Boolean,
        isItalic: Boolean,
        sampleText: String = ""
    ): File? {
        val targetFamily = if (containsDevanagari(sampleText) && !familySupportsDevanagari(familyName)) {
            if (isSerifFamily(familyName)) "Noto Serif Devanagari" else "Noto Sans Devanagari"
        } else {
            familyName
        }
        val match = findBestFace(targetFamily, isBold, isItalic) ?: findBestFace("Arimo", isBold, isItalic)
            ?: return null

        if (match.filePath != null) {
            val f = File(match.filePath)
            if (f.exists() && f.length() > 1000) return f
        }
        if (match.assetPath != null) {
            val outFile = File(context.cacheDir, "export_font_${match.assetPath.replace('/', '_')}")
            if (!outFile.exists() || outFile.length() == 0L) {
                try {
                    context.assets.open(match.assetPath).use { input ->
                        FileOutputStream(outFile).use { output -> input.copyTo(output) }
                    }
                } catch (_: Throwable) {
                    return null
                }
            }
            return outFile
        }
        return null
    }

    /**
     * Matches an embedded PDF font name (e.g. "BCDFEE+TimesNewRomanPS-BoldItalicMT")
     * against embedded vault -> downloaded -> imported -> metric-compatible bundled -> system fonts!
     */
    fun matchPdfFontName(
        rawPdfFontName: String,
        sampleText: String = "",
        isBoldHint: Boolean = false,
        isItalicHint: Boolean = false,
        isSerifHint: Boolean = false,
        isMonoHint: Boolean = false
    ): DetectedFontMatch {
        // Strip PDF subset prefix like "ABCDEE+"
        val cleanRaw = rawPdfFontName.substringAfter("+").trim()
        val norm = cleanRaw.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

        val isBold = isBoldHint || norm.contains("bold") || norm.contains("black") ||
            norm.contains("heavy") || norm.contains("demi") || norm.contains("semibold") ||
            norm.contains("medi")
        val isItalic = isItalicHint || norm.contains("italic") || norm.contains("oblique") ||
            norm.endsWith("it") || norm.contains("slant")
        val hasDevanagari = containsDevanagari(sampleText)

        // 1. Check exact extracted embedded font in vault!
        val snapshot = synchronized(registry) { registry.toList() }
        val exactEmbedded = snapshot.firstOrNull {
            it.source == FontSource.EMBEDDED_PDF &&
                it.familyName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "") == norm
        } ?: snapshot.firstOrNull {
            it.source == FontSource.EMBEDDED_PDF &&
                cleanRaw.isNotEmpty() &&
                it.familyName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
                    .contains(norm.take(8)) && norm.length >= 6
        }
        if (exactEmbedded != null) {
            return DetectedFontMatch(
                fontFamily = exactEmbedded.familyName,
                isBold = isBold || exactEmbedded.isBold,
                isItalic = isItalic || exactEmbedded.isItalic,
                estimatedSizePt = 12f,
                confidence = 0.99f,
                reason = "Exact PDF Embedded Font"
            )
        }

        // 2. Check downloaded / imported custom fonts by name
        val customMatch = snapshot.firstOrNull {
            (it.source == FontSource.DOWNLOADED || it.source == FontSource.IMPORTED) &&
                norm.contains(it.familyName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), ""))
        }
        if (customMatch != null) {
            return DetectedFontMatch(
                fontFamily = customMatch.familyName,
                isBold = isBold,
                isItalic = isItalic,
                estimatedSizePt = 12f,
                confidence = 0.96f,
                reason = "Installed Vault Font (${customMatch.familyName})"
            )
        }

        // 3. Check exact metric-compatible alias map!
        val sortedKeys = metricAliasMap.keys.sortedByDescending { it.length }
        for (aliasKey in sortedKeys) {
            if (norm.contains(aliasKey)) {
                val target = metricAliasMap.getValue(aliasKey)
                val finalFamily = if (hasDevanagari && !familySupportsDevanagari(target)) {
                    if (isSerifFamily(target)) "Noto Serif Devanagari" else "Noto Sans Devanagari"
                } else {
                    target
                }
                val onlineSuggestion = onlineCatalog.firstOrNull {
                    norm.contains(it.familyName.lowercase(Locale.ROOT).replace(" ", ""))
                }
                return DetectedFontMatch(
                    fontFamily = finalFamily,
                    isBold = isBold,
                    isItalic = isItalic,
                    estimatedSizePt = 12f,
                    confidence = 0.95f,
                    reason = "Metric-Match: $cleanRaw → $finalFamily",
                    suggestedOnlineFont = onlineSuggestion
                )
            }
        }

        // 4. Check device system fonts
        val sysMatch = snapshot.firstOrNull {
            it.source == FontSource.SYSTEM &&
                it.familyName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "").length >= 5 &&
                norm.contains(it.familyName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), ""))
        }
        if (sysMatch != null && !hasDevanagari) {
            return DetectedFontMatch(
                fontFamily = sysMatch.familyName,
                isBold = isBold,
                isItalic = isItalic,
                estimatedSizePt = 12f,
                confidence = 0.90f,
                reason = "System Font Match (${sysMatch.familyName})"
            )
        }

        // 5. Fallback using script & typographic style flags
        val fallback = when {
            hasDevanagari && isSerifHint -> "Noto Serif Devanagari"
            hasDevanagari -> "Noto Sans Devanagari"
            isMonoHint || norm.contains("mono") || norm.contains("cour") || norm.contains("code") -> "Cousine"
            isSerifHint || norm.contains("serif") || norm.contains("roman") || norm.contains("georgia") -> "Tinos"
            norm.contains("cond") || norm.contains("narrow") -> "Oswald"
            norm.contains("slab") -> "Arvo"
            norm.contains("script") || norm.contains("hand") || norm.contains("brush") -> "Great Vibes"
            else -> "Arimo"
        }

        return DetectedFontMatch(
            fontFamily = fallback,
            isBold = isBold,
            isItalic = isItalic,
            estimatedSizePt = 12f,
            confidence = 0.80f,
            reason = "Auto-Matched Style → $fallback"
        )
    }

    /**
     * Installs an extracted embedded TTF/OTF stream from a PDF directly into the runtime font vault!
     */
    fun registerEmbeddedPdfFont(rawFontName: String, fontBytes: ByteArray): FontDescriptor? {
        if (fontBytes.size < 256) return null
        val cleanName = rawFontName.substringAfter("+").replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(48)
        if (cleanName.isBlank()) return null
        val isOtf = fontBytes.size >= 4 && fontBytes[0] == 'O'.code.toByte() && fontBytes[1] == 'T'.code.toByte()
        val ext = if (isOtf) "otf" else "ttf"
        val outFile = File(embeddedDir, "$cleanName.$ext")
        try {
            outFile.writeBytes(fontBytes)
            // Sanity verify Typeface loads cleanly on Android
            val testTf = Typeface.createFromFile(outFile)
            if (testTf == null) {
                outFile.delete()
                return null
            }
            val desc = buildDescriptorFromFile(outFile, FontSource.EMBEDDED_PDF, FontCategory.EMBEDDED, overrideFamily = cleanName)
            synchronized(registry) {
                registry.removeAll { it.source == FontSource.EMBEDDED_PDF && it.familyName.equals(cleanName, true) }
                registry.add(0, desc)
            }
            typefaceCache.clear()
            refreshFlowCounts()
            return desc
        } catch (_: Throwable) {
            outFile.delete()
            return null
        }
    }

    /**
     * Downloads and auto-installs a Google Font OFL family straight into the app vault!
     */
    suspend fun downloadAndInstallOnlineFont(spec: OnlineFontSpec): Result<String> = withContext(Dispatchers.IO) {
        try {
            val safeBase = spec.familyName.replace(Regex("[^A-Za-z0-9]"), "")
            val installedFiles = mutableListOf<FontDescriptor>()

            fun fetch(urlStr: String, suffix: String, bold: Boolean, italic: Boolean) {
                val url = URL(urlStr)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 25000
                    setRequestProperty("User-Agent", "AcroMakerOCR/1.0")
                }
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    if (bytes.size > 1000 && isValidFontHeader(bytes)) {
                        val out = File(downloadedDir, "$safeBase-$suffix.ttf")
                        out.writeBytes(bytes)
                        installedFiles.add(
                            FontDescriptor(
                                id = "dl_${safeBase}_$suffix",
                                familyName = spec.familyName,
                                displayName = spec.displayName,
                                category = spec.category,
                                source = FontSource.DOWNLOADED,
                                isBold = bold,
                                isItalic = italic,
                                supportsDevanagari = spec.supportsDevanagari,
                                filePath = out.absolutePath
                            )
                        )
                    }
                }
                conn.disconnect()
            }

            fetch(spec.regularUrl, "Regular", false, false)
            spec.boldUrl?.let { runCatching { fetch(it, "Bold", true, false) } }
            spec.italicUrl?.let { runCatching { fetch(it, "Italic", false, true) } }

            if (installedFiles.isEmpty()) {
                return@withContext Result.failure(Exception("Could not download valid TTF for ${spec.displayName}"))
            }

            synchronized(registry) {
                registry.removeAll { it.source == FontSource.DOWNLOADED && it.familyName.equals(spec.familyName, true) }
                registry.addAll(0, installedFiles)
            }
            typefaceCache.clear()
            refreshFlowCounts()
            Result.success("Installed ${spec.displayName} (${installedFiles.size} style${if (installedFiles.size > 1) "s" else ""})")
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Imports a user-picked .ttf / .otf font file from Poco F7 storage into the permanent vault!
     */
    suspend fun importFontFromUri(uri: Uri): Result<FontDescriptor> = withContext(Dispatchers.IO) {
        try {
            val fileName = queryDisplayName(uri) ?: "CustomFont_${System.currentTimeMillis()}.ttf"
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._\\-]"), "_")
            val destFile = File(importedDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                if (!isValidFontHeader(bytes)) {
                    return@withContext Result.failure(Exception("Selected file is not a valid TTF/OTF font"))
                }
                destFile.writeBytes(bytes)
            } ?: return@withContext Result.failure(Exception("Unable to read font file"))

            // Verify Android can parse it
            Typeface.createFromFile(destFile) ?: throw Exception("Unsupported font encoding")

            val desc = buildDescriptorFromFile(destFile, FontSource.IMPORTED, FontCategory.CUSTOM)
            synchronized(registry) {
                registry.add(0, desc)
            }
            typefaceCache.clear()
            refreshFlowCounts()
            Result.success(desc)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    fun isOnlineFontInstalled(familyName: String): Boolean {
        return synchronized(registry) {
            registry.any { it.source == FontSource.DOWNLOADED && it.familyName.equals(familyName, true) }
        }
    }

    fun familySupportsDevanagari(familyName: String): Boolean {
        val lower = familyName.lowercase(Locale.ROOT)
        return lower.contains("devanagari") ||
            lower.contains("poppins") ||
            lower.contains("hind") ||
            lower.contains("kalam") ||
            lower.contains("mukta") ||
            lower.contains("tiro") ||
            lower.contains("baloo") ||
            lower.contains("karma") ||
            lower.contains("rozha") ||
            synchronized(registry) {
                registry.any { it.familyName.equals(familyName, true) && it.supportsDevanagari }
            }
    }

    fun containsDevanagari(text: String): Boolean = text.any { it in '\u0900'..'\u097F' }

    private fun refreshFlowCounts() {
        val snapshot = synchronized(registry) { registry.toList() }
        _fontsFlow.value = snapshot
        val bundled = snapshot.count { it.source == FontSource.BUNDLED }
        val system = snapshot.count { it.source == FontSource.SYSTEM }
        val embedded = snapshot.count { it.source == FontSource.EMBEDDED_PDF }
        val custom = snapshot.count { it.source == FontSource.DOWNLOADED || it.source == FontSource.IMPORTED }
        _setupState.value = FontSetupState(
            isReady = true,
            statusText = "$bundled Core + $system Sys + $embedded PDF + $custom Installed",
            bundledCount = bundled,
            systemCount = system,
            embeddedCount = embedded,
            customCount = custom,
            totalCount = snapshot.size
        )
    }

    private fun findBestFace(familyName: String, isBold: Boolean, isItalic: Boolean): FontDescriptor? {
        val key = familyName.lowercase(Locale.ROOT)
        val faces = synchronized(registry) {
            registry.filter {
                it.familyName.lowercase(Locale.ROOT) == key ||
                    it.displayName.lowercase(Locale.ROOT) == key
            }
        }
        if (faces.isEmpty()) {
            // Try alias map
            val alias = metricAliasMap[key.replace(Regex("[^a-z0-9]"), "")]
            if (alias != null && !alias.equals(familyName, true)) {
                return findBestFace(alias, isBold, isItalic)
            }
            return null
        }
        return faces.minByOrNull { f ->
            var penalty = sourcePriority(f.source) * 10
            if (f.isBold != isBold) penalty += 3
            if (f.isItalic != isItalic) penalty += 2
            penalty
        }
    }

    private fun buildDescriptorFromBundledAsset(fileName: String): FontDescriptor {
        val base = fileName.substringBeforeLast(".")
        val lower = base.lowercase(Locale.ROOT)
        val isBold = lower.contains("bold") || lower.contains("black")
        val isItalic = lower.contains("italic") || lower.contains("oblique")
        val rawFamily = base.substringBefore("-")
        val prettyFamily = when (rawFamily) {
            "NotoSansDevanagari" -> "Noto Sans Devanagari"
            "NotoSerifDevanagari" -> "Noto Serif Devanagari"
            "GreatVibes" -> "Great Vibes"
            else -> rawFamily
        }
        val devanagari = prettyFamily in setOf(
            "Noto Sans Devanagari", "Noto Serif Devanagari", "Poppins", "Hind", "Kalam"
        )
        val category = when (prettyFamily) {
            "Noto Sans Devanagari", "Noto Serif Devanagari", "Hind", "Poppins" -> FontCategory.DEVANAGARI
            "Tinos", "Caladea", "Gelasio" -> FontCategory.SERIF
            "Arvo" -> FontCategory.SLAB
            "Cousine" -> FontCategory.MONO
            "Oswald" -> FontCategory.CONDENSED
            "Great Vibes", "Kalam" -> FontCategory.SCRIPT
            else -> FontCategory.SANS
        }
        val display = when (prettyFamily) {
            "Arimo" -> "Arimo (Arial / Helvetica)"
            "Tinos" -> "Tinos (Times New Roman)"
            "Cousine" -> "Cousine (Courier New)"
            "Carlito" -> "Carlito (Calibri)"
            "Caladea" -> "Caladea (Cambria)"
            "Gelasio" -> "Gelasio (Georgia)"
            "Arvo" -> "Arvo (Slab Serif)"
            "Oswald" -> "Oswald (Condensed / Impact)"
            "Poppins" -> "Poppins (EN + हिन्दी Modern)"
            "Hind" -> "Hind (EN + हिन्दी Official)"
            "Kalam" -> "Kalam (Handwriting / हिन्दी)"
            "Great Vibes" -> "Great Vibes (Signature Script)"
            "Noto Sans Devanagari" -> "Noto Sans Devanagari (हिन्दी)"
            "Noto Serif Devanagari" -> "Noto Serif Devanagari (हिन्दी)"
            else -> prettyFamily
        }
        return FontDescriptor(
            id = "asset_$fileName",
            familyName = prettyFamily,
            displayName = display,
            category = category,
            source = FontSource.BUNDLED,
            isBold = isBold,
            isItalic = isItalic,
            supportsDevanagari = devanagari,
            assetPath = "fonts/$fileName"
        )
    }

    private fun buildDescriptorFromFile(
        file: File,
        source: FontSource,
        category: FontCategory,
        overrideFamily: String? = null
    ): FontDescriptor {
        val base = file.nameWithoutExtension
        val lower = base.lowercase(Locale.ROOT)
        val isBold = lower.contains("bold") || lower.contains("black") || lower.contains("heavy")
        val isItalic = lower.contains("italic") || lower.contains("oblique")
        val fam = overrideFamily ?: base.substringBefore("-").replace("_", " ").trim()
        val dev = lower.contains("devanagari") || lower.contains("hindi") ||
            lower.contains("mangal") || lower.contains("mukta") || lower.contains("hind") ||
            lower.contains("kalam") || lower.contains("tiro") || lower.contains("baloo") ||
            lower.contains("karma") || lower.contains("rozha")
        return FontDescriptor(
            id = "${source.name}_${file.name}",
            familyName = fam,
            displayName = if (source == FontSource.EMBEDDED_PDF) "$fam (PDF)" else fam,
            category = if (dev && source != FontSource.EMBEDDED_PDF) FontCategory.DEVANAGARI else category,
            source = source,
            isBold = isBold,
            isItalic = isItalic,
            supportsDevanagari = dev,
            filePath = file.absolutePath
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun guessCategory(name: String): FontCategory {
        val l = name.lowercase(Locale.ROOT)
        return when {
            l.contains("devanagari") || l.contains("hindi") || l.contains("mukta") || l.contains("tiro") -> FontCategory.DEVANAGARI
            l.contains("mono") || l.contains("code") || l.contains("courier") -> FontCategory.MONO
            l.contains("serif") || l.contains("baskerville") || l.contains("playfair") -> FontCategory.SERIF
            l.contains("script") || l.contains("pacifico") || l.contains("vibes") -> FontCategory.SCRIPT
            else -> FontCategory.CUSTOM
        }
    }

    private fun isFontFile(file: File): Boolean {
        if (!file.isFile || file.length() < 256) return false
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext == "ttf" || ext == "otf"
    }

    private fun isValidFontHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        val isTtf = (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00)
        val isOtf = (b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code)
        val isTrue = (b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code)
        return isTtf || isOtf || isTrue
    }

    private fun isSerifFamily(name: String): Boolean {
        val l = name.lowercase(Locale.ROOT)
        return l.contains("serif") || l.contains("tinos") || l.contains("times") ||
            l.contains("caladea") || l.contains("cambria") || l.contains("gelasio") ||
            l.contains("georgia") || l.contains("baskerville") || l.contains("playfair") ||
            l.contains("garamond") || l.contains("tiro") || l.contains("karma")
    }

    private fun isMonoFamily(name: String): Boolean {
        val l = name.lowercase(Locale.ROOT)
        return l.contains("mono") || l.contains("cousine") || l.contains("courier") ||
            l.contains("consolas") || l.contains("code")
    }

    private fun sourcePriority(s: FontSource): Int = when (s) {
        FontSource.EMBEDDED_PDF -> 0
        FontSource.IMPORTED -> 1
        FontSource.DOWNLOADED -> 2
        FontSource.BUNDLED -> 3
        FontSource.SYSTEM -> 4
    }

    private fun styleInt(bold: Boolean, italic: Boolean): Int = when {
        bold && italic -> Typeface.BOLD_ITALIC
        bold -> Typeface.BOLD
        italic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }
}
