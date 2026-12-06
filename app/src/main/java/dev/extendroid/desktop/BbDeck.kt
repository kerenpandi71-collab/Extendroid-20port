package dev.extendroid.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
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
import androidx.core.content.ContextCompat

/**
 * BB mode deck: a touchpad under the desktop screen and a full laptop keyboard
 * below it (function row with media icons, Fn, Windows and Menu keys and an
 * inverted-T arrow cluster), in a dark navy keyboard-cover look.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class BbDeck(
    context: Context,
    private val sendKey: (KeyEvent) -> Unit,
    private val gestures: TouchpadGestures
) : LinearLayout(context) {

    private data class K(
        val label: String,
        val code: Int,
        val weight: Float = 1f,
        val shifted: String? = null,
        val icon: Int = 0,
        val fnCode: Int = 0,
        val small: Boolean = false
    )

    private val main = Handler(Looper.getMainLooper())
    private var shift = false
    private var shiftLock = false
    private var ctrl = false
    private var alt = false
    private var meta = false
    private var fn = false
    private var caps = false
    private var lastShiftTap = 0L
    private val modViews = mutableListOf<Pair<Int, TextView>>()

    init {
        orientation = VERTICAL
        setBackgroundColor(BG)
        isClickable = true
        setOnTouchListener { _, _ -> true }
        setPadding(dp(6), dp(4), dp(6), dp(10))

        val padRow = FrameLayout(context)
        val pad = View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(PAD_TOP, PAD_BOTTOM)
            ).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), PAD_BORDER)
            }
            setOnTouchListener { v, e -> gestures.onTouch(e, v) }
        }
        padRow.addView(pad, FrameLayout.LayoutParams(0, -1).apply { gravity = Gravity.CENTER_HORIZONTAL })
        padRow.addOnLayoutChangeListener { v, l, _, r, _, ol, _, orr, _ ->
            if (r - l != orr - ol) v.post {
                pad.layoutParams = (pad.layoutParams as FrameLayout.LayoutParams).apply { width = ((r - l) * 0.62f).toInt() }
            }
        }
        addView(padRow, LayoutParams(-1, 0, 0.33f).apply { setMargins(0, dp(6), 0, dp(10)) })

        val keyboard = LinearLayout(context).apply { orientation = VERTICAL }
        for ((i, row) in rows().withIndex()) {
            val ll = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (k in row) ll.addView(key(k), keyLp(k.weight))
            if (i == 5) ll.addView(arrowCluster(), LayoutParams(0, -1, 3.1f))
            keyboard.addView(ll, LayoutParams(-1, 0, if (i == 0) 0.92f else 1f))
        }
        addView(keyboard, LayoutParams(-1, 0, 0.67f))
        refreshMods()
    }

    private fun keyLp(weight: Float) = LayoutParams(0, -1, weight).apply {
        setMargins(dp(2), dp(2), dp(2), dp(2))
    }

    // ---------------------------------------------------------------- layout

    private fun f(n: Int, icon: Int, fnCode: Int) =
        K("F$n", KeyEvent.KEYCODE_F1 + n - 1, icon = icon, fnCode = fnCode, small = true)

    private fun rows(): List<List<K>> = listOf(
        listOf(
            K("Esc", KeyEvent.KEYCODE_ESCAPE, 1.1f, small = true),
            f(1, R.drawable.kb_bright_low, KeyEvent.KEYCODE_BRIGHTNESS_DOWN),
            f(2, R.drawable.kb_bright_high, KeyEvent.KEYCODE_BRIGHTNESS_UP),
            f(3, R.drawable.kb_tasks, KeyEvent.KEYCODE_APP_SWITCH),
            f(4, R.drawable.kb_screen, KeyEvent.KEYCODE_SYSRQ),
            f(5, R.drawable.kb_mic, KeyEvent.KEYCODE_VOICE_ASSIST),
            f(6, R.drawable.kb_mic_off, KeyEvent.KEYCODE_MUTE),
            f(7, R.drawable.kb_prev, KeyEvent.KEYCODE_MEDIA_PREVIOUS),
            f(8, R.drawable.kb_playpause, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
            f(9, R.drawable.kb_next, KeyEvent.KEYCODE_MEDIA_NEXT),
            f(10, R.drawable.kb_vol_down, KeyEvent.KEYCODE_VOLUME_DOWN),
            f(11, R.drawable.kb_vol_up, KeyEvent.KEYCODE_VOLUME_UP),
            f(12, R.drawable.kb_lock, KeyEvent.KEYCODE_SLEEP),
            K("Del", KeyEvent.KEYCODE_FORWARD_DEL, 1.1f, small = true)
        ),
        listOf(
            K("`", KeyEvent.KEYCODE_GRAVE, shifted = "~"),
            K("1", KeyEvent.KEYCODE_1, shifted = "!"), K("2", KeyEvent.KEYCODE_2, shifted = "@"),
            K("3", KeyEvent.KEYCODE_3, shifted = "#"), K("4", KeyEvent.KEYCODE_4, shifted = "$"),
            K("5", KeyEvent.KEYCODE_5, shifted = "%"), K("6", KeyEvent.KEYCODE_6, shifted = "^"),
            K("7", KeyEvent.KEYCODE_7, shifted = "&"), K("8", KeyEvent.KEYCODE_8, shifted = "*"),
            K("9", KeyEvent.KEYCODE_9, shifted = "("), K("0", KeyEvent.KEYCODE_0, shifted = ")"),
            K("-", KeyEvent.KEYCODE_MINUS, shifted = "–"), K("=", KeyEvent.KEYCODE_EQUALS, shifted = "+"),
            K("Backspace", KeyEvent.KEYCODE_DEL, 1.9f, small = true)
        ),
        listOf(
            K("Tab", KeyEvent.KEYCODE_TAB, 1.45f, small = true),
            K("Q", KeyEvent.KEYCODE_Q), K("W", KeyEvent.KEYCODE_W), K("E", KeyEvent.KEYCODE_E),
            K("R", KeyEvent.KEYCODE_R), K("T", KeyEvent.KEYCODE_T), K("Y", KeyEvent.KEYCODE_Y),
            K("U", KeyEvent.KEYCODE_U), K("I", KeyEvent.KEYCODE_I), K("O", KeyEvent.KEYCODE_O),
            K("P", KeyEvent.KEYCODE_P),
            K("[", KeyEvent.KEYCODE_LEFT_BRACKET, shifted = "{"),
            K("]", KeyEvent.KEYCODE_RIGHT_BRACKET, shifted = "}"),
            K("\\", KeyEvent.KEYCODE_BACKSLASH, shifted = "|")
        ),
        listOf(
            K("Caps\nLock", CAPS, 1.8f, small = true),
            K("A", KeyEvent.KEYCODE_A), K("S", KeyEvent.KEYCODE_S), K("D", KeyEvent.KEYCODE_D),
            K("F", KeyEvent.KEYCODE_F), K("G", KeyEvent.KEYCODE_G), K("H", KeyEvent.KEYCODE_H),
            K("J", KeyEvent.KEYCODE_J), K("K", KeyEvent.KEYCODE_K), K("L", KeyEvent.KEYCODE_L),
            K(";", KeyEvent.KEYCODE_SEMICOLON, shifted = ":"),
            K("'", KeyEvent.KEYCODE_APOSTROPHE, shifted = "\""),
            K("Enter", KeyEvent.KEYCODE_ENTER, 1.55f, small = true)
        ),
        listOf(
            K("Shift", SHIFT, 2.3f, small = true),
            K("Z", KeyEvent.KEYCODE_Z), K("X", KeyEvent.KEYCODE_X), K("C", KeyEvent.KEYCODE_C),
            K("V", KeyEvent.KEYCODE_V), K("B", KeyEvent.KEYCODE_B), K("N", KeyEvent.KEYCODE_N),
            K("M", KeyEvent.KEYCODE_M),
            K(",", KeyEvent.KEYCODE_COMMA, shifted = "<"), K(".", KeyEvent.KEYCODE_PERIOD, shifted = ">"),
            K("/", KeyEvent.KEYCODE_SLASH, shifted = "?"),
            K("Shift", SHIFT, 2.0f, small = true)
        ),
        listOf(
            K("Ctrl", CTRL, 1.25f, small = true), K("Fn", FN, 1.1f, small = true),
            K("", META, 1.1f, icon = R.drawable.kb_win), K("Alt", ALT, 1.05f, small = true),
            K("", KeyEvent.KEYCODE_SPACE, 4.6f), K("Alt", ALT, 1.05f, small = true),
            K("", KeyEvent.KEYCODE_MENU, 1.1f, icon = R.drawable.kb_menu)
        )
    )

    private fun arrowCluster(): View {
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        val top = LinearLayout(context).apply { orientation = HORIZONTAL }
        top.addView(View(context), LayoutParams(0, -1, 1f))
        top.addView(key(K("▲", KeyEvent.KEYCODE_DPAD_UP, small = true)), keyLp(1f))
        top.addView(View(context), LayoutParams(0, -1, 1f))
        val bottom = LinearLayout(context).apply { orientation = HORIZONTAL }
        bottom.addView(key(K("◀", KeyEvent.KEYCODE_DPAD_LEFT, small = true)), keyLp(1f))
        bottom.addView(key(K("▼", KeyEvent.KEYCODE_DPAD_DOWN, small = true)), keyLp(1f))
        bottom.addView(key(K("▶", KeyEvent.KEYCODE_DPAD_RIGHT, small = true)), keyLp(1f))
        col.addView(top, LayoutParams(-1, 0, 1f))
        col.addView(bottom, LayoutParams(-1, 0, 1f))
        return col
    }

    private fun key(k: K): TextView {
        val tv = TextView(context).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(TEXT)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (k.small) 11f else 17f)
            if (k.shifted != null) {
                val s = SpannableString("${k.shifted}\n${k.label}")
                s.setSpan(RelativeSizeSpan(0.8f), 0, k.shifted.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text = s
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setLineSpacing(0f, 0.9f)
            } else text = k.label
            if (k.label.contains('\n')) gravity = Gravity.CENTER_VERTICAL or Gravity.START
            if (k.label.contains('\n')) setPadding(dp(6), 0, 0, 0)
            if (k.label == "Shift" && k.weight < 2.2f || k.label == "Enter") {
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                setPadding(0, 0, dp(8), 0)
            }
            if (k.label == "Shift" && k.weight >= 2.2f || k.label == "Tab") {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setPadding(dp(8), 0, 0, 0)
            }
            if (k.icon != 0) {
                val d = ContextCompat.getDrawable(context, k.icon)!!.mutate()
                d.setTint(TEXT)
                val size = if (k.fnCode != 0) dp(12) else dp(18)
                d.setBounds(0, 0, size, size)
                if (k.label.isEmpty()) setCompoundDrawables(null, d, null, null)
                else setCompoundDrawables(null, d, null, null)
                compoundDrawablePadding = dp(2)
            }
            background = keyBg(false, false)
        }
        when (k.code) {
            SHIFT, CTRL, ALT, META, FN -> {
                tv.tag = k.code
                modViews += k.code to tv
                tv.setOnClickListener { v -> v.hapticTap(); toggleMod(k.code) }
            }
            CAPS -> {
                tv.tag = CAPS
                modViews += CAPS to tv
                tv.setOnClickListener { v -> v.hapticTap(); caps = !caps; refreshMods() }
            }
            else -> tv.setOnTouchListener(RepeatTouch(k))
        }
        return tv
    }

    private fun keyBg(pressed: Boolean, active: Boolean): Drawable {
        val r = dp(7).toFloat()
        val shadow = GradientDrawable().apply { setColor(KEY_SHADOW); cornerRadius = r }
        val face = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            when {
                active -> intArrayOf(ACTIVE_TOP, ACTIVE_BOTTOM)
                pressed -> intArrayOf(PRESSED, PRESSED)
                else -> intArrayOf(KEY_TOP, KEY_BOTTOM)
            }
        ).apply {
            cornerRadius = r
            setStroke(dp(1), KEY_EDGE)
        }
        return LayerDrawable(arrayOf(shadow, face)).apply {
            setLayerInset(1, 0, 0, 0, if (pressed) dp(1) else dp(2))
            if (pressed) setLayerInset(0, 0, dp(1), 0, 0)
        }
    }

    private inner class RepeatTouch(private val k: K) : OnTouchListener {
        private var repeating: Runnable? = null
        private var downTime = 0L
        private var code = k.code

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.background = keyBg(true, false)
                    v.hapticTap()
                    // Fn swaps the function row to its media actions.
                    code = if (fn && k.fnCode != 0) k.fnCode else k.code
                    downTime = SystemClock.uptimeMillis()
                    keyDown(code, downTime, 0)
                    if (repeatable(code)) {
                        var count = 1
                        val r = object : Runnable {
                            override fun run() {
                                keyDown(code, downTime, count++)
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
                    v.background = keyBg(false, false)
                    keyUp(code, downTime)
                }
            }
            return true
        }
    }

    private fun repeatable(code: Int) = code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_FORWARD_DEL ||
            code == KeyEvent.KEYCODE_SPACE || code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT ||
            code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z || code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ||
            code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN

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
        // One-shot modifiers: they drop after the next key.
        shift = false
        ctrl = false
        alt = false
        meta = false
        fn = false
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
            META -> {
                // A lone tap on the Windows key with nothing else opens the launcher.
                meta = !meta
            }
            FN -> fn = !fn
        }
        refreshMods()
    }

    private fun refreshMods() {
        for ((code, tv) in modViews) {
            val on = when (code) {
                SHIFT -> shift || shiftLock
                CTRL -> ctrl
                ALT -> alt
                META -> meta
                FN -> fn
                else -> caps
            }
            tv.background = keyBg(false, on)
        }
    }

    private fun View.hapticTap() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val SHIFT = -1
        const val CTRL = -2
        const val ALT = -3
        const val CAPS = -4
        const val META = -5
        const val FN = -6

        val BG = Color.parseColor("#141821")
        private val KEY_TOP = Color.parseColor("#262C3A")
        private val KEY_BOTTOM = Color.parseColor("#1D2230")
        private val KEY_EDGE = Color.parseColor("#2F3646")
        private val KEY_SHADOW = Color.parseColor("#07090D")
        private val PRESSED = Color.parseColor("#353D50")
        private val ACTIVE_TOP = Color.parseColor("#4A5A7E")
        private val ACTIVE_BOTTOM = Color.parseColor("#3C4A6A")
        private val TEXT = Color.parseColor("#E6E9F0")
        private val PAD_TOP = Color.parseColor("#3B4152")
        private val PAD_BOTTOM = Color.parseColor("#2B303D")
        private val PAD_BORDER = Color.parseColor("#4A5163")
    }
}

/** Rounds the desktop screen: paints the deck colour outside a rounded rect around [target]. */
class BezelView(context: Context) : View(context) {
    var target: View? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BbDeck.BG }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#3A4256")
        strokeWidth = resources.displayMetrics.density * 1.5f
    }
    private val path = Path()
    private val rect = RectF()

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    override fun onDraw(canvas: Canvas) {
        val t = target ?: return
        if (t.width == 0) return
        val r = resources.displayMetrics.density * 18f
        rect.set(t.left.toFloat(), t.top.toFloat(), t.right.toFloat(), t.bottom.toFloat())
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        canvas.drawPath(path, fill)
        canvas.drawRoundRect(rect, r, r, edge)
    }
}
