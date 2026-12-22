package com.example.printing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.PosFormatters
import com.example.data.Sale
import com.example.data.SaleStatus
import com.example.data.StoreSettings

object ReceiptRenderer {

    /**
     * Renders a crisp RTL Arabic receipt into a Bitmap using the bundled Cairo font.
     * Widths: 384px for 58mm thermal, 576px for 80mm thermal, 794px for A4.
     */
    fun renderReceiptBitmap(
        context: Context,
        sale: Sale,
        settings: StoreSettings,
        targetWidthPx: Int = widthForPaperMm(settings.paperWidthMm),
        forThermalMono: Boolean = false
    ): Bitmap {
        val typeface = ResourcesCompat.getFont(context, R.font.cairo) ?: Typeface.SANS_SERIF
        val boldTypeface = Typeface.create(typeface, Typeface.BOLD)
        val scale = targetWidthPx / 576f
        val pad = (28f * scale).coerceAtLeast(16f)
        val contentWidth = (targetWidthPx - pad * 2).toInt().coerceAtLeast(100)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = boldTypeface
            textSize = 30f * scale
            color = Color.BLACK
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = 18f * scale
            color = if (forThermalMono) Color.BLACK else Color.rgb(71, 85, 105)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = 19f * scale
            color = Color.BLACK
        }
        val boldBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = boldTypeface
            textSize = 20f * scale
            color = Color.BLACK
        }
        val totalPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = boldTypeface
            textSize = 26f * scale
            color = if (forThermalMono) Color.BLACK else Color.rgb(15, 92, 77)
        }
        val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (forThermalMono) Color.BLACK else Color.rgb(148, 163, 184)
            strokeWidth = (1.8f * scale).coerceAtLeast(1f)
            pathEffect = DashPathEffect(floatArrayOf(8f * scale, 6f * scale), 0f)
        }
        val solidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            strokeWidth = (2.2f * scale).coerceAtLeast(1.5f)
        }

        val sections = mutableListOf<DrawCommand>()

        // Top badge / store header
        sections += DrawCommand.Text(settings.storeName.ifBlank { "متجر نقطة برو" }, titlePaint, Layout.Alignment.ALIGN_CENTER)
        if (settings.storeTagline.isNotBlank()) {
            sections += DrawCommand.Text(settings.storeTagline, subtitlePaint, Layout.Alignment.ALIGN_CENTER)
        }
        if (settings.address.isNotBlank()) {
            sections += DrawCommand.Text(settings.address, subtitlePaint, Layout.Alignment.ALIGN_CENTER)
        }
        if (settings.phone.isNotBlank()) {
            sections += DrawCommand.Text("هاتف: ${settings.phone}", subtitlePaint, Layout.Alignment.ALIGN_CENTER)
        }
        if (settings.taxNumber.isNotBlank()) {
            sections += DrawCommand.Text("الرقم الضريبي: ${settings.taxNumber}", subtitlePaint, Layout.Alignment.ALIGN_CENTER)
        }

        sections += DrawCommand.Space(12f * scale)
        sections += DrawCommand.DashedLine

        // Invoice metadata
        if (sale.statusEnum == SaleStatus.REFUNDED) {
            sections += DrawCommand.Space(6f * scale)
            sections += DrawCommand.Text("*** فاتورة مسترجعة ***", boldBodyPaint, Layout.Alignment.ALIGN_CENTER)
            sections += DrawCommand.Space(4f * scale)
        }
        sections += DrawCommand.Pair("رقم الفاتورة", sale.invoiceNumber, boldBodyPaint, boldBodyPaint)
        sections += DrawCommand.Pair("التاريخ", PosFormatters.dateTime(sale.createdAt), bodyPaint, bodyPaint)
        sections += DrawCommand.Pair("طريقة الدفع", sale.methodEnum.labelAr, bodyPaint, boldBodyPaint)
        if (sale.customerName.isNotBlank()) {
            sections += DrawCommand.Pair("العميل", sale.customerName, bodyPaint, bodyPaint)
        }
        if (sale.customerPhone.isNotBlank()) {
            sections += DrawCommand.Pair("جوال العميل", sale.customerPhone, bodyPaint, bodyPaint)
        }

        sections += DrawCommand.Space(8f * scale)
        sections += DrawCommand.SolidLine

        // Table header
        sections += DrawCommand.ItemRow(
            name = "الصنف",
            qty = "الكمية",
            amount = "الإجمالي",
            paint = boldBodyPaint
        )
        sections += DrawCommand.DashedLine

        // Line items
        for (item in sale.items) {
            sections += DrawCommand.ItemRow(
                name = item.name,
                qty = "${item.qty}×",
                amount = PosFormatters.money(item.lineTotal),
                paint = bodyPaint
            )
            val detailText = "${PosFormatters.money(item.unitPrice, settings.currency)} / ${item.unit}"
            sections += DrawCommand.Text(detailText, subtitlePaint, Layout.Alignment.ALIGN_NORMAL)
            sections += DrawCommand.Space(6f * scale)
        }

        sections += DrawCommand.SolidLine

        // Totals
        sections += DrawCommand.Pair(
            "المجموع الفرعي",
            PosFormatters.money(sale.subtotal, settings.currency),
            bodyPaint,
            bodyPaint
        )
        if (sale.discountAmount > 0.0) {
            sections += DrawCommand.Pair(
                "الخصم",
                "-${PosFormatters.money(sale.discountAmount, settings.currency)}",
                bodyPaint,
                boldBodyPaint
            )
        }
        if (sale.taxAmount > 0.0 || sale.taxRate > 0.0) {
            val taxLabel = "الضريبة (${formatRate(sale.taxRate)}%)"
            sections += DrawCommand.Pair(
                taxLabel,
                PosFormatters.money(sale.taxAmount, settings.currency),
                bodyPaint,
                bodyPaint
            )
        }
        sections += DrawCommand.Space(6f * scale)
        sections += DrawCommand.SolidLine
        sections += DrawCommand.Pair(
            "الإجمالي النهائي",
            PosFormatters.money(sale.total, settings.currency),
            totalPaint,
            totalPaint
        )
        sections += DrawCommand.SolidLine

        if (sale.paidAmount > 0.0) {
            sections += DrawCommand.Pair(
                "المدفوع",
                PosFormatters.money(sale.paidAmount, settings.currency),
                bodyPaint,
                bodyPaint
            )
        }
        if (sale.changeAmount > 0.0) {
            sections += DrawCommand.Pair(
                "الباقي للعميل",
                PosFormatters.money(sale.changeAmount, settings.currency),
                bodyPaint,
                boldBodyPaint
            )
        }
        if (sale.notes.isNotBlank()) {
            sections += DrawCommand.Space(8f * scale)
            sections += DrawCommand.Text("ملاحظات: ${sale.notes}", subtitlePaint, Layout.Alignment.ALIGN_NORMAL)
        }

        sections += DrawCommand.Space(12f * scale)
        sections += DrawCommand.DashedLine
        if (settings.receiptFooter.isNotBlank()) {
            sections += DrawCommand.Text(settings.receiptFooter, bodyPaint, Layout.Alignment.ALIGN_CENTER)
        }
        sections += DrawCommand.Space(6f * scale)
        sections += DrawCommand.Text("تم الإصدار عبر نظام نقطة برو", subtitlePaint, Layout.Alignment.ALIGN_CENTER)
        sections += DrawCommand.Space(24f * scale)

        // Measure total height
        var totalHeight = pad
        for (cmd in sections) {
            totalHeight += measureCommand(cmd, contentWidth, scale)
        }
        totalHeight += pad

        val bitmap = Bitmap.createBitmap(
            targetWidthPx,
            totalHeight.toInt().coerceAtLeast(200),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        var y = pad
        for (cmd in sections) {
            when (cmd) {
                is DrawCommand.Text -> {
                    val layout = buildStaticLayout(cmd.text, cmd.paint, contentWidth, cmd.align)
                    canvas.save()
                    canvas.translate(pad, y)
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.height + 4f * scale
                }
                is DrawCommand.Pair -> {
                    val rightWidth = (contentWidth * 0.56f).toInt()
                    val leftWidth = contentWidth - rightWidth
                    val labelLayout = buildStaticLayout(cmd.label, cmd.labelPaint, rightWidth, Layout.Alignment.ALIGN_NORMAL)
                    val valueLayout = buildStaticLayout(cmd.value, cmd.valuePaint, leftWidth, Layout.Alignment.ALIGN_OPPOSITE)
                    canvas.save()
                    // RTL: label sits on right side, value on left side
                    canvas.translate(pad + leftWidth, y)
                    labelLayout.draw(canvas)
                    canvas.restore()
                    canvas.save()
                    canvas.translate(pad, y)
                    valueLayout.draw(canvas)
                    canvas.restore()
                    y += maxOf(labelLayout.height, valueLayout.height) + 6f * scale
                }
                is DrawCommand.ItemRow -> {
                    val nameWidth = (contentWidth * 0.50f).toInt()
                    val qtyWidth = (contentWidth * 0.18f).toInt()
                    val amtWidth = contentWidth - nameWidth - qtyWidth
                    val nameLayout = buildStaticLayout(cmd.name, cmd.paint, nameWidth, Layout.Alignment.ALIGN_NORMAL)
                    val qtyLayout = buildStaticLayout(cmd.qty, cmd.paint, qtyWidth, Layout.Alignment.ALIGN_CENTER)
                    val amtLayout = buildStaticLayout(cmd.amount, cmd.paint, amtWidth, Layout.Alignment.ALIGN_OPPOSITE)
                    canvas.save()
                    canvas.translate(pad + amtWidth + qtyWidth, y)
                    nameLayout.draw(canvas)
                    canvas.restore()
                    canvas.save()
                    canvas.translate(pad + amtWidth, y)
                    qtyLayout.draw(canvas)
                    canvas.restore()
                    canvas.save()
                    canvas.translate(pad, y)
                    amtLayout.draw(canvas)
                    canvas.restore()
                    y += maxOf(nameLayout.height, qtyLayout.height, amtLayout.height) + 4f * scale
                }
                DrawCommand.DashedLine -> {
                    y += 8f * scale
                    canvas.drawLine(pad, y, targetWidthPx - pad, y, dashedPaint)
                    y += 10f * scale
                }
                DrawCommand.SolidLine -> {
                    y += 8f * scale
                    canvas.drawLine(pad, y, targetWidthPx - pad, y, solidPaint)
                    y += 10f * scale
                }
                is DrawCommand.Space -> {
                    y += cmd.height
                }
            }
        }
        return bitmap
    }

    fun formatReceiptPlainText(sale: Sale, settings: StoreSettings): String = buildString {
        appendLine(settings.storeName.ifBlank { "متجر نقطة برو" })
        if (settings.storeTagline.isNotBlank()) appendLine(settings.storeTagline)
        if (settings.phone.isNotBlank()) appendLine("هاتف: ${settings.phone}")
        if (settings.address.isNotBlank()) appendLine(settings.address)
        if (settings.taxNumber.isNotBlank()) appendLine("الرقم الضريبي: ${settings.taxNumber}")
        appendLine("────────────────────────")
        if (sale.statusEnum == SaleStatus.REFUNDED) appendLine("*** فاتورة مسترجعة ***")
        appendLine("رقم الفاتورة: ${sale.invoiceNumber}")
        appendLine("التاريخ: ${PosFormatters.dateTime(sale.createdAt)}")
        appendLine("طريقة الدفع: ${sale.methodEnum.labelAr}")
        if (sale.customerName.isNotBlank()) appendLine("العميل: ${sale.customerName}")
        appendLine("────────────────────────")
        for (item in sale.items) {
            appendLine("${item.name}  (${item.qty} × ${PosFormatters.money(item.unitPrice)}) = ${PosFormatters.money(item.lineTotal, settings.currency)}")
        }
        appendLine("────────────────────────")
        appendLine("المجموع الفرعي: ${PosFormatters.money(sale.subtotal, settings.currency)}")
        if (sale.discountAmount > 0.0) appendLine("الخصم: -${PosFormatters.money(sale.discountAmount, settings.currency)}")
        if (sale.taxAmount > 0.0) appendLine("الضريبة (${formatRate(sale.taxRate)}%): ${PosFormatters.money(sale.taxAmount, settings.currency)}")
        appendLine("الإجمالي النهائي: ${PosFormatters.money(sale.total, settings.currency)}")
        if (sale.paidAmount > 0.0) appendLine("المدفوع: ${PosFormatters.money(sale.paidAmount, settings.currency)}")
        if (sale.changeAmount > 0.0) appendLine("الباقي: ${PosFormatters.money(sale.changeAmount, settings.currency)}")
        if (settings.receiptFooter.isNotBlank()) {
            appendLine("────────────────────────")
            appendLine(settings.receiptFooter)
        }
    }

    fun widthForPaperMm(paperWidthMm: Long): Int = when (paperWidthMm) {
        58L -> 384
        210L -> 794
        else -> 576
    }

    fun buildTestSale(settings: StoreSettings): Sale = Sale(
        id = "test",
        invoiceNumber = "TEST-0001",
        items = listOf(
            com.example.data.SaleLineItem(
                productId = "t1",
                name = "منتج تجريبي 1",
                unit = "قطعة",
                unitPrice = 25.0,
                qty = 2,
                lineTotal = 50.0
            ),
            com.example.data.SaleLineItem(
                productId = "t2",
                name = "منتج تجريبي 2",
                unit = "علبة",
                unitPrice = 15.0,
                qty = 1,
                lineTotal = 15.0
            )
        ),
        subtotal = 65.0,
        discountAmount = 5.0,
        taxRate = settings.defaultTaxRate,
        taxAmount = (60.0 * settings.defaultTaxRate / 100.0),
        total = 60.0 + (60.0 * settings.defaultTaxRate / 100.0),
        paidAmount = 100.0,
        changeAmount = (100.0 - (60.0 + 60.0 * settings.defaultTaxRate / 100.0)).coerceAtLeast(0.0),
        paymentMethod = "CASH",
        status = "COMPLETED",
        customerName = "عميل اختبار الطباعة",
        createdAt = System.currentTimeMillis()
    )

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        alignment: Layout.Alignment
    ): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(alignment)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .setLineSpacing(2f, 1.05f)
            .build()
    }

    private fun measureCommand(cmd: DrawCommand, contentWidth: Int, scale: Float): Float = when (cmd) {
        is DrawCommand.Text -> buildStaticLayout(cmd.text, cmd.paint, contentWidth, cmd.align).height + 4f * scale
        is DrawCommand.Pair -> {
            val rightWidth = (contentWidth * 0.56f).toInt()
            val leftWidth = contentWidth - rightWidth
            maxOf(
                buildStaticLayout(cmd.label, cmd.labelPaint, rightWidth, Layout.Alignment.ALIGN_NORMAL).height,
                buildStaticLayout(cmd.value, cmd.valuePaint, leftWidth, Layout.Alignment.ALIGN_OPPOSITE).height
            ) + 6f * scale
        }
        is DrawCommand.ItemRow -> {
            val nameWidth = (contentWidth * 0.50f).toInt()
            val qtyWidth = (contentWidth * 0.18f).toInt()
            val amtWidth = contentWidth - nameWidth - qtyWidth
            maxOf(
                buildStaticLayout(cmd.name, cmd.paint, nameWidth, Layout.Alignment.ALIGN_NORMAL).height,
                buildStaticLayout(cmd.qty, cmd.paint, qtyWidth, Layout.Alignment.ALIGN_CENTER).height,
                buildStaticLayout(cmd.amount, cmd.paint, amtWidth, Layout.Alignment.ALIGN_OPPOSITE).height
            ) + 4f * scale
        }
        DrawCommand.DashedLine, DrawCommand.SolidLine -> 18f * scale
        is DrawCommand.Space -> cmd.height
    }

    private fun formatRate(rate: Double): String =
        if (rate % 1.0 == 0.0) rate.toInt().toString() else "%.1f".format(rate)

    private sealed interface DrawCommand {
        data class Text(val text: String, val paint: TextPaint, val align: Layout.Alignment) : DrawCommand
        data class Pair(val label: String, val value: String, val labelPaint: TextPaint, val valuePaint: TextPaint) : DrawCommand
        data class ItemRow(val name: String, val qty: String, val amount: String, val paint: TextPaint) : DrawCommand
        data object DashedLine : DrawCommand
        data object SolidLine : DrawCommand
        data class Space(val height: Float) : DrawCommand
    }
}
