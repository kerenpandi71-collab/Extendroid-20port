package dev.extendroid.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Laptop deck after NarYuki Dextop's laptop mode: a full laptop keyboard
 * (function row, number row, QWERTY, modifiers and arrows) in a dark Gboard
 * look, and a touchpad with left/right buttons below it that drives the
 * [VirtualMouse].
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class LaptopDeck(
    context: Context,
    private val sendKey: (KeyEvent) -> Unit,
    private val mouse: VirtualMouse,
    private val gestures: TouchpadGestures
) : LinearLayout(context) {

    private data class K(val label: String, val code: Int, val weight: Float = 1f, val shifted: String? = null)

    private val main = Handler(Looper.getMainLooper())
    private var shift = false
    private var shiftLock = false
    private var ctrl = false
    private var alt = false
    private var meta = false
    private var caps = false
    private var lastShiftTap = 0L
    private val modViews = mutableMapOf<Int, TextView>()
    private var capsView: TextView? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(BG)
        isClickable = true
        setOnTouchListener { _, _ -> true }
        setPadding(dp(4), dp(6), dp(4), dp(6))

        val keyboard = LinearLayout(context).apply { orientation = VERTICAL }
        for ((i, row) in rows().withIndex()) {
            val ll = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (k in row) {
                ll.addView(key(k), LayoutParams(0, LayoutParams.MATCH_PARENT, k.weight).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                })
            }
            keyboard.addView(ll, LayoutParams(LayoutParams.MATCH_PARENT, 0, if (i == 0) 0.8f else 1f))
        }
        addView(keyboard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.64f))
        addView(touchpad(), LayoutParams(LayoutParams.MATCH_PARENT, 0, 0.36f).apply {
            setMargins(dp(14), dp(8), dp(14), dp(2))
        })
        refreshMods()
    }

    // ---------------------------------------------------------------- layout

    private fun rows(): List<List<K>> = listOf(
        listOf(
            K("esc", KeyEvent.KEYCODE_ESCAPE, 1.15f),
            K("F1", KeyEvent.KEYCODE_F1), K("F2", KeyEvent.KEYCODE_F2), K("F3", KeyEvent.KEYCODE_F3),
            K("F4", KeyEvent.KEYCODE_F4), K("F5", KeyEvent.KEYCODE_F5), K("F6", KeyEvent.KEYCODE_F6),
            K("F7", KeyEvent.KEYCODE_F7), K("F8", KeyEvent.KEYCODE_F8), K("F9", KeyEvent.KEYCODE_F9),
            K("F10", KeyEvent.KEYCODE_F10), K("F11", KeyEvent.KEYCODE_F11), K("F12", KeyEvent.KEYCODE_F12),
            K("del", KeyEvent.KEYCODE_FORWARD_DEL, 1.15f)
        ),
        listOf(
            K("`", KeyEvent.KEYCODE_GRAVE, shifted = "~"),
            K("1", KeyEvent.KEYCODE_1, shifted = "!"), K("2", KeyEvent.KEYCODE_2, shifted = "@"),
            K("3", KeyEvent.KEYCODE_3, shifted = "#"), K("4", KeyEvent.KEYCODE_4, shifted = "$"),
            K("5", KeyEvent.KEYCODE_5, shifted = "%"), K("6", KeyEvent.KEYCODE_6, shifted = "^"),
            K("7", KeyEvent.KEYCODE_7, shifted = "&"), K("8", KeyEvent.KEYCODE_8, shifted = "*"),
            K("9", KeyEvent.KEYCODE_9, shifted = "("), K("0", KeyEvent.KEYCODE_0, shifted = ")"),
            K("-", KeyEvent.KEYCODE_MINUS, shifted = "_"), K("=", KeyEvent.KEYCODE_EQUALS, shifted = "+"),
            K("⌫", KeyEvent.KEYCODE_DEL, 1.55f)
        ),
        listOf(
            K("tab", KeyEvent.KEYCODE_TAB, 1.35f),
            K("q", KeyEvent.KEYCODE_Q), K("w", KeyEvent.KEYCODE_W), K("e", KeyEvent.KEYCODE_E),
            K("r", KeyEvent.KEYCODE_R), K("t", KeyEvent.KEYCODE_T), K("y", KeyEvent.KEYCODE_Y),
            K("u", KeyEvent.KEYCODE_U), K("i", KeyEvent.KEYCODE_I), K("o", KeyEvent.KEYCODE_O),
            K("p", KeyEvent.KEYCODE_P),
            K("[", KeyEvent.KEYCODE_LEFT_BRACKET, shifted = "{"),
            K("]", KeyEvent.KEYCODE_RIGHT_BRACKET, shifted = "}"),
            K("\\", KeyEvent.KEYCODE_BACKSLASH, 1.35f, shifted = "|")
        ),
        listOf(
            K("caps", CAPS, 1.65f),
            K("a", KeyEvent.KEYCODE_A), K("s", KeyEvent.KEYCODE_S), K("d", KeyEvent.KEYCODE_D),
            K("f", KeyEvent.KEYCODE_F), K("g", KeyEvent.KEYCODE_G), K("h", KeyEvent.KEYCODE_H),
            K("j", KeyEvent.KEYCODE_J), K("k", KeyEvent.KEYCODE_K), K("l", KeyEvent.KEYCODE_L),
            K(";", KeyEvent.KEYCODE_SEMICOLON, shifted = ":"),
            K("'", KeyEvent.KEYCODE_APOSTROPHE, shifted = "\""),
            K("↵", KeyEvent.KEYCODE_ENTER, 1.75f)
        ),
        listOf(
            K("⇧", SHIFT, 2.15f),
            K("z", KeyEvent.KEYCODE_Z), K("x", KeyEvent.KEYCODE_X), K("c", KeyEvent.KEYCODE_C),
            K("v", KeyEvent.KEYCODE_V), K("b", KeyEvent.KEYCODE_B), K("n", KeyEvent.KEYCODE_N),
            K("m", KeyEvent.KEYCODE_M),
            K(",", KeyEvent.KEYCODE_COMMA, shifted = "<"), K(".", KeyEvent.KEYCODE_PERIOD, shifted = ">"),
            K("/", KeyEvent.KEYCODE_SLASH, shifted = "?"),
            K("⇧", SHIFT, 2.15f)
        ),
        listOf(
            K("ctrl", CTRL, 1.25f), K("❖", META, 1.1f), K("alt", ALT, 1.15f),
            K("", KeyEvent.KEYCODE_SPACE, 5f), K("alt", ALT, 1.15f),
            K("←", KeyEvent.KEYCODE_DPAD_LEFT), K("↑", KeyEvent.KEYCODE_DPAD_UP),
            K("↓", KeyEvent.KEYCODE_DPAD_DOWN), K("→", KeyEvent.KEYCODE_DPAD_RIGHT)
        )
    )

    private fun isSpecial(k: K) = k.code < 0 || k.label.length > 1 && k.label[0].isLetter() && !k.label.startsWith("F") ||
            k.code == KeyEvent.KEYCODE_DEL || k.code == KeyEvent.KEYCODE_ESCAPE

    private fun key(k: K): TextView {
        val special = isSpecial(k) || k.code == KeyEvent.KEYCODE_ENTER
        val tv = TextView(context).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(TEXT)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            val size = when {
                k.label.length > 2 -> 11f
                k.code in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> 10f
                else -> 16f
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            if (k.shifted != null) {
                val s = SpannableString("${k.shifted}\n${k.label}")
                s.setSpan(RelativeSizeSpan(0.62f), 0, k.shifted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                s.setSpan(ForegroundColorSpan(SUBTEXT), 0, k.shifted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text = s
                setLineSpacing(0f, 0.85f)
            } else text = k.label
            background = keyBg(
                when {
                    k.code == KeyEvent.KEYCODE_ENTER -> ACCENT
                    special -> KEY_SPECIAL
                    else -> KEY
                }
            )
            if (k.code == KeyEvent.KEYCODE_ENTER) setTextColor(ACCENT_TEXT)
        }
        when (k.code) {
            SHIFT, CTRL, ALT, META -> {
                modViews[k.code + tvIndex()] = tv
                tv.tag = k.code
                tv.setOnClickListener { v -> v.hapticTap(); toggleMod(k.code) }
            }
            CAPS -> {
                capsView = tv
                tv.setOnClickListener { v -> v.hapticTap(); caps = !caps; refreshMods() }
            }
            else -> tv.setOnTouchListener(RepeatTouch(k))
        }
        return tv
    }

    private var tvCounter = 0
    private fun tvIndex(): Int = (tvCounter++) * 1000

    private fun keyBg(color: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(6).toFloat()
    }

    private inner class RepeatTouch(private val k: K) : OnTouchListener {
        private var repeating: Runnable? = null
        private var downTime = 0L

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    v.background = keyBg(PRESSED)
                    v.hapticTap()
                    downTime = SystemClock.uptimeMillis()
                    keyDown(k.code, downTime, 0)
                    if (repeatable(k.code)) {
                        var count = 1
                        val r = object : Runnable {
                            override fun run() {
                                keyDown(k.code, downTime, count++)
                                main.postDelayed(this, 45)
                            }
                        }
                        repeating = r
                        main.postDelayed(r, 420)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    repeating?.let { main.removeCallbacks(it) }
                    repeating = null
                    v.isPressed = false
                    v.background = keyBg(
                        if (k.code == KeyEvent.KEYCODE_ENTER) ACCENT
                        else if (isSpecial(k)) KEY_SPECIAL else KEY
                    )
                    keyUp(k.code, downTime)
                }
            }
            return true
        }
    }

    private fun repeatable(code: Int) = code != KeyEvent.KEYCODE_ESCAPE &&
            code !in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12

    // ------------------------------------------------------------ key output

    private fun metaState(code: Int): Int {
        var m = 0
        val letter = code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z
        if (shift || shiftLock || (caps && letter)) m = m or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (ctrl) m = m or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (alt) m = m or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if (meta) m = m or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        if (caps) m = m or KeyEvent.META_CAPS_LOCK_ON
        return m
    }

    private fun modKeys(): List<Int> = buildList {
        if (ctrl) add(KeyEvent.KEYCODE_CTRL_LEFT)
        if (alt) add(KeyEvent.KEYCODE_ALT_LEFT)
        if (meta) add(KeyEvent.KEYCODE_META_LEFT)
        if (shift || shiftLock) add(KeyEvent.KEYCODE_SHIFT_LEFT)
    }

    private fun keyDown(code: Int, downTime: Long, repeat: Int) {
        val now = SystemClock.uptimeMillis()
        val m = metaState(code)
        if (repeat == 0) for (mk in modKeys()) sendKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, mk, 0, m))
        sendKey(KeyEvent(downTime, now, KeyEvent.ACTION_DOWN, code, repeat, m))
    }

    private fun keyUp(code: Int, downTime: Long) {
        val now = SystemClock.uptimeMillis()
        val m = metaState(code)
        sendKey(KeyEvent(downTime, now, KeyEvent.ACTION_UP, code, 0, m))
        for (mk in modKeys().reversed()) sendKey(KeyEvent(now, now, KeyEvent.ACTION_UP, mk, 0, 0))
        // One-shot modifiers, like Gboard: they drop after the next key.
        shift = false
        ctrl = false
        alt = false
        meta = false
        refreshMods()
    }

    private fun toggleMod(code: Int) {
        when (code) {
            SHIFT -> {
                val now = SystemClock.uptimeMillis()
                if (shiftLock) { shiftLock = false; shift = false }
                else if (shift && now - lastShiftTap < 350) { shiftLock = true; shift = false }
                else shift = !shift
                lastShiftTap = now
            }
            CTRL -> ctrl = !ctrl
            ALT -> alt = !alt
            META -> meta = !meta
        }
        refreshMods()
    }

    private fun refreshMods() {
        for (tv in modViews.values) {
            val on = when (tv.tag as Int) {
                SHIFT -> shift || shiftLock
                CTRL -> ctrl
                ALT -> alt
                else -> meta
            }
            tv.background = keyBg(if (on) ACCENT else KEY_SPECIAL)
            tv.setTextColor(if (on) ACCENT_TEXT else TEXT)
            if (tv.tag as Int == SHIFT) tv.text = if (shiftLock) "⇪" else "⇧"
        }
        capsView?.let {
            it.background = keyBg(if (caps) ACCENT else KEY_SPECIAL)
            it.setTextColor(if (caps) ACCENT_TEXT else TEXT)
        }
    }

    // --------------------------------------------------------------- touchpad

    private fun touchpad(): View {
        val frame = FrameLayout(context)
        val pad = View(context).apply {
            background = GradientDrawable().apply {
                setColor(PAD); cornerRadius = dp(14).toFloat()
                setStroke(dp(1), PAD_BORDER)
            }
            setOnTouchListener { v, e -> gestures.onTouch(e, v) }
        }
        frame.addView(pad, FrameLayout.LayoutParams(-1, -1))
        fun button(label: String, btn: Int, g: Int) = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(SUBTEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            background = keyBg(KEY_SPECIAL)
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.hapticTap(); v.background = keyBg(PRESSED); mouse.press(btn) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.background = keyBg(KEY_SPECIAL); mouse.release(btn) }
                }
                true
            }
        }.also {
            frame.addView(it, FrameLayout.LayoutParams(dp(64), dp(40), Gravity.BOTTOM or g).apply {
                setMargins(dp(8), dp(8), dp(8), dp(8))
            })
        }
        button("L", MotionEvent.BUTTON_PRIMARY, Gravity.START)
        button("R", MotionEvent.BUTTON_SECONDARY, Gravity.END)
        return frame
    }

    private fun View.hapticTap() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val SHIFT = -1
        private const val CTRL = -2
        private const val ALT = -3
        private const val CAPS = -4
        private const val META = -5

        // Gboard dark theme
        private val BG = Color.parseColor("#202124")
        private val KEY = Color.parseColor("#3C4043")
        private val KEY_SPECIAL = Color.parseColor("#2D2E31")
        private val PRESSED = Color.parseColor("#5F6368")
        private val ACCENT = Color.parseColor("#8AB4F8")
        private val ACCENT_TEXT = Color.parseColor("#202124")
        private val TEXT = Color.parseColor("#E8EAED")
        private val SUBTEXT = Color.parseColor("#9AA0A6")
        private val PAD = Color.parseColor("#292A2D")
        private val PAD_BORDER = Color.parseColor("#3C4043")
    }
}
