package com.beforov.zthconverter.logic

import android.graphics.*
import java.io.ByteArrayOutputStream

enum class IconEffect {
    ORIGINAL,
    MONOCHROME,
    INVERT,
    TINT_ACCENT
}

/**
 * Handles image transformations (Monochrome, Invert, Tint)
 * and generates high quality icon masks and backgrounds.
 */
object IconProcessor {

    fun applyEffect(bytes: ByteArray, effect: IconEffect, accentColor: Int = Color.rgb(103, 80, 164)): ByteArray {
        if (effect == IconEffect.ORIGINAL) return bytes
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)

        if (effect == IconEffect.TINT_ACCENT) {
            // Полная замена исходных цветов на тональную шкалу выбранного акцента.
            // Яркость исходного пикселя сохраняется, поэтому остаются читаемыми тени,
            // блики и мелкие детали, но исходный hue больше не просачивается.
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val ar = Color.red(accentColor)
            val ag = Color.green(accentColor)
            val ab = Color.blue(accentColor)
            for (i in pixels.indices) {
                val c = pixels[i]
                val alpha = Color.alpha(c)
                if (alpha == 0) continue
                val luminance = (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f
                // Диапазон 0.34..1.18: глубокие тени остаются видимыми, светлые
                // участки могут быть немного светлее базового акцентного цвета.
                val tone = 0.34f + luminance * 0.84f
                pixels[i] = Color.argb(
                    alpha,
                    (ar * tone).toInt().coerceIn(0, 255),
                    (ag * tone).toInt().coerceIn(0, 255),
                    (ab * tone).toInt().coerceIn(0, 255)
                )
            }
            result.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        } else {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            when (effect) {
                IconEffect.MONOCHROME -> {
                    val matrix = ColorMatrix().apply { setSaturation(0f) }
                    paint.colorFilter = ColorMatrixColorFilter(matrix)
                }
                IconEffect.INVERT -> {
                    val invertMatrix = floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                    paint.colorFilter = ColorMatrixColorFilter(invertMatrix)
                }
                else -> Unit
            }
            Canvas(result).drawBitmap(bitmap, 0f, 0f, paint)
        }
        return bitmapToPng(result)
    }

    /** Масштабирует содержимое иконки относительно центра, не меняя размер холста. */
    fun scaleIconContent(bytes: ByteArray, scale: Float): ByteArray {
        if (scale in 0.995f..1.005f) return bytes
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        canvas.scale(scale.coerceIn(0.65f, 1.8f), scale.coerceIn(0.65f, 1.8f), bitmap.width / 2f, bitmap.height / 2f)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        canvas.restore()
        return bitmapToPng(result)
    }

    /**
     * Создает идеальную альфа-маску (iconmask) на основе формы иконки или фонового изображения темы.
     */
    fun createAlphaMask(bgOrIconBytes: ByteArray): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(bgOrIconBytes, 0, bgOrIconBytes.size)
            ?: return createDefaultSquircleMask(240, 240)

        val w = bitmap.width
        val h = bitmap.height
        val maskBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(maskBitmap)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Рисуем белый силуэт альфа-канала
        paint.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        return bitmapToPng(maskBitmap)
    }

    /**
     * Генерирует дефолтную суперэллиптическую (Squircle) маску с радиусом скругления в стиле современных лаунчеров.
     */
    fun createDefaultSquircleMask(width: Int = 240, height: Int = 240): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val radius = width * 0.28f
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, radius, radius, paint)
        return bitmapToPng(bitmap)
    }

    private fun bitmapToPng(bitmap: Bitmap): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        return stream.toByteArray()
    }
}
