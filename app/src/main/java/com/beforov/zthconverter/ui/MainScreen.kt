package com.beforov.zthconverter.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.beforov.zthconverter.BuildConfig
import com.beforov.zthconverter.logic.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun resolveAccentColor(context: Context, customHex: String): Int {
    val cleaned = customHex.trim().removePrefix("#")
    if (cleaned.matches(Regex("[0-9a-fA-F]{6}"))) {
        return android.graphics.Color.parseColor("#$cleaned")
    }
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        return try {
            val resourceId = context.resources.getIdentifier("system_accent1_500", "color", "android")
            if (resourceId != 0) context.getColor(resourceId) else android.graphics.Color.rgb(103, 80, 164)
        } catch (_: Exception) { android.graphics.Color.rgb(103, 80, 164) }
    }
    return android.graphics.Color.rgb(103, 80, 164)
}

enum class ExportFormat(val title: String, val extension: String) {
    APK("Android .apk", ".apk"),
    MTZ("HyperOS / MIUI .mtz", ".mtz"),
    ZTH("HiOS / XOS .zth", ".zth")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(initialUri: Uri? = null) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    var selectedExportFormat by remember { mutableStateOf(ExportFormat.APK) }

    var showAuthorDialog by remember { mutableStateOf(false) }
    var showMappingDialog by remember { mutableStateOf(false) }

    var selectedFileUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var packName by remember { mutableStateOf("Dark White") }
    var packageName by remember { mutableStateOf("com.beforov.iconpack.custom") }

    // Дополнительные параметры
    var selectedEffect by remember { mutableStateOf(IconEffect.ORIGINAL) }
    var iconScale by remember { mutableFloatStateOf(1.0f) }
    var accentHex by remember { mutableStateOf("") }
    var recolorMissingIcons by remember { mutableStateOf(true) }
    var enableAdaptiveMask by remember { mutableStateOf(false) }
    var customMappings by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    // Данные предпросмотра
    var extractedThemeData by remember { mutableStateOf<ExtractedThemeData?>(null) }
    var isAnalyzing by remember { mutableStateOf(false) }

