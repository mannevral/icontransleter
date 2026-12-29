package com.beforov.zthconverter.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.beforov.zthconverter.logic.ZthConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val appName: String,
    val packageName: String,
    val activityName: String,
    val appIcon: Bitmap?,
    val assignedThemeIcon: String?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualMappingDialog(
    slotGroups: List<ZthConverter.AppSlotGroup>,
    themeIcons: Map<String, ByteArray>,
    currentMappings: Map<String, String>,
    onSaveMappings: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val mappings = remember { mutableStateMapOf<String, String>().apply { putAll(currentMappings) } }

    var installedApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var isLoadingApps by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var activeTargetForPicker by remember { mutableStateOf<InstalledAppItem?>(null) }
    var showOnlyUnassigned by remember { mutableStateOf(false) }

    // Загрузка реальных установленных приложений на устройстве
    LaunchedEffect(Unit) {
        val apps = withContext(Dispatchers.IO) {
            loadInstalledLauncherApps(context)
        }
        installedApps = apps
        isLoadingApps = false
    }

    // Сопоставляем установленные приложения с иконками темы
    val displayList = remember(installedApps, mappings, searchQuery, showOnlyUnassigned, themeIcons) {
        val q = searchQuery.trim().lowercase()

        installedApps.mapNotNull { app ->
            // Определяем назначенную иконку темы:
            // 1) Ручной выбор пользователя по packageName
            // 2) Ручной выбор по названию приложения или слоту
            // 3) Автоматическое сопоставление по имени пакета или алиасу
            val assigned = mappings[app.packageName]
                ?: findAutoMatchedThemeIcon(app.packageName, app.appName, slotGroups, themeIcons)

            if (showOnlyUnassigned && assigned != null) {
                return@mapNotNull null
            }

            val matchesSearch = q.isEmpty() ||
                    app.appName.lowercase().contains(q) ||
                    app.packageName.lowercase().contains(q) ||
                    (assigned != null && assigned.lowercase().contains(q))

            if (!matchesSearch) return@mapNotNull null

            app.copy(assignedThemeIcon = assigned)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Заголовок диалога
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Настройка иконок приложений",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                        Text(
                            text = "Выберите иконку темы для любого приложения на телефоне",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                    }
                }

                // Строка поиска
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Поиск приложения (VK, Telegram, RuStore, Сбер...)") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Фильтры
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !showOnlyUnassigned,
                        onClick = { showOnlyUnassigned = false },
                        label = { Text("Все приложения (${installedApps.size})", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = showOnlyUnassigned,
                        onClick = { showOnlyUnassigned = true },
                        label = { Text("Только без иконки", fontSize = 12.sp) }
                    )
                }

                if (isLoadingApps) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(strokeWidth = 3.dp)
                    }
                } else {
                    // Список установленных приложений
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(displayList, key = { it.packageName }) { appItem ->
                            val isUserAssigned = mappings.containsKey(appItem.packageName)
                            val themeIconBytes = appItem.assignedThemeIcon?.let { iconName ->
                                themeIcons[iconName] ?: themeIcons[iconName.lowercase().replace('.', '_').trim('_')]
                            }
                            val themeBitmap = remember(themeIconBytes) {
                                themeIconBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                            }

                            ElevatedCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        activeTargetForPicker = appItem
                                    },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.elevatedCardColors(
                                    containerColor = if (isUserAssigned)
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                    else
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    // 1. Иконка темы (или знак вопроса)
                                    if (themeBitmap != null) {
                                        Image(
                                            bitmap = themeBitmap.asImageBitmap(),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.outlineVariant,
                                                    RoundedCornerShape(12.dp)
                                                )
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                "?",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 20.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    // 2. Название и пакет
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = appItem.appName,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = appItem.packageName,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (appItem.assignedThemeIcon != null) {
                                                if (isUserAssigned) "Выбрано: ${appItem.assignedThemeIcon}" else "Авто: ${appItem.assignedThemeIcon}"
                                            } else {
                                                "Не назначено (нажмите для выбора)"
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = if (isUserAssigned) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isUserAssigned)
                                                MaterialTheme.colorScheme.primary
                                            else if (appItem.assignedThemeIcon != null)
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            else
                                                MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // 3. Текущая системная иконка приложения на телефоне (маленькая превью)
                                    if (appItem.appIcon != null) {
                                        Image(
                                            bitmap = appItem.appIcon.asImageBitmap(),
                                            contentDescription = "Системная иконка",
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                        )
                                    }

                                    FilledTonalIconButton(
                                        onClick = { activeTargetForPicker = appItem },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Выбрать иконку",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Кнопки действий
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { mappings.clear() },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("Сбросить")
                    }

                    Button(
                        onClick = {
                            onSaveMappings(mappings.toMap())
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.5f)
                            .height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (mappings.isNotEmpty()) "Сохранить (${mappings.size})" else "Применить",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    // Диалог выбора кастомной иконки из архива темы
    if (activeTargetForPicker != null) {
        val targetApp = activeTargetForPicker!!
        var pickerSearchQuery by remember { mutableStateOf("") }

        val iconList = remember(themeIcons, pickerSearchQuery) {
            val q = pickerSearchQuery.trim().lowercase()
            themeIcons.entries.filter { (name, _) ->
                val lower = name.lowercase().trim()
                val isExcluded = lower.startsWith("folder_bg") ||
                        lower.startsWith("icon_folder") ||
                        lower.startsWith("icon_pattern") ||
                        lower.startsWith("icon_mask") ||
                        lower.startsWith("icon_bg") ||
                        lower.startsWith("manifest") ||
                        lower.startsWith("hour") ||
                        lower.startsWith("minute") ||
                        lower.startsWith("second")
                !isExcluded && (q.isEmpty() || lower.contains(q))
            }.toList()
        }

        Dialog(
            onDismissRequest = { activeTargetForPicker = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .fillMaxHeight(0.90f),
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Выберите иконку",
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                            Text(
                                text = "Для: ${targetApp.appName} (${targetApp.packageName})",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { activeTargetForPicker = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }

                    // Поиск среди картинок темы
                    OutlinedTextField(
                        value = pickerSearchQuery,
                        onValueChange = { pickerSearchQuery = it },
                        placeholder = { Text("Поиск иконки по имени файла...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (pickerSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { pickerSearchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = null)
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Доступно иконок: ${iconList.size}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Сетка иконок темы
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 74.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(iconList, key = { it.key }) { (name, bytes) ->
                            val bmp = remember(bytes) {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }
                            val isSelected = mappings[targetApp.packageName] == name

                            ElevatedCard(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        mappings[targetApp.packageName] = name
                                        activeTargetForPicker = null
                                    },
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.elevatedCardColors(
                                    containerColor = if (isSelected)
                                        MaterialTheme.colorScheme.primaryContainer
                                    else
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = name,
                                            modifier = Modifier.size(46.dp)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(46.dp)
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("?", fontSize = 16.sp)
                                        }
                                    }
                                    Text(
                                        text = name,
                                        fontSize = 10.sp,
                                        maxLines = 2,
                                        textAlign = TextAlign.Center,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Читает установленные на телефоне приложения с лаунчер-активностями.
 */
private fun loadInstalledLauncherApps(context: Context): List<InstalledAppItem> {
    val pm = context.packageManager
    val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
    }

    val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
    val appMap = mutableMapOf<String, InstalledAppItem>()

    for (info in resolveInfos) {
        val actInfo = info.activityInfo ?: continue
        val pkg = actInfo.packageName ?: continue
        if (appMap.containsKey(pkg)) continue

        val label = try {
            info.loadLabel(pm)?.toString() ?: pkg
        } catch (e: Exception) {
            pkg
        }

        val iconBmp = try {
            drawableToBitmap(info.loadIcon(pm))
        } catch (e: Exception) {
            null
        }

        appMap[pkg] = InstalledAppItem(
            appName = label,
            packageName = pkg,
            activityName = actInfo.name ?: "",
            appIcon = iconBmp,
            assignedThemeIcon = null
        )
    }

    return appMap.values.sortedBy { it.appName.lowercase() }
}

/**
 * Ищет точное авто-сопоставление для приложения по имени пакета, шорткату или алиасу.
 */
private fun findAutoMatchedThemeIcon(
    pkg: String,
    appName: String,
    slotGroups: List<ZthConverter.AppSlotGroup>,
    themeIcons: Map<String, ByteArray>
): String? {
    val cleanPkg = pkg.lowercase().replace('.', '_').trim('_')
    val rawPkg = pkg.lowercase().trim()

    // 1. Прямое точное совпадение по имени пакета в теме
    if (themeIcons.containsKey(pkg)) return pkg
    if (themeIcons.containsKey(rawPkg)) return rawPkg
    if (themeIcons.containsKey(cleanPkg)) return cleanPkg

    // 2. Точное совпадение через слоты и алиасы
    for (group in slotGroups) {
        val matchesGroup = group.aliases.any { alias ->
            val cleanAlias = alias.lowercase().replace('.', '_').trim('_')
            cleanAlias == cleanPkg || alias.equals(pkg, ignoreCase = true)
        }
        if (matchesGroup) {
            for (alias in group.aliases) {
                val cleanAlias = alias.lowercase().replace('.', '_').trim('_')
                if (themeIcons.containsKey(cleanAlias)) return cleanAlias
                if (themeIcons.containsKey(alias)) return alias
            }
            if (themeIcons.containsKey(group.slot)) return group.slot
        }
    }

    // 3. Умное сопоставление для YouTube и популярных сервисов:
    // Если ищется YouTube, проверяем revanced/vanced версии
    if (pkg == "com.google.android.youtube") {
        val ytCandidates = listOf(
            "app.revanced.android.youtube",
            "app_revanced_android_youtube",
            "app.revanced.android.youtube.revanced_original_1",
            "com.google.android.youtube.HomeActivity",
            "youtube"
        )
        for (cand in ytCandidates) {
            if (themeIcons.containsKey(cand)) return cand
        }
    }

    // 4. Совпадение по точному названию приложения (например, "Chrome", "Camera", "Calculator")
    val cleanTitle = appName.lowercase().replace(Regex("[^a-z0-9]"), "")
    if (cleanTitle.isNotEmpty() && cleanTitle.length > 2) {
        for (k in themeIcons.keys) {
            val kClean = k.lowercase().replace(Regex("[^a-z0-9]"), "")
            if (kClean == cleanTitle) {
                return k
            }
        }
    }

    return null
}

private fun drawableToBitmap(drawable: Drawable?): Bitmap? {
    if (drawable == null) return null
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return drawable.bitmap
    }
    val w = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 96
    val h = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 96
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, w, h)
    drawable.draw(canvas)
    return bitmap
}
