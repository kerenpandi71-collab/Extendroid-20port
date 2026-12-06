package dev.extendroid.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Software mouse for the desktop display: keeps a cursor position in display
 * coordinates, draws it over the mirrored surface and injects real mouse events
 * (SOURCE_MOUSE, hover, button press/release, wheel) into the desktop display.
 */
class VirtualMouse(
    private val inject: (MotionEvent) -> Unit,
    private val cursor: CursorView
) {
    var dw = 1920
        private set
    var dh = 1080
        private set
    var x = 960f
        private set
    var y = 540f
        private set

    private var buttons = 0
    private var downTime = 0L

    fun setDisplaySize(w: Int, h: Int) {
        dw = w.coerceAtLeast(1)
        dh = h.coerceAtLeast(1)
        x = dw / 2f
        y = dh / 2f
        cursor.setPosition(x, y, dw, dh)
    }

    fun moveBy(dx: Float, dy: Float) {
        x = (x + dx).coerceIn(0f, dw - 1f)
        y = (y + dy).coerceIn(0f, dh - 1f)
        cursor.setPosition(x, y, dw, dh)
        val now = SystemClock.uptimeMillis()
        if (buttons != 0) send(MotionEvent.ACTION_MOVE, now, buttons, 0)
        else send(MotionEvent.ACTION_HOVER_MOVE, now, 0, 0)
    }

    fun press(button: Int) {
        if (buttons and button != 0) return
        val now = SystemClock.uptimeMillis()
        val first = buttons == 0
        buttons = buttons or button
        if (first) {
            downTime = now
            send(MotionEvent.ACTION_HOVER_EXIT, now, 0, 0)
            send(MotionEvent.ACTION_DOWN, now, buttons, 0)
        }
        send(MotionEvent.ACTION_BUTTON_PRESS, now, buttons, button)
    }

    fun release(button: Int) {
        if (buttons and button == 0) return
        val now = SystemClock.uptimeMillis()
        buttons = buttons and button.inv()
        send(MotionEvent.ACTION_BUTTON_RELEASE, now, buttons, button)
        if (buttons == 0) {
            send(MotionEvent.ACTION_UP, now, 0, 0)
            send(MotionEvent.ACTION_HOVER_ENTER, now, 0, 0)
        }
    }

    fun click(button: Int) {
        press(button)
        release(button)
    }

    fun releaseAll() {
        release(MotionEvent.BUTTON_SECONDARY)
        release(MotionEvent.BUTTON_PRIMARY)
    }

    fun scroll(v: Float, h: Float) {
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = this@VirtualMouse.x; this.y = this@VirtualMouse.y
            setAxisValue(MotionEvent.AXIS_VSCROLL, v)
            setAxisValue(MotionEvent.AXIS_HSCROLL, h)
        })
        val ev = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_SCROLL, 1, props, coords,
            0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0
        )
        inject(ev)
    }

    private fun send(action: Int, now: Long, buttonState: Int, actionButton: Int) {
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = this@VirtualMouse.x; this.y = this@VirtualMouse.y
            pressure = if (buttonState != 0) 1f else 0f
            size = 1f
        })
        val dt = if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE ||
            action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_BUTTON_PRESS ||
            action == MotionEvent.ACTION_BUTTON_RELEASE
        ) downTime else now
        val ev = MotionEvent.obtain(
            dt, now, action, 1, props, coords,
            0, buttonState, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0
        )
        if (actionButton != 0) {
            try {
                MotionEvent::class.java.getMethod("setActionButton", Int::class.javaPrimitiveType)
                    .invoke(ev, actionButton)
            } catch (_: Throwable) {
            }
        }
        inject(ev)
    }
}

