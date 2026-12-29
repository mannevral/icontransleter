package com.beforov.zthconverter.logic

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.xml.parsers.DocumentBuilderFactory

data class TransformFilterConfig(
    val saturation: Float = 0f,
    val inputMin: Float = 0f,
    val inputMiddle: Float = 0.4f,
    val outputMax: Float = 200f
)

/**
 * Парсит transform_config.xml из тем MIUI/HyperOS и генерирует стилизованные иконки
 * для приложений на основе их системных значков, применяя фильтры темы (Ч/Б, уровни контраста).
 */
object MtzTransformEngine {

    fun parseConfig(xmlStream: InputStream): TransformFilterConfig {
        return try {
            val factory = DocumentBuilderFactory.newInstance()
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(xmlStream)

            var sat = 0f
            var inMin = 0f
            var inMid = 0.4f
            var outMax = 200f

            val filters = doc.getElementsByTagName("Filter")
            for (i in 0 until filters.length) {
                val filterNode = filters.item(i)
                val filterName = filterNode.attributes.getNamedItem("name")?.nodeValue
                val params = filterNode.childNodes
                for (j in 0 until params.length) {
                    val p = params.item(j)
                    if (p.nodeName == "Param") {
                        val pName = p.attributes.getNamedItem("name")?.nodeValue
                        val pVal = p.attributes.getNamedItem("value")?.nodeValue?.toFloatOrNull() ?: continue
                        when {
                            filterName == "Hsl" && pName == "SaturationModify" -> sat = pVal
                            filterName == "Levels" && pName == "InputMin" -> inMin = pVal
                            filterName == "Levels" && pName == "InputMiddle" -> inMid = pVal
                            filterName == "Levels" && pName == "OutputMax" -> outMax = pVal
                        }
                    }
                }
            }
            TransformFilterConfig(sat, inMin, inMid, outMax)
        } catch (e: Exception) {
            TransformFilterConfig()
        }
    }

