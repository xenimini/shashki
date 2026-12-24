package com.example.kad2m

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

class Car(
    var lane: Int,
    var x: Float,
    var y: Float,
    var speed: Float,
    val width: Float,
    val height: Float,
    var bitmap: Bitmap? = null,
    val isPlayer: Boolean = false
) {
    var targetLane = lane
    var targetX = x

    fun getHitRect(): RectF {
        val insetX = width * 0.12f
        val insetY = height * 0.12f
        return RectF(x + insetX, y + insetY, x + width - insetX, y + height - insetY)
    }

    fun update(dt: Float) {
        y += speed * dt
        if (isPlayer) {
            x += (targetX - x) * 8f * dt
            if (kotlin.math.abs(targetX - x) < 2f) x = targetX
        }
    }

    fun draw(canvas: Canvas, paint: Paint) {
        bitmap?.let {
            val dst = RectF(x, y, x + width, y + height)
            canvas.drawBitmap(it, null, dst, paint)
        }
    }

    companion object {
        fun loadBitmap(context: Context, resId: Int, targetWidth: Int): Bitmap {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, options)
            options.inSampleSize = calculateInSampleSize(options, targetWidth)
            options.inJustDecodeBounds = false
            return BitmapFactory.decodeResource(context.resources, resId, options)
        }

        private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int): Int {
            val width = options.outWidth
            var inSampleSize = 1
            if (width > reqWidth) {
                val halfWidth = width / 2
                while (halfWidth / inSampleSize >= reqWidth) inSampleSize *= 2
            }
            return inSampleSize
        }
    }
}