/** Draws the software cursor over the mirrored surface; never consumes touches. */
class CursorView(context: Context) : View(context) {
    var target: View? = null
    private var dx = 0f
    private var dy = 0f
    private var dw = 1
    private var dh = 1
    private val density = resources.displayMetrics.density
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(0f, 17f); lineTo(4.2f, 13f); lineTo(7f, 19.5f)
        lineTo(9.6f, 18.4f); lineTo(6.9f, 12.2f); lineTo(12.5f, 12.2f); close()
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 1.3f; strokeJoin = Paint.Join.ROUND
    }

    init {
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    fun setPosition(x: Float, y: Float, w: Int, h: Int) {
        dx = x; dy = y; dw = w; dh = h
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    override fun onDraw(canvas: Canvas) {
        val t = target ?: return
        if (visibility != VISIBLE || t.width == 0) return
        val px = t.left + dx * t.width / dw
        val py = t.top + dy * t.height / dh
        canvas.save()
        canvas.translate(px, py)
        canvas.scale(density * 1.1f, density * 1.1f)
        canvas.drawPath(arrow, fill)
        canvas.drawPath(arrow, stroke)
        canvas.restore()
    }
}

/**
 * Turns finger gestures on a surface into mouse actions, like a laptop touchpad:
 * one finger moves, tap = left click, two-finger tap = right click, two-finger
 * drag = scroll, tap then touch-and-move = drag with the left button held.
 */
class TouchpadGestures(
    private val mouse: VirtualMouse,
    private val speed: () -> Float
) {
    private val main = Handler(Looper.getMainLooper())
    private var lastX = 0f
    private var lastY = 0f
    private var downAt = 0L
    private var travel = 0f
    private var maxPointers = 0
    private var scrollAccV = 0f
    private var scrollAccH = 0f
    private var lastTapUp = 0L
    private var dragging = false
    private var pendingClick: Runnable? = null

    fun onTouch(e: MotionEvent, view: View): Boolean {
        val density = view.resources.displayMetrics.density
        val slop = 10f * density
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y
                downAt = SystemClock.uptimeMillis()
                travel = 0f
                maxPointers = 1
                scrollAccV = 0f; scrollAccH = 0f
                // Second touch shortly after a tap starts a drag.
                if (downAt - lastTapUp < 260 && pendingClick != null) {
                    main.removeCallbacks(pendingClick!!)
                    pendingClick = null
                    dragging = true
                    mouse.press(MotionEvent.BUTTON_PRIMARY)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointers = maxOf(maxPointers, e.pointerCount)
                lastX = avgX(e); lastY = avgY(e)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Re-anchor on the remaining finger(s) to avoid jumps.
                val skip = e.actionIndex
                var sx = 0f; var sy = 0f; var n = 0
                for (i in 0 until e.pointerCount) if (i != skip) { sx += e.getX(i); sy += e.getY(i); n++ }
                if (n > 0) { lastX = sx / n; lastY = sy / n }
            }
            MotionEvent.ACTION_MOVE -> {
                val cx = avgX(e); val cy = avgY(e)
                val dx = cx - lastX; val dy = cy - lastY
                lastX = cx; lastY = cy
                travel += abs(dx) + abs(dy)
                if (e.pointerCount >= 2) {
                    scrollAccV += dy / (18f * density)
                    scrollAccH += dx / (18f * density)
                    val v = scrollAccV.toInt(); val h = scrollAccH.toInt()
                    if (v != 0 || h != 0) {
                        mouse.scroll(v.toFloat(), -h.toFloat())
                        scrollAccV -= v; scrollAccH -= h
                    }
                } else if (travel > slop * 0.3f) {
                    val k = speed() * accel(hypot(dx, dy) / density)
                    mouse.moveBy(dx * k, dy * k)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val quick = SystemClock.uptimeMillis() - downAt < 250 && travel < slop
                if (dragging) {
                    dragging = false
                    mouse.release(MotionEvent.BUTTON_PRIMARY)
                } else if (e.actionMasked == MotionEvent.ACTION_UP && quick) {
                    if (maxPointers >= 2) {
                        mouse.click(MotionEvent.BUTTON_SECONDARY)
                    } else {
                        lastTapUp = SystemClock.uptimeMillis()
                        val r = Runnable {
                            pendingClick = null
                            mouse.click(MotionEvent.BUTTON_PRIMARY)
                        }
                        pendingClick = r
                        main.postDelayed(r, 200)
                    }
                }
            }
        }
        return true
    }

    private fun accel(dpPerEvent: Float): Float = (0.7f + dpPerEvent / 14f).coerceIn(0.7f, 2.6f)

    private fun avgX(e: MotionEvent): Float {
        var s = 0f; for (i in 0 until e.pointerCount) s += e.getX(i); return s / e.pointerCount
    }

    private fun avgY(e: MotionEvent): Float {
        var s = 0f; for (i in 0 until e.pointerCount) s += e.getY(i); return s / e.pointerCount
    }
}
