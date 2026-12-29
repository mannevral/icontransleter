package com.beforov.zthconverter.logic

import java.io.File
import java.io.RandomAccessFile

/**
 * 4-byte ZipAligner implementation in pure Kotlin.
 * Aligns uncompressed entries (like resources.arsc) to 4-byte boundaries.
 * Uses exact sizes from the Central Directory to avoid data descriptor 0-size bugs.
 */
object ZipAligner {

    fun align(inputFile: File, outputFile: File) {
        val src = RandomAccessFile(inputFile, "r")
        val dst = RandomAccessFile(outputFile, "rw")
        dst.setLength(0)

        try {
            val eocdOffset = findEOCD(src)
            src.seek(eocdOffset)

            // Заголовок EOCD
            readInt(src)
            val diskNumber = readShort(src)
            val cdStartDisk = readShort(src)
            val totalEntriesOnDisk = readShort(src)
            val totalEntries = readShort(src)
            readInt(src)
            val cdOffset = readInt(src)
            val commentLength = readShort(src)
            val comment = ByteArray(commentLength)
            src.readFully(comment)

            // Записи центральной директории
            src.seek(cdOffset.toLong() and 0xFFFFFFFFL)
            val cdEntries = mutableListOf<CDEntry>()
            for (i in 0 until totalEntries) {
                readInt(src)
                val versionMadeBy = readShort(src)
                val versionNeeded = readShort(src)
                val generalFlags = readShort(src)
                val compMethod = readShort(src)
                val lastModTime = readShort(src)
                val lastModDate = readShort(src)
                val crc32 = readInt(src)
                val compSize = readInt(src)
                val uncompSize = readInt(src)
                val nameLen = readShort(src)
                val extraLen = readShort(src)
                val commentLen = readShort(src)
                val diskStart = readShort(src)
                val intAttrs = readShort(src)
                val extAttrs = readInt(src)
                val localHeaderOffset = readInt(src)

                val nameBytes = ByteArray(nameLen)
                src.readFully(nameBytes)
                val extraBytes = ByteArray(extraLen)
                src.readFully(extraBytes)
                val fileComment = ByteArray(commentLen)
                src.readFully(fileComment)

                cdEntries.add(
                    CDEntry(
                        versionMadeBy, versionNeeded, generalFlags, compMethod,
                        lastModTime, lastModDate, crc32, compSize, uncompSize,
                        nameBytes, extraBytes, fileComment, diskStart, intAttrs, extAttrs,
                        localHeaderOffset
                    )
                )
            }

            // Копирование записей с выравниванием STORED на 4 байта
            val newLocalOffsets = LongArray(cdEntries.size)
            for (i in cdEntries.indices) {
                val entry = cdEntries[i]
                val origOffset = entry.localHeaderOffset.toLong() and 0xFFFFFFFFL
                val accurateCompSize = entry.compSize.toLong() and 0xFFFFFFFFL
                val accurateUncompSize = entry.uncompSize.toLong() and 0xFFFFFFFFL

                src.seek(origOffset)
                val locSig = readInt(src)
                val locVer = readShort(src)
                val locFlags = readShort(src)
                val locMethod = readShort(src)
                val locTime = readShort(src)
                val locDate = readShort(src)
                readInt(src)
                readInt(src)
                readInt(src)
                val locNameLen = readShort(src)
                val locExtraLen = readShort(src)

                val locName = ByteArray(locNameLen)
                src.readFully(locName)
                val locExtra = ByteArray(locExtraLen)
                src.readFully(locExtra)

                val currentDstOffset = dst.filePointer
                newLocalOffsets[i] = currentDstOffset

                // Выравнивание данных STORED
                var padding = 0
                if (entry.compMethod == 0) {
                    val dataOffset = currentDstOffset + 30 + locNameLen + locExtraLen
                    val remainder = (dataOffset % 4).toInt()
                    if (remainder != 0) {
                        padding = 4 - remainder
                    }
                }

                val newLocExtraLen = locExtraLen + padding
                val newExtra = if (padding > 0) locExtra + ByteArray(padding) else locExtra

                val cleanedFlags = locFlags and 0xFFF7
                writeInt(dst, locSig)
                writeShort(dst, locVer)
                writeShort(dst, cleanedFlags)
                writeShort(dst, entry.compMethod)
                writeShort(dst, locTime)
                writeShort(dst, locDate)
                writeInt(dst, entry.crc32)
                writeInt(dst, entry.compSize)
                writeInt(dst, entry.uncompSize)
                writeShort(dst, locNameLen)
                writeShort(dst, newLocExtraLen)
                dst.write(locName)
                dst.write(newExtra)

                copyBytes(src, dst, accurateCompSize)

                // Пропуск data descriptor при наличии
                if ((locFlags and 8) != 0) {
                    val pos = src.filePointer
                    val maybeSig = readInt(src)
                    if (maybeSig == 0x08074b50) {
                        src.skipBytes(12)
                    } else {
                        src.seek(pos + 12)
                    }
                }

                entry.extraBytes = newExtra
                entry.generalFlags = cleanedFlags
            }

            // Запись центральной директории и конца файла
            val newCdOffset = dst.filePointer
            for (i in cdEntries.indices) {
                val entry = cdEntries[i]
                writeInt(dst, 0x02014b50)
                writeShort(dst, entry.versionMadeBy)
                writeShort(dst, entry.versionNeeded)
                writeShort(dst, entry.generalFlags)
                writeShort(dst, entry.compMethod)
                writeShort(dst, entry.lastModTime)
                writeShort(dst, entry.lastModDate)
                writeInt(dst, entry.crc32)
                writeInt(dst, entry.compSize)
                writeInt(dst, entry.uncompSize)
                writeShort(dst, entry.nameBytes.size)
                writeShort(dst, entry.extraBytes.size)
                writeShort(dst, entry.fileComment.size)
                writeShort(dst, entry.diskStart)
                writeShort(dst, entry.intAttrs)
                writeInt(dst, entry.extAttrs)
                writeInt(dst, newLocalOffsets[i].toInt())
                dst.write(entry.nameBytes)
                dst.write(entry.extraBytes)
                dst.write(entry.fileComment)
            }

            val newCdSize = dst.filePointer - newCdOffset

            // Запись EOCD
            writeInt(dst, 0x06054b50)
            writeShort(dst, diskNumber)
            writeShort(dst, cdStartDisk)
            writeShort(dst, totalEntriesOnDisk)
            writeShort(dst, totalEntries)
            writeInt(dst, newCdSize.toInt())
            writeInt(dst, newCdOffset.toInt())
            writeShort(dst, commentLength)
            if (commentLength > 0) {
                dst.write(comment)
            }
        } finally {
            src.close()
            dst.close()
        }
    }

