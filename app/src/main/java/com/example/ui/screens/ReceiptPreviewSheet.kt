package com.example.ui.screens

import android.Manifest
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Sale
import com.example.data.SaleStatus
import com.example.data.StoreSettings
import com.example.printing.ReceiptPrinterManager
import com.example.printing.ReceiptRenderer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptPreviewSheet(
    sale: Sale,
    settings: StoreSettings,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onPrintMessage: (String) -> Unit,
    onRefundSale: (Sale) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isPrintingBt by remember { mutableStateOf(false) }
    var showRefundDialog by remember { mutableStateOf(false) }

    val receiptBitmap: Bitmap = remember(sale, settings) {
        ReceiptRenderer.renderReceiptBitmap(
            context = context,
            sale = sale,
            settings = settings,
            targetWidthPx = 576,
            forThermalMono = false
        )
    }

    DisposableEffect(receiptBitmap) {
        onDispose {
            if (!receiptBitmap.isRecycled) receiptBitmap.recycle()
        }
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                isPrintingBt = true
                val res = ReceiptPrinterManager.printViaBluetoothEscPos(context, sale, settings)
                isPrintingBt = false
                onPrintMessage(
                    res.fold(
                        onSuccess = { "تم إرسال الفاتورة لطابعة البلوتوث بنجاح" },
                        onFailure = { it.localizedMessage ?: "تعذرت الطباعة عبر البلوتوث" }
                    )
                )
            }
        } else {
            onPrintMessage("تم رفض إذن البلوتوث. يمكنك الطباعة عبر زر الطباعة النظامية/PDF.")
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "معاينة الفاتورة ${sale.invoiceNumber}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "مقاس الورق: ${if (settings.paperWidthMm == 210L) "A4" else "${settings.paperWidthMm}mm حراري"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_close))
                }
            }

            // Crisp paper receipt preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    shadowElevation = 2.dp
                ) {
                    Image(
                        bitmap = receiptBitmap.asImageBitmap(),
                        contentDescription = "معاينة إيصال الفاتورة ${sale.invoiceNumber}",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White),
                        contentScale = ContentScale.FillWidth
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Primary print buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val res = ReceiptPrinterManager.printViaSystemDialog(context, sale, settings)
                        res.onFailure { onPrintMessage(it.localizedMessage ?: "تعذرت الطباعة") }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("print_system_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("طباعة / PDF", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = {
                        if (settings.printerAddress.isBlank()) {
                            onPrintMessage("اختر طابعة بلوتوث أولاً من تبويب الإعدادات.")
                            return@OutlinedButton
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            !ReceiptPrinterManager.hasBluetoothPermission(context)
                        ) {
                            btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        } else {
                            scope.launch {
                                isPrintingBt = true
                                val res = ReceiptPrinterManager.printViaBluetoothEscPos(context, sale, settings)
                                isPrintingBt = false
                                onPrintMessage(
                                    res.fold(
                                        onSuccess = { "تمت الطباعة على ${settings.printerName.ifBlank { "طابعة البلوتوث" }}" },
                                        onFailure = { it.localizedMessage ?: "تعذرت الطباعة عبر البلوتوث" }
                                    )
                                )
                            }
                        }
                    },
                    enabled = !isPrintingBt,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("print_bluetooth_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isPrintingBt) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("بلوتوث", fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Secondary share + refund row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val res = ReceiptPrinterManager.shareReceiptImage(context, sale, settings)
                        res.onFailure { onPrintMessage(it.localizedMessage ?: "تعذرت مشاركة الصورة") }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("share_receipt_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_share_receipt))
                }

                if (sale.statusEnum == SaleStatus.COMPLETED && sale.id != "test") {
                    TextButton(
                        onClick = { showRefundDialog = true },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("refund_sale_button")
                    ) {
                        Icon(
                            Icons.Rounded.Undo,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("استرجاع الفاتورة", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }

    if (showRefundDialog) {
        AlertDialog(
            onDismissRequest = { showRefundDialog = false },
            title = { Text("تأكيد استرجاع الفاتورة", fontWeight = FontWeight.Bold) },
            text = { Text("سيتم تغيير حالة الفاتورة ${sale.invoiceNumber} إلى مسترجعة وإعادة جميع الكميات تلقائيًا إلى المخزون.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRefundDialog = false
                        onRefundSale(sale)
                    }
                ) {
                    Text("استرجاع", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRefundDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
