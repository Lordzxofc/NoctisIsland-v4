package com.lord.noctisisland.core

import android.graphics.Bitmap
import android.graphics.Color

object ColorExtractor {
    fun extractAccentColor(bitmap: Bitmap?): Int {
        if (bitmap == null || bitmap.isRecycled || bitmap.width == 0 || bitmap.height == 0) {
            return Color.WHITE
        }
        return try {
            val stepX = (bitmap.width / 8).coerceAtLeast(1)
            val stepY = (bitmap.height / 8).coerceAtLeast(1)
            val hsv = FloatArray(3)
            var bestColor = Color.WHITE
            var bestScore = -1f
            var sumR = 0f
            var sumG = 0f
            var sumB = 0f
            var count = 0

            var y = stepY / 2
            while (y < bitmap.height) {
                var x = stepX / 2
                while (x < bitmap.width) {
                    val px = bitmap.getPixel(x, y)
                    if (Color.alpha(px) > 180) {
                        val r = Color.red(px)
                        val g = Color.green(px)
                        val b = Color.blue(px)
                        sumR += r
                        sumG += g
                        sumB += b
                        count++
                        Color.RGBToHSV(r, g, b, hsv)
                        val sat = hsv[1]
                        val valB = hsv[2]
                        if (valB > 0.25f) {
                            val score = sat * 0.72f + valB * 0.28f
                            if (score > bestScore && sat > 0.20f) {
                                bestScore = score
                                bestColor = px
                            }
                        }
                    }
                    x += stepX
                }
                y += stepY
            }

            if (bestScore < 0f && count > 0) {
                bestColor = Color.rgb(
                    (sumR / count).toInt().coerceIn(0, 255),
                    (sumG / count).toInt().coerceIn(0, 255),
                    (sumB / count).toInt().coerceIn(0, 255)
                )
            }

            Color.colorToHSV(bestColor, hsv)
            if (hsv[1] < 0.14f) {
                Color.WHITE
            } else {
                // Garante boa leitura sobre fundo AMOLED #000000
                hsv[1] = hsv[1].coerceIn(0.30f, 0.85f)
                hsv[2] = hsv[2].coerceAtLeast(0.86f)
                Color.HSVToColor(hsv)
            }
        } catch (_: Exception) {
            Color.WHITE
        }
    }
}