    private class CDEntry(
        val versionMadeBy: Int, val versionNeeded: Int, var generalFlags: Int, val compMethod: Int,
        val lastModTime: Int, val lastModDate: Int, val crc32: Int, val compSize: Int, val uncompSize: Int,
        val nameBytes: ByteArray, var extraBytes: ByteArray, val fileComment: ByteArray,
        val diskStart: Int, val intAttrs: Int, val extAttrs: Int, val localHeaderOffset: Int
    )

    private fun findEOCD(file: RandomAccessFile): Long {
        val maxCommentSize = 65535
        val minEocdSize = 22
        val length = file.length()
        val searchLen = Math.min(length, (maxCommentSize + minEocdSize).toLong())
        val searchStart = length - searchLen

        file.seek(searchStart)
        val buffer = ByteArray(searchLen.toInt())
        file.readFully(buffer)

        for (i in buffer.size - minEocdSize downTo 0) {
            if (buffer[i] == 0x50.toByte() &&
                buffer[i + 1] == 0x4b.toByte() &&
                buffer[i + 2] == 0x05.toByte() &&
                buffer[i + 3] == 0x06.toByte()
            ) {
                return searchStart + i
            }
        }
        throw IllegalArgumentException("EOCD record not found in zip")
    }

    private fun readShort(f: RandomAccessFile): Int = (f.read() and 0xFF) or ((f.read() and 0xFF) shl 8)
    private fun readInt(f: RandomAccessFile): Int = readShort(f) or (readShort(f) shl 16)

    private fun writeShort(f: RandomAccessFile, v: Int) {
        f.write(v and 0xFF)
        f.write((v ushr 8) and 0xFF)
    }

    private fun writeInt(f: RandomAccessFile, v: Int) {
        writeShort(f, v and 0xFFFF)
        writeShort(f, (v ushr 16) and 0xFFFF)
    }

    private fun copyBytes(src: RandomAccessFile, dst: RandomAccessFile, count: Long) {
        val buffer = ByteArray(8192)
        var remaining = count
        while (remaining > 0) {
            val toRead = Math.min(buffer.size.toLong(), remaining).toInt()
            val read = src.read(buffer, 0, toRead)
            if (read <= 0) break
            dst.write(buffer, 0, read)
            remaining -= read
        }
    }
}
