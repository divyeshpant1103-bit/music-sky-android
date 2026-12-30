package com.divyesh.musicsky

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import java.util.Calendar
import kotlin.math.hypot
import kotlin.math.cos
import kotlin.math.sin

class ConstellationWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = ConstellationEngine()

    inner class ConstellationEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8E8FF.toInt()
            textAlign = Paint.Align.CENTER
        }
        private val linkPath = Path()
        private val pillRect = RectF()
        private val spots = HashMap<String, PointF>()
        private val cloudShaderCache = HashMap<Int, RadialGradient>()

        private var visible = false
        private var frame = 0
        private var cachedWidth = 0
        private var cachedHeight = 0
        private var bgGradient: LinearGradient? = null
        private var cachedPhoto: Bitmap? = null
        private var cachedPhotoMtime = -1L
        private var cachedPhotoSize = Pair(0, 0)

        // Tap a cover to pop it
        private val hitRadius = HashMap<String, Float>()
        private var popped: String? = null
        private var poppedAt = 0L
        private var downX = 0f
        private var downY = 0f

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (event.action == MotionEvent.ACTION_DOWN) {
                downX = event.x
                downY = event.y
            }
            if (event.action != MotionEvent.ACTION_UP) return
            val dp = resources.displayMetrics.density
            // Ignore swipes between home screens and long presses
            if (hypot(event.x - downX, event.y - downY) > 12f * dp) return
            if (event.eventTime - event.downTime > 350L) return
            val hit = spots.entries.firstOrNull { (name, c) ->
                hypot(event.x - c.x, event.y - c.y) <= (hitRadius[name] ?: 0f) + 10f * dp
            }?.key
            popped = if (hit == popped) null else hit
            poppedAt = System.currentTimeMillis()
            drawFrame(SkyStore.snapshot(applicationContext), poppedAt)
        }

        private val powerManager by lazy {
            getSystemService(Context.POWER_SERVICE) as PowerManager
        }

        private val drawLoop = object : Runnable {
            override fun run() {
                if (!visible) return
                frame++
                val nowMs = System.currentTimeMillis()
                val shooting = (nowMs - SkyStore.shotAtMs) < 1300L
                val powerSave = powerManager.isPowerSaveMode
                if (popped != null && nowMs - poppedAt > 4000L) popped = null
                // 10 FPS idle drift, 30 FPS during shooting star; pause motion in Power Saver
                if ((!powerSave && (frame % 3 == 0 || shooting)) || (powerSave && frame == 1)) {
                    drawFrame(SkyStore.snapshot(applicationContext), nowMs)
                }
                handler.postDelayed(this, if (powerSave) 2000L else 33L)
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            handler.removeCallbacks(drawLoop)
            if (visible) {
                frame = 0
                SkyStore.load(applicationContext)
                drawFrame(SkyStore.snapshot(applicationContext), System.currentTimeMillis())
                handler.postDelayed(drawLoop, 33L)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            cachedWidth = width
            cachedHeight = height
            bgGradient = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                0xFF0A0B1E.toInt(), 0xFF1A1540.toInt(),
                Shader.TileMode.CLAMP
            )
            if (visible) {
                drawFrame(SkyStore.snapshot(applicationContext), System.currentTimeMillis())
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(drawLoop)
            super.onSurfaceDestroyed(holder)
        }

        private fun getCustomBgScaled(w: Int, h: Int): Bitmap? {
            val file = SkyStore.customBgFile(applicationContext)
            if (!file.exists()) {
                cachedPhoto = null
                cachedPhotoMtime = -1L
                return null
            }
            val mtime = file.lastModified()
            if (cachedPhoto != null && cachedPhotoMtime == mtime && cachedPhotoSize == Pair(w, h)) {
                return cachedPhoto
            }
            return runCatching {
                val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return null
                // Center-crop to screen dimensions once, avoiding per-frame scaling
                val srcRatio = decoded.width.toFloat() / decoded.height.toFloat()
                val dstRatio = w.toFloat() / h.toFloat()
                val cropRect = if (srcRatio > dstRatio) {
                    val cropW = (decoded.height * dstRatio).toInt()
                    val left = (decoded.width - cropW) / 2
                    Rect(left, 0, left + cropW, decoded.height)
                } else {
                    val cropH = (decoded.width / dstRatio).toInt()
                    val top = (decoded.height - cropH) / 2
                    Rect(0, top, decoded.width, top + cropH)
                }
                val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(result)
                c.drawBitmap(decoded, cropRect, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                if (decoded !== result) decoded.recycle()
                cachedPhoto = result
                cachedPhotoMtime = mtime
                cachedPhotoSize = Pair(w, h)
                result
            }.getOrNull()
        }

        private fun drawFrame(snap: SkySnapshot, nowMs: Long) {
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas() ?: return
                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
                val dp = resources.displayMetrics.density
                val prefs = getSharedPreferences(SkyStore.PREFS_NAME, Context.MODE_PRIVATE)
                val usePhoto = prefs.getString(SkyStore.KEY_BG_MODE, "sky") == "photo"
                val photoDim = prefs.getInt(SkyStore.KEY_PHOTO_DIM, 95).coerceIn(0, 220)
                val showPill = prefs.getBoolean(SkyStore.KEY_SHOW_PILL, true)
                val showLabels = prefs.getBoolean(SkyStore.KEY_SHOW_LABELS, true)

                textPaint.textSize = 11.5f * dp

                // 1. Background: user's chosen wallpaper photo OR Mac night-sky gradient
                val bgPhoto = if (usePhoto) getCustomBgScaled(canvas.width, canvas.height) else null
                paint.shader = null
                paint.style = Paint.Style.FILL
                if (bgPhoto != null) {
                    canvas.drawBitmap(bgPhoto, 0f, 0f, null)
                    if (photoDim > 0) {
                        paint.color = Color.argb(photoDim, 10, 11, 30)
                        canvas.drawRect(0f, 0f, w, h, paint)
                    }
                } else {
                    if (bgGradient == null || cachedWidth != canvas.width || cachedHeight != canvas.height) {
                        cachedWidth = canvas.width
                        cachedHeight = canvas.height
                        bgGradient = LinearGradient(
                            0f, 0f, 0f, h,
                            0xFF0A0B1E.toInt(), 0xFF1A1540.toInt(),
                            Shader.TileMode.CLAMP
                        )
                    }
                    paint.shader = bgGradient
                    canvas.drawRect(0f, 0f, w, h, paint)
                    paint.shader = null
                }

                // 2. 260 deterministic background stars (lighter when over a custom photo)
                val starBoost = if (bgPhoto != null) 0.55f else 1f
                for (n in 0 until 260) {
                    val alpha = (0.25f + (n % 5) * 0.12f) * starBoost
                    paint.color = Color.argb((alpha * 255).toInt(), 255, 255, 255)
                    val r = (if (n % 9 == 0) 1.5f else 0.85f) * dp
                    val sx = ((n * 7919) % 1009) / 1009f * w
                    val sy = ((n * 6271) % 997) / 997f * h
                    canvas.drawCircle(sx, sy, r, paint)
                }

                // 3. The 25 most recently played artists
                val recent = snap.stars.sortedByDescending { it.lastSeenMs }.take(25)
                if (recent.isEmpty()) {
                    if (showPill) {
                        drawPill(canvas, w, h * 0.82f, dp, "Play a song on Spotify ✦")
                    }
                    return
                }

                val minX = recent.minOf { it.x }
                val maxX = recent.maxOf { it.x }
                val minY = recent.minOf { it.y }
                val maxY = recent.maxOf { it.y }
                val spanX = maxOf(1.0, maxX - minX)
                val spanY = maxOf(1.0, maxY - minY)

                val timeSec = nowMs / 1000.0
                spots.clear()
                recent.forEachIndexed { i, s ->
                    val drift = timeSec * 0.35 + i * 1.7
                    // Portrait-friendly safe area: leaves room at top for lock-screen clock
                    val px = w * (0.14f + 0.72f * ((s.x - minX) / spanX).toFloat()) +
                        (sin(drift) * 9.0 * dp).toFloat()
                    val py = h * (0.22f + 0.50f * ((s.y - minY) / spanY).toFloat()) +
                        (cos(drift * 0.8) * 7.5 * dp).toFloat()
                    spots[s.name] = PointF(px, py)
                }

                // 4. Soft clouds
                val cloudRadius = 115f * dp
                paint.style = Paint.Style.FILL
                for (s in recent) {
                    val c = spots[s.name] ?: continue
                    val col = snap.colors[s.name] ?: 0xFF6A6FA8.toInt()
                    val inner = DrawHelpers.withAlpha(col, if (bgPhoto != null) 0.06f else 0.09f)
                    paint.shader = RadialGradient(
                        c.x, c.y, cloudRadius,
                        inner, Color.TRANSPARENT, Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(c.x, c.y, cloudRadius, paint)
                }
                paint.shader = null

                // 5. Curved links; green for latest jump
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                for (link in snap.links) {
                    val jump = (link.a == snap.previous && link.b == snap.current) ||
                        (link.b == snap.previous && link.a == snap.current)
                    if (!jump && link.count < 2) continue
                    val a = spots[link.a] ?: continue
                    val b = spots[link.b] ?: continue
                    linkPath.reset()
                    linkPath.moveTo(a.x, a.y)
                    linkPath.quadTo(
                        (a.x + b.x) / 2f + (b.y - a.y) * 0.12f,
                        (a.y + b.y) / 2f - (b.x - a.x) * 0.12f,
                        b.x, b.y
                    )
                    paint.strokeWidth = (if (jump) 3.2f else 1.4f) * dp
                    paint.color = if (jump) 0xFF1DB954.toInt() else DrawHelpers.withAlpha(0xFF969BEB.toInt(), 0.48f)
                    canvas.drawPath(linkPath, paint)
                }

                // 6. Artist cover stars
                val fourteenDaysMs = 14L * 86400_000L
                for (s in recent) {
                    val c = spots[s.name] ?: continue
                    val playing = s.name == snap.current
                    val base = (if (playing) 34f else SkyStore.starRadius(s.plays, 11f, 3f, 24f)) * dp
                    hitRadius[s.name] = base
                    val r = if (s.name == popped) base * 1.6f else base
                    val old = (nowMs - s.lastSeenMs) > fourteenDaysMs
                    val alpha01 = if (old && !playing) 0.45f else 1f
                    val col = if (playing) 0xFF1DB954.toInt() else (snap.colors[s.name] ?: 0xFF9A9DC0.toInt())

                    if (playing) {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 1.5f * dp
                        paint.color = 0xFF1DB954.toInt()
                        canvas.drawCircle(c.x, c.y, r + 10f * dp, paint)
                        canvas.drawCircle(c.x, c.y, r + 20f * dp, paint)
                    }

                    DrawHelpers.drawCoverStar(
                        canvas = canvas,
                        paint = paint,
                        bitmap = snap.covers[s.name],
                        cx = c.x,
                        cy = c.y,
                        r = r,
                        color = col,
                        alpha01 = alpha01,
                        dp = dp * 0.8f
                    )

                    if (showLabels) {
                        val label = if (s.name.length > 18) s.name.take(17) + "…" else s.name
                        textPaint.alpha = (alpha01 * 255).toInt()
                        canvas.drawText(
                            label,
                            c.x,
                            c.y + r + (if (playing) 30f else 15f) * dp,
                            textPaint
                        )
                    }
                }
                textPaint.alpha = 255

                // 7. Shooting star across latest jump
                val from = spots[snap.previous]
                val to = spots[snap.current]
                val progress = (nowMs - snap.shotAtMs) / 1200.0
                if (from != null && to != null && progress in 0.0..1.0) {
                    DrawHelpers.drawShootingStar(canvas, paint, from, to, progress, dp * 0.8f)
                }

                // Sunday: the week in one line
                if (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) {
                    textPaint.alpha = 220
                    canvas.drawText(SkyStore.weeklyRecap(applicationContext), w / 2f, h * 0.17f, textPaint)
                }
                recent.find { it.name == popped }?.let { drawCard(canvas, w, h, dp, it) }

                // 8. Floating now-playing pill
                if (showPill && snap.lastSong.isNotBlank() && snap.lastArtist.isNotBlank()) {
                    val label = "♪  ${snap.lastSong} — ${snap.lastArtist}"
                    val trimmed = if (label.length > 42) label.take(41) + "…" else label
                    drawPill(canvas, w, h * 0.83f, dp, trimmed)
                }
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }

        // The popped artist's most played songs
        private fun drawCard(canvas: Canvas, w: Float, h: Float, dp: Float, star: Star) {
            val songs = star.albums.values.flatMap { it.entries }.sortedByDescending { it.value }.take(4)
            val lines = listOf("${star.name} · ${star.plays} plays") + songs.map { "♪ ${it.key} ×${it.value}" }
            val lineH = 22f * dp
            val top = h * 0.77f - lines.size * lineH
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = DrawHelpers.withAlpha(0xFF1E2042.toInt(), 0.95f)
            pillRect.set(24f * dp, top, w - 24f * dp, top + lines.size * lineH + 16f * dp)
            canvas.drawRoundRect(pillRect, 16f * dp, 16f * dp, paint)
            textPaint.alpha = 255
            lines.forEachIndexed { i, line ->
                val short = if (line.length > 36) line.take(35) + "…" else line
                canvas.drawText(short, w / 2f, top + 24f * dp + i * lineH, textPaint)
            }
        }

        private fun drawPill(canvas: Canvas, w: Float, centerY: Float, dp: Float, text: String) {
            val tw = textPaint.measureText(text)
            val padX = 18f * dp
            val halfH = 17f * dp
            pillRect.set(w / 2f - tw / 2f - padX, centerY - halfH, w / 2f + tw / 2f + padX, centerY + halfH)
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = DrawHelpers.withAlpha(0xFF12132B.toInt(), 0.90f)
            canvas.drawRoundRect(pillRect, halfH, halfH, paint)
            val fm = textPaint.fontMetrics
            val baseline = centerY - (fm.ascent + fm.descent) / 2f
            textPaint.alpha = 255
            canvas.drawText(text, w / 2f, baseline, textPaint)
        }
    }
}
