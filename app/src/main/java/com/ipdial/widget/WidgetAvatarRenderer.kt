package com.ipdial.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import kotlin.math.abs

object WidgetAvatarRenderer {

    private val palette = intArrayOf(
        0xFF1D6FE8.toInt(),
        0xFF15803D.toInt(),
        0xFFEA580C.toInt(),
        0xFF7E22CE.toInt(),
        0xFF0F766E.toInt(),
        0xFFBE123C.toInt()
    )

    fun renderContactAvatarBitmap(
        context: Context,
        name: String,
        photoUriString: String,
        sizePx: Int = 96
    ): Bitmap {
        val clampedSize = sizePx.coerceIn(48, 128)
        if (photoUriString.isNotBlank()) {
            decodeCircularPhotoBitmap(context, photoUriString, clampedSize)?.let { return it }
        }
        return renderInitialsBitmap(name, clampedSize)
    }

    private fun decodeCircularPhotoBitmap(
        context: Context,
        photoUriString: String,
        sizePx: Int
    ): Bitmap? {
        return try {
            val uri = Uri.parse(photoUriString)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while (srcW / sampleSize > sizePx * 2 && srcH / sampleSize > sizePx * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
            canvas.drawOval(rect, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)

            val minSide = minOf(decoded.width, decoded.height)
            val left = (decoded.width - minSide) / 2
            val top = (decoded.height - minSide) / 2
            val srcRect = Rect(left, top, left + minSide, top + minSide)
            canvas.drawBitmap(decoded, srcRect, Rect(0, 0, sizePx, sizePx), paint)
            if (decoded != output) {
                decoded.recycle()
            }
            output
        } catch (_: Throwable) {
            null
        }
    }

    private fun renderInitialsBitmap(name: String, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bgColor = palette[abs(name.hashCode()) % palette.size]
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, bgPaint)

        val initials = extractInitials(name)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = sizePx * 0.40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textMetrics = textPaint.fontMetrics
        val baselineY = sizePx / 2f - (textMetrics.ascent + textMetrics.descent) / 2f
        canvas.drawText(initials, sizePx / 2f, baselineY, textPaint)
        return bitmap
    }

    internal fun extractInitials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
        }
    }
}
