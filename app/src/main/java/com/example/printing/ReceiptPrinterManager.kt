package com.example.printing

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.Sale
import com.example.data.StoreSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class PairedPrinter(
    val name: String,
    val address: String
)

object ReceiptPrinterManager {

    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    fun hasBluetoothPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun listPairedBluetoothPrinters(context: Context): Result<List<PairedPrinter>> {
        if (!hasBluetoothPermission(context)) {
            return Result.failure(SecurityException("يرجى منح إذن البلوتوث للعثور على الطابعات المقترنة."))
        }
        val btManager = context.getSystemService(BluetoothManager::class.java)
            ?: return Result.failure(IllegalStateException("الجهاز لا يدعم البلوتوث."))
        val adapter = btManager.adapter
            ?: return Result.failure(IllegalStateException("الجهاز لا يدعم البلوتوث."))
        if (!adapter.isEnabled) {
            return Result.failure(IllegalStateException("يرجى تفعيل البلوتوث أولاً من إعدادات الجهاز."))
        }
        return try {
            val devices = adapter.bondedDevices
                .orEmpty()
                .map { device ->
                    PairedPrinter(
                        name = device.name ?: "طابعة بلوتوث",
                        address = device.address
                    )
                }
                .sortedBy { it.name.lowercase() }
            Result.success(devices)
        } catch (e: SecurityException) {
            Result.failure(e)
        }
    }

