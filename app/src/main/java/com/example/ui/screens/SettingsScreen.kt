package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.PosFormatters
import com.example.data.StoreSettings
import com.example.printing.PairedPrinter
import com.example.printing.ReceiptPrinterManager
import com.example.printing.ReceiptRenderer

@Composable
fun SettingsScreen(
    settings: StoreSettings,
    isBusy: Boolean,
    onSaveSettings: (StoreSettings) -> Unit,
    onTestPrintPreview: (StoreSettings) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var storeName by remember(settings.storeName) { mutableStateOf(settings.storeName) }
    var storeTagline by remember(settings.storeTagline) { mutableStateOf(settings.storeTagline) }
    var phone by remember(settings.phone) { mutableStateOf(settings.phone) }
    var address by remember(settings.address) { mutableStateOf(settings.address) }
    var taxNumber by remember(settings.taxNumber) { mutableStateOf(settings.taxNumber) }
    var currency by remember(settings.currency) { mutableStateOf(settings.currency) }
    var taxRateText by remember(settings.defaultTaxRate) {
        mutableStateOf(
            if (settings.defaultTaxRate % 1.0 == 0.0) settings.defaultTaxRate.toInt().toString()
            else settings.defaultTaxRate.toString()
        )
    }
    var receiptFooter by remember(settings.receiptFooter) { mutableStateOf(settings.receiptFooter) }
    var paperWidthMm by remember(settings.paperWidthMm) { mutableStateOf(settings.paperWidthMm) }
    var printerAddress by remember(settings.printerAddress) { mutableStateOf(settings.printerAddress) }
    var printerName by remember(settings.printerName) { mutableStateOf(settings.printerName) }

    var pairedPrinters by remember { mutableStateOf<List<PairedPrinter>>(emptyList()) }
    var btStatusMessage by remember { mutableStateOf<String?>(null) }

    fun buildCurrentDraft(): StoreSettings = settings.copy(
        storeName = storeName.trim().ifEmpty { "متجر نقطة برو" },
        storeTagline = storeTagline.trim(),
        phone = phone.trim(),
        address = address.trim(),
        taxNumber = taxNumber.trim(),
        currency = currency.trim().ifEmpty { "ر.س" },
        defaultTaxRate = taxRateText.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0,
        receiptFooter = receiptFooter.trim(),
        paperWidthMm = paperWidthMm,
        printerAddress = printerAddress,
        printerName = printerName
    )

    fun scanPairedPrinters() {
        val res = ReceiptPrinterManager.listPairedBluetoothPrinters(context)
        res.onSuccess { list ->
            pairedPrinters = list
            btStatusMessage = if (list.isEmpty()) {
                "لا توجد أجهزة بلوتوث مقترنة. قم بإقران الطابعة من إعدادات Android أولاً."
            } else {
                "تم العثور على ${list.size} جهاز مقترن."
            }
        }.onFailure { err ->
            btStatusMessage = err.localizedMessage ?: "تعذر قراءة الأجهزة المقترنة"
        }
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) scanPairedPrinters()
        else btStatusMessage = "تم رفض إذن البلوتوث. يمكنك دائمًا الطباعة عبر الطباعة النظامية/PDF."
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "الإعدادات والطباعة",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "تخصيص بيانات المتجر والفاتورة وإعداد الطابعة",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Store Profile Card
        item {
            SettingsCard(
                icon = Icons.Rounded.Storefront,
                title = "بيانات المتجر والفاتورة"
            ) {
                OutlinedTextField(
                    value = storeName,
                    onValueChange = { storeName = it.take(80) },
                    label = { Text("اسم المتجر") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("store_name_input")
                )
                OutlinedTextField(
                    value = storeTagline,
                    onValueChange = { storeTagline = it.take(120) },
                    label = { Text("وصف مختصر أسفل الاسم (اختياري)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it.take(30) },
                        label = { Text("رقم الهاتف") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = taxRateText,
                        onValueChange = { taxRateText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("الضريبة %") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.7f)
                    )
                }
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it.take(160) },
                    label = { Text("العنوان") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = taxNumber,
                    onValueChange = { taxNumber = it.take(40) },
                    label = { Text("الرقم الضريبي (VAT ID)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("العملة", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(PosFormatters.defaultCurrencies) { cur ->
                        FilterChip(
                            selected = currency == cur,
                            onClick = { currency = cur },
                            label = { Text(cur) }
                        )
                    }
                }
                OutlinedTextField(
                    value = receiptFooter,
                    onValueChange = { receiptFooter = it.take(200) },
                    label = { Text("رسالة تذييل الفاتورة") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Printer Setup Card
        item {
            SettingsCard(
                icon = Icons.Rounded.Print,
                title = "إعدادات الطباعة والطابعة الحرارية"
            ) {
                Text("مقاس ورق الفاتورة", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(58L to "58mm حراري", 80L to "80mm حراري", 210L to "A4").forEach { (mm, label) ->
                        FilterChip(
                            selected = paperWidthMm == mm,
                            onClick = { paperWidthMm = mm },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (printerAddress.isNotBlank()) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "طابعة بلوتوث ESC/POS",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (printerName.isNotBlank()) "$printerName ($printerAddress)" else "غير محددة — استخدم الطباعة النظامية/PDF",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                !ReceiptPrinterManager.hasBluetoothPermission(context)
                            ) {
                                btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            } else {
                                scanPairedPrinters()
                            }
                        },
                        modifier = Modifier.testTag("scan_printers_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("بحث")
                    }
                }

                if (btStatusMessage != null) {
                    Text(
                        text = btStatusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                pairedPrinters.forEach { device ->
                    val selected = device.address == printerAddress
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                printerName = device.name
                                printerAddress = device.address
                                onMessage("تم اختيار الطابعة: ${device.name}")
                            },
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(device.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(device.address, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onTestPrintPreview(buildCurrentDraft()) },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("test_print_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("معاينة واختبار الطباعة")
                    }
                    if (printerAddress.isNotBlank()) {
                        TextButton(
                            onClick = {
                                printerAddress = ""
                                printerName = ""
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("إلغاء الربط", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        // Save button
        item {
            Button(
                onClick = { onSaveSettings(buildCurrentDraft()) },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_settings_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                } else {
                    Text("حفظ الإعدادات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Local Storage Info
        item {
            SettingsCard(
                icon = Icons.Rounded.Save,
                title = "الحفظ المحلي"
            ) {
                Text(
                    text = "تُحفظ جميع المنتجات والفواتير والإعدادات محليًا على هذا الجهاز دون الحاجة لتسجيل الدخول أو اتصال بالإنترنت.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            content()
        }
    }
}
