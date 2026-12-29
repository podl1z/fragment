package ru.podl1z.fragment

import android.content.Context
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import android.graphics.*
import android.os.Build
import android.view.*
import android.window.OnBackInvokedDispatcher
import kotlin.math.*

// These overlays require live callbacks and are never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
class EdgeView(context: Context, private val opt: Options, private val fire: () -> Unit) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var startX = 0f
    private var startY = 0f
    private var lastTap = 0L
    init { contentDescription = "Сделать частичный снимок" }
    override fun performClick(): Boolean {
        super.performClick()
        fire()
        return true
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }
    override fun onDraw(canvas: Canvas) {
        val x = if (opt.right) width - 5*d else 5*d
        paint.color = Color.BLACK
        paint.alpha = opt.opacity * 12 / 10
        canvas.drawRoundRect(x-3*d, 0f, x+3*d, height.toFloat(), 3*d, 3*d, paint)
        paint.color = Color.WHITE
        paint.alpha = opt.opacity * 255 / 100
        canvas.drawRoundRect(x-2*d, d, x+2*d, height-d, 2*d, 2*d, paint)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { startX = e.rawX; startY = e.rawY }
            MotionEvent.ACTION_UP -> {
                val dx = (e.rawX-startX)/d
                val dy = (e.rawY-startY)/d
                if (opt.gesture == Trigger.DOUBLE) {
                    if (hypot(dx, dy) < 12 && e.eventTime - e.downTime < 300) {
                        if (lastTap != 0L && e.eventTime - lastTap < 350) {
                            lastTap = 0; performClick()
                        } else lastTap = e.eventTime
                    } else lastTap = 0
                } else if (matchesSwipe(opt.gesture, opt.right, dx, dy)) performClick()
            }
            MotionEvent.ACTION_CANCEL -> lastTap = 0
        }
        return true
    }
}

@android.annotation.SuppressLint("ViewConstructor")
class SelectionView(
    context: Context, private val frame: Bitmap, private val opt: Options,
    private val finish: (Crop?) -> Unit
) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 14*d
        textAlign = Paint.Align.CENTER
    }
    private val screen = RectF()
    private val box = RectF()
    private val lens = Path()
    private var sx = 0f
    private var sy = 0f
    private var x = 0f
    private var y = 0f
    private var dragging = false
    private var cancelHit = false
    private var pointer = -1
    private val closeX get() = width - 38*d
    private val closeY get() = 72*d

    init {
        isFocusableInTouchMode = true
        contentDescription = "Выделите фрагмент. Для отмены нажмите Назад."
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
        if (Build.VERSION.SDK_INT >= 33) {
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY
            ) { finish(null) }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) finish(null)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        finish(null)
        return true
    }

    private fun region() = crop(sx, sy, x, y, width, height, frame.width, frame.height)
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer = e.getPointerId(0)
                sx = e.x; sy = e.y; x = sx; y = sy
                cancelHit = hypot(sx-closeX, sy-closeY) <= 25*d
            }
            MotionEvent.ACTION_CANCEL -> finish(null)
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.findPointerIndex(pointer)
                if (i < 0) return true
                x = e.getX(i).coerceIn(0f, width.toFloat())
                y = e.getY(i).coerceIn(0f, height.toFloat())
                dragging = dragging || hypot(x-sx, y-sy) >= 5*d
                if (e.actionMasked != MotionEvent.ACTION_MOVE && e.actionIndex == i) {
                    if (dragging && !cancelHit) finish(region()) else performClick()
                }
            }
        }
        invalidate()
        return true
    }

    private fun pill(c: Canvas, text: String, center: Float, cy: Float) {
        val half = label.measureText(text)/2 + 16*d
        val cx = center.coerceIn(min(half+6*d, width/2f), max(width-half-6*d, width/2f))
        p.color = 0xEB142623.toInt()
        c.drawRoundRect(cx-half, cy-18*d, cx+half, cy+18*d, 18*d, 18*d, p)
        c.drawText(text, cx, cy-(label.ascent()+label.descent())/2, label)
    }

    override fun onDraw(c: Canvas) {
        screen.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawBitmap(frame, null, screen, null)
        if (!dragging || cancelHit) {
            c.drawColor(0x73000000)
            pill(c, "Выделите область", width/2f, 72*d)
            p.color = 0xDB142623.toInt()
            c.drawCircle(closeX, closeY, 20*d, p)
            p.color = Color.WHITE; p.strokeWidth = 2*d; p.strokeCap = Paint.Cap.ROUND
            for (s in listOf(-1,1)) c.drawLine(closeX-6*d, closeY-6*d*s, closeX+6*d, closeY+6*d*s, p)
            return
        }
        box.set(min(sx,x), min(sy,y), max(sx,x), max(sy,y))
        c.withSave {
            clipOutRect(box)
            drawColor(0x73000000)
        }
        p.style = Paint.Style.STROKE
        p.color = Color.WHITE; p.strokeWidth = 1.4f*d
        c.drawRect(box, p)
        p.style = Paint.Style.FILL
        for (a in listOf(sx,x)) for (b in listOf(sy,y)) c.drawCircle(a,b,3*d,p)
        if (opt.dimensions) region()?.let {
            val cy = (if (y > sy) sy-28*d else sy+28*d).coerceIn(30*d, max(30*d,height-30*d))
            pill(c, "${it.w} × ${it.h}", box.centerX(), cy)
        }
        if (opt.loupe) {
            val radius = 44*d
            val lx = x.coerceIn(min(radius+6*d,width/2f), max(width-radius-6*d,width/2f))
            val ly = if (y > 140*d) y-90*d else y+90*d
            lens.rewind()
            lens.addCircle(lx, ly, radius, Path.Direction.CW)
            c.withClip(lens) {
                drawColor(Color.DKGRAY)
                translate(lx,ly)
                scale(2.4f,2.4f)
                translate(-x,-y)
                drawBitmap(frame, null, screen, null)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2*d; p.color = Color.WHITE
            c.drawCircle(lx, ly, radius, p)
            for (i in 0..1) {
                p.color = if (i==0) Color.BLACK else Color.WHITE
                p.strokeWidth = if (i==0) 2*d else d
                c.drawLine(lx-9*d,ly,lx+9*d,ly,p)
                c.drawLine(lx,ly-9*d,lx,ly+9*d,p)
            }
            p.style = Paint.Style.FILL
        }
    }
}
