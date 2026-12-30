package com.divyesh.musicsky

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets

class SkyActivity : Activity() {
    private lateinit var skyView: SkyCanvasView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        skyView = SkyCanvasView(this)
        setContentView(skyView)
        skyView.setOnApplyWindowInsetsListener { v, insets ->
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
    }

    override fun onResume() {
        super.onResume()
        skyView.start()
    }

    override fun onDestroy() {
        if (isFinishing) SkyStore.goldArtists = emptySet()
        super.onDestroy()
    }

    override fun onPause() {
        skyView.stop()
        super.onPause()
    }
}
