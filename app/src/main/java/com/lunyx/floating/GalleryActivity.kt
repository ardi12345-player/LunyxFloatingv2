package com.lunyx.floating

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class GalleryActivity : Activity() {
    private lateinit var preview: ImageView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(16, 19, 34)
        window.navigationBarColor = Color.rgb(16, 19, 34)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
            setBackgroundColor(Color.rgb(16, 19, 34))
        }
        root.addView(TextView(this).apply {
            text = "LUNYX GALLERY"
            textSize = 22f
            setTextColor(Color.WHITE)
        })
        preview = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply { text = "Pilih gambar"; setOnClickListener { openPicker() } })
        root.addView(Button(this).apply { text = "Tutup"; setOnClickListener { finish() } })
        setContentView(root)
        openPicker()
    }

    private fun openPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(Intent.createChooser(intent, "Pilih gambar"), 410)
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the platform picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 410 && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            preview.setImageURI(uri)
        } else if (requestCode == 410 && resultCode == RESULT_CANCELED) {
            Toast.makeText(this, "Tidak ada gambar dipilih", Toast.LENGTH_SHORT).show()
        }
    }
}
