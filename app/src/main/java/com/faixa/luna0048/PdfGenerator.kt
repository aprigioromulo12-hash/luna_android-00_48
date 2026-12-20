package com.faixa.luna0048

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class QuoteItem(
    val description: String,
    val qty: Double,
    val unitPrice: Double
) {
    val total: Double get() = qty * unitPrice
}

data class QuoteDoc(
    val id: String,
    val number: Int,
    val type: String, // "ORCAMENTO" ou "RECIBO"
    val date: String,
    val clientName: String,
    val clientPhone: String,
    val items: List<QuoteItem>,
    val discount: Double,
    val notes: String
) {
    val subtotal: Double get() = items.sumOf { it.total }
    val grandTotal: Double get() = (subtotal - discount).coerceAtLeast(0.0)
}

data class BusinessProfile(
    val name: String,
    val phone: String,
    val pixKey: String,
    val validityDays: String,
    val footerNote: String
)

object PdfGenerator {

    fun formatBrl(value: Double): String {
        return String.format(Locale("pt", "BR"), "R$ %,.2f", value)
    }

    fun generatePdf(context: Context, profile: BusinessProfile, doc: QuoteDoc): File {
        val dir = File(context.cacheDir, "pdfs")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "${doc.type.lowercase(Locale.ROOT)}_${doc.number}.pdf")

        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = pdf.startPage(pageInfo)
        val c = page.canvas

        val bgHeader = Paint().apply { color = Color.rgb(13, 28, 20) }
        val accentBar = Paint().apply { color = Color.rgb(0, 200, 100) }
        val rowAlt = Paint().apply { color = Color.rgb(244, 247, 245) }
        val linePaint = Paint().apply {
            color = Color.rgb(210, 220, 214)
            strokeWidth = 1f
        }
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val goldPaint = Paint().apply {
            color = Color.rgb(255, 193, 7)
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val subWhite = Paint().apply {
            color = Color.rgb(210, 228, 218)
            textSize = 11f
            isAntiAlias = true
        }
        val boldDark = Paint().apply {
            color = Color.rgb(20, 30, 25)
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val textDark = Paint().apply {
            color = Color.rgb(45, 55, 50)
            textSize = 11.5f
            isAntiAlias = true
        }
        val totalBig = Paint().apply {
            color = Color.rgb(10, 110, 55)
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }

        c.drawRect(0f, 0f, 595f, 115f, bgHeader)
        c.drawRect(0f, 115f, 595f, 120f, accentBar)

        val bizName = profile.name.ifBlank { "Meu Negócio" }.take(34)
        c.drawText(bizName, 36f, 44f, titlePaint)
        c.drawText("WhatsApp: ${profile.phone.ifBlank { "-" }}", 36f, 68f, subWhite)
        if (profile.pixKey.isNotBlank()) {
            c.drawText("Pix: ${profile.pixKey.take(44)}", 36f, 88f, subWhite)
        }

        val docTitle = if (doc.type == "RECIBO") "RECIBO PAGO" else "ORÇAMENTO"
        c.drawText("$docTitle #${String.format(Locale.US, "%04d", doc.number)}", 415f, 44f, goldPaint)
        c.drawText("Data: ${doc.date}", 415f, 66f, subWhite)
        if (doc.type == "ORCAMENTO" && profile.validityDays.isNotBlank()) {
            c.drawText("Validade: ${profile.validityDays} dias", 415f, 86f, subWhite)
        }

        var y = 152f
        c.drawText("CLIENTE", 36f, y, boldDark)
        y += 18f
        c.drawText("Nome: ${doc.clientName.ifBlank { "Cliente" }.take(46)}", 36f, y, textDark)
        if (doc.clientPhone.isNotBlank()) {
            c.drawText("Contato: ${doc.clientPhone.take(25)}", 360f, y, textDark)
        }
        y += 14f
        c.drawLine(36f, y, 559f, y, linePaint)

        y += 24f
        c.drawRect(36f, y - 16f, 559f, y + 8f, rowAlt)
        c.drawText("DESCRIÇÃO DO SERVIÇO / ITEM", 42f, y, boldDark)
        c.drawText("QTD", 355f, y, boldDark)
        c.drawText("UNIT.", 415f, y, boldDark)
        c.drawText("TOTAL", 495f, y, boldDark)
        y += 18f

        doc.items.take(16).forEachIndexed { idx, item ->
            if (idx % 2 == 1) {
                c.drawRect(36f, y - 13f, 559f, y + 7f, rowAlt)
            }
            c.drawText(item.description.take(42), 42f, y, textDark)
            val qtyStr = if (item.qty % 1.0 == 0.0) item.qty.toInt().toString() else String.format(Locale.US, "%.1f", item.qty)
            c.drawText(qtyStr, 358f, y, textDark)
            c.drawText(formatBrl(item.unitPrice), 410f, y, textDark)
            c.drawText(formatBrl(item.total), 490f, y, boldDark)
            y += 24f
        }

        y += 8f
        c.drawLine(36f, y, 559f, y, linePaint)
        y += 24f

        if (doc.discount > 0.0) {
            c.drawText("Subtotal: ${formatBrl(doc.subtotal)}", 380f, y, textDark)
            y += 18f
            c.drawText("Desconto: - ${formatBrl(doc.discount)}", 380f, y, textDark)
            y += 22f
        }

        c.drawText("TOTAL: ${formatBrl(doc.grandTotal)}", 355f, y, totalBig)
        y += 30f

        if (profile.pixKey.isNotBlank()) {
            c.drawRect(36f, y - 14f, 559f, y + 26f, rowAlt)
            c.drawText("PAGAMENTO VIA PIX", 46f, y + 2f, boldDark)
            c.drawText("Chave Pix: ${profile.pixKey.take(54)}", 46f, y + 18f, textDark)
            y += 46f
        }

        val obs = doc.notes.ifBlank { profile.footerNote }
        if (obs.isNotBlank()) {
            c.drawText("Observações / Garantia:", 36f, y, boldDark)
            y += 16f
            obs.chunked(78).take(4).forEach { line ->
                c.drawText(line, 36f, y, textDark)
                y += 15f
            }
        }

        c.drawLine(170f, 775f, 425f, 775f, linePaint)
        c.drawText(bizName, 230f, 792f, textDark)
        c.drawText("Trindade IA • OrçaFácil Pro", 222f, 818f, Paint(textDark).apply { textSize = 9.5f })

        pdf.finishPage(page)
        FileOutputStream(file).use { out -> pdf.writeTo(out) }
        pdf.close()
        return file
    }
}
