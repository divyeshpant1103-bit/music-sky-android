package com.divyesh.musicsky

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Match(val percent: Int, val shared: List<String>)

// Compares your sky with a friend's exported sky.json. Their file is only read, never saved.
object TasteMatch {
    fun compare(context: Context, uri: Uri): Result<Match> = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Could not read file")
        val array = JSONObject(text).getJSONArray("stars")
        val theirs = HashMap<String, Int>()
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            theirs[o.getString("name").lowercase()] = o.optInt("plays", 1).coerceAtLeast(1)
        }
        SkyStore.load(context)
        val mine = SkyStore.starPositionsSnapshot()
        if (mine.isEmpty() || theirs.isEmpty()) error("Both skies need some stars first")

        // Cosine similarity, with square roots so one favourite doesn't decide everything
        var dot = 0.0
        for (s in mine) dot += sqrt(s.plays.toDouble()) * sqrt((theirs[s.name.lowercase()] ?: 0).toDouble())
        val size = sqrt(mine.sumOf { it.plays }.toDouble()) * sqrt(theirs.values.sum().toDouble())
        val shared = mine.filter { it.name.lowercase() in theirs }
            .sortedByDescending { minOf(it.plays, theirs.getValue(it.name.lowercase())) }
            .map { it.name }
        Match((dot / size * 100).roundToInt().coerceIn(0, 100), shared)
    }
}
