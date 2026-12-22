package com.example.data

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.math.roundToLong

class PosRepository(
    private val database: PosDatabase
) {
    private val dao = database.posDao()

    fun observeProducts(): Flow<List<Product>> =
        dao.observeProducts().map { list -> list.map { it.toDomain() } }

    fun observeSales(): Flow<List<Sale>> =
        dao.observeSales().map { list -> list.map { it.toDomain() } }

    fun observeStoreSettings(): Flow<StoreSettings> =
        dao.observeStoreSettings().map { entity -> entity?.toDomain() ?: StoreSettings() }

    suspend fun saveProduct(product: Product): Result<String> = try {
        val trimmedName = product.name.trim()
        val trimmedCategory = product.category.trim().ifEmpty { "عام" }
        val trimmedUnit = product.unit.trim().ifEmpty { "قطعة" }
        val trimmedSku = product.sku.trim()

        require(trimmedName.isNotEmpty() && trimmedName.length <= 80) {
            "اسم المنتج يجب أن يكون بين 1 و 80 حرفًا"
        }
        require(trimmedCategory.length <= 40) { "التصنيف طويل جدًا" }
        require(trimmedUnit.length <= 20) { "الوحدة طويلة جدًا" }
        require(trimmedSku.length <= 40) { "رمز الباركود/SKU طويل جدًا" }
        require(product.price in 0.0..10_000_000.0) { "سعر البيع غير صالح" }
        require(product.cost in 0.0..10_000_000.0) { "سعر التكلفة غير صالح" }
        require(product.stockQty in 0L..1_000_000L) { "كمية المخزون غير صالحة" }
        require(product.lowStockThreshold in 0L..100_000L) { "حد التنبيه غير صالح" }

        val now = System.currentTimeMillis()
        val id = product.id.ifBlank { UUID.randomUUID().toString() }
        val entity = ProductEntity(
            id = id,
            name = trimmedName,
            sku = trimmedSku,
            category = trimmedCategory,
            unit = trimmedUnit,
            price = roundMoney(product.price),
            cost = roundMoney(product.cost),
            stockQty = product.stockQty,
            lowStockThreshold = product.lowStockThreshold,
            active = product.active,
            createdAt = if (product.id.isBlank()) now else product.createdAt,
            updatedAt = now
        )
        dao.upsertProduct(entity)
        Result.success(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun adjustStock(productId: String, delta: Long): Result<Unit> = try {
        require(productId.isNotBlank()) { "معرّف المنتج غير صالح" }
        val updated = dao.adjustStock(productId, delta, System.currentTimeMillis())
        if (updated == 0) {
            error("لا يمكن أن تكون الكمية أقل من صفر")
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deleteProduct(productId: String): Result<Unit> = try {
        require(productId.isNotBlank()) { "معرّف المنتج غير صالح" }
        dao.deleteProductById(productId)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun completeSale(
        cartItems: List<CartItem>,
        subtotal: Double,
        discountAmount: Double,
        taxRate: Double,
        taxAmount: Double,
        total: Double,
        paidAmount: Double,
        changeAmount: Double,
        paymentMethod: PaymentMethod,
        customerName: String,
        customerPhone: String,
        notes: String,
        currentSettings: StoreSettings
    ): Result<Sale> = try {
        require(cartItems.isNotEmpty() && cartItems.size <= 100) {
            "يجب أن تحتوي الفاتورة على منتج واحد على الأقل (حد أقصى 100)"
        }

        val now = System.currentTimeMillis()
        val createdSale = database.withTransaction {
            val existingSettings = dao.getStoreSettings()?.toDomain() ?: currentSettings
            val currentSeq = existingSettings.nextInvoiceSeq.coerceAtLeast(1L)
            val invoiceNumber = PosFormatters.invoiceCode(currentSeq)

            // Verify and decrement stock atomically
            for (item in cartItems) {
                val updated = dao.adjustStock(item.product.id, -item.qty.toLong(), now)
                if (updated == 0) {
                    throw IllegalStateException("الكمية المطلوبة من «${item.product.name}» تتجاوز المخزون المتاح")
                }
            }

            val lineItems = cartItems.map { item ->
                SaleLineItem(
                    productId = item.product.id,
                    name = item.product.name.take(80),
                    sku = item.product.sku.take(40),
                    unit = item.product.unit.take(20),
                    unitPrice = roundMoney(item.product.price),
                    unitCost = roundMoney(item.product.cost),
                    qty = item.qty.toLong(),
                    lineTotal = roundMoney(item.lineTotal)
                )
            }
            val costTotal = roundMoney(cartItems.sumOf { it.lineCost })
            val trimmedCustomer = customerName.trim().take(80)
            val trimmedPhone = customerPhone.trim().take(30)
            val trimmedNotes = notes.trim().take(200)
            val saleId = UUID.randomUUID().toString()

            val saleEntity = SaleEntity(
                id = saleId,
                invoiceNumber = invoiceNumber,
                itemsJson = SaleEntity.encodeItems(lineItems),
                subtotal = roundMoney(subtotal),
                discountAmount = roundMoney(discountAmount),
                taxRate = roundMoney(taxRate),
                taxAmount = roundMoney(taxAmount),
                total = roundMoney(total),
                costTotal = costTotal,
                paidAmount = roundMoney(paidAmount),
                changeAmount = roundMoney(changeAmount),
                paymentMethod = paymentMethod.name,
                status = SaleStatus.COMPLETED.name,
                customerName = trimmedCustomer,
                customerPhone = trimmedPhone,
                notes = trimmedNotes,
                createdAt = now,
                updatedAt = now
            )
            dao.insertSale(saleEntity)

            dao.upsertStoreSettings(
                StoreSettingsEntity.fromDomain(
                    existingSettings.copy(
                        nextInvoiceSeq = currentSeq + 1L,
                        updatedAt = now
                    )
                )
            )
            saleEntity.toDomain()
        }
        Result.success(createdSale)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun refundSale(sale: Sale): Result<Unit> = try {
        require(sale.id.isNotBlank()) { "معرّف الفاتورة غير صالح" }
        require(sale.statusEnum == SaleStatus.COMPLETED) { "هذه الفاتورة مسترجعة مسبقًا" }

        val now = System.currentTimeMillis()
        database.withTransaction {
            val changed = dao.markSaleRefunded(sale.id, SaleStatus.REFUNDED.name, now)
            if (changed == 0) {
                throw IllegalStateException("هذه الفاتورة مسترجعة مسبقًا")
            }
            for (line in sale.items) {
                if (line.productId.isNotBlank() && line.qty > 0L) {
                    if (dao.getProductById(line.productId) != null) {
                        dao.adjustStock(line.productId, line.qty, now)
                    }
                }
            }
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun saveStoreSettings(settings: StoreSettings): Result<Unit> = try {
        val trimmedName = settings.storeName.trim()
        require(trimmedName.isNotEmpty() && trimmedName.length <= 80) {
            "اسم المتجر يجب أن يكون بين 1 و 80 حرفًا"
        }
        val validPaperWidth = when (settings.paperWidthMm) {
            58L, 80L, 210L -> settings.paperWidthMm
            else -> 80L
        }
        val now = System.currentTimeMillis()
        val existing = dao.getStoreSettings()?.toDomain()
        val normalized = settings.copy(
            id = "store",
            storeName = trimmedName,
            storeTagline = settings.storeTagline.trim().take(120),
            phone = settings.phone.trim().take(30),
            address = settings.address.trim().take(160),
            taxNumber = settings.taxNumber.trim().take(40),
            currency = settings.currency.trim().ifEmpty { "ر.س" }.take(10),
            defaultTaxRate = roundMoney(settings.defaultTaxRate.coerceIn(0.0, 100.0)),
            receiptFooter = settings.receiptFooter.trim().take(200),
            paperWidthMm = validPaperWidth,
            nextInvoiceSeq = existing?.nextInvoiceSeq ?: settings.nextInvoiceSeq.coerceAtLeast(1L),
            printerAddress = settings.printerAddress.trim().take(40),
            printerName = settings.printerName.trim().take(80),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        dao.upsertStoreSettings(StoreSettingsEntity.fromDomain(normalized))
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun roundMoney(value: Double): Double = (value * 100.0).roundToLong() / 100.0
}
