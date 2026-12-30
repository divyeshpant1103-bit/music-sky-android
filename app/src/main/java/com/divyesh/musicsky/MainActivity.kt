package com.divyesh.musicsky

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.FileOutputStream

class MainActivity : Activity() {
    companion object {
        private const val REQ_PICK_PHOTO = 101
        private const val REQ_IMPORT_JSON = 102
        private const val REQ_EXPORT_JSON = 103
        private const val REQ_FRIEND_JSON = 104
    }

    private lateinit var accessStatusText: TextView
    private lateinit var statsText: TextView
    private lateinit var bgModeText: TextView
    private lateinit var tintLabel: TextView
    private lateinit var tintBar: SeekBar
    private lateinit var updateText: TextView
    private lateinit var updateButton: Button
    private var updatePage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SkyStore.load(this)
        setContentView(buildUi())
        checkForUpdate()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        if (SpotifyListener.isEnabled(this)) {
            runCatching {
                android.service.notification.NotificationListenerService.requestRebind(
                    ComponentName(this, SpotifyListener::class.java)
                )
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(fill: Int, radiusDp: Int = 16, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun buildUi(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFF0A0B1E.toInt())
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(36))
        }
        scroll.addView(root)
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }

        // Title
        root.addView(TextView(this).apply {
            text = "✦ Music Sky"
            textSize = 28f
            setTextColor(0xFFE8E8FF.toInt())
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Your Spotify artist constellation for Android"
            textSize = 14f
            setTextColor(0xFFA5A8D6.toInt())
            setPadding(0, dp(4), 0, dp(20))
        })

