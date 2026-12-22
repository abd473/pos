package com.example.data

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class PaymentMethod(val labelAr: String) {
    CASH("نقدي"),
    CARD("بطاقة"),
    TRANSFER("تحويل");

    companion object {
        fun fromRaw(raw: String?): PaymentMethod =
            entries.firstOrNull { it.name == raw } ?: CASH
    }
}

enum class SaleStatus(val labelAr: String) {
    COMPLETED("مكتملة"),
    REFUNDED("مسترجعة");

    companion object {
        fun fromRaw(raw: String?): SaleStatus =
            entries.firstOrNull { it.name == raw } ?: COMPLETED
    }
}

enum class DiscountType(val labelAr: String) {
    FIXED("مبلغ"),
    PERCENT("نسبة %")
}

enum class PeriodFilter(val labelAr: String) {
    TODAY("اليوم"),
    WEEK("7 أيام"),
    MONTH("30 يوم"),
    ALL("الكل")
}

enum class InventoryFilter(val labelAr: String) {
    ALL("الكل"),
    LOW_STOCK("مخزون منخفض"),
    OUT_OF_STOCK("نفذ")
}

data class Product(
    val id: String = "",
    val name: String = "",
    val sku: String = "",
    val category: String = "عام",
    val unit: String = "قطعة",
    val price: Double = 0.0,
    val cost: Double = 0.0,
    val stockQty: Long = 0L,
    val lowStockThreshold: Long = 5L,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isOutOfStock: Boolean get() = stockQty <= 0L
    val isLowStock: Boolean get() = stockQty in 1L..lowStockThreshold
}

data class SaleLineItem(
    val productId: String = "",
    val name: String = "",
    val sku: String = "",
    val unit: String = "قطعة",
    val unitPrice: Double = 0.0,
    val unitCost: Double = 0.0,
    val qty: Long = 0L,
    val lineTotal: Double = 0.0
)

data class Sale(
    val id: String = "",
    val invoiceNumber: String = "",
    val items: List<SaleLineItem> = emptyList(),
    val subtotal: Double = 0.0,
    val discountAmount: Double = 0.0,
    val taxRate: Double = 0.0,
    val taxAmount: Double = 0.0,
    val total: Double = 0.0,
    val costTotal: Double = 0.0,
    val paidAmount: Double = 0.0,
    val changeAmount: Double = 0.0,
    val paymentMethod: String = PaymentMethod.CASH.name,
    val status: String = SaleStatus.COMPLETED.name,
    val customerName: String = "",
    val customerPhone: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val methodEnum: PaymentMethod get() = PaymentMethod.fromRaw(paymentMethod)
    val statusEnum: SaleStatus get() = SaleStatus.fromRaw(status)
    val itemCount: Long get() = items.sumOf { it.qty }
    val estimatedProfit: Double get() = (subtotal - discountAmount) - costTotal
}

data class StoreSettings(
    val id: String = "store",
    val storeName: String = "متجر نقطة برو",
    val storeTagline: String = "",
    val phone: String = "",
    val address: String = "",
    val taxNumber: String = "",
    val currency: String = "ر.س",
    val defaultTaxRate: Double = 15.0,
    val receiptFooter: String = "شكرًا لتعاملكم معنا، نتطلع لخدمتكم مجددًا!",
    val paperWidthMm: Long = 80L,
    val nextInvoiceSeq: Long = 1L,
    val printerAddress: String = "",
    val printerName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class CartItem(
    val product: Product,
    val qty: Int
) {
    val lineTotal: Double get() = product.price * qty
    val lineCost: Double get() = product.cost * qty
}

data class DailySalePoint(
    val label: String,
    val amount: Double
)

data class ReportSummary(
    val totalRevenue: Double = 0.0,
    val completedCount: Int = 0,
    val refundedCount: Int = 0,
    val averageTicket: Double = 0.0,
    val estimatedProfit: Double = 0.0,
    val cashTotal: Double = 0.0,
    val cardTotal: Double = 0.0,
    val transferTotal: Double = 0.0,
    val chartPoints: List<DailySalePoint> = emptyList()
)

object PosFormatters {
    private val decimalSymbols = DecimalFormatSymbols(Locale.US)
    private val moneyFormat = DecimalFormat("#,##0.00", decimalSymbols)
    private val dateTimeFormat = SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.US)
    private val shortDateFormat = SimpleDateFormat("MM/dd", Locale.US)

    fun money(amount: Double, currency: String = ""): String {
        val formatted = moneyFormat.format(amount)
        return if (currency.isBlank()) formatted else "$formatted $currency"
    }

    fun invoiceCode(seq: Long): String = "INV-${seq.toString().padStart(4, '0')}"

    fun dateTime(epochMillis: Long): String {
        return dateTimeFormat.format(Date(epochMillis))
    }

    fun shortDate(epochMillis: Long): String {
        return shortDateFormat.format(Date(epochMillis))
    }

    val defaultUnits = listOf("قطعة", "علبة", "كرتون", "كجم", "جرام", "لتر", "كوب", "وجبة", "باقة")
    val defaultCategories = listOf("عام", "مشروبات", "مأكولات", "إلكترونيات", "ملابس", "عطور", "مستلزمات")
    val defaultCurrencies = listOf("ر.س", "د.إ", "د.ك", "د.ب", "ر.ع", "ج.م", "د.أ", "ش.ج", "$", "€")
}
