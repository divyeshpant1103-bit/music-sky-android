package com.divyesh.musicsky

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

// Draws your top 15 artists as a picture and opens the share sheet
object ShareSky {
    fun share(activity: Activity) {
        val snap = SkyStore.snapshot(activity)
        val stars = snap.stars.sortedByDescending { it.plays }.take(15)
        val bmp = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFF12132B.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8E8FF.toInt()
            textAlign = Paint.Align.CENTER
        }
        for (n in 0 until 160) {
            paint.color = DrawHelpers.withAlpha(0xFFFFFFFF.toInt(), 0.2f + (n % 5) * 0.1f)
            canvas.drawCircle((n * 7919 % 1009) / 1009f * 1080, (n * 6271 % 997) / 997f * 1350, 2f, paint)
        }

        // A spiral keeps the covers from overlapping: favourite in the middle
        val spots = stars.mapIndexed { i, s ->
            val angle = i * 2.4
            val distance = 120 * kotlin.math.sqrt(i.toDouble())
            s.name to PointF(
                (540 + distance * kotlin.math.cos(angle)).toFloat(),
                (640 + distance * 1.1 * kotlin.math.sin(angle)).toFloat()
            )
        }.toMap()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = 0x887C7FD0.toInt()
        for (l in snap.links) {
            val a = spots[l.a] ?: continue
            val b = spots[l.b] ?: continue
            if (l.count >= 2) canvas.drawLine(a.x, a.y, b.x, b.y, paint)
        }
        text.textSize = 26f
        for (s in stars) {
            val c = spots[s.name] ?: continue
            val r = SkyStore.starRadius(s.plays, 32f, 6f, 70f)
            DrawHelpers.drawCoverStar(canvas, paint, snap.covers[s.name], c.x, c.y, r,
                snap.colors[s.name] ?: 0xFF9A9DC0.toInt(), 1f, 2f)
            val label = if (s.name.length > 18) s.name.take(17) + "…" else s.name
            canvas.drawText(label, c.x, c.y + r + 34f, text)
        }
        text.textSize = 56f
        canvas.drawText("✦ My Music Sky", 540f, 100f, text)
        text.textSize = 30f
        canvas.drawText("This week", 540f, 1260f, text)
        val recap = SkyStore.weeklyRecap(activity)
        canvas.drawText(if (recap.length > 60) recap.take(59) + "…" else recap, 540f, 1305f, text)

        val file = File(activity.cacheDir, ShareProvider.NAME)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = Uri.parse("content://${activity.packageName}.share/${ShareProvider.NAME}")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Music Sky", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(Intent.createChooser(send, "Share your sky"))
    }
}