        // Status Card
        val statusCard = card()
        accessStatusText = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(6))
        }
        statsText = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFA5A8D6.toInt())
            setPadding(0, 0, 0, dp(12))
        }
        statusCard.addView(accessStatusText)
        statusCard.addView(statsText)
        statusCard.addView(primaryButton("Enable Spotify Access", 0xFF1DB954.toInt(), 0xFF0A0B1E.toInt()) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        statusCard.addView(TextView(this).apply {
            text = "Tip: If Music Sky is greyed out, open Settings → Apps → Music Sky → ⋮ → Allow restricted settings."
            textSize = 11.5f
            setTextColor(0xFF7C7FD0.toInt())
            setPadding(0, dp(8), 0, 0)
        })
        root.addView(statusCard)
        root.addView(spacer(14))

        // Mode A: Live Wallpaper
        val wallCard = card()
        wallCard.addView(sectionTitle("Option A · Live Wallpaper"))
        bgModeText = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFA5A8D6.toInt())
            setPadding(0, 0, 0, dp(10))
        }
        wallCard.addView(bgModeText)
        wallCard.addView(primaryButton("Set Live Wallpaper", 0xFF8B7CF6.toInt(), Color.WHITE) {
            openLiveWallpaperPicker()
        })
        wallCard.addView(spacer(8))
        wallCard.addView(secondaryButton("Choose Your Wallpaper Photo (Keep It!)") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            startActivityForResult(intent, REQ_PICK_PHOTO)
        })
        wallCard.addView(spacer(8))
        wallCard.addView(secondaryButton("Use Night Sky Gradient") {
            prefs().edit().putString(SkyStore.KEY_BG_MODE, "sky").apply()
            refreshStatus()
            toast("Switched to Night Sky gradient")
        })
        tintLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFA5A8D6.toInt())
            setPadding(0, dp(12), 0, dp(4))
        }
        val currentDim = prefs().getInt(SkyStore.KEY_PHOTO_DIM, 95)
        tintBar = SeekBar(this).apply {
            max = 200
            progress = currentDim
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                    prefs().edit().putInt(SkyStore.KEY_PHOTO_DIM, value).apply()
                    tintLabel.text = "Photo dark tint: ${(value * 100 / 255)}%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        wallCard.addView(tintLabel)
        wallCard.addView(tintBar)
        root.addView(wallCard)
        root.addView(spacer(14))

        // Mode B: Transparent Widget
        val widgetCard = card()
        widgetCard.addView(sectionTitle("Option B · Transparent MiniSky Widget"))
        widgetCard.addView(TextView(this).apply {
            text = "Leaves both Home and Lock screen wallpapers completely untouched."
            textSize = 13f
            setTextColor(0xFFA5A8D6.toInt())
            setPadding(0, 0, 0, dp(10))
        })
        widgetCard.addView(primaryButton("Add MiniSky Widget", 0xFF4FC3F7.toInt(), 0xFF0A0B1E.toInt()) {
            pinWidgetOrHint()
        })
        root.addView(widgetCard)
        root.addView(spacer(14))

        // Explore & Data Card
        val dataCard = card()
        dataCard.addView(sectionTitle("Sky Explorer & Mac Sync"))
        dataCard.addView(primaryButton("Open Interactive Music Sky", 0xFF282B59.toInt(), 0xFFE8E8FF.toInt()) {
            startActivity(Intent(this, SkyActivity::class.java))
        })
        dataCard.addView(spacer(8))
        dataCard.addView(secondaryButton("Import sky.json from Mac") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQ_IMPORT_JSON)
        })
        dataCard.addView(spacer(8))
        dataCard.addView(secondaryButton("Export sky.json") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "sky.json")
            }
            startActivityForResult(intent, REQ_EXPORT_JSON)
        })
        dataCard.addView(spacer(8))
        dataCard.addView(secondaryButton("Reset Sky (keeps backup)", 0xFFF48FB1.toInt()) {
            AlertDialog.Builder(this)
                .setTitle("Reset your music sky?")
                .setMessage("All stars and lines are cleared. A backup is saved as sky-backup.json.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset") { _, _ ->
                    SkyStore.reset(this)
                    refreshStatus()
                    toast("Fresh sky!")
                }
                .show()
        })
        root.addView(dataCard)
        root.addView(spacer(14))

        // Friends
        val friendCard = card()
        friendCard.addView(sectionTitle("Friends"))
        friendCard.addView(primaryButton("Share My Sky", 0xFFF48FB1.toInt(), 0xFF0A0B1E.toInt()) {
            runCatching { ShareSky.share(this) }.onFailure { toast("Couldn't share: ${it.message}") }
        })
        friendCard.addView(spacer(8))
        friendCard.addView(secondaryButton("Taste Match (open a friend's sky.json)") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQ_FRIEND_JSON)
        })
        root.addView(friendCard)
        root.addView(spacer(14))

        // Updates
        val updateCard = card()
        updateText = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFA5A8D6.toInt())
            setPadding(0, 0, 0, dp(8))
        }
        updateCard.addView(updateText)
        updateButton = secondaryButton("Check for Updates") {
            val page = updatePage
            if (page == null) checkForUpdate()
            else runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page))) }
        }
        updateCard.addView(updateButton)
        root.addView(updateCard)

        return scroll
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBg(0xFF12132B.toInt(), 18, 0xFF262952.toInt())
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }

    private fun sectionTitle(label: String) = TextView(this).apply {
        text = label
        textSize = 16f
        setTextColor(0xFFE8E8FF.toInt())
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(6))
    }

    private fun spacer(heightDp: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp))
    }

    private fun primaryButton(label: String, bgColor: Int, fgColor: Int, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(fgColor)
            background = roundedBg(bgColor, 12)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }

    private fun secondaryButton(label: String, fgColor: Int = 0xFFE8E8FF.toInt(), onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13.5f
            setTextColor(fgColor)
            background = roundedBg(0xFF1A1D3D.toInt(), 12, 0xFF2E3263.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }

    private fun checkForUpdate() {
        updateText.text = "Checking for updates…"
        Updater.check(this) { message, page ->
            updatePage = page
            updateText.text = message
            updateButton.text = if (page == null) "Check for Updates" else "Download Update"
        }
    }

    private fun showMatch(match: Match) {
        SkyStore.goldArtists = match.shared.take(8).toSet()
        val names = if (match.shared.isEmpty()) "No artists in common yet."
            else "You both play: " + match.shared.take(8).joinToString(", ")
        AlertDialog.Builder(this)
            .setTitle("You two match ${match.percent}%")
            .setMessage(names)
            .setNegativeButton("Close") { _, _ -> SkyStore.goldArtists = emptySet() }
            .setPositiveButton("Show in gold") { _, _ -> startActivity(Intent(this, SkyActivity::class.java)) }
            .show()
    }

    private fun prefs() = getSharedPreferences(SkyStore.PREFS_NAME, Context.MODE_PRIVATE)

    private fun refreshStatus() {
        val enabled = SpotifyListener.isEnabled(this)
        accessStatusText.text = if (enabled) "● Spotify Access: Connected" else "○ Spotify Access: Not enabled yet"
        accessStatusText.setTextColor(if (enabled) 0xFF1DB954.toInt() else 0xFFFFD166.toInt())

        val (starCount, linkCount) = SkyStore.counts(this)
        val recap = SkyStore.recap(this)
        statsText.text = "$starCount stars · $linkCount links\nToday: $recap\nThis week: ${SkyStore.weeklyRecap(this)}"

        val usePhoto = prefs().getString(SkyStore.KEY_BG_MODE, "sky") == "photo" &&
            SkyStore.customBgFile(this).exists()
        bgModeText.text = if (usePhoto) {
            "Background: Your custom photo (constellation floats on top)"
        } else {
            "Background: Night sky gradient (#0A0B1E → #1A1540)"
        }
        val dim = prefs().getInt(SkyStore.KEY_PHOTO_DIM, 95)
        tintLabel.text = "Photo dark tint: ${(dim * 100 / 255)}%"
    }

    private fun openLiveWallpaperPicker() {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this@MainActivity, ConstellationWallpaperService::class.java)
            )
        }
        runCatching { startActivity(direct) }.onFailure {
            runCatching {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            }.onFailure {
                toast("Open Wallpaper Picker → Live Wallpapers → Music Sky")
            }
        }
    }

    private fun pinWidgetOrHint() {
        val mgr = getSystemService(AppWidgetManager::class.java)
        val provider = ComponentName(this, MiniSkyWidgetProvider::class.java)
        if (mgr != null && mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(provider, null, null)
            MiniSkyWidgetProvider.updateAll(this)
        } else {
            toast("Long-press your Home Screen → Widgets → MiniSky")
        }
    }

    @Deprecated("Using lightweight Activity without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_PICK_PHOTO -> {
                runCatching {
                    val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                        ?: error("Invalid image")
                    val maxDim = 2400f
                    val scale = minOf(1f, maxDim / maxOf(bmp.width, bmp.height))
                    val out = if (scale < 1f) {
                        Bitmap.createScaledBitmap(
                            bmp,
                            (bmp.width * scale).toInt(),
                            (bmp.height * scale).toInt(),
                            true
                        )
                    } else bmp
                    FileOutputStream(SkyStore.customBgFile(this)).use {
                        out.compress(Bitmap.CompressFormat.JPEG, 92, it)
                    }
                    if (out !== bmp) out.recycle()
                    bmp.recycle()
                    prefs().edit().putString(SkyStore.KEY_BG_MODE, "photo").apply()
                    refreshStatus()
                    toast("Photo saved! Tap Set Live Wallpaper to preview.")
                }.onFailure {
                    toast("Couldn't load that image: ${it.message}")
                }
            }
            REQ_IMPORT_JSON -> {
                SkyStore.importFromUri(this, uri).onSuccess { (stars, links) ->
                    refreshStatus()
                    toast("Imported $stars stars and $links links!")
                }.onFailure {
                    toast("Import failed: ${it.message}")
                }
            }
            REQ_FRIEND_JSON -> {
                TasteMatch.compare(this, uri).onSuccess { showMatch(it) }
                    .onFailure { toast("Couldn't compare: ${it.message}") }
            }
            REQ_EXPORT_JSON -> {
                SkyStore.exportToUri(this, uri).onSuccess {
                    toast("Exported sky.json")
                }.onFailure {
                    toast("Export failed: ${it.message}")
                }
            }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
