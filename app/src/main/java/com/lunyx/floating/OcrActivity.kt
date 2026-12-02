package com.lunyx.floating

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** On-device OCR using the bundled ML Kit Latin model; no network request is made. */
class OcrActivity : Activity() {
    private lateinit var preview: ImageView
    private lateinit var result: TextView
    private lateinit var pickButton: Button
    private var extractedText: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(16, 19, 34)
        window.navigationBarColor = Color.rgb(16, 19, 34)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            setBackgroundColor(Color.rgb(16, 19, 34))
        }
        root.addView(TextView(this).apply {
            text = "LUNYX · OCR OFFLINE"
            textSize = 21f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "Pilih foto atau screenshot. Teks diproses di perangkat; koneksi internet tidak diperlukan."
            textSize = 13f
            setTextColor(0xFFB9BED2.toInt())
            setPadding(0, 8, 0, 12)
        })
        preview = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        pickButton = Button(this).apply {
            text = "Pilih gambar"
            setOnClickListener { openPicker() }
        }
        root.addView(pickButton)
        result = TextView(this).apply {
            text = "Hasil ekstraksi akan muncul di sini."
            textSize = 14f
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
            setPadding(10, 12, 10, 12)
        }
        root.addView(ScrollView(this).apply { addView(result) }, LinearLayout.LayoutParams(-1, dp(190)))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply {
            text = "Salin"
            setOnClickListener {
                if (extractedText.isBlank()) return@setOnClickListener
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Lunyx OCR", extractedText))
                Toast.makeText(this@OcrActivity, "Teks disalin", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(Button(this).apply {
            text = "Bagikan"
            setOnClickListener {
                if (extractedText.isBlank()) return@setOnClickListener
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, extractedText)
                }, "Bagikan hasil OCR"))
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(actions)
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
        startActivityForResult(intent, REQUEST_IMAGE)
    }

    @Deprecated("Retained for compatibility with the platform document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMAGE) return
        if (resultCode != RESULT_OK) {
            Toast.makeText(this, "Tidak ada gambar dipilih", Toast.LENGTH_SHORT).show()
            return
        }
        val uri: Uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        preview.setImageURI(uri)
        recognize(uri)
    }

    private fun recognize(uri: Uri) {
        pickButton.isEnabled = false
        result.text = "Membaca teks di perangkat…"
        try {
            val image = InputImage.fromFilePath(this, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    extractedText = visionText.text.trim()
                    result.text = extractedText.ifBlank { "Tidak ada teks yang terdeteksi." }
                    pickButton.isEnabled = true
                    recognizer.close()
                }
                .addOnFailureListener { error ->
                    result.text = "OCR gagal: ${error.localizedMessage ?: "gambar tidak dapat dibaca"}"
                    pickButton.isEnabled = true
                    recognizer.close()
                }
        } catch (error: Exception) {
            result.text = "Gagal membuka gambar: ${error.localizedMessage ?: "format tidak didukung"}"
            pickButton.isEnabled = true
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object { private const val REQUEST_IMAGE = 510 }
}
