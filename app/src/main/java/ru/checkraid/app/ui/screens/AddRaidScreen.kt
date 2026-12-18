package ru.checkraid.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import ru.checkraid.app.R
import ru.checkraid.app.data.local.entity.ProductCheck
import ru.checkraid.app.data.local.entity.Raid
import ru.checkraid.app.data.remote.ProductDirectoryApi
import ru.checkraid.app.data.remote.ProductDirectoryItem
import ru.checkraid.app.ui.viewmodel.RaidViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

private enum class PhotoTarget {
    RAID_RECEIPT,
    PRODUCT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddRaidScreen(
    raidId: Long,
    viewModel: RaidViewModel,
    onBackClick: () -> Unit
) {
    val isEditing = raidId > 0L
    val settings by viewModel.userSettings.collectAsState()
    val checklists by viewModel.checklists.collectAsState()

    val savedProducts by remember(raidId) {
        if (isEditing) viewModel.getProductsForRaid(raidId) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    var pendingProducts by remember { mutableStateOf<List<ProductCheck>>(emptyList()) }
    var nextTempId by remember { mutableLongStateOf(-1L) }

    val products = if (isEditing) savedProducts else pendingProducts

    var shopName by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var inspector by remember { mutableStateOf("") }
    var date by remember {
        mutableStateOf(SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date()))
    }
    var result by remember { mutableStateOf(Raid.RESULT_PLANNED) }
    var notes by remember { mutableStateOf("") }
    var existingPhotoUri by remember { mutableStateOf<String?>(null) }

    var showProductDialog by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<ProductCheck?>(null) }
    var showChecklistPicker by remember { mutableStateOf(false) }
    var showDirectoryDialog by remember { mutableStateOf(false) }

