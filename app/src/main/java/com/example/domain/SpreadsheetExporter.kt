package com.example.domain

import com.example.data.Customer
import com.example.data.Delivery
import com.example.data.Payment
import com.example.data.Product
import com.example.data.StockMovement
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure Kotlin RFC-4180 CSV and valid OOXML Excel (.xlsx) spreadsheet exporter
 * for products, customers, deliveries, payments, stock movements, and sales reports.
 */
object SpreadsheetExporter {

    fun toCsv(headers: List<String>, rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.appendLine(headers.joinToString(",") { escapeCsv(it) })
        for (row in rows) {
            sb.appendLine(row.joinToString(",") { escapeCsv(it) })
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
    }

    /**
     * Generates a standards-compliant OOXML Excel workbook (.xlsx) byte array with one named worksheet.
     */
    fun toXlsxBytes(sheetName: String, headers: List<String>, rows: List<List<String>>): ByteArray {
        val safeSheet = sheetName.replace(Regex("[\\\\/*?:\\[\\]]"), " ").trim().ifBlank { "Sheet1" }.take(31)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            addEntry(
                zip,
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""
            )
            addEntry(
                zip,
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            addEntry(
                zip,
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${escapeXml(safeSheet)}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""
            )
            addEntry(
                zip,
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
            )
            addEntry(
                zip,
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><name val="Calibri"/></font>
  </fonts>
  <fills count="2">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
  </fills>
  <borders count="1"><border/></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
  </cellXfs>
</styleSheet>"""
            )
            addEntry(zip, "xl/worksheets/sheet1.xml", buildSheetXml(headers, rows))
        }
        return out.toByteArray()
    }

    fun writeXlsxFile(cacheDir: File, fileName: String, sheetName: String, headers: List<String>, rows: List<List<String>>): File {
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { it.write(toXlsxBytes(sheetName, headers, rows)) }
        return file
    }

    private fun buildSheetXml(headers: List<String>, rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        appendRow(sb, 1, headers, isHeader = true)
        rows.forEachIndexed { idx, row ->
            appendRow(sb, idx + 2, row, isHeader = false)
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun appendRow(sb: StringBuilder, rowIndex: Int, values: List<String>, isHeader: Boolean) {
        sb.append("""<row r="$rowIndex">""")
        values.forEachIndexed { colIdx, raw ->
            val ref = "${columnLetter(colIdx)}$rowIndex"
            val styleAttr = if (isHeader) """ s="1"""" else ""
            val numeric = !isHeader && raw.matches(Regex("^-?\\d+(\\.\\d+)?$")) && !(raw.length > 1 && raw.startsWith("0") && !raw.startsWith("0."))
            if (numeric) {
                sb.append("""<c r="$ref"$styleAttr><v>$raw</v></c>""")
            } else {
                sb.append("""<c r="$ref" t="inlineStr"$styleAttr><is><t>${escapeXml(raw)}</t></is></c>""")
            }
        }
        sb.append("</row>")
    }

    private fun columnLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A'.code + (n % 26)).toChar())
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    private fun addEntry(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    // --- Domain Table Builders ---

    fun productsTable(products: List<Product>): Pair<List<String>, List<List<String>>> {
        val headers = listOf("SKU", "Barcode", "Name", "Category", "Unit", "PurchaseCost", "SellingPrice", "CurrentStock", "MinStock", "TaxCategory", "Archived")
        val rows = products.map { p ->
            listOf(
                p.sku, p.barcode, p.name, p.category, p.unit,
                MoneyMath.minorToEditableMajor(p.purchaseCostMinor),
                MoneyMath.minorToEditableMajor(p.sellingPriceMinor),
                p.currentStock.toString(),
                p.minStockLevel.toString(),
                p.taxCategory,
                p.archived.toString()
            )
        }
        return headers to rows
    }

    fun customersTable(customers: List<Customer>): Pair<List<String>, List<List<String>>> {
        val headers = listOf("ShopName", "ContactPerson", "Phone", "Email", "Address", "CreditLimit", "OutstandingBalance", "DiscountPct", "TermsDays", "Archived")
        val rows = customers.map { c ->
            listOf(
                c.name, c.contactPerson, c.phone, c.email, c.address,
                MoneyMath.minorToEditableMajor(c.creditLimitMinor),
                MoneyMath.minorToEditableMajor(c.outstandingBalanceMinor),
                MoneyMath.formatBpsAsPercent(c.customDiscountBps.toInt()),
                c.paymentTermsDays.toString(),
                c.archived.toString()
            )
        }
        return headers to rows
    }

    fun deliveriesTable(deliveries: List<Delivery>): Pair<List<String>, List<List<String>>> {
        val headers = listOf("Date", "DeliveryNumber", "InvoiceNumber", "Customer", "Status", "PaymentStatus", "Currency", "Subtotal", "Tax", "Total", "COGS", "Paid", "BalanceDue", "CreatedBy")
        val rows = deliveries.map { d ->
            listOf(
                PdfDocumentGenerator.formatDate(d.deliveryEpochMillis),
                d.deliveryNumber, d.invoiceNumber, d.customerName, d.status, d.paymentStatus, d.currencyCode,
                MoneyMath.minorToEditableMajor(d.subtotalMinor),
                MoneyMath.minorToEditableMajor(d.taxMinor),
                MoneyMath.minorToEditableMajor(d.totalMinor),
                MoneyMath.minorToEditableMajor(d.cogsMinor),
                MoneyMath.minorToEditableMajor(d.paidAmountMinor),
                MoneyMath.minorToEditableMajor(d.balanceDueMinor),
                d.createdByName
            )
        }
        return headers to rows
    }

    fun paymentsTable(payments: List<Payment>): Pair<List<String>, List<List<String>>> {
        val headers = listOf("Date", "Customer", "InvoiceReference", "Amount", "Method", "Reference", "Status", "RecordedBy", "Notes")
        val rows = payments.map { p ->
            listOf(
                PdfDocumentGenerator.formatDate(p.paymentEpochMillis),
                p.customerName, p.invoiceNumber,
                MoneyMath.minorToEditableMajor(p.amountMinor),
                p.method, p.reference, p.status, p.recordedByName, p.notes
            )
        }
        return headers to rows
    }

    fun stockMovementsTable(movements: List<StockMovement>): Pair<List<String>, List<List<String>>> {
        val headers = listOf("Timestamp", "Product", "BatchNumber", "MovementType", "QuantityDelta", "BalanceAfter", "UnitCost", "ReferenceType", "ReferenceId", "Reason", "Actor")
        val rows = movements.map { m ->
            listOf(
                PdfDocumentGenerator.formatDateTime((m.createdAt?.seconds ?: 0L) * 1000L),
                m.productName, m.batchNumber, m.movementType,
                m.quantityDelta.toString(), m.balanceAfter.toString(),
                MoneyMath.minorToEditableMajor(m.unitCostMinor),
                m.referenceType, m.referenceId, m.reason, m.actorName
            )
        }
        return headers to rows
    }
}
