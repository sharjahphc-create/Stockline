package com.example.domain

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.Business
import com.example.data.CreditNote
import com.example.data.Customer
import com.example.data.Delivery
import com.example.data.Payment
import com.example.data.PurchaseOrder
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates real printable A4 PDF business documents (Delivery Notes, Tax Invoices, Customer Statements,
 * Credit Notes, Purchase Orders), CSV reports, and external Call / WhatsApp intents.
 */
object PdfDocumentGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f

    fun formatDate(epochMillis: Long, pattern: String = "yyyy-MM-dd"): String {
        if (epochMillis <= 0L) return "—"
        return try {
            SimpleDateFormat(pattern, Locale.US).format(Date(epochMillis))
        } catch (_: Exception) {
            // Fall back to ISO yyyy-MM-dd if a business configures an invalid SimpleDateFormat pattern.
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMillis))
        }
    }

    fun formatDateTime(epochMillis: Long): String {
        if (epochMillis <= 0L) return "—"
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMillis))
    }

    fun generateDeliveryOrInvoicePdf(
        context: Context,
        business: Business,
        delivery: Delivery,
        asTaxInvoice: Boolean
    ): File {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas

        val titlePaint = Paint().apply {
            color = Color.parseColor("#0F2A3F")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#475569")
            textSize = 10f
            isAntiAlias = true
        }
        val boldPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 9.5f
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }
        val headerBg = Paint().apply {
            color = Color.parseColor("#F1F5F9")
        }

        var y = 44f
        canvas.drawText(business.name, MARGIN, y, titlePaint)
        val docTypeLabel = if (asTaxInvoice) "TAX INVOICE" else "DELIVERY NOTE"
        canvas.drawText(docTypeLabel, PAGE_WIDTH - MARGIN - 130f, y, titlePaint)
        y += 16f

        if (business.address.isNotBlank()) {
            canvas.drawText(business.address, MARGIN, y, subtitlePaint)
            y += 13f
        }
        val contactLine = listOfNotNull(
            business.phone.takeIf { it.isNotBlank() },
            business.email.takeIf { it.isNotBlank() },
            business.taxRegistrationNumber.takeIf { it.isNotBlank() }?.let { "Tax ID: $it" }
        ).joinToString("  •  ")
        if (contactLine.isNotBlank()) {
            canvas.drawText(contactLine, MARGIN, y, subtitlePaint)
            y += 14f
        }

        y += 6f
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 18f

        // Customer & Document Metadata
        canvas.drawText("BILL / DELIVER TO:", MARGIN, y, boldPaint)
        canvas.drawText(
            if (asTaxInvoice) "Invoice #: ${delivery.invoiceNumber}" else "Delivery #: ${delivery.deliveryNumber}",
            360f, y, boldPaint
        )
        y += 14f
        canvas.drawText(delivery.customerName, MARGIN, y, bodyPaint)
        canvas.drawText("Date: ${formatDate(delivery.deliveryEpochMillis, business.dateFormat)}", 360f, y, bodyPaint)
        y += 13f
        if (delivery.customerAddress.isNotBlank()) {
            canvas.drawText(delivery.customerAddress.take(55), MARGIN, y, subtitlePaint)
        }
        canvas.drawText("Due: ${formatDate(delivery.dueEpochMillis, business.dateFormat)}", 360f, y, bodyPaint)
        y += 13f
        if (delivery.customerPhone.isNotBlank()) {
            canvas.drawText("Phone: ${delivery.customerPhone}", MARGIN, y, subtitlePaint)
        }
        canvas.drawText("Prepared by: ${delivery.createdByName}", 360f, y, subtitlePaint)
        y += 13f
        canvas.drawText("Status: ${delivery.status}  |  Payment: ${delivery.paymentStatus}", 360f, y, subtitlePaint)
        y += 22f

        // Table Header
        canvas.drawRect(MARGIN, y - 12f, PAGE_WIDTH - MARGIN, y + 6f, headerBg)
        canvas.drawText("PRODUCT / SKU", MARGIN + 4f, y, boldPaint)
        canvas.drawText("BATCH", 230f, y, boldPaint)
        canvas.drawText("QTY", 325f, y, boldPaint)
        canvas.drawText("PRICE", 385f, y, boldPaint)
        canvas.drawText("TOTAL", 480f, y, boldPaint)
        y += 16f

        val sym = MoneyMath.symbolFor(delivery.currencyCode)
        for (item in delivery.items) {
            if (y > PAGE_HEIGHT - 160f) break
            canvas.drawText(item.productName.take(30), MARGIN + 4f, y, bodyPaint)
            canvas.drawText(item.batchNumber.take(14), 230f, y, bodyPaint)
            canvas.drawText("${item.quantity} ${item.unit}", 325f, y, bodyPaint)
            canvas.drawText(MoneyMath.formatMinor(item.unitPriceMinor, sym), 385f, y, bodyPaint)
            canvas.drawText(MoneyMath.formatMinor(item.lineTotalMinor, sym), 480f, y, bodyPaint)
            y += 15f
            if (item.discountBps > 0L) {
                canvas.drawText("  Discount: ${MoneyMath.formatBpsAsPercent(item.discountBps.toInt())}", MARGIN + 4f, y, subtitlePaint)
                y += 12f
            }
        }

        y += 8f
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 18f

        // Totals Summary
        canvas.drawText("Subtotal (Net):", 370f, y, bodyPaint)
        canvas.drawText(MoneyMath.formatMinor(delivery.subtotalMinor, sym), 480f, y, bodyPaint)
        y += 14f
        if (delivery.discountMinor > 0L) {
            canvas.drawText("Discount:", 370f, y, bodyPaint)
            canvas.drawText("-${MoneyMath.formatMinor(delivery.discountMinor, sym)}", 480f, y, bodyPaint)
            y += 14f
        }
        val taxLabel = if (delivery.taxRateBps > 0L) {
            val mode = if (delivery.taxInclusive) "Incl." else "Excl."
            "${delivery.taxName} (${MoneyMath.formatBpsAsPercent(delivery.taxRateBps.toInt())} $mode):"
        } else {
            "Tax (Exempt):"
        }
        canvas.drawText(taxLabel, 370f, y, bodyPaint)
        canvas.drawText(MoneyMath.formatMinor(delivery.taxMinor, sym), 480f, y, bodyPaint)
        y += 16f

        canvas.drawText("TOTAL DUE:", 370f, y, boldPaint)
        canvas.drawText(MoneyMath.formatMinor(delivery.totalMinor, sym), 480f, y, boldPaint)
        y += 15f
        canvas.drawText("Paid:", 370f, y, bodyPaint)
        canvas.drawText(MoneyMath.formatMinor(delivery.paidAmountMinor, sym), 480f, y, bodyPaint)
        y += 14f
        canvas.drawText("Balance Remaining:", 370f, y, boldPaint)
        canvas.drawText(MoneyMath.formatMinor(delivery.balanceDueMinor, sym), 480f, y, boldPaint)
        y += 28f

        if (delivery.notes.isNotBlank()) {
            canvas.drawText("Notes: ${delivery.notes.take(85)}", MARGIN, y, subtitlePaint)
            y += 16f
        }
        if (business.invoiceFooter.isNotBlank()) {
            canvas.drawText(business.invoiceFooter.take(90), MARGIN, PAGE_HEIGHT - 44f, subtitlePaint)
        }
        canvas.drawText("Generated by StockLine  •  ${formatDateTime(System.currentTimeMillis())}", MARGIN, PAGE_HEIGHT - 28f, subtitlePaint)

        doc.finishPage(page)
        val prefix = if (asTaxInvoice) "Invoice_${delivery.invoiceNumber}" else "DeliveryNote_${delivery.deliveryNumber}"
        return savePdf(context, doc, "${prefix}.pdf")
    }

    fun generateCustomerStatementPdf(
        context: Context,
        business: Business,
        customer: Customer,
        deliveries: List<Delivery>,
        payments: List<Payment>,
        creditNotes: List<CreditNote>
    ): File {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas
        val titlePaint = Paint().apply {
            color = Color.parseColor("#0F2A3F")
            textSize = 17f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val boldPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#334155")
            textSize = 9.5f
            isAntiAlias = true
        }
        val sym = business.currencySymbol
        var y = 44f

        canvas.drawText("${business.name} — CUSTOMER STATEMENT", MARGIN, y, titlePaint)
        y += 20f
        canvas.drawText("Shop / Customer: ${customer.name} (${customer.contactPerson})", MARGIN, y, boldPaint)
        y += 14f
        canvas.drawText("Phone: ${customer.phone}   •   Address: ${customer.address.take(55)}", MARGIN, y, bodyPaint)
        y += 14f
        canvas.drawText(
            "Current Balance Due: ${MoneyMath.formatMinor(customer.outstandingBalanceMinor, sym)}   •   Credit Limit: ${MoneyMath.formatMinor(customer.creditLimitMinor, sym)}",
            MARGIN, y, boldPaint
        )
        y += 24f

        canvas.drawText("INVOICES & DELIVERIES", MARGIN, y, boldPaint)
        y += 14f
        for (d in deliveries.take(18)) {
            canvas.drawText(
                "${formatDate(d.deliveryEpochMillis)}  |  ${d.invoiceNumber}  |  Total: ${MoneyMath.formatMinor(d.totalMinor, sym)}  |  Due: ${MoneyMath.formatMinor(d.balanceDueMinor, sym)} (${d.paymentStatus})",
                MARGIN, y, bodyPaint
            )
            y += 13f
        }
        y += 12f

        canvas.drawText("PAYMENTS RECEIVED", MARGIN, y, boldPaint)
        y += 14f
        for (p in payments.take(15)) {
            canvas.drawText(
                "${formatDate(p.paymentEpochMillis)}  |  ${p.method}  |  Ref: ${p.reference.ifBlank { "—" }}  |  Amount: ${MoneyMath.formatMinor(p.amountMinor, sym)} (${p.status})",
                MARGIN, y, bodyPaint
            )
            y += 13f
        }
        if (creditNotes.isNotEmpty()) {
            y += 12f
            canvas.drawText("CREDIT NOTES ISSUED", MARGIN, y, boldPaint)
            y += 14f
            for (cn in creditNotes.take(10)) {
                canvas.drawText(
                    "${cn.creditNoteNumber}  |  Amount: -${MoneyMath.formatMinor(cn.amountMinor, sym)}  |  ${cn.reason.take(40)}",
                    MARGIN, y, bodyPaint
                )
                y += 13f
            }
        }

        doc.finishPage(page)
        val safeName = customer.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return savePdf(context, doc, "Statement_${safeName}.pdf")
    }

    fun generateCreditNotePdf(
        context: Context,
        business: Business,
        creditNote: CreditNote
    ): File {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas
        val titlePaint = Paint().apply {
            color = Color.parseColor("#0F2A3F")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 11f
            isAntiAlias = true
        }
        val sym = MoneyMath.symbolFor(creditNote.currencyCode)
        var y = 48f
        canvas.drawText("${business.name} — CREDIT NOTE", MARGIN, y, titlePaint)
        y += 26f
        canvas.drawText("Credit Note #: ${creditNote.creditNoteNumber}", MARGIN, y, bodyPaint)
        y += 18f
        canvas.drawText("Customer: ${creditNote.customerName}", MARGIN, y, bodyPaint)
        y += 18f
        canvas.drawText("Credited Amount: ${MoneyMath.formatMinor(creditNote.amountMinor, sym)}", MARGIN, y, titlePaint)
        y += 22f
        canvas.drawText("Reason: ${creditNote.reason}", MARGIN, y, bodyPaint)
        y += 18f
        canvas.drawText("Issued By: ${creditNote.issuedByName}", MARGIN, y, bodyPaint)
        doc.finishPage(page)
        return savePdf(context, doc, "CreditNote_${creditNote.creditNoteNumber}.pdf")
    }

    fun generatePurchaseOrderPdf(
        context: Context,
        business: Business,
        po: PurchaseOrder
    ): File {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas
        val titlePaint = Paint().apply {
            color = Color.parseColor("#0F2A3F")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 10f
            isAntiAlias = true
        }
        val sym = business.currencySymbol
        var y = 48f
        canvas.drawText("${business.name} — PURCHASE ORDER", MARGIN, y, titlePaint)
        y += 22f
        canvas.drawText("PO #: ${po.poNumber}   •   Status: ${po.status}", MARGIN, y, bodyPaint)
        y += 16f
        canvas.drawText("Supplier: ${po.supplierName}", MARGIN, y, bodyPaint)
        y += 16f
        canvas.drawText("Order Date: ${formatDate(po.orderEpochMillis, business.dateFormat)}", MARGIN, y, bodyPaint)
        y += 22f
        for (line in po.items) {
            canvas.drawText(
                "${line.productName} (${line.sku})  x${line.quantity} @ ${MoneyMath.formatMinor(line.unitCostMinor, sym)} = ${MoneyMath.formatMinor(line.lineTotalMinor, sym)}",
                MARGIN, y, bodyPaint
            )
            y += 15f
        }
        y += 16f
        canvas.drawText("Total Cost: ${MoneyMath.formatMinor(po.totalCostMinor, sym)}", MARGIN, y, titlePaint)
        doc.finishPage(page)
        return savePdf(context, doc, "PO_${po.poNumber}.pdf")
    }

    fun writeCsvExport(context: Context, fileName: String, content: String): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        return file
    }

    fun writeBytesExport(context: Context, fileName: String, bytes: ByteArray): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { it.write(bytes) }
        return file
    }

    private fun savePdf(context: Context, doc: PdfDocument, fileName: String): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun openDialer(context: Context, phone: String) {
        if (phone.isBlank()) return
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${phone.trim()}"))
        context.startActivity(intent)
    }

    fun openWhatsAppReminder(context: Context, phone: String, message: String) {
        val digitsOnly = phone.filter { it.isDigit() }
        val encoded = URLEncoder.encode(message, "UTF-8")
        val url = if (digitsOnly.isNotEmpty()) {
            "https://wa.me/$digitsOnly?text=$encoded"
        } else {
            "https://wa.me/?text=$encoded"
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        } catch (_: Exception) {
            // Fall back to the standard Android share sheet when WhatsApp or a web browser is unavailable.
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Send Payment Reminder"))
        }
    }
}
