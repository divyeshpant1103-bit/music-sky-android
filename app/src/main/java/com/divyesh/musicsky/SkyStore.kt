package com.divyesh.musicsky

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

data class Star(
    val name: String,
    var x: Double,
    var y: Double,
    var plays: Int,
    val firstSeenMs: Long,
    var lastSeenMs: Long,
    val albums: MutableMap<String, MutableMap<String, Int>> = mutableMapOf(),
    var artUrl: String? = null
)

data class Link(val a: String, val b: String, var count: Int)

data class DayStats(
    var dateMs: Long,
    var songs: Int = 0,
    val plays: MutableMap<String, Int> = mutableMapOf()
)

data class SkySnapshot(
    val stars: List<Star>,
    val links: List<Link>,
    val current: String?,
    val previous: String?,
    val newStar: String?,
    val newUntilMs: Long,
    val shotAtMs: Long,
    val lastSong: String,
    val lastArtist: String,
    val colors: Map<String, Int>,
    val covers: Map<String, Bitmap>
)

object SkyStore {
    const val PREFS_NAME = "music_sky_prefs"
    const val KEY_BG_MODE = "bg_mode"         // "sky" or "photo"
    const val KEY_PHOTO_DIM = "photo_dim"     // 0..200
    const val KEY_SHOW_PILL = "show_pill"
    const val KEY_SHOW_LABELS = "show_labels"

    private const val APPLE_EPOCH_OFFSET_SEC = 978307200.0 // 2001-01-01T00:00:00Z
    private val PALETTE = intArrayOf(
        0xFF8B7CF6.toInt(),
        0xFF4FC3F7.toInt(),
        0xFFF48FB1.toInt(),
        0xFFFFD166.toInt(),
        0xFFFF8A65.toInt(),
        0xFF80CBC4.toInt()
    )

    private val stars = mutableListOf<Star>()
    private val links = mutableListOf<Link>()
    private val covers = mutableMapOf<String, Bitmap>()
    private val downloadingUrls = mutableSetOf<String>()
    private val downloader = Executors.newSingleThreadExecutor()

    private var day: DayStats? = null
    private val history = mutableMapOf<String, MutableMap<String, Int>>() // date -> artist -> plays

    // Artists to ring in gold after a taste match
    @Volatile
    var goldArtists: Set<String> = emptySet()
    private var current: String? = null
    private var previous: String? = null
    private var newStar: String? = null
    private var newUntilMs: Long = 0L
    @Volatile
    var shotAtMs: Long = 0L
        private set
    private var lastTrackKey: String = ""
    private var lastSong: String = ""
    private var lastArtist: String = ""
    private var loaded = false

    @Volatile
    var version: Long = 0L
        private set

    private fun skyFile(context: Context) = File(context.filesDir, "sky.json")
    private fun backupFile(context: Context) = File(context.filesDir, "sky-backup.json")
    private fun coversDir(context: Context) = File(context.filesDir, "covers").apply { mkdirs() }
    fun customBgFile(context: Context) = File(context.filesDir, "custom_bg.jpg")

