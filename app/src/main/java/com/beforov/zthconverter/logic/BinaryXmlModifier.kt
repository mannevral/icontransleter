package com.beforov.zthconverter.logic

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Модификатор бинарного AndroidManifest.xml (AXML).
 * Позволяет динамически изменять:
 * 1. Имя пакета приложения (package name / application ID) - позволяет устанавливать неограниченное число икон-паков одновременно!
 * 2. Отображаемое название приложения (application label).
 */
object BinaryXmlModifier {

    private const val ORIG_PACKAGE = "com.panpandada.coloros16"
    private const val ORIG_LABEL = "icons ColorOs16"

    fun modifyManifest(
        manifestBytes: ByteArray,
        newPackageName: String,
        newLabel: String
    ): ByteArray {
        try {
            if (manifestBytes.size < 36) return manifestBytes

            val buffer = ByteBuffer.wrap(manifestBytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = buffer.short.toInt() and 0xFFFF
            val headerSize = buffer.short.toInt() and 0xFFFF
            val fileSize = buffer.int

            if (magic != 0x0003) return manifestBytes // Не AXML

            val strType = buffer.short.toInt() and 0xFFFF
            val strHeaderSize = buffer.short.toInt() and 0xFFFF
            val strChunkSize = buffer.int
            val stringCount = buffer.int
            val styleCount = buffer.int
            val flags = buffer.int
            val stringsStart = buffer.int
            val stylesStart = buffer.int

            val isUtf8 = (flags and (1 shl 8)) != 0
            if (!isUtf8) {
                // Если не UTF-8, отдаем исходный манифест
                return manifestBytes
            }

            val offsets = IntArray(stringCount)
            for (i in 0 until stringCount) {
                offsets[i] = buffer.int
            }

            // Читаем все строки
            val strDataStart = 8 + stringsStart
            val strings = ArrayList<String>(stringCount)

            for (i in 0 until stringCount) {
                val off = offsets[i]
                var pos = strDataStart + off
                if (pos >= manifestBytes.size) {
                    strings.add("")
                    continue
                }

                // Читаем длину UTF-16
                var u16len = manifestBytes[pos].toInt() and 0xFF
                pos++
                if ((u16len and 0x80) != 0) {
                    pos++
                }

                // Читаем длину UTF-8
                if (pos >= manifestBytes.size) {
                    strings.add("")
                    continue
                }
                var u8len = manifestBytes[pos].toInt() and 0xFF
                pos++
                if ((u8len and 0x80) != 0) {
                    pos++
                }

                if (pos + u8len <= manifestBytes.size) {
                    val str = String(manifestBytes, pos, u8len, Charsets.UTF_8)
                    strings.add(str)
                } else {
                    strings.add("")
                }
            }

            val cleanPackage = newPackageName.trim()
            val cleanLabel = newLabel.trim()

            // Заменяем имя пакета и лейбл:
            // ВАЖНО: заменяем только package="..." и authorities (fileProvider/androidx-startup).
            // НЕ трогаем имена классов MainActivity/MyApplication, так как они скомпилированы в classes.dex под родным именем!
            for (i in 0 until strings.size) {
                val current = strings[i]
                if (current == ORIG_LABEL) {
                    strings[i] = cleanLabel
                } else if (current == ORIG_PACKAGE) {
                    strings[i] = cleanPackage
                } else if (current == "$ORIG_PACKAGE.fileProvider") {
                    strings[i] = "$cleanPackage.fileProvider"
                } else if (current == "$ORIG_PACKAGE.androidx-startup") {
                    strings[i] = "$cleanPackage.androidx-startup"
                }
            }

            // Кодируем обновленный пул строк в UTF-8
            val encodedStringsStream = ByteArrayOutputStream()
            val newOffsets = IntArray(stringCount)

            for (i in 0 until stringCount) {
                newOffsets[i] = encodedStringsStream.size()
                val s = strings[i]
                val utf8Bytes = s.toByteArray(Charsets.UTF_8)
                val u16len = s.length
                val u8len = utf8Bytes.size

                // Длина UTF-16 (1 или 2 байта)
                if (u16len <= 127) {
                    encodedStringsStream.write(u16len)
                } else {
                    encodedStringsStream.write(((u16len ushr 8) and 0x7F) or 0x80)
                    encodedStringsStream.write(u16len and 0xFF)
                }

                // Длина UTF-8 (1 или 2 байта)
                if (u8len <= 127) {
                    encodedStringsStream.write(u8len)
                } else {
                    encodedStringsStream.write(((u8len ushr 8) and 0x7F) or 0x80)
                    encodedStringsStream.write(u8len and 0xFF)
                }

                encodedStringsStream.write(utf8Bytes)
                encodedStringsStream.write(0) // Null-terminator
            }

            // Выравнивание пула строк по границе 4 байт
            while (encodedStringsStream.size() % 4 != 0) {
                encodedStringsStream.write(0)
            }

            val encodedStrData = encodedStringsStream.toByteArray()
            val poolHeaderSize = 28
            val newStringsStart = poolHeaderSize + (4 * stringCount) + (4 * styleCount)
            val newStylesStart = 0
            val newStrChunkSize = newStringsStart + encodedStrData.size

            val newPool = ByteArrayOutputStream()
            val poolBuf = ByteBuffer.allocate(poolHeaderSize).order(ByteOrder.LITTLE_ENDIAN)
            poolBuf.putShort(strType.toShort())
            poolBuf.putShort(strHeaderSize.toShort())
            poolBuf.putInt(newStrChunkSize)
            poolBuf.putInt(stringCount)
            poolBuf.putInt(styleCount)
            poolBuf.putInt(flags)
            poolBuf.putInt(newStringsStart)
            poolBuf.putInt(newStylesStart)

            newPool.write(poolBuf.array())

            val offsetBuf = ByteBuffer.allocate(4 * stringCount).order(ByteOrder.LITTLE_ENDIAN)
            for (off in newOffsets) {
                offsetBuf.putInt(off)
            }
            newPool.write(offsetBuf.array())
            newPool.write(encodedStrData)

            val newPoolBytes = newPool.toByteArray()

            // Остальная часть XML после пула строк
            val restDataStart = 8 + strChunkSize
            val restData = if (restDataStart < manifestBytes.size) {
                manifestBytes.copyOfRange(restDataStart, manifestBytes.size)
            } else {
                ByteArray(0)
            }

            val newFileTotalSize = 8 + newPoolBytes.size + restData.size

            val resultStream = ByteArrayOutputStream(newFileTotalSize)
            val mainHeaderBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            mainHeaderBuf.putShort(magic.toShort())
            mainHeaderBuf.putShort(headerSize.toShort())
            mainHeaderBuf.putInt(newFileTotalSize)

            resultStream.write(mainHeaderBuf.array())
            resultStream.write(newPoolBytes)
            resultStream.write(restData)

            return resultStream.toByteArray()
        } catch (e: Exception) {
            e.printStackTrace()
            return manifestBytes
        }
    }

    fun patchResourcesArscPackage(arscBytes: ByteArray, newPackageName: String): ByteArray {
        try {
            val copy = arscBytes.clone()
            val origBytes = ORIG_PACKAGE.toByteArray(Charsets.UTF_16LE)
            val pos = 396924 // Смещение имени пакета в RES_TABLE_PACKAGE_TYPE шаблона
            if (pos + 256 <= copy.size) {
                // Проверяем совпадение
                var match = true
                for (i in origBytes.indices) {
                    if (copy[pos + i] != origBytes[i]) {
                        match = false
                        break
                    }
                }
                if (match) {
                    // Заполняем нулями буфер 256 байт
                    for (i in 0 until 256) {
                        copy[pos + i] = 0
                    }
                    val newBytes = newPackageName.toByteArray(Charsets.UTF_16LE)
                    val copyLen = newBytes.size.coerceAtMost(254)
                    System.arraycopy(newBytes, 0, copy, pos, copyLen)
                }
            }
            return copy
        } catch (e: Exception) {
            e.printStackTrace()
            return arscBytes
        }
    }
}
