package com.autoclick.img

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs

class AutoClickService : AccessibilityService() {

    companion object {
        var instance: AutoClickService? = null
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: Thread? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        stopBot()
        instance = null
        super.onDestroy()
    }

    fun startBot(resultCode: Int, data: Intent) {
        stopBot()
        startForegroundNotification()

        val (width, height, density) = getScreenMetrics()
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(resultCode, data)

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection?.createVirtualDisplay(
            "AutoClickCapture",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        BotState.isRunning = true
        workerThread = Thread {
            while (BotState.isRunning) {
                try {
                    val target = BotState.targetBitmap
                    val image = imageReader?.acquireLatestImage()
                    if (image != null && target != null) {
                        var screenBmp: Bitmap? = null
                        try {
                            val plane = image.planes[0]
                            val rowPadding = plane.rowStride - plane.pixelStride * width
                            val padded = Bitmap.createBitmap(
                                width + rowPadding / plane.pixelStride,
                                height,
                                Bitmap.Config.ARGB_8888
                            )
                            padded.copyPixelsFromBuffer(plane.buffer)
                            screenBmp = Bitmap.createBitmap(padded, 0, 0, width, height)
                            padded.recycle()

                            val match = findTemplate(screenBmp, target, threshold = 0.88f)
                            if (match != null) {
                                performTap(match.x, match.y)
                                Thread.sleep(1000) // jeda setelah klik agar tidak double-tap
                            }
                        } finally {
                            screenBmp?.recycle()
                            image.close()
                        }
                    }
                    Thread.sleep(500)
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {
                }
            }
        }.apply { start() }
    }

    fun stopBot() {
        BotState.isRunning = false
        workerThread?.interrupt()
        workerThread = null
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        projection?.stop()
        projection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    // Pencocokan piksel cepat dengan early-exit (tanpa butuh OpenCV)
    private fun findTemplate(screen: Bitmap, target: Bitmap, threshold: Float): PointF? {
        val sw = screen.width
        val sh = screen.height
        val tw = target.width
        val th = target.height
        if (tw > sw || th > sh) return null

        val screenPixels = IntArray(sw * sh)
        val targetPixels = IntArray(tw * th)
        screen.getPixels(screenPixels, 0, sw, 0, 0, sw, sh)
        target.getPixels(targetPixels, 0, tw, 0, 0, tw, th)

        val step = 3
        val sampleCount = ((tw + step - 1) / step) * ((th + step - 1) / step)
        val maxMisses = ((1f - threshold) * sampleCount).toInt()
        val colorTolerance = 30

        for (sy in 0..(sh - th) step 4) {
            for (sx in 0..(sw - tw) step 4) {
                var misses = 0
                var failed = false
                var ty = 0
                while (ty < th) {
                    val sRowOffset = (sy + ty) * sw + sx
                    val tRowOffset = ty * tw
                    var tx = 0
                    while (tx < tw) {
                        val c1 = screenPixels[sRowOffset + tx]
                        val c2 = targetPixels[tRowOffset + tx]
                        val diff = abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF)) +
                                   abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF)) +
                                   abs((c1 and 0xFF) - (c2 and 0xFF))
                        if (diff > colorTolerance * 3) {
                            misses++
                            if (misses > maxMisses) {
                                failed = true
                                break
                            }
                        }
                        tx += step
                    }
                    if (failed) break
                    ty += step
                }
                if (!failed) {
                    return PointF(sx + tw / 2f, sy + th / 2f)
                }
            }
        }
        return null
    }

    private fun performTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun startForegroundNotification() {
        val channelId = "autoclick_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Auto Click Service", NotificationManager.IMPORTANCE_LOW)
        )
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("Image Auto Clicker Aktif")
            .setContentText("Memindai tombol target di layar...")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }
    }

    private fun getScreenMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val bounds = wm.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), resources.displayMetrics.densityDpi)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Triple(dm.widthPixels, dm.heightPixels, dm.densityDpi)
        }
    }
}
