package com.example.core.utils

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

object PdfExporter {

    /**
     * Generates a native PDF containing the document title, extracted OCR text, and summary.
     * Saves it to the files directory and triggers the native Android Share Sheet.
     */
    fun exportAndShare(context: Context, title: String, extractedText: String, summary: String?) {
        try {
            val pdfDocument = PdfDocument()
            val paint = Paint()
            val textPaint = Paint().apply {
                color = Color.BLACK
                textSize = 12f
                isAntiAlias = true
            }
            val titlePaint = Paint().apply {
                color = Color.BLACK
                textSize = 20f
                isFakeBoldText = true
                isAntiAlias = true
            }
            val headerPaint = Paint().apply {
                color = Color.DKGRAY
                textSize = 15f
                isFakeBoldText = true
                isAntiAlias = true
            }

            // Create Page 1 Info
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 standard size
            val page = pdfDocument.startPage(pageInfo)
            val canvas: Canvas = page.canvas

            var y = 50f
            canvas.drawText("SmartScan AI PDF Export", 50f, y, titlePaint)
            y += 40f
            
            canvas.drawText("Title: $title", 50f, y, headerPaint)
            y += 30f

            // Document Summary Section
            if (summary != null) {
                canvas.drawText("Gemini Summary Analysis:", 50f, y, headerPaint)
                y += 20f
                
                val summaryLines = wrapText(summary, 500, textPaint)
                for (line in summaryLines) {
                    if (y > 800) break // Safe margin Check
                    canvas.drawText(line, 50f, y, textPaint)
                    y += 15f
                }
                y += 25f
            }

            // Extracted content heading
            canvas.drawText("Extracted Text:", 50f, y, headerPaint)
            y += 20f

            val textLines = wrapText(extractedText, 500, textPaint)
            for (line in textLines) {
                if (y > 800) {
                    // Start new page if overflowing
                    pdfDocument.finishPage(page)
                    val nextPageInfo = PdfDocument.PageInfo.Builder(595, 842, 2).create()
                    val nextPage = pdfDocument.startPage(nextPageInfo)
                    val nextCanvas = nextPage.canvas
                    y = 50f
                    nextCanvas.drawText("Extracted Text (continued):", 50f, y, headerPaint)
                    y += 25f
                    nextCanvas.drawText(line, 50f, y, textPaint)
                    y += 15f
                    // Write directly back to current page mapping structure
                    pdfDocument.finishPage(nextPage)
                    return finishAndSharePdf(context, pdfDocument, title)
                }
                canvas.drawText(line, 50f, y, textPaint)
                y += 15f
            }

            pdfDocument.finishPage(page)
            finishAndSharePdf(context, pdfDocument, title)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun finishAndSharePdf(context: Context, pdfDocument: PdfDocument, title: String) {
        val cacheFile = File(context.cacheDir, "${title.replace(" ", "_")}.pdf")
        FileOutputStream(cacheFile).use { out ->
            pdfDocument.writeTo(out)
        }
        pdfDocument.close()

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Shared PDF: $title")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share SmartScan Document PDF")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    private fun wrapText(text: String, width: Int, paint: Paint): List<String> {
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var currentLine = ""
        for (word in words) {
            val testLine = if (currentLine.isEmpty()) word else "$currentLine $word"
            val textWidth = paint.measureText(testLine)
            if (textWidth > width) {
                lines.add(currentLine)
                currentLine = word
            } else {
                currentLine = testLine
            }
        }
        if (currentLine.isNotEmpty()) {
            lines.add(currentLine)
        }
        return lines
    }
}
