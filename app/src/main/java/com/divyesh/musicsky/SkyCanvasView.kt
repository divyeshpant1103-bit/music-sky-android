package com.divyesh.musicsky

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Interactive full Music Sky — port of SkyView from Sky.swift
class SkyCanvasView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE8E8FF.toInt()
    }
    private val dash = DashPathEffect(floatArrayOf(7f, 6f), 0f)
    private val handler = Handler(Looper.getMainLooper())

    private var selected: String? = null
    private var target: String? = null
    private var running = false

    private var graphScale = 1f
    private var graphOffsetX = 0f
    private var graphOffsetY = 0f

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            val snap = SkyStore.snapshot(context)
            val shown = visibleSet(snap)
            SkyStore.stepPhysics(shown)
            invalidate()
            handler.postDelayed(this, 33L)
        }
    }

    fun start() {
        if (running) return
        running = true
        SkyStore.load(context)
        handler.post(ticker)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(ticker)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun visibleSet(snap: SkySnapshot): Set<String> {
        val top = snap.stars.sortedByDescending { it.plays }.take(8).map { it.name }
        val route = SkyStore.shortestPath(snap.links, selected, target)
        return buildSet {
            addAll(top)
            snap.current?.let { add(it) }
            snap.previous?.let { add(it) }
            selected?.let { add(it) }
            target?.let { add(it) }
            addAll(route)
            addAll(SkyStore.goldArtists)
        }
    }

    private fun spotOf(star: Star, idx: Int, timeSec: Double): PointF {
        val t = timeSec * 0.8 + idx
        return PointF(
            (star.x + sin(t) * 3.0).toFloat(),
            (star.y + cos(t) * 3.0).toFloat()
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val dp = resources.displayMetrics.density
        canvas.drawColor(0xFF12132B.toInt())

        val snap = SkyStore.snapshot(context)
        val shown = visibleSet(snap)
        val steps = SkyStore.shortestPath(snap.links, selected, target)
        val nowMs = System.currentTimeMillis()
        val timeSec = nowMs / 1000.0

        // Fit 680x460 graph coordinate space into upper portion of portrait screen
        val pad = 8f * dp
        val availW = w - pad * 2f
        val availH = h * 0.56f
        graphScale = minOf(availW / 680f, availH / 400f)
        graphOffsetX = (w - 680f * graphScale) / 2f
        graphOffsetY = h * 0.08f

        // Background twinkling dots
        paint.shader = null
        paint.style = Paint.Style.FILL
        for (n in 0 until 60) {
            val glow = (0.25 + 0.2 * sin(timeSec * 2.0 + n)).toFloat()
            paint.color = Color.argb((glow * 255).toInt(), 255, 255, 255)
            val sx = ((n * 137) % 680) / 680f * w
            val sy = ((n * 89) % 400) / 400f * h
            canvas.drawCircle(sx, sy, 1.2f * dp, paint)
        }

        // Header path indicator when two stars are picked
        if (target != null) {
            textPaint.textSize = 13.5f * dp
            textPaint.color = 0xFFFFD700.toInt()
            textPaint.textAlign = Paint.Align.CENTER
            val msg = if (steps.isEmpty()) "No path between these two yet" else steps.joinToString(" → ")
            canvas.drawText(msg, w / 2f, graphOffsetY - 12f * dp, textPaint)
        }

        canvas.save()
        canvas.translate(graphOffsetX, graphOffsetY)
        canvas.scale(graphScale, graphScale)

        val idxMap = HashMap<String, Int>(snap.stars.size)
        val spots = HashMap<String, PointF>(snap.stars.size)
        snap.stars.forEachIndexed { i, s ->
            idxMap[s.name] = i
            if (s.name in shown) spots[s.name] = spotOf(s, i, timeSec)
        }

        // Links
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (link in snap.links) {
            if (link.a !in shown || link.b !in shown) continue
            val a = spots[link.a] ?: continue
            val b = spots[link.b] ?: continue
            val xi = steps.indexOf(link.a)
            val yi = steps.indexOf(link.b)
            val onRoute = xi >= 0 && yi >= 0 && abs(xi - yi) == 1
            val picked = link.a == selected || link.b == selected
            val jump = (link.a == snap.previous && link.b == snap.current) ||
                (link.b == snap.previous && link.a == snap.current)
            if (!jump && !picked && !onRoute && link.count < 2) continue
            paint.pathEffect = if (jump) dash else null
            paint.color = when {
                onRoute -> 0xFFFFD700.toInt()
                jump -> 0xFF1DB954.toInt()
                else -> 0xFF7C7FD0.toInt()
            }
            paint.strokeWidth = if (onRoute) 6f else minOf(8f, 1f + link.count)
            canvas.drawLine(a.x, a.y, b.x, b.y, paint)
        }
        paint.pathEffect = null

        // Stars
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 14f
        textPaint.color = 0xFFE8E8FF.toInt()
        for (s in snap.stars) {
            if (s.name !in shown) continue
            val c = spots[s.name] ?: continue
            var r = SkyStore.starRadius(s.plays, 14f, 4f, 36f)
            val fresh = s.name == snap.newStar && nowMs < snap.newUntilMs
            if (fresh || s.name == snap.current) {
                val beat = sin(timeSec * 5.0).toFloat()
                paint.style = Paint.Style.FILL
                paint.color = DrawHelpers.withAlpha(
                    if (fresh) 0xFF1DB954.toInt() else 0xFFFFFFFF.toInt(),
                    0.22f
                )
                canvas.drawCircle(c.x, c.y, r + 10f + beat * 4f, paint)
            }
            if (s.name == selected) r += 2f
            DrawHelpers.drawCoverStar(
                canvas, paint, snap.covers[s.name],
                c.x, c.y, r,
                if (fresh) 0xFF1DB954.toInt() else (snap.colors[s.name] ?: 0xFF9A9DC0.toInt()),
                1f, 1f
            )
            if (s.name in SkyStore.goldArtists) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 4f
                paint.color = 0xFFFFD700.toInt()
                canvas.drawCircle(c.x, c.y, r + 6f, paint)
            }
            canvas.drawText(s.name, c.x, c.y + r + 15f, textPaint)
        }

        // Shooting star
        val from = spots[snap.previous]
        val to = spots[snap.current]
        val progress = (nowMs - snap.shotAtMs) / 1200.0
        if (from != null && to != null && progress in 0.0..1.0) {
            DrawHelpers.drawShootingStar(canvas, paint, from, to, progress, 1f)
        }

        if (snap.stars.isEmpty()) {
            textPaint.textSize = 18f
            textPaint.color = 0xFFE8E8FF.toInt()
            canvas.drawText("Play something on Spotify to light the first star.", 340f, 210f, textPaint)
        }
        canvas.restore()

        // Album -> song tree panel below the constellation when one star is selected
        val infoTop = graphOffsetY + 410f * graphScale + 12f * dp
        val statusHeight = 68f * dp
        val statusTop = h - statusHeight - 16f * dp

        if (target == null && selected != null) {
            snap.stars.find { it.name == selected }?.let { star ->
                drawTreeCard(canvas, dp, 16f * dp, infoTop, w - 32f * dp, statusTop - infoTop - 12f * dp, star)
            }
        }

        // Bottom status bar
        paint.style = Paint.Style.FILL
        paint.color = 0xFF1E2042.toInt()
        canvas.drawRoundRect(
            RectF(16f * dp, statusTop, w - 16f * dp, statusTop + statusHeight),
            14f * dp, 14f * dp, paint
        )
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 13.5f * dp
        textPaint.color = 0xFFE8E8FF.toInt()
        val nowLine = if (snap.lastSong.isBlank()) "Waiting for a song" else "Now playing: ${snap.lastSong}"
        canvas.drawText(
            if (nowLine.length > 40) nowLine.take(39) + "…" else nowLine,
            30f * dp, statusTop + 26f * dp, textPaint
        )
        textPaint.textSize = 11.5f * dp
        textPaint.color = 0xFFA5A8D6.toInt()
        val todayCount = SkyStore.newArtistsToday(context)
        canvas.drawText(
            "$todayCount new today · Tap 1 star for tree, 2 for a path",
            30f * dp, statusTop + 48f * dp, textPaint
        )
    }

    private fun drawTreeCard(
        canvas: Canvas,
        dp: Float,
        x: Float,
        y: Float,
        w: Float,
        maxH: Float,
        star: Star
    ) {
        if (maxH < 48f * dp) return
        val lines = mutableListOf(star.name)
        val albums = star.albums.keys.sorted()
        albums.forEachIndexed { i, album ->
            val lastAlbum = i == albums.lastIndex
            lines.add((if (lastAlbum) "└─ " else "├─ ") + album)
            val songs = (star.albums[album] ?: emptyMap()).entries.sortedBy { it.key }
            songs.forEachIndexed { j, (song, count) ->
                val branch = if (j == songs.lastIndex) "└─ " else "├─ "
                lines.add((if (lastAlbum) "    " else "│   ") + "$branch$song ×$count")
            }
        }
        val lineH = 18f * dp
        val maxLines = ((maxH - 20f * dp) / lineH).toInt().coerceAtLeast(2)
        val shownLines = if (lines.size > maxLines) {
            lines.take(maxLines - 1) + "…and more"
        } else lines

        val cardH = shownLines.size * lineH + 20f * dp
        paint.style = Paint.Style.FILL
        paint.color = 0xFF1E2042.toInt()
        canvas.drawRoundRect(RectF(x, y, x + w, y + cardH), 14f * dp, 14f * dp, paint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 12f * dp
        textPaint.color = 0xFFE8E8FF.toInt()
        shownLines.forEachIndexed { i, line ->
            val short = if (line.length > 44) line.take(43) + "…" else line
            canvas.drawText(short, x + 14f * dp, y + 22f * dp + i * lineH, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_DOWN) return true
        val gx = (event.x - graphOffsetX) / graphScale
        val gy = (event.y - graphOffsetY) / graphScale
        val snap = SkyStore.snapshot(context)
        val shown = visibleSet(snap)
        val timeSec = System.currentTimeMillis() / 1000.0
        val hit = snap.stars.withIndex().firstOrNull { (i, s) ->
            if (s.name !in shown) return@firstOrNull false
            val c = spotOf(s, i, timeSec)
            val r = SkyStore.starRadius(s.plays, 14f, 4f, 36f)
            hypot(gx - c.x, gy - c.y) <= r + 14f
        }?.value?.name

        if (hit != null && selected != null && target == null && hit != selected) {
            target = hit
        } else {
            selected = if (hit == selected) null else hit
            target = null
        }
        invalidate()
        return true
    }
}