    private fun coverFile(context: Context, key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return File(coversDir(context), "$hex.png")
    }

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = skyFile(context)
        if (!file.exists()) return
        runCatching {
            parseAndApply(context.applicationContext, file.readText())
        }
    }

    @Synchronized
    fun importFromUri(context: Context, uri: Uri): Result<Pair<Int, Int>> = runCatching {
        val appCtx = context.applicationContext
        val text = appCtx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Could not read file")
        // Check the file before touching the current sky
        val check = JSONObject(text).getJSONArray("stars")
        for (i in 0 until check.length()) check.getJSONObject(i)
        load(appCtx)
        // Backup existing history before replacing
        val existing = skyFile(appCtx)
        if (existing.exists() && stars.isNotEmpty()) {
            existing.copyTo(backupFile(appCtx), overwrite = true)
        }
        stars.clear()
        links.clear()
        covers.clear()
        day = null
        history.clear()
        current = null
        previous = null
        newStar = null
        parseAndApply(appCtx, text)
        save(appCtx)
        version++
        MiniSkyWidgetProvider.updateAll(appCtx)
        Pair(stars.size, links.size)
    }

    @Synchronized
    fun exportToUri(context: Context, uri: Uri): Result<Unit> = runCatching {
        val appCtx = context.applicationContext
        load(appCtx)
        val json = buildJsonString()
        appCtx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
            ?: error("Could not write file")
    }

    private fun parseAndApply(context: Context, text: String) {
        val root = JSONObject(text)
        root.optJSONObject("day")?.let { d ->
            val plays = mutableMapOf<String, Int>()
            d.optJSONObject("plays")?.let { pObj ->
                val keys = pObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    plays[k] = pObj.optInt(k, 0)
                }
            }
            day = DayStats(
                dateMs = parseTimestampMs(d, "dateMs", "date"),
                songs = d.optInt("songs", 0),
                plays = plays
            )
        }

        root.optJSONObject("history")?.let { h ->
            h.keys().forEach { date ->
                val o = h.optJSONObject(date) ?: return@forEach
                val plays = mutableMapOf<String, Int>()
                o.keys().forEach { plays[it] = o.optInt(it, 0) }
                history[date] = plays
            }
        }

        val sArr = root.optJSONArray("stars") ?: JSONArray()
        for (i in 0 until sArr.length()) {
            val o = sArr.getJSONObject(i)
            val name = o.optString("name")
            if (name.isBlank()) continue
            val albums = mutableMapOf<String, MutableMap<String, Int>>()
            o.optJSONObject("albums")?.let { aObj ->
                val aKeys = aObj.keys()
                while (aKeys.hasNext()) {
                    val albumName = aKeys.next()
                    val songObj = aObj.optJSONObject(albumName) ?: continue
                    val songMap = mutableMapOf<String, Int>()
                    val sKeys = songObj.keys()
                    while (sKeys.hasNext()) {
                        val songName = sKeys.next()
                        songMap[songName] = songObj.optInt(songName, 1)
                    }
                    albums[albumName] = songMap
                }
            }
            val firstMs = parseTimestampMs(o, "firstSeenMs", "firstSeen")
            val lastMs = if (o.has("lastSeenMs") || o.has("lastSeen")) {
                parseTimestampMs(o, "lastSeenMs", "lastSeen")
            } else firstMs
            val artUrl = o.optString("art", "").ifBlank { null }
            stars.add(
                Star(
                    name = name,
                    x = o.optDouble("x", 340.0),
                    y = o.optDouble("y", 230.0),
                    plays = o.optInt("plays", 1).coerceAtLeast(1),
                    firstSeenMs = firstMs,
                    lastSeenMs = lastMs,
                    albums = albums,
                    artUrl = artUrl
                )
            )
            // Restore cached cover bitmap if present
            val cf = coverFile(context, name)
            if (cf.exists()) {
                BitmapFactory.decodeFile(cf.absolutePath)?.let { covers[name] = it }
            }
        }

        val lArr = root.optJSONArray("links") ?: JSONArray()
        for (i in 0 until lArr.length()) {
            val o = lArr.getJSONObject(i)
            val a = o.optString("a")
            val b = o.optString("b")
            if (a.isNotBlank() && b.isNotBlank()) {
                links.add(Link(a, b, o.optInt("count", 1).coerceAtLeast(1)))
            }
        }

        current = root.optString("current", "").ifBlank { null }
        previous = root.optString("previous", "").ifBlank { null }
        lastSong = root.optString("lastSong", "")
        lastArtist = root.optString("lastArtist", "")
    }

    // Accepts Android epoch-ms, Swift JSONEncoder Apple-epoch seconds, or ISO-8601 strings.
    private fun parseTimestampMs(obj: JSONObject, msKey: String, altKey: String): Long {
        if (obj.has(msKey) && !obj.isNull(msKey)) {
            return obj.optLong(msKey, System.currentTimeMillis())
        }
        if (!obj.has(altKey) || obj.isNull(altKey)) return System.currentTimeMillis()
        val raw = obj.opt(altKey) ?: return System.currentTimeMillis()
        return when (raw) {
            is Number -> {
                val v = raw.toDouble()
                when {
                    v > 1e11 -> v.toLong() // Unix milliseconds
                    v > 1.5e9 -> (v * 1000.0).toLong() // Unix seconds
                    else -> ((v + APPLE_EPOCH_OFFSET_SEC) * 1000.0).toLong() // Swift Date (since 2001)
                }
            }
            is String -> {
                val formats = arrayOf(
                    "yyyy-MM-dd'T'HH:mm:ss'Z'",
                    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
                )
                for (fmt in formats) {
                    runCatching {
                        val sdf = SimpleDateFormat(fmt, Locale.US)
                        sdf.timeZone = TimeZone.getTimeZone("UTC")
                        return sdf.parse(raw)?.time ?: System.currentTimeMillis()
                    }
                }
                System.currentTimeMillis()
            }
            else -> System.currentTimeMillis()
        }
    }

    private fun buildJsonString(): String {
        val root = JSONObject()
        day?.let { d ->
            val pObj = JSONObject()
            d.plays.forEach { (k, v) -> pObj.put(k, v) }
            root.put(
                "day", JSONObject()
                    .put("dateMs", d.dateMs)
                    .put("songs", d.songs)
                    .put("plays", pObj)
            )
        }
        val hObj = JSONObject()
        history.forEach { (date, plays) ->
            val o = JSONObject()
            plays.forEach { (artist, n) -> o.put(artist, n) }
            hObj.put(date, o)
        }
        root.put("history", hObj)
        val sArr = JSONArray()
        stars.forEach { s ->
            val albumsObj = JSONObject()
            s.albums.forEach { (album, songs) ->
                val songsObj = JSONObject()
                songs.forEach { (song, count) -> songsObj.put(song, count) }
                albumsObj.put(album, songsObj)
            }
            sArr.put(
                JSONObject()
                    .put("name", s.name)
                    .put("x", s.x)
                    .put("y", s.y)
                    .put("plays", s.plays)
                    .put("firstSeenMs", s.firstSeenMs)
                    .put("lastSeenMs", s.lastSeenMs)
                    .put("albums", albumsObj)
                    .apply { if (!s.artUrl.isNullOrBlank()) put("art", s.artUrl) }
            )
        }
        val lArr = JSONArray()
        links.forEach { l ->
            lArr.put(JSONObject().put("a", l.a).put("b", l.b).put("count", l.count))
        }
        root.put("stars", sArr)
            .put("links", lArr)
            .put("current", current ?: "")
            .put("previous", previous ?: "")
            .put("lastSong", lastSong)
            .put("lastArtist", lastArtist)
        return root.toString()
    }

    @Synchronized
    fun save(context: Context) {
        val target = skyFile(context)
        val tmp = File(context.filesDir, "sky.json.tmp")
        tmp.writeText(buildJsonString())
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText())
            tmp.delete()
        }
    }

    @Synchronized
    fun onTrack(context: Context, song: String, artist: String, album: String, art: Bitmap?) {
        val appCtx = context.applicationContext
        load(appCtx)
        val cleanArtist = artist.trim()
        val cleanSong = song.trim()
        val cleanAlbum = album.trim().ifBlank { "Single" }
        if (cleanArtist.isBlank() || cleanSong.isBlank()) return

        val key = "$cleanSong\n$cleanArtist\n$cleanAlbum"
        if (key == lastTrackKey) {
            if (art != null && !covers.containsKey(cleanArtist)) {
                storeCover(appCtx, cleanArtist, art)
                version++
                MiniSkyWidgetProvider.updateAll(appCtx)
            }
            return
        }
        lastTrackKey = key
        lastSong = cleanSong
        lastArtist = cleanArtist

        val now = System.currentTimeMillis()
        val existing = stars.find { it.name == cleanArtist }
        if (existing != null) {
            existing.plays += 1
            existing.lastSeenMs = now
            val songMap = existing.albums.getOrPut(cleanAlbum) { mutableMapOf() }
            songMap[cleanSong] = (songMap[cleanSong] ?: 0) + 1
        } else {
            val from = stars.find { it.name == current }
            stars.add(
                Star(
                    name = cleanArtist,
                    x = ((from?.x ?: 340.0) + Random.nextDouble(-90.0, 90.0)).coerceIn(50.0, 630.0),
                    y = ((from?.y ?: 230.0) + Random.nextDouble(-90.0, 90.0)).coerceIn(50.0, 380.0),
                    plays = 1,
                    firstSeenMs = now,
                    lastSeenMs = now,
                    albums = mutableMapOf(cleanAlbum to mutableMapOf(cleanSong to 1))
                )
            )
            newStar = cleanArtist
            newUntilMs = now + 8000L
        }

        if (art != null) {
            storeCover(appCtx, cleanArtist, art)
        }

        val todayStats = todayOrNull() ?: DayStats(dateMs = now)
        todayStats.songs += 1
        todayStats.plays[cleanArtist] = (todayStats.plays[cleanArtist] ?: 0) + 1
        day = todayStats
        val dayPlays = history.getOrPut(dateKey(0)) { mutableMapOf() }
        dayPlays[cleanArtist] = (dayPlays[cleanArtist] ?: 0) + 1
        history.keys.retainAll((0..34).map { dateKey(it) }.toSet())

        val old = current
        if (old != null && old != cleanArtist) {
            previous = old
            shotAtMs = now
            val link = links.find {
                (it.a == old && it.b == cleanArtist) || (it.a == cleanArtist && it.b == old)
            }
            if (link != null) link.count += 1 else links.add(Link(old, cleanArtist, 1))
        }
        current = cleanArtist
        save(appCtx)
        version++
        MiniSkyWidgetProvider.updateAll(appCtx)
    }

    private fun storeCover(context: Context, artist: String, bitmap: Bitmap) {
        val scaled = if (bitmap.width > 192 || bitmap.height > 192) {
            val ratio = minOf(192f / bitmap.width, 192f / bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        covers[artist] = scaled
        runCatching {
            FileOutputStream(coverFile(context, artist)).use {
                scaled.compress(Bitmap.CompressFormat.PNG, 90, it)
            }
        }
    }

    fun requestMissingCover(context: Context, artist: String, artUrl: String?) {
        if (artUrl.isNullOrBlank()) return
        val httpsUrl = artUrl.replace("http://", "https://")
        if (!httpsUrl.startsWith("https://")) return
        synchronized(this) {
            if (covers.containsKey(artist) || !downloadingUrls.add(httpsUrl)) return
        }
        val appCtx = context.applicationContext
        downloader.execute {
            runCatching {
                val conn = (URL(httpsUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                conn.disconnect()
                if (bmp != null) {
                    synchronized(this) {
                        storeCover(appCtx, artist, bmp)
                        version++
                    }
                    MiniSkyWidgetProvider.updateAll(appCtx)
                }
            }
            synchronized(this) {
                downloadingUrls.remove(httpsUrl)
            }
        }
    }

    @Synchronized
    fun snapshot(context: Context): SkySnapshot {
        load(context)
        // Trigger lazy download for any imported Mac sky.json stars missing cached covers
        for (s in stars.sortedByDescending { it.lastSeenMs }.take(25)) {
            if (!covers.containsKey(s.name) && !s.artUrl.isNullOrBlank()) {
                requestMissingCover(context, s.name, s.artUrl)
            }
        }
        return SkySnapshot(
            stars = stars.map { it.copy(albums = it.albums) },
            links = links.map { it.copy() },
            current = current,
            previous = previous,
            newStar = newStar,
            newUntilMs = newUntilMs,
            shotAtMs = shotAtMs,
            lastSong = lastSong,
            lastArtist = lastArtist,
            colors = computeClusterColors(),
            covers = HashMap(covers)
        )
    }

    private fun computeClusterColors(): Map<String, Int> {
        val colors = mutableMapOf<String, Int>()
        var used = 0
        for (star in stars) {
            if (colors.containsKey(star.name)) continue
            val group = mutableListOf(star.name)
            val seen = mutableSetOf(star.name)
            var head = 0
            while (head < group.size) {
                val now = group[head++]
                for (l in links) {
                    if (l.count >= 2 && (l.a == now || l.b == now)) {
                        val next = if (l.a == now) l.b else l.a
                        if (seen.add(next)) group.add(next)
                    }
                }
            }
            val color = if (group.size > 1) PALETTE[used++ % PALETTE.size] else 0xFF9A9DC0.toInt()
            group.forEach { colors[it] = color }
        }
        return colors
    }

    // BFS shortest path between two artists (matching SkyView.route)
    fun shortestPath(links: List<Link>, start: String?, goal: String?): List<String> {
        if (start == null || goal == null) return emptyList()
        val parent = mutableMapOf(start to start)
        val queue = ArrayDeque<String>()
        queue.add(start)
        while (queue.isNotEmpty()) {
            val now = queue.removeFirst()
            if (now == goal) break
            for (l in links) {
                if (l.a != now && l.b != now) continue
                val next = if (l.a == now) l.b else l.a
                if (!parent.containsKey(next)) {
                    parent[next] = now
                    queue.add(next)
                }
            }
        }
        if (!parent.containsKey(goal)) return emptyList()
        val path = mutableListOf(goal)
        while (path.last() != start) {
            val up = parent[path.last()] ?: break
            path.add(up)
        }
        return path.reversed()
    }

    // Force-directed simulation step for SkyCanvasView (matching SkyView.move)
    @Synchronized
    fun stepPhysics(shown: Set<String>) {
        if (stars.isEmpty()) return
        val pushX = DoubleArray(stars.size)
        val pushY = DoubleArray(stars.size)
        val index = HashMap<String, Int>(stars.size)
        stars.forEachIndexed { i, s -> index[s.name] = i }

        for (i in stars.indices) {
            if (stars[i].name !in shown) continue
            for (j in stars.indices) {
                if (i == j || stars[j].name !in shown) continue
                val dx = stars[i].x - stars[j].x
                val dy = stars[i].y - stars[j].y
                val d = maxOf(kotlin.math.hypot(dx, dy), 20.0)
                pushX[i] += dx / d * 3000.0 / (d * d)
                pushY[i] += dy / d * 3000.0 / (d * d)
            }
            pushX[i] += (340.0 - stars[i].x) * 0.002
            pushY[i] += (230.0 - stars[i].y) * 0.003
        }
        for (l in links) {
            if (l.a !in shown || l.b !in shown) continue
            val i = index[l.a] ?: continue
            val j = index[l.b] ?: continue
            val dx = stars[j].x - stars[i].x
            val dy = stars[j].y - stars[i].y
            val d = maxOf(kotlin.math.hypot(dx, dy), 1.0)
            val pull = (d - 130.0) * 0.005
            pushX[i] += dx / d * pull
            pushY[i] += dy / d * pull
            pushX[j] -= dx / d * pull
            pushY[j] -= dy / d * pull
        }
        for (i in stars.indices) {
            stars[i].x = (stars[i].x + pushX[i].coerceIn(-2.0, 2.0)).coerceIn(50.0, 630.0)
            stars[i].y = (stars[i].y + pushY[i].coerceIn(-2.0, 2.0)).coerceIn(50.0, 380.0)
        }
    }

    @Synchronized
    fun starPositionsSnapshot(): List<Star> = stars.map { it.copy(albums = it.albums) }

    @Synchronized
    fun recap(context: Context): String {
        load(context)
        val today = todayOrNull() ?: return "No songs yet today."
        val top = today.plays.maxByOrNull { it.value } ?: return "No songs yet today."
        val fresh = stars.count { isToday(it.firstSeenMs) }
        return "${today.songs} songs, $fresh new artists · Top: ${top.key}"
    }

    private fun dateKey(daysAgo: Int): String {
        val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
    }

    // The last 7 days, including today
    @Synchronized
    fun weeklyRecap(context: Context): String {
        load(context)
        val total = mutableMapOf<String, Int>()
        for (ago in 0..6) history[dateKey(ago)]?.forEach { (a, n) -> total[a] = (total[a] ?: 0) + n }
        val top = total.maxByOrNull { it.value } ?: return "No songs in the last 7 days."
        val since = System.currentTimeMillis() - 7L * 86400_000L
        val fresh = stars.count { it.firstSeenMs >= since }
        return "${total.values.sum()} songs · $fresh new stars · Top: ${top.key}"
    }

    @Synchronized
    fun newArtistsToday(context: Context): Int {
        load(context)
        return stars.count { isToday(it.firstSeenMs) }
    }

    @Synchronized
    fun counts(context: Context): Pair<Int, Int> {
        load(context)
        return Pair(stars.size, links.size)
    }

    @Synchronized
    fun reset(context: Context) {
        val appCtx = context.applicationContext
        load(appCtx)
        val file = skyFile(appCtx)
        if (file.exists() && stars.isNotEmpty()) {
            file.copyTo(backupFile(appCtx), overwrite = true)
        }
        stars.clear()
        links.clear()
        covers.clear()
        coversDir(appCtx).listFiles()?.forEach { it.delete() }
        day = null
        history.clear()
        current = null
        previous = null
        newStar = null
        newUntilMs = 0L
        lastTrackKey = ""
        lastSong = ""
        lastArtist = ""
        save(appCtx)
        version++
        MiniSkyWidgetProvider.updateAll(appCtx)
    }

    private fun todayOrNull(): DayStats? {
        val d = day ?: return null
        return if (isToday(d.dateMs)) d else null
    }

    private fun isToday(ms: Long): Boolean {
        val a = Calendar.getInstance()
        val b = Calendar.getInstance().apply { timeInMillis = ms }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    fun starRadius(plays: Int, baseMin: Float = 14f, scale: Float = 4f, maxR: Float = 34f): Float {
        return minOf(maxR, baseMin + scale * sqrt(plays.toDouble()).toFloat())
    }
}