    // Фото чека и товаров: системный Photo Picker и внешнее приложение камеры.
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val photoSaveError = stringResource(R.string.photo_save_error)
    var photoTarget by remember { mutableStateOf(PhotoTarget.RAID_RECEIPT) }
    var showPhotoOptions by remember { mutableStateOf(false) }
    var currentProductPhotoUri by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    // Фото, выбранные через Photo Picker, копируем в приватную папку приложения.
    // Тогда URI останется доступен после закрытия приложения и перезапуска телефона.
    fun applySelectedPhoto(uri: Uri, copyIntoAppStorage: Boolean = false) {
        scope.launch {
            val savedUri = if (copyIntoAppStorage) {
                withContext(Dispatchers.IO) {
                    copyPhotoToInternalStorage(context, uri)
                }
            } else {
                uri
            }

            if (savedUri == null) {
                snackbarHostState.showSnackbar(photoSaveError)
                return@launch
            }

            when (photoTarget) {
                PhotoTarget.RAID_RECEIPT -> existingPhotoUri = savedUri.toString()
                PhotoTarget.PRODUCT -> currentProductPhotoUri = savedUri.toString()
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            applySelectedPhoto(uri, copyIntoAppStorage = true)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            applySelectedPhoto(uri)
        }
        pendingCameraUri = null
    }

    fun openCamera() {
        val photosDirectory = File(context.filesDir, "photos")
        if (!photosDirectory.exists()) photosDirectory.mkdirs()
        val photoFile = File(
            photosDirectory,
            "raidcontrol_${System.currentTimeMillis()}.jpg"
        )
        if (!photoFile.exists()) photoFile.createNewFile()
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            photoFile
        )
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    val shopRequiredError = stringResource(R.string.error_shop_name_required)

    LaunchedEffect(raidId) {
        if (isEditing) {
            viewModel.getRaidById(raidId)?.let { loaded ->
                shopName = loaded.shopName
                address = loaded.address
                inspector = loaded.inspectorName
                date = loaded.date
                result = loaded.result
                notes = loaded.notes
                existingPhotoUri = loaded.receiptPhotoUri
            }
        } else {
            inspector = settings.defaultInspector
            if (settings.defaultCity.isNotBlank() && address.isBlank()) {
                address = "${settings.defaultCity}, "
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            if (isEditing) R.string.title_edit_raid else R.string.title_add_raid
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = shopName,
                onValueChange = { shopName = it },
                label = { Text(stringResource(R.string.add_raid_shop_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text(stringResource(R.string.add_raid_address_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = inspector,
                onValueChange = { inspector = it },
                label = { Text(stringResource(R.string.add_raid_inspector_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = date,
                onValueChange = { date = it },
                label = { Text(stringResource(R.string.add_raid_date_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = stringResource(R.string.add_raid_result_label),
                style = MaterialTheme.typography.labelLarge
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = result == Raid.RESULT_PLANNED,
                    onClick = { result = Raid.RESULT_PLANNED },
                    label = { Text(stringResource(R.string.status_planned)) }
                )
                FilterChip(
                    selected = result == Raid.RESULT_SUCCESS,
                    onClick = { result = Raid.RESULT_SUCCESS },
                    label = { Text(stringResource(R.string.status_success)) }
                )
                FilterChip(
                    selected = result == Raid.RESULT_FAILED,
                    onClick = { result = Raid.RESULT_FAILED },
                    label = { Text(stringResource(R.string.status_failed)) }
                )
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(stringResource(R.string.add_raid_notes_label)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            PhotoField(
                title = stringResource(R.string.photo_receipt_title),
                photoUri = existingPhotoUri,
                onAddPhoto = {
                    photoTarget = PhotoTarget.RAID_RECEIPT
                    showPhotoOptions = true
                },
                onRemovePhoto = { existingPhotoUri = null }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text(
                text = stringResource(R.string.add_raid_products_section),
                style = MaterialTheme.typography.titleMedium
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        editingProduct = null
                        currentProductPhotoUri = null
                        showProductDialog = true
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(
                        text = stringResource(R.string.action_add_product),
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                OutlinedButton(
                    onClick = { showChecklistPicker = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Checklist, contentDescription = null)
                    Text(
                        text = stringResource(R.string.action_from_checklist),
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = { showDirectoryDialog = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.directory_open))
            }

            if (products.isEmpty()) {
                Text(
                    text = stringResource(R.string.add_raid_products_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                products.forEach { product ->
                    ProductCheckCard(
                        product = product,
                        onClick = {
                            editingProduct = product
                            currentProductPhotoUri = product.photoUri
                            showProductDialog = true
                        },
                        onDeleteClick = {
                            if (isEditing) {
                                viewModel.deleteProductCheck(product)
                            } else {
                                pendingProducts = pendingProducts.filterNot { it.id == product.id }
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    if (shopName.isBlank()) {
                        scope.launch { snackbarHostState.showSnackbar(shopRequiredError) }
                        return@Button
                    }

                    val raid = Raid(
                        id = if (isEditing) raidId else 0L,
                        date = date.trim(),
                        address = address.trim(),
                        shopName = shopName.trim(),
                        result = result,
                        inspectorName = inspector.trim(),
                        notes = notes.trim(),
                        receiptPhotoUri = existingPhotoUri
                    )

                    if (isEditing) {
                        viewModel.updateRaid(raid, onDone = onBackClick)
                    } else {
                        viewModel.createRaidWithProducts(raid, pendingProducts, onDone = onBackClick)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = stringResource(R.string.action_save))
            }
        }
    }

    if (showProductDialog) {
        ProductCheckDialog(
            initial = editingProduct,
            photoUri = currentProductPhotoUri,
            onPhotoClick = {
                photoTarget = PhotoTarget.PRODUCT
                showPhotoOptions = true
            },
            onPhotoRemove = { currentProductPhotoUri = null },
            onDismiss = { showProductDialog = false },
            onSave = { name, price, expectedPrice, isMatch, savedPhotoUri ->
                val current = editingProduct
                if (current == null) {
                    if (isEditing) {
                        viewModel.addProductCheck(
                            ProductCheck(
                                raidId = raidId,
                                productName = name,
                                price = price,
                                expectedPrice = expectedPrice,
                                isMatch = isMatch,
                                photoUri = savedPhotoUri
                            )
                        )
                    } else {
                        val tempProduct = ProductCheck(
                            id = nextTempId,
                            raidId = 0L,
                            productName = name,
                            price = price,
                            expectedPrice = expectedPrice,
                            isMatch = isMatch,
                            photoUri = savedPhotoUri
                        )
                        nextTempId -= 1L
                        pendingProducts = pendingProducts + tempProduct
                    }
                } else {
                    val updated = current.copy(
                        productName = name,
                        price = price,
                        expectedPrice = expectedPrice,
                        isMatch = isMatch,
                        photoUri = savedPhotoUri
                    )
                    if (isEditing) {
                        viewModel.updateProductCheck(updated)
                    } else {
                        pendingProducts = pendingProducts.map {
                            if (it.id == current.id) updated else it
                        }
                    }
                }
                showProductDialog = false
            }
        )
    }

    if (showChecklistPicker) {
        AlertDialog(
            onDismissRequest = { showChecklistPicker = false },
            title = { Text(stringResource(R.string.dialog_pick_checklist_title)) },
            text = {
                if (checklists.isEmpty()) {
                    Text(stringResource(R.string.dialog_pick_checklist_empty))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        checklists.forEach { checklist ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isEditing) {
                                            val newItems = checklist.items.map { itemName ->
                                                ProductCheck(
                                                    raidId = raidId,
                                                    productName = itemName,
                                                    price = 0.0,
                                                    expectedPrice = 0.0,
                                                    isMatch = true
                                                )
                                            }
                                            viewModel.addProductChecks(newItems)
                                        } else {
                                            val added = checklist.items.map { itemName ->
                                                val item = ProductCheck(
                                                    id = nextTempId,
                                                    raidId = 0L,
                                                    productName = itemName,
                                                    price = 0.0,
                                                    expectedPrice = 0.0,
                                                    isMatch = true
                                                )
                                                nextTempId -= 1L
                                                item
                                            }
                                            pendingProducts = pendingProducts + added
                                        }
                                        showChecklistPicker = false
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = checklist.name,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.checklist_items_count,
                                            checklist.items.size
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChecklistPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showDirectoryDialog) {
        ProductDirectoryDialog(
            onDismiss = { showDirectoryDialog = false },
            onProductSelected = { selected ->
                val newProduct = ProductCheck(
                    id = if (isEditing) 0L else nextTempId,
                    raidId = if (isEditing) raidId else 0L,
                    productName = selected.name,
                    price = 0.0,
                    expectedPrice = 0.0,
                    isMatch = true
                )

                if (isEditing) {
                    viewModel.addProductCheck(newProduct)
                } else {
                    nextTempId -= 1L
                    pendingProducts = pendingProducts + newProduct
                }

                showDirectoryDialog = false
            }
        )
    }

    if (showPhotoOptions) {
        AlertDialog(
            onDismissRequest = { showPhotoOptions = false },
            title = { Text(stringResource(R.string.photo_options_title)) },
            text = { Text(stringResource(R.string.photo_options_description)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPhotoOptions = false
                        openCamera()
                    }
                ) {
                    Text(stringResource(R.string.photo_take))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showPhotoOptions = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        }
                    ) {
                        Text(stringResource(R.string.photo_choose))
                    }
                    TextButton(onClick = { showPhotoOptions = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        )
    }
}

@Composable
private fun ProductCheckCard(
    product: ProductCheck,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = product.productName,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = stringResource(
                        R.string.product_price_format,
                        product.price,
                        product.expectedPrice
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedStatusMark(isMatch = product.isMatch)
                    Text(
                        text = stringResource(
                            if (product.isMatch) {
                                R.string.product_status_match
                            } else {
                                R.string.product_status_mismatch
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (product.isMatch) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
            }

            if (!product.photoUri.isNullOrBlank()) {
                PhotoThumbnail(
                    uri = product.photoUri,
                    modifier = Modifier.size(64.dp)
                )
            }

            IconButton(onClick = onDeleteClick) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.action_delete)
                )
            }
        }
    }
}

@Composable
private fun ProductCheckDialog(
    initial: ProductCheck?,
    photoUri: String?,
    onPhotoClick: () -> Unit,
    onPhotoRemove: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (name: String, price: Double, expectedPrice: Double, isMatch: Boolean, photoUri: String?) -> Unit
) {
    var name by remember { mutableStateOf(initial?.productName ?: "") }
    var priceText by remember {
        mutableStateOf(initial?.price?.takeIf { it > 0 }?.toString() ?: "")
    }
    var expectedText by remember {
        mutableStateOf(initial?.expectedPrice?.takeIf { it > 0 }?.toString() ?: "")
    }
    var isMatch by remember { mutableStateOf(initial?.isMatch ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial == null) {
                        R.string.dialog_add_product_title
                    } else {
                        R.string.dialog_edit_product_title
                    }
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.product_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it.replace(',', '.') },
                    label = { Text(stringResource(R.string.product_actual_price_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = expectedText,
                    onValueChange = { expectedText = it.replace(',', '.') },
                    label = { Text(stringResource(R.string.product_expected_price_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isMatch = !isMatch }
                ) {
                    Checkbox(
                        checked = isMatch,
                        onCheckedChange = { isMatch = it }
                    )
                    Text(
                        text = stringResource(R.string.product_match_checkbox),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                PhotoField(
                    title = stringResource(R.string.photo_product_title),
                    photoUri = photoUri,
                    onAddPhoto = onPhotoClick,
                    onRemovePhoto = onPhotoRemove
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            name.trim(),
                            priceText.toDoubleOrNull() ?: 0.0,
                            expectedText.toDoubleOrNull() ?: 0.0,
                            isMatch,
                            photoUri
                        )
                    }
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun ProductDirectoryDialog(
    onDismiss: () -> Unit,
    onProductSelected: (ProductDirectoryItem) -> Unit
) {
    val api = remember { ProductDirectoryApi() }
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var products by remember { mutableStateOf<List<ProductDirectoryItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val queryRequired = stringResource(R.string.directory_enter_query)
    val noResults = stringResource(R.string.directory_no_results)
    val loadError = stringResource(R.string.directory_error)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.directory_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.directory_query_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        if (query.isBlank()) {
                            errorMessage = queryRequired
                            return@Button
                        }

                        scope.launch {
                            isLoading = true
                            errorMessage = null
                            products = emptyList()
                            hasSearched = false

                            try {
                                products = api.searchProducts(query)
                                hasSearched = true
                                if (products.isEmpty()) {
                                    errorMessage = noResults
                                }
                            } catch (_: Exception) {
                                errorMessage = loadError
                            } finally {
                                isLoading = false
                            }
                        }
                    },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.directory_search_action))
                }

                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                    Text(stringResource(R.string.directory_loading))
                }

                errorMessage?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (!hasSearched && !isLoading && errorMessage == null) {
                    Text(stringResource(R.string.directory_hint))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    products.forEach { product ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onProductSelected(product) }
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = product.name,
                                    style = MaterialTheme.typography.titleSmall
                                )

                                if (product.brands.isNotBlank()) {
                                    Text(
                                        stringResource(
                                            R.string.directory_brand_format,
                                            product.brands
                                        )
                                    )
                                }

                                if (product.barcode.isNotBlank()) {
                                    Text(
                                        stringResource(
                                            R.string.directory_barcode_format,
                                            product.barcode
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}


@Composable
private fun PhotoField(
    title: String,
    photoUri: String?,
    onAddPhoto: () -> Unit,
    onRemovePhoto: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = title, style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!photoUri.isNullOrBlank()) {
                PhotoThumbnail(
                    uri = photoUri,
                    modifier = Modifier.size(84.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = onAddPhoto) {
                    Text(
                        stringResource(
                            if (photoUri.isNullOrBlank()) R.string.photo_add else R.string.photo_change
                        )
                    )
                }
                if (!photoUri.isNullOrBlank()) {
                    TextButton(onClick = onRemovePhoto) {
                        Text(stringResource(R.string.photo_remove))
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoThumbnail(
    uri: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showFullPhoto by remember(uri) { mutableStateOf(false) }
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(uri) { mutableStateOf(true) }
    var loadFailed by remember(uri) { mutableStateOf(false) }
    val previewError = stringResource(R.string.photo_preview_error)

    LaunchedEffect(uri) {
        loading = true
        loadFailed = false
        bitmap = withContext(Dispatchers.IO) {
            decodeThumbnail(context, Uri.parse(uri), maxDimension = 1000)
        }
        loadFailed = bitmap == null
        loading = false
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = bitmap != null) {
                showFullPhoto = true
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = stringResource(R.string.photo_preview_description),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            loading -> CircularProgressIndicator(modifier = Modifier.size(22.dp))
            loadFailed -> Text(
                text = previewError,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    if (showFullPhoto && bitmap != null) {
        Dialog(onDismissRequest = { showFullPhoto = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = stringResource(R.string.photo_preview_description),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 620.dp),
                    contentScale = ContentScale.Fit
                )
                TextButton(
                    onClick = { showFullPhoto = false },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

private fun copyPhotoToInternalStorage(context: Context, sourceUri: Uri): Uri? {
    return try {
        val photosDirectory = File(context.filesDir, "photos")
        if (!photosDirectory.exists() && !photosDirectory.mkdirs()) return null

        val mimeType = context.contentResolver.getType(sourceUri)
        val extension = when (mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/heic", "image/heif" -> "heic"
            else -> "jpg"
        }
        val destination = File(
            photosDirectory,
            "picked_${System.currentTimeMillis()}.$extension"
        )

        val input = context.contentResolver.openInputStream(sourceUri) ?: return null
        input.use { source ->
            destination.outputStream().use { output ->
                source.copyTo(output)
            }
        }

        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destination
        )
    } catch (_: Exception) {
        null
    }
}

private fun decodeThumbnail(
    context: Context,
    uri: Uri,
    maxDimension: Int = 900
): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        when (uri.scheme) {
            "file" -> BitmapFactory.decodeFile(uri.path, bounds)
            else -> context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (
            bounds.outWidth / sampleSize > maxDimension ||
            bounds.outHeight / sampleSize > maxDimension
        ) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }

        when (uri.scheme) {
            "file" -> BitmapFactory.decodeFile(uri.path, options)
            else -> context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        }
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun AnimatedStatusMark(isMatch: Boolean) {
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(isMatch) {
        visible = false
        delay(35)
        visible = true
    }

    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.25f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "statusMarkScale"
    )
    val rotation by animateFloatAsState(
        targetValue = if (visible) 0f else -22f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "statusMarkRotation"
    )

    Icon(
        imageVector = if (isMatch) Icons.Default.CheckCircle else Icons.Default.Cancel,
        contentDescription = stringResource(
            if (isMatch) R.string.product_status_match else R.string.product_status_mismatch
        ),
        tint = if (isMatch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        modifier = Modifier
            .padding(end = 5.dp)
            .size(22.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationZ = rotation
            }
    )
}
