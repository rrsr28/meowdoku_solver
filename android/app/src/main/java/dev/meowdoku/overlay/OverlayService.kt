package dev.meowdoku.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "dev.meowdoku.overlay.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL = "overlay"
        private const val NOTIFICATION_ID = 1
        private const val WORK_WIDTH = 900f
    }

    private class Result(val markers: List<Marker>?, val message: String)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var windows: WindowManager
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var markerView: MarkerView? = null
    private var bubble: BubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var busy = false
    private var screenW = 0
    private var screenH = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection != null) return START_NOT_STICKY // already running

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        }
        startForegroundNow()
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            setUpCapture(code, data)
            setUpViews()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNow() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Overlay", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        @Suppress("DEPRECATION")
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Meowdoku Overlay is running")
            .setContentText("Tap the cat button over the game.")
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun setUpCapture(code: Int, data: Intent) {
        windows = getSystemService(WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = windows.maximumWindowMetrics.bounds
            screenW = bounds.width(); screenH = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION") windows.defaultDisplay.getRealMetrics(metrics)
            screenW = metrics.widthPixels; screenH = metrics.heightPixels
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = manager.getMediaProjection(code, data)
        // Android 14 requires a callback before the first virtual display.
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopSelf() } }
        }, main)
        projection = p
        val imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        reader = imageReader
        display = p.createVirtualDisplay(
            "meowdoku", screenW, screenH, resources.configuration.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.surface, null, null,
        )
    }

    private fun overlayParams(touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val size = if (touchable) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT
        return WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun setUpViews() {
        val markers = MarkerView(this)
        windows.addView(markers, overlayParams(touchable = false))
        markerView = markers

        val params = overlayParams(touchable = true).apply {
            x = (screenW * 0.8f).toInt()
            y = (screenH * 0.25f).toInt()
        }
        val button = BubbleView(
            this,
            onTap = { onBubbleTap() },
            onDrag = { dx, dy ->
                params.x += dx; params.y += dy
                windows.updateViewLayout(bubble, params)
            },
        )
        windows.addView(button, params)
        bubble = button
        bubbleParams = params
    }

    private fun onBubbleTap() {
        if (busy) return
        val markers = markerView ?: return
        if (markers.hasMarkers) { markers.clear(); return }
        busy = true
        bubble?.working = true
        bubble?.alpha = 0f // keep the button out of the captured frame
        main.postDelayed({ grabFrame(attempt = 0) }, 250)
    }

    private fun grabFrame(attempt: Int) {
        val image = reader?.acquireLatestImage()
        if (image == null) {
            if (attempt < 8) main.postDelayed({ grabFrame(attempt + 1) }, 100)
            else finish(Result(null, "Could not capture the screen. Try again."))
            return
        }
        val bitmap = try { toBitmap(image) } finally { image.close() }
        bubble?.alpha = 1f
        worker.execute {
            val result = try { process(bitmap) } catch (e: BoardNotFound) {
                Result(null, e.message ?: "No puzzle found.")
            } catch (e: Exception) {
                Result(null, "Something went wrong: ${e.message}")
            }
            main.post { finish(result) }
        }
    }

    private fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val rowPadding = plane.rowStride - plane.pixelStride * image.width
        val wide = Bitmap.createBitmap(image.width + rowPadding / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
        wide.copyPixelsFromBuffer(plane.buffer)
        return Bitmap.createBitmap(wide, 0, 0, image.width, image.height)
    }

    private fun process(source: Bitmap): Result {
        val scale = min(1f, WORK_WIDTH / source.width)
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(source, (source.width * scale).roundToInt(), (source.height * scale).roundToInt(), true)
        } else source
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)

        val board = BoardReader.read(px, small.width, small.height)
        var locked: Set<Int> = board.locked
        var solutions = Solver.solve(board.n, board.regions, locked)
        if (solutions.isEmpty() && locked.isNotEmpty()) {
            // A cat may have been detected where there is none: retry without them.
            locked = emptySet()
            solutions = Solver.solve(board.n, board.regions, locked)
        }
        if (solutions.isEmpty()) {
            return Result(null, "No solution found. The board may have been misread.")
        }
        val markers = solutions[0].filter { it !in locked }.map {
            val cell = board.cells[it]
            Marker(((cell.x + cell.s / 2) / scale).toFloat(), ((cell.y + cell.s / 2) / scale).toFloat(), (cell.s / scale).toFloat())
        }
        val note = if (solutions.size > 1) "More than one answer fits, so the board may be misread. Showing one." else "Solved ${board.n}x${board.n}."
        return Result(markers, note)
    }

    private fun finish(result: Result) {
        busy = false
        bubble?.working = false
        bubble?.alpha = 1f
        result.markers?.let { markerView?.show(it) }
        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        markerView?.let { runCatching { windows.removeView(it) } }
        bubble?.let { runCatching { windows.removeView(it) } }
        display?.release()
        reader?.close()
        projection?.stop()
        worker.shutdownNow()
        super.onDestroy()
    }
}
