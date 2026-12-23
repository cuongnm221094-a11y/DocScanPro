package com.docscan.pro

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.docscan.pro.data.PendingCaptureInput
import com.docscan.pro.data.ScanDraftManager
import com.docscan.pro.imaging.DocumentFilterEngine
import com.docscan.pro.imaging.DocumentQuad
import com.docscan.pro.imaging.FilterIntensity
import com.docscan.pro.imaging.PerspectiveTransformer
import com.docscan.pro.imaging.ScanFilter
import com.docscan.pro.ocr.OcrTextLine
import com.docscan.pro.pdf.DocxExportEngine
import com.docscan.pro.pdf.DocxPageContent
import com.docscan.pro.pdf.ExportQuality
import com.docscan.pro.pdf.PdfExportEngine
import com.docscan.pro.pdf.PdfExportOptions
import com.docscan.pro.pdf.PdfPageEditSpec
import com.docscan.pro.pdf.PdfPageInput
import com.docscan.pro.pdf.PdfPageSize
import com.docscan.pro.pdf.PdfToolsEngine
import com.docscan.pro.pdf.ReadingOrderMode
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V33OfficeToolsTest {

    private fun createSampleJpeg(dir: File, name: String, width: Int = 360, height: Int = 480): File {
        dir.mkdirs()
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height) { Color.rgb(240, 236, 224) }
        // Draw dark synthetic text bars
        for (rowIdx in 0 until 8) {
            val y0 = 50 + rowIdx * 45
            for (y in y0 until (y0 + 8).coerceAtMost(height)) {
                for (x in 40 until (width - 40)) {
                    pixels[y * width + x] = Color.rgb(25, 28, 35)
                }
            }
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bmp.recycle()
        return file
    }

    private fun readZipText(zipFile: File, entryName: String): String {
        ZipFile(zipFile).use { zf ->
            val entry = zf.getEntry(entryName)
            assertTrue("Missing ZIP entry: $entryName", entry != null)
            return zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
        }
    }

    @Test
    fun generatesValidDocxWithVietnameseDiacriticsTableTabsColumnsAndPageBreak() = runTest {
        val context = ApplicationProvider.getApplicationContext<DocScanApp>()
        val dir = File(context.cacheDir, "v33_docx_test").apply { mkdirs() }
        val outDocx = File(dir, "BienBan_2026.docx")

        // Page 1: table-like rows (two cells on same Y band) + XML special characters
        val tableLines = listOf(
            OcrTextLine("Cộng hòa xã hội chủ nghĩa Việt Nam", 0.10f, 0.05f, 0.90f, 0.10f),
            OcrTextLine("Hạng mục & Mô tả", 0.08f, 0.20f, 0.42f, 0.24f),
            OcrTextLine("Thành tiền <VNĐ>", 0.58f, 0.205f, 0.92f, 0.245f),
            OcrTextLine("Máy quét A4", 0.08f, 0.30f, 0.38f, 0.34f),
            OcrTextLine("2.500.000 đ", 0.62f, 0.302f, 0.90f, 0.342f)
        )
        // Page 2: two-column layout
        val colLines = listOf(
            OcrTextLine("Cột trái dòng 1", 0.06f, 0.10f, 0.44f, 0.14f),
            OcrTextLine("Cột trái dòng 2", 0.06f, 0.18f, 0.44f, 0.22f),
            OcrTextLine("Cột phải dòng 1", 0.56f, 0.10f, 0.94f, 0.14f),
            OcrTextLine("Cột phải dòng 2", 0.56f, 0.18f, 0.94f, 0.22f)
        )

        val tableArranged = DocxExportEngine.arrangePageParagraphs(
            DocxPageContent("", tableLines),
            ReadingOrderMode.TABLE_ROWS
        )
        assertTrue("Table mode should join same-row cells with tab", tableArranged.any { it.contains("\t") })

        val columnArranged = DocxExportEngine.arrangePageParagraphs(
            DocxPageContent("", colLines),
            ReadingOrderMode.COLUMNS
        )
        assertEquals(
            listOf("Cột trái dòng 1", "Cột trái dòng 2", "Cột phải dòng 1", "Cột phải dòng 2"),
            columnArranged
        )

        DocxExportEngine.generateDocx(
            pages = listOf(
                DocxPageContent("", tableLines),
                DocxPageContent("", colLines)
            ),
            documentTitle = "Biên bản nghiệm thu",
            readingOrder = ReadingOrderMode.TABLE_ROWS,
            outputFile = outDocx
        )

        assertTrue("DOCX must exist and be non-empty", outDocx.exists() && outDocx.length() > 500L)
        val contentTypes = readZipText(outDocx, "[Content_Types].xml")
        val rels = readZipText(outDocx, "_rels/.rels")
        val docXml = readZipText(outDocx, "word/document.xml")

        assertTrue(contentTypes.contains("wordprocessingml.document.main+xml"))
        assertTrue(rels.contains("word/document.xml"))
        assertTrue("Vietnamese text preserved", docXml.contains("Cộng hòa xã hội chủ nghĩa Việt Nam"))
        assertTrue("XML ampersand escaped", docXml.contains("Hạng mục &amp; Mô tả"))
        assertTrue("XML angle brackets escaped", docXml.contains("&lt;VNĐ&gt;"))
        assertTrue("Table tab element emitted", docXml.contains("<w:tab/>"))
        assertTrue("Multi-page break emitted", docXml.contains("<w:br w:type=\"page\"/>"))
    }

    @Test
    fun mergesAndSplitsReordersRotatesPdfsLosslesslyPreservingSearchableText() = runTest {
        val context = ApplicationProvider.getApplicationContext<DocScanApp>()
        val dir = File(context.cacheDir, "v33_pdf_tools_test").apply { mkdirs() }
        val exportEngine = PdfExportEngine(context)
        val toolsEngine = PdfToolsEngine(context)
        val img = createSampleJpeg(dir, "base.jpg")

        val pdf1 = File(dir, "part1.pdf")
        val pdf2 = File(dir, "part2.pdf")
        exportEngine.generatePdf(
            pages = listOf(
                PdfPageInput(img, listOf(OcrTextLine("Trang một tài liệu A", 0.1f, 0.1f, 0.8f, 0.16f))),
                PdfPageInput(img, listOf(OcrTextLine("Trang hai tài liệu A", 0.1f, 0.1f, 0.8f, 0.16f)))
            ),
            options = PdfExportOptions("part1", PdfPageSize.A4, ExportQuality.COMPACT, searchable = true),
            outputFile = pdf1
        )
        exportEngine.generatePdf(
            pages = listOf(
                PdfPageInput(img, listOf(OcrTextLine("Trang ba tài liệu B", 0.1f, 0.1f, 0.8f, 0.16f))),
                PdfPageInput(img, listOf(OcrTextLine("Trang bốn tài liệu B", 0.1f, 0.1f, 0.8f, 0.16f)))
            ),
            options = PdfExportOptions("part2", PdfPageSize.A4, ExportQuality.COMPACT, searchable = true),
            outputFile = pdf2
        )

        // 1. Inspect + Merge losslessly
        val info1 = toolsEngine.inspectLocalPdf(pdf1, "part1.pdf")
        assertEquals(2, info1.pageCount)
        assertFalse(info1.hasDigitalSignature)

        val mergedPdf = File(dir, "merged.pdf")
        toolsEngine.mergePdfs(listOf(pdf1, pdf2), mergedPdf)
        PDDocument.load(mergedPdf).use { doc ->
            assertEquals("Merged PDF should have 4 pages", 4, doc.numberOfPages)
            val text = PDFTextStripper().getText(doc)
            assertTrue("Contains text from PDF 1", text.contains("Trang một tài liệu A"))
            assertTrue("Contains text from PDF 2", text.contains("Trang bốn tài liệu B"))
        }

        // 2. Parse page range + Split/Reorder/Rotate losslessly
        val parsed = PdfToolsEngine.parsePageRangeSpec("3, 1-2", 4)
        assertEquals(listOf(2, 0, 1), parsed)

        val rebuiltPdf = File(dir, "rebuilt.pdf")
        toolsEngine.rebuildPdfPages(
            sourcePdf = mergedPdf,
            pageSpecs = listOf(
                PdfPageEditSpec(sourcePageIndex = 2, extraRotationDegrees = 90),
                PdfPageEditSpec(sourcePageIndex = 0, extraRotationDegrees = 180)
            ),
            outputFile = rebuiltPdf
        )
        PDDocument.load(rebuiltPdf).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertEquals(90, doc.getPage(0).rotation)
            assertEquals(180, doc.getPage(1).rotation)
            val page1Text = PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(doc)
            val page2Text = PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(doc)
            assertTrue("First page of rebuilt PDF is original page 3", page1Text.contains("Trang ba"))
            assertTrue("Second page of rebuilt PDF is original page 1", page2Text.contains("Trang một"))
        }
    }

    @Test
    fun scanDraftManagerPersistsReloadsAndClearsAcrossInstances() {
        val context = ApplicationProvider.getApplicationContext<DocScanApp>()
        val tmpDir = File(context.cacheDir, "v33_draft_src").apply { mkdirs() }
        val src1 = createSampleJpeg(tmpDir, "shot1.jpg")
        val src2 = createSampleJpeg(tmpDir, "shot2.jpg")

        val mgr1 = ScanDraftManager(context)
        mgr1.clearDraft()
        assertEquals(0, mgr1.draftCount.value)

        val saved = mgr1.saveDraftPages(
            listOf(
                PendingCaptureInput(src1, DocumentQuad.FULL_IMAGE, ScanFilter.BRIGHTEN, 90, 1.35f, 0.4f),
                PendingCaptureInput(src2, DocumentQuad.FULL_IMAGE, ScanFilter.INK_CRISP, 0, 0.65f, 0.2f)
            )
        )
        assertEquals(2, saved.size)
        assertEquals(2, mgr1.draftCount.value)

        // Simulate original temp files wiped by OS cache eviction — durable draft copies must survive!
        src1.delete()
        src2.delete()

        val freshMgr = ScanDraftManager(context)
        assertEquals(2, freshMgr.draftCount.value)
        val restored = freshMgr.loadDraftPages()
        assertEquals(2, restored.size)
        assertEquals(ScanFilter.BRIGHTEN, restored[0].filter)
        assertEquals(90, restored[0].rotationDegrees)
        assertEquals(1.35f, restored[0].filterIntensity, 0.01f)
        assertEquals(0.4f, restored[0].sharpness, 0.01f)
        assertEquals(ScanFilter.INK_CRISP, restored[1].filter)
        assertTrue(restored.all { it.sourceFile.exists() && it.sourceFile.length() > 0L })

        freshMgr.clearDraft()
        assertEquals(0, freshMgr.draftCount.value)
        assertTrue(freshMgr.loadDraftPages().isEmpty())
    }

    @Test
    fun newFilterPresetsIntensitySharpnessAndSoftDeskewWorkCorrectly() {
        // 1. Test new filter presets & intensity scaling
        val w = 240
        val h = 240
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                // Warm dim paper with dark ink band in the middle
                val isInk = (y in 90..102 || y in 135..147) && (x in 30..210)
                pixels[y * w + x] = if (isInk) Color.rgb(35, 38, 42) else Color.rgb(185, 178, 162)
            }
        }
        src.setPixels(pixels, 0, w, 0, 0, w, h)

        val lightAuto = DocumentFilterEngine.applyFilter(
            src,
            ScanFilter.AUTO_COLOR,
            filterIntensity = FilterIntensity.LIGHT.factor
        )
        val strongAuto = DocumentFilterEngine.applyFilter(
            src,
            ScanFilter.AUTO_COLOR,
            filterIntensity = FilterIntensity.STRONG.factor,
            sharpness = 0.6f
        )
        val brighten = DocumentFilterEngine.applyFilter(src, ScanFilter.BRIGHTEN)
        val softColor = DocumentFilterEngine.applyFilter(src, ScanFilter.SOFT_COLOR)
        val inkCrisp = DocumentFilterEngine.applyFilter(src, ScanFilter.INK_CRISP)

        // All new presets whiten paper well above input (185) and keep ink dark
        for (bmp in listOf(lightAuto, strongAuto, brighten, softColor, inkCrisp)) {
            val paperPx = bmp.getPixel(120, 40)
            val inkPx = bmp.getPixel(120, 96)
            val paperLuma = (Color.red(paperPx) + Color.green(paperPx) + Color.blue(paperPx)) / 3
            val inkLuma = (Color.red(inkPx) + Color.green(inkPx) + Color.blue(inkPx)) / 3
            assertTrue("Paper should be clean bright ($paperLuma)", paperLuma >= 215)
            assertTrue("Ink should remain crisp dark ($inkLuma)", inkLuma <= 95)
        }

        // Verify intensity actually changes output between LIGHT and STRONG
        assertNotEquals(lightAuto.getPixel(120, 96), strongAuto.getPixel(120, 96))

        src.recycle()
        lightAuto.recycle()
        strongAuto.recycle()
        brighten.recycle()
        softColor.recycle()
        inkCrisp.recycle()

        // 2. Test Soft Deskew projection-profile estimator on straight vs tilted lines
        val dw = 240
        val dh = 240
        val straightPixels = IntArray(dw * dh) { Color.WHITE }
        for (line in 0 until 8) {
            val cy = 36 + line * 24
            for (dy in -1..1) {
                val y = cy + dy
                for (x in 28 until dw - 28) {
                    straightPixels[y * dw + x] = Color.BLACK
                }
            }
        }
        val straightAngle = PerspectiveTransformer.estimateSkewAngleFromPixels(straightPixels, dw, dh)
        assertEquals("Straight lines must return 0 deg", 0f, straightAngle, 0.01f)

        // Create text lines tilted by -2.5 degrees (needs +2.5 degree clockwise correction)
        val tiltedPixels = IntArray(dw * dh) { Color.WHITE }
        val tiltRad = Math.toRadians(-2.5)
        val sinT = sin(tiltRad)
        val cosT = cos(tiltRad)
        for (line in 0 until 8) {
            val baseY = (36 + line * 24) - dh / 2.0
            for (x in 30 until dw - 30) {
                val dx = x - dw / 2.0
                val rotY = (dx * sinT + baseY * cosT + dh / 2.0).toInt()
                for (dy in -1..1) {
                    val py = rotY + dy
                    if (py in 0 until dh) {
                        tiltedPixels[py * dw + x] = Color.BLACK
                    }
                }
            }
        }
        val detectedCorrection = PerspectiveTransformer.estimateSkewAngleFromPixels(tiltedPixels, dw, dh)
        assertTrue(
            "Expected deskew angle near +2.5° (within ±1.0°), got $detectedCorrection",
            abs(detectedCorrection - 2.5f) <= 1.0f
        )
    }

    @Test
    fun manualOcrProofreadingSyncsIntoSearchablePdfAndWordExport() = runTest {
        val app = ApplicationProvider.getApplicationContext<DocScanApp>()
        val tmpDir = File(app.cacheDir, "v33_proofread_test").apply { mkdirs() }
        val shot = createSampleJpeg(tmpDir, "proofread.jpg")

        val docId = app.repository.saveCapturedPages(
            captures = listOf(PendingCaptureInput(shot, DocumentQuad.FULL_IMAGE, ScanFilter.AUTO_COLOR)),
            customTitle = "SoatChu_2026"
        )
        val savedDoc = app.repository.getDocument(docId)!!
        val pageId = savedDoc.orderedPages.first().id

        val proofreadText = "Hợp đồng kinh tế số 2026/HĐKT\nBên A: Công ty Cổ phần Minh Tâm"
        app.repository.updateManualOcrText(pageId, proofreadText)

        // Verify Searchable PDF was synced with the proofread Vietnamese text
        val updatedDoc = app.repository.getDocument(docId)!!
        val pdfFile = File(updatedDoc.document.pdfPath!!)
        PDDocument.load(pdfFile).use { pdf ->
            val extracted = PDFTextStripper().getText(pdf)
            assertTrue("Proofread text synced to PDF: $extracted", extracted.contains("2026/HĐKT"))
            assertTrue("Vietnamese line synced to PDF: $extracted", extracted.contains("Minh Tâm"))
        }

        // Verify Word (.docx) export uses the proofread text cleanly
        val docxFile = app.repository.exportDocumentToDocx(
            documentId = docId,
            fileName = "SoatChu_Word",
            readingOrder = ReadingOrderMode.AUTO
        )
        assertTrue(docxFile.exists() && docxFile.length() > 500L)
        val xml = readZipText(docxFile, "word/document.xml")
        assertTrue("Word XML contains proofread heading", xml.contains("Hợp đồng kinh tế số 2026/HĐKT"))
        assertTrue("Word XML contains proofread line 2", xml.contains("Công ty Cổ phần Minh Tâm"))
    }
}
