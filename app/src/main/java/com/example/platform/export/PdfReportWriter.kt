package com.example.platform.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

data class PdfReportSection(
    val title: String,
    val subtitle: String,
    val driverLine: String,
    val generatedLine: String,
    val summaryItems: List<Pair<String, String>>,
    val telebirrShareRatio: Float,
    val cashShareRatio: Float,
    val breakdownTitle: String,
    val tableHeaders: List<String>,
    val tableRows: List<List<String>>,
    val footerPrefix: String,
)

/**
 * Generates clean multi-page A4 PDF reports using Android's native PdfDocument API on device
 * (supporting full Ethiopic/Amharic Unicode shaping via Canvas), with a standards-compliant
 * PDF-1.4 stream fallback when native PdfDocument is unavailable in JVM test environments.
 */
object PdfReportWriter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val MARGIN_TOP = 36f
    private const val MARGIN_BOTTOM = 40f

    fun writePdf(
        section: PdfReportSection,
        outputStream: OutputStream,
    ) {
        val nativeSuccess = try {
            writeWithAndroidPdfDocument(section, outputStream)
            true
        } catch (_: IllegalStateException) {
            false
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: RuntimeException) {
            false
        }

        if (!nativeSuccess) {
            writeFallbackPdf14(section, outputStream)
        }
    }

    private fun writeWithAndroidPdfDocument(
        section: PdfReportSection,
        outputStream: OutputStream,
    ) {
        val document = PdfDocument()
        try {
            var pageNumber = 1
            var page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            )
            var canvas = page.canvas
            var y = MARGIN_TOP

            y = drawHeader(canvas, section, y)
            y = drawSummaryGrid(canvas, section, y)
            y = drawBreakdownHeader(canvas, section.breakdownTitle, section.tableHeaders, y)

            val rowHeight = 24f
            section.tableRows.forEachIndexed { index, row ->
                if (y + rowHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    drawFooter(canvas, section.footerPrefix, pageNumber)
                    document.finishPage(page)
                    pageNumber += 1
                    page = document.startPage(
                        PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                    )
                    canvas = page.canvas
                    y = MARGIN_TOP
                    y = drawTableHeaders(canvas, section.tableHeaders, y)
                }
                drawTableRow(canvas, row, y, index % 2 == 1)
                y += rowHeight
            }

            if (section.tableRows.isEmpty()) {
                val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.DKGRAY
                    textSize = 10f
                }
                canvas.drawText("-", MARGIN_X + 6f, y + 16f, emptyPaint)
            }

            drawFooter(canvas, section.footerPrefix, pageNumber)
            document.finishPage(page)
            document.writeTo(outputStream)
        } finally {
            runCatching { document.close() }
        }
    }

    private fun drawHeader(canvas: Canvas, section: PdfReportSection, startY: Float): Float {
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(19, 78, 74)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 242, 238)
            textSize = 9.5f
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9f
        }

        val bannerBottom = startY + 56f
        canvas.drawRoundRect(
            RectF(MARGIN_X, startY, PAGE_WIDTH - MARGIN_X, bannerBottom),
            8f,
            8f,
            bannerPaint,
        )
        canvas.drawText(section.title, MARGIN_X + 14f, startY + 23f, titlePaint)
        canvas.drawText(section.subtitle, MARGIN_X + 14f, startY + 41f, subPaint)

        var y = bannerBottom + 14f
        if (section.driverLine.isNotBlank()) {
            canvas.drawText(section.driverLine, MARGIN_X, y, metaPaint)
            y += 14f
        }
        canvas.drawText(section.generatedLine, MARGIN_X, y, metaPaint)
        return y + 12f
    }

    private fun drawSummaryGrid(canvas: Canvas, section: PdfReportSection, startY: Float): Float {
        val boxBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(244, 247, 246)
        }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(208, 218, 215)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(88, 99, 97)
            textSize = 8.5f
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(22, 34, 32)
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val contentWidth = PAGE_WIDTH - 2 * MARGIN_X
        val colCount = 2
        val colWidth = contentWidth / colCount
        val rowCount = (section.summaryItems.size + 1) / colCount
        val cellHeight = 30f
        val barAreaHeight = 16f
        val totalHeight = rowCount * cellHeight + barAreaHeight + 12f

        val rect = RectF(MARGIN_X, startY, PAGE_WIDTH - MARGIN_X, startY + totalHeight)
        canvas.drawRoundRect(rect, 8f, 8f, boxBg)
        canvas.drawRoundRect(rect, 8f, 8f, border)

        section.summaryItems.forEachIndexed { idx, (label, value) ->
            val col = idx % colCount
            val row = idx / colCount
            val x = MARGIN_X + 12f + col * colWidth
            val cellY = startY + 14f + row * cellHeight
            canvas.drawText(truncateText(label, 34), x, cellY, labelPaint)
            canvas.drawText(truncateText(value, 34), x, cellY + 13f, valuePaint)
        }

        val barTop = startY + rowCount * cellHeight + 8f
        val barLeft = MARGIN_X + 12f
        val barRight = PAGE_WIDTH - MARGIN_X - 12f
        val barWidth = barRight - barLeft
        val tbWidth = barWidth * section.telebirrShareRatio.coerceIn(0f, 1f)
        val tbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(15, 118, 110) }
        val cashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(180, 83, 9) }

        if (tbWidth > 0f) {
            canvas.drawRect(barLeft, barTop, barLeft + tbWidth, barTop + 8f, tbPaint)
        }
        if (barWidth - tbWidth > 0f) {
            canvas.drawRect(barLeft + tbWidth, barTop, barRight, barTop + 8f, cashPaint)
        }

        return startY + totalHeight + 16f
    }

    private fun drawBreakdownHeader(
        canvas: Canvas,
        title: String,
        headers: List<String>,
        startY: Float,
    ): Float {
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(20, 30, 29)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(title, MARGIN_X, startY, headingPaint)
        return drawTableHeaders(canvas, headers, startY + 10f)
    }

    private fun drawTableHeaders(
        canvas: Canvas,
        headers: List<String>,
        startY: Float,
    ): Float {
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 236, 234)
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(19, 78, 74)
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRect(MARGIN_X, startY, PAGE_WIDTH - MARGIN_X, startY + 22f, headerBg)
        val colOffsets = columnOffsets()
        headers.forEachIndexed { idx, h ->
            if (idx < colOffsets.size) {
                canvas.drawText(truncateText(h, 20), colOffsets[idx], startY + 14f, headerPaint)
            }
        }
        return startY + 22f
    }

    private fun drawTableRow(
        canvas: Canvas,
        row: List<String>,
        startY: Float,
        shaded: Boolean,
    ) {
        if (shaded) {
            val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(248, 250, 249)
            }
            canvas.drawRect(MARGIN_X, startY, PAGE_WIDTH - MARGIN_X, startY + 24f, shadePaint)
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(230, 235, 234)
            strokeWidth = 0.7f
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(32, 41, 39)
            textSize = 8.3f
        }
        val colOffsets = columnOffsets()
        val maxLens = listOf(22, 14, 14, 15, 11, 12)
        row.forEachIndexed { idx, value ->
            if (idx < colOffsets.size) {
                canvas.drawText(truncateText(value, maxLens[idx]), colOffsets[idx], startY + 16f, cellPaint)
            }
        }
        canvas.drawLine(MARGIN_X, startY + 24f, PAGE_WIDTH - MARGIN_X, startY + 24f, dividerPaint)
    }

    private fun columnOffsets(): List<Float> = listOf(
        MARGIN_X + 6f,
        MARGIN_X + 150f,
        MARGIN_X + 226f,
        MARGIN_X + 302f,
        MARGIN_X + 382f,
        MARGIN_X + 454f,
    )

    private fun drawFooter(canvas: Canvas, footerPrefix: String, pageNumber: Int) {
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 8.5f
        }
        canvas.drawText(
            "$footerPrefix • $pageNumber",
            MARGIN_X,
            PAGE_HEIGHT - 18f,
            footerPaint,
        )
    }

    private fun truncateText(text: String, maxChars: Int): String {
        return if (text.length <= maxChars) text else text.take(maxChars - 1) + "…"
    }

    private fun writeFallbackPdf14(
        section: PdfReportSection,
        outputStream: OutputStream,
    ) {
        val lines = buildList {
            add(section.title)
            add(section.subtitle)
            if (section.driverLine.isNotBlank()) add(section.driverLine)
            add(section.generatedLine)
            add("---")
            section.summaryItems.forEach { (k, v) -> add("$k: $v") }
            add("---")
            add(section.breakdownTitle)
            add(section.tableHeaders.joinToString(" | "))
            section.tableRows.forEach { row -> add(row.joinToString(" | ")) }
            add("${section.footerPrefix} - Page 1")
        }

        val contentStream = buildString {
            append("BT\n/F1 10 Tf\n")
            var y = 800
            for (line in lines.take(48)) {
                val safe = escapePdfText(line)
                append("1 0 0 1 36 $y Tm ($safe) Tj\n")
                y -= 15
            }
            append("ET\n")
        }
        val streamBytes = contentStream.toByteArray(StandardCharsets.ISO_8859_1)

        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()

        fun writeStr(s: String) {
            out.write(s.toByteArray(StandardCharsets.ISO_8859_1))
        }

        writeStr("%PDF-1.4\n")
        offsets += out.size()
        writeStr("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        offsets += out.size()
        writeStr("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")

        offsets += out.size()
        writeStr("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $PAGE_WIDTH $PAGE_HEIGHT] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>\nendobj\n")

        offsets += out.size()
        writeStr("4 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n")
        out.write(streamBytes)
        writeStr("\nendstream\nendobj\n")

        offsets += out.size()
        writeStr("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")

        val xrefOffset = out.size()
        writeStr("xref\n0 ${offsets.size + 1}\n")
        writeStr("0000000000 65535 f \n")
        offsets.forEach { off ->
            writeStr(String.format(Locale.US, "%010d 00000 n \n", off))
        }
        writeStr("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")

        outputStream.write(out.toByteArray())
    }

    private fun escapePdfText(text: String): String {
        return buildString(text.length) {
            for (ch in text) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '(' -> append("\\(")
                    ')' -> append("\\)")
                    in '\u0020'..'\u007E' -> append(ch)
                    else -> append(' ')
                }
            }
        }
    }
}
