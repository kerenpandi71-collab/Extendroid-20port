package dev.extendroid.desktop

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * BlackBerry-style keyboard deck with a Gboard-inspired light theme, plus a
 * relative touchpad, shown inside the desktop host. Key events and pointer
 * events are handed to the caller for injection into the desktop display.
 */
class BbKeyboardPanel(
    context: Context,
    private val onKeys: (List<KeyEvent>) -> Unit,
    private val onMotion: (MotionEvent) -> Unit
) : LinearLayout(context) {

    private var dw = 1280
    private var dh = 720
    private var cursorX = 640f
    private var cursorY = 360f

    private var shift = false
    private var ctrl = false
    private var alt = false
    private var sym = false

    private val modifierViews = mutableMapOf<Int, TextView>()
    private val charMap by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }

    init {
        orientation = VERTICAL
        setBackgroundColor(PANEL_BG)
        val hpad = dp(6f)
        setPadding(hpad, dp(5f), hpad, dp(6f))
        addView(buildTouchpad(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(92f)))
        for (row in rows()) {
            val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(37f))
            lp.topMargin = dp(4f)
            addView(buildRow(row), lp)
        }
        refreshModifiers()
    }

    fun setDisplaySize(w: Int, h: Int) {
        dw = w.coerceAtLeast(1)
        dh = h.coerceAtLeast(1)
        cursorX = dw / 2f
        cursorY = dh / 2f
    }

    // -------------------------------------------------------------- layout

    private data class KeySpec(
        val label: String,
        val alt: String?,
        val code: Int,
        val weight: Float,
        val style: Int
    )

    private fun rows(): List<List<KeySpec>> = listOf(
        listOf(
            KeySpec("Back", null, KeyEvent.KEYCODE_BACK, 1f, STYLE_ACTION),
            KeySpec("Home", null, KeyEvent.KEYCODE_HOME, 1f, STYLE_ACTION),
            KeySpec("Menu", null, KeyEvent.KEYCODE_MENU, 1f, STYLE_ACTION)
        ),
        listOf(
            KeySpec("Q", "#", KeyEvent.KEYCODE_Q, 1f, STYLE_NORMAL),
            KeySpec("W", "1", KeyEvent.KEYCODE_W, 1f, STYLE_NORMAL),
            KeySpec("E", "2", KeyEvent.KEYCODE_E, 1f, STYLE_NORMAL),
            KeySpec("R", "3", KeyEvent.KEYCODE_R, 1f, STYLE_NORMAL),
            KeySpec("T", "(", KeyEvent.KEYCODE_T, 1f, STYLE_NORMAL),
            KeySpec("Y", ")", KeyEvent.KEYCODE_Y, 1f, STYLE_NORMAL),
            KeySpec("U", "_", KeyEvent.KEYCODE_U, 1f, STYLE_NORMAL),
            KeySpec("I", "-", KeyEvent.KEYCODE_I, 1f, STYLE_NORMAL),
            KeySpec("O", "+", KeyEvent.KEYCODE_O, 1f, STYLE_NORMAL),
            KeySpec("P", "@", KeyEvent.KEYCODE_P, 1f, STYLE_NORMAL)
        ),
        listOf(
            KeySpec("A", "*", KeyEvent.KEYCODE_A, 1f, STYLE_NORMAL),
            KeySpec("S", "4", KeyEvent.KEYCODE_S, 1f, STYLE_NORMAL),
            KeySpec("D", "5", KeyEvent.KEYCODE_D, 1f, STYLE_NORMAL),
            KeySpec("F", "6", KeyEvent.KEYCODE_F, 1f, STYLE_NORMAL),
            KeySpec("G", "/", KeyEvent.KEYCODE_G, 1f, STYLE_NORMAL),
            KeySpec("H", ":", KeyEvent.KEYCODE_H, 1f, STYLE_NORMAL),
            KeySpec("J", ";", KeyEvent.KEYCODE_J, 1f, STYLE_NORMAL),
            KeySpec("K", "'", KeyEvent.KEYCODE_K, 1f, STYLE_NORMAL),
            KeySpec("L", "\"", KeyEvent.KEYCODE_L, 1f, STYLE_NORMAL),
            KeySpec("Del", null, KeyEvent.KEYCODE_DEL, 1.2f, STYLE_ACTION)
        ),
        listOf(
            KeySpec("ALT", null, CODE_ALT, 1.15f, STYLE_MOD),
            KeySpec("Z", "7", KeyEvent.KEYCODE_Z, 1f, STYLE_NORMAL),
            KeySpec("X", "8", KeyEvent.KEYCODE_X, 1f, STYLE_NORMAL),
            KeySpec("C", "9", KeyEvent.KEYCODE_C, 1f, STYLE_NORMAL),
            KeySpec("V", "?", KeyEvent.KEYCODE_V, 1f, STYLE_NORMAL),
            KeySpec("B", "!", KeyEvent.KEYCODE_B, 1f, STYLE_NORMAL),
            KeySpec("N", ",", KeyEvent.KEYCODE_N, 1f, STYLE_NORMAL),
            KeySpec("M", ".", KeyEvent.KEYCODE_M, 1f, STYLE_NORMAL),
            KeySpec("Enter", null, KeyEvent.KEYCODE_ENTER, 1.3f, STYLE_ACCENT)
        ),
        listOf(
            KeySpec("CTRL", null, CODE_CTRL, 1.2f, STYLE_MOD),
            KeySpec("Shift", null, CODE_SHIFT, 1.2f, STYLE_MOD),
            KeySpec("Space", null, KeyEvent.KEYCODE_SPACE, 4.4f, STYLE_NORMAL),
            KeySpec("SYM", null, CODE_SYM, 1.2f, STYLE_MOD)
        )
    )

    private fun buildRow(row: List<KeySpec>): LinearLayout {
        val ll = LinearLayout(context)
        ll.orientation = HORIZONTAL
        for (spec in row) {
            val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, spec.weight)
            lp.setMargins(dp(2f), 0, dp(2f), 0)
            ll.addView(buildKey(spec), lp)
        }
        return ll
    }

    private fun buildKey(spec: KeySpec): TextView {
        val tv = TextView(context)
        tv.text = if (spec.alt != null) "${spec.alt}\n${spec.label}" else spec.label
        if (spec.alt != null) tv.setLines(2)
        tv.gravity = Gravity.CENTER
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (spec.alt != null) 9f else 11f)
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.setTextColor(if (spec.style == STYLE_ACCENT) ACCENT_TEXT else KEY_TEXT)
        tv.isClickable = true
        tv.background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            keyBackground(spec.style, false), null
        )
        if (spec.style == STYLE_MOD) modifierViews[spec.code] = tv
        tv.setOnClickListener { press(spec) }
        return tv
    }

    private fun keyBackground(style: Int, active: Boolean): GradientDrawable {
        val d = GradientDrawable()
        d.cornerRadius = dp(9f).toFloat()
        d.setColor(
            when {
                active -> ACCENT
                style == STYLE_ACCENT -> ACCENT
                style == STYLE_ACTION || style == STYLE_MOD -> ACTION_BG
                else -> KEY_BG
            }
        )
        return d
    }

    // ------------------------------------------------------------- actions

    private fun press(spec: KeySpec) {
        when (spec.code) {
            CODE_SHIFT -> shift = !shift
            CODE_CTRL -> ctrl = !ctrl
            CODE_ALT -> alt = !alt
            CODE_SYM -> sym = !sym
            else -> {
                onKeys(eventsFor(spec))
                shift = false
                ctrl = false
                alt = false
            }
        }
        refreshModifiers()
    }

    private fun eventsFor(spec: KeySpec): List<KeyEvent> {
        if (sym && spec.alt != null) {
            return charMap.getEvents(charArrayOf(spec.alt.first()))?.toList() ?: emptyList()
        }
        val now = SystemClock.uptimeMillis()
        val meta = stickyMeta()
        return listOf(
            KeyEvent(now, now, KeyEvent.ACTION_DOWN, spec.code, 0, meta),
            KeyEvent(now, now, KeyEvent.ACTION_UP, spec.code, 0, meta)
        )
    }

    private fun stickyMeta(): Int {
        var m = 0
        if (shift) m = m or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_ON
        if (ctrl) m = m or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_ON
        if (alt) m = m or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_ON
        return m
    }

    private fun refreshModifiers() {
        for ((code, view) in modifierViews) {
            val active = when (code) {
                CODE_SHIFT -> shift
                CODE_CTRL -> ctrl
                CODE_ALT -> alt
                else -> sym
            }
            view.background = RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF),
                keyBackground(STYLE_MOD, active), null
            )
            view.setTextColor(if (active) ACCENT_TEXT else KEY_TEXT)
        }
    }

    // ------------------------------------------------------------ touchpad

    private fun buildTouchpad(): View {
        val pad = PadView()
        val lp = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        return pad.also { it.layoutParams = lp }
    }

    private fun moveCursor(dx: Float, dy: Float, padWidth: Int) {
        val scale = dw.toFloat() / padWidth.coerceAtLeast(1) * 1.5f
        cursorX = (cursorX + dx * scale).coerceIn(0f, dw - 1f)
        cursorY = (cursorY + dy * scale).coerceIn(0f, dh - 1f)
    }

    private fun sendHover() {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, cursorX, cursorY, 0)
        ev.source = InputDevice.SOURCE_MOUSE
        onMotion(ev)
    }

    private fun sendClick() {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        val up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, cursorX, cursorY, 0)
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        onMotion(down)
        onMotion(up)
    }

    private inner class PadView : View(context) {
        private var lastX = 0f
        private var lastY = 0f
        private var downTime = 0L
        private var moved = 0f
        private var secondFinger = false
        private val slop = dp(22f).toFloat()

        init {
            background = GradientDrawable().apply {
                setColor(PAD_BG)
                cornerRadius = dp(12f).toFloat()
            }
            isClickable = true
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.x
                    lastY = e.y
                    downTime = SystemClock.uptimeMillis()
                    moved = 0f
                    secondFinger = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> secondFinger = true
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    lastX = e.x
                    lastY = e.y
                    moved += abs(dx) + abs(dy)
                    moveCursor(dx, dy, width)
                    sendHover()
                }
                MotionEvent.ACTION_UP -> {
                    if (secondFinger) {
                        tapBack()
                    } else if (moved < slop && SystemClock.uptimeMillis() - downTime < 300) {
                        sendClick()
                    }
                }
            }
            return true
        }

        private fun tapBack() {
            val now = SystemClock.uptimeMillis()
            onKeys(
                listOf(
                    KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0),
                    KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0)
                )
            )
        }
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val CODE_SHIFT = -101
        private const val CODE_CTRL = -102
        private const val CODE_ALT = -103
        private const val CODE_SYM = -104

        private const val STYLE_NORMAL = 0
        private const val STYLE_ACTION = 1
        private const val STYLE_ACCENT = 2
        private const val STYLE_MOD = 3

        private val PANEL_BG = 0xFF1B1E24.toInt()
        private val KEY_BG = 0xFF3C4450.toInt()
        private val ACTION_BG = 0xFF2A2F38.toInt()
        private val PAD_BG = 0xFF262B33.toInt()
        private val ACCENT = 0xFF8AB4F8.toInt()
        private val ACCENT_TEXT = 0xFF1B1E24.toInt()
        private val KEY_TEXT = 0xFFE8EAED.toInt()
    }
}
