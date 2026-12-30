package com.divyesh.musicsky

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

// Looks at the latest GitHub release. Tag it v3 for versionCode 3, and so on.
object Updater {
    private const val REPO = "divyeshpant1103-bit/music-sky-android"

    private fun installed(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    // done(message, downloadPage) runs on the main thread; downloadPage is null if there is no update
    fun check(context: Context, done: (String, String?) -> Unit) {
        val current = installed(context.applicationContext)
        thread {
            val result = runCatching {
                val conn = URL("https://api.github.com/repos/$REPO/releases/latest")
                    .openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                val release = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val latest = release.getString("tag_name").removePrefix("v").toLong()
                if (latest > current) {
                    Pair("Version $latest is available", release.getString("html_url") as String?)
                } else {
                    Pair("You have the latest version ($current)", null as String?)
                }
            }.getOrElse { Pair("Couldn't check for updates", null as String?) }
            Handler(Looper.getMainLooper()).post { done(result.first, result.second) }
        }
    }
}
