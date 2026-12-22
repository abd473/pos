package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.PosDatabase
import com.example.data.PosRepository
import com.example.data.Product
import com.example.data.StoreSettings
import com.example.printing.ReceiptRenderer
import com.example.ui.PosTab
import com.example.ui.PosViewModel
import com.example.ui.screens.CheckoutSheet
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.PosRegisterScreen
import com.example.ui.screens.ProductEditorSheet
import com.example.ui.screens.ReceiptPreviewSheet
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.NoqtaPosTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NoqtaPosTheme {
                NoqtaPosMainShell()
            }
        }
    }
}

@Composable
private fun NoqtaPosMainShell() {
    val viewModel: PosViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val database = PosDatabase.getInstance(app)
                PosViewModel(PosRepository(database))
            }
        }
    )

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val productsState by viewModel.productsState.collectAsStateWithLifecycle()
    val salesState by viewModel.salesState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val posSearch by viewModel.posSearch.collectAsStateWithLifecycle()
    val posCategory by viewModel.posCategory.collectAsStateWithLifecycle()
    val inventorySearch by viewModel.inventorySearch.collectAsStateWithLifecycle()
    val inventoryFilter by viewModel.inventoryFilter.collectAsStateWithLifecycle()
    val periodFilter by viewModel.periodFilter.collectAsStateWithLifecycle()
    val cartItems by viewModel.cartItems.collectAsStateWithLifecycle()
    val checkoutDraft by viewModel.checkoutDraft.collectAsStateWithLifecycle()
    val checkoutTotals by viewModel.checkoutTotals.collectAsStateWithLifecycle()
    val filteredSalesAndSummary by viewModel.filteredSalesAndSummary.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val receiptToPreview by viewModel.receiptToPreview.collectAsStateWithLifecycle()

    var showCheckoutSheet by remember { mutableStateOf(false) }
    var showProductSheet by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var testReceiptSettings by remember { mutableStateOf<StoreSettings?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    BackHandler(enabled = selectedTab != PosTab.REGISTER) {
        viewModel.selectTab(PosTab.REGISTER)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        PosTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon(selected),
                                        contentDescription = tab.labelAr
                                    )
                                },
                                label = { Text(tab.labelAr) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        PosTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon(selected),
                                        contentDescription = tab.labelAr
                                    )
                                },
                                label = { Text(tab.labelAr) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                when (selectedTab) {
                    PosTab.REGISTER -> {
                        PosRegisterScreen(
                            productsState = productsState,
                            settings = settings,
                            searchQuery = posSearch,
                            selectedCategory = posCategory,
                            cartItems = cartItems,
                            totals = checkoutTotals,
                            onSearchChange = viewModel::updatePosSearch,
                            onSelectCategory = viewModel::selectPosCategory,
                            onAddToCart = viewModel::addToCart,
                            onDecrementCartItem = viewModel::decrementCartItem,
                            onClearCart = viewModel::clearCart,
                            onOpenCheckout = { showCheckoutSheet = true },
                            onNavigateToInventoryAdd = {
                                viewModel.selectTab(PosTab.INVENTORY)
                                editingProduct = null
                                showProductSheet = true
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    PosTab.INVENTORY -> {
                        InventoryScreen(
                            productsState = productsState,
                            settings = settings,
                            searchQuery = inventorySearch,
                            filter = inventoryFilter,
                            isBusy = isBusy,
                            onSearchChange = viewModel::updateInventorySearch,
                            onSelectFilter = viewModel::selectInventoryFilter,
                            onAddProductClick = {
                                editingProduct = null
                                showProductSheet = true
                            },
                            onEditProductClick = { product ->
                                editingProduct = product
                                showProductSheet = true
                            },
                            onAdjustStock = viewModel::adjustStock,
                            onDeleteProduct = viewModel::deleteProduct,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    PosTab.REPORTS -> {
                        ReportsScreen(
                            salesState = salesState,
                            filteredSales = filteredSalesAndSummary.first,
                            summary = filteredSalesAndSummary.second,
                            settings = settings,
                            selectedPeriod = periodFilter,
                            onSelectPeriod = viewModel::selectPeriodFilter,
                            onOpenReceipt = { sale ->
                                testReceiptSettings = null
                                viewModel.showReceipt(sale)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    PosTab.SETTINGS -> {
                        SettingsScreen(
                            settings = settings,
                            isBusy = isBusy,
                            onSaveSettings = { draft -> viewModel.saveSettings(draft) },
                            onTestPrintPreview = { draft ->
                                testReceiptSettings = draft
                                viewModel.showReceipt(ReceiptRenderer.buildTestSale(draft))
                            },
                            onMessage = viewModel::postMessage,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showCheckoutSheet) {
        CheckoutSheet(
            cartItems = cartItems,
            draft = checkoutDraft,
            totals = checkoutTotals,
            settings = settings,
            isBusy = isBusy,
            onDismiss = { showCheckoutSheet = false },
            onAddToCart = viewModel::addToCart,
            onDecrementCartItem = viewModel::decrementCartItem,
            onRemoveCartItem = viewModel::removeCartItem,
            onClearCart = {
                viewModel.clearCart()
                showCheckoutSheet = false
            },
            onUpdateDraft = viewModel::updateCheckoutDraft,
            onConfirmSale = {
                viewModel.completeSale(onCompleted = {
                    showCheckoutSheet = false
                    testReceiptSettings = null
                })
            }
        )
    }

    if (showProductSheet) {
        ProductEditorSheet(
            initialProduct = editingProduct,
            currency = settings.currency,
            isBusy = isBusy,
            onDismiss = { showProductSheet = false },
            onSave = { product ->
                viewModel.saveProduct(product) {
                    showProductSheet = false
                }
            }
        )
    }

    val previewSale = receiptToPreview
    if (previewSale != null) {
        ReceiptPreviewSheet(
            sale = previewSale,
            settings = testReceiptSettings ?: settings,
            isBusy = isBusy,
            onDismiss = {
                viewModel.showReceipt(null)
                testReceiptSettings = null
            },
            onPrintMessage = viewModel::postMessage,
            onRefundSale = viewModel::refundSale
        )
    }
}

private fun PosTab.icon(selected: Boolean): ImageVector = when (this) {
    PosTab.REGISTER -> if (selected) Icons.Rounded.PointOfSale else Icons.Outlined.PointOfSale
    PosTab.INVENTORY -> if (selected) Icons.Rounded.Inventory2 else Icons.Outlined.Inventory2
    PosTab.REPORTS -> if (selected) Icons.Rounded.ReceiptLong else Icons.Outlined.ReceiptLong
    PosTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
}
