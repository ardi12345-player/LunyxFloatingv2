package com.lunyx.floating

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import java.io.File
import java.io.FileOutputStream

/** Captures one frame after the user grants Android's screen-capture permission. */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var finished = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                   else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT_DATA)
        if (data == null || resultCode == 0) { notifyCancelled(); stopSelf(); return START_NOT_STICKY }

        try {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val metrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi
            worker = HandlerThread("LunyxScreenCapture").also { it.start() }
            handler = Handler(worker!!.looper)
            reader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { cleanup() }
            }, handler)
            display = projection?.createVirtualDisplay(
                "LunyxScreenCapture", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader!!.surface, null, handler
            )
            handler?.postDelayed({ captureFrame(width, height) }, 550L)
        } catch (_: Exception) {
            notifyCancelled()
            cleanup()
        }
        return START_NOT_STICKY
    }

    private fun captureFrame(width: Int, height: Int) {
        if (finished) return
        try {
            val image = reader?.acquireLatestImage() ?: run {
                handler?.postDelayed({ captureFrame(width, height) }, 250L)
                return
            }
            val bitmap = image.use {
                val plane = it.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val paddedWidth = rowStride / pixelStride
                val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                val exact = Bitmap.createBitmap(padded, 0, 0, width.coerceAtMost(padded.width), height)
                if (exact !== padded) padded.recycle()
                exact
            }
            val output = File(cacheDir, "lunyx_screen_${System.currentTimeMillis()}.png")
            FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            sendBroadcast(Intent(ScreenCropActivity.ACTION_CAPTURE_READY).setPackage(packageName).putExtra(ScreenCropActivity.EXTRA_IMAGE_PATH, output.absolutePath))
        } catch (_: Exception) {
            notifyCancelled()
        } finally {
            cleanup()
        }
    }

    private fun notifyCancelled() {
        sendBroadcast(Intent(ScreenCropActivity.ACTION_CAPTURE_CANCELLED).setPackage(packageName))
    }

    private fun buildNotification(): Notification {
        val channelId = "lunyx_screen_capture"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channelId, "Lunyx screen selection", NotificationManager.IMPORTANCE_LOW)
            )
            return Notification.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("Lunyx sedang mengambil layar")
                .setContentText("Pilih area layar untuk dibaca")
                .build()
        }
        @Suppress("DEPRECATION")
        return Notification.Builder(this).setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Lunyx sedang mengambil layar").build()
    }

    private fun cleanup() {
        if (finished) return
        finished = true
        try { display?.release() } catch (_: Exception) { }
        try { reader?.close() } catch (_: Exception) { }
        try { projection?.stop() } catch (_: Exception) { }
        display = null; reader = null; projection = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else {
            @Suppress("DEPRECATION") stopForeground(true)
        }
        stopSelf()
        worker?.quitSafely(); worker = null; handler = null
    }

    override fun onDestroy() { cleanup(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        private const val NOTIFICATION_ID = 74
    }
}
