package zw.co.wimbrooke.app

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.google.gson.JsonObject
import java.io.FileOutputStream

object NativeReceiptPrinter {
    fun print(context: Context, receipt: JsonObject) {
        val id = receipt.get("id")?.takeUnless { it.isJsonNull }?.asString ?: "Receipt"
        val branch = receipt.get("branch")?.takeUnless { it.isJsonNull }?.asString ?: ""
        val customer = receipt.get("customer")?.takeUnless { it.isJsonNull }?.asString ?: "Walk-in Customer"
        val currency = receipt.get("currency")?.takeUnless { it.isJsonNull }?.asString ?: "USD"
        val total = receipt.get("total")?.takeUnless { it.isJsonNull }?.toString() ?: "0"
        val status = receipt.get("status")?.takeUnless { it.isJsonNull }?.asString ?: "PAID"
        val rows = mutableListOf("WIMBROOKE INVESTMENTS", "CASH RECEIPT", "Receipt: $id", "Branch: $branch", "Customer: $customer", "")
        receipt.getAsJsonArray("lines")?.forEach { element ->
            if (element.isJsonObject) {
                val line = element.asJsonObject
                val name = line.get("name")?.takeUnless { it.isJsonNull }?.asString ?: "Item"
                val qty = line.get("qty")?.takeUnless { it.isJsonNull }?.toString() ?: "1"
                val amount = line.get("total")?.takeUnless { it.isJsonNull }?.toString()
                    ?: line.get("unitPrice")?.takeUnless { it.isJsonNull }?.toString() ?: ""
                rows.add("$name  x$qty  $amount")
            }
        }
        rows.add("")
        rows.add("TOTAL: $currency $total")
        rows.add("Status: $status")
        rows.add("")
        rows.add("Thank you for your business!")
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print("Wimbrooke-$id", object : PrintDocumentAdapter() {
            override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes,
                                  cancellationSignal: CancellationSignal, callback: LayoutResultCallback,
                                  extras: Bundle?) {
                if (cancellationSignal.isCanceled) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder("Wimbrooke-$id.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1).build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor,
                                 cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
                val document = PdfDocument()
                try {
                    val pageHeight = (100 + rows.size * 28).coerceAtLeast(500)
                    val page = document.startPage(PdfDocument.PageInfo.Builder(420, pageHeight, 1).create())
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f }
                    var y = 42f
                    rows.forEachIndexed { index, row ->
                        paint.typeface = if (index == 0) android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD) else android.graphics.Typeface.DEFAULT
                        page.canvas.drawText(row.take(54), 24f, y, paint)
                        y += 27f
                    }
                    document.finishPage(page)
                    FileOutputStream(destination.fileDescriptor).use { output -> document.writeTo(output) }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (error: Exception) {
                    callback.onWriteFailed(error.message)
                } finally {
                    document.close()
                }
            }
        }, PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.NA_INDEX_4X6)
            .setResolution(PrintAttributes.Resolution("wimbrooke", "Wimbrooke", 300, 300))
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build())
    }
}
