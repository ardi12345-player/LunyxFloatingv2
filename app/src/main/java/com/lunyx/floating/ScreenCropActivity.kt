package com.lunyx.floating

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Transparent permission/crop UI. The user selects a screen region without opening Gallery. */
class ScreenCropActivity : Activity() {
    private var target = "Google"
    private var receiverRegistered = false
    private var selector: CropSelectionView? = null
    private var completed = false
    private lateinit var hint: TextView
    private val captureReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_CAPTURE_READY -> showCrop(intent.getStringExtra(EXTRA_IMAGE_PATH))
                ACTION_CAPTURE_CANCELLED -> {
                    Toast.makeText(this@ScreenCropActivity, "Pengambilan layar dibatalkan", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        target = intent.getStringExtra(EXTRA_TARGET) ?: "Google"
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        val filter = IntentFilter().apply { addAction(ACTION_CAPTURE_READY); addAction(ACTION_CAPTURE_CANCELLED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(captureReceiver, filter, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(captureReceiver, filter)
        receiverRegistered = true

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    @Deprecated("MediaProjection consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            completed = true
            sendBroadcast(Intent(ACTION_CAPTURE_CANCELLED).setPackage(packageName))
            finish(); return
        }
        val service = Intent(this, ScreenCaptureService::class.java)
            .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            .putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        // Keep this Activity fully transparent while the one-frame capture runs.
    }

    private fun showWaiting() {
        val root = FrameLayout(this)
        root.setBackgroundColor(0x22000000)
        hint = TextView(this).apply {
            text = "Mengambil layar…"
            textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setBackgroundColor(0xDD111526.toInt())
        }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        setContentView(root)
    }

    private fun showCrop(path: String?) {
        if (path.isNullOrBlank()) { finish(); return }
        val bitmap = try { android.graphics.BitmapFactory.decodeFile(path) } catch (_: Exception) { null }
        if (bitmap == null) { Toast.makeText(this, "Gagal membaca tangkapan layar", Toast.LENGTH_SHORT).show(); finish(); return }

        val root = FrameLayout(this)
        selector = CropSelectionView(this, bitmap)
        root.addView(selector, FrameLayout.LayoutParams(-1, -1))
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8)); setBackgroundColor(0xDD111526.toInt())
        }
        val title = TextView(this).apply {
            text = "PILIH AREA SOAL · ${target.uppercase()}"
            textSize = 13f; setTextColor(Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        top.addView(title, LinearLayout.LayoutParams(0, dp(46), 1f))
        top.addView(Button(this).apply {
            text = "✕"; textSize = 20f; setOnClickListener { cancelAndFinish() }
        }, LinearLayout.LayoutParams(dp(52), dp(46)))
        top.addView(Button(this).apply {
            text = "✓"; textSize = 20f; setOnClickListener { recognizeSelection() }
        }, LinearLayout.LayoutParams(dp(52), dp(46)))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val instruction = TextView(this).apply {
            text = "Geser bagian tengah untuk memindahkan. Tarik sudut untuk mengatur ukuran sesuai jumlah soal."
            textSize = 11f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7)); setBackgroundColor(0xCC111526.toInt())
        }
        root.addView(instruction, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    private fun recognizeSelection() {
        val crop = selector?.cropBitmap() ?: return
        val progress = TextView(this).apply {
            text = "Membaca teks…"; textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setBackgroundColor(0xDD111526.toInt())
        }
        (window.decorView as? FrameLayout)?.addView(progress, FrameLayout.LayoutParams(-1, -1))
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(crop, 0))
            .addOnSuccessListener { result ->
                val extracted = result.text.trim()
                recognizer.close(); crop.recycle()
                if (extracted.isBlank()) {
                    Toast.makeText(this, "Tidak ada teks terbaca. Coba perbesar area crop.", Toast.LENGTH_LONG).show()
                    finish(); return@addOnSuccessListener
                }
                completed = true
                sendBroadcast(Intent(ACTION_OCR_RESULT).setPackage(packageName)
                    .putExtra(EXTRA_TARGET, target).putExtra(EXTRA_OCR_TEXT, extracted))
                Toast.makeText(this, "Teks berhasil dibaca", Toast.LENGTH_SHORT).show()
                finish()
            }
            .addOnFailureListener {
                recognizer.close(); crop.recycle()
                Toast.makeText(this, "OCR gagal membaca area tersebut", Toast.LENGTH_LONG).show()
                finish()
            }
    }

    private fun cancelAndFinish() {
        sendBroadcast(Intent(ACTION_CAPTURE_CANCELLED).setPackage(packageName))
        completed = true
        finish()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    override fun onDestroy() {
        if (receiverRegistered) try { unregisterReceiver(captureReceiver) } catch (_: Exception) { }
        if (!completed) {
            sendBroadcast(Intent(ACTION_CAPTURE_CANCELLED).setPackage(packageName))
        }
        selector?.release(); selector = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TARGET = "lunyx_capture_target"
        const val EXTRA_IMAGE_PATH = "lunyx_capture_image_path"
        const val EXTRA_OCR_TEXT = "lunyx_capture_ocr_text"
        const val ACTION_CAPTURE_READY = "com.lunyx.floating.CAPTURE_READY"
        const val ACTION_CAPTURE_CANCELLED = "com.lunyx.floating.CAPTURE_CANCELLED"
        const val ACTION_OCR_RESULT = "com.lunyx.floating.OCR_RESULT"
        private const val REQUEST_CAPTURE = 8201
    }
}

/** Drag the rectangle to move it; drag any corner to resize the selected question area. */
private class CropSelectionView(context: Context, private val bitmap: Bitmap) : View(context) {
    private val selection = RectF()
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(155, 133, 255); style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var mode = MODE_NONE
    private var downX = 0f
    private var downY = 0f
    private val minSize get() = dp(72).toFloat()

    init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (selection.isEmpty) selection.set(w * .06f, h * .19f, w * .94f, h * .79f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawBitmap(bitmap, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), bitmapPaint)
        val outside = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            addRect(selection, Path.Direction.CW)
        }
        canvas.drawPath(outside, shade)
        canvas.drawRect(selection, border)
        val r = dp(7).toFloat()
        listOf(selection.left to selection.top, selection.right to selection.top,
            selection.left to selection.bottom, selection.right to selection.bottom).forEach { (x, y) ->
            canvas.drawCircle(x, y, r, handle); canvas.drawCircle(x, y, r, border)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x; val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y
                mode = when {
                    near(x, y, selection.left, selection.top) -> MODE_TL
                    near(x, y, selection.right, selection.top) -> MODE_TR
                    near(x, y, selection.left, selection.bottom) -> MODE_BL
                    near(x, y, selection.right, selection.bottom) -> MODE_BR
                    selection.contains(x, y) -> MODE_MOVE
                    else -> MODE_BR
                }
                if (mode == MODE_BR && !selection.contains(x, y)) selection.set(x, y, x + minSize, y + minSize)
                invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = x - downX; val dy = y - downY
                when (mode) {
                    MODE_MOVE -> selection.offset(dx, dy)
                    MODE_TL -> { selection.left = min(x, selection.right - minSize); selection.top = min(y, selection.bottom - minSize) }
                    MODE_TR -> { selection.right = max(x, selection.left + minSize); selection.top = min(y, selection.bottom - minSize) }
                    MODE_BL -> { selection.left = min(x, selection.right - minSize); selection.bottom = max(y, selection.top + minSize) }
                    MODE_BR -> { selection.right = max(x, selection.left + minSize); selection.bottom = max(y, selection.top + minSize) }
                }
                clampSelection(); downX = x; downY = y; invalidate(); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { mode = MODE_NONE; return true }
        }
        return true
    }

    private fun near(x: Float, y: Float, hx: Float, hy: Float) = abs(x - hx) < dp(34) && abs(y - hy) < dp(34)
    private fun clampSelection() {
        val w = selection.width(); val h = selection.height()
        if (selection.left < 0) selection.offset(-selection.left, 0f)
        if (selection.top < 0) selection.offset(0f, -selection.top)
        if (selection.right > width) selection.offset(width - selection.right, 0f)
        if (selection.bottom > height) selection.offset(0f, height - selection.bottom)
        if (w > width) { selection.left = 0f; selection.right = width.toFloat() }
        if (h > height) { selection.top = 0f; selection.bottom = height.toFloat() }
    }

    fun cropBitmap(): Bitmap {
        val left = (selection.left / width * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = (selection.top / height * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = (selection.right / width * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = (selection.bottom / height * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    fun release() { if (!bitmap.isRecycled) bitmap.recycle() }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object { private const val MODE_NONE=0; private const val MODE_MOVE=1; private const val MODE_TL=2; private const val MODE_TR=3; private const val MODE_BL=4; private const val MODE_BR=5 }
}
