package com.divyesh.musicsky

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF

object DrawHelpers {
    private val clipPath = Path()
    private val dstRect = RectF()

    fun withAlpha(color: Int, alpha01: Float): Int {
        val a = (alpha01.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    // Round album-cover star with colored glow and ring (mirrors coverStar in Sky.swift)
    fun drawCoverStar(
        canvas: Canvas,
        paint: Paint,
        bitmap: Bitmap?,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        alpha01: Float = 1f,
        dp: Float = 1f
    ) {
        paint.shader = null
        paint.style = Paint.Style.FILL

        paint.color = withAlpha(color, 0.12f * alpha01)
        canvas.drawCircle(cx, cy, r + 9f * dp, paint)

        paint.color = withAlpha(color, 0.25f * alpha01)
        canvas.drawCircle(cx, cy, r + 5f * dp, paint)

        paint.color = withAlpha(color, alpha01)
        canvas.drawCircle(cx, cy, r, paint)

        if (bitmap != null && !bitmap.isRecycled) {
            canvas.save()
            clipPath.reset()
            clipPath.addCircle(cx, cy, r, Path.Direction.CW)
            canvas.clipPath(clipPath)
            dstRect.set(cx - r, cy - r, cx + r, cy + r)
            paint.color = Color.WHITE
            paint.alpha = (alpha01.coerceIn(0f, 1f) * 255f).toInt()
            canvas.drawBitmap(bitmap, null, dstRect, paint)
            canvas.restore()
            paint.alpha = 255
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * dp
        paint.color = withAlpha(color, alpha01)
        canvas.drawCircle(cx, cy, r, paint)
    }

    // 14-dot bright head with fading tail (mirrors shootingStar in Sky.swift)
    fun drawShootingStar(
        canvas: Canvas,
        paint: Paint,
        from: PointF,
        to: PointF,
        progress: Double,
        dotScale: Float = 1f
    ) {
        if (progress < 0.0 || progress >= 1.0) return
        paint.shader = null
        paint.style = Paint.Style.FILL
        for (n in 0 until 14) {
            val t = (progress - n * 0.025).toFloat()
            if (t < 0f) break
            val fade = 1f - n / 14f
            paint.color = Color.argb((fade * 255f).toInt(), 255, 255, 255)
            val px = from.x + (to.x - from.x) * t
            val py = from.y + (to.y - from.y) * t
            canvas.drawCircle(px, py, 5f * fade * dotScale, paint)
        }
    }
}
