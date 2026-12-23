package com.docscan.pro.pdf

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.docscan.pro.ocr.OcrTextLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ReadingOrderMode(val displayNameVi: String) {
    AUTO("Tự nhận hàng hoặc cột"),
    TABLE_ROWS("Theo hàng của bảng"),
    COLUMNS("Theo cột văn bản")
}

data class DocxPageContent(
    val fullText: String,
    val lines: List<OcrTextLine> = emptyList()
)

/**
 * Pure-Kotlin standards-compliant Microsoft Word (`.docx` / OOXML) generator.
 *
 * Writes clean UTF-8 WordprocessingML directly via [ZipOutputStream] with ZERO bloated third-party
 * dependencies (0 KB APK size overhead), preserving full Vietnamese diacritics, paragraph spacing,
 * tab-aligned table rows, multi-column reading order, and explicit page breaks.
 */
object DocxExportEngine {

    const val DOCX_MIME_TYPE =
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    suspend fun generateDocx(
        pages: List<DocxPageContent>,
        documentTitle: String,
        readingOrder: ReadingOrderMode = ReadingOrderMode.AUTO,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()

        val documentXml = buildDocumentXml(pages, documentTitle, readingOrder)

        ZipOutputStream(FileOutputStream(outputFile)).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", CONTENT_TYPES_XML)
            writeZipEntry(zip, "_rels/.rels", ROOT_RELS_XML)
            writeZipEntry(zip, "word/_rels/document.xml.rels", DOC_RELS_XML)
            writeZipEntry(zip, "word/styles.xml", STYLES_XML)
            writeZipEntry(zip, "word/document.xml", documentXml)
        }
        outputFile
    }

    suspend fun saveDocxToPublicDownloads(
        context: Context,
        sourceDocx: File,
        displayName: String
    ): Uri? = withContext(Dispatchers.IO) {
        val safeName = PdfExportEngine.sanitizeFileName(displayName).let {
            if (it.endsWith(".docx", ignoreCase = true)) it else "$it.docx"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, DOCX_MIME_TYPE)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DocScanPro")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceDocx).use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DocScanPro"
            )
            dir.mkdirs()
            val dest = File(dir, safeName)
            FileInputStream(sourceDocx).use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out) }
            }
            Uri.fromFile(dest)
        }
    }

    /**
     * Arranges OCR lines into logical paragraphs (preserving table rows via `\t` or 2-column reading order).
     */
    fun arrangePageParagraphs(
        page: DocxPageContent,
        readingOrder: ReadingOrderMode
    ): List<String> {
        val validLines = page.lines.filter { it.text.isNotBlank() }
        if (validLines.isEmpty()) {
            return page.fullText
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .split("\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }

        val effectiveMode = when (readingOrder) {
            ReadingOrderMode.AUTO -> detectBestReadingOrder(validLines)
            else -> readingOrder
        }

        return when (effectiveMode) {
            ReadingOrderMode.TABLE_ROWS -> groupIntoTableRows(validLines)
            ReadingOrderMode.COLUMNS -> groupByColumns(validLines)
            ReadingOrderMode.AUTO -> groupTopToBottom(validLines)
        }
    }

    private fun detectBestReadingOrder(lines: List<OcrTextLine>): ReadingOrderMode {
        if (lines.size < 4) return ReadingOrderMode.TABLE_ROWS

        // Check if many lines share horizontal Y bands with horizontal separation (table/form)
        val rows = clusterIntoRows(lines)
        val multiCellRows = rows.count { it.size >= 2 }
        if (multiCellRows >= 2 && multiCellRows.toFloat() / rows.size >= 0.25f) {
            // Check whether it's a clean 2-column article (consistent vertical gutter near x=0.5)
            val leftCol = lines.count { it.right <= 0.51f }
            val rightCol = lines.count { it.left >= 0.49f }
            val crossingCenter = lines.count { it.left < 0.46f && it.right > 0.54f }
            if (leftCol >= 4 && rightCol >= 4 && crossingCenter <= max(1, lines.size / 8)) {
                return ReadingOrderMode.COLUMNS
            }
            return ReadingOrderMode.TABLE_ROWS
        }
        return ReadingOrderMode.AUTO
    }

    private fun clusterIntoRows(lines: List<OcrTextLine>): List<List<OcrTextLine>> {
        val sorted = lines.sortedWith(compareBy<OcrTextLine> { (it.top + it.bottom) * 0.5f }.thenBy { it.left })
        val rows = mutableListOf<MutableList<OcrTextLine>>()
        for (line in sorted) {
            val midY = (line.top + line.bottom) * 0.5f
            val h = (line.bottom - line.top).coerceAtLeast(0.012f)
            val targetRow = rows.lastOrNull { row ->
                val refMidY = row.map { (it.top + it.bottom) * 0.5f }.average().toFloat()
                val refH = row.map { (it.bottom - it.top).coerceAtLeast(0.012f) }.minOrNull() ?: h
                abs(midY - refMidY) <= max(0.010f, min(h, refH) * 0.62f)
            }
            if (targetRow != null) {
                targetRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }
        return rows.map { row -> row.sortedBy { it.left } }
    }

    private fun groupIntoTableRows(lines: List<OcrTextLine>): List<String> {
        return clusterIntoRows(lines).map { row ->
            row.joinToString("\t") { it.text.trim() }
        }.filter { it.isNotBlank() }
    }

    private fun groupByColumns(lines: List<OcrTextLine>): List<String> {
        val header = mutableListOf<OcrTextLine>()
        val left = mutableListOf<OcrTextLine>()
        val right = mutableListOf<OcrTextLine>()
        for (l in lines) {
            val midX = (l.left + l.right) * 0.5f
            when {
                l.left < 0.44f && l.right > 0.56f -> header.add(l)
                midX < 0.50f -> left.add(l)
                else -> right.add(l)
            }
        }
        val out = mutableListOf<String>()
        out.addAll(groupTopToBottom(header))
        out.addAll(groupTopToBottom(left))
        out.addAll(groupTopToBottom(right))
        return out
    }

    private fun groupTopToBottom(lines: List<OcrTextLine>): List<String> {
        if (lines.isEmpty()) return emptyList()
        val rows = clusterIntoRows(lines)
        return rows.map { row ->
            row.joinToString(" ") { it.text.trim() }
        }.filter { it.isNotBlank() }
    }

    private fun buildDocumentXml(
        pages: List<DocxPageContent>,
        documentTitle: String,
        readingOrder: ReadingOrderMode
    ): String {
        val sb = StringBuilder(4096)
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append(
            """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>"""
        )

        if (documentTitle.isNotBlank()) {
            sb.append("""<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t xml:space="preserve">""")
            sb.append(escapeXml(documentTitle))
            sb.append("""</w:t></w:r></w:p>""")
        }

        pages.forEachIndexed { pageIdx, page ->
            val paragraphs = arrangePageParagraphs(page, readingOrder)
            if (paragraphs.isEmpty()) {
                sb.append("""<w:p><w:r><w:t xml:space="preserve">(Trang ${pageIdx + 1} chưa có nội dung văn bản OCR)</w:t></w:r></w:p>""")
            } else {
                for (para in paragraphs) {
                    sb.append("""<w:p><w:pPr><w:spacing w:after="100" w:line="276" w:lineRule="auto"/></w:pPr>""")
                    val segments = para.split("\t")
                    segments.forEachIndexed { segIdx, seg ->
                        if (segIdx > 0) {
                            sb.append("""<w:r><w:tab/></w:r>""")
                        }
                        sb.append("""<w:r><w:t xml:space="preserve">""")
                        sb.append(escapeXml(seg))
                        sb.append("""</w:t></w:r>""")
                    }
                    sb.append("""</w:p>""")
                }
            }

            if (pageIdx < pages.lastIndex) {
                sb.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
            }
        }

        // Standard A4 page size (11906 x 16838 twips) with 1-inch margins
        sb.append(
            """<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr>"""
        )
        sb.append("""</w:body></w:document>""")
        return sb.toString()
    }

    private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun escapeXml(raw: String): String {
        val out = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when {
                ch == '&' -> out.append("&amp;")
                ch == '<' -> out.append("&lt;")
                ch == '>' -> out.append("&gt;")
                ch == '"' -> out.append("&quot;")
                ch == '\'' -> out.append("&apos;")
                ch == '\t' || ch == '\n' || ch == '\r' || ch.code >= 0x20 -> out.append(ch)
            }
        }
        return out.toString()
    }

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private const val DOC_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault>
      <w:rPr>
        <w:rFonts w:ascii="Arial" w:hAnsi="Arial" w:cs="Arial"/>
        <w:sz w:val="22"/>
        <w:szCs w:val="22"/>
      </w:rPr>
    </w:rPrDefault>
  </w:docDefaults>
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/>
    <w:pPr><w:spacing w:before="120" w:after="200"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="30"/><w:color w:val="1473E6"/></w:rPr>
  </w:style>
</w:styles>"""
}
