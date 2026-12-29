package com.divyesh.musicsky

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.widget.RemoteViews

// Transparent Home Screen widget — port of MiniSky from Sky.swift
class MiniSkyWidgetProvider : AppWidgetProvider() {
    companion object {
        // 2x of Mac MiniSky (260 x 180) = 520 x 360 (~750 KB ARGB_8888, safely under Binder 1 MB cap)
        private const val W = 520f
        private const val H = 360f
        private const val S = 2f

        fun updateAll(context: Context) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, MiniSkyWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val bitmap = renderMiniSky(appCtx)
            for (id in ids) {
                val views = RemoteViews(appCtx.packageName, R.layout.widget_mini_sky)
                views.setImageViewBitmap(R.id.mini_sky_image, bitmap)
                val openSky = Intent(appCtx, SkyActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pi = PendingIntent.getActivity(
                    appCtx, id, openSky,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.mini_sky_root, pi)
                mgr.updateAppWidget(id, views)
            }
        }

        private fun renderMiniSky(context: Context): Bitmap {
            val snap = SkyStore.snapshot(context)
            val bmp = Bitmap.createBitmap(W.toInt(), H.toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE8E8FF.toInt()
                textSize = 11f * S
                textAlign = Paint.Align.CENTER
            }

            // Before any song plays, show your most played artist
            val now = snap.current ?: snap.stars.maxByOrNull { it.plays }?.name
            if (now == null) {
                paint.style = Paint.Style.FILL
                paint.color = DrawHelpers.withAlpha(0xFF12132B.toInt(), 0.88f)
                canvas.drawRoundRect(
                    RectF(20f * S, 70f * S, 240f * S, 102f * S),
                    16f * S, 16f * S, paint
                )
                textPaint.textSize = 12f * S
                val fm = textPaint.fontMetrics
                val baseY = 86f * S - (fm.ascent + fm.descent) / 2f
                canvas.drawText("Play a song on Spotify ✦", 130f * S, baseY, textPaint)
                return bmp
            }

            val linked = snap.links
                .filter { it.a == now || it.b == now }
                .sortedByDescending { it.count }
                .map { if (it.a == now) it.b else it.a }
            var names = linked.take(3).toMutableList()
            val last = snap.previous
            if (last != null && last != now && !names.contains(last)) {
                names = (listOf(last) + names.take(2)).toMutableList()
            }

            val centre = PointF(130f * S, 76f * S)
            val spots = listOf(
                PointF(50f * S, 36f * S),
                PointF(212f * S, 40f * S),
                PointF(130f * S, 140f * S)
            )
            val dash = DashPathEffect(floatArrayOf(5f * S, 4f * S), 0f)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * S
            for (i in 0 until minOf(names.size, spots.size)) {
                val name = names[i]
                val at = spots[i]
                val jump = name == snap.previous
                paint.color = if (jump) 0xFF1DB954.toInt() else 0xFF7C7FD0.toInt()
                paint.pathEffect = if (jump) dash else null
                canvas.drawLine(centre.x, centre.y, at.x, at.y, paint)
            }
            paint.pathEffect = null

            for (i in 0 until minOf(names.size, spots.size)) {
                val name = names[i]
                val at = spots[i]
                drawMiniStar(canvas, paint, textPaint, snap, name, at.x, at.y, 14f * S, snap.colors[name] ?: 0xFF9A9DC0.toInt())
            }
            drawMiniStar(canvas, paint, textPaint, snap, now, centre.x, centre.y, 22f * S, 0xFF1DB954.toInt())
            return bmp
        }

        private fun drawMiniStar(
            canvas: Canvas,
            paint: Paint,
            textPaint: Paint,
            snap: SkySnapshot,
            name: String,
            cx: Float,
            cy: Float,
            r: Float,
            color: Int
        ) {
            DrawHelpers.drawCoverStar(canvas, paint, snap.covers[name], cx, cy, r, color, 1f, S * 0.65f)
            val short = if (name.length > 16) name.take(15) + "…" else name
            val tw = textPaint.measureText(short)
            val top = cy + r + 3f * S
            val bot = top + 16f * S
            paint.style = Paint.Style.FILL
            paint.color = DrawHelpers.withAlpha(0xFF12132B.toInt(), 0.88f)
            canvas.drawRoundRect(
                RectF(cx - tw / 2f - 5f * S, top, cx + tw / 2f + 5f * S, bot),
                8f * S, 8f * S, paint
            )
            val fm = textPaint.fontMetrics
            val baseline = (top + bot) / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(short, cx, baseline, textPaint)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateAll(context)
    }
}
