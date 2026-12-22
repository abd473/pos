package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CartItem
import com.example.data.DailySalePoint
import com.example.data.DiscountType
import com.example.data.InventoryFilter
import com.example.data.PaymentMethod
import com.example.data.PeriodFilter
import com.example.data.PosFormatters
import com.example.data.PosRepository
import com.example.data.Product
import com.example.data.ReportSummary
import com.example.data.Sale
import com.example.data.SaleStatus
import com.example.data.StoreSettings
import com.example.data.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToLong

enum class PosTab(val labelAr: String) {
    REGISTER("البيع"),
    INVENTORY("المخزون"),
    REPORTS("الفواتير"),
    SETTINGS("الإعدادات")
}

data class CheckoutDraft(
    val discountValue: String = "",
    val discountType: DiscountType = DiscountType.FIXED,
    val applyTax: Boolean = true,
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val paidAmountText: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val notes: String = ""
)

data class CheckoutTotals(
    val subtotal: Double = 0.0,
    val discountAmount: Double = 0.0,
    val taxRate: Double = 0.0,
    val taxAmount: Double = 0.0,
    val total: Double = 0.0,
    val paidAmount: Double = 0.0,
    val changeAmount: Double = 0.0
)

class PosViewModel(
    private val repository: PosRepository
) : ViewModel() {

    val productsState: StateFlow<UiState<List<Product>>> = repository.observeProducts()
        .map<List<Product>, UiState<List<Product>>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing products", error)
            emit(UiState.Error(error.localizedMessage ?: "تعذر تحميل المنتجات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val salesState: StateFlow<UiState<List<Sale>>> = repository.observeSales()
        .map<List<Sale>, UiState<List<Sale>>> { UiState.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing sales", error)
            emit(UiState.Error(error.localizedMessage ?: "تعذر تحميل سجل الفواتير"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val settingsState: StateFlow<StoreSettings> = repository.observeStoreSettings()
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing store settings", error)
            emit(StoreSettings())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = StoreSettings()
        )

    // UI Filters
    private val _selectedTab = MutableStateFlow(PosTab.REGISTER)
    val selectedTab: StateFlow<PosTab> = _selectedTab.asStateFlow()

    private val _posSearch = MutableStateFlow("")
    val posSearch: StateFlow<String> = _posSearch.asStateFlow()

    private val _posCategory = MutableStateFlow("الكل")
    val posCategory: StateFlow<String> = _posCategory.asStateFlow()

    private val _inventorySearch = MutableStateFlow("")
    val inventorySearch: StateFlow<String> = _inventorySearch.asStateFlow()

    private val _inventoryFilter = MutableStateFlow(InventoryFilter.ALL)
    val inventoryFilter: StateFlow<InventoryFilter> = _inventoryFilter.asStateFlow()

    private val _periodFilter = MutableStateFlow(PeriodFilter.TODAY)
    val periodFilter: StateFlow<PeriodFilter> = _periodFilter.asStateFlow()

    // Cart state (productId -> qty)
    private val _cartMap = MutableStateFlow<Map<String, Int>>(emptyMap())

    val cartItems: StateFlow<List<CartItem>> = combine(_cartMap, productsState) { map, prodState ->
        val products = (prodState as? UiState.Success)?.data ?: return@combine emptyList()
        val byId = products.associateBy { it.id }
        map.mapNotNull { (productId, qty) ->
            val product = byId[productId] ?: return@mapNotNull null
            if (qty <= 0 || product.stockQty <= 0L) null
            else CartItem(product = product, qty = qty.coerceAtMost(product.stockQty.toInt()))
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList()
    )

    private val _checkoutDraft = MutableStateFlow(CheckoutDraft())
    val checkoutDraft: StateFlow<CheckoutDraft> = _checkoutDraft.asStateFlow()

    val checkoutTotals: StateFlow<CheckoutTotals> = combine(
        cartItems,
        _checkoutDraft,
        settingsState
    ) { items, draft, settings ->
        computeTotals(items, draft, settings)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = CheckoutTotals()
    )

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _receiptToPreview = MutableStateFlow<Sale?>(null)
    val receiptToPreview: StateFlow<Sale?> = _receiptToPreview.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val filteredSalesAndSummary: StateFlow<Pair<List<Sale>, ReportSummary>> = combine(
        salesState,
        _periodFilter
    ) { state, period ->
        val allSales = (state as? UiState.Success)?.data ?: emptyList()
        val cutoffMillis = cutoffMillisFor(period)
        val filtered = if (cutoffMillis == null) {
            allSales
        } else {
            allSales.filter { sale -> sale.createdAt >= cutoffMillis }
        }
        filtered to computeReportSummary(filtered)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList<Sale>() to ReportSummary()
    )

    fun selectTab(tab: PosTab) {
        _selectedTab.value = tab
    }

    fun updatePosSearch(query: String) {
        _posSearch.value = query
    }

    fun selectPosCategory(category: String) {
        _posCategory.value = category
    }

    fun updateInventorySearch(query: String) {
        _inventorySearch.value = query
    }

    fun selectInventoryFilter(filter: InventoryFilter) {
        _inventoryFilter.value = filter
    }

    fun selectPeriodFilter(period: PeriodFilter) {
        _periodFilter.value = period
    }

    fun showReceipt(sale: Sale?) {
        _receiptToPreview.value = sale
    }

    fun postMessage(message: String) {
        _messages.tryEmit(message)
    }

    fun addToCart(product: Product) {
        if (product.stockQty <= 0L) {
            _messages.tryEmit("المنتج «${product.name}» غير متوفر في المخزون.")
            return
        }
        _cartMap.update { current ->
            val next = (current[product.id] ?: 0) + 1
            if (next > product.stockQty) {
                _messages.tryEmit("الحد الأقصى المتوفر من «${product.name}» هو ${product.stockQty}")
                current
            } else {
                current + (product.id to next)
            }
        }
    }

    fun decrementCartItem(productId: String) {
        _cartMap.update { current ->
            val next = (current[productId] ?: 0) - 1
            if (next <= 0) current - productId else current + (productId to next)
        }
    }

    fun removeCartItem(productId: String) {
        _cartMap.update { it - productId }
    }

    fun clearCart() {
        _cartMap.value = emptyMap()
        _checkoutDraft.value = CheckoutDraft()
    }

    fun updateCheckoutDraft(transform: (CheckoutDraft) -> CheckoutDraft) {
        _checkoutDraft.update(transform)
    }

    fun completeSale(onCompleted: (Sale) -> Unit) {
        val items = cartItems.value
        if (items.isEmpty()) {
            _messages.tryEmit("السلة فارغة، أضف منتجات أولاً.")
            return
        }
        val draft = _checkoutDraft.value
        val settings = settingsState.value
        val totals = computeTotals(items, draft, settings)

        if (draft.paymentMethod == PaymentMethod.CASH &&
            draft.paidAmountText.isNotBlank() &&
            totals.paidAmount < totals.total
        ) {
            _messages.tryEmit("المبلغ المدفوع أقل من إجمالي الفاتورة.")
            return
        }

        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.completeSale(
                cartItems = items,
                subtotal = totals.subtotal,
                discountAmount = totals.discountAmount,
                taxRate = totals.taxRate,
                taxAmount = totals.taxAmount,
                total = totals.total,
                paidAmount = if (draft.paymentMethod == PaymentMethod.CASH) totals.paidAmount else totals.total,
                changeAmount = if (draft.paymentMethod == PaymentMethod.CASH) totals.changeAmount else 0.0,
                paymentMethod = draft.paymentMethod,
                customerName = draft.customerName,
                customerPhone = draft.customerPhone,
                notes = draft.notes,
                currentSettings = settings
            )
            _isBusy.value = false
            result.onSuccess { sale ->
                clearCart()
                _receiptToPreview.value = sale
                _messages.tryEmit("تم إصدار الفاتورة ${sale.invoiceNumber} بنجاح")
                onCompleted(sale)
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "تعذر إتمام عملية البيع")
            }
        }
    }

    fun refundSale(sale: Sale) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.refundSale(sale)
            _isBusy.value = false
            result.onSuccess {
                _receiptToPreview.value = sale.copy(status = SaleStatus.REFUNDED.name)
                _messages.tryEmit("تم استرجاع الفاتورة ${sale.invoiceNumber} وإعادة الكميات للمخزون")
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "تعذر استرجاع الفاتورة")
            }
        }
    }

    fun saveProduct(product: Product, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.saveProduct(product)
            _isBusy.value = false
            result.onSuccess {
                _messages.tryEmit(if (product.id.isBlank()) "تمت إضافة المنتج بنجاح" else "تم تحديث المنتج")
                onSuccess()
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "تعذر حفظ المنتج")
            }
        }
    }

    fun adjustStock(product: Product, delta: Long) {
        if (product.stockQty + delta < 0L) {
            _messages.tryEmit("لا يمكن أن تكون الكمية أقل من صفر")
            return
        }
        viewModelScope.launch {
            val result = repository.adjustStock(product.id, delta)
            result.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "تعذر تحديث المخزون")
            }
        }
    }

    fun deleteProduct(product: Product) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.deleteProduct(product.id)
            _isBusy.value = false
            result.onSuccess {
                _cartMap.update { it - product.id }
                _messages.tryEmit("تم حذف المنتج «${product.name}»")
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "تعذر حذف المنتج")
            }
        }
    }

    fun saveSettings(settings: StoreSettings, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.saveStoreSettings(settings)
            _isBusy.value = false
            result.onSuccess {
                _messages.tryEmit("تم حفظ الإعدادات بنجاح")
                onSuccess()
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "تعذر حفظ الإعدادات")
            }
        }
    }

    private fun computeTotals(
        items: List<CartItem>,
        draft: CheckoutDraft,
        settings: StoreSettings
    ): CheckoutTotals {
        val subtotal = roundMoney(items.sumOf { it.lineTotal })
        val rawDiscount = draft.discountValue.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val discount = when (draft.discountType) {
            DiscountType.FIXED -> rawDiscount.coerceAtMost(subtotal)
            DiscountType.PERCENT -> roundMoney(subtotal * (rawDiscount.coerceIn(0.0, 100.0) / 100.0))
        }
        val taxable = (subtotal - discount).coerceAtLeast(0.0)
        val taxRate = if (draft.applyTax) settings.defaultTaxRate.coerceIn(0.0, 100.0) else 0.0
        val taxAmount = roundMoney(taxable * (taxRate / 100.0))
        val total = roundMoney(taxable + taxAmount)
        val parsedPaid = draft.paidAmountText.toDoubleOrNull()
        val paidAmount = if (draft.paymentMethod == PaymentMethod.CASH) {
            parsedPaid ?: total
        } else {
            total
        }
        val changeAmount = roundMoney((paidAmount - total).coerceAtLeast(0.0))
        return CheckoutTotals(
            subtotal = subtotal,
            discountAmount = discount,
            taxRate = taxRate,
            taxAmount = taxAmount,
            total = total,
            paidAmount = paidAmount,
            changeAmount = changeAmount
        )
    }

    private fun computeReportSummary(sales: List<Sale>): ReportSummary {
        val completed = sales.filter { it.statusEnum == SaleStatus.COMPLETED }
        val refundedCount = sales.count { it.statusEnum == SaleStatus.REFUNDED }
        val revenue = completed.sumOf { it.total }
        val avg = if (completed.isNotEmpty()) revenue / completed.size else 0.0
        val profit = completed.sumOf { it.estimatedProfit }
        val cash = completed.filter { it.methodEnum == PaymentMethod.CASH }.sumOf { it.total }
        val card = completed.filter { it.methodEnum == PaymentMethod.CARD }.sumOf { it.total }
        val transfer = completed.filter { it.methodEnum == PaymentMethod.TRANSFER }.sumOf { it.total }

        val grouped = completed
            .groupBy { PosFormatters.shortDate(it.createdAt) }
            .entries
            .take(7)
            .map { (day, list) -> DailySalePoint(label = day, amount = list.sumOf { it.total }) }
            .reversed()

        return ReportSummary(
            totalRevenue = revenue,
            completedCount = completed.size,
            refundedCount = refundedCount,
            averageTicket = avg,
            estimatedProfit = profit,
            cashTotal = cash,
            cardTotal = card,
            transferTotal = transfer,
            chartPoints = grouped
        )
    }

    private fun cutoffMillisFor(period: PeriodFilter): Long? {
        val cal = Calendar.getInstance()
        return when (period) {
            PeriodFilter.TODAY -> {
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            PeriodFilter.WEEK -> {
                cal.add(Calendar.DAY_OF_YEAR, -6)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.timeInMillis
            }
            PeriodFilter.MONTH -> {
                cal.add(Calendar.DAY_OF_YEAR, -29)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.timeInMillis
            }
            PeriodFilter.ALL -> null
        }
    }

    private fun roundMoney(value: Double): Double = (value * 100.0).roundToLong() / 100.0

    private companion object {
        const val TAG = "PosViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
