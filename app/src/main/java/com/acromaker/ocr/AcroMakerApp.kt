package com.acromaker.ocr

import android.app.Application
import com.acromaker.ocr.fonts.FontVaultManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class AcroMakerApp : Application() {
    lateinit var fontVault: FontVaultManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Initialize PDFBox-Android resource loader so TrueType/glyph parsing works everywhere
        try {
            PDFBoxResourceLoader.init(this)
        } catch (_: Throwable) {
        }
        fontVault = FontVaultManager(this)
    }

    companion object {
        lateinit var instance: AcroMakerApp
            private set
    }
}
