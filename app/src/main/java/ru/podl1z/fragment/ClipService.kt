package ru.podl1z.fragment

import android.accessibilityservice.*
import android.app.KeyguardManager
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.media.AudioManager
import android.os.*
import android.util.Log
import android.view.*
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.roundToInt

class ClipService : AccessibilityService() {
    companion object {
        val connected = MutableStateFlow<ClipService?>(null)
        val disconnectedQuickly = MutableStateFlow(false)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
        !getSystemService(PowerManager::class.java).isInteractive
    private var opt = Options()
    private var edge: View? = null
    private var overlay: SelectionView? = null
    private var frame: Bitmap? = null
    private var busy = false
    private var generation = 0
    private var registered = false
    private var showEdge: Job? = null
    private var timeout: Job? = null
    private var hold: Job? = null
    private val sequence = PressSequence()
    private var heldKey = 0

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            resetKeys()
            closeSelection()
        }
    }

    private var connectedAt = 0L
    override fun onServiceConnected() {
        super.onServiceConnected()
        if (registered) return
        connectedAt = SystemClock.elapsedRealtime()
        Log.i("FragmentService", "Connected")
        registered = true
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        disconnectedQuickly.value = false
        connected.value = this
        Log.i("FragmentService", "Ready")
        scope.launch(Dispatchers.IO) { cleanClips() }
        scope.launch {
            options.collect {
                val keyChange = it.keys != opt.keys || it.up != opt.up
                opt = it
                if (keyChange) resetKeys()
                val info = serviceInfo
                val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                val flags = if (opt.keys) info.flags or flag else info.flags and flag.inv()
                if (flags != info.flags) {
                    info.flags = flags
                    serviceInfo = info
                }
                refreshEdge()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = closeSelection()
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (registered) closeSelection()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        val duration = SystemClock.elapsedRealtime() - connectedAt
        Log.i("FragmentService", "Unbound after $duration ms")
        if (connected.value === this) disconnectedQuickly.value = duration in 0L..3000L
        if (connected.value === this) connected.value = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Log.i("FragmentService", "Destroyed")
        if (registered) unregisterReceiver(screen)
        registered = false
        if (connected.value === this) connected.value = null
        scope.cancel()
        resetKeys()
        closeSelection()
        super.onDestroy()
    }

    private fun resetKeys() {
        hold?.cancel()
        timeout?.cancel()
        sequence.clear()
        heldKey = 0
    }

    private fun step() {
        try {
            audio.adjustVolume(if (opt.up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI)
        } catch (_: SecurityException) {
            scope.launch { updateOptions { it.copy(keys = false) } }
            message("Запуск кнопкой отключён. Система запретила изменение громкости.")
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val key = if (opt.up) KeyEvent.KEYCODE_VOLUME_UP else KeyEvent.KEYCODE_VOLUME_DOWN
        if (!opt.keys || event.keyCode != key) return false
        if (event.action == KeyEvent.ACTION_UP) {
            if (heldKey != key) return false
            heldKey = 0
            hold?.cancel()
            if (event.isCanceled) resetKeys() else sequence.release()
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN || locked || audio.mode != AudioManager.MODE_NORMAL ||
            audio.isVolumeFixed || (event.repeatCount > 0 && heldKey != key)) {
            resetKeys()
            return false
        }
        heldKey = key
        // Some devices send only DOWN and UP to the accessibility service. Drive
        // repeats ourselves and consume platform repeats to avoid double steps.
        if (event.repeatCount > 0) return true
        when (sequence.down(event.eventTime, opt.interval)) {
            PressSequence.Action.WAIT -> {
                timeout?.cancel()
                hold?.cancel()
                hold = scope.launch {
                    delay(maxOf(500L, opt.interval + 100L))
                    // Bound repeats in case the system drops the matching UP.
                    repeat(28) {
                        if (heldKey != key || locked || audio.mode != AudioManager.MODE_NORMAL) return@launch
                        step()
                        delay(115)
                    }
                }
                timeout = scope.launch {
                    delay(opt.interval.toLong())
                    if (!locked && audio.mode == AudioManager.MODE_NORMAL &&
                        sequence.timeout() == PressSequence.Action.STEP) step()
                }
            }
            PressSequence.Action.CAPTURE -> { timeout?.cancel(); hold?.cancel(); capture() }
            else -> Unit
        }
        return true
    }

    private fun params(w: Int, h: Int, flags: Int) = LayoutParams(
        w, h, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
    ).apply {
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setFitInsetsTypes(0)
        title = "Фрагмент"
    }

    private fun hideEdge() {
        showEdge?.cancel()
        edge?.let { wm.removeViewImmediate(it) }
        edge = null
    }

    // The preference denotes a physical edge, independent of text direction.
    @android.annotation.SuppressLint("RtlHardcoded")
    private fun refreshEdge() {
        hideEdge()
        if (!registered || !opt.edge || busy || locked) return
        showEdge = scope.launch {
            delay(100)
            if (busy || locked) return@launch
            val d = resources.displayMetrics.density
            val screenHeight = wm.currentWindowMetrics.bounds.height()
            val height = (opt.height*d).roundToInt().coerceAtMost(screenHeight/2)
            val layout = params((20*d).roundToInt(), height, LayoutParams.FLAG_NOT_FOCUSABLE).apply {
                gravity = Gravity.TOP or if (opt.right) Gravity.RIGHT else Gravity.LEFT
                y = ((screenHeight-height)*opt.position/100f).roundToInt()
            }
            val handle = EdgeView(this@ClipService, opt) { capture() }
            try {
                wm.addView(handle, layout)
                edge = handle
            } catch (_: RuntimeException) { message("Не удалось показать боковую полоску") }
        }
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    fun capture(shade: Boolean = false) {
        if (busy || locked || !registered) return
        busy = true
        val id = ++generation
        hideEdge()
        scope.launch {
            delay(if (shade) opt.shadeDelay.toLong() else 70L)
            if (id != generation) return@launch
            if (locked) { closeSelection(); return@launch }
            requestFrame(id, true)
            delay(3500)
            if (id == generation && overlay == null && busy) fail("Нет ответа от системы")
        }
    }

    private fun requestFrame(id: Int, retry: Boolean) {
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    result.hardwareBuffer.use { buffer ->
                        if (id != generation || locked) {
                            if (id == generation) closeSelection()
                            return
                        }
                        val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        if (hardware == null) { fail("Не удалось прочитать снимок"); return }
                        scope.launch {
                            val bitmap = withContext(Dispatchers.Default) {
                                try { hardware.copy(Bitmap.Config.ARGB_8888, false) }
                                finally { hardware.recycle() }
                            }
                            if (id != generation) { bitmap?.recycle(); return@launch }
                            if (bitmap == null || locked) { closeSelection(); return@launch }
                            select(bitmap)
                        }
                    }
                }
                override fun onFailure(errorCode: Int) {
                    if (id != generation) return
                    if (retry && errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        scope.launch {
                            delay(450)
                            if (id == generation && !locked) requestFrame(id, false)
                        }
                    } else fail("Снимок недоступен. Возможно, экран защищён.")
                }
            })
        } catch (_: SecurityException) { fail("Проверьте службу специальных возможностей") }
    }

    private fun select(bitmap: Bitmap) {
        frame = bitmap
        val view = SelectionView(this, bitmap, opt, ::complete)
        try {
            wm.addView(view, params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
                LayoutParams.FLAG_SECURE))
            overlay = view
        } catch (_: RuntimeException) { fail("Не удалось открыть выделение") }
    }

    private fun complete(crop: Crop?) {
        val image = frame ?: return
        if (crop == null || locked) { closeSelection(); return }
        frame = null
        overlay?.let { wm.removeViewImmediate(it) }
        overlay = null
        val id = ++generation
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    try { encodeClip(image, crop) } finally { image.recycle() }
                }
                if (generation != id || locked) return@launch
                publishClip(uri)
                if (opt.haptic) vibrateTick()
                if (Build.VERSION.SDK_INT < 33) message("Фрагмент скопирован")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message("Не удалось скопировать фрагмент")
            } finally { if (id == generation) closeSelection() }
        }
    }

    private fun fail(reason: String) { message(reason); closeSelection() }
    private fun closeSelection() {
        generation++
        overlay?.let { wm.removeViewImmediate(it) }
        overlay = null
        frame?.recycle()
        frame = null
        busy = false
        refreshEdge()
    }
}
