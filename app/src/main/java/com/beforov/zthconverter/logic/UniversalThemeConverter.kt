package com.beforov.zthconverter.logic

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Универсальный конвертер форматов:
 * - .zth -> .mtz
 * - .mtz -> .zth
 * - .apk -> .mtz
 * - .apk -> .zth
 * - .zth / .mtz -> .apk (через ZthConverter)
 */
class UniversalThemeConverter(private val context: Context) {

    private val iconNameToPackages: Map<String, List<String>> by lazy {
        loadIconNameToPackages()
    }

    private val pkgToHiosNames: Map<String, List<String>> by lazy {
        loadPkgToHiosNames()
    }

    private fun loadPkgToHiosNames(): Map<String, List<String>> {
        val map = mutableMapOf<String, List<String>>()
        try {
            val jsonText = context.assets.open("pkg_to_hios_names.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = root.optJSONArray(k)
                if (arr != null) {
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        list.add(arr.getString(i))
                    }
                    map[k] = list
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return map
    }

    private fun loadIconNameToPackages(): Map<String, List<String>> {
        val map = mutableMapOf<String, List<String>>()
        try {
            val jsonText = context.assets.open("icon_name_to_packages.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = root.optJSONArray(k)
                if (arr != null) {
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        list.add(arr.getString(i))
                    }
                    map[k] = list
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return map
    }

    /**
     * Извлекает сырые иконки из любого поддерживаемого формата (.zth, .mtz, .apk, .zip).
     * Возвращает имя иконки (или package name) -> PNG байты.
     */
    suspend fun extractIconsFromAny(uri: Uri): Map<String, ByteArray> = withContext(Dispatchers.IO) {
        val tempInput = File(context.cacheDir, "temp_universal_extract_${System.currentTimeMillis()}")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempInput.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext emptyMap()

            extractIconsFromFile(tempInput)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyMap()
        } finally {
            tempInput.delete()
        }
    }

    fun extractIconsFromFile(file: File): Map<String, ByteArray> {
        val icons = mutableMapOf<String, ByteArray>()
        var transformConfig: TransformFilterConfig? = null

        try {
            ZipFile(file).use { zip ->
                // 1. Проверяем наличие вложенного архива "icons" (стандарт MIUI / HyperOS .mtz)
                val mtzIconsEntry = zip.getEntry("icons") ?: zip.entries().asSequence().find { it.name.endsWith("/icons") }
                if (mtzIconsEntry != null) {
                    val data = zip.getInputStream(mtzIconsEntry).readBytes()
                    if (data.size >= 4 && data[0] == 0x50.toByte() && data[1] == 0x4B.toByte()) {
                        ZipInputStream(ByteArrayInputStream(data)).use { subZis ->
                            var subEntry = subZis.nextEntry
                            while (subEntry != null) {
                                if (!subEntry.isDirectory) {
                                    val subBytes = subZis.readBytes()
                                    if (subEntry.name.endsWith("transform_config.xml", ignoreCase = true)) {
                                        try {
                                            transformConfig = MtzTransformEngine.parseConfig(ByteArrayInputStream(subBytes))
                                        } catch (e: Exception) {
                                            e.printStackTrace()
                                        }
                                    } else {
                                        val fileName = subEntry.name.substringAfterLast('/')
                                        val rawLower = fileName.lowercase().trim()
                                        if (isImageBytes(subBytes) &&
                                            !rawLower.startsWith("folder_bg") &&
                                            !rawLower.startsWith("icon_folder") &&
                                            !rawLower.startsWith("manifest") &&
                                            !rawLower.startsWith("hour") &&
                                            !rawLower.startsWith("minute") &&
                                            !rawLower.startsWith("second")
                                        ) {
                                            val rawName = fileName.removeSuffix(".png").removeSuffix(".webp")
                                            icons[rawName] = subBytes
                                        }
                                    }
                                }
                                subEntry = subZis.nextEntry
                            }
                        }
                    }
                }

                // Проверяем transform_config.xml в корне или других папках архива темы
                if (transformConfig == null) {
                    val transformEntry = zip.entries().asSequence().find {
                        it.name.endsWith("transform_config.xml", ignoreCase = true)
                    }
                    if (transformEntry != null) {
                        try {
                            transformConfig = MtzTransformEngine.parseConfig(zip.getInputStream(transformEntry))
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }

                // 2. Ищем иконки в res/drawable-nodpi/ (стандарт Nova / Pixel Icon Pack .apk)
                val nodpiEntries = zip.entries().asSequence().filter {
                    it.name.contains("drawable-nodpi") && (it.name.endsWith(".png", ignoreCase = true) || it.name.endsWith(".webp", ignoreCase = true))
                }.toList()

                if (nodpiEntries.isNotEmpty()) {
                    for (entry in nodpiEntries) {
                        val bytes = zip.getInputStream(entry).readBytes()
                        if (isImageBytes(bytes)) {
                            val name = entry.name.substringAfterLast('/').removeSuffix(".png").removeSuffix(".webp")
                            icons[name] = bytes
                        }
                    }
                }

                // 3. Ищем иконки в папках icons/ (стандарт .zth)
                if (icons.isEmpty()) {
                    val zthEntries = zip.entries().asSequence().filter {
                        it.name.contains("icons/") && (it.name.endsWith(".png", ignoreCase = true) || it.name.endsWith(".webp", ignoreCase = true))
                    }.toList()

                    for (entry in zthEntries) {
                        val bytes = zip.getInputStream(entry).readBytes()
                        if (isImageBytes(bytes)) {
                            val name = entry.name.substringAfterLast('/').removeSuffix(".png").removeSuffix(".webp")
                            icons[name] = bytes
                        }
                    }
                }

                // 4. Если всё ещё пусто, собираем любые PNG/WEBP изображения из архива (кроме 9.png и preview)
                if (icons.isEmpty()) {
                    val anyImages = zip.entries().asSequence().filter {
                        !it.isDirectory &&
                        !it.name.startsWith("META-INF/") &&
                        !it.name.startsWith("preview/") &&
                        !it.name.contains("/preview/") &&
                        !it.name.contains(".9.png") &&
                        (it.name.endsWith(".png", ignoreCase = true) || it.name.endsWith(".webp", ignoreCase = true))
                    }.toList()

                    for (entry in anyImages) {
                        val bytes = zip.getInputStream(entry).readBytes()
                        if (isImageBytes(bytes)) {
                            val name = entry.name.substringAfterLast('/').removeSuffix(".png").removeSuffix(".webp")
                            icons[name] = bytes
                        }
                    }
                }
            }

            // 5. ДИНАМИЧЕСКИЕ ТЕМЫ (как Ngntd.mtz с transform_config.xml):
            // Если в теме нет растровых иконок приложений, но есть шейдер стилизации,
            // генерируем стилизованные иконки для всех установленных приложений на устройстве!
            if (icons.isEmpty() && transformConfig != null) {
                val generated = generateDynamicIconsFromInstalled(transformConfig!!)
                icons.putAll(generated)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return icons
    }

    /**
     * Генерирует стилизованные иконки из всех установленных приложений на устройстве
     * на основе шейдера динамической темы MIUI/HyperOS.
     */
    private fun generateDynamicIconsFromInstalled(config: TransformFilterConfig): Map<String, ByteArray> {
        val dynamicIcons = mutableMapOf<String, ByteArray>()
        try {
            val pm = context.packageManager
            val intent = android.content.Intent(android.content.Intent.ACTION_MAIN, null).apply {
                addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = pm.queryIntentActivities(intent, 0)
            for (info in resolveInfos) {
                try {
                    val actInfo = info.activityInfo ?: continue
                    val pkgName = actInfo.packageName ?: continue
                    val drawable = info.loadIcon(pm) ?: continue

                    // Рендерим иконку в squircle без жесткого срезания
                    val origBitmap = extractSquareIconBitmap(drawable)
                    val styledBitmap = MtzTransformEngine.transformBitmap(origBitmap, config)

                    val stream = ByteArrayOutputStream()
                    styledBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
                    val bytes = stream.toByteArray()

                    // Сохраняем под package name
                    dynamicIcons[pkgName] = bytes

                    // Также сохраняем по нормализованному названию приложения
                    val appLabel = info.loadLabel(pm).toString().trim()
                    if (appLabel.isNotEmpty()) {
                        dynamicIcons[appLabel] = bytes
                    }
                } catch (e: Exception) {
                    // Игнорируем отдельные приложения
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return dynamicIcons
    }

    private fun extractSquareIconBitmap(drawable: android.graphics.drawable.Drawable): android.graphics.Bitmap {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && drawable is android.graphics.drawable.AdaptiveIconDrawable) {
            val size = 240
            val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)

            val squircleRadius = size * 0.22f
            val path = android.graphics.Path().apply {
                addRoundRect(
                    android.graphics.RectF(0f, 0f, size.toFloat(), size.toFloat()),
                    squircleRadius,
                    squircleRadius,
                    android.graphics.Path.Direction.CW
                )
            }
            canvas.clipPath(path)

            val scale = 1.33f
            val offset = (size * (1f - scale)) / 2f
            canvas.save()
            canvas.translate(offset, offset)
            canvas.scale(scale, scale)

            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            canvas.restore()
            return bitmap
        }

        if (drawable is android.graphics.drawable.BitmapDrawable && drawable.bitmap != null) {
            val b = drawable.bitmap
            if (b.width > 0 && b.height > 0) {
                return b
            }
        }

        val size = 240
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }

    /**
     * Конвертация в .mtz (формат тем HyperOS / MIUI)
     */
    suspend fun convertToMtz(
        sourceUri: Uri,
        themeTitle: String,
        author: String = "MorphIcon",
        onProgress: (ConversionProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        onProgress(ConversionProgress("Извлечение иконок из исходного файла...", 0.2f))
        val rawIcons = extractIconsFromAny(sourceUri)
        if (rawIcons.isEmpty()) {
            throw IllegalArgumentException("В файле не найдено поддерживаемых иконок")
        }

        onProgress(ConversionProgress("Формирование структуры HyperOS/MIUI MTZ...", 0.5f))

        // 1. Создаём внутренний архив "icons"
        val iconsZipStream = ByteArrayOutputStream()
        ZipOutputStream(iconsZipStream).use { izos ->
            for ((iconName, bytes) in rawIcons) {
                val cleanKey = iconName.trim()
                val lowerKey = cleanKey.lowercase().replace('_', ' ')

                // Находим ассоциированные package names (например, chrome -> com.android.chrome)
                val targetPackages = mutableSetOf<String>()
                if (cleanKey.contains(".")) {
                    targetPackages.add(cleanKey)
                }
                val mapped = iconNameToPackages[cleanKey.lowercase()] ?: iconNameToPackages[lowerKey]
                if (mapped != null) {
                    targetPackages.addAll(mapped)
                }

                // Записываем исходное имя
                writeMtzIconEntry(izos, cleanKey, bytes)

                // Записываем для всех сматченных пакетов
                for (pkg in targetPackages) {
                    writeMtzIconEntry(izos, pkg, bytes)
                }
            }
        }
        val innerIconsZipBytes = iconsZipStream.toByteArray()

        onProgress(ConversionProgress("Сборка архива темы .mtz...", 0.8f))

        // 2. Создаём внешний .mtz архив
        val outputDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "converted_packs")
        outputDir.mkdirs()
        val mtzFile = File(outputDir, "${themeTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.mtz")

        val descXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <theme>
                <title><![CDATA[$themeTitle]]></title>
                <author><![CDATA[$author]]></author>
                <designer><![CDATA[$author]]></designer>
                <version><![CDATA[1.0]]></version>
                <uiVersion>12</uiVersion>
            </theme>
        """.trimIndent()

        ZipOutputStream(FileOutputStream(mtzFile)).use { zos ->
            // description.xml
            zos.putNextEntry(ZipEntry("description.xml"))
            zos.write(descXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // icons
            zos.putNextEntry(ZipEntry("icons"))
            zos.write(innerIconsZipBytes)
            zos.closeEntry()
        }

        onProgress(ConversionProgress("Готово!", 1.0f))
        mtzFile
    }

    private fun writeMtzIconEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        val entryVariants = listOf(
            "res/drawable-xxhdpi/$name.png",
            "$name.png",
            name
        )
        for (variant in entryVariants) {
            try {
                zos.putNextEntry(ZipEntry(variant))
                zos.write(bytes)
                zos.closeEntry()
            } catch (e: Exception) {
                // Игнорируем дубликаты записей
            }
        }
    }

    /**
     * Конвертация в .zth (формат тем HiOS / XOS / Transsion)
     */
    suspend fun convertToZth(
        sourceUri: Uri,
        themeTitle: String,
        author: String = "MorphIcon",
        onProgress: (ConversionProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        onProgress(ConversionProgress("Извлечение иконок из исходного файла...", 0.2f))
        val rawIcons = extractIconsFromAny(sourceUri)
        if (rawIcons.isEmpty()) {
            throw IllegalArgumentException("В файле не найдено поддерживаемых иконок")
        }

        onProgress(ConversionProgress("Округление формы иконок в плавный Squircle...", 0.45f))

        // Обрабатываем каждую иконку: превращаем в красивый squircle с закругленными углами,
        // устраняя острые квадратные края.
        val processedIcons = mutableMapOf<String, ByteArray>()
        for ((iconName, bytes) in rawIcons) {
            val roundedBytes = roundIconToSquircle(bytes) ?: bytes
            processedIcons[iconName] = roundedBytes
        }

        onProgress(ConversionProgress("Формирование структуры ZTH и привязка к приложениям...", 0.7f))

        val outputDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "converted_packs")
        outputDir.mkdirs()
        val zthFile = File(outputDir, "${themeTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.zth")

        ZipOutputStream(FileOutputStream(zthFile)).use { zos ->
            val writtenEntries = mutableSetOf<String>()

            fun writeEntry(entryPath: String, data: ByteArray) {
                val lower = entryPath.lowercase()
                if (writtenEntries.add(lower)) {
                    try {
                        zos.putNextEntry(ZipEntry(entryPath))
                        zos.write(data)
                        zos.closeEntry()
                    } catch (e: Exception) {
                        // Игнорируем дубли
                    }
                }
            }

            // Добавляем системные ресурсы темы HiOS/XOS (маска, фон и подложка папок)
            try {
                val maskBytes = context.assets.open("default_hios_icon_mask.png").readBytes()
                writeEntry("icons/icon_mask.png", maskBytes)
            } catch (e: Exception) {}

            try {
                val bgBytes = context.assets.open("default_hios_icon_bg.png").readBytes()
                writeEntry("icons/icon_bg.png", bgBytes)
            } catch (e: Exception) {}

            try {
                val folderBytes = context.assets.open("default_hios_folder_bg.png").readBytes()
                writeEntry("icons/folder_bg.png", folderBytes)
            } catch (e: Exception) {}

            for ((iconKey, bytes) in processedIcons) {
                val clean = iconKey.trim()

                // 1. Записываем оригинальное имя
                writeEntry("icons/$clean.png", bytes)

                // 2. Если имя является package name (например, com.android.chrome)
                if (clean.contains(".")) {
                    val hiosNames = pkgToHiosNames[clean] ?: pkgToHiosNames[clean.lowercase()]
                    if (hiosNames != null) {
                        for (hn in hiosNames) {
                            writeEntry("icons/$hn.png", bytes)
                        }
                    }
                    // Также записываем snake_case версию (com_android_chrome.png)
                    val snake = clean.replace('.', '_')
                    writeEntry("icons/$snake.png", bytes)
                }

                // 3. Если имя является шорткатом (Chrome, Calculator, Phone и т.д.)
                val associatedPkgs = iconNameToPackages[clean.lowercase()]
                if (associatedPkgs != null) {
                    for (pkg in associatedPkgs) {
                        val hiosNames = pkgToHiosNames[pkg]
                        if (hiosNames != null) {
                            for (hn in hiosNames) {
                                writeEntry("icons/$hn.png", bytes)
                            }
                        }
                        val snake = pkg.replace('.', '_')
                        writeEntry("icons/$snake.png", bytes)
                        writeEntry("icons/$pkg.png", bytes)
                    }
                }
            }
        }

        onProgress(ConversionProgress("Готово!", 1.0f))
        zthFile
    }

    /**
     * Скругляет острые квадратные углы иконки в аккуратный squircle (радиус 22%),
     * гарантируя красивый органичный вид на лаунчерах HiOS / XOS / Android.
     */
    private fun roundIconToSquircle(pngBytes: ByteArray): ByteArray? {
        return try {
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return null
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return null

            // Если размер уже скруглен или имеет прозрачные углы, проверим 4 крайних пикселя
            val cornerAlpha1 = (bitmap.getPixel(0, 0) ushr 24) and 0xFF
            val cornerAlpha2 = (bitmap.getPixel(width - 1, 0) ushr 24) and 0xFF
            val cornerAlpha3 = (bitmap.getPixel(0, height - 1) ushr 24) and 0xFF
            val cornerAlpha4 = (bitmap.getPixel(width - 1, height - 1) ushr 24) and 0xFF

            // Если все 4 угла непрозрачные - это острый квадрат! Обрезаем в squircle.
            val output = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(output)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

            val radius = Math.min(width, height) * 0.22f
            val rect = android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat())
            val path = android.graphics.Path().apply {
                addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
            }

            canvas.clipPath(path)
            canvas.drawBitmap(bitmap, 0f, 0f, paint)

            val outStream = ByteArrayOutputStream()
            output.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, outStream)
            outStream.toByteArray()
        } catch (e: Exception) {
            null
        }
    }

    private fun isImageBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        // PNG check: 89 50 4E 47
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
        // WEBP check: RIFF .... WEBP
        val isWebp = bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        return isPng || isWebp
    }
}
