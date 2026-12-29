package ru.podl1z.fragment

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.*
import android.os.*
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.createBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Keeps the process foreground only between user consent and the first frame. */
class ProjectionGuard : Service() {
    private val handler = Handler(Looper.getMainLooper())
    override fun onBind(intent: Intent?) = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val receiver = intent?.getParcelableExtra<ResultReceiver>("ready")
        try {
            val channel = "single_frame"
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "Разовый снимок", NotificationManager.IMPORTANCE_LOW)
            )
            val note = Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.ic_frame)
                .setContentTitle("Фрагмент")
                .setContentText("Получаем один кадр экрана")
                .setOngoing(true)
                .setForegroundServiceBehaviorIfAvailable()
                .build()
            startForeground(23, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            receiver?.send(Activity.RESULT_OK, null)
            handler.postDelayed({ stopSelf(startId) }, 8000)
        } catch (_: RuntimeException) {
            receiver?.send(Activity.RESULT_CANCELED, null)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun Notification.Builder.setForegroundServiceBehaviorIfAvailable() = apply {
        if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

/** A transparent foreground window leaves the previous app visible during consent. */
class SingleCaptureActivity : ComponentActivity() {
    private val manager by lazy { getSystemService(MediaProjectionManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var guardStarted = false
    private var approved = false
    private var captured: Bitmap? = null
    private var optionsForFrame = Options()
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (projection != null) cancelCapture()
        }
    }

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null || locked()) {
            finish()
        } else {
            approved = true
            lifecycleScope.launch {
                try {
                    optionsForFrame = options.first()
                    // Let the consent sheet and the notification shade finish closing.
                    delay(optionsForFrame.shadeDelay.toLong())
                    if (isFinishing || locked()) { finish(); return@launch }
                    val ready = CompletableDeferred<Boolean>()
                    val resultReceiver = object : ResultReceiver(handler) {
                        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                            ready.complete(resultCode == RESULT_OK)
                        }
                    }
                    guardStarted = true
                    startForegroundService(Intent(this@SingleCaptureActivity, ProjectionGuard::class.java)
                        .putExtra("ready", resultReceiver))
                    check(withTimeoutOrNull(3500) { ready.await() } == true)
                    if (isFinishing || locked()) { cancelCapture(); return@launch }
                    requestFrame(data)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { fail() }
            }
        }
    }

    private fun locked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
        !getSystemService(PowerManager::class.java).isInteractive

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        if (savedInstanceState != null || locked() || isInMultiWindowMode) {
            if (isInMultiWindowMode) message("Для разового снимка разверните приложение на весь экран")
            finish()
            return
        }
        try {
            val request = if (Build.VERSION.SDK_INT >= 34)
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
            consent.launch(request)
        } catch (_: RuntimeException) { fail() }
    }

    private fun requestFrame(data: Intent) {
        val bounds = windowManager.maximumWindowMetrics.bounds
        val w = bounds.width()
        val h = bounds.height()
        val session = checkNotNull(manager.getMediaProjection(RESULT_OK, data))
        projection = session
        session.registerCallback(callback, handler)
        val frames = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = frames
        frames.setOnImageAvailableListener({ source ->
            if (reader !== source) return@setOnImageAvailableListener
            try {
                val bitmap = source.acquireLatestImage()?.use { it.asScreenBitmap() }
                    ?: return@setOnImageAvailableListener
                stopProjection()
                if (locked() || isFinishing) {
                    bitmap.recycle()
                    finish()
                } else {
                    captured = bitmap
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    setContentView(SelectionView(this, bitmap, optionsForFrame, ::complete))
                }
            } catch (_: RuntimeException) { fail() }
        }, handler)
        display = checkNotNull(session.createVirtualDisplay(
            "Fragment", w, h, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, frames.surface, null, handler))
        handler.postDelayed({ if (projection === session) fail() }, 3500)
    }

    private fun Image.asScreenBitmap(): Bitmap {
        val plane = planes.first()
        check(plane.pixelStride == 4 && plane.rowStride >= width * 4)
        val buffer = plane.buffer
        val rowBytes = width * 4
        // The last scanline is not guaranteed to include the alignment padding.
        val pixels = if (plane.rowStride == rowBytes) buffer else {
            val packed = java.nio.ByteBuffer.allocateDirect(rowBytes * height)
            for (y in 0 until height) {
                val start = y * plane.rowStride
                buffer.limit(start + rowBytes)
                buffer.position(start)
                packed.put(buffer)
            }
            packed.flip()
            packed
        }
        return createBitmap(width, height).apply {
            copyPixelsFromBuffer(pixels)
        }
    }

    private fun complete(crop: Crop?) {
        val image = captured ?: return
        if (crop == null || locked()) { finish(); return }
        captured = null
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { encodeClip(image, crop) }
                if (!locked() && !isFinishing) {
                    publishClip(uri)
                    if (optionsForFrame.haptic) vibrateTick()
                    if (Build.VERSION.SDK_INT < 33) message("Фрагмент скопирован")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { message("Не удалось скопировать фрагмент") }
            finally { finish() }
        }
    }

    private fun stopProjection() {
        val session = projection
        projection = null
        reader?.setOnImageAvailableListener(null, null)
        display?.release()
        display = null
        reader?.close()
        reader = null
        session?.unregisterCallback(callback)
        session?.stop()
        if (guardStarted) {
            stopService(Intent(this, ProjectionGuard::class.java))
            guardStarted = false
        }
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun fail() {
        message("Разовый снимок недоступен. Проверьте разрешение на захват экрана.")
        cancelCapture()
    }
    private fun cancelCapture() {
        stopProjection()
        finish()
    }
    override fun onStop() {
        if (approved) cancelCapture()
        super.onStop()
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopProjection()
        captured = null
        super.onDestroy()
    }
}
