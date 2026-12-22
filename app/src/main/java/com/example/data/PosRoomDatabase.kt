package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "products")
data class ProductEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sku: String,
    val category: String,
    val unit: String,
    val price: Double,
    val cost: Double,
    val stockQty: Long,
    val lowStockThreshold: Long,
    val active: Boolean,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): Product = Product(
        id = id,
        name = name,
        sku = sku,
        category = category,
        unit = unit,
        price = price,
        cost = cost,
        stockQty = stockQty,
        lowStockThreshold = lowStockThreshold,
        active = active,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun fromDomain(product: Product): ProductEntity = ProductEntity(
            id = product.id,
            name = product.name,
            sku = product.sku,
            category = product.category,
            unit = product.unit,
            price = product.price,
            cost = product.cost,
            stockQty = product.stockQty,
            lowStockThreshold = product.lowStockThreshold,
            active = product.active,
            createdAt = product.createdAt,
            updatedAt = product.updatedAt
        )
    }
}

@Entity(tableName = "sales")
data class SaleEntity(
    @PrimaryKey val id: String,
    val invoiceNumber: String,
    val itemsJson: String,
    val subtotal: Double,
    val discountAmount: Double,
    val taxRate: Double,
    val taxAmount: Double,
    val total: Double,
    val costTotal: Double,
    val paidAmount: Double,
    val changeAmount: Double,
    val paymentMethod: String,
    val status: String,
    val customerName: String,
    val customerPhone: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): Sale = Sale(
        id = id,
        invoiceNumber = invoiceNumber,
        items = decodeItems(itemsJson),
        subtotal = subtotal,
        discountAmount = discountAmount,
        taxRate = taxRate,
        taxAmount = taxAmount,
        total = total,
        costTotal = costTotal,
        paidAmount = paidAmount,
        changeAmount = changeAmount,
        paymentMethod = paymentMethod,
        status = status,
        customerName = customerName,
        customerPhone = customerPhone,
        notes = notes,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun encodeItems(items: List<SaleLineItem>): String {
            val arr = JSONArray()
            for (item in items) {
                arr.put(
                    JSONObject().apply {
                        put("productId", item.productId)
                        put("name", item.name)
                        put("sku", item.sku)
                        put("unit", item.unit)
                        put("unitPrice", item.unitPrice)
                        put("unitCost", item.unitCost)
                        put("qty", item.qty)
                        put("lineTotal", item.lineTotal)
                    }
                )
            }
            return arr.toString()
        }

        fun decodeItems(json: String): List<SaleLineItem> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            SaleLineItem(
                                productId = obj.optString("productId"),
                                name = obj.optString("name"),
                                sku = obj.optString("sku"),
                                unit = obj.optString("unit", "قطعة"),
                                unitPrice = obj.optDouble("unitPrice", 0.0),
                                unitCost = obj.optDouble("unitCost", 0.0),
                                qty = obj.optLong("qty", 0L),
                                lineTotal = obj.optDouble("lineTotal", 0.0)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

@Entity(tableName = "store_settings")
data class StoreSettingsEntity(
    @PrimaryKey val id: String = "store",
    val storeName: String,
    val storeTagline: String,
    val phone: String,
    val address: String,
    val taxNumber: String,
    val currency: String,
    val defaultTaxRate: Double,
    val receiptFooter: String,
    val paperWidthMm: Long,
    val nextInvoiceSeq: Long,
    val printerAddress: String,
    val printerName: String,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): StoreSettings = StoreSettings(
        id = id,
        storeName = storeName,
        storeTagline = storeTagline,
        phone = phone,
        address = address,
        taxNumber = taxNumber,
        currency = currency,
        defaultTaxRate = defaultTaxRate,
        receiptFooter = receiptFooter,
        paperWidthMm = paperWidthMm,
        nextInvoiceSeq = nextInvoiceSeq,
        printerAddress = printerAddress,
        printerName = printerName,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun fromDomain(settings: StoreSettings): StoreSettingsEntity = StoreSettingsEntity(
            id = "store",
            storeName = settings.storeName,
            storeTagline = settings.storeTagline,
            phone = settings.phone,
            address = settings.address,
            taxNumber = settings.taxNumber,
            currency = settings.currency,
            defaultTaxRate = settings.defaultTaxRate,
            receiptFooter = settings.receiptFooter,
            paperWidthMm = settings.paperWidthMm,
            nextInvoiceSeq = settings.nextInvoiceSeq,
            printerAddress = settings.printerAddress,
            printerName = settings.printerName,
            createdAt = settings.createdAt,
            updatedAt = settings.updatedAt
        )
    }
}

@Dao
interface PosDao {
    // Products
    @Query("SELECT * FROM products ORDER BY name COLLATE NOCASE ASC")
    fun observeProducts(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getProductById(id: String): ProductEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProduct(product: ProductEntity)

    @Query("UPDATE products SET stockQty = stockQty + :delta, updatedAt = :updatedAt WHERE id = :id AND (stockQty + :delta) >= 0")
    suspend fun adjustStock(id: String, delta: Long, updatedAt: Long): Int

    @Query("DELETE FROM products WHERE id = :id")
    suspend fun deleteProductById(id: String)

    // Sales
    @Query("SELECT * FROM sales ORDER BY createdAt DESC LIMIT 200")
    fun observeSales(): Flow<List<SaleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSale(sale: SaleEntity)

    @Query("UPDATE sales SET status = :status, updatedAt = :updatedAt WHERE id = :id AND status = 'COMPLETED'")
    suspend fun markSaleRefunded(id: String, status: String, updatedAt: Long): Int

    // Settings
    @Query("SELECT * FROM store_settings WHERE id = 'store' LIMIT 1")
    fun observeStoreSettings(): Flow<StoreSettingsEntity?>

    @Query("SELECT * FROM store_settings WHERE id = 'store' LIMIT 1")
    suspend fun getStoreSettings(): StoreSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStoreSettings(settings: StoreSettingsEntity)
}

@Database(
    entities = [ProductEntity::class, SaleEntity::class, StoreSettingsEntity::class],
    version = 1,
    exportSchema = false
)
abstract class PosDatabase : RoomDatabase() {
    abstract fun posDao(): PosDao

    companion object {
        @Volatile
        private var INSTANCE: PosDatabase? = null

        fun getInstance(context: Context): PosDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PosDatabase::class.java,
                    "noqta_pos.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
