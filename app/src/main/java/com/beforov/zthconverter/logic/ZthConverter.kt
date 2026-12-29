package com.beforov.zthconverter.logic

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream



data class ConversionConfig(
    val packName: String,
    val packageName: String,
    val author: String = "beforov (github.com/beforov1337)",
    val version: String = "1.0",
    val effect: IconEffect = IconEffect.ORIGINAL,
    val accentColor: Int = android.graphics.Color.rgb(103, 80, 164),
    val iconScale: Float = 1.0f,
    val recolorMissingIcons: Boolean = true,
    val enableAdaptiveMask: Boolean = false,
    val customMappings: Map<String, String> = emptyMap() // componentName or slot -> iconFileName
)

data class ConversionProgress(
    val stage: String,
    val progress: Float
)

data class ExtractedThemeData(
    val iconFiles: Map<String, ByteArray>,
    val representativeIconBytes: ByteArray?,
    val maskOrPatternBytes: ByteArray?,
    val backgroundBytes: ByteArray?
)

data class SafeSlotMapping(
    val drwName: String,
    val resPath: String,
    val compStrIndex: Int,
    val origComp: String
)

class ZthConverter(private val context: Context) {

    suspend fun extractThemeData(zthUri: Uri): ExtractedThemeData = withContext(Dispatchers.IO) {
        val cacheZth = File(context.cacheDir, "temp_peek.zth")
        context.contentResolver.openInputStream(zthUri)?.use { input ->
            cacheZth.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: throw IOException("Не удалось открыть файл темы")

        val iconFiles = mutableMapOf<String, ByteArray>()
        var representativeIconBytes: ByteArray? = null
        var maskOrPatternBytes: ByteArray? = null
        var backgroundBytes: ByteArray? = null

        try {
            ZipFile(cacheZth).use { zth ->
                val entries = zth.entries()
                var hasMtzIcons = false
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val isMtzIconsEntry = entry.name == "icons" || entry.name.endsWith("/icons")
                    if (isMtzIconsEntry) {
                        hasMtzIcons = true
                        val data = zth.getInputStream(entry).readBytes()
                        if (data.size >= 4 && data[0] == 0x50.toByte() && data[1] == 0x4B.toByte()) {
                            try {
                                ZipInputStream(ByteArrayInputStream(data)).use { subZis ->
                                    var subEntry = subZis.nextEntry
                                    while (subEntry != null) {
                                        if (!subEntry.isDirectory) {
                                            val subBytes = subZis.readBytes()
                                            val isSubPng = subBytes.size > 4 && subBytes[0] == 0x89.toByte() && subBytes[1] == 'P'.code.toByte()
                                            val isSubWebp = subBytes.size > 4 && subBytes[0] == 'R'.code.toByte() && subBytes[1] == 'I'.code.toByte()
                                            val subName = subEntry.name.substringAfterLast('/')
                                            val raw = subName.removeSuffix(".png").removeSuffix(".webp")
                                            val drw = raw.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_')
                                            val rawLower = raw.lowercase().trim()

                                            if (rawLower.startsWith("folder_bg") || rawLower.startsWith("icon_folder")) {
                                                // Текстуры папок
                                                if (maskOrPatternBytes == null) maskOrPatternBytes = subBytes
                                            } else if (drw in listOf("icon_pattern", "icon_mask", "icon_mask_small")) {
                                                maskOrPatternBytes = subBytes
                                            } else if (drw in listOf("icon_bg", "bg", "background")) {
                                                backgroundBytes = subBytes
                                            } else if (isSubPng || isSubWebp || subName.endsWith(".png", ignoreCase = true) || subName.endsWith(".webp", ignoreCase = true)) {
                                                if (!rawLower.startsWith("manifest") && !rawLower.startsWith("hour") && !rawLower.startsWith("minute") && !rawLower.startsWith("second")) {
                                                    if (raw.isNotEmpty()) {
                                                        iconFiles[raw] = subBytes
                                                    }
                                                    if (drw.isNotEmpty() && drw != raw) {
                                                        iconFiles[drw] = subBytes
                                                    }
                                                    if (rawLower.isNotEmpty() && rawLower != raw && rawLower != drw) {
                                                        iconFiles[rawLower] = subBytes
                                                    }
                                                    if (representativeIconBytes == null) {
                                                        representativeIconBytes = subBytes
                                                    }
                                                }
                                            }
                                        }
                                        subEntry = subZis.nextEntry
                                    }
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                }

                // 2. Если это не MTZ с архивом icons (например, ZTH или распакованная тема),
                // читаем иконки напрямую из папок icons/ или корня ZTH
                if (!hasMtzIcons) {
                    val zthEntries = zth.entries()
                    while (zthEntries.hasMoreElements()) {
                        val entry = zthEntries.nextElement()
                        val entryPath = entry.name.replace('\\', '/')

                        // Игнорируем бутанимации, обои, шрифты и системные ресурсы
                        if (entryPath.startsWith("boots/") || entryPath.startsWith("wallpaper/") ||
                            entryPath.startsWith("fonts/") || entryPath.startsWith("preview/") ||
                            entryPath.startsWith("META-INF/")
                        ) {
                            continue
                        }

                        val isPng = entryPath.endsWith(".png", ignoreCase = true)
                        val isWebp = entryPath.endsWith(".webp", ignoreCase = true)
                        if (isPng || isWebp) {
                            val fileName = entryPath.substringAfterLast('/')
                            val rawName = fileName.removeSuffix(".png").removeSuffix(".webp")
                            val bytes = zth.getInputStream(entry).readBytes()
                            val drawableName = rawName.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_')
                            val rawLower = rawName.lowercase().trim()

                            if (rawLower.startsWith("folder_bg") || rawLower.startsWith("icon_folder")) {
                                if (maskOrPatternBytes == null) maskOrPatternBytes = bytes
                            } else if (drawableName in listOf("icon_bg", "freezer_bg", "bg", "background")) {
                                backgroundBytes = bytes
                            } else if (drawableName in listOf("icon_mask", "icon_pattern", "mask")) {
                                maskOrPatternBytes = bytes
                            } else if (rawName.isNotEmpty()) {
                                iconFiles[rawName] = bytes
                                if (drawableName.isNotEmpty() && drawableName != rawName) {
                                    iconFiles[drawableName] = bytes
                                }
                                if (representativeIconBytes == null || rawName.equals("Theme", ignoreCase = true)) {
                                    representativeIconBytes = bytes
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            cacheZth.delete()
        }

        ExtractedThemeData(
            iconFiles = iconFiles,
            representativeIconBytes = representativeIconBytes,
            maskOrPatternBytes = maskOrPatternBytes,
            backgroundBytes = backgroundBytes
        )
    }

    suspend fun convert(
        zthUri: Uri,
        config: ConversionConfig,
        onProgress: (ConversionProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        onProgress(ConversionProgress("Чтение архива темы...", 0.1f))

        val cacheZth = File(context.cacheDir, "temp_input.zth")
        context.contentResolver.openInputStream(zthUri)?.use { input ->
            cacheZth.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: throw IOException("Не удалось открыть файл темы")

        onProgress(ConversionProgress("Анализ иконок темы...", 0.25f))

        val templateDrawables = loadTemplateDrawables()
        val appSlotGroups = loadAppSlotGroups()

        val extracted = extractThemeData(zthUri)
        val iconFiles = extracted.iconFiles.toMutableMap()
        val representativeIconBytes = extracted.representativeIconBytes

        if (iconFiles.isEmpty()) {
            throw IOException("В архиве темы (.zth / .mtz) не найдено иконок приложений.")
        }

        val resPathOverrides = mutableMapOf<String, ByteArray>()
        val generatedFallbackPaths = mutableSetOf<String>()
        val usedSlots = mutableSetOf<String>()
        val usedSourceKeys = mutableSetOf<String>()

        val safeSlots = loadSafeSlots()
        val pkgComponentsCache = loadPackageComponentsCache()
        val baseIlStrings = loadBaseIlStrings().toMutableList()
        val restDataBytes = loadRestDataBytes()
        val dynamicAppFilterEntries = mutableListOf<String>()
        val availableSafeSlots = safeSlots.toMutableList()

        // 1. Применяем ручные назначения из диалога пользователя (customMappings)
        // Поддерживает как сопоставление по слоту ("camera" -> "my_cam"),
        // так и сопоставление по имени установленного пакета ("com.vkontakte.android" -> "vk")
        for ((targetKey, customIconName) in config.customMappings) {
            val iconBytes = iconFiles[customIconName]
                ?: iconFiles[customIconName.lowercase().replace('.', '_').trim('_')]
                ?: continue

            // Вариант A: targetKey является существующим слотом шаблона (например, "camera", "phone")
            if (templateDrawables.containsKey(targetKey)) {
                val resPath = templateDrawables[targetKey]!!
                resPathOverrides[resPath] = iconBytes
                usedSlots.add(targetKey)
                usedSourceKeys.add(customIconName)
                availableSafeSlots.removeAll { it.drwName == targetKey }
                continue
            }

            // Вариант B: targetKey является именем пакета (например, "ru.vk.store", "com.vkontakte.android")
            // Находим слот через group aliases или выделяем динамический safe slot
            val matchedGroup = appSlotGroups.firstOrNull { group ->
                group.aliases.any { alias ->
                    val cleanAlias = alias.lowercase().replace('.', '_').trim('_')
                    val cleanTarget = targetKey.lowercase().replace('.', '_').trim('_')
                    cleanAlias == cleanTarget || alias.equals(targetKey, ignoreCase = true)
                }
            }

            if (matchedGroup != null && templateDrawables.containsKey(matchedGroup.slot)) {
                val resPath = templateDrawables[matchedGroup.slot]!!
                resPathOverrides[resPath] = iconBytes
                usedSlots.add(matchedGroup.slot)
                usedSourceKeys.add(customIconName)
                availableSafeSlots.removeAll { it.drwName == matchedGroup.slot }
            } else if (availableSafeSlots.isNotEmpty()) {
                val slot = availableSafeSlots.removeAt(0)
                usedSlots.add(slot.drwName)
                usedSourceKeys.add(customIconName)
                resPathOverrides[slot.resPath] = iconBytes

                var compStr = pkgComponentsCache[targetKey] ?: "$targetKey/$targetKey.MainActivity"
                val compEntry = "ComponentInfo{$compStr}"
                dynamicAppFilterEntries.add("    <item component=\"$compEntry\" drawable=\"${slot.drwName}\" />")

                if (slot.compStrIndex in baseIlStrings.indices) {
                    baseIlStrings[slot.compStrIndex] = compEntry
                }
            }
        }

        // 2. Распределение оставшихся иконок по слотам шаблона через app_slots_config
        for (group in appSlotGroups) {
            val resPath = templateDrawables[group.slot] ?: continue
            if (usedSlots.contains(group.slot) || resPathOverrides.containsKey(resPath)) continue

            for (alias in group.aliases) {
                val cleanAlias = alias.lowercase().replace('.', '_').trim('_')
                val rawAlias = alias.lowercase().trim()
                var matchedKey: String? = null
                for (key in iconFiles.keys) {
                    if (usedSourceKeys.contains(key)) continue
                    val kClean = key.lowercase().replace('.', '_').trim('_')
                    val kRaw = key.lowercase().trim()
                    if (kClean == cleanAlias || kRaw == rawAlias) {
                        matchedKey = key
                        break
                    }
                }
                if (matchedKey != null) {
                    resPathOverrides[resPath] = iconFiles[matchedKey]!!
                    usedSlots.add(group.slot)
                    usedSourceKeys.add(matchedKey)
                    availableSafeSlots.removeAll { it.drwName == group.slot }
                    break
                }
            }
        }

        // 3. Прямое сопоставление по имени слота (documents, phone, camera, etc.)
        for ((sourceKey, bytes) in iconFiles) {
            if (usedSourceKeys.contains(sourceKey)) continue
            val kClean = sourceKey.lowercase().replace('.', '_').trim('_')
            val kRaw = sourceKey.lowercase().trim()

            var slot: String? = null
            if (templateDrawables.containsKey(kRaw) && templateDrawables[kRaw]?.endsWith(".png") == true && !usedSlots.contains(kRaw)) {
                slot = kRaw
            } else if (templateDrawables.containsKey(kClean) && templateDrawables[kClean]?.endsWith(".png") == true && !usedSlots.contains(kClean)) {
                slot = kClean
            }

            if (slot != null) {
                val resPath = templateDrawables[slot]
                if (resPath != null) {
                    resPathOverrides[resPath] = bytes
                    usedSlots.add(slot)
                    usedSourceKeys.add(sourceKey)
                    availableSafeSlots.removeAll { it.drwName == slot }
                }
            }
        }

        // 4. ДИНАМИЧЕСКОЕ РАСПРЕДЕЛЕНИЕ:
        // Все остальные иконки темы (ВК, Озон, Wildberries, Yandex Music, игры и т.д.)
        // автоматически назначаем на свободные безопасные слоты шаблона и инжектим в appfilter.xml и Il.xml!
        val coreSlotNames = appSlotGroups.map { it.slot }.toSet()
        // Сначала используем свободные слоты, НЕ являющиеся основными слотами (чтобы не перетереть видео/маркет/звонки)
        val pureSafeSlots = availableSafeSlots.filter { !coreSlotNames.contains(it.drwName) }.toMutableList()
        // Затем, если чистые закончились, берем оставшиеся неиспользованные вспомогательные слоты
        val fallbackSafeSlots = availableSafeSlots.filter { coreSlotNames.contains(it.drwName) }.toMutableList()
        val prioritizedSafeSlots = (pureSafeSlots + fallbackSafeSlots).toMutableList()

        val remainingIcons = iconFiles.filterKeys { !usedSourceKeys.contains(it) }

        for ((iconKey, bytes) in remainingIcons) {
            if (prioritizedSafeSlots.isEmpty()) break
            val slot = prioritizedSafeSlots.removeAt(0)
            usedSlots.add(slot.drwName)
            usedSourceKeys.add(iconKey)
            resPathOverrides[slot.resPath] = bytes

            // Разрешаем ComponentInfo{pkg/activity}
            var compStr = pkgComponentsCache[iconKey]
            if (compStr == null) {
                val parts = iconKey.split('.')
                compStr = if (parts.size >= 2 && parts.last().isNotEmpty() && parts.last()[0].isUpperCase()) {
                    val pkg = parts.dropLast(1).joinToString(".")
                    "$pkg/$iconKey"
                } else {
                    "$iconKey/$iconKey.MainActivity"
                }
            }

            val compEntry = "ComponentInfo{$compStr}"
            dynamicAppFilterEntries.add("    <item component=\"$compEntry\" drawable=\"${slot.drwName}\" />")

            if (slot.compStrIndex in baseIlStrings.indices) {
                baseIlStrings[slot.compStrIndex] = compEntry
            }
        }

        // Заполняем оставшиеся безопасные слоты иконками установленных приложений,
        // для которых в исходной теме вообще не было значка. Это и есть fallback-
        // слой: далее он проходит через тот же акцентный фильтр и масштабирование.
        try {
            val launcherIntent = android.content.Intent(android.content.Intent.ACTION_MAIN, null).apply {
                addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            }
            val installedLaunchers = context.packageManager.queryIntentActivities(launcherIntent, 0)
            val alreadyMappedPackages = mutableSetOf<String>()
            for (group in appSlotGroups) {
                if (usedSlots.contains(group.slot)) {
                    group.aliases.forEach { alreadyMappedPackages.add(it.lowercase().replace('_', '.')) }
                }
            }
            for (entry in dynamicAppFilterEntries) {
                Regex("ComponentInfo\\{([^/}]+)").find(entry)?.groupValues?.getOrNull(1)?.let {
                    alreadyMappedPackages.add(it.lowercase())
                }
            }

            for (resolveInfo in installedLaunchers) {
                if (prioritizedSafeSlots.isEmpty()) break
                val activity = resolveInfo.activityInfo ?: continue
                val packageName = activity.packageName ?: continue
                if (packageName == context.packageName || packageName.lowercase() in alreadyMappedPackages) continue

                val pkgKey = packageName.lowercase().replace('.', '_')
                val sourceExists = iconFiles.keys.any { key ->
                    key.equals(packageName, true) || key.equals(pkgKey, true) ||
                        key.equals(resolveInfo.loadLabel(context.packageManager).toString(), true)
                }
                if (sourceExists) continue

                val slot = prioritizedSafeSlots.removeAt(0)
                val drawable = try { resolveInfo.loadIcon(context.packageManager) } catch (_: Exception) { null } ?: continue
                val size = 240
                val fallbackBitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(fallbackBitmap)
                drawable.setBounds(0, 0, size, size)
                drawable.draw(canvas)
                val stream = java.io.ByteArrayOutputStream()
                fallbackBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
                resPathOverrides[slot.resPath] = stream.toByteArray()
                generatedFallbackPaths.add(slot.resPath)

                val component = "ComponentInfo{$packageName/${activity.name}}"
                dynamicAppFilterEntries.add("    <item component=\"$component\" drawable=\"${slot.drwName}\" />")
                if (slot.compStrIndex in baseIlStrings.indices) baseIlStrings[slot.compStrIndex] = component
                alreadyMappedPackages.add(packageName.lowercase())
            }
        } catch (_: Exception) {
            // Сбой получения иконок одного устройства не должен ломать конвертацию темы.
        }

        // Обрабатываем ВСЕ фактически назначенные иконки, включая автоматически
        // распределённые по свободным слотам. Масштаб работает независимо от фильтра.
        if (config.effect != IconEffect.ORIGINAL ||
            (config.recolorMissingIcons && generatedFallbackPaths.isNotEmpty()) ||
            config.iconScale !in 0.995f..1.005f) {
            onProgress(ConversionProgress("Тонирование и масштабирование иконок...", 0.40f))
            for ((path, bytes) in resPathOverrides.toList()) {
                val effectForIcon = if (config.recolorMissingIcons && path in generatedFallbackPaths) {
                    IconEffect.TINT_ACCENT
                } else config.effect
                val tinted = IconProcessor.applyEffect(bytes, effectForIcon, config.accentColor)
                resPathOverrides[path] = IconProcessor.scaleIconContent(tinted, config.iconScale)
            }
        }

        val launcherWebpBytes = representativeIconBytes?.let { convertToWebp(it) }

        onProgress(ConversionProgress("Формирование appfilter.xml и манифестов...", 0.45f))

        var appfilterXml = buildAppFilterXml()
        if (dynamicAppFilterEntries.isNotEmpty()) {
            val injectStr = dynamicAppFilterEntries.joinToString("\n") + "\n</resources>"
            appfilterXml = appfilterXml.replace("</resources>", injectStr)
        }

        val drawableXml = getTemplateDrawableXml()
        val themeInfoXml = buildThemeInfoXml(config)

        // Собираем кастомный Il.xml для лаунчера
        val compiledIlBytes = if (restDataBytes != null && baseIlStrings.isNotEmpty()) {
            MtzTransformEngine.buildBinaryXml(baseIlStrings, restDataBytes)
        } else {
            try {
                context.assets.open("compiled_Il.xml").readBytes()
            } catch (e: Exception) {
                null
            }
        }

        onProgress(ConversionProgress("Сборка пакета APK...", 0.65f))

        val unsignedApk = File(context.cacheDir, "unsigned_temp.apk")
        val templateInputStream = context.assets.open("template_base.zip")

        ZipInputStream(templateInputStream).use { zis ->
            ZipOutputStream(FileOutputStream(unsignedApk)).use { zos ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val entryName = entry.name
                    if (entryName != "assets/appfilter.xml" &&
                        entryName != "assets/drawable.xml" &&
                        entryName != "assets/themeinfo.xml" &&
                        !entryName.startsWith("META-INF/")
                    ) {
                        val newEntry = ZipEntry(entryName)
                        val originalData = zis.readBytes()

                        val processedData = if (entryName == "AndroidManifest.xml") {
                            BinaryXmlModifier.modifyManifest(originalData, config.packageName, config.packName)
                        } else if (entryName == "resources.arsc") {
                            BinaryXmlModifier.patchResourcesArscPackage(originalData, config.packageName)
                        } else if (entryName == "res/Il.xml" && compiledIlBytes != null) {
                            compiledIlBytes
                        } else if (resPathOverrides.containsKey(entryName)) {
                            resPathOverrides[entryName]!!
                        } else if (isLauncherIconFile(entryName) && launcherWebpBytes != null) {
                            launcherWebpBytes
                        } else {
                            originalData
                        }

                        if (entry.method == ZipEntry.STORED) {
                            newEntry.method = ZipEntry.STORED
                            newEntry.size = processedData.size.toLong()
                            newEntry.compressedSize = processedData.size.toLong()
                            val crc = java.util.zip.CRC32()
                            crc.update(processedData)
                            newEntry.crc = crc.value
                            zos.putNextEntry(newEntry)
                            zos.write(processedData)
                        } else {
                            zos.putNextEntry(newEntry)
                            zos.write(processedData)
                        }
                    }
                    entry = zis.nextEntry
                }

                val appfilterBytes = appfilterXml.toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry("assets/appfilter.xml"))
                zos.write(appfilterBytes)

                val drawableBytes = drawableXml.toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry("assets/drawable.xml"))
                zos.write(drawableBytes)

                val themeInfoBytes = themeInfoXml.toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry("assets/themeinfo.xml"))
                zos.write(themeInfoBytes)
            }
        }

        onProgress(ConversionProgress("Выравнивание (zipalign 4-byte)...", 0.75f))

        val alignedApk = File(context.cacheDir, "aligned_temp.apk")
        ZipAligner.align(unsignedApk, alignedApk)

        onProgress(ConversionProgress("Подпись APK (V1 + V2 + V3 Signature)...", 0.90f))

        val outputDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "converted_packs")
        if (!outputDir.exists()) outputDir.mkdirs()

        val finalApk = File(outputDir, "${config.packName.replace(Regex("[^a-zA-Z0-9_]"), "_")}.apk")
        ApkSignerHelper.signApk(alignedApk, finalApk)

        cacheZth.delete()
        unsignedApk.delete()
        alignedApk.delete()

        onProgress(ConversionProgress("Готово!", 1.0f))
        finalApk
    }

    data class AppSlotGroup(
        val slot: String,
        val aliases: List<String>
    )

    fun loadAppSlotGroups(): List<AppSlotGroup> {
        val list = mutableListOf<AppSlotGroup>()
        try {
            val jsonStr = context.assets.open("app_slots_config.json").bufferedReader().use { it.readText() }
            val jsonArr = JSONArray(jsonStr)
            for (i in 0 until jsonArr.length()) {
                val obj = jsonArr.getJSONObject(i)
                val slot = obj.getString("slot")
                val aliasesArr = obj.getJSONArray("aliases")
                val aliases = mutableListOf<String>()
                for (j in 0 until aliasesArr.length()) {
                    aliases.add(aliasesArr.getString(j))
                }
                list.add(AppSlotGroup(slot, aliases))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    private fun loadTemplateDrawables(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        try {
            val jsonStr = context.assets.open("template_drawables.json").bufferedReader().use { it.readText() }
            val jsonObj = JSONObject(jsonStr)
            val keys = jsonObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = jsonObj.getString(key)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return map
    }

    private fun isLauncherIconFile(entryName: String): Boolean {
        return entryName in listOf(
            "res/qO.webp",
            "res/5F.webp",
            "res/1C.webp",
            "res/2-.webp",
            "res/2U.webp",
            "res/3c.webp",
            "res/7E.webp"
        )
    }

    private fun convertToWebp(pngBytes: ByteArray): ByteArray {
        return try {
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return pngBytes
            val stream = java.io.ByteArrayOutputStream()
            val format = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.graphics.Bitmap.CompressFormat.WEBP_LOSSLESS
            } else {
                @Suppress("DEPRECATION")
                android.graphics.Bitmap.CompressFormat.WEBP
            }
            bitmap.compress(format, 100, stream)
            stream.toByteArray()
        } catch (e: Exception) {
            e.printStackTrace()
            pngBytes
        }
    }

    private fun buildAppFilterXml(): String {
        return try {
            context.assets.open("complete_appfilter.xml").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            """
                <?xml version="1.0" encoding="UTF-8"?>
                <resources>
                </resources>
            """.trimIndent()
        }
    }

    private fun getTemplateDrawableXml(): String {
        return try {
            context.assets.open("template_base.zip").use { zipStream ->
                ZipInputStream(zipStream).use { zis ->
                    var entry = zis.nextEntry
                    var content: String? = null
                    while (entry != null) {
                        if (entry.name == "assets/drawable.xml") {
                            content = zis.bufferedReader().readText()
                            break
                        }
                        entry = zis.nextEntry
                    }
                    content ?: ""
                }
            }
        } catch (e: Exception) {
            ""
        }
    }

    private fun buildThemeInfoXml(config: ConversionConfig): String {
        val themeAccent = "#" + Integer.toHexString(0xFFFFFF and config.accentColor)
            .padStart(6, '0')
            .uppercase()
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <themeInfo>
                <packageName>${config.packageName}</packageName>
                <versionName>${config.version}</versionName>
                <versionCode>1</versionCode>
                <themeName>${config.packName}</themeName>
                <author>${config.author}</author>
                <designer>${config.author}</designer>
                <themePointColor>$themeAccent</themePointColor>
            </themeInfo>
        """.trimIndent()
    }

    private fun loadSafeSlots(): List<SafeSlotMapping> {
        val list = mutableListOf<SafeSlotMapping>()
        try {
            val jsonStr = context.assets.open("distinct_safe_slots.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SafeSlotMapping(
                        drwName = obj.getString("drw_name"),
                        resPath = obj.getString("res_path"),
                        compStrIndex = obj.getInt("comp_str_index"),
                        origComp = obj.getString("orig_comp")
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    private fun loadPackageComponentsCache(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        try {
            val jsonStr = context.assets.open("package_components_cache.json").bufferedReader().use { it.readText() }
            val obj = JSONObject(jsonStr)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.getString(k)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return map
    }

    private fun loadBaseIlStrings(): List<String> {
        val list = mutableListOf<String>()
        try {
            val jsonStr = context.assets.open("base_strings_Il.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                list.add(arr.getString(i))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    private fun loadRestDataBytes(): ByteArray? {
        return try {
            context.assets.open("rest_data_only.bin").readBytes()
        } catch (e: Exception) {
            null
        }
    }
}
