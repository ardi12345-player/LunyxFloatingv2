package com.lunyx.floating

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(16, 19, 34)
        window.navigationBarColor = Color.rgb(16, 19, 34)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(28, 44, 28, 28)
            setBackgroundColor(Color.rgb(16, 19, 34))
        }
        root.addView(TextView(this).apply {
            text = "LUNYX FLOATING"
            textSize = 27f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Floating workspace untuk browser, AI, translate, dan tools offline."
            textSize = 14f
            setTextColor(0xFFB9BED2.toInt())
            setPadding(0, 10, 0, 24)
        })
        root.addView(Button(this).apply {
            text = "Aktifkan Floating Bubble"
            setOnClickListener { startFloating() }
        })
        root.addView(Button(this).apply {
            text = "Hentikan Floating Bubble"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingService::class.java))
                Toast.makeText(this@MainActivity, "Floating Bubble dihentikan", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(TextView(this).apply {
            text = "Aktifkan izin 'Tampil di atas aplikasi lain'. Setelah kembali dari halaman izin, tekan tombol aktifkan sekali lagi."
            setTextColor(0xFFB9BED2.toInt())
            textSize = 13f
            setPadding(0, 18, 0, 0)
        })
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 20)
        }
    }

    private fun startFloating() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(this, FloatingService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        Toast.makeText(this, "Floating Bubble aktif", Toast.LENGTH_SHORT).show()
    }
}