    /**
     * Преобразует Bitmap иконки в соответствии с шейдером/фильтром MIUI.
     */
    fun transformBitmap(source: Bitmap, config: TransformFilterConfig): Bitmap {
        val width = source.width
        val height = source.height
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        // Таблица поиска уровней (Levels LUT)
        val lut = IntArray(256)
        val gamma = if (config.inputMiddle > 0f) Math.min(Math.max(config.inputMiddle / 0.5f, 0.1f), 3.0f) else 1f
        for (i in 0..255) {
            val normalized = i / 255.0
            val corrected = Math.pow(normalized, 1.0 / gamma)
            val scaled = (corrected * (config.outputMax / 255.0) * 255.0).toInt()
            lut[i] = Math.min(Math.max(scaled, 0), 255)
        }

        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            if (a == 0) continue

            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF

            // Ч/Б конвертация по формуле яркости ITU-R BT.601
            val gray = (0.299f * r + 0.587f * g + 0.114f * b).toInt()
            val newGray = lut[Math.min(Math.max(gray, 0), 255)]

            pixels[i] = (a shl 24) or (newGray shl 16) or (newGray shl 8) or newGray
        }

        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }

    /**
     * Стилизует иконки всех установленных на телефоне приложений и динамически генерирует
     * бинарный res/Il.xml для Pixel Launcher, а также наполняет resPathOverrides.
     */
    fun generateIconsFromInstalledApps(
        context: Context,
        config: TransformFilterConfig,
        appSlotGroups: List<ZthConverter.AppSlotGroup>,
        manualOverrides: Map<String, String> = emptyMap()
    ): GeneratedIconsResult {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(intent, 0)
        val iconFiles = mutableMapOf<String, ByteArray>()
        val resOverrides = mutableMapOf<String, ByteArray>()

        // Загружаем маппинги
        val compToRes = mutableMapOf<String, String>()
        val pkgToRes = mutableMapOf<String, String>()
        try {
            val jsonText = context.assets.open("theme_slot_mapping.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val compObj = root.optJSONObject("component_to_res")
            if (compObj != null) {
                val keys = compObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    compToRes[k] = compObj.getString(k)
                }
            }
            val pkgObj = root.optJSONObject("pkg_to_res")
            if (pkgObj != null) {
                val keys = pkgObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    pkgToRes[k] = pkgObj.getString(k)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Загружаем список строго безопасных слотов шаблона (не затрагивающих Google, YouTube, Docs и системные приложения)
        data class TemplateSlot(val drwName: String, val resPath: String, val compStrIndex: Int)
        val availableSlots = mutableListOf<TemplateSlot>()
        try {
            val slotsJson = context.assets.open("strictly_safe_slots.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(slotsJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                availableSlots.add(
                    TemplateSlot(
                        drwName = obj.getString("drw_name"),
                        resPath = obj.getString("res_path"),
                        compStrIndex = obj.getInt("comp_str_index")
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Загружаем базовые строки compiled_Il.xml
        val ilStrings = mutableListOf<String>()
        try {
            val stringsJson = context.assets.open("base_strings_Il.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(stringsJson)
            for (i in 0 until arr.length()) {
                ilStrings.add(arr.getString(i))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Загружаем rest_data_only.bin
        val restDataBytes = try {
            context.assets.open("rest_data_only.bin").readBytes()
        } catch (e: Exception) {
            null
        }

        // Индекс app_slots_config
        val pkgToSlot = mutableMapOf<String, String>()
        for (group in appSlotGroups) {
            for (alias in group.aliases) {
                val pkgLike = alias.replace('_', '.')
                pkgToSlot[pkgLike] = group.slot
                pkgToSlot[alias] = group.slot
            }
        }

        // Доступные слоты для несматченных приложений
        val slotQueue = ArrayDeque(availableSlots)

        for (info in resolveInfos) {
            try {
                val actInfo = info.activityInfo ?: continue
                val pkgName = actInfo.packageName ?: continue
                val actName = actInfo.name ?: ""
                val rawPkg = pkgName.lowercase()
                val aliasPkg = rawPkg.replace('.', '_')
                val appLabel = info.loadLabel(pm).toString().lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_')

                val drawable = info.loadIcon(pm) ?: continue
                val origBitmap = extractSquareIconBitmap(drawable)
                val styledBitmap = transformBitmap(origBitmap, config)
                val bytes = bitmapToPng(styledBitmap)

                // 1. Сохраняем в iconFiles
                iconFiles[aliasPkg] = bytes
                if (appLabel.isNotEmpty()) {
                    iconFiles[appLabel] = bytes
                }
                val matchedSlot = pkgToSlot[rawPkg] ?: pkgToSlot[aliasPkg]
                if (matchedSlot != null) {
                    iconFiles[matchedSlot] = bytes
                }

                // 2. Определение пути ресурса
                val compKey = "ComponentInfo{$pkgName/$actName}"
                val compShort = "$pkgName/$actName"
                var resPath = compToRes[compKey] ?: compToRes[compShort] ?: pkgToRes[pkgName] ?: pkgToRes[rawPkg]

                // Проверяем, есть ли ручное переопределение для этого пакета/слота
                val manualSourceName = manualOverrides[pkgName] ?: manualOverrides[rawPkg] ?: (matchedSlot?.let { manualOverrides[it] })
                val finalBytes = if (manualSourceName != null && iconFiles.containsKey(manualSourceName)) {
                    iconFiles[manualSourceName]!!
                } else {
                    bytes
                }

                if (resPath != null) {
                    resOverrides[resPath] = finalBytes
                } else if (slotQueue.isNotEmpty()) {
                    // Переназначаем свободный слот шаблона под это приложение!
                    val slot = slotQueue.removeFirst()
                    resOverrides[slot.resPath] = finalBytes
                    // Переписываем строку компонента в compiled_Il.xml
                    if (slot.compStrIndex in ilStrings.indices) {
                        ilStrings[slot.compStrIndex] = compKey
                    }
                }
            } catch (e: Exception) {
                // Игнорируем сбои чтения отдельных приложений
            }
        }

        // Собираем кастомный бинарный res/Il.xml для Pixel Launcher
        val compiledIlBytes = if (restDataBytes != null && ilStrings.isNotEmpty()) {
            buildBinaryXml(ilStrings, restDataBytes)
        } else {
            null
        }

        return GeneratedIconsResult(iconFiles, resOverrides, compiledIlBytes)
    }

    /**
     * Извлекает квадратную иконку (squircle / square) без принудительной обрезки в круг!
     * Если иконка адаптивная (AdaptiveIconDrawable), рендерим её целиком на квадратный холст,
     * сохраняя родную форму значка и скругленные углы.
     */
    private fun extractSquareIconBitmap(drawable: Drawable): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && drawable is AdaptiveIconDrawable) {
            val size = 240
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            // Скругляем углы по форме сквиркла (squircle / rounded rect 22%)
            val cornerRadius = size * 0.22f
            val path = Path().apply {
                addRoundRect(
                    RectF(0f, 0f, size.toFloat(), size.toFloat()),
                    cornerRadius,
                    cornerRadius,
                    Path.Direction.CW
                )
            }
            canvas.clipPath(path)

            // AdaptiveIconDrawable имеет внутренний отступ (safe zone 25% margin)
            // Масштабируем на 1.33x, чтобы контент заполнил всю площадь квадратной иконки
            val scale = 1.33f
            val offset = (size * (scale - 1f)) / 2f
            drawable.setBounds(-offset.toInt(), -offset.toInt(), (size + offset).toInt(), (size + offset).toInt())
            drawable.draw(canvas)
            return bitmap
        }

        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val b = drawable.bitmap
            if (b.width > 0 && b.height > 0) {
                return b
            }
        }

        val w = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 240
        val h = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 240
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        return bitmap
    }

    private fun bitmapToPng(bitmap: Bitmap): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        return stream.toByteArray()
    }

    /**
     * Собирает валидный бинарный XML (Android Binary XML) для res/Il.xml
     */
    fun buildBinaryXml(strings: List<String>, restData: ByteArray): ByteArray {
        val stringCount = strings.size
        val offsets = IntArray(stringCount)
        val encodedStrings = ByteArrayOutputStream()

        for (i in strings.indices) {
            offsets[i] = encodedStrings.size()
            val s = strings[i]
            val utf16 = s.toByteArray(Charsets.UTF_16LE)
            val len = (s.length).toShort()

            // 2 байта длина, сами UTF-16 байты, 2 байта null-terminator
            val header = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(len).array()
            encodedStrings.write(header)
            encodedStrings.write(utf16)
            encodedStrings.write(0)
            encodedStrings.write(0)
        }

        // Выравнивание до 4 байт
        while (encodedStrings.size() % 4 != 0) {
            encodedStrings.write(0)
        }

        val stringsBytes = encodedStrings.toByteArray()
        val stringsStartOffset = 28 + stringCount * 4
        val poolChunkSize = stringsStartOffset + stringsBytes.size

        val poolHeader = ByteBuffer.allocate(stringsStartOffset).order(ByteOrder.LITTLE_ENDIAN)
        poolHeader.putShort(0x0001.toShort()) // RES_STRING_POOL_TYPE
        poolHeader.putShort(28.toShort())     // header size
        poolHeader.putInt(poolChunkSize)
        poolHeader.putInt(stringCount)
        poolHeader.putInt(0)                  // style count
        poolHeader.putInt(0)                  // flags (UTF-16)
        poolHeader.putInt(stringsStartOffset)
        poolHeader.putInt(0)                  // styles start

        for (off in offsets) {
            poolHeader.putInt(off)
        }

        val totalXmlSize = 8 + poolChunkSize + restData.size
        val xmlHeader = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        xmlHeader.putShort(0x0003.toShort())  // RES_XML_TYPE
        xmlHeader.putShort(8.toShort())       // header size
        xmlHeader.putInt(totalXmlSize)

        val out = ByteArrayOutputStream(totalXmlSize)
        out.write(xmlHeader.array())
        out.write(poolHeader.array())
        out.write(stringsBytes)
        out.write(restData)
        return out.toByteArray()
    }
}

data class GeneratedIconsResult(
    val iconFiles: Map<String, ByteArray>,
    val resOverrides: Map<String, ByteArray>,
    val dynamicCompiledIlXml: ByteArray? = null
)
