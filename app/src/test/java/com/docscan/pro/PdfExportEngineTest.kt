package com.docscan.pro

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.docscan.pro.ocr.OcrTextLine
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.PdfExportEngine
import com.docscan.pro.pdf.PdfExportOptions
import com.docscan.pro.pdf.PdfPageInput
import com.docscan.pro.pdf.PdfPageSize
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfExportEngineTest {

    private fun createSamplePageJpeg(dir: File, name: String): File {
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun generatesSearchablePdfWithVietnameseDiacritics() = runTest {
        val context = ApplicationProvider.getApplicationContext<DocScanApp>()
        val engine = PdfExportEngine(context)
        val tempDir = File(context.cacheDir, "pdf_test_1").apply { mkdirs() }
        val pageImg = createSamplePageJpeg(tempDir, "page1.jpg")
        val outPdf = File(tempDir, "searchable_vi.pdf")

        val ocrLines = listOf(
            OcrTextLine("Cộng hòa xã hội chủ nghĩa Việt Nam", 0.1f, 0.10f, 0.9f, 0.16f),
            OcrTextLine("Hóa đơn thanh toán điện tử 2026", 0.1f, 0.25f, 0.85f, 0.31f)
        )

        engine.generatePdf(
            pages = listOf(PdfPageInput(pageImg, ocrLines)),
            options = PdfExportOptions(
                fileName = "searchable_vi",
                pageSize = PdfPageSize.A4,
                quality = ExportQuality.MEDIUM,
                searchable = true,
                password = null
            ),
            outputFile = outPdf
        )

        assertTrue("PDF should exist and be non-empty", outPdf.exists() && outPdf.length() > 1000L)

        PDDocument.load(outPdf).use { doc ->
            assertEquals(1, doc.numberOfPages)
            val extracted = PDFTextStripper().getText(doc)
            assertTrue("Vietnamese line 1 must be searchable: $extracted", extracted.contains("Việt Nam"))
            assertTrue("Vietnamese diacritics preserved: $extracted", extracted.contains("Hóa đơn thanh toán điện tử 2026"))
        }
    }

    @Test
    fun generatesAesPasswordProtectedPdf() = runTest {
        val context = ApplicationProvider.getApplicationContext<DocScanApp>()
        val engine = PdfExportEngine(context)
        val tempDir = File(context.cacheDir, "pdf_test_2").apply { mkdirs() }
        val pageImg = createSamplePageJpeg(tempDir, "page1.jpg")
        val outPdf = File(tempDir, "locked.pdf")

        engine.generatePdf(
            pages = listOf(
                PdfPageInput(
                    pageImg,
                    listOf(OcrTextLine("Tài liệu mật DocScan Pro", 0.1f, 0.2f, 0.8f, 0.28f))
                )
            ),
            options = PdfExportOptions(
                fileName = "locked",
                pageSize = PdfPageSize.AUTO,
                quality = ExportQuality.COMPACT,
                searchable = true,
                password = "secret2026"
            ),
            outputFile = outPdf
        )

        assertTrue(outPdf.exists())

        // Opening without password MUST fail with InvalidPasswordException
        try {
            PDDocument.load(outPdf).use {
                fail("Encrypted PDF should not open without a password")
            }
        } catch (_: InvalidPasswordException) {
            // Expected!
        }

        // Opening with correct password MUST succeed and preserve searchable OCR text
        PDDocument.load(outPdf, "secret2026").use { doc ->
            assertTrue(doc.isEncrypted)
            assertEquals(1, doc.numberOfPages)
            val text = PDFTextStripper().getText(doc)
            assertTrue("Encrypted PDF text should extract after unlocking: $text", text.contains("Tài liệu mật"))
        }
    }

    @Test
    fun autoSavesRealPdfImmediatelyAfterCaptureAndUpdatesOnRename() = runTest {
        val app = ApplicationProvider.getApplicationContext<DocScanApp>()
        val tempDir = File(app.cacheDir, "auto_pdf_test").apply { mkdirs() }
        val page1 = createSamplePageJpeg(tempDir, "cap1.jpg")
        val page2 = createSamplePageJpeg(tempDir, "cap2.jpg")

        val docId = app.repository.saveCapturedPages(
            captures = listOf(
                com.docscan.pro.data.PendingCaptureInput(
                    sourceFile = page1,
                    detectedQuad = com.docscan.pro.imaging.DocumentQuad.FULL_IMAGE,
                    filter = com.docscan.pro.imaging.ScanFilter.AUTO_COLOR
                ),
                com.docscan.pro.data.PendingCaptureInput(
                    sourceFile = page2,
                    detectedQuad = com.docscan.pro.imaging.DocumentQuad.FULL_IMAGE,
                    filter = com.docscan.pro.imaging.ScanFilter.AUTO_COLOR
                )
            ),
            customTitle = "HopDong_2026"
        )

        val saved = app.repository.getDocument(docId)
        assertTrue("Document should exist", saved != null)
        val pdfPath = saved!!.document.pdfPath
        assertTrue("pdfPath should be populated immediately", !pdfPath.isNullOrBlank())
        val pdfFile = File(pdfPath!!)
        assertTrue("Auto-saved PDF must exist on disk", pdfFile.exists() && pdfFile.length() > 1000L)
        assertTrue("PDF filename should match title", pdfFile.name == "HopDong_2026.pdf")
        assertTrue("pdfSizeBytes should match disk size", saved.document.pdfSizeBytes == pdfFile.length())

        PDDocument.load(pdfFile).use { pdf ->
            assertEquals("Auto-saved PDF must contain all 2 pages", 2, pdf.numberOfPages)
        }

        // Renaming document should automatically rename/sync the PDF file
        app.repository.renameDocument(docId, "HopDong_ChinhThuc")
        val renamed = app.repository.getDocument(docId)!!
        val renamedPdf = File(renamed.document.pdfPath!!)
        assertTrue("Renamed PDF should exist", renamedPdf.exists())
        assertEquals("HopDong_ChinhThuc.pdf", renamedPdf.name)
        assertTrue("Old internal PDF should be cleaned up", !pdfFile.exists())
    }
}