    /**
     * Prints a crisp RTL Arabic PDF receipt via Android's system PrintManager
     * (supports Wi-Fi, Mopria, USB, Bluetooth print services, and Save as PDF).
     */
    fun printViaSystemDialog(
        context: Context,
        sale: Sale,
        settings: StoreSettings
    ): Result<Unit> {
        return try {
            val printManager = context.getSystemService(PrintManager::class.java)
                ?: return Result.failure(IllegalStateException("خدمة الطباعة غير متوفرة على هذا الجهاز."))
            val jobName = "${settings.storeName.ifBlank { "NoqtaPOS" }}_${sale.invoiceNumber}"
            val receiptBitmap = ReceiptRenderer.renderReceiptBitmap(
                context = context,
                sale = sale,
                settings = settings,
                targetWidthPx = ReceiptRenderer.widthForPaperMm(settings.paperWidthMm),
                forThermalMono = false
            )
            val adapter = object : PrintDocumentAdapter() {
                private var pageWidthPts = 595
                private var pageHeightPts = 842

                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }
                    when (settings.paperWidthMm) {
                        58L -> {
                            pageWidthPts = 164 // ~58mm in points (72 dpi)
                            pageHeightPts = ((receiptBitmap.height.toFloat() / receiptBitmap.width) * pageWidthPts)
                                .toInt().coerceAtLeast(220)
                        }
                        80L -> {
                            pageWidthPts = 226 // ~80mm in points (72 dpi)
                            pageHeightPts = ((receiptBitmap.height.toFloat() / receiptBitmap.width) * pageWidthPts)
                                .toInt().coerceAtLeast(280)
                        }
                        else -> {
                            pageWidthPts = 595
                            pageHeightPts = 842
                        }
                    }
                    val info = PrintDocumentInfo.Builder("$jobName.pdf")
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(1)
                        .build()
                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    val pdf = PdfDocument()
                    try {
                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPts, pageHeightPts, 1).create()
                        val page = pdf.startPage(pageInfo)
                        val canvas = page.canvas
                        canvas.drawColor(Color.WHITE)

                        val maxDrawWidth = if (settings.paperWidthMm == 210L) 340f else pageWidthPts.toFloat()
                        val scale = maxDrawWidth / receiptBitmap.width.toFloat()
                        val drawHeight = receiptBitmap.height * scale
                        val finalScale = if (settings.paperWidthMm == 210L && drawHeight > pageHeightPts - 48f) {
                            (pageHeightPts - 48f) / receiptBitmap.height.toFloat()
                        } else {
                            scale
                        }
                        val dstW = receiptBitmap.width * finalScale
                        val dstH = receiptBitmap.height * finalScale
                        val left = (pageWidthPts - dstW) / 2f
                        val top = if (settings.paperWidthMm == 210L) 24f else 0f

                        canvas.save()
                        canvas.translate(left, top)
                        canvas.scale(finalScale, finalScale)
                        canvas.drawBitmap(receiptBitmap, 0f, 0f, null)
                        canvas.restore()

                        pdf.finishPage(page)
                        FileOutputStream(destination.fileDescriptor).use { out ->
                            pdf.writeTo(out)
                        }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        callback.onWriteFailed(e.localizedMessage ?: "فشل إنشاء ملف الطباعة")
                    } finally {
                        pdf.close()
                    }
                }
            }

            val mediaSize = when (settings.paperWidthMm) {
                58L -> PrintAttributes.MediaSize("ROLL_58", "58mm Thermal", 2283, 6000)
                80L -> PrintAttributes.MediaSize("ROLL_80", "80mm Thermal", 3150, 7000)
                else -> PrintAttributes.MediaSize.ISO_A4
            }
            val attributes = PrintAttributes.Builder()
                .setMediaSize(mediaSize)
                .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
                .build()
            printManager.print(jobName, adapter, attributes)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Sends the receipt rasterized as a monochrome 1-bit ESC/POS bitmap (`GS v 0`)
     * over Bluetooth Classic SPP so Arabic RTL typography prints accurately.
     */
    @SuppressLint("MissingPermission")
    suspend fun printViaBluetoothEscPos(
        context: Context,
        sale: Sale,
        settings: StoreSettings
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (settings.printerAddress.isBlank()) {
            return@withContext Result.failure(IllegalStateException("لم يتم اختيار طابعة بلوتوث بعد من الإعدادات."))
        }
        if (!hasBluetoothPermission(context)) {
            return@withContext Result.failure(SecurityException("يرجى منح إذن البلوتوث للطباعة."))
        }
        val btManager = context.getSystemService(BluetoothManager::class.java)
            ?: return@withContext Result.failure(IllegalStateException("البلوتوث غير مدعوم على هذا الجهاز."))
        val adapter = btManager.adapter
            ?: return@withContext Result.failure(IllegalStateException("البلوتوث غير مدعوم على هذا الجهاز."))
        if (!adapter.isEnabled) {
            return@withContext Result.failure(IllegalStateException("يرجى تفعيل البلوتوث أولاً."))
        }

        val thermalWidth = if (settings.paperWidthMm == 58L) 384 else 576
        val bitmap = ReceiptRenderer.renderReceiptBitmap(
            context = context,
            sale = sale,
            settings = settings,
            targetWidthPx = thermalWidth,
            forThermalMono = true
        )
        val escPosPayload = encodeEscPosRaster(bitmap)

        try {
            val device = adapter.getRemoteDevice(settings.printerAddress)
            adapter.cancelDiscovery()
            device.createRfcommSocketToServiceRecord(SPP_UUID).use { socket ->
                socket.connect()
                socket.outputStream.use { out ->
                    out.write(escPosPayload)
                    out.flush()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("تعذر الاتصال بطابعة البلوتوث «${settings.printerName.ifBlank { settings.printerAddress }}». تأكد من تشغيلها واقترابها.")
            )
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Converts a receipt bitmap into ESC/POS init + GS v 0 raster chunks + paper feed + cut.
     */
    private fun encodeEscPosRaster(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val bytesPerRow = (width + 7) / 8
        val out = java.io.ByteArrayOutputStream()

        // ESC @ - Initialize printer
        out.write(byteArrayOf(0x1B, 0x40))

        // Send in 128-row strips to avoid overflowing small printer RAM buffers
        val chunkHeight = 128
        var yOffset = 0
        while (yOffset < height) {
            val stripH = minOf(chunkHeight, height - yOffset)
            // GS v 0 m xL xH yL yH
            out.write(
                byteArrayOf(
                    0x1D, 0x76, 0x30, 0x00,
                    (bytesPerRow and 0xFF).toByte(),
                    ((bytesPerRow shr 8) and 0xFF).toByte(),
                    (stripH and 0xFF).toByte(),
                    ((stripH shr 8) and 0xFF).toByte()
                )
            )
            for (y in yOffset until yOffset + stripH) {
                for (byteX in 0 until bytesPerRow) {
                    var b = 0
                    for (bit in 0 until 8) {
                        val x = byteX * 8 + bit
                        if (x < width) {
                            val pixel = bitmap.getPixel(x, y)
                            val lum = (Color.red(pixel) * 0.299 + Color.green(pixel) * 0.587 + Color.blue(pixel) * 0.114)
                            if (lum < 165) {
                                b = b or (1 shl (7 - bit))
                            }
                        }
                    }
                    out.write(b)
                }
            }
            yOffset += stripH
        }

        // Feed 4 lines & partial cut (GS V 1)
        out.write(byteArrayOf(0x1B, 0x64, 0x04, 0x1D, 0x56, 0x01))
        return out.toByteArray()
    }

    fun shareReceiptImage(
        context: Context,
        sale: Sale,
        settings: StoreSettings
    ): Result<Unit> {
        return try {
            val bitmap = ReceiptRenderer.renderReceiptBitmap(
                context = context,
                sale = sale,
                settings = settings,
                targetWidthPx = 576,
                forThermalMono = false
            )
            val cacheDir = File(context.cacheDir, "receipts").apply { mkdirs() }
            val file = File(cacheDir, "receipt_${sale.invoiceNumber}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            bitmap.recycle()
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, ReceiptRenderer.formatReceiptPlainText(sale, settings))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "مشاركة الفاتورة"))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun shareReceiptText(context: Context, sale: Sale, settings: StoreSettings): Result<Unit> {
        return try {
            val text = ReceiptRenderer.formatReceiptPlainText(sale, settings)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(intent, "مشاركة نص الفاتورة"))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