    var isConverting by remember { mutableStateOf(false) }
    var progressInfo by remember { mutableStateOf(ConversionProgress("Готов к работе", 0f)) }
    var outputApk by remember { mutableStateOf<File?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Лаунчер для выбора папки / места сохранения файла (Storage Access Framework)
    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destinationUri: Uri? ->
        destinationUri?.let { dest ->
            val sourceFile = outputApk ?: return@let
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(dest)?.use { out ->
                            sourceFile.inputStream().use { input ->
                                input.copyTo(out)
                            }
                        }
                    }
                    Toast.makeText(context, "Файл успешно сохранён!", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Ошибка сохранения: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun processUri(uri: Uri) {
        selectedFileUri = uri
        val name = getFileName(context, uri) ?: "theme.zth"
        selectedFileName = name
        val clean = name.removeSuffix(".zth").removeSuffix(".mtz").removeSuffix(".apk").removeSuffix(".zip").trim()
        if (clean.isNotEmpty()) {
            packName = clean
            val pkgId = clean.lowercase().replace(Regex("[^a-z0-9]"), "").take(12)
            val randomSuffix = generateRandomPkgSuffix()
            packageName = "com.beforov.iconpack.${if (pkgId.isNotEmpty()) pkgId else "theme"}_$randomSuffix"
        }
        outputApk = null
        errorMessage = null
        customMappings = emptyMap()

        // Фоновый быстрый анализ темы для превью
        isAnalyzing = true
        scope.launch {
            try {
                val converter = ZthConverter(context)
                val data = converter.extractThemeData(uri)
                extractedThemeData = data
            } catch (e: Exception) {
                extractedThemeData = null
            } finally {
                isAnalyzing = false
            }
        }
    }

    LaunchedEffect(initialUri) {
        initialUri?.let { processUri(it) }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { processUri(it) }
    }

    if (showAuthorDialog) {
        AlertDialog(
            onDismissRequest = { showAuthorDialog = false },
            icon = {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        ":3",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            },
            title = {
                Text(
                    text = "MorphIcon :3",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "MorphIcon — универсальный конвертер тем и икон-паков между всеми форматами: APK, MTZ (HyperOS/MIUI) и ZTH (HiOS/XOS).\n\nMade by beforov :3",
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = {
                            uriHandler.openUri("https://t.me/adapter_beforov")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Telegram: @adapter_beforov")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAuthorDialog = false }) {
                    Text("Закрыть")
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }

    if (showMappingDialog && extractedThemeData != null) {
        val converter = remember { ZthConverter(context) }
        val slotGroups = remember { converter.loadAppSlotGroups() }

        ManualMappingDialog(
            slotGroups = slotGroups,
            themeIcons = extractedThemeData!!.iconFiles,
            currentMappings = customMappings,
            onSaveMappings = { newMap ->
                customMappings = newMap
            },
            onDismiss = { showMappingDialog = false }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "MorphIcon",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                        if (BuildConfig.IS_BETA_FOCUSED) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "BETA",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showAuthorDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "О приложении",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Карточка выбора файла
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(enabled = !isConverting) {
                        filePicker.launch("*/*")
                    },
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = if (selectedFileUri != null)
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    else
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(
                                if (selectedFileUri != null)
                                    MaterialTheme.colorScheme.primary
                                else
                                    MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (selectedFileUri != null) Icons.Rounded.Check else Icons.Rounded.Add,
                            contentDescription = null,
                            tint = if (selectedFileUri != null)
                                MaterialTheme.colorScheme.onPrimary
                            else
                                MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = selectedFileName ?: "Выберите файл темы или икон-пака",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (selectedFileUri != null) "Нажмите, чтобы выбрать другой" else "Поддерживаются .zth, .mtz, .apk, .zip",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Выбор формата экспорта (скрыт в Beta-версии, где фокус только на APK)
            if (!BuildConfig.IS_BETA_FOCUSED) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "Формат экспорта",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExportFormat.values().forEach { format ->
                                FilterChip(
                                    selected = selectedExportFormat == format,
                                    onClick = { selectedExportFormat = format },
                                    label = { Text(format.title, fontSize = 12.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Карточка превью иконок и кнопка ручной настройки
            if (extractedThemeData != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Найдено иконок: ${extractedThemeData!!.iconFiles.size}",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Button(
                                onClick = { showMappingDialog = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (customMappings.isNotEmpty()) "Настроено: ${customMappings.size}" else "Настроить вручную",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        val sampleIcons = remember(extractedThemeData) {
                            extractedThemeData!!.iconFiles.entries.take(16).toList()
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(sampleIcons, key = { it.key }) { (name, bytes) ->
                                val bmp = remember(bytes) {
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                }
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = name,
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Настройки пакета (при конвертации в APK)
            if (selectedExportFormat == ExportFormat.APK) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            "Параметры икон-пака",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.primary
                        )

                        OutlinedTextField(
                            value = packName,
                            onValueChange = { packName = it },
                            label = { Text("Название набора") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isConverting,
                            shape = RoundedCornerShape(14.dp)
                        )

                        OutlinedTextField(
                            value = packageName,
                            onValueChange = { packageName = it },
                            label = { Text("Имя пакета (Package ID)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isConverting,
                            shape = RoundedCornerShape(14.dp),
                            trailingIcon = {
                                IconButton(onClick = {
                                    val clean = packName.lowercase().replace(Regex("[^a-z0-9]"), "").take(12)
                                    val randomSuffix = generateRandomPkgSuffix()
                                    packageName = "com.beforov.iconpack.${if (clean.isNotEmpty()) clean else "theme"}_$randomSuffix"
                                }) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Новый ID пакета")
                                }
                            }
                        )

                        // Эффекты и фильтры иконок
                        Text(
                            "Эффект иконок",
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedEffect == IconEffect.ORIGINAL,
                                onClick = { selectedEffect = IconEffect.ORIGINAL },
                                label = { Text("Оригинал", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = selectedEffect == IconEffect.MONOCHROME,
                                onClick = { selectedEffect = IconEffect.MONOCHROME },
                                label = { Text("Ч/Б", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = selectedEffect == IconEffect.INVERT,
                                onClick = { selectedEffect = IconEffect.INVERT },
                                label = { Text("Инверсия", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = selectedEffect == IconEffect.TINT_ACCENT,
                                onClick = { selectedEffect = IconEffect.TINT_ACCENT },
                                label = { Text("Акцент", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Масштаб содержимого иконок до упаковки в APK.
                        Text("Размер исходных иконок", fontWeight = FontWeight.Medium, fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Slider(
                                value = iconScale,
                                onValueChange = { iconScale = it },
                                valueRange = 0.75f..1.60f,
                                modifier = Modifier.weight(1f),
                                enabled = !isConverting
                            )
                            Text("${(iconScale * 100).toInt()}%", modifier = Modifier.width(54.dp),
                                textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold)
                        }
                        Text("Масштабируется содержимое внутри исходного холста; размер PNG не меняется.",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Окрашивать недостающие иконки", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text("Автоматически добавляет и тонирует иконки установленных приложений, которых нет в теме (пока есть свободные слоты).",
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = recolorMissingIcons, onCheckedChange = { recolorMissingIcons = it }, enabled = !isConverting)
                        }

                        if (selectedEffect == IconEffect.TINT_ACCENT || recolorMissingIcons) {
                            OutlinedTextField(
                                value = accentHex,
                                onValueChange = { value -> accentHex = value.filter { it.isLetterOrDigit() || it == '#' }.take(7) },
                                label = { Text("Акцент HEX (пусто — системный)") },
                                placeholder = { Text("#6750A4") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !isConverting
                            )
                            Text("При пустом поле используется системный цвет Android 12+.",
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        // Тумблер адаптивной маски
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { enableAdaptiveMask = !enableAdaptiveMask }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Адаптивная маска темы",
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp
                                )
                                Text(
                                    "Стилизует недостающие иконки под форму темы",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = enableAdaptiveMask,
                                onCheckedChange = { enableAdaptiveMask = it }
                            )
                        }
                    }
                }
            }

            // Название для MTZ / ZTH
            if (selectedExportFormat != ExportFormat.APK) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "Параметры темы",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = packName,
                            onValueChange = { packName = it },
                            label = { Text("Название темы") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isConverting,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }
            }

            // Сообщение об ошибке
            if (errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage ?: "",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp),
                        fontSize = 14.sp
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Прогресс конвертации
            if (isConverting) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { progressInfo.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape),
                    )
                    Text(
                        progressInfo.stage,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Кнопки установки, сохранения и отправки
            AnimatedVisibility(
                visible = outputApk != null && !isConverting,
                enter = fadeIn() + expandVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                outputApk?.let { file ->
                                    saveFileLauncher.launch(file.name)
                                }
                            },
                            modifier = Modifier.weight(1f).height(54.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Сохранить")
                        }

                        FilledTonalButton(
                            onClick = {
                                outputApk?.let { shareFile(context, it) }
                            },
                            modifier = Modifier.weight(1f).height(54.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Поделиться")
                        }
                    }

                    if (outputApk?.name?.endsWith(".apk", ignoreCase = true) == true) {
                        Button(
                            onClick = {
                                outputApk?.let { installApk(context, it) }
                            },
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Установить на телефон")
                        }
                    }
                }
            }

            // Копирайт
            Text(
                text = "made by beforov :3",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        uriHandler.openUri("https://t.me/adapter_beforov")
                    }
                    .padding(vertical = 4.dp, horizontal = 8.dp)
            )

            // Запуск конвертации
            Button(
                onClick = {
                    val uri = selectedFileUri ?: return@Button
                    isConverting = true
                    errorMessage = null
                    outputApk = null

                    scope.launch {
                        try {
                            when (selectedExportFormat) {
                                ExportFormat.APK -> {
                                    val converter = ZthConverter(context)
                                    val config = ConversionConfig(
                                        packName = packName.trim().ifEmpty { "MyIconPack" },
                                        packageName = packageName.trim().ifEmpty { "com.beforov.iconpack" },
                                        author = "beforov (github.com/beforov1337)",
                                        effect = selectedEffect,
                                        accentColor = resolveAccentColor(context, accentHex),
                                        iconScale = iconScale,
                                        recolorMissingIcons = recolorMissingIcons,
                                        enableAdaptiveMask = enableAdaptiveMask,
                                        customMappings = customMappings
                                    )
                                    val apk = converter.convert(uri, config) { p ->
                                        progressInfo = p
                                    }
                                    outputApk = apk
                                    Toast.makeText(context, "Icon Pack успешно создан!", Toast.LENGTH_SHORT).show()
                                }
                                ExportFormat.MTZ -> {
                                    val universalConverter = UniversalThemeConverter(context)
                                    val mtz = universalConverter.convertToMtz(
                                        sourceUri = uri,
                                        themeTitle = packName.trim().ifEmpty { "ConvertedTheme" },
                                        author = "beforov"
                                    ) { p ->
                                        progressInfo = p
                                    }
                                    outputApk = mtz
                                    Toast.makeText(context, "Тема HyperOS/MIUI (.mtz) успешно создана!", Toast.LENGTH_SHORT).show()
                                }
                                ExportFormat.ZTH -> {
                                    val universalConverter = UniversalThemeConverter(context)
                                    val zth = universalConverter.convertToZth(
                                        sourceUri = uri,
                                        themeTitle = packName.trim().ifEmpty { "ConvertedTheme" },
                                        author = "beforov"
                                    ) { p ->
                                        progressInfo = p
                                    }
                                    outputApk = zth
                                    Toast.makeText(context, "Тема HiOS/XOS (.zth) успешно создана!", Toast.LENGTH_SHORT).show()
                                }
                            }
                        } catch (e: Exception) {
                            errorMessage = "Ошибка конвертации: ${e.localizedMessage ?: e.message}"
                        } finally {
                            isConverting = false
                        }
                    }
                },
                enabled = selectedFileUri != null && !isConverting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text(
                    if (isConverting) "Конвертация..." else "Сконвертировать в ${selectedExportFormat.extension}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun generateRandomPkgSuffix(): String {
    val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
    return (1..6).map { chars.random() }.joinToString("")
}

private fun getFileName(context: Context, uri: Uri): String? {
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && cursor.moveToFirst()) {
                return cursor.getString(nameIndex)
            }
        }
    }
    return uri.path?.substringAfterLast('/')
}

private fun installApk(context: Context, apkFile: File) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Ошибка запуска установки: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private fun shareFile(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mimeType = when {
            file.name.endsWith(".apk", ignoreCase = true) -> "application/vnd.android.package-archive"
            file.name.endsWith(".mtz", ignoreCase = true) -> "application/zip"
            file.name.endsWith(".zth", ignoreCase = true) -> "application/zip"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Поделиться файлом (${file.name})"))
    } catch (e: Exception) {
        Toast.makeText(context, "Ошибка отправки: ${e.message}", Toast.LENGTH_LONG).show()
    }
}
