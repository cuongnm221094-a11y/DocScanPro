package com.docscan.pro

import android.app.Application
import com.docscan.pro.data.AppSettingsRepository
import com.docscan.pro.data.DocScanDatabase
import com.docscan.pro.data.DocumentRepository
import com.docscan.pro.imaging.AiDocumentCornerDetector
import com.docscan.pro.ocr.OcrEngine
import com.docscan.pro.pdf.PdfExportEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class DocScanApp : Application() {

    lateinit var settingsRepository: AppSettingsRepository
        private set
    lateinit var database: DocScanDatabase
        private set
    lateinit var ocrEngine: OcrEngine
        private set
    lateinit var pdfExportEngine: PdfExportEngine
        private set
    lateinit var repository: DocumentRepository
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        AiDocumentCornerDetector.init(applicationContext)
        settingsRepository = AppSettingsRepository(this)
        database = DocScanDatabase.getInstance(this)
        ocrEngine = OcrEngine(this)
        pdfExportEngine = PdfExportEngine(this)
        repository = DocumentRepository(
            context = this,
            dao = database.dao(),
            ocrEngine = ocrEngine,
            pdfExportEngine = pdfExportEngine,
            settingsRepository = settingsRepository
        )
    }
}
