package dev.extendroid.desktop

import android.content.Context
import android.text.InputType
import android.util.AttributeSet
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * Invisible view that receives the phone's soft keyboard and turns what is typed
 * into key events for the desktop.
 */
class KeyForwardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onKey: ((KeyEvent) -> Unit)? = null
    private val charMap: KeyCharacterMap by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                text?.let { sendText(it) }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(beforeLength.coerceIn(1, 64)) { tap(KeyEvent.KEYCODE_DEL) }
                return true
            }

            override fun performEditorAction(actionCode: Int): Boolean {
                tap(KeyEvent.KEYCODE_ENTER)
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                onKey?.invoke(event)
                return true
            }
        }
    }

    private fun sendText(text: CharSequence) {
        for (ch in text) {
            if (ch == '\n') {
                tap(KeyEvent.KEYCODE_ENTER); continue
            }
            val events = charMap.getEvents(charArrayOf(ch)) ?: continue
            events.forEach { onKey?.invoke(it) }
        }
    }

    private fun tap(code: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        onKey?.invoke(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        onKey?.invoke(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }
}
