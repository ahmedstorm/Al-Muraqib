package com.almuraqib.app.service

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.almuraqib.app.AlMuraqibApp
import com.almuraqib.app.R
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.DebugLogger
import java.nio.ByteBuffer

class ScreenSampleService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var lastSampleMs: Long = 0L
    private var projectionCallback: MediaProjection.Callback? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA)
        }

        if (resultCode != Activity.RESULT_OK || data == null) {
            DebugLogger.w("ScreenSample", "Invalid projection intent; stopping service safely.")
            AppPreferences(this).screenSamplingEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            startSampling(resultCode, data)
        } catch (t: Throwable) {
            DebugLogger.e("ScreenSample", "Failed to start MediaProjection safely", t)
            AppPreferences(this).screenSamplingEnabled = false
            releaseResources()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startSampling(resultCode: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val projection = mpm.getMediaProjection(resultCode, data) ?: run {
            DebugLogger.w("ScreenSample", "getMediaProjection returned null")
            AppPreferences(this).screenSamplingEnabled = false
            stopSelf()
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("MuraqibFrameSampler").apply { start() }
        workerThread = thread
        val handler = Handler(thread.looper)

        // إلزامي على أندرويد 14 و 15 (API 34/35) قبل استدعاء createVirtualDisplay
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                DebugLogger.i("ScreenSample", "MediaProjection stopped by system/user")
                AppPreferences(this@ScreenSampleService).screenSamplingEnabled = false
                releaseResources()
                stopSelf()
            }
        }
        projectionCallback = callback
        projection.registerCallback(callback, handler)

        val width = 320
        val height = 640
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastSampleMs >= SAMPLE_INTERVAL_MS) {
                    lastSampleMs = now
                    val plane = image.planes.firstOrNull()
                    if (plane != null) {
                        val buffer: ByteBuffer = plane.buffer
                        computeSkinToneRatioSample(buffer, plane.pixelStride)
                    }
                }
            } catch (t: Throwable) {
                DebugLogger.w("ScreenSample", "Frame sample error", t)
            } finally {
                image.close()
            }
        }, handler)

        virtualDisplay = projection.createVirtualDisplay(
            "AlMuraqibSampler",
            width,
            height,
            resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
        DebugLogger.i("ScreenSample", "MediaProjection frame sampling started safely (callback registered).")
    }

    private fun computeSkinToneRatioSample(buffer: ByteBuffer, pixelStride: Int): Float {
        var inspected = 0
        var matching = 0
        val step = pixelStride.coerceAtLeast(4) * 16
        var pos = 0
        val limit = buffer.limit() - 4
        while (pos < limit) {
            val r = buffer.get(pos).toInt() and 0xFF
            val g = buffer.get(pos + 1).toInt() and 0xFF
            val b = buffer.get(pos + 2).toInt() and 0xFF
            if (r > 95 && g > 40 && b > 20 && r > g && r > b && (r - g) > 15) {
                matching++
            }
            inspected++
            pos += step
        }
        return if (inspected == 0) 0f else matching.toFloat() / inspected.toFloat()
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, AlMuraqibApp.CHANNEL_GUARD)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(getString(R.string.sampling_notif_title))
            .setContentText(getString(R.string.sampling_notif_body))
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun releaseResources() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching {
            projectionCallback?.let { cb -> mediaProjection?.unregisterCallback(cb) }
        }
        projectionCallback = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        runCatching { workerThread?.quitSafely() }
        workerThread = null
    }

    override fun onDestroy() {
        releaseResources()
        AppPreferences(this).screenSamplingEnabled = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 1002
        private const val SAMPLE_INTERVAL_MS = 5000L
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenSampleService::class.java))
        }
    }
}
