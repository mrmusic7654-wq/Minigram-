package com.minigram.skydive.core.screen

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import com.minigram.skydive.core.settings.ScreenContextMode
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Turns the phone's screen into JPEG bytes for the model — Skydive's "Screen Recording"
 * permission, implemented with MediaProjection (works on Android 9, no root).
 *
 * The virtual display is created at half physical resolution (capped) so each snapshot is
 * small enough to stream every turn; model actions use normalized coordinates anyway.
 * Requires the FGS of type mediaProjection to be running first on Android 14+.
 */
class ScreenCapturer(private val context: Context) {

    private var projection: MediaProjection? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Fired when the system revokes the projection (user toggles it off, etc.). */
    var onRevoked: (() -> Unit)? = null

    val isRunning: Boolean get() = projection != null

    @SuppressLint("WrongConstant")
    fun start(resultCode: Int, data: Intent): Boolean {
        stopInternal(notify = false)
        return try {
            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mpm.getMediaProjection(resultCode, data) ?: return false
            projection = proj
            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post { stopInternal(notify = true) }
                }
            }, mainHandler)

            val size = projectionSize()
            val density = displayDensity()
            val reader = ImageReader.newInstance(size.x, size.y, android.graphics.PixelFormat.RGBA_8888, 2)
            imageReader = reader
            virtualDisplay = proj.createVirtualDisplay(
                "SkyDiveScreen",
                size.x,
                size.y,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                mainHandler
            )
            Log.i(TAG, "projection started ${size.x}x${size.y} @$density")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "projection start failed", t)
            stopInternal(notify = false)
            false
        }
    }

    /** Blocking capture — call from a background thread. Returns JPEG bytes or null. */
    fun capture(maxWidth: Int = 720, quality: Int = 72): ByteArray? {
        val reader = imageReader ?: return null
        var image = try {
            reader.acquireLatestImage()
        } catch (t: Throwable) {
            null
        }
        var attempts = 0
        while (image == null && attempts < 20) {
            attempts++
            SystemClock.sleep(25)
            image = try {
                reader.acquireLatestImage()
            } catch (t: Throwable) {
                null
            }
        }
        val img = image ?: return null
        return try {
            val plane = img.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val width = img.width
            val height = img.height
            val strideWidth = max(width, rowStride / pixelStride)
            val raw = Bitmap.createBitmap(strideWidth, height, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(buffer)
            val clean = if (raw.width != width) Bitmap.createBitmap(raw, 0, 0, width, height) else raw

            val rotation = img.imageInfo.rotationDegrees
            val rotated = if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(clean, 0, 0, clean.width, clean.height, m, true)
            } else clean

            val scaled = if (rotated.width > maxWidth) {
                val ratio = maxWidth.toFloat() / rotated.width
                Bitmap.createScaledBitmap(rotated, maxWidth, (rotated.height * ratio).roundToInt(), true)
            } else rotated

            val out = java.io.ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== rotated) scaled.recycle()
            if (rotated !== clean) rotated.recycle()
            if (clean !== raw) clean.recycle()
            raw.recycle()
            out.toByteArray()
        } catch (t: Throwable) {
            Log.w(TAG, "capture failed", t)
            null
        } finally {
            try {
                img.close()
            } catch (t: Throwable) {
                /* ignore */
            }
        }
    }

    fun stop() = stopInternal(notify = false)

    private fun stopInternal(notify: Boolean) {
        try {
            virtualDisplay?.release()
        } catch (t: Throwable) {
        }
        virtualDisplay = null
        try {
            imageReader?.close()
        } catch (t: Throwable) {
        }
        imageReader = null
        try {
            projection?.stop()
        } catch (t: Throwable) {
        }
        projection = null
        if (notify) {
            mainHandler.post { onRevoked?.invoke() }
        }
    }

    private fun projectionSize(): Point {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val real = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(real)
        // Half resolution keeps snapshots small; normalized action coords are resolution-free.
        val w = max(2, (real.x / 2) and 1.inv())
        val h = max(2, (real.y / 2) and 1.inv())
        return Point(w, h)
    }

    private fun displayDensity(): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        return wm.defaultDisplay.densityDpi / 2
    }

    companion object {
        private const val TAG = "SkyDiveCapture"

        /** Whether the current mode needs a MediaProjection session. */
        fun modeNeedsProjection(mode: ScreenContextMode): Boolean =
            mode == ScreenContextMode.SCREENSHOT || mode == ScreenContextMode.BOTH
    }
}
